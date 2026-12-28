package com.babyplayer.app.update

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** 一次「有新版本」的检查结果。 */
data class UpdateInfo(
    val versionName: String,
    val releaseUrl: String,
    val apkUrl: String?,
    val notes: String,
    /** Release 资产附带的 SHA-256（GitHub 的 digest 字段，旧版本可能没有）。 */
    val apkSha256: String? = null,
)

/**
 * 通过 GitHub Releases 检查更新。
 *
 * 只依赖公开 API，不需要登录；拿最新 release 的 tag 和当前安装版本比较，
 * 有更新时返回 [UpdateInfo]，否则返回 null。
 */
object UpdateChecker {

    private const val OWNER = "hukuantao"
    private const val REPO = "babyplayer"
    private const val LATEST_RELEASE = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"
    private const val USER_AGENT = "BabyPlayer-Android"
    private const val TIMEOUT_MS = 8_000

    /** 检查是否有比 [currentVersion] 更新的版本；网络或接口异常时抛 [IOException]。 */
    @Throws(IOException::class)
    fun check(currentVersion: String): UpdateInfo? {
        val connection = (URL(LATEST_RELEASE).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            val code = connection.responseCode
            if (code == 404) return null // 还没有发布任何 release
            if (code != 200) {
                throw IOException(
                    when (code) {
                        403 -> "请求太频繁，请稍后再试"
                        else -> "服务器返回 $code"
                    },
                )
            }
            val raw = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(raw)
            val tag = json.optString("tag_name").trim()
            val remoteVersion = tag.removePrefix("v").removePrefix("V")
            if (remoteVersion.isBlank()) return null
            if (!Version.isNewer(remoteVersion, currentVersion)) return null

            val assets = json.optJSONArray("assets")
            var apkUrl: String? = null
            var apkSha256: String? = null
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url").takeIf { it.isNotBlank() }
                        if (apkUrl != null) {
                            val digest = asset.optString("digest", "")
                                .trim()
                                .removePrefix("sha256:")
                                .lowercase()
                            apkSha256 = digest.takeIf { Regex("^[0-9a-f]{64}$").matches(it) }
                            break
                        }
                    }
                }
            }
            return UpdateInfo(
                versionName = remoteVersion,
                releaseUrl = json.optString("html_url").ifBlank {
                    "https://github.com/$OWNER/$REPO/releases/latest"
                },
                apkUrl = apkUrl,
                notes = json.optString("body").trim(),
                apkSha256 = apkSha256,
            )
        } finally {
            connection.disconnect()
        }
    }
}

/** 版本号比较：只比较数字段，"0.10.0" > "0.9.9"。 */
object Version {

    fun isNewer(candidate: String, current: String): Boolean {
        val a = parse(candidate)
        val b = parse(current)
        val size = maxOf(a.size, b.size)
        for (i in 0 until size) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun parse(version: String): List<Int> =
        version.trim()
            .removePrefix("v")
            .removePrefix("V")
            .split('.', '-', '+', '_')
            .mapNotNull { part ->
                val digits = part.takeWhile { it.isDigit() }
                digits.toIntOrNull()
            }
}
