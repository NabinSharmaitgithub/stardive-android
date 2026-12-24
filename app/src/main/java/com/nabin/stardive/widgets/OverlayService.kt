package com.nabin.stardive.widgets

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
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
import com.nabin.stardive.shared.CursorPhase
import com.nabin.stardive.shared.DiagnosticsLog
import android.graphics.Canvas
import android.graphics.Paint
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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var collectJob: Job? = null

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
                updateHighlight(state.highlight)
                updateCursor(state.cursor)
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

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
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
        val view = highlightView ?: View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.argb(36, 242, 101, 52))
                setStroke((3 * density).toInt(), Color.argb(255, 242, 101, 52))
                cornerRadius = 12 * density
            }
        }.also { highlightView = it }
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            (rect.right - rect.left).coerceAtLeast(24),
            (rect.bottom - rect.top).coerceAtLeast(24),
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_SECURE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = rect.left; y = rect.top
        }
        runCatching {
            if (view.parent == null) wm.addView(view, params)
            else wm.updateViewLayout(view, params)
        }
    }

    /** Agent cursor: pointer + click ripple / swipe trail / typing /
     *  long-press ring. Non-touchable and FLAG_SECURE so it does not
     *  block touches and stays out of screenshots sent to the model. */
    private fun updateCursor(cursor: com.nabin.stardive.shared.CursorState) {
        if (!canDrawOverlays(this)) return
        val wm = windowManager ?: getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm
        if (!cursor.visible) {
            cursorView?.let { runCatching { wm.removeView(it) } }
            cursorView = null
            return
        }
        val density = resources.displayMetrics.density
        val size = (160 * density).toInt()
        val view = cursorView ?: CursorView(this).also { cursorView = it }
        view.cursor = cursor
        view.invalidate()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            size, size, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_SECURE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = cursor.x - size / 2
            y = cursor.y - size / 2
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
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f; val cy = height / 2f
            val d = resources.displayMetrics.density
            // Trail (swipe/scroll path), drawn relative to cursor centre.
            if (cursor.trail.size > 1) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 4 * d
                paint.color = Color.argb(200, 242, 101, 52)
                val path = android.graphics.Path()
                cursor.trail.forEachIndexed { i, (tx, ty) ->
                    val px = cx + (tx - cursor.x); val py = cy + (ty - cursor.y)
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                paint.pathEffect = android.graphics.DashPathEffect(
                    floatArrayOf(0.1f, 10 * d), 0f)
                paint.strokeCap = Paint.Cap.ROUND
                canvas.drawPath(path, paint)
                paint.pathEffect = null
            }
            when (cursor.phase) {
                CursorPhase.CLICK, CursorPhase.POINT -> {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 3 * d
                    paint.color = Color.argb(230, 242, 101, 52)
                    canvas.drawCircle(cx, cy, 26 * d, paint)
                    paint.color = Color.argb(110, 242, 101, 52)
                    canvas.drawCircle(cx, cy, 38 * d, paint)
                }
                CursorPhase.LONG_PRESS -> {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 5 * d
                    paint.color = Color.argb(255, 245, 158, 11)
                    canvas.drawArc(cx - 30 * d, cy - 30 * d, cx + 30 * d, cy + 30 * d,
                        -90f, 360f * cursor.progress.coerceIn(0f, 1f), false, paint)
                }
                CursorPhase.TYPING -> {
                    paint.style = Paint.Style.FILL
                    paint.color = Color.argb(230, 24, 20, 48)
                    canvas.drawRoundRect(cx - 44 * d, cy - 58 * d, cx + 44 * d, cy - 30 * d,
                        14 * d, 14 * d, paint)
                    paint.color = Color.WHITE
                    paint.textSize = 13 * d
                    paint.textAlign = Paint.Align.CENTER
                    canvas.drawText("Typing…", cx, cy - 39 * d, paint)
                }
                else -> Unit
            }
            // Freefall-style companion: orange teardrop, white outline,
            // soft glow, glossy highlight. Tip points at the target.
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
            // State glyph inside the drop.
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
            if (cursor.label.isNotBlank() && cursor.phase != CursorPhase.TYPING) {
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(230, 24, 20, 48)
                val text = cursor.label.take(28)
                paint.textSize = 12 * d
                val w = paint.measureText(text) + 20 * d
                canvas.drawRoundRect(cx - w / 2, cy + 44 * d, cx + w / 2, cy + 70 * d,
                    13 * d, 13 * d, paint)
                paint.color = Color.WHITE
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText(text, cx, cy + 62 * d, paint)
            }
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
            AgentState.update { it.copy(
                doing = "Floating window test — pill + cursor",
                cursor = com.nabin.stardive.shared.CursorState(
                    w / 2, h / 2, CursorPhase.CLICK, "Test tap")) }
            scope.launch {
                kotlinx.coroutines.delay(5000)
                AgentState.update { it.copy(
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
