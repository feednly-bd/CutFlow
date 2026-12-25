package com.example.templates

import com.example.auth.ApiResult
import com.example.auth.AuthApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Template endpoints of the Cloudflare Worker (see /cloudflare-worker/src/templates.js). */
class TemplateApi(private val http: AuthApi) {

    suspend fun feed(
        cursor: String?, limit: Int, token: String?,
        forceRefresh: Boolean = false, ifNoneMatch: String? = null
    ): ApiResult {
        val c = cursor?.let { "&cursor=" + URLEncoder.encode(it, "UTF-8") }.orEmpty()
        return http.call(
            "GET", "/templates?limit=$limit$c", token,
            forceRefresh = forceRefresh, ifNoneMatch = ifNoneMatch
        )
    }

    /** Step 1 of publishing: only the text data. The template file and the MP4 follow as uploads. */
    suspend fun createDraft(
        token: String, title: String, description: String, aspect: String,
        durationMs: Long, videoWidth: Int = 0, videoHeight: Int = 0
    ): ApiResult = http.call("POST", "/templates", token, buildJsonObject {
        put("title", title)
        put("description", description)
        put("aspect", aspect)
        put("durationMs", durationMs)
        put("videoWidth", videoWidth)
        put("videoHeight", videoHeight)
    })

    suspend fun publish(token: String, id: String): ApiResult = http.call("POST", "/templates/$id/publish", token)
    suspend fun countUse(id: String): ApiResult = http.call("POST", "/templates/$id/use")

    // ---- social actions of the template feed (like / save / follow need an account on the server;
    //      the app also keeps them on the device, so they work for guests and before a Worker redeploy) ----
    suspend fun toggleLike(token: String, id: String): ApiResult = http.call("POST", "/templates/$id/like", token)
    suspend fun toggleSave(token: String, id: String): ApiResult = http.call("POST", "/templates/$id/save", token)
    suspend fun toggleFollow(token: String, id: String): ApiResult = http.call("POST", "/templates/$id/follow", token)
    suspend fun countShare(id: String): ApiResult = http.call("POST", "/templates/$id/share")
    suspend fun comments(id: String, forceRefresh: Boolean = false): ApiResult =
        http.call("GET", "/templates/$id/comments", forceRefresh = forceRefresh)
    suspend fun postComment(token: String, id: String, commentId: String, body: String): ApiResult =
        http.call("POST", "/templates/$id/comments", token, buildJsonObject {
            put("id", commentId)
            put("body", body)
        })
    suspend fun delete(token: String, id: String): ApiResult = http.call("DELETE", "/templates/$id", token)
    suspend fun report(token: String, id: String, reason: String): ApiResult =
        http.call("POST", "/templates/$id/report", token, buildJsonObject { put("reason", reason) })

    /**
     * Downloads a file (the template file or the template video) into [dest].
     * A file that is already complete at [dest] is used as it is — no request
     * is sent again for it, ever — and concurrent calls for the same path
     * join the one download already running.
     */
    suspend fun download(path: String, dest: java.io.File): Boolean {
        if (dest.isFile && dest.length() > 0L) return true
        val key = http.base + path + "->" + dest.absolutePath
        val deferred = synchronized(downloadInflight) {
            downloadInflight.getOrPut(key) {
                kotlinx.coroutines.CompletableDeferred<Boolean>().also { d ->
                    downloadScope.launch {
                        try {
                            d.complete(downloadOnce(path, dest))
                        } catch (e: Throwable) {
                            d.completeExceptionally(e)
                        } finally {
                            synchronized(downloadInflight) { downloadInflight.remove(key) }
                        }
                    }
                }
            }
        }
        return deferred.await()
    }

    private suspend fun downloadOnce(path: String, dest: java.io.File): Boolean = withContext(Dispatchers.IO) {
        if (dest.isFile && dest.length() > 0L) return@withContext true
        var conn: HttpURLConnection? = null
        try {
            conn = (URL("${http.base}$path").openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 60_000
            }
            if (conn.responseCode !in 200..299) return@withContext false
            dest.parentFile?.mkdirs()
            val tmp = java.io.File(dest.parentFile, dest.name + ".part")
            conn.inputStream.use { ins -> tmp.outputStream().use { out -> ins.copyTo(out) } }
            if (tmp.length() <= 0L) { tmp.delete(); return@withContext false }
            if (dest.exists()) dest.delete()
            tmp.renameTo(dest)
        } catch (_: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    /** Streams a file to R2 through the Worker without loading it into memory. */
    suspend fun upload(
        token: String, id: String, kind: String, contentType: String, length: Long,
        open: () -> InputStream?, onProgress: (Float) -> Unit = {}
    ): ApiResult = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL("${http.base}/templates/$id/$kind").openConnection() as HttpURLConnection).apply {
                requestMethod = "PUT"
                connectTimeout = 15_000
                readTimeout = 120_000
                doOutput = true
                setFixedLengthStreamingMode(length)
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", contentType)
            }
            val input = open() ?: return@withContext ApiResult.Network("Cannot read the file")
            input.use { ins ->
                conn.outputStream.use { out ->
                    val buf = ByteArray(64 * 1024)
                    var sent = 0L
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        sent += n
                        onProgress((sent.toFloat() / length).coerceIn(0f, 1f))
                    }
                }
            }
            val code = conn.responseCode
            if (code in 200..299) {
                ApiResult.Ok(JsonObject(emptyMap()))
            } else {
                val msg = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                ApiResult.Http(code, Regex("\"error\"\\s*:\\s*\"([^\"]*)\"").find(msg)?.groupValues?.get(1) ?: "HTTP $code")
            }
        } catch (e: Exception) {
            ApiResult.Network(e.message ?: "Upload failed")
        } finally {
            conn?.disconnect()
        }
    }

    private companion object {
        /** Downloads already running, by path+destination: one request, many waiters. */
        val downloadInflight = HashMap<String, kotlinx.coroutines.CompletableDeferred<Boolean>>()
        val downloadScope = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + Dispatchers.IO
        )
    }
}
