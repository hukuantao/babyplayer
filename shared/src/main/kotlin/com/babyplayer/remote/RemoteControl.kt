package com.babyplayer.remote

import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * 平板 / 电脑端当前的播放状态快照，供局域网遥控页面轮询显示。
 * 纯 Kotlin，不依赖 Android，Android 端和 Windows 桌面端共用。
 */
data class RemoteState(
    /** 当前是否有播放器页面处于活动状态（能接受遥控命令）。 */
    val active: Boolean = false,
    val playing: Boolean = false,
    val title: String = "",
    /** 当前第几个视频（从 1 开始，方便直接显示）。 */
    val index: Int = 0,
    val total: Int = 0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    /** 0~100，相对于家长设置的音量上限。 */
    val volumePercent: Int = 0,
    /** 家长设置的音量上限（0~100）。 */
    val volumeLimitPercent: Int = 100,
    val muted: Boolean = false,
    /** 设备名（比如「宝宝播放器 · 平板」）。 */
    val deviceName: String = "宝宝播放器",
    /** 播放列表是否循环播放。 */
    val loop: Boolean = false,
    /** 循环播放模式：0=关闭、1=单集循环、2=列表循环。 */
    val loopMode: Int = 0,
) {
    fun toJson(): String = buildString {
        append('{')
        append("\"ok\":true")
        append(",\"active\":").append(active)
        append(",\"playing\":").append(playing)
        append(",\"title\":\"").append(jsonEscape(title)).append('"')
        append(",\"index\":").append(index)
        append(",\"total\":").append(total)
        append(",\"positionMs\":").append(positionMs)
        append(",\"durationMs\":").append(durationMs)
        append(",\"volumePercent\":").append(volumePercent)
        append(",\"volumeLimitPercent\":").append(volumeLimitPercent)
        append(",\"muted\":").append(muted)
        append(",\"deviceName\":\"").append(jsonEscape(deviceName)).append('"')
        append(",\"loop\":").append(loop)
        append(",\"loopMode\":").append(loopMode)
        append('}')
    }
}

/** 手机遥控发来的一条命令。value 的含义见 [RemoteCommand] 常量说明。 */
data class RemoteCommand(val action: String, val value: Int? = null) {
    companion object {
        const val PLAY = "play"
        const val PAUSE = "pause"
        const val TOGGLE = "toggle"
        const val NEXT = "next"
        const val PREV = "prev"
        const val VOLUME_UP = "volume_up"
        const val VOLUME_DOWN = "volume_down"
        /** value: 0~100（相对音量上限） */
        const val SET_VOLUME = "set_volume"
        /** value: 毫秒偏移，默认 10000 */
        const val SEEK_FORWARD = "seek_forward"
        /** value: 毫秒偏移，默认 10000 */
        const val SEEK_BACK = "seek_back"
        /** value: 目标位置（毫秒） */
        const val SEEK_TO = "seek_to"
        const val REPLAY = "replay"
        const val MUTE_TOGGLE = "mute_toggle"
        /** value: 1 开启列表循环，0 关闭循环（旧协议，仍兼容） */
        const val SET_LOOP = "set_loop"
        /** 循环切换：关 → 单集循环 → 列表循环 → 关 */
        const val CYCLE_LOOP = "cycle_loop"
        /** value: 0=关闭、1=单集循环、2=列表循环 */
        const val SET_LOOP_MODE = "set_loop_mode"
        const val TOGGLE_LOOP = "toggle_loop"

        val ALL = setOf(
            PLAY, PAUSE, TOGGLE, NEXT, PREV,
            VOLUME_UP, VOLUME_DOWN, SET_VOLUME,
            SEEK_FORWARD, SEEK_BACK, SEEK_TO, REPLAY, MUTE_TOGGLE,
            SET_LOOP, CYCLE_LOOP, SET_LOOP_MODE, TOGGLE_LOOP,
        )
    }
}

/**
 * 播放器页面与局域网遥控服务之间的桥。
 * 播放器页面安装（install）自己的命令处理函数并持续 updateState；
 * 遥控服务线程读取 state，命令则通过 dispatcher 切回 UI 线程执行。
 */
object RemoteControlHub {
    @Volatile
    private var state: RemoteState = RemoteState()

    @Volatile
    private var handler: ((RemoteCommand) -> Unit)? = null

    @Volatile
    private var dispatcher: ((() -> Unit) -> Unit)? = null

    @Volatile
    private var token: Any? = null

    fun updateState(newState: RemoteState) {
        state = newState
    }

    fun currentState(): RemoteState = state

    /** 安装命令处理器；返回的 token 用于 uninstall，避免旧页面卸载时误清新页面。 */
    fun install(dispatcher: ((() -> Unit) -> Unit), handler: (RemoteCommand) -> Unit): Any {
        val newToken = Any()
        this.dispatcher = dispatcher
        this.handler = handler
        this.token = newToken
        return newToken
    }

    fun uninstall(token: Any) {
        if (this.token === token) {
            this.token = null
            this.handler = null
            this.state = RemoteState()
        }
    }

    /** 把命令派发到 UI 线程；当前没有播放器时返回 false。 */
    fun send(command: RemoteCommand): Boolean {
        val h = handler ?: return false
        val d = dispatcher
        if (d != null) d { h(command) } else h(command)
        return true
    }
}

/** 简单的 JSON 字符串转义，够遥控协议使用。 */
fun jsonEscape(raw: String): String = buildString(raw.length + 8) {
    for (ch in raw) {
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch.code < 0x20) append(String.format("\\u%04x", ch.code)) else append(ch)
        }
    }
}

/** 找出本机局域网 IPv4 地址（Wi-Fi / 有线），用于在设置页展示遥控地址。 */
object LanAddresses {
    fun ipv4(): List<String> {
        return runCatching {
            NetworkInterface.getNetworkInterfaces()
                ?.toList()
                .orEmpty()
                .filter { runCatching { it.isUp && !it.isLoopback && !it.isVirtual }.getOrDefault(false) }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .filter { !it.isLoopbackAddress && it.isSiteLocalAddress }
                .mapNotNull { it.hostAddress }
                .filter { it.isNotBlank() }
                .distinct()
        }.getOrDefault(emptyList())
    }
}
