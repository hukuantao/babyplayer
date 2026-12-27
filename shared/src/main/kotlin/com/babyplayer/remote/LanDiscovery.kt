package com.babyplayer.remote

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.InterfaceAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** 局域网内自动发现到的一台宝宝播放器设备。 */
data class DiscoveredDevice(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
)

/** 本机某块网卡的 IPv4 信息，用于广播探测和网段扫描。 */
data class LocalNetwork(
    val address: InetAddress,
    val prefixLength: Int,
    val broadcast: InetAddress?,
) {
    /** 例如 192.168.1.5/24。 */
    val cidr: String get() = "${address.hostAddress}/$prefixLength"

    /** 例如 192.168.1.0/24，扫描时用这个网段。 */
    val subnet: String
        get() {
            val ip = LanDiscovery.ipToInt(address.hostAddress) ?: return cidr
            val prefix = prefixLength.coerceIn(0, 32)
            val mask = if (prefix == 0) 0 else (-1 shl (32 - prefix))
            val net = ip and mask
            return "${LanDiscovery.intToIp(net)}/${prefix.coerceAtMost(24)}"
        }
}

/**
 * 局域网自动发现：
 * 1. 首选 UDP 广播探测（[PROBE] + 单播应答），快，1~2 秒；
 * 2. 广播被路由器或系统拦截时，退回扫描本机所在 /24 网段，用免遥控码的
 *    `GET /api/ping` 认领设备（和 Web 遥控走同一条 HTTP 通道，已验证可用）。
 *
 * 服务端应答由 [LanRemoteServer] 提供。纯 JDK 实现，安卓与电脑端共用。
 */
object LanDiscovery {
    const val DISCOVERY_PORT = 8766
    const val PROBE = "BABYPLAYER_DISCOVER_V1"
    const val APP_TAG = "BabyPlayer"
    const val DEFAULT_HTTP_PORT = 8765
    private const val HTTP_PORT_ATTEMPTS = 6

    private val APP_RE = Regex("\"app\"\\s*:\\s*\"([^\"]*)\"")
    private val NAME_RE = Regex("\"name\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val PORT_RE = Regex("\"port\"\\s*:\\s*(\\d+)")
    private val ID_RE = Regex("\"id\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")

    /** 服务端 UDP 应答内容。 */
    fun responseJson(name: String, port: Int, id: String): String =
        "{\"app\":\"$APP_TAG\",\"v\":1,\"name\":\"${jsonEscape(name)}\",\"port\":$port,\"id\":\"${jsonEscape(id)}\"}"

    // ------------------------------------------------------------------ 网卡信息

