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
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import com.nabin.stardive.core.actionmodels.ProviderClient
import com.nabin.stardive.shared.AgentMode
import com.nabin.stardive.shared.CursorSize
import com.nabin.stardive.shared.CursorStyle
import com.nabin.stardive.shared.FreeModels
import com.nabin.stardive.shared.ProviderFailover
import com.nabin.stardive.shared.Providers
import com.nabin.stardive.shared.SessionLog
import androidx.compose.ui.platform.LocalContext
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
    onBrowseFreeModels: () -> Unit = {},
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
                    Providers.ALL.filter { it.needsKey }.forEach { spec ->
                        ProviderKeyEditor(
                            providerName = spec.label,
                            subtitle = if (spec.id == settings.provider) "Selected provider" else "Planner model",
                            badge = spec.badge,
                            badgeColor = Glass.accentBlue,
                            editorFooter = if (spec.id == "nvidia")
                                "NVIDIA NIM key (starts nvapi-). Stored in the Android Keystore. Default model is vision-capable; edit it in Models below."
                            else "Key for ${spec.label}. Stored in the Android Keystore.",
                            getKeyUrl = spec.getKeyUrl,
                            hasKey = { store.hasProviderKey(spec.id) },
                            saveKey = { store.saveProviderKey(spec.id, it) },
                            readKey = { store.providerKey(spec.id) },
                            clearKey = { store.clearProviderKey(spec.id) },
                            testConnection = { key ->
                                runCatching {
                                    ProviderClient.testConnection(
                                        spec,
                                        if (spec.id == settings.provider) settings.effectiveBaseUrl()
                                        else spec.defaultBaseUrl,
                                        key, settings.effectiveModel())
                                }.fold(onSuccess = { true to it },
                                    onFailure = { false to ProviderFailover.plainMessage(
                                        spec.label,
                                        (it as? com.nabin.stardive.core.actionmodels.ProviderException)
                                            ?.statusCode ?: 0, it.message) })
                            },
                            onOpenUrl = onOpenUrl
                        )
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.1f),
                            modifier = Modifier.padding(start = 62.dp)
                        )
                    }
                    SonioxKeyEditor(store = store, onOpenUrl = onOpenUrl)
                }

                // Models
                SettingsSection(
                    header = "Models",
                    footer = "Always use free models is on by default: OpenRouter :free models, Gemini Flash free tier, NVIDIA free (rate-limited ~40/min), local models and Demo. Paid providers are blocked until you turn it off. Free tiers are rate-limited and providers may use free-tier traffic to improve their models. Keys are still yours (BYO)."
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        var freeNotice by remember { mutableStateOf<String?>(null) }
                        ToggleRow("Always use free models", settings.alwaysFreeModels) { on ->
                            if (on) {
                                val route = FreeModels.enforce(settings.provider,
                                    settings.effectiveModelChain().firstOrNull()
                                        ?: settings.effectiveModel(),
                                    settings.effectiveBaseUrl()) {
                                    store.hasProviderKey(it)
                                }
                                freeNotice = route.notice
                                onSettingsChange(settings.copy(
                                    alwaysFreeModels = true,
                                    provider = route.provider,
                                    providerModel = if (route.switched) route.model
                                        else settings.providerModel))
                            } else {
                                freeNotice = null
                                onSettingsChange(settings.copy(alwaysFreeModels = false))
                            }
                        }
                        if (settings.alwaysFreeModels) {
                            Text("Only free routes can run. Paid providers are " +
                                "blocked in this picker and in the agent itself.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onBackground
                                    .copy(alpha = 0.6f))
                        }
                        TextButton(onClick = onBrowseFreeModels) {
                            Text("Browse free models")
                        }
                        freeNotice?.let {
                            Text(it, color = Glass.accentBlue,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        var providerMenu by remember { mutableStateOf(false) }
                        Box {
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .clickable { providerMenu = true }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Provider", modifier = Modifier.weight(1f))
                                Text(Providers.byId(settings.provider).label,
                                    color = Glass.accentBlue)
                                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null)
                            }
                            DropdownMenu(expanded = providerMenu,
                                onDismissRequest = { providerMenu = false }) {
                                Providers.ALL.forEach { spec ->
                                    val allowed = !settings.alwaysFreeModels ||
                                        FreeModels.providerCanBeFree(spec.id,
                                            settings.effectiveBaseUrl())
                                    DropdownMenuItem(
                                        text = {
                                            Text(spec.label + if (settings.alwaysFreeModels)
                                                " — ${FreeModels.providerNote(spec.id)}" else "")
                                        },
                                        enabled = allowed,
                                        onClick = {
                                            val model = when {
                                                !settings.alwaysFreeModels ->
                                                    settings.providerModel
                                                spec.id == "openrouter" &&
                                                    !FreeModels.isFree("openrouter",
                                                        settings.providerModel) ->
                                                    FreeModels.OPENROUTER_FREE_VISION.first()
                                                spec.id == "gemini" &&
                                                    !FreeModels.isFree("gemini",
                                                        settings.providerModel) ->
                                                    FreeModels.GEMINI_FREE.first()
                                                else -> settings.providerModel
                                            }
                                            onSettingsChange(settings.copy(
                                                provider = spec.id, providerModel = model))
                                            providerMenu = false
                                        })
                                }
                            }
                        }
                        OutlinedTextField(
                            value = settings.providerModel,
                            onValueChange = {
                                val parsed = Providers.parseVendorModel(it)
                                if (parsed != null) {
                                    onSettingsChange(settings.copy(
                                        provider = parsed.first, providerModel = parsed.second))
                                } else {
                                    onSettingsChange(settings.copy(providerModel = it))
                                }
                            },
                            label = { Text("Model (or vendor:model)") },
                            placeholder = { Text(Providers.byId(settings.provider).defaultModel) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (settings.alwaysFreeModels &&
                            settings.providerModel.isNotBlank() &&
                            !FreeModels.isFree(settings.provider,
                                settings.providerModel, settings.effectiveBaseUrl())) {
                            Text(FreeModels.blockMessage(settings.provider,
                                settings.providerModel),
                                color = Glass.dangerRed,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (settings.alwaysFreeModels &&
                            settings.provider == "openrouter") {
                            Text("Free vision models (tap to use; any :free model works):",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onBackground
                                    .copy(alpha = 0.6f))
                            FreeModels.OPENROUTER_FREE_VISION.forEach { m ->
                                Text(m, color = Glass.accentBlue,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.clickable {
                                        onSettingsChange(settings.copy(providerModel = m))
                                    }.padding(vertical = 2.dp))
                            }
                        }
                        if (settings.alwaysFreeModels &&
                            settings.provider == "gemini") {
                            FreeModels.GEMINI_FREE.forEach { m ->
                                Text("$m (free tier)", color = Glass.accentBlue,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.clickable {
                                        onSettingsChange(settings.copy(providerModel = m))
                                    }.padding(vertical = 2.dp))
                            }
                        }
                        OutlinedTextField(
                            value = settings.customBaseUrl,
                            onValueChange = {
                                onSettingsChange(settings.copy(customBaseUrl = it))
                            },
                            label = { Text("Custom base URL (optional)") },
                            placeholder = {
                                Text(Providers.byId(settings.provider).defaultBaseUrl
                                    .ifBlank { "http://192.168.1.10:11434/v1" })
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Providers.baseUrlError(settings.effectiveBaseUrl())
                            ?.takeIf { settings.provider != "demo" }
                            ?.let {
                                Text(it, color = Glass.dangerRed,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        Text("Mode", fontWeight = FontWeight.Medium)
                        AgentMode.entries.forEach { m ->
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .clickable {
                                        onSettingsChange(settings.copy(agentMode = m.id))
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(m.label, fontWeight = FontWeight.Medium)
                                    Text(m.blurb,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onBackground
                                            .copy(alpha = 0.6f))
                                }
                                if (settings.agentMode == m.id) {
                                    Icon(Icons.Filled.Check, contentDescription = "Selected",
                                        tint = Glass.accentBlue)
                                }
                            }
                        }
                        ToggleRow("Fast decider model", settings.deciderEnabled) {
                            onSettingsChange(settings.copy(deciderEnabled = it))
                        }
                        if (settings.deciderEnabled) {
                            OutlinedTextField(
                                value = settings.deciderModel,
                                onValueChange = {
                                    onSettingsChange(settings.copy(deciderModel = it))
                                },
                                label = { Text(if (settings.alwaysFreeModels)
                                    "Decider model (free only; blank = offline heuristic)"
                                    else "Decider model (blank = offline heuristic)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    FallbackOrderEditor(settings, store, onSettingsChange)
                    ModelPickers(
                        settings = settings,
                        running = false,
                        onSettingsChange = onSettingsChange,
                        onBrowseFreeModels = onBrowseFreeModels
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
                                SessionLogSection()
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


                // Voice (Freefall Settings > Voice)
                SettingsSection(
                    header = "Voice",
                    footer = "Soniox is cloud transcription. Android Speech with on-device preference keeps voice on this phone when the recognizer supports it."
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ToggleRow("Speak replies", settings.ttsEnabled) {
                            onSettingsChange(settings.copy(ttsEnabled = it))
                        }
                        ToggleRow("Show agent cursor", settings.showCursor) {
                            onSettingsChange(settings.copy(showCursor = it))
                        }
                        Text(
                            "Cursor style",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        CursorStyle.entries.chunked(3).forEach { rowStyles ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowStyles.forEach { style ->
                                val selected =
                                    CursorStyle.fromId(settings.cursorStyle) == style
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (selected) Glass.accentBlue
                                            else MaterialTheme.colorScheme.onBackground
                                                .copy(alpha = 0.08f)
                                        )
                                        .clickable {
                                            onSettingsChange(
                                                settings.copy(cursorStyle = style.id))
                                        }
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        style.label,
                                        color = if (selected) Color.White
                                        else MaterialTheme.colorScheme.onBackground,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.Bold
                                        else FontWeight.Normal
                                    )
                                }
                            }
                        }
                        }
                        Text(
                            "Cursor size",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CursorSize.entries.forEach { size ->
                                val selected =
                                    CursorSize.fromId(settings.cursorSize) == size
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (selected) Glass.accentBlue
                                            else MaterialTheme.colorScheme.onBackground
                                                .copy(alpha = 0.08f)
                                        )
                                        .clickable {
                                            onSettingsChange(
                                                settings.copy(cursorSize = size.id))
                                        }
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "${size.label} ${size.dp}dp",
                                        color = if (selected) Color.White
                                        else MaterialTheme.colorScheme.onBackground,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.Bold
                                        else FontWeight.Normal
                                    )
                                }
                            }
                        }
                        Text(
                            "Robot, Web Hero and Hooded Monarch are original " +
                                "Stardive companions " +
                                "that pose for listening, thinking, working, " +
                                "scrolling, typing, paused, error, done and confirm.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                        )
                        val overlayContext = LocalContext.current
                        Button(
                            onClick = {
                                com.nabin.stardive.widgets.OverlayService.test(overlayContext)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Test floating window (pill + cursor + border + subtitles, 5s)") }
                        Text(
                            "If nothing appears: allow Display over other apps. " +
                                "On Xiaomi/HyperOS also allow 'Display pop-up windows " +
                                "while running in background' and 'Start in background' " +
                                "for Stardive in system Settings → Apps → Stardive → " +
                                "Other permissions. Diagnostics below logs the exact reason.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                        )
                        ToggleRow("Voice stays on this phone (prefer on-device)",
                            settings.preferOfflineVoice) {
                            onSettingsChange(settings.copy(preferOfflineVoice = it))
                        }
                        Text(
                            "Voice language: ${settings.voiceLanguage}. " +
                                "Commands stay English; the planner is told how to read you.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                        )
                    }
                }

                // Privacy: what leaves the phone + exclude list + app notes
                SettingsSection(
                    header = "What leaves your phone",
                    footer = "No telemetry. Session logs stay on this phone until you share them. Typed text is logged by length only; password fields are never read."
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val spec = Providers.byId(settings.provider)
                        if (settings.alwaysFreeModels) {
                            Text("Always use free models is on: only free routes " +
                                "run. Free tiers are rate-limited, and providers " +
                                "may use free-tier traffic (your command, screen " +
                                "text, screenshot) to improve their models. Your " +
                                "keys stay yours and are stored encrypted on this phone.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            when (spec.kind.name) {
                                "DEMO" -> "Demo: nothing leaves your phone."
                                else -> (if (spec.id == "nvidia")
                                    "NVIDIA NIM: your command, screen element text" +
                                        (if (settings.includeScreenshot) " and a screenshot (image_url)" else "") +
                                        " go to NVIDIA (integrate.api.nvidia.com) with your nvapi- key. "
                                else
                                    "Your command, screen element text" +
                                        (if (settings.includeScreenshot) " and a screenshot" else "") +
                                        " go to ${spec.label} (${settings.effectiveBaseUrl()}) " +
                                        "with your key. ") +
                                    "Voice audio goes to Soniox only if you " +
                                    "use Soniox; Android Speech may be on-device."
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedTextField(
                            value = settings.excludedApps,
                            onValueChange = {
                                onSettingsChange(settings.copy(excludedApps = it))
                            },
                            label = { Text("Excluded apps (package names, comma separated)") },
                            placeholder = { Text("com.example.bank, com.example.mail") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = settings.appNotes,
                            onValueChange = {
                                onSettingsChange(settings.copy(appNotes = it))
                            },
                            label = { Text("Per-app notes (package = note, one per line)") },
                            placeholder = { Text("com.example.mail = Sign emails with 'Best, Sam'") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Doctor
                SettingsSection(
                    header = "Doctor",
                    footer = "Checks permissions and keys (names only, never values). Ping sends a tiny request and may cost a fraction of a cent."
                ) {
                    DoctorSection(settings, store, setup)
                }

                // Brain server / external control
                SettingsSection(
                    header = "External control",
                    footer = "Localhost-only HTTP for other agents on this phone (not the MCP protocol). Off by default. Anyone with the token can send commands through the same safety gate — keep it private. Also: stardive://command?text=scroll%20down"
                ) {
                    BrainSection(settings, store, onSettingsChange)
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
                    onFailure = { false to ProviderFailover.plainMessage(
                        "OpenRouter",
                        (it as? com.nabin.stardive.core.actionmodels.ProviderException)
                            ?.statusCode ?: 0, it.message) }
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


/** Provider fallback order editor: providers with keys + local/Demo,
 *  up/down reorder, persisted. Always-free filters paid out of the
 *  effective order but keeps the saved order. */
@Composable
private fun FallbackOrderEditor(
    settings: StardiveSettings,
    store: SettingsStore,
    onSettingsChange: (StardiveSettings) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth()
            .clickable { expanded = !expanded }
            .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Provider fallback order", modifier = Modifier.weight(1f),
                fontWeight = FontWeight.Medium)
            Icon(if (expanded) Icons.Filled.KeyboardArrowDown
                else Icons.Filled.KeyboardArrowRight, contentDescription = null)
        }
        if (expanded) {
            Text("If a provider hits its limit, Stardive switches to the " +
                "next one here automatically and retries. Only providers " +
                "with a saved key (plus local/Demo) can be used." +
                if (settings.alwaysFreeModels)
                    " Paid providers are filtered out while Always use " +
                        "free models is on; your saved order is kept."
                else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f))
            val order = ProviderFailover.parseOrder(settings.fallbackOrder)
            val editable = ProviderFailover.editableProviders {
                store.hasProviderKey(it)
            }
            order.filter { it in editable }.forEachIndexed { index, id ->
                val spec = Providers.byId(id)
                val blocked = settings.alwaysFreeModels &&
                    !FreeModels.providerCanBeFree(id, settings.effectiveBaseUrl())
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()) {
                    Text("${index + 1}. ${spec.label}" +
                        if (blocked) " (paid — filtered out)" else "",
                        modifier = Modifier.weight(1f),
                        color = if (blocked)
                            MaterialTheme.colorScheme.onBackground.copy(alpha = 0.45f)
                        else MaterialTheme.colorScheme.onBackground)
                    IconButton(onClick = {
                        onSettingsChange(settings.copy(fallbackOrder =
                            ProviderFailover.serialize(
                                ProviderFailover.move(order, id, -1))))
                    }) {
                        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move up")
                    }
                    IconButton(onClick = {
                        onSettingsChange(settings.copy(fallbackOrder =
                            ProviderFailover.serialize(
                                ProviderFailover.move(order, id, 1))))
                    }) {
                        Icon(Icons.Filled.KeyboardArrowDown,
                            contentDescription = "Move down")
                    }
                }
            }
            TextButton(onClick = {
                onSettingsChange(settings.copy(fallbackOrder =
                    ProviderFailover.serialize(ProviderFailover.DEFAULT_ORDER)))
            }) { Text("Reset to recommended") }
        }
    }
}

@Composable
private fun DoctorSection(
    settings: StardiveSettings, store: SettingsStore, setup: SetupStatus
) {
    val scope = rememberCoroutineScope()
    var pingResult by remember { mutableStateOf<String?>(null) }
    var pinging by remember { mutableStateOf(false) }
    val spec = Providers.byId(settings.provider)
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        @androidx.compose.runtime.Composable
        fun row(label: String, ok: Boolean, fix: String) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (ok) "✓" else "✗",
                    color = if (ok) Color(0xFF34C759) else Glass.dangerRed,
                    fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Text(if (ok) label else "$label — $fix",
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
        row("Microphone", setup.microphone, "allow it in setup above")
        // Three accessibility states: off / toggle ON but service
        // stopped ("malfunctioning") / running. Never tell the user
        // to "allow" it when the toggle is already on.
        val a11yContext = LocalContext.current
        val a11yState = setup.accessibilityState
        row(
            com.nabin.stardive.shared.AccessibilityHealthLogic.label(a11yState),
            a11yState == com.nabin.stardive.shared.AccessibilityHealthState.RUNNING,
            com.nabin.stardive.shared.AccessibilityHealthLogic.guidance(a11yState)
        )
        val a11ySnapshot = remember {
            com.nabin.stardive.shared.AccessibilityHealthStore.snapshot(a11yContext)
        }
        Text(a11ySnapshot.describe(), style = MaterialTheme.typography.bodySmall)
        if (a11ySnapshot.lastCrash.isNotBlank()) {
            Text(
                "Last accessibility crash:\n" +
                    a11ySnapshot.lastCrash.lineSequence().take(4).joinToString("\n"),
                style = MaterialTheme.typography.bodySmall,
                color = Glass.dangerRed
            )
        }
        if (a11yState != com.nabin.stardive.shared.AccessibilityHealthState.RUNNING) {
            Button(onClick = {
                runCatching {
                    a11yContext.startActivity(
                        com.nabin.stardive.core.runnerclient
                            .StardiveAccessibilityService.settingsIntent(a11yContext))
                }.onFailure {
                    a11yContext.startActivity(android.content.Intent(
                        android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
            }, modifier = Modifier.fillMaxWidth()) {
                Text(
                    if (a11yState ==
                        com.nabin.stardive.shared.AccessibilityHealthState.ON_NOT_RUNNING)
                        "Open Stardive Agent — toggle off, then on"
                    else "Open Stardive Agent accessibility settings"
                )
            }
            Text(
                "Greyed out? App info → ⋮ → Allow restricted settings, " +
                    "then enable. HyperOS persistence: Autostart ON · " +
                    "Battery: No restrictions · lock Stardive in Recents.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
            )
        }
        row("Display over other apps (pill)", setup.overlay, "allow in system Settings")
        row("Notifications", setup.notifications, "allow for Stop action")
        row("Provider: ${spec.label}, model ${settings.effectiveModel()}",
            !spec.needsKey || store.hasProviderKey(spec.id),
            "add the ${spec.label} key above")
        val cooldowns = store.activeCooldowns()
        if (cooldowns.isEmpty()) {
            row("Provider limits: none in cooldown", true, "")
        } else {
            cooldowns.forEach { (id, until) ->
                row("${Providers.byId(id).label} limit cooldown until " +
                    java.text.DateFormat.getTimeInstance(
                        java.text.DateFormat.SHORT)
                        .format(java.util.Date(until)),
                    false, "failover will use the next provider meanwhile")
            }
        }
        Text("Fallback order: " + ProviderFailover.candidates(
            settings.fallbackOrder, settings.alwaysFreeModels, "",
            { store.hasProviderKey(it) }, { store.cooldownUntil(it) },
            System.currentTimeMillis(), settings.effectiveBaseUrl())
            .joinToString(" → ") { Providers.byId(it).label }
            .ifBlank { "none available" },
            style = MaterialTheme.typography.bodySmall)
        // Provider health: last success/error per provider.
        Text("Provider health", fontWeight = FontWeight.SemiBold)
        Providers.ALL.filter { !it.needsKey || store.hasProviderKey(it.id) }
            .forEach { p ->
                val (okAt, err) = store.providerHealth(p.id)
                val fmt = java.text.DateFormat.getTimeInstance(
                    java.text.DateFormat.SHORT)
                Text(p.label + ": " + when {
                    err != null && (okAt == null || err.first > okAt) ->
                        err.second + " (" + fmt.format(java.util.Date(err.first)) + ")"
                    okAt != null -> "last worked " + fmt.format(java.util.Date(okAt))
                    else -> "not tried yet"
                }, style = MaterialTheme.typography.bodySmall)
            }
        store.failoverHistory().take(5).forEach { line ->
            val parts = line.split("|", limit = 3)
            if (parts.size == 3) Text(
                "• " + parts[2],
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f))
        }
        var testAllResult by remember { mutableStateOf<String?>(null) }
        var testingAll by remember { mutableStateOf(false) }
        Button(
            onClick = {
                testingAll = true; testAllResult = null
                scope.launch {
                    val results = mutableListOf<String>()
                    Providers.ALL.filter {
                        !it.needsKey || store.hasProviderKey(it.id)
                    }.forEach { p ->
                        val r = runCatching {
                            ProviderClient.testConnection(p, p.defaultBaseUrl,
                                store.providerKey(p.id),
                                ProviderFailover.defaultModelFor(p.id))
                        }.fold(onSuccess = { "✓ ${p.label}" },
                            onFailure = { "✗ " + ProviderFailover.plainMessage(
                                p.label,
                                (it as? com.nabin.stardive.core.actionmodels.ProviderException)
                                    ?.statusCode ?: 0, it.message) })
                        results += r
                    }
                    testAllResult = results.joinToString("\n")
                    testingAll = false
                }
            },
            enabled = !testingAll,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (testingAll) "Testing…" else "Test all providers") }
        testAllResult?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        row("Soniox key (optional)", store.hasSonioxKey(),
            "without it, Automatic uses Android Speech")
        Text(
            "Recommended: Automatic (OpenRouter) for speed, or Demo to try " +
                "safely. Your chosen model always wins.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
        )
        Button(
            onClick = {
                pinging = true; pingResult = null
                scope.launch {
                    pingResult = runCatching {
                        ProviderClient.testConnection(
                            spec, settings.effectiveBaseUrl(),
                            store.providerKey(spec.id), settings.effectiveModel())
                    }.fold(onSuccess = { it },
                        onFailure = { ProviderFailover.plainMessage(spec.label,
                            (it as? com.nabin.stardive.core.actionmodels.ProviderException)
                                ?.statusCode ?: 0, it.message) })
                    pinging = false
                }
            },
            enabled = !pinging,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (pinging) "Pinging…" else "Ping provider (may cost)") }
        pingResult?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

        // Background survival (HyperOS) + default assistant
        val context = LocalContext.current
        Spacer(Modifier.height(8.dp))
        Text("Background survival", fontWeight = FontWeight.SemiBold)
        val pm = context.getSystemService(android.content.Context.POWER_SERVICE)
            as android.os.PowerManager
        val batteryOk = pm.isIgnoringBatteryOptimizations(context.packageName)
        row("Battery: no restrictions", batteryOk,
            "HyperOS may kill Stardive after you leave the app")
        if (!batteryOk) {
            Button(onClick = {
                runCatching {
                    context.startActivity(
                        android.content.Intent(
                            android.provider.Settings
                                .ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            android.net.Uri.parse("package:" + context.packageName)))
                }.onFailure {
                    context.startActivity(android.content.Intent(
                        android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            }, modifier = Modifier.fillMaxWidth()) {
                Text("Allow unrestricted battery")
            }
        }
        TextButton(onClick = {
            // Xiaomi Autostart manager (best effort deep link).
            val intents = listOf(
                android.content.Intent().setComponent(
                    android.content.ComponentName(
                        "com.miui.securitycenter",
                        "com.miui.permcenter.autostart.AutoStartManagementActivity")),
                android.content.Intent(
                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:" + context.packageName))
            )
            for (intent in intents) {
                if (runCatching { context.startActivity(intent) }.isSuccess) break
            }
        }) { Text("Open Autostart / app settings (HyperOS) ↗") }
        Text(
            "HyperOS checklist: Autostart ON · Battery saver: No restrictions · " +
                "Display pop-up windows while running in background ON · " +
                "lock Stardive in Recents (long-press card → lock).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
        )
        // Last exit reason (why Android/HyperOS killed us last time)
        val exitText = remember {
            runCatching {
                val am = context.getSystemService(android.content.Context.ACTIVITY_SERVICE)
                    as android.app.ActivityManager
                val info = am.getHistoricalProcessExitReasons(
                    context.packageName, 0, 1).firstOrNull()
                if (info == null) "Last exit: none recorded"
                else "Last exit: " + com.nabin.stardive.shared.LifecycleLogic
                    .exitReasonLabel(info.reason) +
                    (info.description?.let { " — $it" } ?: "")
            }.getOrDefault("Last exit: unavailable")
        }
        Text(exitText, style = MaterialTheme.typography.bodySmall)

        Spacer(Modifier.height(8.dp))
        Text("Default assistant", fontWeight = FontWeight.SemiBold)
        val roleManager = if (android.os.Build.VERSION.SDK_INT >= 29) {
            context.getSystemService(android.app.role.RoleManager::class.java)
        } else null
        val isDefault = roleManager?.isRoleHeld(
            android.app.role.RoleManager.ROLE_ASSISTANT) == true
        val roleAvailable = roleManager?.isRoleAvailable(
            android.app.role.RoleManager.ROLE_ASSISTANT) == true
        Text(
            com.nabin.stardive.shared.LifecycleLogic
                .assistantStatusLabel(isDefault, roleAvailable),
            style = MaterialTheme.typography.bodyMedium
        )
        if (!isDefault) {
            Button(onClick = {
                val launched = runCatching {
                    if (roleManager != null && roleAvailable) {
                        context.startActivity(roleManager.createRequestRoleIntent(
                            android.app.role.RoleManager.ROLE_ASSISTANT))
                    } else {
                        context.startActivity(android.content.Intent(
                            android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS))
                    }
                }
                if (launched.isFailure) {
                    runCatching {
                        context.startActivity(android.content.Intent(
                            android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS))
                    }
                }
            }, modifier = Modifier.fillMaxWidth()) {
                Text("Set as default assistant")
            }
        }
        Text(
            "Then long-press Home (or the power-button gesture on HyperOS) " +
                "to start Talk from anywhere. You confirm in the system picker; " +
                "some OEMs restrict assistant choice.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
        )
    }
}

@Composable
private fun BrainSection(
    settings: StardiveSettings, store: SettingsStore,
    onSettingsChange: (StardiveSettings) -> Unit
) {
    val context = LocalContext.current
    var token by remember { mutableStateOf("") }
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ToggleRow("Local brain server (127.0.0.1:8791)", settings.brainServerEnabled) { on ->
            onSettingsChange(settings.copy(brainServerEnabled = on))
            if (on) com.nabin.stardive.core.brain.BrainServer.start(context)
            else com.nabin.stardive.core.brain.BrainServer.stop()
        }
        if (settings.brainServerEnabled) {
            if (token.isBlank()) token = store.brainToken()
            Text("POST /command  {\"command\":\"scroll down\"}\n" +
                "GET /status · GET /log · POST /stop\n" +
                "Authorization: Bearer $token",
                fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            TextButton(onClick = { token = store.rotateBrainToken() }) {
                Text("Rotate token")
            }
        }
    }
}

@Composable
private fun SessionLogSection() {
    val context = LocalContext.current
    var showingReplay by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { showingReplay = !showingReplay }) {
                Text(if (showingReplay) "Hide replay" else "Replay last session")
            }
            TextButton(onClick = {
                val intent = android.content.Intent(android.content.Intent.ACTION_SEND)
                    .setType("application/x-ndjson")
                    .putExtra(android.content.Intent.EXTRA_SUBJECT, "Stardive session log")
                    .putExtra(android.content.Intent.EXTRA_TEXT, SessionLog.exportJsonl())
                context.startActivity(
                    android.content.Intent.createChooser(intent, "Share session log"))
            }) { Text("Export log (JSONL)") }
            TextButton(onClick = { SessionLog.clear() }) {
                Text("Clear log", color = Glass.dangerRed)
            }
        }
        if (showingReplay) {
            Text(
                SessionLog.replay().ifBlank { "No session events yet." },
                fontFamily = FontFamily.Monospace, fontSize = 11.sp
            )
        }
    }
}
