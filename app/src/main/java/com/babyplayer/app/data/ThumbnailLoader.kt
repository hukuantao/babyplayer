package com.babyplayer.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** 一张封面缩略图，顺带带上视频时长（毫秒，0 表示读不到）。 */
data class Thumbnail(val bitmap: Bitmap, val durationMs: Long)

/**
 * 封面加载器：内存 LRU → 磁盘缓存 → MediaMetadataRetriever 抽帧。
 * 抽帧很重，所以限制同时只解两张，并且把结果落到 cacheDir 里，下次启动不用重解。
 */
class ThumbnailLoader private constructor(private val context: Context) {

    private val memory: LruCache<String, Thumbnail> = object : LruCache<String, Thumbnail>(
        (Runtime.getRuntime().maxMemory() / 8).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
    ) {
        override fun sizeOf(key: String, value: Thumbnail): Int = value.bitmap.byteCount
    }

    private val gate = Semaphore(2)

    private val diskDir: File by lazy { File(context.cacheDir, "thumbs").apply { mkdirs() } }

    /** 全局共享实例：内存 LRU、磁盘缓存、清理操作由所有页面共用。 */
    companion object {
        @Volatile private var instance: ThumbnailLoader? = null

        fun get(context: Context): ThumbnailLoader =
            instance ?: synchronized(this) {
                instance ?: ThumbnailLoader(context.applicationContext).also { instance = it }
            }

        /** 抽帧候选位置（占时长的比例）。 */
        private val CANDIDATE_RATIOS = listOf(0.15f, 0.35f, 0.55f, 0.75f)

        /** 磁盘缓存上限，超过后从最旧的封面开始删。 */
        private const val MAX_DISK_BYTES = 100L * 1024 * 1024
    }

    private val trimDone = AtomicBoolean(false)

    /** 每次清空缓存递增：清空时正在抽帧的旧任务完成后不再写回磁盘。 */
    private val cacheGeneration = AtomicInteger(0)

    /**
     * 缓存键包含修改时间与大小：视频文件被替换后，旧封面会自动失效。
     */
    suspend fun load(uri: String, lastModified: Long = 0L, size: Long = 0L): Thumbnail? {
        val key = keyOf("$uri|$lastModified|$size")
        val generation = cacheGeneration.get()
        memory.get(key)?.let { return it }

        val imageFile = diskFile(key, "jpg")
        val durationFile = diskFile(key, "dur")

        val cached = withContext(Dispatchers.IO) {
            if (imageFile.exists()) {
                val bitmap = BitmapFactory.decodeFile(imageFile.absolutePath)
                if (bitmap != null) {
                    val duration = runCatching {
                        durationFile.readText().trim().toLongOrNull() ?: 0L
                    }.getOrDefault(0L)
                    Thumbnail(bitmap, duration)
                } else {
                    null
                }
            } else {
                null
            }
        }
        if (cached != null) {
            memory.put(key, cached)
            return cached
        }

        return gate.withPermit {
            withContext(Dispatchers.IO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, android.net.Uri.parse(uri))
                    val duration = retriever
                        .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 0L

                    // 片头常是黑场、台标或纯色板，只取一个时间点容易抽到黑封面。
                    // 按时长比例试几个位置，挑“信息量最大”（亮度方差最高）的那一帧。
                    val best = CANDIDATE_RATIOS
                        .mapNotNull { ratio ->
                            val us = sampleTimeUs(duration, ratio)
                            extractFrame(retriever, us)?.let { it to frameScore(it) }
                        }
                        .maxByOrNull { it.second }
                        ?.first
                        ?: return@withContext null

                    val thumbnail = Thumbnail(best, duration)
                    if (cacheGeneration.get() == generation) {
                        runCatching {
                            imageFile.outputStream().use { out ->
                                best.compress(Bitmap.CompressFormat.JPEG, 85, out)
                            }
                            durationFile.writeText(duration.toString())
                        }
                        memory.put(key, thumbnail)
                        if (trimDone.compareAndSet(false, true)) trimDiskCache()
                    }
                    thumbnail
                } catch (_: Exception) {
                    null
                } finally {
                    runCatching { retriever.release() }
                }
            }
        }
    }

    private fun sampleTimeUs(durationMs: Long, ratio: Float): Long {
        if (durationMs <= 8_000L) return 1_000_000L
        val target = (durationMs * ratio).toLong().coerceIn(1_000L, durationMs - 500L)
        return target * 1_000L
    }

    private fun extractFrame(retriever: MediaMetadataRetriever, timeUs: Long): Bitmap? =
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    720,
                    1280,
                )
            } else {
                retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
        }.getOrNull()

    /** 采样若干像素算亮度方差：纯黑/纯色帧接近 0，画面丰富的帧分数高。 */
    private fun frameScore(bitmap: Bitmap): Float {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return 0f
        val stepX = (w / 24).coerceAtLeast(1)
        val stepY = (h / 24).coerceAtLeast(1)
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        var y = stepY / 2
        while (y < h) {
            var x = stepX / 2
            while (x < w) {
                val pixel = runCatching { bitmap.getPixel(x, y) }.getOrDefault(0)
                val lum = 0.299f * ((pixel shr 16) and 0xFF) +
                    0.587f * ((pixel shr 8) and 0xFF) +
                    0.114f * (pixel and 0xFF)
                sum += lum
                sumSq += lum.toDouble() * lum
                count++
                x += stepX
            }
            y += stepY
        }
        if (count == 0) return 0f
        val mean = sum / count
        return (sumSq / count - mean * mean).toFloat().coerceAtLeast(0f)
    }

    /** 清空磁盘缓存（设置里「清理封面缓存」用）。 */
    suspend fun clearDiskCache() = withContext(Dispatchers.IO) {
        cacheGeneration.incrementAndGet()
        memory.evictAll()
        runCatching { diskDir.listFiles()?.forEach { it.delete() } }
    }

    /** 当前磁盘缓存占用（字节）。 */
    suspend fun diskCacheSize(): Long = withContext(Dispatchers.IO) {
        runCatching {
            diskDir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
        }.getOrDefault(0L)
    }

    /** 只在本次进程第一次写盘后做一次：把超过上限的旧封面删掉。 */
    private suspend fun trimDiskCache() = withContext(Dispatchers.IO) {
        runCatching {
            val files = diskDir.listFiles()?.filter { it.isFile } ?: return@runCatching
            var total = files.sumOf { it.length() }
            if (total <= MAX_DISK_BYTES) return@runCatching
            files.sortedBy { it.lastModified() }.forEach { f ->
                if (total > MAX_DISK_BYTES) {
                    total -= f.length()
                    f.delete()
                }
            }
        }
    }

    private fun diskFile(key: String, extension: String): File =
        File(diskDir, "$key.$extension")

    private fun keyOf(uri: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(uri.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

}