    /** 本机所有可用于发现设备的 IPv4 网卡（排除回环、虚拟网卡、蜂窝网）。 */
    fun localNetworks(): List<LocalNetwork> {
        val result = LinkedHashMap<String, LocalNetwork>()
        runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().forEach { iface ->
                val usable = runCatching {
                    iface.isUp && !iface.isLoopback && !iface.isVirtual
                }.getOrDefault(false)
                if (!usable) return@forEach
                iface.interfaceAddresses.forEach { ia ->
                    val addr = ia.address as? Inet4Address ?: return@forEach
                    if (addr.isLoopbackAddress) return@forEach
                    val key = addr.hostAddress ?: return@forEach
                    result[key] = LocalNetwork(
                        address = addr,
                        prefixLength = ia.networkPrefixLength.toInt().coerceIn(0, 32),
                        broadcast = broadcastOf(ia),
                    )
                }
            }
        }
        return result.values.toList()
    }

    // ------------------------------------------------------------------ UDP 广播

    /**
     * 广播探测，收集 [timeoutMs] 内的应答。
     * 每块网卡单独绑一个 UDP socket（保证广播从 Wi-Fi 出去，而不是走蜂窝数据），
     * 另外再加一个不绑网卡的兜底 socket。
     */
    fun discover(timeoutMs: Long = 2200L, excludeId: String? = null): List<DiscoveredDevice> {
        val nets = localNetworks()
        val found = LinkedHashMap<String, DiscoveredDevice>()
        val lock = Any()
        val deadline = System.currentTimeMillis() + timeoutMs
        val targets = buildList {
            nets.mapNotNullTo(this) { it.broadcast }
            runCatching { add(InetAddress.getByName("255.255.255.255")) }
        }.distinctBy { it.hostAddress }

        val sources: List<InetAddress?> = buildList {
            nets.forEach { add(it.address) }
            add(null)
        }

        val threads = sources.map { local ->
            Thread({
                probeFrom(local, targets, deadline, found, lock, excludeId)
            }, "babyplayer-discover").apply {
                isDaemon = true
                start()
            }
        }
        threads.forEach { runCatching { it.join(timeoutMs + 400) } }
        return synchronized(lock) { found.values.toList() }
    }

    private fun probeFrom(
        local: InetAddress?,
        targets: List<InetAddress>,
        deadline: Long,
        found: MutableMap<String, DiscoveredDevice>,
        lock: Any,
        excludeId: String?,
    ) {
        val socket = runCatching {
            DatagramSocket(null).apply {
                runCatching { reuseAddress = true }
                runCatching { broadcast = true }
                bind(if (local != null) InetSocketAddress(local, 0) else InetSocketAddress(0))
            }
        }.getOrNull() ?: return
        try {
            socket.soTimeout = 120
            val probe = PROBE.toByteArray(Charsets.UTF_8)
            var nextSendAt = 0L
            var sends = 0
            while (System.currentTimeMillis() < deadline) {
                val now = System.currentTimeMillis()
                if (sends < 3 && now >= nextSendAt) {
                    targets.forEach { target ->
                        runCatching {
                            socket.send(DatagramPacket(probe, probe.size, target, DISCOVERY_PORT))
                        }
                    }
                    sends++
                    nextSendAt = now + 380L
                }
                val packet = DatagramPacket(ByteArray(1024), 1024)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: Exception) {
                    break
                }
                val host = packet.address?.hostAddress ?: continue
                val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                val device = parseResponse(text, host) ?: continue
                if (excludeId != null && device.id == excludeId) continue
                putDevice(found, lock, device)
            }
        } finally {
            runCatching { socket.close() }
        }
    }

    /** 解析 UDP 应答；不是 BabyPlayer 的包返回 null。 */
    fun parseResponse(text: String, host: String): DiscoveredDevice? {
        if (APP_RE.find(text)?.groupValues?.getOrNull(1) != APP_TAG) return null
        val port = PORT_RE.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return null
        if (port !in 1..65535) return null
        val name = NAME_RE.find(text)?.groupValues?.getOrNull(1)
            ?.let(::jsonUnescape)?.takeIf { it.isNotBlank() } ?: "宝宝播放器"
        val id = ID_RE.find(text)?.groupValues?.getOrNull(1)?.let(::jsonUnescape).orEmpty()
        return DiscoveredDevice(id = id, name = name, host = host, port = port)
    }

    // ------------------------------------------------------------------ 网段扫描兜底

    /**
     * 扫描本机所在 /24 网段，用 `GET /api/ping`（免遥控码）识别 BabyPlayer 设备。
     * 先试默认端口 8765，没找到再试 8766~8770（服务端端口被占用时会顺延）。
     */
    fun scanSubnets(timeoutMs: Long = 9000L, excludeId: String? = null): List<DiscoveredDevice> {
        val nets = localNetworks().filter { it.address.isSiteLocalAddress }
        if (nets.isEmpty()) return emptyList()
        val candidates = LinkedHashSet<String>()
        nets.forEach { net -> candidates.addAll(hostCandidates(net)) }
        if (candidates.isEmpty()) return emptyList()

        val found = LinkedHashMap<String, DiscoveredDevice>()
        val lock = Any()
        val deadline = System.currentTimeMillis() + timeoutMs

        scanPorts(candidates, listOf(DEFAULT_HTTP_PORT), deadline, found, lock, excludeId)
        if (System.currentTimeMillis() < deadline && synchronized(lock) { found.isEmpty() }) {
            val others = (DEFAULT_HTTP_PORT + 1 until DEFAULT_HTTP_PORT + HTTP_PORT_ATTEMPTS).toList()
            scanPorts(candidates, others, deadline, found, lock, excludeId)
        }
        return synchronized(lock) { found.values.toList() }
    }

    private fun scanPorts(
        hosts: Collection<String>,
        ports: List<Int>,
        deadline: Long,
        found: MutableMap<String, DiscoveredDevice>,
        lock: Any,
        excludeId: String?,
    ) {
        val tasks = hosts.size * ports.size
        if (tasks <= 0) return
        val pool = Executors.newFixedThreadPool(96) { r ->
            Thread(r, "babyplayer-scan").apply { isDaemon = true }
        }
        val latch = CountDownLatch(tasks)
        // 找到设备后再给一点时间收齐其它设备，然后提前收工，避免每次都要扫满整个网段
        val firstHitAt = AtomicLong(0L)
        hosts.forEach { host ->
            ports.forEach { port ->
                pool.execute {
                    try {
                        if (System.currentTimeMillis() >= deadline) return@execute
                        val hitAt = firstHitAt.get()
                        if (hitAt > 0L && System.currentTimeMillis() - hitAt > 400L) return@execute
                        val device = probeHttp(host, port) ?: return@execute
                        firstHitAt.compareAndSet(0L, System.currentTimeMillis())
                        if (excludeId != null && device.id == excludeId) return@execute
                        putDevice(found, lock, device)
                    } catch (_: Exception) {
                        // 单台设备探测失败不影响整体扫描
                    } finally {
                        latch.countDown()
                    }
                }
            }
        }
        runCatching { latch.await((deadline - System.currentTimeMillis()).coerceAtLeast(0L), TimeUnit.MILLISECONDS) }
        pool.shutdownNow()
    }

    /** 探测一个 http://host:port/api/ping，是 BabyPlayer 就返回设备信息。 */
    fun probeHttp(host: String, port: Int): DiscoveredDevice? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("http://$host:$port/api/ping").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 320
                readTimeout = 800
                useCaches = false
                setRequestProperty("Connection", "close")
            }
            if (conn.responseCode != 200) return null
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (APP_RE.find(text)?.groupValues?.getOrNull(1) != APP_TAG) return null
            val name = NAME_RE.find(text)?.groupValues?.getOrNull(1)
                ?.let(::jsonUnescape)?.takeIf { it.isNotBlank() } ?: "宝宝播放器"
            val reportedPort = PORT_RE.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?.takeIf { it in 1..65535 } ?: port
            val id = ID_RE.find(text)?.groupValues?.getOrNull(1)?.let(::jsonUnescape).orEmpty()
            DiscoveredDevice(id = id, name = name, host = host, port = reportedPort)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    /** 本机所在 /24 网段里除自己以外的全部候选地址。 */
    private fun hostCandidates(net: LocalNetwork): List<String> {
        val ip = ipToInt(net.address.hostAddress) ?: return emptyList()
        val netBase = ip and 0xFFFFFF00.toInt()
        val result = ArrayList<String>(254)
        for (i in 1..254) {
            result.add(intToIp(netBase or i))
        }
        return result
    }

    private fun putDevice(
        found: MutableMap<String, DiscoveredDevice>,
        lock: Any,
        device: DiscoveredDevice,
    ) {
        synchronized(lock) {
            val key = device.id.ifBlank { "${device.host}:${device.port}" }
            found[key] = device
        }
    }

    // ------------------------------------------------------------------ 工具

    fun ipToInt(ip: String?): Int? {
        val parts = ip?.split('.') ?: return null
        if (parts.size != 4) return null
        var value = 0
        for (part in parts) {
            val n = part.toIntOrNull()?.takeIf { it in 0..255 } ?: return null
            value = (value shl 8) or n
        }
        return value
    }

    fun intToIp(value: Int): String =
        "${(value ushr 24) and 0xFF}.${(value ushr 16) and 0xFF}.${(value ushr 8) and 0xFF}.${value and 0xFF}"

    private fun broadcastOf(ia: InterfaceAddress): Inet4Address? {
        val direct = ia.broadcast
        if (direct is Inet4Address) return direct
        val addr = ia.address as? Inet4Address ?: return null
        val prefix = ia.networkPrefixLength.toInt().coerceIn(0, 32)
        val mask = if (prefix == 0) 0 else (-1 shl (32 - prefix))
        val intIp = ipToInt(addr.hostAddress) ?: return null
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
                loop = bool("loop"),
                loopMode = int("loopMode"),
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
