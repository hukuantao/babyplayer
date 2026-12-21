package com.babyplayer.app.distance

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** 持久化用户设置。服务通过监听器实时响应阈值变化，无需重启。 */
class DistanceGuardPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var distanceThresholdCm: Int
        get() = prefs.getInt(KEY_DISTANCE_THRESHOLD_CM, DEFAULT_THRESHOLD_CM)
            .coerceIn(MIN_THRESHOLD_CM, MAX_THRESHOLD_CM)
        set(value) {
            prefs.edit {
                putInt(KEY_DISTANCE_THRESHOLD_CM, value.coerceIn(MIN_THRESHOLD_CM, MAX_THRESHOLD_CM))
            }
        }

    var holdToStopSeconds: Int
        get() = prefs.getInt(KEY_HOLD_TO_STOP_SECONDS, DEFAULT_HOLD_TO_STOP_SECONDS)
            .coerceIn(MIN_HOLD_TO_STOP_SECONDS, MAX_HOLD_TO_STOP_SECONDS)
        set(value) {
            prefs.edit {
                putInt(
                    KEY_HOLD_TO_STOP_SECONDS,
                    value.coerceIn(MIN_HOLD_TO_STOP_SECONDS, MAX_HOLD_TO_STOP_SECONDS)
                )
            }
        }

    /** 保存的相对位置范围均为 0f..1f，便于横竖屏切换后恢复到相近位置。 */
    fun loadHudPositionFractions(): Pair<Float, Float>? {
        if (!prefs.contains(KEY_HUD_POSITION_X) || !prefs.contains(KEY_HUD_POSITION_Y)) {
            return null
        }
        val x = prefs.getFloat(KEY_HUD_POSITION_X, 0f)
        val y = prefs.getFloat(KEY_HUD_POSITION_Y, 0f)
        if (x !in 0f..1f || y !in 0f..1f) return null
        return x to y
    }

    fun saveHudPositionFractions(x: Float, y: Float) {
        prefs.edit {
            putFloat(KEY_HUD_POSITION_X, x.coerceIn(0f, 1f))
            putFloat(KEY_HUD_POSITION_Y, y.coerceIn(0f, 1f))
        }
    }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    /** 恢复出厂设置时清空距离保护的本机偏好（阈值、长按时长、小窗位置）。 */
    fun clear() {
        prefs.edit { clear() }
    }

    companion object {
        const val MIN_THRESHOLD_CM = 20
        const val MAX_THRESHOLD_CM = 300
        const val DEFAULT_THRESHOLD_CM = 40

        const val MIN_HOLD_TO_STOP_SECONDS = 2
        const val MAX_HOLD_TO_STOP_SECONDS = 10
        const val DEFAULT_HOLD_TO_STOP_SECONDS = 4

        private const val PREFS_NAME = "distance_guard_settings"
        const val KEY_DISTANCE_THRESHOLD_CM = "distance_threshold_cm"
        const val KEY_HOLD_TO_STOP_SECONDS = "hold_to_stop_seconds"
        private const val KEY_HUD_POSITION_X = "hud_position_fraction_x"
        private const val KEY_HUD_POSITION_Y = "hud_position_fraction_y"
    }
}
