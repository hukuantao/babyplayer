package com.babyplayer.desktop

import java.io.File

/** 电脑版支持的视频扩展名。实际能否解码取决于系统 / JavaFX 内置解码器（推荐 mp4 H.264+AAC）。 */
val SUPPORTED_EXTENSIONS = setOf(
    "mp4", "m4v", "mov", "mkv", "webm", "avi", "flv", "ts", "wmv", "mpg", "mpeg", "3gp",
)

fun isSupportedVideo(file: File): Boolean =
    file.isFile && file.extension.lowercase() in SUPPORTED_EXTENSIONS

/** 读取文件夹顶层的视频文件，按自然顺序（第2集排在第10集前面）排序。 */
fun loadVideosFromFolder(dir: File): List<File> {
    if (!dir.isDirectory) return emptyList()
    return dir.listFiles { f -> isSupportedVideo(f) }
        ?.sortedWith(NaturalFileComparator)
        .orEmpty()
}

/** 名字里带数字时按数字大小比较，否则忽略大小写比较。 */
object NaturalFileComparator : Comparator<File> {
    override fun compare(a: File, b: File): Int = naturalCompare(a.name, b.name)

    fun naturalCompare(a: String, b: String): Int {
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
                val numA = a.substring(i, endA).trimStart('0')
                val numB = b.substring(j, endB).trimStart('0')
                val byLength = numA.length - numB.length
                if (byLength != 0) return byLength
                val byValue = numA.compareTo(numB)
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
