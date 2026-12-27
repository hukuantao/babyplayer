package com.babyplayer.app.distance

import com.babyplayer.app.R
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 后台运行时显示在屏幕上方的小窗，实时展示前置摄像头估算的距离。
 *
 * 小窗本身可拖动，位置会保存；小窗区域之外不拦截触摸。过近黑屏时由服务主动隐藏，
 * 避免干扰遮罩。
 */
class DistanceHudOverlay(context: Context) {

    private val appContext = context.applicationContext
    private val settings = DistanceGuardPrefs(appContext)
    private val windowManager =
        appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var rootView: View? = null
    private var distanceView: TextView? = null
    private var windowParams: WindowManager.LayoutParams? = null
    private var lastText: String? = null

    private var dragInitialX = 0
    private var dragInitialY = 0
    private var dragStartRawX = 0f
    private var dragStartRawY = 0f
    private var dragging = false

    val isShowing: Boolean
        get() = rootView != null

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (rootView != null) return
        check(Settings.canDrawOverlays(appContext)) {
            "应用没有悬浮窗权限"
        }

        val inflationParent = LinearLayout(appContext)
        val view = LayoutInflater.from(appContext)
            .inflate(R.layout.overlay_distance_hud, inflationParent, false)
        distanceView = view.findViewById(R.id.tvHudDistance)
        distanceView?.text = appContext.getString(R.string.hud_distance, MAX_PREVIEW_DISTANCE_CM)
        view.setOnTouchListener { _, event -> handleTouch(event) }
        view.measure(
            View.MeasureSpec.makeMeasureSpec(screenWidth(), View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )

        val availableX = (screenWidth() - view.measuredWidth).coerceAtLeast(0)
        val availableY = (screenHeight() - view.measuredHeight).coerceAtLeast(0)
        val saved = settings.loadHudPositionFractions()
        val initialX = saved?.let { (x, _) -> (x * availableX).toInt() }
            ?: (availableX - dp(16)).coerceAtLeast(0)
        val initialY = saved?.let { (_, y) -> (y * availableY).toInt() }
            ?: dp(56).coerceIn(0, availableY)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
            title = "DistanceGuard live distance"
            alpha = 0.96f
        }

        try {
            windowManager.addView(view, params)
        } catch (e: Exception) {
            distanceView = null
            lastText = null
            throw e
        }
        rootView = view
        windowParams = params
        updateDistance(null)
    }

    fun updateDistance(distanceCm: Int?) {
        val text = if (distanceCm == null) {
            appContext.getString(R.string.hud_searching)
        } else {
            appContext.getString(R.string.hud_distance, distanceCm)
        }
        if (text == lastText) return
        lastText = text
        distanceView?.text = text
        // 文本变宽时把窗口收回到屏幕内。
        rootView?.post { clampToScreen() }
    }

    fun hide() {
        val view = rootView ?: return
        persistPosition()
        dragging = false
        rootView = null
        windowParams = null
        distanceView = null
        lastText = null
        runCatching { windowManager.removeViewImmediate(view) }
            .onFailure { Log.w(TAG, "移除距离小窗失败", it) }
    }

    /** 屏幕旋转后让窗口保持可见。 */
    fun onConfigurationChanged() {
        rootView?.post {
            clampToScreen()
            persistPosition()
        }
    }

    private fun handleTouch(event: MotionEvent): Boolean {
        val params = windowParams ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = true
                dragInitialX = params.x
                dragInitialY = params.y
                dragStartRawX = event.rawX
                dragStartRawY = event.rawY
            }

            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    val view = rootView ?: return true
                    val maxX = (screenWidth() - view.width).coerceAtLeast(0)
                    val maxY = (screenHeight() - view.height).coerceAtLeast(0)
                    params.x = (dragInitialX + (event.rawX - dragStartRawX).toInt())
                        .coerceIn(0, maxX)
                    params.y = (dragInitialY + (event.rawY - dragStartRawY).toInt())
                        .coerceIn(0, maxY)
                    safeUpdateLayout(view, params)
                }
            }

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    persistPosition()
                    dragging = false
                }
            }
        }
        // 消费小窗范围内的触摸，避免拖动时同时操作底层视频应用。
        return true
    }

    private fun clampToScreen() {
        val view = rootView ?: return
        val params = windowParams ?: return
        val maxX = (screenWidth() - view.width).coerceAtLeast(0)
        val maxY = (screenHeight() - view.height).coerceAtLeast(0)
        val clampedX = params.x.coerceIn(0, maxX)
        val clampedY = params.y.coerceIn(0, maxY)
        if (clampedX != params.x || clampedY != params.y) {
            params.x = clampedX
            params.y = clampedY
            safeUpdateLayout(view, params)
        }
    }

    /**
     * 悬浮窗可能被系统移除（权限被收回、窗口 token 失效等）。
     * 这里任何异常都只清理小窗，不能让主线程崩溃。
     */
    private fun safeUpdateLayout(view: View, params: WindowManager.LayoutParams) {
        try {
            windowManager.updateViewLayout(view, params)
        } catch (e: Exception) {
            Log.w(TAG, "更新距离小窗位置失败，隐藏小窗", e)
            if (rootView === view) hide()
        }
    }

    private fun persistPosition() {
        val view = rootView ?: return
        val params = windowParams ?: return
        val maxX = (screenWidth() - view.width).coerceAtLeast(1)
        val maxY = (screenHeight() - view.height).coerceAtLeast(1)
        settings.saveHudPositionFractions(
            params.x.toFloat() / maxX,
            params.y.toFloat() / maxY
        )
    }

    private fun screenWidth(): Int = appContext.resources.displayMetrics.widthPixels

    private fun screenHeight(): Int = appContext.resources.displayMetrics.heightPixels

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        appContext.resources.displayMetrics
    ).toInt()

    companion object {
        private const val TAG = "DistanceHudOverlay"
        private const val MAX_PREVIEW_DISTANCE_CM = 500
    }
}
