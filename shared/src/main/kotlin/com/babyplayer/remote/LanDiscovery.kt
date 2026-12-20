package com.babyplayer.remote

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InterfaceAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URL

/** 局域网内自动发现到的一台宝宝播放器设备。 */
data class DiscoveredDevice(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
)

/**
 * 局域网自动发现协议：UDP 广播探测（[PROBE]）+ 单播应答。
 * 服务端由 [LanRemoteServer] 启动应答，手机 App 端用 [discover] 搜索同一 Wi-Fi 下的设备。
 * 纯 JDK 实现，安卓与电脑端共用。
 */
object LanDiscovery {
    const val DISCOVERY_PORT = 8766
    const val PROBE = "BABYPLAYER_DISCOVER_V1"
    const val APP_TAG = "BabyPlayer"

    private val APP_RE = Regex("\"app\"\\s*:\\s*\"([^\"]*)\"")
    private val NAME_RE = Regex("\"name\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val PORT_RE = Regex("\"port\"\\s*:\\s*(\\d+)")
    private val ID_RE = Regex("\"id\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")

    /** 服务端应答内容。 */
    fun responseJson(name: String, port: Int, id: String): String =
        "{\"app\":\"$APP_TAG\",\"v\":1,\"name\":\"${jsonEscape(name)}\",\"port\":$port,\"id\":\"${jsonEscape(id)}\"}"

    /**
     * 向局域网广播探测包，收集 [timeoutMs] 内的应答。
     * [excludeId] 用于排除本机自己（手机端同时开着遥控服务时）。
     */
    fun discover(timeoutMs: Long = 1600L, excludeId: String? = null): List<DiscoveredDevice> {
        val socket = runCatching { DatagramSocket() }.getOrNull() ?: return emptyList()
        val found = LinkedHashMap<String, DiscoveredDevice>()
        try {
            runCatching { socket.broadcast = true }
            socket.soTimeout = 150
            val targets = broadcastTargets()
            val probe = PROBE.toByteArray(Charsets.UTF_8)
            val start = System.currentTimeMillis()
            val deadline = start + timeoutMs
            var sends = 0
            var nextSendAt = start
            while (System.currentTimeMillis() < deadline) {
                val now = System.currentTimeMillis()
                if (sends < 2 && now >= nextSendAt) {
                    for (addr in targets) {
                        runCatching {
                            socket.send(DatagramPacket(probe, probe.size, addr, DISCOVERY_PORT))
                        }
                    }
                    sends++
                    nextSendAt = now + 450L
                }
                val buf = ByteArray(1024)
                val packet = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: Exception) {
                    continue
                }
                val host = packet.address?.hostAddress ?: continue
                val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                val device = parseResponse(text, host) ?: continue
                if (excludeId != null && device.id == excludeId) continue
                val key = device.id.ifBlank { "${device.host}:${device.port}" }
                found[key] = device
            }
        } finally {
            runCatching { socket.close() }
        }
        return found.values.toList()
    }

    /** 解析服务端应答；不是 BabyPlayer 的包返回 null。 */
    fun parseResponse(text: String, host: String): DiscoveredDevice? {
        if (APP_RE.find(text)?.groupValues?.getOrNull(1) != APP_TAG) return null
        val port = PORT_RE.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return null
        if (port !in 1..65535) return null
        val name = NAME_RE.find(text)?.groupValues?.getOrNull(1)
            ?.let(::jsonUnescape)?.takeIf { it.isNotBlank() } ?: "宝宝播放器"
        val id = ID_RE.find(text)?.groupValues?.getOrNull(1)?.let(::jsonUnescape).orEmpty()
        return DiscoveredDevice(id = id, name = name, host = host, port = port)
    }

    private fun broadcastTargets(): List<InetAddress> {
        val result = LinkedHashSet<InetAddress>()
        runCatching { result.add(InetAddress.getByName("255.255.255.255")) }
        runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { runCatching { it.isUp && !it.isLoopback && !it.isVirtual }.getOrDefault(false) }
                .forEach { iface ->
                    iface.interfaceAddresses.forEach { ia ->
                        broadcastOf(ia)?.let { result.add(it) }
                    }
                }
        }
        return result.toList()
    }

    private fun broadcastOf(ia: InterfaceAddress): Inet4Address? {
        val direct = ia.broadcast
        if (direct is Inet4Address) return direct
        val addr = ia.address as? Inet4Address ?: return null
        val prefix = ia.networkPrefixLength.toInt().coerceIn(0, 32)
        val mask = if (prefix == 0) 0 else (-1 shl (32 - prefix))
        val ip = addr.address
        val intIp = ((ip[0].toInt() and 0xFF) shl 24) or
            ((ip[1].toInt() and 0xFF) shl 16) or
            ((ip[2].toInt() and 0xFF) shl 8) or
            (ip[3].toInt() and 0xFF)
        val bcast = intIp or mask.inv()
        return runCatching {
            InetAddress.getByAddress(
                byteArrayOf(
                    (bcast ushr 24).toByte(),
                    (bcast ushr 16).toByte(),
                    (bcast ushr 8).toByte(),
                    bcast.toByte(),
                ),
            ) as Inet4Address
        }.getOrNull()
    }
}

