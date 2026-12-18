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
    data class Ok(val body: JsonObject) : ApiResult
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

    internal suspend fun call(
        method: String,
        path: String,
        token: String? = null,
        body: JsonObject? = null
    ): ApiResult = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(base + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("Accept", "application/json")
                if (token != null) setRequestProperty("Authorization", "Bearer $token")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                }
            }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            if (code in 200..299 && obj != null) {
                ApiResult.Ok(obj)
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
}
