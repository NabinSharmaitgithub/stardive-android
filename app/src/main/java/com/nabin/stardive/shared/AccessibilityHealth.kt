package com.nabin.stardive.shared

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Three distinct accessibility states. "Toggle ON but service not
 *  running" is the HyperOS malfunctioning case: the system setting
 *  persists, but the bound service died, so telling the user to
 *  "allow accessibility" is wrong — it needs a toggle off/on or
 *  background-survival fixes. */
enum class AccessibilityHealthState { OFF, ON_NOT_RUNNING, RUNNING }

object AccessibilityHealthLogic {
    /** Parse Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, whose
     *  entries may be "pkg/full.Class" or "pkg/.Class". */
    fun isToggleOn(setting: String?, packageName: String, className: String): Boolean {
        if (setting.isNullOrBlank()) return false
        return setting.split(':').any { entry ->
            val e = entry.trim()
            e == "$packageName/$className" ||
                e == "$packageName/${className.removePrefix(packageName)}"
        }
    }

    fun state(toggleOn: Boolean, instanceAlive: Boolean): AccessibilityHealthState = when {
        instanceAlive -> AccessibilityHealthState.RUNNING
        toggleOn -> AccessibilityHealthState.ON_NOT_RUNNING
        else -> AccessibilityHealthState.OFF
    }

    fun label(state: AccessibilityHealthState): String = when (state) {
        AccessibilityHealthState.RUNNING -> "Accessibility running ✓"
        AccessibilityHealthState.ON_NOT_RUNNING ->
            "Accessibility toggle is ON but the service stopped"
        AccessibilityHealthState.OFF -> "Accessibility is off"
    }

    fun guidance(state: AccessibilityHealthState): String = when (state) {
        AccessibilityHealthState.RUNNING ->
            "Stardive Agent is bound and responding."
        AccessibilityHealthState.ON_NOT_RUNNING ->
            "Android shows \"This service is malfunctioning\" when the bound " +
                "service dies. Toggle Stardive Agent off and back on, then " +
                "enable Autostart + Battery: No restrictions so HyperOS " +
                "does not kill it again."
        AccessibilityHealthState.OFF ->
            "Enable “Stardive Agent” in Accessibility settings. If it is " +
                "greyed out, use App info → ⋮ → Allow restricted settings first."
    }
}

data class AccessibilityHealthSnapshot(
    val lastEvent: String = "",
    val lastEventAt: Long = 0L,
    val connectedAt: Long = 0L,
    val heartbeatAt: Long = 0L,
    val lastCrash: String = ""
) {
    fun describe(now: Long = System.currentTimeMillis()): String {
        fun ago(ts: Long): String = when {
            ts <= 0L -> "never"
            now - ts < 60_000 -> "${(now - ts) / 1000}s ago"
            now - ts < 3_600_000 -> "${(now - ts) / 60_000}m ago"
            else -> SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(ts))
        }
        return "Last accessibility event: ${lastEvent.ifBlank { "none" }} (${ago(lastEventAt)}) · " +
            "connected ${ago(connectedAt)} · heartbeat ${ago(heartbeatAt)}"
    }
}

/** Persisted accessibility lifecycle/crash record, readable by Doctor
 *  after the process (and the bound service) has died. */
object AccessibilityHealthStore {
    private const val PREFS = "accessibility_health"

    fun record(context: Context, event: String, detail: String = "", commit: Boolean = false) {
        runCatching {
            val now = System.currentTimeMillis()
            val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("last_event", if (detail.isBlank()) event else "$event: $detail")
                .putLong("last_event_at", now)
            if (event == "connected") editor.putLong("connected_at", now)
            if (event == "heartbeat") editor.putLong("heartbeat_at", now)
            if (commit) editor.commit() else editor.apply()
        }
    }

    fun recordCrash(context: Context, where: String, error: Throwable) {
        val text = buildString {
            append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
            append(" [").append(where).append("] ")
            append(error.javaClass.name).append(": ").append(error.message ?: "")
            append("\n")
            append(error.stackTraceToString().take(3000))
        }
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("last_crash", text)
                .putString("last_event", "crash in $where: ${error.message ?: error.javaClass.simpleName}")
                .putLong("last_event_at", System.currentTimeMillis())
                .commit()
        }
        runCatching {
            File(context.filesDir, "accessibility-crash.txt").writeText(text)
        }
        runCatching { DiagnosticsLog.log("Accessibility crash ($where): ${error.message}", isError = true) }
    }

    fun snapshot(context: Context): AccessibilityHealthSnapshot {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val crashFile = runCatching {
            File(context.filesDir, "accessibility-crash.txt")
                .takeIf { it.exists() }?.readText()
        }.getOrNull()
        return AccessibilityHealthSnapshot(
            lastEvent = prefs.getString("last_event", "") ?: "",
            lastEventAt = prefs.getLong("last_event_at", 0L),
            connectedAt = prefs.getLong("connected_at", 0L),
            heartbeatAt = prefs.getLong("heartbeat_at", 0L),
            lastCrash = prefs.getString("last_crash", null)?.takeIf { it.isNotBlank() }
                ?: crashFile ?: ""
        )
    }

    fun isToggleOn(context: Context, serviceClass: Class<*>): Boolean {
        val setting = runCatching {
            Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            )
        }.getOrNull()
        if (AccessibilityHealthLogic.isToggleOn(
                setting, context.packageName, serviceClass.name)) return true
        // Fallback: AccessibilityManager's enabled list.
        return runCatching {
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE)
                as AccessibilityManager
            am.getEnabledAccessibilityServiceList(
                AccessibilityServiceInfo.FEEDBACK_ALL_MASK
            ).any { it.resolveInfo.serviceInfo.packageName == context.packageName &&
                it.resolveInfo.serviceInfo.name == serviceClass.name }
        }.getOrDefault(false)
    }

    /** Deep link to Stardive Agent's exact accessibility page where
     *  the OEM supports fragment args; plain list otherwise. */
    fun settingsIntent(context: Context, serviceClass: Class<*>): Intent {
        val component = ComponentName(context.packageName, serviceClass.name)
        val args = Bundle().apply {
            putString(":settings:fragment_args_key", component.flattenToString())
        }
        return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            putExtra(":settings:fragment_args_key", component.flattenToString())
            putExtra(":settings:show_fragment_args", args)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
