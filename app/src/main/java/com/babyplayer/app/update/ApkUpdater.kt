package com.babyplayer.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 应用内更新下载与安装：
 * 1. 把 Release 里的 APK 下载到 cache/updates/
 * 2. 通过 FileProvider 交给系统安装器覆盖安装
 */
object ApkUpdater {

    const val APK_MIME = "application/vnd.android.package-archive"
    private const val DIR = "updates"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000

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

    /**
     * 下载 APK，[onProgress] 回调 0~100 的进度。
     * 下载失败抛 [IOException]，不会留下半截文件。
     */
    @Throws(IOException::class)
    fun download(context: Context, url: String, version: String, onProgress: (Int) -> Unit): File {
        val target = targetFile(context, version)
        val temp = File(target.parentFile, target.name + ".part")
        if (temp.exists()) temp.delete()

        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "BabyPlayer-Android")
        }
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                throw IOException("下载失败：服务器返回 $code")
            }
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var lastPercent = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        if (total > 0L) {
                            val percent = ((done * 100) / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent)
                            }
                        }
                    }
                }
            }
            if (temp.length() <= 0L) throw IOException("下载的安装包为空")
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) throw IOException("保存安装包失败")
            onProgress(100)
            return target
        } finally {
            connection.disconnect()
            if (temp.exists()) temp.delete()
        }
    }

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
