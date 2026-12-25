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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nabin.stardive.shared.AgentUiState
import com.nabin.stardive.shared.FreeModels
import com.nabin.stardive.shared.StardiveSettings
import com.nabin.stardive.shared.AccessibilityHealthLogic
import com.nabin.stardive.shared.AccessibilityHealthState
import com.nabin.stardive.shared.AgentMode

/** Live permission/setup status, checked on every resume. */
data class SetupStatus(
    val microphone: Boolean,
    val accessibility: Boolean,
    val overlay: Boolean,
    val notifications: Boolean,
    val apiKey: Boolean,
    val accessibilityState: AccessibilityHealthState =
        AccessibilityHealthState.OFF
) {
    val complete: Boolean
        get() = microphone && accessibility && overlay && notifications && apiKey
}

data class SetupActions(
    val microphone: () -> Unit,
    val accessibility: () -> Unit,
    val overlay: () -> Unit,
    val notifications: () -> Unit,
    val apiKey: () -> Unit
)

/**
 * The main screen, mirroring the original ContentView: centred title with
 * a glass gear button, subtitle, cyan level bar, Actions + Voice input
 * pickers card, utterance bubbles, problem line, big Talk/Stop button.
 * Android adds the guided setup checklist (its permission equivalent of
 * the original's install/sign/trust steps) and a typed-command fallback.
 */
@Composable
fun ContentView(
    state: AgentUiState,
    settings: StardiveSettings,
    setup: SetupStatus,
    setupActions: SetupActions,
    onSettingsChange: (StardiveSettings) -> Unit,
    onOpenSettings: () -> Unit,
    onBrowseFreeModels: () -> Unit = {},
    onTalkToggle: () -> Unit,
    onRunText: (String) -> Unit
) {
    val dark = isSystemInDarkTheme()
    val busy = state.sessionActive || state.running || state.listening
    var typedCommand by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(Glass.backgroundGradient(dark)))
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 40.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "Stardive",
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (busy) {
                            state.doing.ifBlank { state.status }
                        } else {
                            "Tap Talk, then leave the app and speak."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    )
                }
                IconButton(
                    onClick = onOpenSettings,
                    enabled = !busy,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 20.dp)
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Glass.card(dark))
                        .border(1.dp, Glass.cardBorder(dark), CircleShape)
                ) {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = "Settings",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
            LevelBar(level = if (state.listening) state.level else 0f)
            Spacer(Modifier.height(20.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!setup.complete) {
                    SetupChecklist(setup, setupActions)
                }

                if (!settings.onboardingSeen) {
                    Column(
                        modifier = Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Glass.card(dark))
                            .border(1.dp, Glass.cardBorder(dark), RoundedCornerShape(16.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("See it work first", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                        Text(
                            "Demo mode needs no key and no network. It plans a scroll " +
                                "and clicks nothing in Dry-run. Then grant permissions, " +
                                "pick a model and add its key in Settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                onSettingsChange(settings.copy(
                                    provider = "demo",
                                    agentMode = AgentMode.DRY_RUN.id,
                                    onboardingSeen = true))
                                onRunText("scroll down")
                            }, shape = RoundedCornerShape(12.dp)) { Text("Run demo") }
                            TextButton(onClick = {
                                onSettingsChange(settings.copy(onboardingSeen = true))
                            }) { Text("Skip") }
                        }
                    }
                }

                ModelPickers(
                    settings = settings,
                    running = busy,
                    onSettingsChange = onSettingsChange,
                    onBrowseFreeModels = onBrowseFreeModels
                )

                state.utterances.forEach { text ->
                    Text(
                        text,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Glass.bubble(dark))
                            .padding(12.dp),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                if (busy && state.heard.isNotBlank() &&
                    state.heard != state.utterances.lastOrNull()
                ) {
                    Text(
                        state.heard,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                    )
                }
                if (state.countdown > 0) {
                    Text(
                        "⚠ ${state.countdownLabel} in ${state.countdown}s — tap Cancel on the pill to stop",
                        color = Color(0xFFFF9500),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                // Typed fallback (Android addition; voice is the main path).
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = typedCommand,
                        onValueChange = { typedCommand = it },
                        label = { Text("Or type a command") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    )
                    Button(
                        onClick = {
                            if (typedCommand.isNotBlank()) {
                                onRunText(typedCommand)
                                typedCommand = ""
                            }
                        },
                        enabled = typedCommand.isNotBlank() && !state.running,
                        shape = RoundedCornerShape(14.dp)
                    ) { Text("Run") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "Open Calculator and calculate five times five",
                        "Open Settings",
                        "Scroll down"
                    ).forEach { example ->
                        Text(
                            example,
                            style = MaterialTheme.typography.labelMedium,
                            color = Glass.accentBlue,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Glass.card(dark))
                                .border(1.dp, Glass.cardBorder(dark), RoundedCornerShape(50))
                                .clickable { typedCommand = example }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            if (state.lastError.isNotBlank()) {
                Text(
                    state.lastError,
                    color = Glass.dangerRed,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 6.dp)
                )
            }

            Button(
                onClick = onTalkToggle,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (busy) Glass.dangerRed else Glass.accentBlue,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 24.dp)
                    .height(58.dp)
            ) {
                Icon(
                    if (busy) Icons.Filled.Close else Icons.Filled.PlayArrow,
                    contentDescription = null
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (busy) "Stop" else "Talk",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun LevelBar(level: Float) {
    val dark = isSystemInDarkTheme()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 48.dp)
            .height(6.dp)
            .clip(RoundedCornerShape(50))
            .background(if (dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.10f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction = level.coerceIn(0.02f, 1f))
                .height(6.dp)
                .clip(RoundedCornerShape(50))
                .background(Glass.accentCyan)
        )
    }
}

/** Guided setup, step by step with live status — the Android equivalent
 *  of the original's sign/IPA/trust-developer installation guide. */
@Composable
fun SetupChecklist(setup: SetupStatus, actions: SetupActions) {
    val dark = isSystemInDarkTheme()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Glass.card(dark))
            .border(1.dp, Glass.cardBorder(dark), RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Set up Stardive", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        Text(
            "One install on Android — no second runner app. Grant these once:",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
        )
        SetupRow(
            1, "Microphone", "So Stardive can hear your commands.",
            setup.microphone, "Allow", actions.microphone
        )
        SetupRow(
            2, "Accessibility — “Stardive Agent”",
            when (setup.accessibilityState) {
                AccessibilityHealthState.RUNNING ->
                    "Running — reads the screen and taps, types and swipes for you."
                AccessibilityHealthState.ON_NOT_RUNNING ->
                    "Toggle is ON but the service stopped (malfunctioning). " +
                        "Toggle it off and back on; enable Autostart + " +
                        "Battery: No restrictions so HyperOS does not kill it."
                AccessibilityHealthState.OFF ->
                    "The runner: reads the screen and taps, types and swipes " +
                        "for you. " +
                        AccessibilityHealthLogic.guidance(setup.accessibilityState)
            },
            setup.accessibility,
            if (setup.accessibilityState ==
                AccessibilityHealthState.ON_NOT_RUNNING) "Fix: toggle off/on"
            else "Open settings",
            actions.accessibility
        )
        SetupRow(
            3, "Display over other apps",
            "Floating pill + agent cursor. Xiaomi/HyperOS: also allow pop-up windows while running in background (Settings → Apps → Stardive → Other permissions).",
            setup.overlay, "Allow", actions.overlay
        )
        SetupRow(
            4, "Notifications", "Shows while the agent is active.",
            setup.notifications, "Allow", actions.notifications
        )
        SetupRow(
            5, "OpenRouter API key",
            "Powers the action model. Stored in the Android Keystore.",
            setup.apiKey, "Add key", actions.apiKey
        )
    }
}

