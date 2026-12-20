package com.babyplayer.app.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

object FolderScanner {

    /**
     * 能识别的视频后缀。除了 mp4/mkv 这些常见格式，也放开了 m2ts/mts/ogv/rmvb/vob 等，
     * 能不能解码由设备解码器决定（HEVC/H.265 需要设备支持硬解或软解）。
     */
    private val videoExtensions = setOf(
        "mp4", "m4v", "mkv", "webm", "mov", "ts", "m2ts", "mts", "3gp", "3g2",
        "avi", "flv", "wmv", "asf", "mpg", "mpeg", "vob", "ogv", "rmvb", "rm", "divx",
    )

    /** 外挂字幕后缀（media3 原生支持 srt/vtt/ssa/ass/ttml）。 */
    private val subtitleExtensions = setOf("srt", "vtt", "ass", "ssa", "ttml", "dfxp", "sub", "smi")

    private class Entry(
        val uri: Uri,
        val name: String,
        val size: Long,
        val lastModified: Long,
        val parentId: String,
    )

    private fun baseName(name: String): String = name.substringBeforeLast('.', name).lowercase()

    suspend fun scan(context: Context, treeUri: Uri): List<VideoItem> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val videos = ArrayList<Entry>()
        val subtitles = ArrayList<Entry>()
        val pending = ArrayDeque<String>()
        pending.add(DocumentsContract.getTreeDocumentId(treeUri))

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )

        while (pending.isNotEmpty()) {
            val parentId = pending.removeFirst()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            try {
                resolver.query(children, projection, null, null, null)?.use { cursor ->
                    val idColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
                    val modifiedColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                    while (cursor.moveToNext()) {
                        val id = cursor.getString(idColumn) ?: continue
                        val name = cursor.getString(nameColumn) ?: continue
                        val mime = cursor.getString(mimeColumn).orEmpty()

                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            pending.add(id)
                            continue
                        }

                        val size = if (cursor.isNull(sizeColumn)) 0L else cursor.getLong(sizeColumn)
                        if (size <= 0L) continue

                        val extension = name.substringAfterLast('.', "").lowercase()
                        val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
                        val modified = if (cursor.isNull(modifiedColumn)) 0L else cursor.getLong(modifiedColumn)

                        when {
                            mime.startsWith("video/") || extension in videoExtensions -> {
                                videos.add(Entry(uri, name, size, modified, parentId))
                            }

                            mime.startsWith("text/") || extension in subtitleExtensions -> {
                                if (extension in subtitleExtensions) {
                                    subtitles.add(Entry(uri, name, size, modified, parentId))
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Skip folders the provider refuses to list.
            }
        }

        // 同目录、同名（不含后缀）的字幕优先；找不到再退一步按全库同名匹配
        val subtitleByFolderAndBase = HashMap<String, Uri>()
        val subtitleByBase = HashMap<String, Uri>()
        subtitles.forEach { sub ->
            val base = baseName(sub.name)
            subtitleByFolderAndBase.putIfAbsent("${sub.parentId}|$base", sub.uri)
            subtitleByBase.putIfAbsent(base, sub.uri)
        }

        val result = videos.map { entry ->
            val base = baseName(entry.name)
            VideoItem(
                uri = entry.uri,
                name = entry.name,
                size = entry.size,
                lastModified = entry.lastModified,
                subtitleUri = subtitleByFolderAndBase["${entry.parentId}|$base"]
                    ?: subtitleByBase[base],
            )
        }.toMutableList()

        result.sortWith(compareBy(NaturalOrder) { it.name })
        result
    }

    // ---- 扫描结果磁盘缓存：启动时先显示上次结果，后台再刷新 ----

    private fun cacheDir(context: Context): File =
        File(context.cacheDir, "scan_cache").apply { mkdirs() }

    private fun cacheFile(context: Context, treeUri: Uri): File {
        val key = MessageDigest.getInstance("MD5")
            .digest(treeUri.toString().toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(cacheDir(context), "$key.json")
    }

    suspend fun saveCache(context: Context, treeUri: Uri, videos: List<VideoItem>) =
        withContext(Dispatchers.IO) {
            runCatching {
                val arr = JSONArray()
                videos.forEach { v ->
                    arr.put(
                        JSONObject()
                            .put("uri", v.uri.toString())
                            .put("name", v.name)
                            .put("size", v.size)
                            .put("lastModified", v.lastModified)
                            .put("folderName", v.folderName)
                            .put("subtitleUri", v.subtitleUri?.toString().orEmpty()),
                    )
                }
                val file = cacheFile(context, treeUri)
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(arr.toString())
                if (!tmp.renameTo(file)) {
                    file.writeText(arr.toString())
                    tmp.delete()
                }
            }
        }

    suspend fun loadCache(context: Context, treeUri: Uri): List<VideoItem>? =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = cacheFile(context, treeUri)
                if (!file.exists()) return@runCatching null
                val arr = JSONArray(file.readText())
                (0 until arr.length()).mapNotNull { i ->
                    val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                    val uri = obj.optString("uri").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    VideoItem(
                        uri = Uri.parse(uri),
                        name = obj.optString("name"),
                        size = obj.optLong("size"),
                        lastModified = obj.optLong("lastModified"),
                        folderName = obj.optString("folderName"),
                        subtitleUri = obj.optString("subtitleUri")
                            .takeIf { it.isNotBlank() }
                            ?.let { Uri.parse(it) },
                    )
                }
            }.getOrNull()
        }

    fun clearCache(context: Context, treeUri: Uri) {
        runCatching { cacheFile(context, treeUri).delete() }
    }
}