/** 遥控 HTTP 请求的结果。 */
sealed class RemoteCallResult {
    data class Ok(val state: RemoteState) : RemoteCallResult()
    data class Failed(val message: String, val unauthorized: Boolean = false) : RemoteCallResult()
}

/**
 * 遥控客户端：手机 App 端通过它调用播放设备上的 [LanRemoteServer] HTTP 接口，
 * 和浏览器遥控页面走同一套协议。
 */
class LanRemoteClient(
    val host: String,
    val port: Int,
    val code: String,
) {
    fun fetchState(): RemoteCallResult = request("GET", "/api/state", null)

    fun send(action: String, value: Int? = null): RemoteCallResult {
        val body = buildString {
            append("{\"action\":\"").append(jsonEscape(action)).append('"')
            if (value != null) append(",\"value\":").append(value)
            append('}')
        }
        return request("POST", "/api/command", body)
    }

    private fun request(method: String, path: String, body: String?): RemoteCallResult {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("http://$host:$port$path")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 2500
                readTimeout = 2500
                useCaches = false
                setRequestProperty("X-Remote-Code", code)
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
            }
            val status = conn.responseCode
            val text = (if (status in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status == 401) {
                val message = parseError(text) ?: "遥控码不正确"
                return RemoteCallResult.Failed(message, unauthorized = true)
            }
            if (status !in 200..299) {
                return RemoteCallResult.Failed(parseError(text) ?: "设备返回错误（$status）")
            }
            val error = parseError(text)
            if (error != null) return RemoteCallResult.Failed(error)
            val state = parseState(text) ?: return RemoteCallResult.Failed("响应异常")
            RemoteCallResult.Ok(state)
        } catch (_: Exception) {
            RemoteCallResult.Failed("连接失败，请确认手机和设备在同一个 Wi-Fi")
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private companion object {
        private val OK_FALSE_RE = Regex("\"ok\"\\s*:\\s*false")
        private val ERROR_RE = Regex("\"error\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
        private val BOOL_FIELD = Regex("\"active\"\\s*:\\s*(true|false)")

        fun parseError(text: String): String? {
            if (!OK_FALSE_RE.containsMatchIn(text)) return null
            return ERROR_RE.find(text)?.groupValues?.getOrNull(1)
                ?.let(::jsonUnescape)?.takeIf { it.isNotBlank() } ?: "操作失败"
        }

        fun parseState(json: String): RemoteState? {
            if (!BOOL_FIELD.containsMatchIn(json)) return null
            fun bool(name: String): Boolean =
                Regex("\"$name\"\\s*:\\s*(true|false)")
                    .find(json)?.groupValues?.getOrNull(1) == "true"

            fun int(name: String): Int =
                Regex("\"$name\"\\s*:\\s*(-?\\d+)")
                    .find(json)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

            fun long(name: String): Long =
                Regex("\"$name\"\\s*:\\s*(-?\\d+)")
                    .find(json)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L

            fun str(name: String): String =
                Regex("\"$name\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
                    .find(json)?.groupValues?.getOrNull(1)?.let(::jsonUnescape).orEmpty()

            return RemoteState(
                active = bool("active"),
                playing = bool("playing"),
                title = str("title"),
                index = int("index"),
                total = int("total"),
                positionMs = long("positionMs"),
                durationMs = long("durationMs"),
                volumePercent = int("volumePercent"),
                volumeLimitPercent = int("volumeLimitPercent"),
                muted = bool("muted"),
                deviceName = str("deviceName"),
            )
        }
    }
}

/** 反转义 JSON 字符串（够遥控协议使用）。 */
fun jsonUnescape(raw: String): String = buildString(raw.length) {
    var i = 0
    while (i < raw.length) {
        val ch = raw[i]
        if (ch == '\\' && i + 1 < raw.length) {
            when (val next = raw[i + 1]) {
                '\\' -> { append('\\'); i += 2 }
                '"' -> { append('"'); i += 2 }
                '/' -> { append('/'); i += 2 }
                'n' -> { append('\n'); i += 2 }
                'r' -> { append('\r'); i += 2 }
                't' -> { append('\t'); i += 2 }
                'u' -> {
                    val hex = raw.substring(i + 2, minOf(raw.length, i + 6))
                    val code = hex.toIntOrNull(16)
                    if (code != null) {
                        append(code.toChar())
                        i += 6
                    } else {
                        append(next)
                        i += 2
                    }
                }
                else -> { append(next); i += 2 }
            }
        } else {
            append(ch)
            i++
        }
    }
}
