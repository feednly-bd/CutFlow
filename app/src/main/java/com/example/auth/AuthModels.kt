package com.example.auth

import kotlinx.serialization.Serializable

@Serializable
data class AuthUser(
    val id: String,
    /** Public handle shown on published templates. */
    val username: String,
    val name: String = ""
)

@Serializable
data class StoredSession(
    val token: String,
    val user: AuthUser
)

data class AuthUiState(
    /** null = guest (not logged in). The whole app works in this state. */
    val user: AuthUser? = null,
    val busy: Boolean = false,
    val message: String? = null
) {
    val isSignedIn: Boolean get() = user != null
}
