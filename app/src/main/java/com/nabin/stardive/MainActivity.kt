package com.nabin.stardive

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import android.view.WindowManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nabin.stardive.app.AccessibilityDisclosureDialog
import com.nabin.stardive.app.ContentView
import com.nabin.stardive.app.FreeModelsView
import com.nabin.stardive.app.PrivacyView
import com.nabin.stardive.app.LoginView
import com.nabin.stardive.app.SettingsView
import com.nabin.stardive.app.VerifyEmailView
import com.nabin.stardive.core.auth.AuthController
import com.nabin.stardive.core.auth.AuthGate
import com.nabin.stardive.core.auth.GateState
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.nabin.stardive.app.SetupActions
import com.nabin.stardive.app.SetupStatus
import com.nabin.stardive.app.StardiveTheme
import com.nabin.stardive.core.agentloop.AgentController
import com.nabin.stardive.core.runnerclient.StardiveAccessibilityService
import com.nabin.stardive.core.speech.TalkSession
import com.nabin.stardive.shared.AgentState
import com.nabin.stardive.shared.DisclosureGate
import com.nabin.stardive.shared.DiagnosticsLog
import com.nabin.stardive.shared.SettingsStore
import com.nabin.stardive.widgets.OverlayService
import com.nabin.stardive.core.brain.BrainServer

class MainActivity : ComponentActivity() {

    private lateinit var store: SettingsStore
    private val pendingExternal = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SettingsStore(this)
        AuthController.init(this)
        if (store.load().brainServerEnabled) BrainServer.start(this)
        handleCommandIntent(intent)

