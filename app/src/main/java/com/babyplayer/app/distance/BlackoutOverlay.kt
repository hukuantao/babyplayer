package com.babyplayer.app.distance

import com.babyplayer.app.R
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.ceil
import kotlin.math.hypot

/**
 * 全屏、不透明的黑色遮罩。
 *
 * 它故意拦截所有触摸：孩子贴近时不能继续操作底层应用。家长可以通过长按
 * 设定时长（默认 4 秒）或下拉通知栏来停止服务。遮罩使用 FLAG_KEEP_SCREEN_ON，
 * 避免黑屏期间屏幕休眠。
 */
class BlackoutOverlay(
    context: Context,
    private val onEmergencyStop: () -> Unit,
    private val holdToStopSecondsProvider: () -> Int = {
        DistanceGuardPrefs.DEFAULT_HOLD_TO_STOP_SECONDS
    }
) {
    private val appContext = context.applicationContext
    private val windowManager =
        appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(appContext).scaledTouchSlop

    private var rootView: View? = null
    private var distanceView: TextView? = null
    private var holdHintView: TextView? = null
    private var emergencyArmed = false

    private var holdStartedAt = 0L
    private var activeHoldMillis = DistanceGuardPrefs.DEFAULT_HOLD_TO_STOP_SECONDS * 1000L
    private var downX = 0f
    private var downY = 0f
    private var holdTriggered = false

    private val holdTick = object : Runnable {
        override fun run() {
            if (!emergencyArmed || rootView == null) return
            val elapsed = SystemClock.uptimeMillis() - holdStartedAt
            if (elapsed >= activeHoldMillis) {
                if (!holdTriggered) {
                    holdTriggered = true
                    cancelHoldUi()
                    onEmergencyStop()
                }
                return
            }
            val remainingSeconds = ceil((activeHoldMillis - elapsed) / 1000.0).toInt()
                .coerceAtLeast(1)
            holdHintView?.text = appContext.getString(
                R.string.overlay_hold_countdown,
                remainingSeconds
            )
            handler.postDelayed(this, 1000L)
        }
    }

    private fun configuredHoldSeconds(): Int =
        holdToStopSecondsProvider().coerceIn(
            DistanceGuardPrefs.MIN_HOLD_TO_STOP_SECONDS,
            DistanceGuardPrefs.MAX_HOLD_TO_STOP_SECONDS
        )

    private fun defaultHoldHint(): String =
        appContext.getString(R.string.overlay_hold_hint, configuredHoldSeconds())

    val isShowing: Boolean
        get() = rootView != null

    @SuppressLint("ClickableViewAccessibility")
    fun show(distanceCm: Int?) {
        val existing = rootView
        if (existing != null) {
            updateDistance(distanceCm)
            return
        }
        check(Settings.canDrawOverlays(appContext)) {
            "应用没有悬浮窗权限"
        }

        val inflationParent = FrameLayout(appContext)
        val view = LayoutInflater.from(appContext)
            .inflate(R.layout.overlay_blackout, inflationParent, false)
        distanceView = view.findViewById(R.id.tvOverlayDistance)
        holdHintView = view.findViewById(R.id.tvHoldHint)
        holdHintView?.text = defaultHoldHint()
        view.setOnTouchListener { _, event -> handleOverlayTouch(event) }
        view.keepScreenOn = true

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.OPAQUE
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "DistanceGuard blackout"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        try {
            windowManager.addView(view, params)
        } catch (e: Exception) {
            distanceView = null
            holdHintView = null
            throw e
        }
        rootView = view
        updateDistance(distanceCm)
    }

    fun updateDistance(distanceCm: Int?) {
        val text = if (distanceCm == null) "" else appContext.getString(
            R.string.overlay_distance,
            distanceCm
        )
        distanceView?.text = text
    }

    fun hide() {
        cancelHoldUi()
        val view = rootView ?: return
        rootView = null
        distanceView = null
        holdHintView = null
        runCatching { windowManager.removeViewImmediate(view) }
    }

    private fun handleOverlayTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!emergencyArmed) {
                    emergencyArmed = true
                    holdTriggered = false
                    holdStartedAt = SystemClock.uptimeMillis()
                    val holdSeconds = configuredHoldSeconds()
                    activeHoldMillis = holdSeconds * 1000L
                    downX = event.x
                    downY = event.y
                    holdHintView?.text = appContext.getString(
                        R.string.overlay_hold_countdown,
                        holdSeconds
                    )
                    handler.postDelayed(holdTick, 1000L)
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (emergencyArmed &&
                    hypot(event.x - downX, event.y - downY) > touchSlop
                ) {
                    cancelHoldUi()
                }
            }

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> cancelHoldUi()
        }
        // 始终消费触摸事件，防止孩子点击底层应用。
        return true
    }

    private fun cancelHoldUi() {
        emergencyArmed = false
        handler.removeCallbacks(holdTick)
        if (holdHintView != null) {
            holdHintView?.text = defaultHoldHint()
        }
    }
}
