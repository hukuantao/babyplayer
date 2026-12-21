package com.babyplayer.app.distance

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Log
import kotlin.math.atan

/** 前置摄像头的水平/垂直视场角，用于把像素尺寸换算成角度。 */
data class CameraFieldOfView(
    val horizontalDegrees: Float,
    val verticalDegrees: Float
) {
    companion object {
        private const val TAG = "CameraFieldOfView"

        /** 常见手机前置镜头的兜底视场角。 */
        val FALLBACK = CameraFieldOfView(horizontalDegrees = 70f, verticalDegrees = 55f)

        fun query(context: Context): CameraFieldOfView {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return FALLBACK

            return try {
                for (cameraId in manager.cameraIdList) {
                    val characteristics = manager.getCameraCharacteristics(cameraId)
                    val facing = characteristics.get(CameraCharacteristics.LENS_FACING)
                    if (facing != CameraCharacteristics.LENS_FACING_FRONT) continue

                    val focalLength = characteristics
                        .get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                        ?.minOrNull() ?: continue
                    val sensorSize = characteristics
                        .get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: continue

                    if (focalLength <= 0f || sensorSize.width <= 0f || sensorSize.height <= 0f) {
                        continue
                    }

                    val horizontal = Math.toDegrees(
                        2.0 * atan(sensorSize.width.toDouble() / (2.0 * focalLength))
                    ).toFloat()
                    val vertical = Math.toDegrees(
                        2.0 * atan(sensorSize.height.toDouble() / (2.0 * focalLength))
                    ).toFloat()

                    if (horizontal.isFinite() && vertical.isFinite() &&
                        horizontal in 25f..150f && vertical in 20f..150f
                    ) {
                        return CameraFieldOfView(horizontal, vertical)
                    }
                }
                FALLBACK
            } catch (e: Exception) {
                Log.w(TAG, "无法读取摄像头视场角，使用估算值", e)
                FALLBACK
            }
        }
    }
}
