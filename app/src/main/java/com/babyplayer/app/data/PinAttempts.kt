package com.babyplayer.app.data

import android.content.Context

/**
 * 家长密码错误次数限制。
 *
 * 连续输错 5 次锁 1 分钟，累计 10 次锁 5 分钟；锁定期内即便输入正确也不放行，
 * 避免宝宝拿着遥控器一直乱按把密码试出来。
 *
 * 用 SharedPreferences 同步读写，弹窗里可以直接调用，不用起协程；
 * 卸载或恢复出厂会一起清掉，符合「家长忘了密码就走恢复出厂」的既有流程。
 */
object PinAttempts {
    private const val PREF_NAME = "pin_guard"
    private const val KEY_COUNT = "failed_count"
    private const val KEY_LOCK_UNTIL = "lock_until_ms"

    private const val FIRST_THRESHOLD = 5
    private const val SECOND_THRESHOLD = 10
    private const val SHORT_LOCK_MS = 60_000L
    private const val LONG_LOCK_MS = 5 * 60_000L

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    /** 还要等多久才能再输入；0 表示现在可以输。 */
    fun lockRemainingMs(context: Context): Long {
        val until = prefs(context).getLong(KEY_LOCK_UNTIL, 0L)
        return (until - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    /** 锁定期间给用户看的提示语；没锁定返回 null。 */
    fun lockMessage(context: Context): String? {
        val remain = lockRemainingMs(context)
        if (remain <= 0L) return null
        val seconds = (remain + 999L) / 1000L
        val text = if (seconds >= 60L) "${(seconds + 59L) / 60L} 分钟" else "$seconds 秒"
        return "密码错误次数太多，请 $text 后再试"
    }

    /** 记一次输错；达到阈值时返回提示语，否则返回 null。 */
    fun recordFailure(context: Context): String? {
        val p = prefs(context)
        val count = p.getInt(KEY_COUNT, 0) + 1
        val lockMs = when {
            count >= SECOND_THRESHOLD -> LONG_LOCK_MS
            count >= FIRST_THRESHOLD -> SHORT_LOCK_MS
            else -> {
                p.edit().putInt(KEY_COUNT, count).apply()
                return null
            }
        }
        p.edit()
            .putInt(KEY_COUNT, count)
            .putLong(KEY_LOCK_UNTIL, System.currentTimeMillis() + lockMs)
            .apply()
        val text = if (lockMs >= 60_000L) "${lockMs / 60_000L} 分钟" else "1 分钟"
        return "密码错误次数太多，请 $text 后再试"
    }

    /** 验证通过后清零，家长正常使用不会累积。 */
    fun reset(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
