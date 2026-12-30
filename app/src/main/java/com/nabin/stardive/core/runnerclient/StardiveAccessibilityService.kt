package com.nabin.stardive.core.runnerclient

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.nabin.stardive.shared.AccessibilityHealthState
import com.nabin.stardive.shared.AccessibilityHealthStore
import com.nabin.stardive.shared.AccessibilityHealthLogic
import com.nabin.stardive.shared.AppLaunchLogic
import com.nabin.stardive.shared.DiagnosticsLog
import com.nabin.stardive.core.actionmodels.ScreenElement
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

/**
 * The "runner": reads the screen as numbered elements, takes screenshots
 * (API 30+), and performs taps / typing / swipes via gestures.
 */
class StardiveAccessibilityService : AccessibilityService() {

    @Volatile var foregroundPackage: String? = null
        private set

    /** Change-gated screen: bumps on window/content changes so the
     *  agent loop can wait for a real change instead of polling. */
    @Volatile var contentChangeCount: Long = 0
        private set

    @Volatile private var lastHeartbeatAt: Long = 0L

    // Bulletproof entry points: a throw here (or anywhere in this
    // process) makes Android mark the service "malfunctioning" while
    // the toggle stays ON, forcing a manual off/on. Nothing in the
    // lifecycle may throw; failures are persisted for Doctor.
    override fun onCreate() {
        runCatching { super.onCreate() }
            .onFailure { AccessibilityHealthStore.recordCrash(this, "onCreate", it) }
        AccessibilityHealthStore.record(this, "created")
    }

