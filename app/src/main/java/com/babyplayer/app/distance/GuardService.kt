package com.babyplayer.app.distance

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.pm.ServiceInfo
import android.graphics.ImageFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.util.Size
import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.babyplayer.app.R
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.min

/**
 * 前台摄像头服务：持续用 ML Kit 检测人脸，估算到屏幕的距离，并在过近时显示黑屏。
 *
 * Android 9 之后，后台使用摄像头必须声明为 camera 类型的前台服务。
 */
class GuardService : LifecycleService() {

    private lateinit var settings: DistanceGuardPrefs
    private lateinit var overlay: BlackoutOverlay
    private lateinit var distanceHud: DistanceHudOverlay
    private lateinit var faceDetector: FaceDetector
    private lateinit var cameraExecutor: ExecutorService

    private var cameraProvider: ProcessCameraProvider? = null
    private var cameraFieldOfView: CameraFieldOfView = CameraFieldOfView.FALLBACK

    @Volatile
    private var running = false

    @Volatile
    private var destroyed = false

    private var terminationError: String? = null
    private var thresholdCm = DistanceGuardPrefs.DEFAULT_THRESHOLD_CM
    private var smoothedDistanceCm: Float? = null
    private var lastFaceAtMs = 0L
    private var closeSinceMs: Long? = null
    private var safeSinceMs: Long? = null
    private var lastAnalysisAtMs = 0L
    private var lastNotificationAtMs = 0L
    private var lastNotificationText: String? = null
    private var detectionErrorCount = 0

    private val mainHandler = Handler(Looper.getMainLooper())

