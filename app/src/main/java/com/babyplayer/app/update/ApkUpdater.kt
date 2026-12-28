package com.babyplayer.app.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** 下载进度：百分比、已下载字节、总字节、当前速度（字节/秒）。 */
data class DownloadProgress(
    val percent: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val bytesPerSecond: Long,
)

/**
 * 应用内更新下载与安装：
 * 1. 把 Release 里的 APK 下载到 cache/updates/
 *    先并发探测官方地址和几个国内镜像，支持 Range 的线路会按 1MB 分段多线程并行下载，
 *    某段失败自动换线路重试；不支持分段的线路退回单连接下载。
 * 2. 下载完后按 GitHub 提供的 SHA-256（若有）校验文件，并校验 APK 的包名与签名证书。
 * 3. 通过 FileProvider 交给系统安装器覆盖安装。
 */
object ApkUpdater {

    const val APK_MIME = "application/vnd.android.package-archive"
    private const val DIR = "updates"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 20_000
    private const val PROBE_CONNECT_TIMEOUT_MS = 4_000
    private const val PROBE_READ_TIMEOUT_MS = 5_000
    private const val PROBE_DEADLINE_MS = 5_000L
    private const val SEGMENT_SIZE = 1024L * 1024L
    private const val MAX_WORKERS = 6
    private const val MAX_REDIRECTS = 5

    /** GitHub 下载加速前缀：拼在原地址前面。 */
    private val MIRROR_PREFIXES = listOf(
        "https://gh-proxy.com/",
        "https://ghfast.top/",
        "https://ghproxy.net/",
        "https://gh-proxy.org/",
    )

    /** 清理旧安装包，只保留目标版本。 */
    private fun targetFile(context: Context, version: String): File {
        val dir = File(context.cacheDir, DIR)
        if (!dir.exists()) dir.mkdirs()
        val name = "BabyPlayer-$version.apk"
        dir.listFiles()?.forEach { file ->
            if (file.name != name) file.delete()
        }
        return File(dir, name)
    }

    /** 官方地址 + 镜像候选；非 GitHub 地址只试原地址。 */
    internal fun buildSources(rawUrl: String): List<String> {
        val url = rawUrl.trim()
        if (!url.startsWith("https://github.com/", ignoreCase = true)) return listOf(url)
        return (listOf(url) + MIRROR_PREFIXES.map { it + url }).distinct()
    }