    override fun onServiceConnected() {
        // Minimal: publish instance first, defer everything else.
        instance = this
        runCatching { super.onServiceConnected() }
            .onFailure { AccessibilityHealthStore.recordCrash(this, "onServiceConnected", it) }
        AccessibilityHealthStore.record(this, "connected", commit = true)
        AccessibilityHealthStore.record(this, "heartbeat")
        lastHeartbeatAt = System.currentTimeMillis()
        runCatching { DiagnosticsLog.log("Accessibility service connected") }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        runCatching {
            when (event?.eventType) {
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                    event.packageName?.toString()?.let { foregroundPackage = it }
                    contentChangeCount++
                }
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> contentChangeCount++
            }
            val now = System.currentTimeMillis()
            if (now - lastHeartbeatAt > 5000L) {
                lastHeartbeatAt = now
                AccessibilityHealthStore.record(this, "heartbeat")
            }
        }.onFailure {
            AccessibilityHealthStore.recordCrash(this, "onAccessibilityEvent", it)
        }
    }

    override fun onInterrupt() {
        AccessibilityHealthStore.record(this, "interrupt")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        AccessibilityHealthStore.record(this, "unbind", commit = true)
        runCatching { DiagnosticsLog.log("Accessibility service unbound", isError = true) }
        return runCatching { super.onUnbind(intent) }.getOrDefault(false)
    }

    override fun onDestroy() {
        AccessibilityHealthStore.record(this, "destroy", commit = true)
        if (instance === this) instance = null
        runCatching { super.onDestroy() }
            .onFailure { AccessibilityHealthStore.recordCrash(this, "onDestroy", it) }
    }

    // ---------- Screen reading ----------

    fun collectElements(maxElements: Int = 120): List<ScreenElement> =
        runCatching { collectElementsInternal(maxElements) }
            .onFailure {
                AccessibilityHealthStore.recordCrash(this, "collectElements", it)
            }
            .getOrDefault(emptyList())

    private fun collectElementsInternal(maxElements: Int = 120): List<ScreenElement> {
        val root = rootInActiveWindow ?: return emptyList()
        val found = mutableListOf<ScreenElement>()
        val seen = mutableSetOf<String>()

        fun kindOf(node: AccessibilityNodeInfo): String {
            val cls = node.className?.toString() ?: ""
            return when {
                node.isEditable || cls.contains("EditText") -> "input"
                cls.contains("Button") -> "button"
                cls.contains("Image") -> "image"
                cls.contains("CheckBox") || cls.contains("Switch") || cls.contains("Radio") -> "toggle"
                cls.contains("TextView") -> "text"
                else -> "other"
            }
        }

        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 40 || found.size >= maxElements) return
            // Password/secure fields are never read (Freefall rule).
            if (node.isPassword) {
                for (i in 0 until node.childCount) visit(node.getChild(i), depth + 1)
                return
            }
            val label = (node.text?.toString()?.trim().takeUnless { it.isNullOrBlank() }
                ?: node.contentDescription?.toString()?.trim())
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            val visible = node.isVisibleToUser && bounds.width() > 0 && bounds.height() > 0
            val interesting = visible && !label.isNullOrBlank() &&
                (node.isClickable || node.isEditable || node.isLongClickable ||
                    kindOf(node) in setOf("button", "input", "text", "toggle"))
            if (interesting) {
                val key = "$label|${bounds.centerX()},${bounds.centerY()}"
                if (seen.add(key)) {
                    found += ScreenElement(
                        index = found.size + 1,
                        label = label!!,
                        kind = kindOf(node),
                        clickable = node.isClickable || node.isLongClickable,
                        editable = node.isEditable,
                        centerX = bounds.centerX(),
                        centerY = bounds.centerY(),
                        left = bounds.left, top = bounds.top,
                        right = bounds.right, bottom = bounds.bottom
                    )
                }
            }
            for (i in 0 until node.childCount) {
                visit(node.getChild(i), depth + 1)
                if (found.size >= maxElements) break
            }
        }

        visit(root, 0)
        return found
    }

    /** JPEG screenshot as base64, scaled down; null on API < 30 or failure. */
    suspend fun screenshotBase64(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return suspendCancellableCoroutine { cont ->
            runCatching {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(result: ScreenshotResult) {
                            val bitmap = runCatching {
                                Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                                    ?.copy(Bitmap.Config.ARGB_8888, false)
                            }.getOrNull()
                            result.hardwareBuffer.close()
                            if (bitmap == null) {
                                if (cont.isActive) cont.resume(null)
                                return
                            }
                            val scaled = if (bitmap.width > 720) {
                                val ratio = 720f / bitmap.width
                                Bitmap.createScaledBitmap(
                                    bitmap, 720, (bitmap.height * ratio).toInt(), true
                                )
                            } else bitmap
                            val out = ByteArrayOutputStream()
                            scaled.compress(Bitmap.CompressFormat.JPEG, 70, out)
                            if (cont.isActive) {
                                cont.resume(Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                )
            }.onFailure { if (cont.isActive) cont.resume(null) }
        }
    }

    // ---------- Gestures ----------

    private suspend fun gesture(path: Path, durationMs: Long): Boolean =
        suspendCancellableCoroutine { cont ->
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
                .build()
            val dispatched = runCatching {
                dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(g: GestureDescription?) {
                            if (cont.isActive) cont.resume(true)
                        }
                        override fun onCancelled(g: GestureDescription?) {
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                    null
                )
            }.onFailure {
                AccessibilityHealthStore.recordCrash(this, "dispatchGesture", it)
            }.getOrDefault(false)
            if (!dispatched && cont.isActive) cont.resume(false)
        }

    suspend fun tap(x: Int, y: Int): Boolean {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        return gesture(path, 80)
    }

    suspend fun longPress(x: Int, y: Int): Boolean {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        return gesture(path, 650)
    }

    suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long = 350): Boolean {
        val path = Path().apply {
            moveTo(x1.toFloat(), y1.toFloat())
            lineTo(x2.toFloat(), y2.toFloat())
        }
        return gesture(path, durationMs)
    }

    fun displaySize(): Pair<Int, Int> {
        val metrics = resources.displayMetrics
        return metrics.widthPixels to metrics.heightPixels
    }

    suspend fun swipeDirection(direction: String): Boolean {
        val (w, h) = displaySize()
        val cx = w / 2
        val cy = h / 2
        return when (direction) {
            "up" -> swipe(cx, (h * 0.75).toInt(), cx, (h * 0.30).toInt())
            "down" -> swipe(cx, (h * 0.30).toInt(), cx, (h * 0.75).toInt())
            "left" -> swipe((w * 0.85).toInt(), cy, (w * 0.15).toInt(), cy)
            "right" -> swipe((w * 0.15).toInt(), cy, (w * 0.85).toInt(), cy)
            else -> false
        }
    }

    suspend fun scrollDirection(direction: String): Boolean {
        // Scrolling content down = swipe up, and vice versa.
        return when (direction) {
            "down" -> swipeDirection("up")
            "up" -> swipeDirection("down")
            "left" -> swipeDirection("right")
            "right" -> swipeDirection("left")
            else -> false
        }
    }

    /** Two-finger pinch for zoom in/out. */
    suspend fun zoom(zoomIn: Boolean): Boolean {
        val (w, h) = displaySize()
        val cx = w / 2f; val cy = h / 2f
        val near = w * 0.08f; val far = w * 0.32f
        val (a1, a2) = if (zoomIn) near to far else far to near
        val p1 = Path().apply { moveTo(cx - a1, cy); lineTo(cx - a2, cy) }
        val p2 = Path().apply { moveTo(cx + a1, cy); lineTo(cx + a2, cy) }
        return suspendCancellableCoroutine { cont ->
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(p1, 0, 350))
                .addStroke(GestureDescription.StrokeDescription(p2, 0, 350))
                .build()
            val dispatched = runCatching {
                dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) {
                    if (cont.isActive) cont.resume(true)
                }
                override fun onCancelled(g: GestureDescription?) {
                    if (cont.isActive) cont.resume(false)
                }
                }, null)
            }.onFailure {
                AccessibilityHealthStore.recordCrash(this, "zoomGesture", it)
            }.getOrDefault(false)
            if (!dispatched && cont.isActive) cont.resume(false)
        }
    }

    // ---------- Typing ----------

    /**
     * Type into the focused editable node via ACTION_SET_TEXT (appending to
     * existing text), falling back to clipboard paste. Returns success.
     */
    fun typeText(text: String): Boolean =
        runCatching { typeTextInternal(text) }
            .onFailure { AccessibilityHealthStore.recordCrash(this, "typeText", it) }
            .getOrDefault(false)

    private fun typeTextInternal(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = findFocusedEditable(root) ?: findFirstEditable(root)
        if (focused?.isPassword == true) return false // never type credentials
        if (focused != null) {
            val existing = focused.text?.toString().orEmpty()
            val combined = if (existing.isBlank() || existing == focused.hintText?.toString()) {
                text
            } else {
                existing + text
            }
            val args = Bundle().apply {
                putCharSequence(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, combined
                )
            }
            if (focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return true
            // Paste fallback.
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("stardive", text)
            if (Build.VERSION.SDK_INT >= 33) {
                clip.description.extras = android.os.PersistableBundle().apply {
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
            }
            clipboard.setPrimaryClip(clip)
            val pasted = focused.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            // Never leave typed text sitting in the clipboard.
            android.os.Handler(mainLooper).postDelayed({
                runCatching {
                    if (clipboard.primaryClip?.description?.label == "stardive") {
                        if (Build.VERSION.SDK_INT >= 28) clipboard.clearPrimaryClip()
                        else clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
                    }
                }
            }, 1500)
            if (pasted) return true
        }
        return false
    }

    fun pressEnter(): Boolean =
        runCatching { pressEnterInternal() }
            .onFailure { AccessibilityHealthStore.recordCrash(this, "pressEnter", it) }
            .getOrDefault(false)

    private fun pressEnterInternal(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val root = rootInActiveWindow ?: return false
        val focused = findFocusedEditable(root) ?: return false
        return focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
    }

    private fun findFocusedEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isFocused && node.isEditable) return node
        for (i in 0 until node.childCount) {
            findFocusedEditable(node.getChild(i))?.let { return it }
        }
        return null
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable && node.isVisibleToUser) {
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            return node
        }
        for (i in 0 until node.childCount) {
            findFirstEditable(node.getChild(i))?.let { return it }
        }
        return null
    }

    // ---------- Global actions & app launching ----------

    fun goHome(): Boolean = runCatching { performGlobalAction(GLOBAL_ACTION_HOME) }
        .getOrDefault(false)
    fun goBack(): Boolean = runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }
        .getOrDefault(false)
    fun goRecents(): Boolean = runCatching { performGlobalAction(GLOBAL_ACTION_RECENTS) }
        .getOrDefault(false)

    /** Result of a verified app launch (v1.3.9). */
    data class OpenAppResult(
        val success: Boolean,
        /** True when a search deep link landed (YouTube results). */
        val searched: Boolean = false,
        val packageName: String? = null,
        /** Plain-language message for the pill/UI on failure. */
        val message: String = ""
    )

    /** Package actually in the foreground right now, if readable. */
    fun currentForegroundPackage(): String? =
        runCatching { rootInActiveWindow?.packageName?.toString() }
            .getOrNull() ?: foregroundPackage

    /**
     * Launch an app and VERIFY it reached the foreground (v1.3.9).
     * Order: known package map (getLaunchIntentForPackage) -> launcher
     * label query -> YouTube-search web fallback. Each launch polls
     * the foreground package for up to ~3s and is retried once
     * (~6s total) because HyperOS can silently block background
     * pop-up launches; startActivity alone proves nothing.
     * With [searchQuery] on YouTube, deep-links straight to search
     * results in the app, falling back to the web results page.
     */
    suspend fun openAppVerified(
        name: String, searchQuery: String? = null
    ): OpenAppResult {
        return try {
            openAppVerifiedInternal(name, searchQuery)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            AccessibilityHealthStore.recordCrash(this, "openAppVerified", e)
            DiagnosticsLog.log(
                "Open ${AppLaunchLogic.displayName(name)} failed: " +
                    "${e.javaClass.simpleName}: ${e.message}", isError = true)
            OpenAppResult(false, message = AppLaunchLogic.failureMessage(name))
        }
    }

    private suspend fun openAppVerifiedInternal(
        name: String, searchQuery: String?
    ): OpenAppResult {
        val pm: PackageManager = packageManager
        val display = AppLaunchLogic.displayName(name)
        val known = AppLaunchLogic.candidatesFor(name)

        // YouTube + query: straight into in-app search results.
        if (searchQuery != null && AppLaunchLogic.isYouTube(name)) {
            val yt = "com.google.android.youtube"
            if (pm.getLaunchIntentForPackage(yt) != null) {
                val deepLink = Intent(
                    Intent.ACTION_VIEW,
                    android.net.Uri.parse(AppLaunchLogic.youtubeSearchUrl(searchQuery))
                ).setPackage(yt)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (launchAndVerify(deepLink, setOf(yt), display)) {
                    return OpenAppResult(true, searched = true, packageName = yt)
                }
                DiagnosticsLog.log(
                    "YouTube search deep link did not reach foreground; " +
                        "trying plain launch, then web fallback", isError = true)
            }
        }

        // 1) Known packages first.
        for (pkg in known) {
            val launch = pm.getLaunchIntentForPackage(pkg) ?: continue
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            if (launchAndVerify(launch, setOf(pkg), display)) {
                return OpenAppResult(true, packageName = pkg)
            }
            // Installed but never came forward: do not try the next
            // candidate variant blindly — that is the HyperOS block.
            // A YouTube search still gets its web fallback.
            if (searchQuery != null && AppLaunchLogic.isYouTube(name)) {
                return youtubeWebFallback(name, searchQuery)
            }
            return OpenAppResult(false, packageName = pkg,
                message = AppLaunchLogic.failureMessage(name))
        }

        // 2) Launcher label query (exact, then partial both ways).
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(intent, 0)
        val wanted = AppLaunchLogic.normalise(name)
        fun labelOf(info: android.content.pm.ResolveInfo) =
            AppLaunchLogic.normalise(info.loadLabel(pm).toString())
        val match = apps.firstOrNull { labelOf(it) == wanted }
            ?: apps.firstOrNull { labelOf(it).contains(wanted) && wanted.isNotBlank() }
            ?: apps.firstOrNull {
                labelOf(it).isNotBlank() && wanted.contains(labelOf(it))
            }
        if (match != null) {
            val pkg = match.activityInfo.packageName
            val launch = pm.getLaunchIntentForPackage(pkg)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                if (launchAndVerify(launch, setOf(pkg), display)) {
                    return OpenAppResult(true, packageName = pkg)
                }
                return OpenAppResult(false, packageName = pkg,
                    message = AppLaunchLogic.failureMessage(name))
            }
        }

        // 3) YouTube search web fallback (app missing/blocked).
        if (searchQuery != null && AppLaunchLogic.isYouTube(name)) {
            return youtubeWebFallback(name, searchQuery)
        }

        DiagnosticsLog.log("App not found: $name", isError = true)
        return OpenAppResult(false,
            message = AppLaunchLogic.notFoundMessage(name))
    }

    /** Open YouTube search results in the browser; verified by
     *  leaving Stardive / the previous foreground app. */
    private suspend fun youtubeWebFallback(
        name: String, searchQuery: String
    ): OpenAppResult {
        val web = Intent(
            Intent.ACTION_VIEW,
            android.net.Uri.parse(AppLaunchLogic.youtubeSearchUrl(searchQuery))
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val before = currentForegroundPackage()
        DiagnosticsLog.log("YouTube web search fallback for \"$searchQuery\"")
        return if (launchAndVerify(web, emptySet(), "YouTube (web)",
                acceptAnyExcept = setOf(packageName, before ?: ""))) {
            OpenAppResult(true, searched = true,
                packageName = currentForegroundPackage())
        } else {
            OpenAppResult(false, message = AppLaunchLogic.failureMessage(name))
        }
    }

    /**
     * Start [intent] and poll the foreground package (250ms steps,
     * ~3s), retrying the launch once (~6s total). Success when the
     * foreground is in [expected], or — web fallback — any package
     * other than [acceptAnyExcept]. Already-foreground counts.
     */
    private suspend fun launchAndVerify(
        intent: Intent,
        expected: Set<String>,
        display: String,
        acceptAnyExcept: Set<String> = emptySet()
    ): Boolean {
        fun arrived(): Boolean {
            val fg = currentForegroundPackage() ?: return false
            return if (expected.isNotEmpty()) {
                AppLaunchLogic.isForeground(expected, fg)
            } else {
                fg.isNotBlank() && fg !in acceptAnyExcept
            }
        }
        if (arrived()) {
            DiagnosticsLog.log("$display already in foreground " +
                "(${currentForegroundPackage()})")
            return true
        }
        repeat(2) { attempt ->
            val started = runCatching { startActivity(intent) }
                .onFailure {
                    DiagnosticsLog.log(
                        "startActivity for $display failed " +
                            "(attempt ${attempt + 1}): ${it.message}",
                        isError = true)
                }.isSuccess
            DiagnosticsLog.log(
                "Launching $display (attempt ${attempt + 1}, " +
                    "startActivity ok=$started, foreground=" +
                    "${currentForegroundPackage() ?: "?"})")
            var waitedMs = 0
            while (waitedMs < 3_000) {
                delay(250); waitedMs += 250
                if (arrived()) {
                    DiagnosticsLog.log(
                        "$display verified in foreground " +
                            "(${currentForegroundPackage()}) after " +
                            "${attempt * 3_000 + waitedMs}ms")
                    return true
                }
            }
            DiagnosticsLog.log(
                "$display not in foreground after attempt ${attempt + 1} " +
                    "(foreground=${currentForegroundPackage() ?: "?"})",
                isError = attempt == 1)
        }
        return false
    }

    companion object {
        @Volatile var instance: StardiveAccessibilityService? = null
            private set

        fun isEnabled(): Boolean = instance != null

        fun isToggleOn(context: Context): Boolean =
            AccessibilityHealthStore.isToggleOn(
                context, StardiveAccessibilityService::class.java)

        fun healthState(context: Context): AccessibilityHealthState =
            AccessibilityHealthLogic.state(isToggleOn(context), instance != null)

        fun settingsIntent(context: Context): Intent =
            AccessibilityHealthStore.settingsIntent(
                context, StardiveAccessibilityService::class.java)
    }
}
