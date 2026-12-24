package com.nabin.stardive.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nabin.stardive.core.auth.AuthController
import com.nabin.stardive.core.auth.AuthErrors
import com.nabin.stardive.core.auth.AuthUserInfo
import kotlinx.coroutines.launch

private enum class LoginMode { SIGN_IN, CREATE_ACCOUNT, FORGOT_PASSWORD }

/**
 * Login gate in the original's style (centred title, glass card, big
 * blue button). Login is required before Talk — Nabin's addition;
 * the original Stardive has no account.
 */
@Composable
fun LoginView() {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var mode by remember { mutableStateOf(LoginMode.SIGN_IN) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    fun run(block: suspend () -> String?, onSuccess: () -> Unit = {}) {
        if (busy) return
        busy = true
        error = ""
        notice = ""
        scope.launch {
            val result = block()
            busy = false
            if (result != null) error = result else onSuccess()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(Glass.backgroundGradient(dark)))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(64.dp))
            Text(
                "Stardive",
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(6.dp))
            Text(
                when (mode) {
                    LoginMode.SIGN_IN -> "Sign in to start talking to your phone."
                    LoginMode.CREATE_ACCOUNT -> "Create your Stardive account."
                    LoginMode.FORGOT_PASSWORD -> "We'll email you a reset link."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(28.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Glass.card(dark))
                    .border(1.dp, Glass.cardBorder(dark), RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (mode == LoginMode.CREATE_ACCOUNT) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Name (optional)") },
                        singleLine = true,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )
                }
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email") },
                    singleLine = true,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )
                if (mode != LoginMode.FORGOT_PASSWORD) {
                    PasswordField(
                        value = password,
                        onValueChange = { password = it },
                        label = "Password",
                        show = showPassword,
                        onToggleShow = { showPassword = !showPassword },
                        enabled = !busy
                    )
                }
                if (mode == LoginMode.CREATE_ACCOUNT) {
                    PasswordField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it },
                        label = "Confirm password",
                        show = showPassword,
                        onToggleShow = { showPassword = !showPassword },
                        enabled = !busy
                    )
                }

                if (error.isNotBlank()) {
                    Text(error, color = Glass.dangerRed,
                        style = MaterialTheme.typography.bodySmall)
                }
                if (notice.isNotBlank()) {
                    Text(notice, color = Color(0xFF34C759),
                        style = MaterialTheme.typography.bodySmall)
                }

                Button(
                    onClick = {
                        when (mode) {
                            LoginMode.SIGN_IN -> {
                                val invalid = AuthErrors
                                    .validateEmailPassword(email, password)
                                if (invalid != null) error = invalid
                                else run({ AuthController.signIn(email, password) })
                            }
                            LoginMode.CREATE_ACCOUNT -> {
                                val invalid = AuthErrors.validateEmailPassword(
                                    email, password, confirmPassword,
                                    requireStrongPassword = true
                                )
                                if (invalid != null) error = invalid
                                else run({
                                    AuthController.createAccount(name, email, password)
                                })
                            }
                            LoginMode.FORGOT_PASSWORD -> {
                                val invalid = AuthErrors
                                    .validateEmailPassword(email, "x")
                                if (invalid != null) error = invalid
                                else run(
                                    { AuthController.sendPasswordReset(email) },
                                    onSuccess = {
                                        notice = "Reset link sent to ${email.trim()}."
                                        mode = LoginMode.SIGN_IN
                                    }
                                )
                            }
                        }
                    },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Glass.accentBlue,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().height(54.dp)
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            color = Color.White,
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(
                        when (mode) {
                            LoginMode.SIGN_IN -> "Sign In"
                            LoginMode.CREATE_ACCOUNT -> "Create Account"
                            LoginMode.FORGOT_PASSWORD -> "Send Reset Link"
                        },
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (mode == LoginMode.SIGN_IN) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        HorizontalDivider(
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.15f)
                        )
                        Text(
                            "  or  ",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                        )
                        HorizontalDivider(
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.15f)
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            run({ AuthController.signInWithGoogle(context) })
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().height(54.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color.White),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "G", fontWeight = FontWeight.Bold, fontSize = 15.sp,
                                color = Color(0xFF4285F4)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Continue with Google",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            when (mode) {
                LoginMode.SIGN_IN -> {
                    Row {
                        TextButton(
                            onClick = { mode = LoginMode.FORGOT_PASSWORD; error = "" },
                            enabled = !busy
                        ) { Text("Forgot password?") }
                        TextButton(
                            onClick = { mode = LoginMode.CREATE_ACCOUNT; error = "" },
                            enabled = !busy
                        ) { Text("Create account") }
                    }
                }
                LoginMode.CREATE_ACCOUNT, LoginMode.FORGOT_PASSWORD -> {
                    TextButton(
                        onClick = { mode = LoginMode.SIGN_IN; error = "" },
                        enabled = !busy
                    ) { Text("Already have an account? Sign in") }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Your account is stored in Firebase Auth. Your API keys stay " +
                    "encrypted on this phone and are never uploaded.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

/** Shown after email/password sign-up until the link is tapped. */
@Composable
fun VerifyEmailView(user: AuthUserInfo) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    fun run(block: suspend () -> String?, successNotice: String? = null) {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            val result = block()
            busy = false
            if (result != null) error = result
            else if (successNotice != null) notice = successNotice
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(Glass.backgroundGradient(dark)))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                "Stardive", fontSize = 34.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(18.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Glass.card(dark))
                    .border(1.dp, Glass.cardBorder(dark), RoundedCornerShape(16.dp))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Verify your email",
                    fontSize = 20.sp, fontWeight = FontWeight.SemiBold
                )
                Text(
                    "We sent a verification link to ${user.email ?: "your email"}. " +
                        "Tap it, then come back and tap I've verified.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center
                )
                if (error.isNotBlank()) {
                    Text(error, color = Glass.dangerRed,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center)
                }
                if (notice.isNotBlank()) {
                    Text(notice, color = Color(0xFF34C759),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center)
                }
                Button(
                    onClick = {
                        run(
                            { AuthController.reloadUser() },
                            successNotice = null
                        )
                        // If still unverified after reload, say so.
                        scope.launch {
                            kotlinx.coroutines.delay(600)
                            val current = AuthController.currentUserInfo()
                            if (current != null && !current.emailVerified && !busy) {
                                notice = ""
                                error = "Not verified yet — tap the link in your " +
                                    "inbox (check spam too), then try again."
                            }
                        }
                    },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Glass.accentBlue,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().height(54.dp)
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            color = Color.White,
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Icon(Icons.Filled.Check, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("I've verified", fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold)
                }
                TextButton(
                    onClick = {
                        run(
                            { AuthController.resendVerification() },
                            successNotice = "Verification email sent again."
                        )
                    },
                    enabled = !busy
                ) { Text("Resend verification email") }
                TextButton(
                    onClick = { run({ AuthController.signOut(context); null }) },
                    enabled = !busy
                ) {
                    Icon(Icons.Filled.Close, contentDescription = null,
                        tint = Glass.dangerRed, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sign out", color = Glass.dangerRed)
                }
            }
        }
    }
}

@Composable
private fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    show: Boolean,
    onToggleShow: () -> Unit,
    enabled: Boolean
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        visualTransformation = if (show) VisualTransformation.None
        else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            Text(
                if (show) "Hide" else "Show",
                color = Glass.accentBlue,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onToggleShow() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp)
    )
}
