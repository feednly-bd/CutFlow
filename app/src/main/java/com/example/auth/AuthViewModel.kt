package com.example.auth

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive

/**
 * Optional account (username + password). Nothing in the app waits for or depends on this state:
 * guests (user == null) and signed-in users get exactly the same editor features.
 *
 * Accounts live in the Cloudflare D1 database. The phone only keeps an encrypted session token.
 */
class AuthViewModel(application: Application) : AndroidViewModel(application) {

    private val store = SessionStore(application)
    private val api = AuthApi(BuildConfig.AUTH_BASE_URL)
    private val json = Json { ignoreUnknownKeys = true }

    private var token: String? = null

    private val _state = MutableStateFlow(AuthUiState())
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    init {
        store.load()?.let { saved ->
            token = saved.token
            _state.value = AuthUiState(user = saved.user)   // instant, works offline
            refreshSession()
        }
    }

    /** Silently validates the stored session. Only a 401 logs the user out; offline keeps it. */
    private fun refreshSession() {
        val t = token ?: return
        viewModelScope.launch {
            when (val r = api.me(t)) {
                is ApiResult.Ok -> parseUser(r.body)?.let { user ->
                    store.save(StoredSession(t, user))
                    _state.update { it.copy(user = user) }
                }
                is ApiResult.Http -> if (r.code == 401) localSignOut()
                is ApiResult.Network -> Unit
            }
        }
    }

    /** Creates a new account and signs in. The password is only sent to the server, never stored on the phone. */
    fun register(username: String, password: String) =
        authenticate(username, password) { u, p -> api.register(u, p, deviceName()) }

    /** Signs in to an existing account. */
    fun login(username: String, password: String) =
        authenticate(username, password) { u, p -> api.login(u, p, deviceName()) }

    private fun authenticate(
        rawUsername: String,
        password: String,
        call: suspend (String, String) -> ApiResult
    ) {
        if (_state.value.busy) return
        val username = rawUsername.trim().lowercase()
        validate(username, password)?.let { return fail(it) }
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            when (val r = call(username, password)) {
                is ApiResult.Ok -> {
                    val newToken = r.body["token"]?.jsonPrimitive?.content
                    val user = parseUser(r.body)
                    if (newToken == null || user == null) return@launch fail("Unexpected server response.")
                    token = newToken
                    store.save(StoredSession(newToken, user))
                    _state.value = AuthUiState(user = user)
                }
                is ApiResult.Http -> fail(r.message)
                is ApiResult.Network -> fail("No internet connection.")
            }
        }
    }

    fun signOut() = endSession { t -> api.logout(t) }

    fun signOutEverywhere() = endSession { t -> api.logoutAll(t) }

    /** Permanently deletes the cloud account (Play policy). Local projects stay on the device. */
    fun deleteAccount() {
        val t = token ?: return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            when (val r = api.deleteAccount(t)) {
                is ApiResult.Ok -> localSignOut()
                is ApiResult.Http -> if (r.code == 401) localSignOut() else fail(r.message)
                is ApiResult.Network -> fail("No internet connection. Account was not deleted.")
            }
        }
    }

    /** Current session token (null = guest). Used by features that need an account, e.g. publishing. */
    fun sessionToken(): String? = token

    fun consumeMessage() = _state.update { it.copy(message = null) }

    private fun endSession(serverCall: suspend (String) -> ApiResult) {
        val t = token
        // Local logout is immediate and never blocked by the network.
        localSignOut()
        if (t != null) viewModelScope.launch { serverCall(t) }
    }

    private fun localSignOut() {
        token = null
        store.clear()
        _state.value = AuthUiState()
    }

    private fun validate(username: String, password: String): String? = when {
        !USERNAME_RE.matches(username) -> "Username must be 3-20 characters: lowercase letters, digits or underscore."
        password.length < PASSWORD_MIN -> "Password must be at least $PASSWORD_MIN characters."
        password.length > PASSWORD_MAX -> "Password is too long."
        else -> null
    }

    private fun fail(msg: String) = _state.update { it.copy(busy = false, message = msg) }

    private fun parseUser(body: JsonObject): AuthUser? =
        body["user"]?.let { runCatching { json.decodeFromJsonElement<AuthUser>(it) }.getOrNull() }

    private fun deviceName() = "${Build.MANUFACTURER} ${Build.MODEL}".take(60)

    private companion object {
        val USERNAME_RE = Regex("^[a-z0-9_]{3,20}$")
        const val PASSWORD_MIN = 8
        const val PASSWORD_MAX = 128
    }
}
