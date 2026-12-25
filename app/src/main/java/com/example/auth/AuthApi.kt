package com.example.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL

sealed interface ApiResult {
    /**
     * [etag] is the server's validator for this response, kept for cheap
     * revalidation. [notModified] = the server answered 304 to a forced
     * refresh: [body] is the previously cached body, nothing was re-sent.
     */
    data class Ok(
        val body: JsonObject,
        val etag: String? = null,
        val notModified: Boolean = false
    ) : ApiResult
    /** The server answered with an error status (401 = session invalid/expired). */
    data class Http(val code: Int, val message: String) : ApiResult
    /** No connection / timeout. Never treated as "logged out". */
    data class Network(val message: String) : ApiResult
}

/** Talks to the auth endpoints (under the /auth path) of the Cloudflare Worker, see the cloudflare-worker folder. */
class AuthApi(baseUrl: String) {

    internal val base = baseUrl.trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun register(username: String, password: String, device: String): ApiResult =
        call("POST", "/auth/register", body = credentials(username, password, device))

    suspend fun login(username: String, password: String, device: String): ApiResult =
        call("POST", "/auth/login", body = credentials(username, password, device))

    private fun credentials(username: String, password: String, device: String) = buildJsonObject {
        put("username", username)
        put("password", password)
        put("device", device)
    }

    suspend fun me(token: String): ApiResult = call("GET", "/auth/me", token)
    suspend fun logout(token: String): ApiResult = call("POST", "/auth/logout", token)
    suspend fun logoutAll(token: String): ApiResult = call("POST", "/auth/logout-all", token)
    suspend fun deleteAccount(token: String): ApiResult = call("POST", "/auth/delete", token)

    /**
     * One API call. GET responses are kept in a session cache shared by every
     * AuthApi instance: the same GET is sent at most once per app session
     * (concurrent callers join the one in-flight request), unless
     * [forceRefresh] revalidates it with If-None-Match. A successful mutation
     * invalidates the related cached GETs, so the next explicit refresh sees
     * fresh data — but nothing refetches by itself.
     */
    internal suspend fun call(
        method: String,
        path: String,
        token: String? = null,
        body: JsonObject? = null,
        forceRefresh: Boolean = false,
        ifNoneMatch: String? = null
    ): ApiResult {
        if (method != "GET") {
            val result = rawCall(method, path, token, body, null)
            if (result is ApiResult.Ok) invalidateAfterMutation(path)
            return result
        }
        val key = apiCacheKey(base, method, path, token)
        val entry = sessionCache.get(
            key,
            force = forceRefresh,
            shouldStore = { it is ApiResult.Ok }
        ) { previous ->
            val etag = previous?.etag ?: ifNoneMatch
            when (val r = rawCall(method, path, token, body, etag)) {
                is ApiResult.Ok -> SessionResponseCache.Entry(
                    if (r.notModified && previous != null)
                        ApiResult.Ok((previous.value as? ApiResult.Ok)?.body ?: JsonObject(emptyMap()), previous.etag, notModified = true)
                    else r,
                    r.etag ?: etag
                )
                else -> SessionResponseCache.Entry(r, etag)
            }
        }
        return entry?.value ?: ApiResult.Network("Network error")
    }

    private fun invalidateAfterMutation(path: String) {
        when {
            path.startsWith("/auth/") -> sessionCache.clear()
            path.startsWith("/templates") -> sessionCache.invalidateContaining("|GET|/templates")
            path.startsWith("/catalog") -> sessionCache.invalidateContaining("|GET|/catalog")
        }
    }

    private suspend fun rawCall(
        method: String,
        path: String,
        token: String?,
        body: JsonObject?,
        ifNoneMatch: String?
    ): ApiResult = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(base + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("Accept", "application/json")
                if (token != null) setRequestProperty("Authorization", "Bearer $token")
                if (ifNoneMatch != null) setRequestProperty("If-None-Match", ifNoneMatch)
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                }
            }
            val code = conn.responseCode
            if (code == 304) {
                return@withContext ApiResult.Ok(
                    JsonObject(emptyMap()), conn.getHeaderField("ETag") ?: ifNoneMatch,
                    notModified = true
                )
            }
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            if (code in 200..299 && obj != null) {
                ApiResult.Ok(obj, conn.getHeaderField("ETag"))
            } else {
                val msg = obj?.get("error")?.jsonPrimitive?.content ?: "HTTP $code"
                ApiResult.Http(code, msg)
            }
        } catch (e: Exception) {
            ApiResult.Network(e.message ?: "Network error")
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        /** Shared by all AuthApi instances, so the whole app session reuses one cache. */
        private val sessionCache = SessionResponseCache<ApiResult>()

        /** Drops every cached GET (account switch / sign-out). */
        fun clearSessionCache() = sessionCache.clear()
    }
}
