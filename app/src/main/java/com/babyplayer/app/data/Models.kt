package com.babyplayer.app.data

import android.net.Uri

data class VideoItem(
    val uri: Uri,
    val name: String,
    val size: Long,
    val lastModified: Long,
    val folderName: String = "",
    // 同名的外挂字幕（.srt/.vtt/.ass 等），扫描时顺带匹配
    val subtitleUri: Uri? = null,
)

data class SavedFolder(
    val uri: Uri,
    val name: String,
)

data class Progress(
    val videoUri: String? = null,
    val positionMs: Long = 0L,
    // 视频总时长（用于首页「继续观看」卡片显示剩余时间/进度条）
    val durationMs: Long = 0L,
)

/** 单个视频自己的观看进度，用于「每集独立续播」。 */
data class VideoProgress(
    val uri: String,
    val positionMs: Long,
    val durationMs: Long = 0L,
) {
    /** 0f~1f 的观看比例；不知道时长时返回 0。 */
    val ratio: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    /** 是否算「看到一半」，用于在封面上显示进度条。 */
    val isResumable: Boolean
        get() = positionMs > 3_000L &&
            (durationMs <= 0L || positionMs < durationMs - 5_000L)
}

/** 画面缩放方式：适应（完整显示，留黑边） / 裁剪（铺满，裁掉边缘）。 */
enum class ScaleMode { FIT, ZOOM }

/** 播放列表排序方式。 */
enum class SortMode { NAME, NEWEST, OLDEST }

/** 循环播放方式：关闭 / 单集循环 / 整个列表循环。 */
enum class LoopMode(val value: Int, val label: String) {
    OFF(0, "关闭"),
    ONE(1, "单集循环"),
    ALL(2, "列表循环");

    /** 关闭 → 单集循环 → 列表循环 → 关闭，供播放页与遥控器循环切换。 */
    fun next(): LoopMode = when (this) {
        OFF -> ONE
        ONE -> ALL
        ALL -> OFF
    }

    companion object {
        fun from(value: Int): LoopMode = entries.firstOrNull { it.value == value } ?: OFF
        fun from(loopPlaylist: Boolean): LoopMode = if (loopPlaylist) ALL else OFF
    }
}

/** 按排序方式整理视频列表（同名时再按自然序，保证顺序稳定）。 */
fun List<VideoItem>.sortedFor(mode: SortMode): List<VideoItem> = when (mode) {
    SortMode.NAME -> sortedWith(compareBy(NaturalOrder) { it.name })
    SortMode.NEWEST -> sortedWith(
        compareByDescending<VideoItem> { it.lastModified }.thenBy(NaturalOrder) { it.name },
    )
    SortMode.OLDEST -> sortedWith(
        compareBy<VideoItem> { it.lastModified }.thenBy(NaturalOrder) { it.name },
    )
}

/** 宝宝档案：不同宝宝各自独立的进度与观看时长。 */
data class ChildProfile(
    val id: String,
    val name: String,
)

/** 家长可控的全部偏好。 */
data class AppSettings(
    val scaleMode: ScaleMode = ScaleMode.FIT,
    val volumeLimitPercent: Int = 70,
    val dailyLimitMinutes: Int = 0,          // 0 = 不限制
    val childLockEnabled: Boolean = true,
    val parentPin: String? = null,
    // 家长密码的密保问题与答案（答案已规范化存储），用于忘记密码时找回
    val securityQuestion: String? = null,
    val securityAnswer: String? = null,
    // 循环播放模式：关闭 / 单集循环 / 列表循环
    val loopMode: LoopMode = LoopMode.ALL,
    // 上滑是否等于「下一个」：true=上滑下一个/下滑上一个；false=下滑下一个/上滑上一个
    val swipeUpIsNext: Boolean = true,
    // 连续观看多少分钟后提醒休息眼睛（0 = 不提醒）
    val continuousRestMinutes: Int = 20,
    // 护眼暖色模式：画面偏暖、减少蓝光
    val eyeCareMode: Boolean = false,
    // 播放速度（0.75 / 1.0 / 1.25 / 1.5）
    val playbackSpeed: Float = 1f,
    // 单声道输出（宝宝用单边耳机或小喇叭时更清楚）
    val monoAudio: Boolean = false,
    // 突发音量压制（广告/片头突然变响时不刺耳）
    val limitLoudness: Boolean = false,
    // 熄屏后继续播放声音（只听不看）
    val keepPlayingWhenScreenOff: Boolean = false,
    // 允许观看的时间段（-1 表示不限制）；跨零点时 start > end
    val allowedStartHour: Int = -1,
    val allowedEndHour: Int = -1,
    // 当前宝宝档案
    val profiles: List<ChildProfile> = listOf(ChildProfile("default", "宝宝")),
    val activeProfileId: String = "default",
    // 首页按系列分组显示（同一部动画的不同集数归在一起）
    val groupBySeries: Boolean = false,
    // 自动加载同名的外挂字幕文件
    val autoSubtitle: Boolean = true,
    // 语音控制是否需要先叫唤醒词
    val wakeWordEnabled: Boolean = false,
    val wakeWord: String = "小宝宝",
    // 播放列表排序方式
    val sortMode: SortMode = SortMode.NAME,
    // 局域网遥控：允许同一 Wi-Fi 下的手机浏览器遥控本设备
    val remoteEnabled: Boolean = false,
    // 4 位遥控码（空字符串 = 首次开启时自动生成）
    val remoteCode: String = "",
    // 距离保护：播放时用前置摄像头检测孩子到屏幕的距离，过近时黑屏
    val distanceGuardEnabled: Boolean = false,
    // 触发黑屏的距离（厘米），20～300
    val distanceGuardThresholdCm: Int = 40,
    // 黑屏时长按多少秒可停止保护，2～10
    val distanceGuardHoldSeconds: Int = 4,
    // 家长选择「忽略这个版本」时记下版本号，不再提示同一个版本
    val skippedUpdateVersion: String? = null,
    // 上次检查更新的时间（毫秒时间戳），用于限制自动检查频率
    val lastUpdateCheckMs: Long = 0L,
) {
    /** 兼容旧的「播放列表循环」布尔值：列表循环时为 true。 */
    val loopPlaylist: Boolean get() = loopMode == LoopMode.ALL

    val activeProfile: ChildProfile
        get() = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.first()
}

/** 某一天的累计观看时长。 */
data class DailyUsage(
    val date: String = "",
    val seconds: Long = 0L,
)

/** Compares names so that "第2集" sorts before "第10集". */
object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var endA = i
                while (endA < a.length && a[endA].isDigit()) endA++
                var endB = j
                while (endB < b.length && b[endB].isDigit()) endB++
                val numberA = a.substring(i, endA).trimStart('0')
                val numberB = b.substring(j, endB).trimStart('0')
                val byLength = numberA.length - numberB.length
                if (byLength != 0) return byLength
                val byValue = numberA.compareTo(numberB)
                if (byValue != 0) return byValue
                i = endA
                j = endB
            } else {
                val byChar = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (byChar != 0) return byChar
                i++
                j++
            }
        }
        return (a.length - i) - (b.length - j)
    }
}
