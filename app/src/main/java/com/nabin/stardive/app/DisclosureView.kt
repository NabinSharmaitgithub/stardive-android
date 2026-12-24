package com.nabin.stardive.app

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Prominent disclosure shown BEFORE the user is sent to Accessibility
 * settings (Google Play Accessibility API policy). It states exactly
 * what the service reads, what leaves the phone, and that actions only
 * happen on the user's own voice command. The user must explicitly tap
 * "I understand and agree" — declining never opens Settings.
 */
@Composable
fun AccessibilityDisclosureDialog(
    onConsent: () -> Unit,
    onDecline: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDecline,
        title = { Text("How Stardive uses Accessibility") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Stardive's core feature is operating other apps by voice. " +
                        "To do that, the \"Stardive Agent\" accessibility service:\n\n" +
                        "• Reads the text and buttons on your screen, and takes a " +
                        "screenshot, only while a command you started is running.\n" +
                        "• Sends that screen text, the screenshot and your spoken " +
                        "command to the AI model you chose on OpenRouter, using " +
                        "your own API key, so the model can decide the next tap.\n" +
                        "• If you add a Soniox key, your voice audio is streamed to " +
                        "Soniox for transcription. Otherwise Android speech " +
                        "recognition is used.\n" +
                        "• Taps, types and swipes only as part of a command you " +
                        "spoke. It never acts on its own, and risky actions " +
                        "(send, post, pay, delete) wait for a cancel countdown.\n\n" +
                        "Your API keys stay encrypted on this phone and are never " +
                        "uploaded. Stardive does not collect or sell your data, " +
                        "and there are no ads or analytics.\n\n" +
                        "You can stop a command any time from the floating pill, " +
                        "and turn the service off any time in Android Settings."
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConsent) { Text("I understand and agree") }
        },
        dismissButton = {
            TextButton(onClick = onDecline) { Text("Not now") }
        }
    )
}

/** In-app privacy summary; full policy is docs/privacy-policy.md. */
@Composable
fun PrivacyView(onDone: () -> Unit) {
    val dark = isSystemInDarkTheme()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(Glass.backgroundGradient(dark)))
    ) {
        Row(
            modifier = Modifier.padding(top = 36.dp, start = 8.dp, end = 16.dp)
        ) {
            IconButton(onClick = onDone) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                "Privacy",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            PrivacyParagraph(
                "Account",
                "Login is required. Your email address (and name/photo if " +
                    "you use Google sign-in) is stored by Firebase " +
                    "Authentication to sign you in. Nothing else is stored " +
                    "in the cloud by Stardive."
            )
            PrivacyParagraph(
                "Voice",
                "While a Talk session is running, your voice is transcribed " +
                    "by Android speech recognition, or streamed to Soniox if " +
                    "you saved a Soniox key and selected it. Audio is not " +
                    "recorded or kept by Stardive."
            )
            PrivacyParagraph(
                "Screen content",
                "While a command you started is running, the accessibility " +
                    "service reads on-screen text and may take a screenshot. " +
                    "That content and your command are sent to the model you " +
                    "chose on OpenRouter using your own API key. It is not " +
                    "sent anywhere else and not kept by Stardive."
            )
            PrivacyParagraph(
                "API keys",
                "Your OpenRouter and Soniox keys are encrypted with the " +
                    "Android Keystore and stay on this phone."
            )
            PrivacyParagraph(
                "No ads or analytics",
                "Stardive has no advertising, no analytics and no tracking."
            )
            PrivacyParagraph(
                "Your control",
                "Stop any command from the floating pill. Turn off the " +
                    "accessibility service, overlay, microphone or " +
                    "notifications any time in Android Settings. Sign out in " +
                    "Settings → Account."
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun PrivacyParagraph(title: String, body: String) {
    Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
    Spacer(Modifier.height(4.dp))
    Text(body, style = MaterialTheme.typography.bodyMedium)
    Spacer(Modifier.height(16.dp))
}