@Composable
private fun SetupRow(
    step: Int,
    title: String,
    subtitle: String,
    done: Boolean,
    buttonLabel: String,
    onClick: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(
                    if (done) Color(0xFF34C759) else Glass.accentBlue.copy(alpha = 0.18f)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (done) {
                Icon(
                    Icons.Filled.Check, contentDescription = "Done",
                    tint = Color.White, modifier = Modifier.size(16.dp)
                )
            } else {
                Text(
                    "$step", fontWeight = FontWeight.SemiBold,
                    color = Glass.accentBlue, fontSize = 13.sp
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium, fontSize = 15.sp)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
            )
        }
        if (!done) {
            TextButton(onClick = onClick) { Text(buttonLabel) }
        }
    }
}

/** Actions + Voice input pickers card, same as the original. */
@Composable
fun ModelPickers(
    settings: StardiveSettings,
    running: Boolean,
    onSettingsChange: (StardiveSettings) -> Unit,
    onBrowseFreeModels: () -> Unit = {}
) {
    val dark = isSystemInDarkTheme()
    var showingActions by remember { mutableStateOf(false) }
    var voiceMenuOpen by remember { mutableStateOf(false) }

    val actionTitle = if (settings.alwaysFreeModels &&
        settings.provider == "openrouter") {
        "Free: ${settings.effectiveModelChain().firstOrNull() ?: ""}"
    } else if (settings.provider != "openrouter") {
        "${com.nabin.stardive.shared.Providers.byId(settings.provider).label}: ${settings.effectiveModel()}"
    } else when (settings.modelMode) {
        StardiveSettings.MODE_AUTOMATIC -> "Automatic"
        StardiveSettings.MODE_CUSTOM ->
            settings.customModel.ifBlank { "Custom" }
        else -> StardiveSettings.presetName(settings.modelMode)
    }
    val voiceTitle = when (settings.voiceChoice) {
        StardiveSettings.VOICE_SONIOX -> "Soniox Realtime"
        StardiveSettings.VOICE_ANDROID -> "Android Speech"
        else -> "Automatic"
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Glass.card(dark))
                .border(1.dp, Glass.cardBorder(dark), RoundedCornerShape(16.dp))
                .padding(start = 16.dp, end = 8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clickable(enabled = !running) { showingActions = true },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Actions", modifier = Modifier.weight(1f), fontSize = 16.sp)
                Text(actionTitle, color = Glass.accentBlue, fontSize = 15.sp)
                Icon(
                    Icons.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.4f)
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.1f))
            Box {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clickable(enabled = !running) { voiceMenuOpen = true },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Voice input", modifier = Modifier.weight(1f), fontSize = 16.sp)
                    Text(voiceTitle, color = Glass.accentBlue, fontSize = 15.sp)
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.4f)
                    )
                }
                DropdownMenu(
                    expanded = voiceMenuOpen,
                    onDismissRequest = { voiceMenuOpen = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Automatic") },
                        onClick = {
                            onSettingsChange(
                                settings.copy(voiceChoice = StardiveSettings.VOICE_AUTOMATIC)
                            )
                            voiceMenuOpen = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Soniox Realtime") },
                        onClick = {
                            onSettingsChange(
                                settings.copy(voiceChoice = StardiveSettings.VOICE_SONIOX)
                            )
                            voiceMenuOpen = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Android Speech") },
                        onClick = {
                            onSettingsChange(
                                settings.copy(voiceChoice = StardiveSettings.VOICE_ANDROID)
                            )
                            voiceMenuOpen = false
                        }
                    )
                }
            }
        }
        // Mode picker (Freefall Dry-run/Background/Drive/Guide)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 4.dp)) {
            AgentMode.entries.forEach { m ->
                val selected = settings.agentMode == m.id
                Text(
                    m.label,
                    color = if (selected) Color.White else Glass.accentBlue,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clip(RoundedCornerShape(50))
                        .background(if (selected) Glass.accentBlue else Glass.card(dark))
                        .border(1.dp, Glass.cardBorder(dark), RoundedCornerShape(50))
                        .clickable(enabled = !running) {
                            onSettingsChange(settings.copy(agentMode = m.id))
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
        Text(
            AgentMode.fromId(settings.agentMode).blurb,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        Text(
            text = when {
                running -> "Stop the session to change models."
                settings.voiceChoice == StardiveSettings.VOICE_SONIOX ->
                    "Live transcription with your Soniox key."
                settings.voiceChoice == StardiveSettings.VOICE_ANDROID ->
                    "Android Speech uses on-device recognition when available."
                else ->
                    "Automatic uses Soniox when a key is available, otherwise Android Speech."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
            modifier = Modifier.padding(horizontal = 8.dp)
        )
    }

    if (showingActions) {
        ActionsPickerDialog(
            settings = settings,
            onBrowseFreeModels = {
                showingActions = false
                onBrowseFreeModels()
            },
            onDismiss = { showingActions = false },
            onPick = { updated ->
                onSettingsChange(updated)
                showingActions = false
            }
        )
    }
}

@Composable
private fun ActionsPickerDialog(
    settings: StardiveSettings,
    onBrowseFreeModels: () -> Unit = {},
    onDismiss: () -> Unit,
    onPick: (StardiveSettings) -> Unit
) {
    var customDraft by remember { mutableStateOf(settings.customModel) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Actions model") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onBrowseFreeModels) {
                    Text("Browse free models")
                }
                if (settings.alwaysFreeModels) {
                    Text("Always use free models is on — only :free models " +
                        "can run. Turn it off in Settings → Models for paid models.",
                        style = MaterialTheme.typography.bodySmall)
                    FreeModels.OPENROUTER_FREE_VISION.forEach { id ->
                        PickerRow(title = id, subtitle = "Free vision model",
                            selected = settings.providerModel == id) {
                            onPick(settings.copy(provider = "openrouter",
                                providerModel = id))
                        }
                    }
                }
                if (!settings.alwaysFreeModels)
                PickerRow(
                    title = "Automatic",
                    subtitle = "DeepSeek V4.1 Flash, then GPT-6.1 Terra if it fails",
                    selected = settings.modelMode == StardiveSettings.MODE_AUTOMATIC
                ) { onPick(settings.copy(modelMode = StardiveSettings.MODE_AUTOMATIC)) }
                if (!settings.alwaysFreeModels)
                StardiveSettings.PRESET_MODELS.forEach { id ->
                    PickerRow(
                        title = StardiveSettings.presetName(id),
                        subtitle = id,
                        selected = settings.modelMode == id
                    ) { onPick(settings.copy(modelMode = id)) }
                }
                Spacer(Modifier.height(6.dp))
                if (!settings.alwaysFreeModels) {
                OutlinedTextField(
                    value = customDraft,
                    onValueChange = { customDraft = it },
                    label = { Text("Custom OpenRouter model ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    onClick = {
                        onPick(
                            settings.copy(
                                modelMode = StardiveSettings.MODE_CUSTOM,
                                customModel = customDraft.trim()
                            )
                        )
                    },
                    enabled = customDraft.isNotBlank()
                ) { Text("Use custom model") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
private fun PickerRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(vertical = 8.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
            )
        }
        if (selected) {
            Icon(Icons.Filled.Check, contentDescription = "Selected", tint = Glass.accentBlue)
        }
    }
}
