package com.example.templates

import com.example.auth.ApiResult
import com.example.auth.AuthApi
import kotlinx.coroutines.Dispatchers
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

    suspend fun feed(cursor: String?, limit: Int, token: String?): ApiResult {
        val c = cursor?.let { "&cursor=" + URLEncoder.encode(it, "UTF-8") }.orEmpty()
        return http.call("GET", "/templates?limit=$limit$c", token)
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
    suspend fun delete(token: String, id: String): ApiResult = http.call("DELETE", "/templates/$id", token)
    suspend fun report(token: String, id: String, reason: String): ApiResult =
        http.call("POST", "/templates/$id/report", token, buildJsonObject { put("reason", reason) })

    /** Downloads a file (the template file or the template video) into [dest]. Returns true when the whole file was written. */
    suspend fun download(path: String, dest: java.io.File): Boolean = withContext(Dispatchers.IO) {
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
}
