package com.nabin.stardive.core.auth

import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import com.nabin.stardive.core.agentloop.AgentController
import com.nabin.stardive.core.speech.TalkSession
import com.nabin.stardive.shared.DiagnosticsLog
import com.nabin.stardive.widgets.OverlayService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest
import java.util.UUID

/**
 * Firebase Auth wrapper: required login before Talk (Nabin's addition;
 * the original has no account). Session persists across reopen via
 * Firebase's own storage. API keys are never involved here — they stay
 * in the Android Keystore on this phone.
 *
 * Project: stardive-android-nabin (app/google-services.json).
 */
object AuthController {
    private const val TAG = "StardiveAuth"

    private val _user = MutableStateFlow<AuthUserInfo?>(null)
    val user: StateFlow<AuthUserInfo?> = _user.asStateFlow()

    private var listener: FirebaseAuth.AuthStateListener? = null

    private fun auth(): FirebaseAuth? = try {
        FirebaseAuth.getInstance()
    } catch (e: IllegalStateException) {
        // FirebaseApp not initialised (shouldn't happen with the
        // google-services plugin; guard so Talk fails closed).
        Log.w(TAG, "Firebase not initialised", e)
        null
    }

    /** Call once from MainActivity. Safe to call again. */
    fun init(context: Context) {
        try {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Firebase init failed", e)
        }
        val firebaseAuth = auth() ?: return
        _user.value = firebaseAuth.currentUser?.toInfo()
        if (listener == null) {
            val l = FirebaseAuth.AuthStateListener { fa ->
                _user.value = fa.currentUser?.toInfo()
            }
            listener = l
            firebaseAuth.addAuthStateListener(l)
        }
    }

    /** Synchronous gate check used by TalkSession / AgentController. */
    fun currentUserInfo(): AuthUserInfo? =
        _user.value ?: auth()?.currentUser?.toInfo().also { _user.value = it }

    fun isAllowed(): Boolean = AuthGate.isAllowed(currentUserInfo())

    fun blockedMessage(): String? = AuthGate.blockedMessage(currentUserInfo())

    private fun FirebaseUser.toInfo(): AuthUserInfo = AuthUserInfo(
        uid = uid,
        email = email,
        displayName = displayName,
        photoUrl = photoUrl?.toString(),
        emailVerified = isEmailVerified,
        providers = providerData.map { it.providerId }
    )

    private fun refresh() {
        _user.value = auth()?.currentUser?.toInfo()
    }

    private fun friendly(e: Exception): String = when (e) {
        is FirebaseAuthException -> AuthErrors.friendly(e.errorCode, e.message)
        else -> AuthErrors.friendly(null, e.message)
    }

    /** Returns null on success, friendly error text on failure. */
    suspend fun signIn(email: String, password: String): String? {
        val firebaseAuth = auth() ?: return "Sign-in isn't available right now."
        return try {
            firebaseAuth.signInWithEmailAndPassword(email.trim(), password).await()
            refresh()
            DiagnosticsLog.log("Signed in")
            null
        } catch (e: Exception) {
            friendly(e)
        }
    }

    /**
     * Create account + send verification email. The gate then holds
     * the user on the verify screen until the link is tapped.
     */
    suspend fun createAccount(
        name: String,
        email: String,
        password: String
    ): String? {
        val firebaseAuth = auth() ?: return "Sign-up isn't available right now."
        return try {
            val result = firebaseAuth
                .createUserWithEmailAndPassword(email.trim(), password).await()
            val user = result.user
            if (user != null && name.isNotBlank()) {
                runCatching {
                    user.updateProfile(
                        UserProfileChangeRequest.Builder()
                            .setDisplayName(name.trim()).build()
                    ).await()
                }
            }
            user?.sendEmailVerification()?.await()
            refresh()
            DiagnosticsLog.log("Account created; verification email sent")
            null
        } catch (e: Exception) {
            friendly(e)
        }
    }

    suspend fun sendPasswordReset(email: String): String? {
        val firebaseAuth = auth() ?: return "Password reset isn't available right now."
        return try {
            firebaseAuth.sendPasswordResetEmail(email.trim()).await()
            null
        } catch (e: Exception) {
            friendly(e)
        }
    }

    suspend fun resendVerification(): String? {
        val user = auth()?.currentUser ?: return AuthGate.SIGN_IN_REQUIRED_MESSAGE
        return try {
            user.sendEmailVerification().await()
            null
        } catch (e: Exception) {
            friendly(e)
        }
    }

    /** Reload the user (after tapping the verification link). */
    suspend fun reloadUser(): String? {
        val user = auth()?.currentUser ?: return AuthGate.SIGN_IN_REQUIRED_MESSAGE
        return try {
            user.reload().await()
            refresh()
            null
        } catch (e: Exception) {
            friendly(e)
        }
    }

    /**
     * Continue with Google via Credential Manager (current flow).
     * Needs the web client ID generated by the google-services plugin
     * (default_web_client_id) once the Google provider + SHA
     * fingerprints are set up; without it, fails with a clear message
     * instead of crashing.
     */
    suspend fun signInWithGoogle(context: Context): String? {
        val firebaseAuth = auth() ?: return "Sign-in isn't available right now."
        val webClientId = webClientId(context)
            ?: return "Google sign-in isn't set up yet. " +
                "Sign in with email, or try again later."
        return try {
            val rawNonce = UUID.randomUUID().toString()
            val hashedNonce = MessageDigest.getInstance("SHA-256")
                .digest(rawNonce.toByteArray())
                .joinToString("") { "%02x".format(it) }
            val option = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(webClientId)
                .setNonce(hashedNonce)
                .setAutoSelectEnabled(false)
                .build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(option)
                .build()
            val credential = CredentialManager.create(context)
                .getCredential(context, request).credential
            if (credential !is CustomCredential ||
                credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                return "Google sign-in didn't return an account. Try email instead."
            }
            val googleCredential = GoogleIdTokenCredential.createFrom(credential.data)
            val firebaseCredential = GoogleAuthProvider
                .getCredential(googleCredential.idToken, null)
            firebaseAuth.signInWithCredential(firebaseCredential).await()
            refresh()
            DiagnosticsLog.log("Signed in with Google")
            null
        } catch (e: GetCredentialCancellationException) {
            "Google sign-in was cancelled."
        } catch (e: NoCredentialException) {
            "No Google account found on this phone. Sign in with email instead."
        } catch (e: GetCredentialException) {
            AuthErrors.friendly(null, e.message)
        } catch (e: Exception) {
            friendly(e)
        }
    }

    private fun webClientId(context: Context): String? {
        // Generated by the google-services plugin only when an OAuth
        // web client exists, so look it up dynamically.
        val resId = context.resources.getIdentifier(
            "default_web_client_id", "string", context.packageName
        )
        if (resId == 0) return null
        return context.getString(resId).takeIf { it.isNotBlank() }
    }

    /**
     * Sign out everywhere it matters: stop any Talk session/agent and
     * hide the pill first, then Firebase + Credential Manager state.
     * The auth listener flips the UI back to the login gate.
     */
    suspend fun signOut(context: Context) {
        runCatching { TalkSession.stopSession("Signed out") }
        runCatching { AgentController.stop(context, "Signed out") }
        runCatching { OverlayService.stop(context) }
        auth()?.signOut()
        runCatching {
            CredentialManager.create(context)
                .clearCredentialState(ClearCredentialStateRequest())
        }
        refresh()
        DiagnosticsLog.log("Signed out")
    }
}
