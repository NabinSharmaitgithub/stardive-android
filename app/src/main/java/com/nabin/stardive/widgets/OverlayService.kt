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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var collectJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val types = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else 0
        runCatching {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, buildNotification(), types
            )
        }.onFailure {
            // Older Android / type restrictions: plain foreground service.
            runCatching { startForeground(NOTIFICATION_ID, buildNotification()) }
        }
        if (canDrawOverlays(this)) showPill()
        collectJob = scope.launch {
            AgentState.state.collect { state ->
                heardText?.text = when {
                    state.sessionActive && state.heard.isBlank() -> "Listening…"
                    state.heard.isNotBlank() -> "“${state.heard}”"
                    else -> "Stardive"
                }
                doingText?.text = when {
                    state.countdown > 0 ->
                        "⚠ ${state.countdownLabel} in ${state.countdown}s — tap Cancel to stop"
                    state.doing.isNotBlank() -> state.doing
                    else -> state.status
                }
                cancelButton?.visibility =
                    if (state.countdown > 0) View.VISIBLE else View.GONE
            }
        }
    }

    override fun onDestroy() {
        collectJob?.cancel()
        scope.cancel()
        pill?.let { runCatching { windowManager?.removeView(it) } }
        pill = null
        super.onDestroy()
    }

    private fun showPill() {
        if (pill != null) return
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val pillBackground = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.argb(235, 24, 20, 48), Color.argb(235, 12, 34, 54))
        ).apply {
            cornerRadius = dp(28).toFloat()
            setStroke(dp(1), Color.argb(120, 160, 200, 255))
        }

        val heard = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            maxLines = 2
            text = "Stardive"
        }
        val doing = TextView(this).apply {
            setTextColor(Color.argb(220, 190, 220, 255))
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

        val cancel = pillButton("Cancel", Color.argb(255, 200, 90, 20)) {
            AgentState.countdownCancelled = true
        }.apply { visibility = View.GONE }
        cancelButton = cancel

        val stop = pillButton("Stop", Color.argb(255, 190, 40, 60)) {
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
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "stardive_agent"
        private const val NOTIFICATION_ID = 42

        fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

        fun start(context: Context) {
            val intent = Intent(context, OverlayService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, OverlayService::class.java)) }
        }
    }
}
