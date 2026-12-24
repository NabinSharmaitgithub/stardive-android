package com.nabin.stardive

import com.nabin.stardive.core.auth.AuthErrors
import com.nabin.stardive.core.auth.AuthGate
import com.nabin.stardive.core.auth.AuthUserInfo
import com.nabin.stardive.core.auth.GateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthGateTest {

    private fun user(
        verified: Boolean,
        providers: List<String>
    ) = AuthUserInfo(
        uid = "u1",
        email = "nabin@example.com",
        displayName = "Nabin",
        photoUrl = null,
        emailVerified = verified,
        providers = providers
    )

    @Test
    fun signedOutIsBlocked() {
        assertEquals(GateState.SIGNED_OUT, AuthGate.evaluate(null))
        assertFalse(AuthGate.isAllowed(null))
        assertEquals(
            AuthGate.SIGN_IN_REQUIRED_MESSAGE, AuthGate.blockedMessage(null)
        )
    }

    @Test
    fun unverifiedPasswordAccountMustVerify() {
        val u = user(verified = false, providers = listOf("password"))
        assertEquals(GateState.NEEDS_VERIFICATION, AuthGate.evaluate(u))
        assertFalse(AuthGate.isAllowed(u))
        assertEquals(
            AuthGate.VERIFY_REQUIRED_MESSAGE, AuthGate.blockedMessage(u)
        )
    }

    @Test
    fun verifiedPasswordAccountIsAllowed() {
        val u = user(verified = true, providers = listOf("password"))
        assertEquals(GateState.ALLOWED, AuthGate.evaluate(u))
        assertTrue(AuthGate.isAllowed(u))
        assertNull(AuthGate.blockedMessage(u))
    }

    @Test
    fun googleAccountIsAllowedWithoutEmailFlag() {
        // Google accounts arrive verified even if the flag lags.
        val u = user(verified = false, providers = listOf("google.com"))
        assertEquals(GateState.ALLOWED, AuthGate.evaluate(u))
    }

    @Test
    fun linkedGooglePlusPasswordIsAllowed() {
        val u = user(
            verified = false,
            providers = listOf("password", "google.com")
        )
        assertEquals(GateState.ALLOWED, AuthGate.evaluate(u))
    }

    @Test
    fun signOutReturnsToGate() {
        // Session state machine: allowed -> (sign out) -> signed out,
        // which is what stops Talk and shows the login screen.
        var current: AuthUserInfo? = user(true, listOf("password"))
        assertTrue(AuthGate.isAllowed(current))
        current = null // AuthController.signOut clears the user
        assertEquals(GateState.SIGNED_OUT, AuthGate.evaluate(current))
        assertFalse(AuthGate.isAllowed(current))
    }

    @Test
    fun friendlyErrorMapping() {
        assertTrue(AuthErrors.friendly("ERROR_WRONG_PASSWORD")
            .contains("Wrong email or password"))
        assertTrue(AuthErrors.friendly("ERROR_USER_NOT_FOUND")
            .contains("Create account"))
        assertTrue(AuthErrors.friendly("ERROR_EMAIL_ALREADY_IN_USE")
            .contains("already has an account"))
        assertTrue(AuthErrors.friendly("ERROR_WEAK_PASSWORD")
            .contains("at least 6"))
        assertTrue(AuthErrors.friendly("ERROR_NETWORK_REQUEST_FAILED")
            .contains("No connection"))
        assertTrue(AuthErrors.friendly("ERROR_TOO_MANY_REQUESTS")
            .contains("Too many tries"))
        assertEquals(
            "raw fallback", AuthErrors.friendly("ERROR_WHATEVER", "raw fallback")
        )
        assertTrue(AuthErrors.friendly(null, null).isNotBlank())
    }

    @Test
    fun localValidation() {
        assertNull(AuthErrors.validateEmailPassword("a@b.com", "secret"))
        assertTrue(AuthErrors.validateEmailPassword("not-an-email", "secret") != null)
        assertTrue(AuthErrors.validateEmailPassword("a@b.com", "") != null)
        assertTrue(
            AuthErrors.validateEmailPassword(
                "a@b.com", "123", "123", requireStrongPassword = true
            ) != null
        )
        assertTrue(
            AuthErrors.validateEmailPassword("a@b.com", "secret1", "secret2") != null
        )
        assertNull(
            AuthErrors.validateEmailPassword(
                "a@b.com", "secret1", "secret1", requireStrongPassword = true
            )
        )
    }
}