    private val preferenceListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == DistanceGuardPrefs.KEY_DISTANCE_THRESHOLD_CM) {
                thresholdCm = settings.distanceThresholdCm
            }
        }

    override fun onCreate() {
        super.onCreate()
        settings = DistanceGuardPrefs(this)
        thresholdCm = settings.distanceThresholdCm
        settings.registerListener(preferenceListener)
        faceDetector = FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
                // 支持远至约 3 米的触发距离；小尺寸人脸检测会稍微增加耗时。
                .setMinFaceSize(0.02f)
                .build()
        )
        cameraExecutor = Executors.newSingleThreadExecutor()
        overlay = BlackoutOverlay(
            context = this,
            onEmergencyStop = {
                Log.i(TAG, "家长长按遮罩，停止保护")
                stopGuard()
            },
            holdToStopSecondsProvider = { settings.holdToStopSeconds }
        )
        distanceHud = DistanceHudOverlay(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> startGuard()
            ACTION_STOP -> {
                if (running) stopGuard() else stopSelf()
            }
            else -> if (!running) stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::distanceHud.isInitialized) {
            distanceHud.onConfigurationChanged()
        }
    }

    override fun onDestroy() {
        destroyed = true
        running = false
        try {
            mainHandler.removeCallbacksAndMessages(null)
        } catch (_: Exception) {
        }
        if (::overlay.isInitialized) {
            runCatching { overlay.hide() }
        }
        if (::distanceHud.isInitialized) {
            runCatching { distanceHud.hide() }
        }
        try {
            settings.unregisterListener(preferenceListener)
        } catch (_: Exception) {
            // onCreate 可能在注册前失败，忽略。
        }
        runCatching { cameraProvider?.unbindAll() }
        cameraProvider = null
        if (::cameraExecutor.isInitialized) {
            runCatching { cameraExecutor.shutdown() }
        }
        if (::faceDetector.isInitialized) {
            // 可能仍有 ML Kit 任务在收尾；close 失败只记录，不能让服务销毁时崩溃。
            runCatching { faceDetector.close() }
        }
        GuardRuntime.finish(terminationError)
        super.onDestroy()
    }

    private fun startGuard() {
        if (running) {
            // 服务已经在运行时再次收到 ACTION_START，也必须重新调用 startForeground，
            // 否则系统会在约 10 秒后以 ForegroundServiceDidNotStartInTime 终止应用。
            ensureForeground(currentNotificationText())
            return
        }
        if (!ensureForeground(getString(R.string.notification_starting))) return
        running = true
        GuardRuntime.begin()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            fail(getString(R.string.toast_need_camera))
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            fail(getString(R.string.toast_need_overlay))
            return
        }

        if (!showDistanceHud()) return
        startCamera()
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            if (!running || destroyed) return@addListener
            try {
                val provider = providerFuture.get()
                cameraProvider = provider
                cameraFieldOfView = CameraFieldOfView.query(this)

                val resolutionSelector = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(
                        AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
                    )
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(640, 480),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()
                val imageAnalysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                imageAnalysis.setAnalyzer(cameraExecutor, ::analyzeImage)

                provider.unbindAll()
                provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    imageAnalysis
                )
                updateNotification(getString(R.string.notification_text_searching), force = true)
            } catch (e: Exception) {
                Log.e(TAG, "启动前置摄像头失败", e)
                fail(getString(R.string.toast_camera_start_failed, e.message ?: e.javaClass.simpleName))
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyzeImage(imageProxy: ImageProxy) {
        if (!running || destroyed) {
            imageProxy.close()
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (now - lastAnalysisAtMs < ANALYSIS_INTERVAL_MS) {
            imageProxy.close()
            return
        }
        lastAnalysisAtMs = now

        if (imageProxy.format != ImageFormat.YUV_420_888) {
            imageProxy.close()
            return
        }
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }

        try {
            val inputImage = InputImage.fromMediaImage(
                mediaImage,
                imageProxy.imageInfo.rotationDegrees
            )
            faceDetector.process(inputImage)
                .addOnSuccessListener(ContextCompat.getMainExecutor(this)) { faces ->
                    if (!running || destroyed) return@addOnSuccessListener
                    try {
                        detectionErrorCount = 0
                        handleFaces(faces, imageProxy)
                    } catch (e: Exception) {
                        // 主线程回调里未捕获的异常会直接闪退，这里统一转成可恢复的失败处理。
                        Log.e(TAG, "处理人脸检测结果失败", e)
                        fail(getString(R.string.toast_guard_error))
                    }
                }
                .addOnFailureListener(ContextCompat.getMainExecutor(this)) { e ->
                    detectionErrorCount++
                    if (detectionErrorCount == 1 || detectionErrorCount % 20 == 0) {
                        Log.w(TAG, "人脸检测失败（连续 $detectionErrorCount 次）", e)
                    }
                }
                .addOnCompleteListener(ContextCompat.getMainExecutor(this)) {
                    imageProxy.close()
                }
        } catch (e: Exception) {
            Log.e(TAG, "提交人脸检测任务失败", e)
            imageProxy.close()
        }
    }

    private fun handleFaces(faces: List<Face>, imageProxy: ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        val closestFace = faces.maxByOrNull {
            it.boundingBox.width().toLong() * it.boundingBox.height().toLong()
        }
        if (closestFace == null) {
            handleNoFace(now)
            return
        }

        val image = imageProxy
        val quarterTurn = image.imageInfo.rotationDegrees == 90 ||
            image.imageInfo.rotationDegrees == 270
        val uprightFrameWidthPx = if (quarterTurn) image.height else image.width
        // 画面旋转 90/270 度时，屏幕水平方向对应传感器的垂直方向。
        val horizontalFov = if (quarterTurn) {
            cameraFieldOfView.verticalDegrees
        } else {
            cameraFieldOfView.horizontalDegrees
        }

        val box = closestFace.boundingBox
        val faceWidthPx = min(box.width(), box.height()).toFloat()
        val sampleCm = DistanceEstimator.estimateCm(
            faceWidthPx = faceWidthPx,
            uprightFrameWidthPx = uprightFrameWidthPx,
            horizontalFovDegrees = horizontalFov
        )
        if (sampleCm == null) {
            handleNoFace(now)
            return
        }

        smoothedDistanceCm = DistanceEstimator.smooth(smoothedDistanceCm, sampleCm)
        lastFaceAtMs = now
        val roundedDistance = smoothedDistanceCm?.toInt()
        GuardRuntime.setDistance(roundedDistance)
        if (overlay.isShowing) {
            overlay.updateDistance(roundedDistance)
        } else {
            distanceHud.updateDistance(roundedDistance)
        }

        val trigger = thresholdCm.toFloat()
        val restore = DistanceEstimator.restoreThresholdCm(thresholdCm).toFloat()

        when {
            smoothedDistanceCm!! <= trigger -> {
                safeSinceMs = null
                if (closeSinceMs == null) closeSinceMs = now
                if (!overlay.isShowing && now - (closeSinceMs ?: now) >= TRIGGER_DELAY_MS) {
                    showOverlay(roundedDistance)
                }
            }

            smoothedDistanceCm!! >= restore -> {
                closeSinceMs = null
                if (overlay.isShowing) {
                    if (safeSinceMs == null) safeSinceMs = now
                    if (now - (safeSinceMs ?: now) >= RESTORE_DELAY_MS) {
                        hideOverlay()
                    }
                } else {
                    safeSinceMs = null
                }
            }

            else -> {
                // 阈值和恢复阈值之间维持当前状态，避免在边界反复闪烁。
                closeSinceMs = null
                safeSinceMs = null
            }
        }

        updateNotification(currentNotificationText())
    }

    private fun handleNoFace(now: Long) {
        if (overlay.isShowing && lastFaceAtMs > 0L &&
            now - lastFaceAtMs >= NO_FACE_HIDE_MS
        ) {
            hideOverlay()
        }
        if (now - lastFaceAtMs >= FACE_LOST_RESET_MS) {
            smoothedDistanceCm = null
        }
        closeSinceMs = null
        safeSinceMs = null
        GuardRuntime.setDistance(null)
        distanceHud.updateDistance(null)
        updateNotification(currentNotificationText())
    }

    private fun showOverlay(distanceCm: Int?) {
        try {
            distanceHud.hide()
            overlay.show(distanceCm)
            GuardRuntime.setBlocked(true)
            updateNotification(currentNotificationText(), force = true)
        } catch (e: Exception) {
            Log.e(TAG, "显示黑屏遮罩失败", e)
            fail(getString(R.string.toast_overlay_failed))
        }
    }

    private fun hideOverlay() {
        overlay.hide()
        GuardRuntime.setBlocked(false)
        if (!showDistanceHud()) return
        updateNotification(currentNotificationText(), force = true)
    }

    /** @return 距离小窗是否成功显示；失败时会停止保护。 */
    private fun showDistanceHud(): Boolean {
        return try {
            distanceHud.show()
            distanceHud.updateDistance(GuardRuntime.state.value.distanceCm)
            true
        } catch (e: Exception) {
            Log.e(TAG, "显示实时距离小窗失败", e)
            fail(getString(R.string.toast_overlay_failed))
            false
        }
    }

    private fun currentNotificationText(): String {
        if (GuardRuntime.state.value.blocked) {
            return getString(R.string.notification_text_locked)
        }
        val distance = GuardRuntime.state.value.distanceCm
        return if (distance == null) {
            getString(R.string.notification_text_searching)
        } else {
            getString(R.string.notification_text_distance, distance)
        }
    }

    private fun stopGuard() {
        running = false
        runCatching { overlay.hide() }
        if (::distanceHud.isInitialized) runCatching { distanceHud.hide() }
        GuardRuntime.setBlocked(false)
        stopSelf()
    }

    private fun fail(message: String) {
        if (terminationError == null) terminationError = message
        Log.e(TAG, "保护停止：$message")
        running = false
        if (::overlay.isInitialized) runCatching { overlay.hide() }
        if (::distanceHud.isInitialized) runCatching { distanceHud.hide() }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        stopSelf()
    }

    /**
     * 满足 startForegroundService 的前台通知要求。
     *
     * 每次 ACTION_START 都必须调用；服务已经运行时重复调用也是安全的，
     * 可以避免系统判定新一次 startForegroundService 没有进入前台而闪退。
     */
    private fun ensureForeground(text: String): Boolean {
        val notification = buildNotification(text)
        // 摄像头前台服务类型从 Android 11 开始生效；更早版本无需传入。
        val foregroundServiceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        } else {
            0
        }
        return try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                foregroundServiceType
            )
            lastNotificationText = text
            lastNotificationAtMs = SystemClock.elapsedRealtime()
            true
        } catch (e: Exception) {
            // 缺少权限或系统不允许启动相机前台服务时，优雅停止，不把异常抛给主线程。
            Log.e(TAG, "启动相机前台服务失败", e)
            terminationError = "无法启动相机前台服务"
            running = false
            GuardRuntime.finish(terminationError)
            stopSelf()
            false
        }
    }

    private fun updateNotification(text: String, force: Boolean = false) {
        if (destroyed) return
        val now = SystemClock.elapsedRealtime()
        if (!force && (text == lastNotificationText || now - lastNotificationAtMs < NOTIFICATION_INTERVAL_MS)) {
            return
        }
        lastNotificationText = text
        lastNotificationAtMs = now
        try {
            NotificationManagerCompat.from(this).notify(
                NOTIFICATION_ID,
                buildNotification(text)
            )
        } catch (e: Exception) {
            // Android 13+ 用户拒绝通知权限，或厂商 ROM 限制通知更新时，不影响保护本身。
            Log.w(TAG, "无法更新通知", e)
        }
    }

    private fun buildNotification(text: String): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            REQUEST_OPEN_APP,
            Intent(this, com.babyplayer.app.MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            REQUEST_STOP,
            Intent(this, GuardService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setColor(ContextCompat.getColor(this, R.color.notification_accent))
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.notification_stop), stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        private const val TAG = "GuardService"

        const val ACTION_START = "com.babyplayer.app.action.START"
        const val ACTION_STOP = "com.babyplayer.app.action.STOP"

        private const val CHANNEL_ID = "guard_status"
        private const val NOTIFICATION_ID = 2001
        private const val REQUEST_OPEN_APP = 10
        private const val REQUEST_STOP = 11

        private const val ANALYSIS_INTERVAL_MS = 120L
        private const val TRIGGER_DELAY_MS = 500L
        private const val RESTORE_DELAY_MS = 1_000L
        private const val NO_FACE_HIDE_MS = 8_000L
        private const val FACE_LOST_RESET_MS = 1_000L
        private const val NOTIFICATION_INTERVAL_MS = 1_000L

        fun start(context: Context) {
            val intent = Intent(context, GuardService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, GuardService::class.java))
        }
    }
}
