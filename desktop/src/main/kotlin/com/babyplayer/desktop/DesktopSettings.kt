package com.babyplayer.desktop

import java.io.File
import java.util.Properties

/** 电脑版设置，保存在 用户目录/.babyplayer/desktop.properties。 */
class DesktopSettings {
    private val dir = File(System.getProperty("user.home"), ".babyplayer")
    private val file = File(dir, "desktop.properties")
    private val props = Properties()

    var lastFolder: String
        get() = props.getProperty("lastFolder", "")
        set(value) {
            props.setProperty("lastFolder", value)
        }

    var lastFile: String
        get() = props.getProperty("lastFile", "")
        set(value) {
            props.setProperty("lastFile", value)
        }

    var lastPositionMs: Long
        get() = props.getProperty("lastPositionMs", "0").toLongOrNull() ?: 0L
        set(value) {
            props.setProperty("lastPositionMs", value.toString())
        }

    var volume: Double
        get() = props.getProperty("volume", "0.7").toDoubleOrNull()?.coerceIn(0.0, 1.0) ?: 0.7
        set(value) {
            props.setProperty("volume", value.coerceIn(0.0, 1.0).toString())
        }

    /** 循环播放模式：0=关闭、1=单集循环、2=列表循环。 */
    var loopMode: Int
        get() = props.getProperty("loopMode")?.toIntOrNull()?.coerceIn(0, 2)
            ?: if (props.getProperty("loop", "true").toBoolean()) 2 else 0
        set(value) {
            val mode = value.coerceIn(0, 2)
            props.setProperty("loopMode", mode.toString())
            props.setProperty("loop", (mode == 2).toString())
        }

    val loopPlaylist: Boolean get() = loopMode == 2

    var remoteEnabled: Boolean
        get() = props.getProperty("remoteEnabled", "true").toBoolean()
        set(value) {
            props.setProperty("remoteEnabled", value.toString())
        }

    var remoteCode: String
        get() = props.getProperty("remoteCode", "")
        set(value) {
            props.setProperty("remoteCode", value)
        }

    fun load() {
        runCatching {
            if (file.exists()) file.inputStream().use { props.load(it) }
        }
    }

    fun save() {
        runCatching {
            dir.mkdirs()
            file.outputStream().use { props.store(it, "BabyPlayer Desktop settings") }
        }
    }

    /** 首次使用时生成 4 位遥控码。 */
    fun ensureRemoteCode(): String {
        if (remoteCode.isBlank()) {
            remoteCode = (1000 + kotlin.random.Random.nextInt(9000)).toString()
        }
        return remoteCode
    }

    fun regenerateRemoteCode(): String {
        remoteCode = (1000 + kotlin.random.Random.nextInt(9000)).toString()
        return remoteCode
    }
}
