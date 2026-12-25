package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.auth.AuthUiState
import com.example.ui.theme.*

/**
 * Optional account section. Guests see a login / sign-up form; nothing else in the app is gated by it.
 */
@Composable
fun AccountCard(
    auth: AuthUiState,
    onLogin: (String, String) -> Unit,
    onRegister: (String, String) -> Unit,
    onSignOut: () -> Unit,
    onSignOutEverywhere: () -> Unit,
    onDeleteAccount: () -> Unit,
    onMessageShown: () -> Unit
) {
    var confirmDelete by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    // Guests see errors inline in the form; signed-in users (e.g. a failed delete) get a snackbar.
    LaunchedEffect(auth.message, auth.user) {
        val msg = auth.message
        if (msg != null && auth.user != null) {
            snackbar.showSnackbar(msg)
            onMessageShown()
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = HomeSurface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val user = auth.user
            if (user == null) {
                Text("Account (optional)", style = MaterialTheme.typography.titleMedium, color = HomeTextPrimary)
                Text(
                    "Everything works without an account. Log in or create an account with a username and password to publish templates.",
                    style = MaterialTheme.typography.bodySmall,
                    color = HomeTextSecondary
                )
                AuthForm(
                    auth = auth,
                    onLogin = onLogin,
                    onRegister = onRegister,
                    onMessageShown = onMessageShown
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        modifier = Modifier.size(48.dp).clip(CircleShape).background(HomeActionCardBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.PersonOutline, null, tint = HomeTextSecondary)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            user.name.ifBlank { user.username },
                            style = MaterialTheme.typography.titleMedium,
                            color = HomeTextPrimary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "@" + user.username,
                            style = MaterialTheme.typography.bodySmall,
                            color = HomeTextSecondary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                OutlinedButton(
                    onClick = onSignOut,
                    enabled = !auth.busy,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Log out") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onSignOutEverywhere, enabled = !auth.busy) {
                        Text("Log out all devices", color = HomeTextSecondary)
                    }
                    TextButton(onClick = { confirmDelete = true }, enabled = !auth.busy) {
                        Text("Delete account", color = CoralDanger)
                    }
                }
            }
            SnackbarHost(snackbar)
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete account?") },
            text = {
                Text("Your cloud account, your published templates and all its sessions will be permanently deleted. Projects saved on this device are not affected.")
            },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDeleteAccount() }) {
                    Text("Delete", color = CoralDanger)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

/**
 * Login / registration form (username + password). Used on the Me tab and in the "Publish as Template" dialog.
 */
@Composable
fun AuthForm(
    auth: AuthUiState,
    onLogin: (String, String) -> Unit,
    onRegister: (String, String) -> Unit,
    onMessageShown: () -> Unit,
    modifier: Modifier = Modifier
) {
    var registering by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    val passwordTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation()
    val visibilityToggle: @Composable () -> Unit = {
        IconButton(onClick = { showPassword = !showPassword }) {
            Icon(
                if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                contentDescription = if (showPassword) "Hide password" else "Show password"
            )
        }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TabRow(
            selectedTabIndex = if (registering) 1 else 0,
            containerColor = androidx.compose.ui.graphics.Color.Transparent
        ) {
            Tab(
                selected = !registering,
                onClick = { registering = false; localError = null; onMessageShown() },
                enabled = !auth.busy,
                text = { Text("Log in") }
            )
            Tab(
                selected = registering,
                onClick = { registering = true; localError = null; onMessageShown() },
                enabled = !auth.busy,
                text = { Text("Sign up") }
            )
        }

        (localError ?: auth.message)?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        OutlinedTextField(
            value = username,
            onValueChange = { username = it.take(20); localError = null },
            label = { Text("Username") },
            supportingText = if (registering) {
                { Text("3-20 characters: letters, digits, underscore. Shown on your templates.") }
            } else null,
            singleLine = true,
            enabled = !auth.busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it.take(128); localError = null },
            label = { Text("Password") },
            supportingText = if (registering) { { Text("At least 8 characters.") } } else null,
            singleLine = true,
            enabled = !auth.busy,
            visualTransformation = passwordTransformation,
            trailingIcon = visibilityToggle,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
        if (registering) {
            OutlinedTextField(
                value = confirm,
                onValueChange = { confirm = it.take(128); localError = null },
                label = { Text("Confirm password") },
                singleLine = true,
                enabled = !auth.busy,
                visualTransformation = passwordTransformation,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
            )
        }

        Button(
            onClick = {
                onMessageShown()
                if (registering) {
                    if (password != confirm) localError = "Passwords do not match."
                    else onRegister(username, password)
                } else {
                    onLogin(username, password)
                }
            },
            enabled = !auth.busy && username.isNotBlank() && password.isNotEmpty() &&
                (!registering || confirm.isNotEmpty()),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = CyanPrimaryDark),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            if (auth.busy) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
            } else {
                Text(if (registering) "Create account" else "Log in")
            }
        }
    }
}
