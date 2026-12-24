package com.nabin.stardive.core.auth

/**
 * Pure login-gate logic (no Firebase types) so it is unit-testable.
 *
 * Nabin's addition over the original (which has no account): login is
 * required before Talk. Email/password accounts must also verify their
 * email; Google accounts arrive verified.
 */
data class AuthUserInfo(
    val uid: String,
    val email: String?,
    val displayName: String?,
    val photoUrl: String?,
    val emailVerified: Boolean,
    /** Firebase provider ids, e.g. "password", "google.com". */
    val providers: List<String>
) {
    val isGoogle: Boolean get() = providers.contains("google.com")
    val isPassword: Boolean get() = providers.contains("password")
}

enum class GateState {
    /** No signed-in user: show Sign in. */
    SIGNED_OUT,

    /** Signed in with email/password but email not verified yet. */
    NEEDS_VERIFICATION,

    /** Signed in (and verified where required): Talk is unlocked. */
    ALLOWED
}

object AuthGate {
    fun evaluate(user: AuthUserInfo?): GateState = when {
        user == null -> GateState.SIGNED_OUT
        // Google accounts are verified by Google; only password
        // accounts need the verification-email step.
        user.isPassword && !user.emailVerified && !user.isGoogle ->
            GateState.NEEDS_VERIFICATION
        else -> GateState.ALLOWED
    }

    fun isAllowed(user: AuthUserInfo?): Boolean =
        evaluate(user) == GateState.ALLOWED

    const val SIGN_IN_REQUIRED_MESSAGE =
        "Sign in first — Stardive needs your account before Talk."
    const val VERIFY_REQUIRED_MESSAGE =
        "Verify your email first — check your inbox for the Stardive link."

    fun blockedMessage(user: AuthUserInfo?): String? = when (evaluate(user)) {
        GateState.SIGNED_OUT -> SIGN_IN_REQUIRED_MESSAGE
        GateState.NEEDS_VERIFICATION -> VERIFY_REQUIRED_MESSAGE
        GateState.ALLOWED -> null
    }
}

/** Maps Firebase Auth error codes to friendly, original-style text. */
object AuthErrors {
    fun friendly(errorCode: String?, rawMessage: String? = null): String =
        when (errorCode) {
            "ERROR_INVALID_EMAIL" ->
                "That email address doesn't look right."
            "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL" ->
                "Wrong email or password. Try again, or tap Forgot password."
            "ERROR_USER_NOT_FOUND" ->
                "No account with that email yet. Tap Create account."
            "ERROR_USER_DISABLED" ->
                "This account has been disabled."
            "ERROR_EMAIL_ALREADY_IN_USE" ->
                "That email already has an account. Sign in instead."
            "ERROR_WEAK_PASSWORD" ->
                "Password is too weak — use at least 6 characters."
            "ERROR_TOO_MANY_REQUESTS" ->
                "Too many tries. Wait a bit, then try again."
            "ERROR_NETWORK_REQUEST_FAILED" ->
                "No connection. Check your internet and try again."
            "ERROR_OPERATION_NOT_ALLOWED" ->
                "This sign-in method isn't enabled yet. Try another way."
            "ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL" ->
                "That email already uses a different sign-in method. " +
                    "Sign in with your password instead."
            "ERROR_REQUIRES_RECENT_LOGIN" ->
                "Please sign in again to do that."
            "ERROR_CREDENTIAL_ALREADY_IN_USE" ->
                "That Google account is already linked to another Stardive account."
            else -> rawMessage?.takeIf { it.isNotBlank() }
                ?: "Something went wrong. Try again."
        }

    /** Local validation before any network call. Null means valid. */
    fun validateEmailPassword(
        email: String,
        password: String,
        confirmPassword: String? = null,
        requireStrongPassword: Boolean = false
    ): String? {
        val trimmed = email.trim()
        if (trimmed.isEmpty() || !trimmed.contains("@") ||
            !trimmed.substringAfter("@").contains(".")
        ) {
            return "Enter a valid email address."
        }
        if (password.isEmpty()) return "Enter your password."
        if (requireStrongPassword && password.length < 6) {
            return "Password is too weak — use at least 6 characters."
        }
        if (confirmPassword != null && password != confirmPassword) {
            return "Passwords don't match."
        }
        return null
    }
}