    /**
     * 下载 APK。
     * 失败抛 [IOException]，不会留下半截文件；成功返回目标文件。
     */
    @Throws(IOException::class)
    fun download(
        context: Context,
        url: String,
        version: String,
        expectedSha256: String? = null,
        onProgress: (DownloadProgress) -> Unit,
    ): File {
        val target = targetFile(context, version)
        val temp = File(target.parentFile, target.name + ".part")
        if (temp.exists()) temp.delete()

        val sources = buildSources(url)
        try {
            // 探测全部超时也退回逐个线路的单连接尝试，避免误判网络不可用
            val probes = probeSources(sources).ifEmpty {
                sources.map { ProbeResult(it, supportsRange = false, totalSize = -1L, latencyMs = 0L) }
            }
            val total = probes.firstOrNull { it.totalSize > 0 }?.totalSize ?: -1L
            val rangeSources = if (total > 0) {
                probes.filter { it.supportsRange && it.totalSize == total }
            } else {
                emptyList()
            }
            if (total > 0 && rangeSources.isNotEmpty()) {
                downloadSegmented(temp, total, rangeSources, onProgress)
            } else {
                downloadSingle(temp, probes, onProgress)
            }
            if (temp.length() <= 0L) throw IOException("下载的安装包为空")
            if (total > 0 && temp.length() != total) throw IOException("下载不完整，请重试")
            if (!expectedSha256.isNullOrBlank() &&
                !sha256Hex(temp).equals(expectedSha256, ignoreCase = true)
            ) {
                throw IOException("安装包校验失败，请重试")
            }
            if (!verifyApk(context, temp)) {
                throw IOException("安装包校验失败：签名或包名不匹配")
            }
            if (target.exists() && !target.delete()) throw IOException("保存安装包失败")
            if (!temp.renameTo(target)) throw IOException("保存安装包失败")
            onProgress(DownloadProgress(100, target.length(), target.length(), 0))
            return target
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    // ---------- 探测线路 ----------

    private class ProbeResult(
        val url: String,
        val supportsRange: Boolean,
        val totalSize: Long,
        val latencyMs: Long,
    )

    private fun probeSources(sources: List<String>): List<ProbeResult> {
        if (sources.isEmpty()) return emptyList()
        val pool = Executors.newFixedThreadPool(minOf(sources.size, 6)) { runnable ->
            Thread(runnable, "apk-probe").apply { isDaemon = true }
        }
        val completion = ExecutorCompletionService<ProbeResult?>(pool)
        sources.forEach { source ->
            completion.submit(Callable { probe(source) })
        }
        val results = ArrayList<ProbeResult>()
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(PROBE_DEADLINE_MS)
        try {
            for (i in sources.indices) {
                val remaining = deadline - System.nanoTime()
                if (remaining <= 0) break
                val future = completion.poll(remaining, TimeUnit.NANOSECONDS) ?: break
                runCatching { future.get() }.getOrNull()?.let { results.add(it) }
            }
        } finally {
            pool.shutdownNow()
        }
        return results.sortedBy { it.latencyMs }
    }

    private fun probe(url: String): ProbeResult? {
        val started = System.nanoTime()
        var connection: HttpURLConnection? = null
        try {
            connection = openWithRedirects(
                url = url,
                range = "bytes=0-0",
                connectTimeoutMs = PROBE_CONNECT_TIMEOUT_MS,
                readTimeoutMs = PROBE_READ_TIMEOUT_MS,
            )
            val code = connection.responseCode
            val total = when (code) {
                HttpURLConnection.HTTP_PARTIAL ->
                    parseTotalFromContentRange(connection.getHeaderField("Content-Range")) ?: -1L
                HttpURLConnection.HTTP_OK -> connection.contentLengthLong
                else -> return null
            }
            val supportsRange = code == HttpURLConnection.HTTP_PARTIAL && total > 0
            val latency = (System.nanoTime() - started) / 1_000_000L
            return ProbeResult(url, supportsRange, total, latency)
        } catch (_: Exception) {
            return null
        } finally {
            connection?.disconnect()
        }
    }

    private fun parseTotalFromContentRange(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val total = header.substringAfter('/', "").trim()
        return total.toLongOrNull()?.takeIf { it > 0 }
    }

    // ---------- 分段并行下载 ----------

    private fun downloadSegmented(
        temp: File,
        total: Long,
        sources: List<ProbeResult>,
        onProgress: (DownloadProgress) -> Unit,
    ) {
        val segmentCount = ((total + SEGMENT_SIZE - 1) / SEGMENT_SIZE).toInt().coerceAtLeast(1)
        val queue = ConcurrentLinkedQueue((0 until segmentCount).toList())
        val done = AtomicLong(0)
        val failed = AtomicBoolean(false)
        val failure = AtomicReference<IOException?>(null)
        val progressLock = Any()
        var lastEmitTime = System.nanoTime()
        var lastEmitBytes = 0L
        var emaSpeed = 0.0

        fun emitProgress(force: Boolean) {
            synchronized(progressLock) {
                val now = System.nanoTime()
                val current = done.get().coerceAtMost(total)
                val elapsed = now - lastEmitTime
                if (!force && elapsed < 250_000_000L) return
                if (elapsed <= 0L && !force) return
                val delta = current - lastEmitBytes
                val instant = if (elapsed > 0L) (delta * 1_000_000_000L) / elapsed else 0L
                emaSpeed = if (emaSpeed <= 0.0) instant.toDouble() else emaSpeed * 0.6 + instant * 0.4
                lastEmitTime = now
                lastEmitBytes = current
                val percent = ((current * 100) / total).toInt().coerceIn(0, 100)
                onProgress(
                    DownloadProgress(
                        percent = percent,
                        downloadedBytes = current,
                        totalBytes = total,
                        bytesPerSecond = emaSpeed.toLong().coerceAtLeast(0),
                    ),
                )
            }
        }

        RandomAccessFile(temp, "rw").use { raf ->
            raf.setLength(total)
            val channel = raf.channel
            val workers = minOf(MAX_WORKERS, segmentCount)
            val threads = (0 until workers).map { workerId ->
                val thread = Thread({
                    val buffer = ByteArray(64 * 1024)
                    while (!failed.get()) {
                        val index = queue.poll() ?: break
                        val start = index.toLong() * SEGMENT_SIZE
                        val end = minOf(start + SEGMENT_SIZE, total) - 1
                        val length = end - start + 1
                        try {
                            downloadSegment(
                                sources = sources,
                                index = index,
                                start = start,
                                end = end,
                                length = length,
                                channel = channel,
                                buffer = buffer,
                            ) { bytes ->
                                done.addAndGet(bytes)
                                emitProgress(false)
                            }
                        } catch (e: Exception) {
                            if (failed.compareAndSet(false, true)) {
                                failure.set(
                                    e as? IOException ?: IOException("下载失败：${e.message ?: "网络异常"}"),
                                )
                            }
                            break
                        }
                    }
                }, "apk-download-$workerId")
                thread.isDaemon = true
                thread.start()
                thread
            }
            threads.forEach { thread ->
                try {
                    thread.join()
                } catch (_: InterruptedException) {
                    failed.set(true)
                    Thread.currentThread().interrupt()
                }
            }
        }
        failure.get()?.let { throw it }
        if (failed.get()) throw IOException("下载失败：网络异常")
        emitProgress(true)
    }

    private fun downloadSegment(
        sources: List<ProbeResult>,
        index: Int,
        start: Long,
        end: Long,
        length: Long,
        channel: FileChannel,
        buffer: ByteArray,
        onBytes: (Long) -> Unit,
    ) {
        var lastError: IOException? = null
        var reported = 0L
        val attempts = (sources.size * 2).coerceAtLeast(2)
        for (attempt in 0 until attempts) {
            val source = sources[(index + attempt) % sources.size]
            var connection: HttpURLConnection? = null
            try {
                connection = openWithRedirects(
                    url = source.url,
                    range = "bytes=$start-$end",
                    connectTimeoutMs = CONNECT_TIMEOUT_MS,
                    readTimeoutMs = READ_TIMEOUT_MS,
                )
                val code = connection.responseCode
                if (code != HttpURLConnection.HTTP_PARTIAL) {
                    throw IOException("分段下载返回 $code")
                }
                val contentRange = connection.getHeaderField("Content-Range")
                if (contentRange != null && !contentRange.startsWith("bytes $start-")) {
                    throw IOException("分段响应不匹配")
                }
                connection.inputStream.use { input ->
                    var written = 0L
                    var position = start
                    while (written < length) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        val toWrite = if (written + read > length) (length - written).toInt() else read
                        var offset = 0
                        while (offset < toWrite) {
                            val count = channel.write(
                                ByteBuffer.wrap(buffer, offset, toWrite - offset),
                                position,
                            )
                            offset += count
                            position += count
                        }
                        written += toWrite
                        if (written > reported) {
                            val delta = written - reported
                            reported = written
                            onBytes(delta)
                        }
                    }
                    if (written < length) throw IOException("连接中断")
                }
                return
            } catch (e: Exception) {
                lastError = e as? IOException ?: IOException(e.message ?: "网络异常")
            } finally {
                connection?.disconnect()
            }
            if (attempt < attempts - 1) {
                try {
                    Thread.sleep(200L * (attempt + 1).coerceAtMost(3))
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw lastError ?: IOException("下载已中断")
                }
            }
        }
        throw lastError ?: IOException("分段下载失败")
    }

    // ---------- 单连接下载（不支持 Range 的线路 / 大小未知） ----------

    private fun downloadSingle(
        temp: File,
        sources: List<ProbeResult>,
        onProgress: (DownloadProgress) -> Unit,
    ) {
        var lastError: IOException? = null
        for (source in sources) {
            var connection: HttpURLConnection? = null
            try {
                if (temp.exists()) temp.delete()
                connection = openWithRedirects(
                    url = source.url,
                    range = null,
                    connectTimeoutMs = CONNECT_TIMEOUT_MS,
                    readTimeoutMs = READ_TIMEOUT_MS,
                )
                val code = connection.responseCode
                if (code != HttpURLConnection.HTTP_OK) throw IOException("服务器返回 $code")
                val total = connection.contentLengthLong.takeIf { it > 0 } ?: -1L
                val started = System.nanoTime()
                var done = 0L
                var lastEmit = 0L
                connection.inputStream.use { input ->
                    temp.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            done += read
                            val now = System.nanoTime()
                            if (now - lastEmit >= 250_000_000L) {
                                val seconds = (now - started) / 1_000_000_000.0
                                val speed = if (seconds > 0) (done / seconds).toLong() else 0L
                                val percent = if (total > 0) {
                                    ((done * 100) / total).toInt().coerceIn(0, 100)
                                } else {
                                    0
                                }
                                onProgress(DownloadProgress(percent, done, total, speed))
                                lastEmit = now
                            }
                        }
                    }
                }
                if (temp.length() <= 0L) throw IOException("下载的安装包为空")
                onProgress(DownloadProgress(100, temp.length(), temp.length(), 0))
                return
            } catch (e: Exception) {
                lastError = e as? IOException ?: IOException(e.message ?: "网络异常")
            } finally {
                connection?.disconnect()
            }
        }
        throw lastError ?: IOException("无法连接下载服务器")
    }

    // ---------- HTTP ----------

    /**
     * 手动跟随重定向，确保跨主机跳转（GitHub → objects.githubusercontent.com）时
     * Range 与 User-Agent 头不会丢失。
     */
    private fun openWithRedirects(
        url: String,
        range: String?,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
    ): HttpURLConnection {
        var current = URL(url)
        var redirects = 0
        while (true) {
            val connection = (current.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "BabyPlayer-Android")
                setRequestProperty("Accept", "*/*")
                if (range != null) setRequestProperty("Range", range)
            }
            val code = try {
                connection.responseCode
            } catch (e: IOException) {
                connection.disconnect()
                throw e
            }
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank() || ++redirects > MAX_REDIRECTS) {
                    throw IOException("下载服务器重定向异常")
                }
                current = URL(current, location)
                continue
            }
            return connection
        }
    }

    // ---------- 校验 ----------

    private fun verifyApk(context: Context, apk: File): Boolean {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val archive = runCatching { pm.getPackageArchiveInfo(apk.absolutePath, flags) }.getOrNull()
            ?: return false
        if (archive.packageName != context.packageName) return false
        val installed = runCatching {
            pm.getPackageInfo(context.packageName, flags)
        }.getOrNull() ?: return false
        val archiveDigests = signatureDigests(archive)
        val installedDigests = signatureDigests(installed)
        return archiveDigests.isNotEmpty() && archiveDigests == installedDigests
    }

    private fun signatureDigests(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        }
        return signatures?.map { sha256Hex(it.toByteArray()) }?.toSet() ?: emptySet()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    // ---------- 安装 ----------

    /** 调起系统安装器安装已下载的 APK。 */
    fun install(context: Context, apk: File): Boolean {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /** 是否已允许本应用安装未知来源应用（Android 8.0+）。 */
    fun canInstall(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    /** 打开系统里「允许安装未知应用」的开关页。 */
    fun openInstallPermissionSettings(context: Context): Boolean =
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
}
