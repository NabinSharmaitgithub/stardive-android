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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nabin.stardive.core.actionmodels.OpenRouterClient
import com.nabin.stardive.core.auth.AuthUserInfo
import androidx.compose.foundation.shape.CircleShape
import com.nabin.stardive.core.speech.SonioxRecognizer
import com.nabin.stardive.shared.DiagnosticEntry
import com.nabin.stardive.shared.SettingsStore
import com.nabin.stardive.shared.StardiveSettings
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Settings screen mirroring the original SettingsView form:
 * API Keys → Models → Safety → Diagnostics (Recent taps),
 * plus an Android section for platform-only controls.
 */
@Composable
fun SettingsView(
    settings: StardiveSettings,
    store: SettingsStore,
    setup: SetupStatus,
    setupActions: SetupActions,
    diagnostics: List<DiagnosticEntry>,
    lastError: String,
    authUser: AuthUserInfo?,
    onSignOut: () -> Unit,
    onSettingsChange: (StardiveSettings) -> Unit,
    onClearDiagnostics: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDone: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    var showingCountdownWarning by remember { mutableStateOf(false) }
    var showingRecentTaps by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(Glass.backgroundGradient(dark)))
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 36.dp, start = 8.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDone) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                }
                Text(
                    "Settings",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onDone) {
                    Icon(Icons.Filled.Check, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Done")
                }
            }

            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                // Account (required Firebase login)
                SettingsSection(
                    header = "Account",
                    footer = "Signed in with Firebase Auth. API keys stay on this phone."
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Glass.accentBlue),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                (authUser?.displayName?.firstOrNull()
                                    ?: authUser?.email?.firstOrNull()
                                    ?: '?').uppercase(),
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                authUser?.displayName?.takeIf { it.isNotBlank() }
                                    ?: "Stardive account",
                                fontWeight = FontWeight.Medium,
                                fontSize = 16.sp
                            )
                            Text(
                                authUser?.email ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onBackground
                                    .copy(alpha = 0.6f)
                            )
                            Text(
                                when {
                                    authUser?.isGoogle == true -> "Google account"
                                    authUser?.emailVerified == true -> "Email verified"
                                    else -> "Email not verified"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onBackground
                                    .copy(alpha = 0.6f)
                            )
                        }
                    }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.1f),
                        modifier = Modifier.padding(start = 72.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSignOut() }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Sign Out",
                            color = Glass.dangerRed,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // API Keys
                SettingsSection(
                    header = "API Keys",
                    footer = "🔒 Keys are stored in this phone's Android Keystore."
                ) {
                    OpenRouterKeyEditor(store = store, onOpenUrl = onOpenUrl)
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.1f),
                        modifier = Modifier.padding(start = 62.dp)
                    )
                    SonioxKeyEditor(store = store, onOpenUrl = onOpenUrl)
                }

                // Models
                SettingsSection(header = "Models", footer = null) {
                    ModelPickers(
                        settings = settings,
                        running = false,
                        onSettingsChange = onSettingsChange
                    )
                }

                // Safety
                SettingsSection(
                    header = "Safety",
                    footer = if (settings.skipCountdown) {
                        "Actions run without a countdown. Turn this off to restore the time to cancel."
                    } else {
                        "By default, Stardive gives you three seconds to cancel actions it identifies as risky."
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Skip action countdowns", modifier = Modifier.weight(1f))
                        Switch(
                            checked = settings.skipCountdown,
                            onCheckedChange = { skip ->
                                if (skip) {
                                    showingCountdownWarning = true
                                } else {
                                    onSettingsChange(settings.copy(skipCountdown = false))
                                }
                            }
                        )
                    }
                }

                // Diagnostics
                SettingsSection(header = "Diagnostics", footer = null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showingRecentTaps = !showingRecentTaps }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Recent taps", modifier = Modifier.weight(1f))
                        Icon(
                            if (showingRecentTaps) Icons.Filled.KeyboardArrowDown
                            else Icons.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.4f)
                        )
                    }
                    if (showingRecentTaps) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.1f)
                        )
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (lastError.isNotBlank()) {
                                Text(
                                    "Last error: $lastError",
                                    color = Glass.dangerRed,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (diagnostics.isEmpty()) {
                                Text(
                                    "No recent taps",
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                )
                            } else {
                                diagnostics.take(20).forEach { entry ->
                                    Text(
                                        "${entry.time}  ${entry.message}",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        color = if (entry.isError) Glass.dangerRed
                                        else MaterialTheme.colorScheme.onBackground
                                    )
                                }
                                Text(
                                    "Newest first. Up to 20 entries stay in memory until the app quits.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                )
                                TextButton(onClick = onClearDiagnostics) {
                                    Text("Clear tap history", color = Glass.dangerRed)
                                }
                            }
                        }
                    }
                }

                SettingsSection(header = "Privacy", footer = null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenPrivacy() }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Privacy policy", modifier = Modifier.weight(1f))
                        Icon(
                            Icons.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.4f)
                        )
                    }
                }

                // Android-only controls
                SettingsSection(
                    header = "Android",
                    footer = "Platform controls with no iOS equivalent."
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (!setup.complete) {
                            SetupChecklist(setup, setupActions)
                        } else {
                            Text(
                                "✓ Setup complete — microphone, accessibility, overlay, notifications and key are ready.",
                                color = Color(0xFF34C759),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        Text("Voice language", fontWeight = FontWeight.Medium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StardiveSettings.VOICE_LANGUAGES.forEach { lang ->
                                val selected = settings.voiceLanguage == lang
                                Text(
                                    lang,
                                    color = if (selected) Color.White else Glass.accentBlue,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            if (selected) Glass.accentBlue
                                            else Glass.card(dark)
                                        )
                                        .border(
                                            1.dp, Glass.cardBorder(dark),
                                            RoundedCornerShape(50)
                                        )
                                        .clickable {
                                            onSettingsChange(settings.copy(voiceLanguage = lang))
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }

                        Text(
                            "Max steps per command: ${settings.maxSteps}",
                            fontWeight = FontWeight.Medium
                        )
                        Slider(
                            value = settings.maxSteps.toFloat(),
                            onValueChange = {
                                onSettingsChange(settings.copy(maxSteps = it.roundToInt()))
                            },
                            valueRange = 5f..50f,
                            steps = 44
                        )

                        Text(
                            "Risky-action countdown: ${settings.countdownSeconds}s",
                            fontWeight = FontWeight.Medium
                        )
                        Slider(
                            value = settings.countdownSeconds.toFloat(),
                            onValueChange = {
                                onSettingsChange(
                                    settings.copy(countdownSeconds = it.roundToInt())
                                )
                            },
                            valueRange = 1f..10f,
                            steps = 8
                        )

                        ToggleRow(
                            "Spoken feedback",
                            settings.ttsEnabled
                        ) { onSettingsChange(settings.copy(ttsEnabled = it)) }
                        ToggleRow(
                            "Include screenshot for the model",
                            settings.includeScreenshot
                        ) { onSettingsChange(settings.copy(includeScreenshot = it)) }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showingCountdownWarning) {
        AlertDialog(
            onDismissRequest = { showingCountdownWarning = false },
            icon = { Icon(Icons.Filled.Warning, contentDescription = null) },
            title = { Text("Skip action countdowns?") },
            text = {
                Text(
                    "Stardive can send messages, post, make payments, or delete items " +
                        "immediately, even if it misunderstands you. You won't have time " +
                        "to cancel. This stays on until you turn it off."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSettingsChange(settings.copy(skipCountdown = true))
                        showingCountdownWarning = false
                    }
                ) { Text("Skip Countdowns", color = Glass.dangerRed) }
            },
            dismissButton = {
                TextButton(onClick = { showingCountdownWarning = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SettingsSection(
    header: String,
    footer: String?,
    content: @Composable () -> Unit
) {
    val dark = isSystemInDarkTheme()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            header.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
            modifier = Modifier.padding(start = 8.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Glass.card(dark))
                .border(1.dp, Glass.cardBorder(dark), RoundedCornerShape(16.dp))
                .padding(vertical = 6.dp)
        ) { content() }
        if (footer != null) {
            Text(
                footer,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** OpenRouter key row + editor, mirroring the original ProviderRow/KeyEditor. */
@Composable
private fun OpenRouterKeyEditor(store: SettingsStore, onOpenUrl: (String) -> Unit) {
    ProviderKeyEditor(
        providerName = "OpenRouter",
        subtitle = "Actions and voice input",
        badge = "OR",
        badgeColor = Glass.accentBlue,
        editorFooter = "OpenRouter powers actions and can also transcribe your voice.",
        getKeyUrl = "https://openrouter.ai/settings/keys",
        hasKey = { store.hasApiKey() },
        saveKey = { store.saveApiKey(it) },
        readKey = { store.apiKey() },
        clearKey = { store.clearApiKey() },
        testConnection = { key ->
            runCatching { OpenRouterClient.testConnection(key) }
                .fold(
                    onSuccess = { true to it },
                    onFailure = { false to (it.message ?: "Connection failed") }
                )
        },
        onOpenUrl = onOpenUrl
    )
}

/** Soniox key row + editor, identical pattern (original: "Optional live transcription"). */
@Composable
private fun SonioxKeyEditor(store: SettingsStore, onOpenUrl: (String) -> Unit) {
    ProviderKeyEditor(
        providerName = "Soniox",
        subtitle = "Optional live transcription",
        badge = "Sx",
        badgeColor = Color(0xFF5856D6),
        editorFooter = "Soniox transcribes as you speak. Without a key, " +
            "Automatic uses Android Speech.",
        getKeyUrl = "https://console.soniox.com/",
        hasKey = { store.hasSonioxKey() },
        saveKey = { store.saveSonioxKey(it) },
        readKey = { store.sonioxKey() },
        clearKey = { store.clearSonioxKey() },
        testConnection = { key ->
            val result = SonioxRecognizer.testConnection(key)
            result.accepted to result.message
        },
        onOpenUrl = onOpenUrl
    )
}

@Composable
private fun ProviderKeyEditor(
    providerName: String,
    subtitle: String,
    badge: String,
    badgeColor: Color,
    editorFooter: String,
    getKeyUrl: String,
    hasKey: () -> Boolean,
    saveKey: (String) -> Unit,
    readKey: () -> String?,
    clearKey: () -> Unit,
    testConnection: suspend (String) -> Pair<Boolean, String>,
    onOpenUrl: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(hasKey()) }
    var expanded by remember { mutableStateOf(false) }
    var replacing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testOk by remember { mutableStateOf(false) }
    var confirmingRemoval by remember { mutableStateOf(false) }

    val editing = !saved || replacing
    val cleaned = draft.trim().takeIf { it.isNotBlank() && !it.contains(' ') }

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(badgeColor),
                contentAlignment = Alignment.Center
            ) {
                Text(badge, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(providerName, fontSize = 16.sp)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                )
            }
            if (saved) {
                Icon(
                    Icons.Filled.Check, contentDescription = null,
                    tint = Color(0xFF34C759), modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("Saved", color = Color(0xFF34C759))
            } else {
                Text("Add", color = Glass.accentBlue)
            }
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowDown
                else Icons.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.4f)
            )
        }

        if (expanded) {
            HorizontalDivider(color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.1f))
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (editing) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it; testResult = null },
                        label = {
                            Text(if (replacing) "New API key" else "Paste API key")
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (draft.isNotBlank() && cleaned == null) {
                        Text(
                            "Enter a single key without spaces.",
                            color = Glass.dangerRed,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Button(
                        onClick = {
                            cleaned?.let {
                                saveKey(it)
                                saved = true
                                replacing = false
                                draft = ""
                                testResult = null
                            }
                        },
                        enabled = cleaned != null,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (replacing) "Save Replacement" else "Save Key") }
                    if (replacing) {
                        TextButton(onClick = { replacing = false; draft = "" }) {
                            Text("Cancel Replacement")
                        }
                    }
                    Text(
                        if (replacing) {
                            "The saved key stays in use until you save its replacement."
                        } else {
                            editorFooter
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                    )
                } else {
                    Text("✓ Saved in Keystore", color = Color(0xFF34C759))
                    TextButton(onClick = { replacing = true; testResult = null }) {
                        Text("Replace Key")
                    }
                }

                Button(
                    onClick = {
                        val key = if (editing) cleaned else readKey()
                        if (key.isNullOrBlank()) {
                            testResult = "Couldn't read the key. Reopen Settings and try again."
                            testOk = false
                        } else {
                            testing = true
                            testResult = null
                            scope.launch {
                                val (ok, message) = testConnection(key)
                                testOk = ok
                                testResult = message
                                testing = false
                            }
                        }
                    },
                    enabled = !testing && (!editing || cleaned != null),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (testing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Test Connection")
                }
                testResult?.let { result ->
                    Text(
                        result,
                        color = if (testOk) Color(0xFF34C759) else Color(0xFFFF9500),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Text(
                    "Checks the key with $providerName without sending audio or screenshots.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                )

                TextButton(onClick = { onOpenUrl(getKeyUrl) }) {
                    Text("Get API key from $providerName ↗")
                }
                if (!editing) {
                    TextButton(onClick = { confirmingRemoval = true }) {
                        Text("Remove Key", color = Glass.dangerRed)
                    }
                }
            }
        }
    }

    if (confirmingRemoval) {
        AlertDialog(
            onDismissRequest = { confirmingRemoval = false },
            title = { Text("Remove $providerName key?") },
            text = {
                Text(
                    "This deletes the key from this phone. " +
                        "It won't revoke it at $providerName."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        clearKey()
                        saved = false
                        replacing = false
                        draft = ""
                        confirmingRemoval = false
                    }
                ) { Text("Remove", color = Glass.dangerRed) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingRemoval = false }) { Text("Cancel") }
            }
        )
    }
}
