package com.nabin.stardive.widgets

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.ServiceCompat
import com.nabin.stardive.MainActivity
import com.nabin.stardive.core.agentloop.AgentController
import com.nabin.stardive.core.speech.TalkSession
import com.nabin.stardive.shared.AgentState
import com.nabin.stardive.shared.AgentUiState
import com.nabin.stardive.shared.CompanionLogic
import com.nabin.stardive.shared.CompanionPose
import com.nabin.stardive.shared.CursorPhase
import com.nabin.stardive.shared.CursorSize
import com.nabin.stardive.shared.CursorStyle
import com.nabin.stardive.shared.OverlayWindowLogic
import com.nabin.stardive.shared.RainbowBorderLogic
import com.nabin.stardive.shared.SettingsStore
import com.nabin.stardive.shared.SubtitleLogic
import com.nabin.stardive.shared.DiagnosticsLog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SweepGradient
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.Choreographer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Foreground service for a Talk session (microphone type, so continuous
 * listening survives leaving the app) plus the Dynamic Island
 * equivalent: a floating glass pill over other apps showing what was
 * heard, what the agent is doing, a risky-action countdown with Cancel,
 * and a Stop button. Draggable. The pill needs overlay permission; the
 * service and notification run either way.
 */
class OverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var pill: LinearLayout? = null
    private var heardText: TextView? = null
    private var doingText: TextView? = null
    private var cancelButton: Button? = null
    private var highlightView: View? = null
    private var cursorView: CursorView? = null
    private var borderView: RainbowBorderView? = null
    private var subtitleView: SubtitleView? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var collectJob: Job? = null
    private var cachedStyle: CursorStyle = CursorStyle.ROBOT
    private var cachedSize: CursorSize = CursorSize.SMALL
    private var cachedShowCursor: Boolean = true
    private var settingsCachedAt: Long = 0L

    private fun cursorSettings(): Triple<Boolean, CursorStyle, CursorSize> {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - settingsCachedAt > 250L) {
            val loaded = SettingsStore(this).load()
            cachedShowCursor = loaded.showCursor
            cachedStyle = CursorStyle.fromId(loaded.cursorStyle)
            cachedSize = CursorSize.fromId(loaded.cursorSize)
            settingsCachedAt = now
        }
        return Triple(cachedShowCursor, cachedStyle, cachedSize)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // Android 14+/targetSdk 36: microphone-type FGS cannot always
        // start from background and HyperOS is stricter still. Try
        // mic+specialUse, then specialUse only, then plain — and log
        // which worked instead of failing silently (the v1.2.1 bug:
        // pill simply never appeared with no trace).
        val mic = android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        val special = android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        val attempts = listOf(mic or special, special, 0)
        var started = false
        for (types in attempts) {
            val result = runCatching {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), types)
            }
            if (result.isSuccess) {
                DiagnosticsLog.log("Overlay service foreground (types=$types)")
                started = true
                break
            } else {
                DiagnosticsLog.log(
                    "Overlay FGS start failed (types=$types): " +
                        "${result.exceptionOrNull()?.javaClass?.simpleName}: " +
                        "${result.exceptionOrNull()?.message}",
                    isError = types == 0
                )
            }
        }
        if (!started) {
            DiagnosticsLog.log(
                "Floating window could not start. On HyperOS allow: Display over " +
                    "other apps + Display pop-up windows while running in background.",
                isError = true
            )
        }
        if (canDrawOverlays(this)) {
            showPill()
        } else {
            DiagnosticsLog.log(
                "Floating pill not shown: 'Display over other apps' is off for Stardive.",
                isError = true
            )
            AgentState.update { it.copy(overlayVisible = false) }
        }
        collectJob = scope.launch {
            AgentState.state.collect { state ->
                // Freefall state pill: ● Listening / Thinking / Working /
                // Paused / Done, with the detail as second line.
                val stateLabel = when {
                    state.countdown > 0 -> "● Paused — confirm"
                    state.listening || state.sessionActive && state.heard.isBlank() ->
                        "● Listening"
                    state.running && state.doing.startsWith("Thinking") -> "● Thinking"
                    state.running -> "● Working"
                    state.lastError.isNotBlank() -> "● Error"
                    state.status.startsWith("Done") -> "● Done"
                    else -> "● Stardive"
                }
                heardText?.text = stateLabel
                heardText?.setTextColor(when {
                    state.countdown > 0 -> Color.argb(255, 245, 197, 66)
                    state.lastError.isNotBlank() && !state.running ->
                        Color.argb(255, 255, 107, 129)
                    state.status.startsWith("Done") && !state.running ->
                        Color.argb(255, 74, 222, 128)
                    else -> Color.WHITE
                })
                doingText?.text = when {
                    state.countdown > 0 ->
                        "${state.countdownLabel} in ${state.countdown}s — tap Cancel"
                    state.heard.isNotBlank() && state.doing.isNotBlank() ->
                        "“${state.heard}” · ${state.doing}"
                    state.doing.isNotBlank() -> state.doing
                    state.heard.isNotBlank() -> "“${state.heard}”"
                    else -> state.status
                }
                cancelButton?.visibility =
                    if (state.countdown > 0) View.VISIBLE else View.GONE
                updateBorder(state)
                updateHighlight(state.highlight)
                updateCursor(state)
                updateSubtitle(state)
            }
        }
        // Settings (style/size/show) apply live even between state
        // emissions: re-render the cursor twice a second while shown.
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(500)
                if (cursorView != null) updateCursor(AgentState.state.value)
                updateSubtitle(AgentState.state.value)
            }
        }
    }

    /** Swiped from Recents: if a session is active, restart so Talk
     *  keeps working in other apps (HyperOS kills aggressively). */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val state = AgentState.state.value
        val restart = com.nabin.stardive.shared.LifecycleLogic
            .shouldRestartAfterTaskRemoved(state.sessionActive, state.running)
        DiagnosticsLog.log(
            "App task removed (session=${state.sessionActive}, running=${state.running}, restart=$restart)")
        if (restart) {
            val restartIntent = Intent(applicationContext, OverlayService::class.java)
            val pending = PendingIntent.getService(
                this, 3, restartIntent,
                PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE)
            val alarm = getSystemService(android.app.AlarmManager::class.java)
            runCatching {
                alarm.set(
                    android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    android.os.SystemClock.elapsedRealtime() + 1000, pending)
            }.onFailure {
                DiagnosticsLog.log("Overlay restart scheduling failed: ${it.message}", isError = true)
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        DiagnosticsLog.log("Overlay service destroyed")
        collectJob?.cancel()
        scope.cancel()
        pill?.let { runCatching { windowManager?.removeView(it) } }
        pill = null
        highlightView?.let { runCatching { windowManager?.removeView(it) } }
        highlightView = null
        cursorView?.let { runCatching { windowManager?.removeView(it) } }
        cursorView = null
        borderView?.let { runCatching { windowManager?.removeView(it) } }
        borderView = null
        subtitleView?.let { runCatching { windowManager?.removeView(it) } }
        subtitleView = null
        AgentState.update { it.copy(overlayVisible = false) }
        super.onDestroy()
    }

    private fun showPill() {
        if (pill != null) return
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        // Freefall companion pill: near-black capsule, subtle border.
        val pillBackground = GradientDrawable().apply {
            cornerRadius = dp(28).toFloat()
            setColor(Color.argb(242, 23, 23, 28))
            setStroke(dp(1), Color.argb(70, 255, 255, 255))
        }

        val heard = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            maxLines = 2
            text = "Stardive"
        }
        val doing = TextView(this).apply {
            setTextColor(Color.argb(255, 255, 255, 255))
            textSize = 13f
            maxLines = 2
        }
        heardText = heard
        doingText = doing

        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(heard)
            addView(doing)
        }

        fun pillButton(label: String, bg: Int, onClick: () -> Unit) = Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 13f
            isAllCaps = false
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(bg)
            }
            setPadding(dp(14), dp(6), dp(14), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8) }
            setOnClickListener { onClick() }
        }

        val cancel = pillButton("Cancel", Color.argb(255, 201, 60, 18)) {
            AgentState.countdownCancelled = true
        }.apply { visibility = View.GONE }
        cancelButton = cancel

        val stop = pillButton("■", Color.argb(255, 44, 44, 52)) {
            if (TalkSession.isActive) {
                TalkSession.stopSession("Stopped from floating pill")
            } else {
                AgentController.stop(this@OverlayService, "Stopped from floating pill")
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBackground
            elevation = dp(12).toFloat()
            setPadding(dp(18), dp(12), dp(14), dp(12))
            addView(texts)
            addView(cancel)
            addView(stop)
        }
        pill = root

        val params = overlayParams(
            OverlayWindowLogic.spec(OverlayWindowLogic.Kind.PILL)
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = dp(36)
            horizontalMargin = 0.04f
        }

        // Drag vertically to move the pill out of the way.
        var downY = 0f
        var startY = 0
        var moved = false
        root.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.rawY
                    startY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (event.rawY - downY).toInt()
                    if (abs(dy) > dp(6)) moved = true
                    params.y = (startY + dy).coerceAtLeast(0)
                    runCatching { wm.updateViewLayout(root, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        // Tap opens the app.
                        startActivity(
                            Intent(this, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                    true
                }
                else -> false
            }
        }

        runCatching { wm.addView(root, params) }
            .onSuccess {
                DiagnosticsLog.log("Floating pill shown")
                AgentState.update { it.copy(overlayVisible = true) }
            }
            .onFailure {
                DiagnosticsLog.log("Floating pill addView failed: ${it.message}", isError = true)
                AgentState.update { it.copy(overlayVisible = false) }
            }
    }

    /** True while border/cursor/subtitle/highlight must be off
     *  screen: model-screenshot capture, or after the watchdog
     *  cancelled a command (until the next command). */
    private fun stateHiddenForCapture(): Boolean {
        val state = AgentState.state.value
        return state.overlaysHiddenForScreenshot || state.agentOverlaySuppressed
    }

    /** Freefall companion: border box around the target element. */
    private fun updateHighlight(rect: com.nabin.stardive.shared.HighlightRect?) {
        if (!canDrawOverlays(this)) return
        val wm = windowManager ?: getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm
        if (rect == null) {
            highlightView?.let { runCatching { wm.removeView(it) } }
            highlightView = null
            return
        }
        val density = resources.displayMetrics.density
        if (stateHiddenForCapture()) {
            highlightView?.let { runCatching { wm.removeView(it) } }
            highlightView = null
            return
        }
        val view = highlightView ?: View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.argb(36, 242, 101, 52))
                setStroke((3 * density).toInt(), Color.argb(255, 242, 101, 52))
                cornerRadius = 12 * density
            }
        }.also { highlightView = it }
        val params = overlayParams(OverlayWindowLogic.spec(
            OverlayWindowLogic.Kind.HIGHLIGHT,
            (rect.right - rect.left).coerceAtLeast(24),
            (rect.bottom - rect.top).coerceAtLeast(24)
        )).apply {
            gravity = Gravity.TOP or Gravity.START
            x = rect.left; y = rect.top
        }
        runCatching {
            if (view.parent == null) wm.addView(view, params)
            else wm.updateViewLayout(view, params)
        }
    }

    /** Agent cursor / companion. Robot + Web Hero stay visible for
     *  the whole session posing per state; teardrop/dot appear while
     *  acting. Non-touchable and NOT FLAG_SECURE (v1.3.9 — secure
     *  overlays render black in recordings); hidden briefly during
     *  the model screenshot capture instead. */
    private fun updateCursor(state: AgentUiState) {
        if (!canDrawOverlays(this)) return
        val wm = windowManager ?: getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val (showCursor, style, cursorSize) = cursorSettings()
        val cursor = state.cursor
        val pose = CompanionLogic.poseFor(
            phase = cursor.phase,
            countdown = state.countdown,
            listening = state.listening,
            running = state.running,
            thinking = state.doing.startsWith("Thinking"),
            paused = state.status.contains("Paused", ignoreCase = true) ||
                state.doing.contains("Paused", ignoreCase = true),
            hasError = state.lastError.isNotBlank(),
            done = state.status.startsWith("Done")
        )
        val sessionCompanion = CompanionLogic.showsCompanionWhenIdle(style) &&
            (state.sessionActive || state.running || state.listening ||
                state.countdown > 0)
        if (state.overlaysHiddenForScreenshot ||
            state.agentOverlaySuppressed ||
            !showCursor || (!cursor.visible && !sessionCompanion)) {
            cursorView?.let { runCatching { wm.removeView(it) } }
            cursorView = null
            return
        }
        val density = resources.displayMetrics.density
        val size = (220 * density).toInt()
        val view = cursorView ?: CursorView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
        }.also { cursorView = it }
        // Acting: window centred on the target so the fingertip /
        // web-line lands exactly there. Idle companion: parked at the
        // top-right under the pill.
        val metrics = resources.displayMetrics
        val targetX = if (cursor.visible) cursor.x
            else metrics.widthPixels - (64 * density).toInt()
        val targetY = if (cursor.visible) cursor.y
            else (190 * density).toInt()
        view.cursor = cursor
        view.style = style
        view.sizeDp = cursorSize.dp.toFloat()
        view.pose = pose
        view.level = state.level
        view.invalidate()
        val params = overlayParams(OverlayWindowLogic.spec(
            OverlayWindowLogic.Kind.CURSOR, size, size
        )).apply {
            gravity = Gravity.TOP or Gravity.START
            x = targetX - size / 2
            y = targetY - size / 2
        }
        runCatching {
            if (view.parent == null) wm.addView(view, params)
            else wm.updateViewLayout(view, params)
        }.onFailure {
            DiagnosticsLog.log("Cursor overlay failed: ${it.message}", isError = true)
        }
    }

    private class CursorView(context: Context) : View(context) {
        var cursor: com.nabin.stardive.shared.CursorState =
            com.nabin.stardive.shared.CursorState()
        var style: CursorStyle = CursorStyle.ROBOT
        var sizeDp: Float = CursorSize.SMALL.dp.toFloat()
        var pose: CompanionPose = CompanionPose.IDLE
        var level: Float = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        private fun accent(): Int = when (style) {
            CursorStyle.WEB_HERO -> Color.argb(255, 37, 99, 235)
            CursorStyle.HOODED_MONARCH -> Color.argb(255, 34, 197, 94)
            CursorStyle.DOT -> Color.argb(255, 50, 214, 232)
            else -> Color.argb(255, 242, 101, 52)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f; val cy = height / 2f
            val d = resources.displayMetrics.density
            val accent = accent()
            // Gentle animation for listening rings / error shake / bob.
            if (pose == CompanionPose.LISTENING || pose == CompanionPose.ERROR ||
                pose == CompanionPose.IDLE) {
                postInvalidateDelayed(60)
            }
            // Trail to the target, styled per character.
            if (cursor.trail.size > 1) {
                val path = android.graphics.Path()
                cursor.trail.forEachIndexed { i, (tx, ty) ->
                    val px = cx + (tx - cursor.x); val py = cy + (ty - cursor.y)
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                when (style) {
                    CursorStyle.WEB_HERO -> {
                        // Web-line: pale strand with cross ticks.
                        paint.color = Color.argb(220, 240, 244, 255)
                        paint.strokeWidth = 2.5f * d
                        paint.pathEffect = null
                        canvas.drawPath(path, paint)
                        paint.strokeWidth = 1.5f * d
                        cursor.trail.forEach { (tx, ty) ->
                            val px = cx + (tx - cursor.x); val py = cy + (ty - cursor.y)
                            canvas.drawLine(px - 5 * d, py - 5 * d, px + 5 * d, py + 5 * d, paint)
                            canvas.drawLine(px - 5 * d, py + 5 * d, px + 5 * d, py - 5 * d, paint)
                        }
                    }
                    CursorStyle.HOODED_MONARCH -> {
                        // Green energy trail with sparks.
                        paint.color = Color.argb(200, 34, 197, 94)
                        paint.strokeWidth = 4 * d
                        paint.pathEffect = android.graphics.DashPathEffect(
                            floatArrayOf(0.1f, 9 * d), 0f)
                        canvas.drawPath(path, paint)
                        paint.pathEffect = null
                        paint.style = Paint.Style.FILL
                        paint.color = Color.argb(255, 134, 239, 172)
                        cursor.trail.forEachIndexed { i, (tx, ty) ->
                            if (i % 2 == 0) {
                                val px = cx + (tx - cursor.x); val py = cy + (ty - cursor.y)
                                canvas.drawCircle(px, py - 6 * d, 2.2f * d, paint)
                                canvas.drawCircle(px + 5 * d, py + 4 * d, 1.6f * d, paint)
                            }
                        }
                    }
                    else -> {
                        paint.color = Color.argb(200, 242, 101, 52)
                        paint.strokeWidth = 4 * d
                        paint.pathEffect = android.graphics.DashPathEffect(
                            floatArrayOf(0.1f, 10 * d), 0f)
                        canvas.drawPath(path, paint)
                        paint.pathEffect = null
                    }
                }
            }
            // Effects at the target point (window centre).
            when (cursor.phase) {
                CursorPhase.CLICK, CursorPhase.POINT -> {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 3 * d
                    paint.color = accent
                    canvas.drawCircle(cx, cy, 15 * d, paint)
                    paint.alpha = 110
                    canvas.drawCircle(cx, cy, 23 * d, paint)
                    paint.alpha = 255
                    if (style == CursorStyle.HOODED_MONARCH) {
                        paint.style = Paint.Style.FILL
                        paint.color = Color.argb(255, 187, 247, 208)
                        for (a in 0 until 8) {
                            val ang = a * Math.PI / 4
                            canvas.drawCircle(
                                cx + (20 * d * kotlin.math.cos(ang)).toFloat(),
                                cy + (20 * d * kotlin.math.sin(ang)).toFloat(),
                                2.4f * d, paint)
                        }
                    }
                }
                CursorPhase.LONG_PRESS -> {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 5 * d
                    paint.color = Color.argb(255, 245, 158, 11)
                    canvas.drawArc(cx - 20 * d, cy - 20 * d, cx + 20 * d, cy + 20 * d,
                        -90f, 360f * cursor.progress.coerceIn(0f, 1f), false, paint)
                }
                else -> Unit
            }
            when (style) {
                CursorStyle.TEARDROP -> drawTeardrop(canvas, cx, cy, d)
                CursorStyle.DOT -> {
                    paint.style = Paint.Style.FILL
                    paint.color = Color.argb(70, 50, 214, 232)
                    canvas.drawCircle(cx, cy, 22 * d, paint)
                    paint.color = accent
                    canvas.drawCircle(cx, cy, 10 * d, paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 3 * d
                    paint.color = Color.WHITE
                    canvas.drawCircle(cx, cy, 10 * d, paint)
                }
                else -> if (!drawSticker(canvas, cx, cy, d)) drawCompanion(canvas, cx, cy, d)
            }
            if (cursor.label.isNotBlank() && cursor.phase != CursorPhase.TYPING) {
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(230, 24, 20, 48)
                val text = cursor.label.take(28)
                paint.textSize = 12 * d
                val w = paint.measureText(text) + 20 * d
                val labelTop = cy + (sizeDp / 2 + 10) * d
                canvas.drawRoundRect(cx - w / 2, labelTop, cx + w / 2, labelTop + 26 * d,
                    13 * d, 13 * d, paint)
                paint.color = Color.WHITE
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText(text, cx, labelTop + 18 * d, paint)
            }
        }

        private val stickerCache = mutableMapOf<String, Bitmap?>()

        /** Personal sticker pack (assets/cursors/, gitignored, absent
         *  from public builds). Returns false to fall back to the
         *  drawn original character. */
        private fun drawSticker(canvas: Canvas, cx: Float, cy: Float, d: Float): Boolean {
            val dir = CompanionLogic.stickerAssetDir(style) ?: return false
            val index = CompanionLogic.stickerPoseIndex(pose)
            val key = "$dir/pose$index"
            val bitmap = stickerCache.getOrPut(key) {
                runCatching {
                    context.assets.open("cursors/$key.png").use {
                        BitmapFactory.decodeStream(it)
                    }
                }.getOrNull()
            } ?: return false
            val t = System.currentTimeMillis()
            val bob = if (pose == CompanionPose.IDLE || pose == CompanionPose.LISTENING)
                (kotlin.math.sin(t / 280.0) * 1.5 * d).toFloat() else 0f
            val shake = if (pose == CompanionPose.ERROR)
                (kotlin.math.sin(t / 40.0) * 2 * d).toFloat() else 0f
            if (pose == CompanionPose.LISTENING) {
                paint.style = Paint.Style.STROKE
                paint.color = accent()
                for (i in 1..2) {
                    paint.alpha = 160 - i * 55
                    paint.strokeWidth = 2.5f * d
                    canvas.drawCircle(cx, cy,
                        (sizeDp * 0.55f + i * 10 + level * 10) * d, paint)
                }
                paint.alpha = 255
            }
            val h = sizeDp * d
            val w = h * bitmap.width / bitmap.height
            // Anchor: pointing fingertip / palm lands on the target
            // for acting poses; other poses centre on it.
            val (ax, ay) = when (index) {
                0, 3 -> 0.16f to 0.40f
                5 -> 0.22f to 0.30f
                1 -> 0.82f to 0.22f
                6 -> 0.20f to 0.55f
                else -> 0.5f to 0.5f
            }
            val left = cx - ax * w + shake
            val top = cy - ay * h + bob
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(70, 0, 0, 0)
            canvas.drawOval(RectF(left + w * 0.2f, top + h * 0.94f,
                left + w * 0.8f, top + h * 1.02f), paint)
            canvas.drawBitmap(bitmap, null, RectF(left, top, left + w, top + h),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            if (pose == CompanionPose.ERROR) {
                paint.style = Paint.Style.FILL
                paint.color = Color.rgb(244, 63, 94)
                val badgeX = cx + (sizeDp * 0.42f) * d
                val badgeY = cy - (sizeDp * 0.48f) * d
                canvas.drawCircle(badgeX, badgeY, 10 * d, paint)
                paint.color = Color.WHITE
                paint.textSize = 13 * d
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText("!", badgeX, badgeY + 5 * d, paint)
            }
            return true
        }

        private fun drawTeardrop(canvas: Canvas, cx: Float, cy: Float, d: Float) {
            if (cursor.phase == CursorPhase.TYPING) {
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(230, 24, 20, 48)
                canvas.drawRoundRect(cx - 44 * d, cy - 58 * d, cx + 44 * d, cy - 30 * d,
                    14 * d, 14 * d, paint)
                paint.color = Color.WHITE
                paint.textSize = 13 * d
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText("Typing…", cx, cy - 39 * d, paint)
            }
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(70, 242, 101, 52)
            canvas.drawCircle(cx + 14 * d, cy + 18 * d, 30 * d, paint)
            val drop = android.graphics.Path().apply {
                moveTo(cx, cy)
                cubicTo(cx + 20 * d, cy + 4 * d, cx + 34 * d, cy + 16 * d,
                    cx + 32 * d, cy + 30 * d)
                cubicTo(cx + 30 * d, cy + 46 * d, cx + 16 * d, cy + 54 * d,
                    cx + 4 * d, cy + 48 * d)
                cubicTo(cx - 8 * d, cy + 42 * d, cx - 6 * d, cy + 22 * d, cx, cy)
                close()
            }
            paint.color = Color.argb(255, 242, 101, 52)
            canvas.drawPath(drop, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3 * d
            paint.color = Color.WHITE
            canvas.drawPath(drop, paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(110, 255, 255, 255)
            canvas.drawOval(cx + 8 * d, cy + 16 * d, cx + 20 * d, cy + 30 * d, paint)
            paint.color = Color.WHITE
            paint.textSize = 15 * d
            paint.textAlign = Paint.Align.CENTER
            val glyph = when (cursor.phase) {
                CursorPhase.CLICK -> "✓"
                CursorPhase.LONG_PRESS -> "Ⅱ"
                CursorPhase.TYPING -> "…"
                else -> ""
            }
            if (glyph.isNotEmpty()) canvas.drawText(glyph, cx + 13 * d, cy + 38 * d, paint)
        }

        // ---- Original chibi companions (Robot / Web Hero / Hooded
        // Monarch), drawn from paths only. No third-party artwork. ----

        private data class Palette(
            val primary: Int, val primaryDark: Int, val secondary: Int,
            val accentColor: Int, val eye: Int, val limb: Int, val leg: Int
        )

        private fun palette(): Palette = when (style) {
            CursorStyle.WEB_HERO -> Palette(
                Color.rgb(220, 38, 38), Color.rgb(153, 27, 27),
                Color.rgb(37, 99, 235), Color.rgb(239, 68, 68),
                Color.WHITE, Color.rgb(220, 38, 38), Color.rgb(30, 64, 175))
            CursorStyle.HOODED_MONARCH -> Palette(
                Color.rgb(22, 101, 52), Color.rgb(20, 83, 45),
                Color.rgb(156, 163, 175), Color.rgb(34, 197, 94),
                Color.rgb(251, 146, 60), Color.rgb(22, 101, 52),
                Color.rgb(55, 65, 81))
            else -> Palette(
                Color.rgb(215, 38, 61), Color.rgb(143, 18, 32),
                Color.rgb(242, 179, 61), Color.rgb(255, 209, 102),
                Color.rgb(125, 211, 252), Color.rgb(215, 38, 61),
                Color.rgb(180, 30, 50))
        }

        private fun shape(canvas: Canvas, path: android.graphics.Path, fill: Int, d: Float) {
            paint.style = Paint.Style.FILL
            paint.color = fill
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4.5f * d
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = Color.WHITE
            canvas.drawPath(path, paint)
            paint.strokeWidth = 1.4f * d
            paint.color = Color.argb(90, 20, 16, 32)
            canvas.drawPath(path, paint)
        }

        private fun limb(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float,
                         color: Int, d: Float, width: Float = 12f) {
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = Color.WHITE
            paint.strokeWidth = (width + 6) * d
            canvas.drawLine(x1, y1, x2, y2, paint)
            paint.color = color
            paint.strokeWidth = width * d
            canvas.drawLine(x1, y1, x2, y2, paint)
        }

        private fun hand(canvas: Canvas, x: Float, y: Float, r: Float, color: Int, d: Float) {
            paint.style = Paint.Style.FILL
            paint.color = color
            canvas.drawCircle(x, y, r, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3.5f * d
            paint.color = Color.WHITE
            canvas.drawCircle(x, y, r, paint)
        }

        private fun drawCompanion(canvas: Canvas, cx: Float, cy: Float, d: Float) {
            // Drawn at the old ~118dp design size, scaled to the
            // chosen cursor size around the target point so the
            // pointing hand stays exactly on target.
            canvas.save()
            val scale = sizeDp / 118f
            canvas.scale(scale, scale, cx, cy)
            drawCompanionScaled(canvas, cx, cy, d)
            canvas.restore()
        }

        private fun drawCompanionScaled(canvas: Canvas, cx: Float, cy: Float, d: Float) {
            val pal = palette()
            val time = System.currentTimeMillis()
            val bob = if (pose == CompanionPose.IDLE || pose == CompanionPose.LISTENING)
                (kotlin.math.sin(time / 320.0) * 2.5 * d).toFloat() else 0f
            val shake = if (pose == CompanionPose.ERROR)
                (kotlin.math.sin(time / 45.0) * 3.5 * d).toFloat() else 0f
            val acting = pose == CompanionPose.WORKING ||
                pose == CompanionPose.SCROLLING || pose == CompanionPose.CONFIRM
            // Body sits up-left of the target; the pointing hand /
            // palm / web-line reaches the target point (cx, cy).
            val bx = (if (acting) cx - 54 * d else cx) + shake
            val by = (if (acting) cy - 12 * d else cy - 4 * d) + bob
            fun x(v: Float) = bx + v * d
            fun y(v: Float) = by + v * d

            val sitting = pose == CompanionPose.PAUSED ||
                (style == CursorStyle.HOODED_MONARCH && pose == CompanionPose.THINKING)
            val crouch = style == CursorStyle.WEB_HERO && pose == CompanionPose.THINKING
            val tilt = when (pose) {
                CompanionPose.WORKING, CompanionPose.SCROLLING -> -7f
                CompanionPose.THINKING -> 6f
                else -> 0f
            }
            canvas.save()
            canvas.rotate(tilt, bx, by)

            // Cloak / cape behind the body.
            if (style == CursorStyle.HOODED_MONARCH) {
                val cape = android.graphics.Path().apply {
                    moveTo(x(-30f), y(-58f))
                    cubicTo(x(-52f), y(-20f), x(-48f), y(34f), x(-34f), y(56f))
                    lineTo(x(34f), y(56f))
                    cubicTo(x(48f), y(30f), x(50f), y(-24f), x(30f), y(-58f))
                    cubicTo(x(12f), y(-72f), x(-14f), y(-72f), x(-30f), y(-58f))
                    close()
                }
                shape(canvas, cape, pal.primaryDark, d)
            }

            // Legs / feet.
            val hipY = if (sitting) 26f else 22f
            val (lFoot, rFoot) = when {
                sitting -> (-30f to 52f) to (30f to 52f)
                crouch -> (-34f to 50f) to (34f to 50f)
                pose == CompanionPose.SCROLLING -> (-26f to 38f) to (16f to 54f)
                pose == CompanionPose.WORKING -> (-24f to 54f) to (22f to 50f)
                else -> (-20f to 54f) to (20f to 54f)
            }
            limb(canvas, x(-11f), y(hipY), x(lFoot.first), y(lFoot.second), pal.leg, d, 13f)
            limb(canvas, x(11f), y(hipY), x(rFoot.first), y(rFoot.second), pal.leg, d, 13f)
            hand(canvas, x(lFoot.first), y(lFoot.second), 8 * d, pal.primaryDark, d)
            hand(canvas, x(rFoot.first), y(rFoot.second), 8 * d, pal.primaryDark, d)

            // Torso.
            val torsoTop = if (sitting) -2f else -16f
            val torso = android.graphics.Path().apply {
                moveTo(x(-21f), y(torsoTop))
                cubicTo(x(-24f), y(8f), x(-20f), y(26f), x(-13f), y(30f))
                lineTo(x(13f), y(30f))
                cubicTo(x(20f), y(26f), x(24f), y(8f), x(21f), y(torsoTop))
                cubicTo(x(10f), y(torsoTop - 7f), x(-10f), y(torsoTop - 7f),
                    x(-21f), y(torsoTop))
                close()
            }
            shape(canvas, torso,
                if (style == CursorStyle.WEB_HERO) pal.secondary else pal.primary, d)
            when (style) {
                CursorStyle.ROBOT -> {
                    val chest = android.graphics.Path().apply {
                        moveTo(x(-14f), y(-8f)); lineTo(x(14f), y(-8f))
                        lineTo(x(10f), y(14f)); lineTo(x(-10f), y(14f)); close()
                    }
                    shape(canvas, chest, pal.secondary, d)
                    paint.style = Paint.Style.FILL
                    paint.color = Color.argb(90, 125, 211, 252)
                    canvas.drawCircle(x(0f), y(3f), 11 * d, paint)
                    paint.color = Color.rgb(186, 240, 253)
                    canvas.drawCircle(x(0f), y(3f), 6 * d, paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 2 * d
                    paint.color = Color.WHITE
                    canvas.drawCircle(x(0f), y(3f), 6 * d, paint)
                }
                CursorStyle.WEB_HERO -> {
                    val chest = android.graphics.Path().apply {
                        moveTo(x(-16f), y(-12f)); lineTo(x(16f), y(-12f))
                        lineTo(x(11f), y(12f)); lineTo(x(-11f), y(12f)); close()
                    }
                    shape(canvas, chest, pal.primary, d)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 1.4f * d
                    paint.color = Color.argb(160, 90, 10, 10)
                    for (i in -2..2) {
                        canvas.drawLine(x(i * 7f), y(-11f), x(i * 5f), y(11f), paint)
                    }
                    canvas.drawArc(x(-15f), y(-8f), x(15f), y(10f), 15f, 150f, false, paint)
                    canvas.drawArc(x(-13f), y(-2f), x(13f), y(14f), 15f, 150f, false, paint)
                }
                CursorStyle.HOODED_MONARCH -> {
                    paint.style = Paint.Style.FILL
                    paint.color = Color.rgb(120, 83, 45)
                    canvas.drawRoundRect(x(-18f), y(18f), x(18f), y(27f), 4 * d, 4 * d, paint)
                    paint.color = Color.rgb(242, 179, 61)
                    canvas.drawCircle(x(-15f), y(-9f), 5 * d, paint)
                    canvas.drawCircle(x(15f), y(-9f), 5 * d, paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 2 * d
                    paint.color = Color.rgb(242, 179, 61)
                    canvas.drawLine(x(-15f), y(-9f), x(0f), y(2f), paint)
                    canvas.drawLine(x(15f), y(-9f), x(0f), y(2f), paint)
                }
                else -> Unit
            }

            // Arms per pose. Working/scrolling/confirm: right hand
            // reaches the target point.
            val shoulderL = -19f to (torsoTop + 6f)
            val shoulderR = 19f to (torsoTop + 6f)
            val targetLocal = (54f to 12f) // (cx,cy) in body units when acting
            val (lHand, rHand) = when (pose) {
                CompanionPose.LISTENING -> (-36f to 16f) to (40f to -30f)
                CompanionPose.THINKING -> (-34f to 18f) to (12f to -24f)
                CompanionPose.WORKING, CompanionPose.SCROLLING ->
                    (-38f to 8f) to targetLocal
                CompanionPose.CONFIRM ->
                    if (style == CursorStyle.HOODED_MONARCH)
                        (-36f to -26f) to (38f to -26f)
                    else (-36f to 16f) to targetLocal
                CompanionPose.TYPING -> (-22f to 26f) to (22f to 26f)
                CompanionPose.PAUSED -> (-30f to 38f) to (30f to 38f)
                CompanionPose.ERROR -> (-38f to -28f) to (38f to -28f)
                CompanionPose.DONE -> (-30f to 22f) to (40f to -34f)
                CompanionPose.IDLE -> (-36f to 14f) to (36f to 14f)
            }
            val armColor = if (style == CursorStyle.WEB_HERO) pal.primary else pal.limb
            limb(canvas, x(shoulderL.first), y(shoulderL.second),
                x(lHand.first), y(lHand.second), armColor, d)
            limb(canvas, x(shoulderR.first), y(shoulderR.second),
                x(rHand.first), y(rHand.second), armColor, d)
            val handColor = when (style) {
                CursorStyle.HOODED_MONARCH -> Color.rgb(156, 163, 175)
                CursorStyle.ROBOT -> pal.secondary
                else -> pal.primary
            }
            hand(canvas, x(lHand.first), y(lHand.second), 9 * d, handColor, d)
            // Right hand: palm-out / thumbs-up / pointing variants.
            when {
                pose == CompanionPose.CONFIRM &&
                    style != CursorStyle.HOODED_MONARCH -> {
                    hand(canvas, cx, cy, 15 * d, handColor, d)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 3 * d
                    paint.strokeCap = Paint.Cap.ROUND
                    paint.color = handColor
                    for (i in -1..1) {
                        canvas.drawLine(cx + i * 8 * d, cy - 12 * d,
                            cx + i * 10 * d, cy - 24 * d, paint)
                    }
                    paint.color = Color.argb(255, 245, 158, 11)
                    paint.strokeWidth = 3.5f * d
                    canvas.drawCircle(cx, cy, 30 * d, paint)
                }
                pose == CompanionPose.DONE -> {
                    hand(canvas, x(rHand.first), y(rHand.second), 10 * d, handColor, d)
                    limb(canvas, x(rHand.first), y(rHand.second - 6f),
                        x(rHand.first), y(rHand.second - 22f), handColor, d, 8f)
                }
                pose == CompanionPose.WORKING -> {
                    hand(canvas, x(rHand.first - 8f), y(rHand.second), 9 * d, handColor, d)
                    limb(canvas, x(rHand.first - 4f), y(rHand.second), cx, cy,
                        handColor, d, 7f)
                }
                else -> hand(canvas, x(rHand.first), y(rHand.second), 9 * d, handColor, d)
            }

            // Head.
            val headCy = if (sitting) -30f else -44f
            val headTilt = when (pose) {
                CompanionPose.THINKING -> 9f
                CompanionPose.PAUSED -> 5f
                else -> 0f
            }
            canvas.save()
            canvas.rotate(headTilt, x(0f), y(headCy))
            when (style) {
                CursorStyle.ROBOT -> {
                    // Crest fin + ear discs.
                    val fin = android.graphics.Path().apply {
                        moveTo(x(-6f), y(headCy - 30f)); lineTo(x(8f), y(headCy - 34f))
                        lineTo(x(12f), y(headCy - 18f)); lineTo(x(-2f), y(headCy - 16f)); close()
                    }
                    shape(canvas, fin, pal.secondary, d)
                    hand(canvas, x(-30f), y(headCy + 2f), 8 * d, pal.secondary, d)
                    hand(canvas, x(30f), y(headCy + 2f), 8 * d, pal.secondary, d)
                    val helmet = android.graphics.Path().apply {
                        moveTo(x(-29f), y(headCy + 16f))
                        cubicTo(x(-31f), y(headCy - 22f), x(-16f), y(headCy - 31f),
                            x(0f), y(headCy - 31f))
                        cubicTo(x(16f), y(headCy - 31f), x(31f), y(headCy - 22f),
                            x(29f), y(headCy + 16f))
                        cubicTo(x(24f), y(headCy + 28f), x(-24f), y(headCy + 28f),
                            x(-29f), y(headCy + 16f))
                        close()
                    }
                    shape(canvas, helmet, pal.primary, d)
                    val face = android.graphics.Path().apply {
                        moveTo(x(-19f), y(headCy - 12f))
                        cubicTo(x(-8f), y(headCy - 19f), x(8f), y(headCy - 19f),
                            x(19f), y(headCy - 12f))
                        cubicTo(x(20f), y(headCy + 8f), x(13f), y(headCy + 22f),
                            x(0f), y(headCy + 23f))
                        cubicTo(x(-13f), y(headCy + 22f), x(-20f), y(headCy + 8f),
                            x(-19f), y(headCy - 12f))
                        close()
                    }
                    shape(canvas, face, pal.secondary, d)
                    // Glowing angled eyes.
                    for (side in listOf(-1f, 1f)) {
                        val eye = android.graphics.Path().apply {
                            moveTo(x(side * 15f), y(headCy - 3f))
                            lineTo(x(side * 4f), y(headCy + 1f))
                            lineTo(x(side * 5f), y(headCy + 7f))
                            lineTo(x(side * 14f), y(headCy + 4f))
                            close()
                        }
                        paint.style = Paint.Style.FILL
                        paint.color = Color.argb(90, 125, 211, 252)
                        canvas.drawPath(eye, paint)
                        paint.color = Color.rgb(224, 242, 254)
                        canvas.drawPath(eye, paint)
                    }
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 2 * d
                    paint.color = Color.argb(170, 120, 72, 10)
                    for (i in -1..1) {
                        canvas.drawLine(x(i * 6f), y(headCy + 14f),
                            x(i * 6f), y(headCy + 19f), paint)
                    }
                }
                CursorStyle.WEB_HERO -> {
                    val mask = android.graphics.Path().apply {
                        moveTo(x(-28f), y(headCy + 14f))
                        cubicTo(x(-30f), y(headCy - 24f), x(-15f), y(headCy - 32f),
                            x(0f), y(headCy - 32f))
                        cubicTo(x(15f), y(headCy - 32f), x(30f), y(headCy - 24f),
                            x(28f), y(headCy + 14f))
                        cubicTo(x(22f), y(headCy + 27f), x(-22f), y(headCy + 27f),
                            x(-28f), y(headCy + 14f))
                        close()
                    }
                    shape(canvas, mask, pal.primary, d)
                    // Simplified web pattern (original line work).
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 1.4f * d
                    paint.color = Color.argb(150, 100, 12, 12)
                    for (i in -2..2) {
                        canvas.drawLine(x(i * 11f), y(headCy - 27f),
                            x(i * 9f), y(headCy + 22f), paint)
                    }
                    canvas.drawArc(x(-27f), y(headCy - 20f), x(27f), y(headCy + 8f),
                        10f, 160f, false, paint)
                    canvas.drawArc(x(-25f), y(headCy - 8f), x(25f), y(headCy + 18f),
                        10f, 160f, false, paint)
                    canvas.drawArc(x(-21f), y(headCy + 2f), x(21f), y(headCy + 24f),
                        10f, 160f, false, paint)
                    // Big white eyes, black outline.
                    for (side in listOf(-1f, 1f)) {
                        val eye = android.graphics.Path().apply {
                            moveTo(x(side * 19f), y(headCy - 8f))
                            cubicTo(x(side * 10f), y(headCy - 13f), x(side * 3f),
                                y(headCy - 6f), x(side * 4f), y(headCy + 3f))
                            cubicTo(x(side * 8f), y(headCy + 10f), x(side * 17f),
                                y(headCy + 8f), x(side * 19f), y(headCy - 8f))
                            close()
                        }
                        paint.style = Paint.Style.FILL
                        paint.color = Color.WHITE
                        canvas.drawPath(eye, paint)
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = 3.5f * d
                        paint.color = Color.rgb(17, 24, 39)
                        canvas.drawPath(eye, paint)
                    }
                }
                CursorStyle.HOODED_MONARCH -> {
                    // Hood around a metal mask.
                    val hood = android.graphics.Path().apply {
                        moveTo(x(-34f), y(headCy + 24f))
                        cubicTo(x(-38f), y(headCy - 26f), x(-18f), y(headCy - 40f),
                            x(0f), y(headCy - 40f))
                        cubicTo(x(18f), y(headCy - 40f), x(38f), y(headCy - 26f),
                            x(34f), y(headCy + 24f))
                        cubicTo(x(24f), y(headCy + 16f), x(-24f), y(headCy + 16f),
                            x(-34f), y(headCy + 24f))
                        close()
                    }
                    shape(canvas, hood, pal.primary, d)
                    val mask = android.graphics.Path().apply {
                        moveTo(x(-20f), y(headCy - 16f))
                        cubicTo(x(-9f), y(headCy - 24f), x(9f), y(headCy - 24f),
                            x(20f), y(headCy - 16f))
                        cubicTo(x(21f), y(headCy + 6f), x(14f), y(headCy + 22f),
                            x(0f), y(headCy + 24f))
                        cubicTo(x(-14f), y(headCy + 22f), x(-21f), y(headCy + 6f),
                            x(-20f), y(headCy - 16f))
                        close()
                    }
                    shape(canvas, mask, Color.rgb(203, 213, 225), d)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 1.6f * d
                    paint.color = Color.argb(140, 71, 85, 105)
                    canvas.drawLine(x(0f), y(headCy - 20f), x(0f), y(headCy + 8f), paint)
                    canvas.drawLine(x(-16f), y(headCy + 6f), x(-7f), y(headCy + 18f), paint)
                    canvas.drawLine(x(16f), y(headCy + 6f), x(7f), y(headCy + 18f), paint)
                    for (side in listOf(-1f, 1f)) {
                        val eye = android.graphics.Path().apply {
                            moveTo(x(side * 15f), y(headCy - 5f))
                            lineTo(x(side * 4f), y(headCy - 1f))
                            lineTo(x(side * 5f), y(headCy + 5f))
                            lineTo(x(side * 14f), y(headCy + 2f))
                            close()
                        }
                        paint.style = Paint.Style.FILL
                        paint.color = Color.argb(100, 251, 146, 60)
                        canvas.drawPath(eye, paint)
                        paint.color = Color.rgb(255, 237, 213)
                        canvas.drawPath(eye, paint)
                    }
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 2 * d
                    paint.color = Color.argb(190, 71, 85, 105)
                    for (i in -1..1) {
                        canvas.drawLine(x(i * 5f), y(headCy + 13f),
                            x(i * 5f), y(headCy + 18f), paint)
                    }
                }
                else -> Unit
            }
            // Glossy highlight.
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(70, 255, 255, 255)
            canvas.drawOval(x(-22f), y(headCy - 26f), x(-8f), y(headCy - 12f), paint)
            canvas.restore()

            // Pose extras.
            when (pose) {
                CompanionPose.LISTENING -> {
                    val ringBase = 34f + level.coerceIn(0f, 1f) * 22f +
                        ((time / 90) % 3) * 4f
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 3 * d
                    for (i in 0..2) {
                        paint.color = accent()
                        paint.alpha = 200 - i * 55
                        canvas.drawCircle(x(0f), y(headCy), (ringBase + i * 13f) * d, paint)
                    }
                    paint.alpha = 255
                }
                CompanionPose.TYPING -> {
                    paint.style = Paint.Style.FILL
                    paint.color = Color.argb(235, 24, 20, 48)
                    canvas.drawRoundRect(x(-34f), y(38f), x(34f), y(58f), 8 * d, 8 * d, paint)
                    paint.color = Color.WHITE
                    for (row in 0..1) for (col in 0..4) {
                        canvas.drawCircle(
                            x(-22f + col * 11f), y(45f + row * 8f), 2.4f * d, paint)
                    }
                }
                CompanionPose.ERROR -> {
                    paint.style = Paint.Style.FILL
                    paint.color = Color.rgb(244, 63, 94)
                    canvas.drawCircle(x(42f), y(-72f), 14 * d, paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 3 * d
                    paint.color = Color.WHITE
                    canvas.drawCircle(x(42f), y(-72f), 14 * d, paint)
                    paint.style = Paint.Style.FILL
                    paint.textSize = 18 * d
                    paint.textAlign = Paint.Align.CENTER
                    canvas.drawText("!", x(42f), y(-66f), paint)
                }
                CompanionPose.DONE -> {
                    paint.style = Paint.Style.FILL
                    paint.color = Color.rgb(34, 197, 94)
                    canvas.drawCircle(x(-42f), y(-72f), 13 * d, paint)
                    paint.color = Color.WHITE
                    paint.textSize = 16 * d
                    paint.textAlign = Paint.Align.CENTER
                    canvas.drawText("✓", x(-42f), y(-66f), paint)
                }
                else -> Unit
            }
            canvas.restore()
        }
    }

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        }

    /**
     * LayoutParams from the pure OverlayWindowLogic spec. No overlay
     * window is FLAG_SECURE (v1.3.9): a secure full-screen border
     * rendered as an opaque black layer in screen recordings even
     * though its centre is transparent on the device. Overlays can
     * therefore appear in screenshots; AgentController hides
     * border/cursor/subtitle/highlight briefly during the model
     * screenshot capture instead. The pill stays visible throughout.
     */
    private fun overlayParams(
        spec: OverlayWindowLogic.Spec
    ): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            spec.width, spec.height, overlayType(), spec.flags, spec.format
        ).apply { alpha = spec.alpha }

    /**
     * Animated rainbow border around the inside perimeter of the
     * screen while the agent is active (listening / thinking /
     * working / countdown), like the Bhavishya reference videos.
     * Full-screen but FLAG_NOT_TOUCHABLE, so it can never block a
     * tap, swipe or accessibility action, with a transparent centre
     * (only the edge stroke is drawn). NOT FLAG_SECURE (v1.3.9):
     * a secure full-screen layer renders as opaque black in screen
     * recordings/screenshots, which hid the whole screen in the
     * user's recording. It is hidden briefly during the model
     * screenshot capture instead. No overlay permission means no
     * border and no crash — the pill already logs that case.
     */
    private fun updateBorder(state: AgentUiState) {
        if (!canDrawOverlays(this)) {
            borderView?.let { runCatching { windowManager?.removeView(it) } }
            borderView = null
            return
        }
        val wm = windowManager ?: getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm
        if (state.overlaysHiddenForScreenshot ||
            state.agentOverlaySuppressed) {
            // Capture/watchdog hide is immediate — no fade, so the
            // border cannot leak into the model screenshot.
            borderView?.let { runCatching { wm.removeView(it) } }
            borderView = null
            return
        }
        if (!RainbowBorderLogic.isVisible(state)) {
            // Fade out, then detach; the view stops its frame loop
            // on detach so nothing animates while hidden.
            borderView?.beginFadeOut {
                borderView?.let { runCatching { wm.removeView(it) } }
                borderView = null
            }
            return
        }
        val view = borderView ?: RainbowBorderView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
        }.also { borderView = it }
        view.beginFadeIn()
        if (view.parent == null) {
            val params = overlayParams(
                OverlayWindowLogic.spec(OverlayWindowLogic.Kind.BORDER)
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0; y = 0
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                }
            }
            runCatching { wm.addView(view, params) }
                .onFailure {
                    DiagnosticsLog.log("Rainbow border overlay failed: ${it.message}",
                        isError = true)
                    borderView = null
                }
        }
    }

    /**
     * Subtitle bubble above the floating character, like the
     * reference videos: the user's live transcript while listening,
     * the agent's narration/status while working (the same text the
     * pill shows — see SubtitleLogic). Plain white bubble, dark
     * text, small tail toward the character; clamped on-screen and
     * flipped below the character near the top edge. When no
     * character is on screen (cursor styles that only appear while
     * acting, or cursor off) it sits centred under the pill.
     * Non-touchable and NOT FLAG_SECURE like the rest of the
     * overlay (v1.3.9); hidden briefly during model screenshots.
     */
    private fun updateSubtitle(state: AgentUiState) {
        if (!canDrawOverlays(this)) {
            subtitleView?.let { runCatching { windowManager?.removeView(it) } }
            subtitleView = null
            return
        }
        val text = SubtitleLogic.textFor(state)
        val wm = windowManager ?: getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm
        if (text.isBlank()) {
            subtitleView?.let { runCatching { wm.removeView(it) } }
            subtitleView = null
            return
        }
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val metrics = resources.displayMetrics
        val screenW = metrics.widthPixels
        val screenH = metrics.heightPixels
        val (showCursor, style, cursorSize) = cursorSettings()
        val cursor = state.cursor
        val sessionCompanion = CompanionLogic.showsCompanionWhenIdle(style) &&
            (state.sessionActive || state.running || state.listening ||
                state.countdown > 0)
        val hasCharacter = showCursor && (cursor.visible || sessionCompanion)
        val anchorX: Int
        val anchorY: Int
        val characterHalf: Int
        if (hasCharacter) {
            anchorX = if (cursor.visible) cursor.x else screenW - dp(64)
            anchorY = if (cursor.visible) cursor.y else dp(190)
            characterHalf = dp(cursorSize.dp / 2)
        } else {
            anchorX = screenW / 2
            anchorY = dp(112)
            characterHalf = 0
        }
        val bubbleWidth = minOf(dp(340), screenW - dp(32)).coerceAtLeast(dp(160))
        val view = subtitleView ?: SubtitleView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
        }.also { subtitleView = it }
        val bubbleHeight = view.measureHeight(text, bubbleWidth)
        val margin = dp(12)
        val left = SubtitleLogic.bubbleLeft(anchorX, bubbleWidth, screenW, margin)
        val placement = if (hasCharacter) {
            SubtitleLogic.bubbleTop(
                anchorY, bubbleHeight, screenH, margin, dp(10), characterHalf)
        } else {
            SubtitleLogic.Placement(anchorY, flippedBelow = true)
        }
        view.setCaption(
            text,
            tailCenterX = SubtitleLogic.tailCenterX(anchorX, left, bubbleWidth, dp(28)),
            flippedBelow = placement.flippedBelow
        )
        val params = overlayParams(OverlayWindowLogic.spec(
            OverlayWindowLogic.Kind.SUBTITLE, bubbleWidth, bubbleHeight
        )).apply {
            gravity = Gravity.TOP or Gravity.START
            x = left; y = placement.top
        }
        runCatching {
            if (view.parent == null) wm.addView(view, params)
            else wm.updateViewLayout(view, params)
        }.onFailure {
            DiagnosticsLog.log("Subtitle overlay failed: ${it.message}", isError = true)
        }
    }

    /**
     * The rainbow screen-edge border: a thin saturated sweep-gradient
     * stroke following the display's rounded corners, with wider
     * low-alpha strokes underneath as the soft inner glow. The
     * gradient rotates continuously (colours flow around the edge)
     * on a Choreographer loop throttled to ~30fps, running only
     * while the view is attached and visible/fading.
     */
    private class RainbowBorderView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
        }
        private var shader: SweepGradient? = null
        private val matrix = Matrix()
        private var fadeInStart = 0L
        private var fadeOutStart = 0L
        private var onFadeOutComplete: (() -> Unit)? = null
        private var lastFrameMs = 0L
        private var framePosted = false

        private val frameCallback = Choreographer.FrameCallback {
            framePosted = false
            if (!isAttachedToWindow) return@FrameCallback
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastFrameMs >= 33L) {
                lastFrameMs = now
                invalidate()
            }
            if (fadeOutStart > 0L && now - fadeOutStart >= FADE_MS) {
                val done = onFadeOutComplete
                onFadeOutComplete = null
                done?.invoke()
                return@FrameCallback
            }
            postFrame()
        }

        private fun postFrame() {
            if (!framePosted && isAttachedToWindow) {
                framePosted = true
                Choreographer.getInstance().postFrameCallback(frameCallback)
            }
        }

        fun beginFadeIn() {
            if (fadeOutStart > 0L || fadeInStart == 0L) {
                fadeInStart = android.os.SystemClock.elapsedRealtime()
            }
            fadeOutStart = 0L
            onFadeOutComplete = null
            postFrame()
            invalidate()
        }

        fun beginFadeOut(onComplete: () -> Unit) {
            if (!isAttachedToWindow) {
                onComplete()
                return
            }
            if (fadeOutStart == 0L) {
                fadeOutStart = android.os.SystemClock.elapsedRealtime()
            }
            onFadeOutComplete = onComplete
            postFrame()
            invalidate()
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            postFrame()
        }

        override fun onDetachedFromWindow() {
            Choreographer.getInstance().removeFrameCallback(frameCallback)
            framePosted = false
            super.onDetachedFromWindow()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            shader = if (w > 0 && h > 0) {
                SweepGradient(w / 2f, h / 2f, RainbowBorderLogic.COLORS, null)
            } else null
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val gradient = shader ?: return
            if (width == 0 || height == 0) return
            val density = resources.displayMetrics.density
            val now = android.os.SystemClock.elapsedRealtime()
            val fade = when {
                fadeOutStart > 0L ->
                    1f - ((now - fadeOutStart).toFloat() / FADE_MS).coerceIn(0f, 1f)
                fadeInStart > 0L ->
                    ((now - fadeInStart).toFloat() / FADE_MS).coerceIn(0f, 1f)
                else -> 1f
            }
            if (fade <= 0f) return
            matrix.setRotate(
                RainbowBorderLogic.rotationDegrees(now), width / 2f, height / 2f)
            gradient.setLocalMatrix(matrix)
            paint.shader = gradient
            // Follow the display's own rounded corners when the
            // platform reports them (API 31+), else a typical radius.
            val cornerRadius = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                rootWindowInsets
                    ?.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_LEFT)
                    ?.radius?.toFloat()
            } else null) ?: 30f * density
            val inset = 2.75f * density
            val rect = RectF(inset, inset, width - inset, height - inset)
            val radius = (cornerRadius - inset).coerceAtLeast(8f * density)
            // Soft inner glow first (wide, faint), thin bright core last.
            val strokes = listOf(
                18f to 26, 12f to 44, 7f to 72, 3.5f to 255
            )
            for ((widthDp, alpha) in strokes) {
                paint.strokeWidth = widthDp * density
                paint.alpha = (alpha * fade).toInt().coerceIn(0, 255)
                canvas.drawRoundRect(rect, radius, radius, paint)
            }
            paint.alpha = 255
            paint.shader = null
        }

        companion object {
            private const val FADE_MS = 250L
        }
    }

    /**
     * Plain white subtitle bubble with dark text and a small tail
     * pointing at the character (down when above it, up when flipped
     * below). Text wraps to at most 3 lines, ellipsised beyond.
     * Software layer so the soft shadow renders on every device.
     */
    private class SubtitleView(context: Context) : View(context) {
        private var caption: String = ""
        private var tailCenterX: Int = 0
        private var flippedBelow: Boolean = false
        private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(17, 24, 39)
            textSize = 16f * resources.displayMetrics.scaledDensity
        }
        private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(248, 255, 255, 255)
            style = Paint.Style.FILL
            setShadowLayer(
                10f * resources.displayMetrics.density, 0f,
                3f * resources.displayMetrics.density, Color.argb(90, 0, 0, 0))
        }

        init {
            setLayerType(LAYER_TYPE_SOFTWARE, null)
        }

        private fun density() = resources.displayMetrics.density

        private fun layoutFor(text: String, bubbleWidth: Int): StaticLayout {
            val textWidth = (bubbleWidth - (32 * density()).toInt()).coerceAtLeast(48)
            return StaticLayout.Builder
                .obtain(text, 0, text.length, textPaint, textWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(0f, 1.15f)
                .setMaxLines(3)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
        }

        fun measureHeight(text: String, bubbleWidth: Int): Int {
            val layout = layoutFor(text, bubbleWidth)
            return layout.height + (24 * density()).toInt() +
                (10 * density()).toInt() // padding + tail
        }

        fun setCaption(text: String, tailCenterX: Int, flippedBelow: Boolean) {
            caption = text
            this.tailCenterX = tailCenterX
            this.flippedBelow = flippedBelow
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (caption.isBlank() || width == 0) return
            val d = density()
            val tailH = 10f * d
            val bubbleTop = if (flippedBelow) tailH else 0f
            val bubbleBottom = if (flippedBelow) height.toFloat() else height - tailH
            val radius = 18f * d
            val path = android.graphics.Path().apply {
                addRoundRect(
                    RectF(0f, bubbleTop, width.toFloat(), bubbleBottom),
                    radius, radius, android.graphics.Path.Direction.CW)
                val halfTail = 9f * d
                if (flippedBelow) {
                    moveTo(tailCenterX - halfTail, bubbleTop + 1f)
                    lineTo(tailCenterX.toFloat(), 0f)
                    lineTo(tailCenterX + halfTail, bubbleTop + 1f)
                } else {
                    moveTo(tailCenterX - halfTail, bubbleBottom - 1f)
                    lineTo(tailCenterX.toFloat(), height.toFloat())
                    lineTo(tailCenterX + halfTail, bubbleBottom - 1f)
                }
                close()
            }
            canvas.drawPath(path, bubblePaint)
            val layout = layoutFor(caption, width)
            canvas.save()
            canvas.translate(16f * d, bubbleTop + 12f * d)
            layout.draw(canvas)
            canvas.restore()
        }
    }


    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID, "Stardive agent", NotificationManager.IMPORTANCE_LOW
                ).apply { description = "Shows while the voice agent is active" }
            )
        }
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Stardive is listening")
            .setContentText("Say \"stop\" or use the floating pill to end the session.")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(
                android.R.drawable.ic_media_pause, "Stop",
                PendingIntent.getService(
                    this, 1,
                    Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Service may already be running when overlay permission is
        // granted later, or pill was removed: re-show on every start.
        if (canDrawOverlays(this) && pill == null) showPill()
        if (intent?.action == ACTION_TEST) {
            DiagnosticsLog.log("Floating window test started")
            val (w, h) = resources.displayMetrics.let { it.widthPixels to it.heightPixels }
            scope.launch {
                // Pose tour so the chosen companion style can be
                // verified: Listening -> Thinking -> Working -> Done.
                AgentState.update { it.copy(
                    doing = "Floating window test — Listening",
                    heard = "Open Spotify and make a wedding playlist",
                    listening = true, sessionActive = true, lastError = "",
                    status = "Listening…",
                    cursor = com.nabin.stardive.shared.CursorState()) }
                kotlinx.coroutines.delay(1300)
                AgentState.update { it.copy(
                    doing = "Thinking…", listening = false, running = true) }
                kotlinx.coroutines.delay(1200)
                AgentState.update { it.copy(
                    doing = "Opening Spotify and creating your playlist",
                    cursor = com.nabin.stardive.shared.CursorState(
                        w / 2, h / 2, CursorPhase.CLICK, "Test tap",
                        trail = com.nabin.stardive.shared.CursorLogic
                            .trailPoints(w / 4, h / 3, w / 2, h / 2))) }
                kotlinx.coroutines.delay(1500)
                AgentState.update { it.copy(
                    doing = "Done", running = false, status = "Done: test",
                    cursor = com.nabin.stardive.shared.CursorState()) }
                kotlinx.coroutines.delay(1200)
                AgentState.update { it.copy(
                    sessionActive = false, status = "Idle — tap Talk and say what to do.",
                    cursor = com.nabin.stardive.shared.CursorState()) }
                if (!AgentState.state.value.sessionActive &&
                    !AgentState.state.value.running) stopSelf()
            }
        }
        if (intent?.action == ACTION_STOP) {
            if (TalkSession.isActive) TalkSession.stopSession("Stopped from notification")
            else AgentController.stop(this, "Stopped from notification")
            stopSelf()
        }
        return START_STICKY
    }

    companion object {
        const val ACTION_STOP = "com.nabin.stardive.STOP"
        const val ACTION_TEST = "com.nabin.stardive.TEST_OVERLAY"
        private const val CHANNEL_ID = "stardive_agent"
        private const val NOTIFICATION_ID = 42

        fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

        fun start(context: Context) {
            val intent = Intent(context, OverlayService::class.java)
            if (!canDrawOverlays(context)) {
                DiagnosticsLog.log(
                    "Overlay start requested but 'Display over other apps' is off — " +
                        "pill/cursor cannot show. HyperOS: also allow pop-up windows " +
                        "while running in background.",
                    isError = true
                )
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure {
                DiagnosticsLog.log(
                    "Overlay service start failed: ${it.javaClass.simpleName}: ${it.message}",
                    isError = true
                )
                // Fallback: plain service start (may still show pill).
                runCatching { context.startService(intent) }
            }
        }

        /** Settings/setup verification: pill + cursor for 5 seconds. */
        fun test(context: Context) {
            val intent = Intent(context, OverlayService::class.java)
                .setAction(ACTION_TEST)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else context.startService(intent)
            }.onFailure {
                DiagnosticsLog.log("Overlay test start failed: ${it.message}", isError = true)
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, OverlayService::class.java)) }
        }
    }
}
