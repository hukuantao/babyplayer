package com.babyplayer.app.distance

import kotlin.math.tan

/**
 * 基于人脸在画面中的像素宽度估算到前置摄像头的距离。
 *
 * 这是一个近似值：不同年龄孩子的脸宽不同，前置摄像头的实际视野也可能因机型、
 * 裁剪比例略有偏差。阈值设置本身可调，所以这里使用儿童平均脸宽作为固定参考值。
 */
object DistanceEstimator {

    /** 4～12 岁儿童的脸部宽度平均值，单位厘米。 */
    const val ASSUMED_FACE_WIDTH_CM = 14.0f

    /** 为了防止阈值附近反复黑屏/恢复，恢复距离比触发距离多出的厘米数。 */
    const val RESTORE_MARGIN_CM = 10

    /** 指数移动平均系数，越小越平滑但响应越慢。 */
    const val SMOOTHING_ALPHA = 0.35f

    /**
     * @param faceWidthPx 人脸框短边像素数（无论图像是否旋转，短边代表脸宽）。
     * @param uprightFrameWidthPx 校正旋转后，画面在水平方向上的像素宽度。
     * @param horizontalFovDegrees 该水平方向对应的摄像头视场角。
     */
    fun estimateCm(
        faceWidthPx: Float,
        uprightFrameWidthPx: Int,
        horizontalFovDegrees: Float
    ): Float? {
        if (faceWidthPx <= 0f || uprightFrameWidthPx <= 0 || horizontalFovDegrees <= 0f) {
            return null
        }

        val widthRatio = (faceWidthPx / uprightFrameWidthPx.toFloat()).coerceIn(0.005f, 0.95f)
        val angularWidthRad = Math.toRadians(horizontalFovDegrees.toDouble()) * widthRatio
        val halfAngle = angularWidthRad / 2.0
        if (halfAngle <= 0.0) return null

        val distanceCm = ASSUMED_FACE_WIDTH_CM / (2.0 * tan(halfAngle))
        if (!distanceCm.isFinite() || distanceCm <= 0.0) return null

        // 有效范围之外的读数绝大多数是误检或极端角度，直接丢弃。
        // 上限高于 300 cm，给“触发距离最大 300 cm”的恢复阈值留出余量。
        return distanceCm.toFloat().takeIf { it in 5.0f..500.0f }
    }

    fun smooth(previousCm: Float?, sampleCm: Float, alpha: Float = SMOOTHING_ALPHA): Float {
        if (previousCm == null) return sampleCm
        return previousCm + alpha * (sampleCm - previousCm)
    }

    fun restoreThresholdCm(triggerCm: Int): Int = triggerCm + RESTORE_MARGIN_CM
}