        setContent {
            StardiveTheme {
                val authUser by AuthController.user.collectAsState()
                val agentState by AgentState.state.collectAsState()
                val diagnostics by DiagnosticsLog.entries.collectAsState()
                val lastError by DiagnosticsLog.lastError.collectAsState()
                var settings by remember { mutableStateOf(store.load()) }
                var showingSettings by remember { mutableStateOf(false) }
                var showingDisclosure by remember { mutableStateOf(false) }
                var showingPrivacy by remember { mutableStateOf(false) }
                var showingFreeModels by remember { mutableStateOf(false) }
                var setup by remember { mutableStateOf(currentSetup()) }

                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions()
                ) { setup = currentSetup() }

                // Refresh live permission status whenever we return to the app
                // (e.g. after toggling Accessibility in system Settings).
                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            setup = currentSetup()
                            settings = store.load()
                            // Pick up email verification done in the inbox.
                            if (AuthGate.evaluate(AuthController.currentUserInfo()) ==
                                GateState.NEEDS_VERIFICATION
                            ) {
                                lifecycleScope.launch { AuthController.reloadUser() }
                            }
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                val setupActions = SetupActions(
                    microphone = {
                        permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                    },
                    accessibility = {
                        // Prominent disclosure + explicit consent before
                        // sending the user to Accessibility settings.
                        val accepted = if (store.accessibilityDisclosureAccepted()) {
                            DisclosureGate.CURRENT_VERSION
                        } else 0
                        when (DisclosureGate.nextStep(
                            accepted, StardiveAccessibilityService.isEnabled()
                        )) {
                            DisclosureGate.NextStep.SHOW_DISCLOSURE ->
                                showingDisclosure = true
                            DisclosureGate.NextStep.OPEN_ACCESSIBILITY_SETTINGS ->
                                startActivity(StardiveAccessibilityService.settingsIntent(this@MainActivity))
                        }
                    },
                    overlay = {
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName")
                            )
                        )
                    },
                    notifications = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            permissionLauncher.launch(
                                arrayOf(Manifest.permission.POST_NOTIFICATIONS)
                            )
                        } else {
                            startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                            )
                        }
                    },
                    apiKey = { showingSettings = true }
                )

                // Required login gate: Talk is unreachable signed out
                // (and TalkSession/AgentController enforce it too).
                val gate = AuthGate.evaluate(authUser)
                DisposableEffect(gate, showingSettings) {
                    if (gate != GateState.ALLOWED || showingSettings) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                    onDispose { }
                }
                pendingExternal.value?.let { external ->
                    AlertDialog(
                        onDismissRequest = { pendingExternal.value = null },
                        title = { Text("Run external command?") },
                        text = { Text("\"$external\"\n\nAnother app or link sent this. It runs only if you tap Run.") },
                        confirmButton = {
                            TextButton(onClick = {
                                pendingExternal.value = null
                                AgentController.run(this@MainActivity, external)
                            }) { Text("Run") }
                        },
                        dismissButton = {
                            TextButton(onClick = { pendingExternal.value = null }) { Text("Cancel") }
                        }
                    )
                }
                if (gate == GateState.SIGNED_OUT) {
                    LoginView()
                } else if (gate == GateState.NEEDS_VERIFICATION && authUser != null) {
                    VerifyEmailView(authUser!!)
                } else if (showingFreeModels) {
                    FreeModelsView(
                        settings = settings,
                        store = store,
                        onSettingsChange = { updated ->
                            settings = updated
                            store.save(updated)
                        },
                        onDone = { showingFreeModels = false }
                    )
                } else if (showingPrivacy) {
                    PrivacyView(onDone = { showingPrivacy = false })
                } else if (showingSettings) {
                    SettingsView(
                        settings = settings,
                        store = store,
                        setup = setup,
                        setupActions = setupActions,
                        diagnostics = diagnostics,
                        lastError = lastError,
                        onSettingsChange = { updated ->
                            settings = updated
                            store.save(updated)
                        },
                        authUser = authUser,
                        onSignOut = {
                            showingSettings = false
                            lifecycleScope.launch { AuthController.signOut(this@MainActivity) }
                        },
                        onClearDiagnostics = { DiagnosticsLog.clear() },
                        onOpenPrivacy = { showingPrivacy = true },
                        onBrowseFreeModels = { showingFreeModels = true },
                        onOpenUrl = { url ->
                            val uri = Uri.parse(url)
                            if (uri.scheme == "https") {
                                startActivity(Intent(Intent.ACTION_VIEW, uri))
                            }
                        },
                        onDone = {
                            showingSettings = false
                            setup = currentSetup()
                        }
                    )
                } else {
                    ContentView(
                        state = agentState,
                        settings = settings,
                        setup = setup,
                        setupActions = setupActions,
                        onSettingsChange = { updated ->
                            settings = updated
                            store.save(updated)
                        },
                        onOpenSettings = { showingSettings = true },
                        onBrowseFreeModels = { showingFreeModels = true },
                        onTalkToggle = {
                            when {
                                agentState.sessionActive -> TalkSession.stopSession("Stopped")
                                agentState.running -> AgentController.stop(this, "Stopped")
                                !setup.microphone -> permissionLauncher.launch(
                                    arrayOf(Manifest.permission.RECORD_AUDIO)
                                )
                                else -> TalkSession.start(this)
                            }
                        },
                        onRunText = { command -> AgentController.run(this, command) }
                    )
                }

                if (showingDisclosure) {
                    AccessibilityDisclosureDialog(
                        onConsent = {
                            store.setAccessibilityDisclosureAccepted()
                            showingDisclosure = false
                            startActivity(StardiveAccessibilityService.settingsIntent(this@MainActivity))
                        },
                        onDecline = { showingDisclosure = false }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleCommandIntent(intent)
    }

    /** stardive://command?text=... — any app/page can fire this link,
     *  so it NEVER runs silently: the user confirms the exact text in
     *  app first (then login + safety gates still apply). Intent
     *  extras are ignored — only the documented deep link counts. */
    private fun handleCommandIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "stardive" || data.host != "command") return
        val command = com.nabin.stardive.shared.SecurityChecks
            .validExternalCommand(data.getQueryParameter("text")) ?: return
        window.decorView.post { pendingExternal.value = command }
    }

    private fun currentSetup(): SetupStatus = SetupStatus(
        microphone = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED,
        accessibility = StardiveAccessibilityService.isEnabled(),
        accessibilityState = StardiveAccessibilityService.healthState(this),
        overlay = OverlayService.canDrawOverlays(this),
        notifications = NotificationManagerCompat.from(this).areNotificationsEnabled(),
        apiKey = com.nabin.stardive.shared.Providers.byId(store.load().provider).let { !it.needsKey || store.hasProviderKey(it.id) }
    )
}
