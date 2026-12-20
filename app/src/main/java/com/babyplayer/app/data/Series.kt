package com.babyplayer.app.data

/**
 * 从文件名猜出「系列名」，把同一部动画的不同集数归到一组。
 *
 * 例：
 *  - Big_Buck_Bunny_01.mp4 / Big_Buck_Bunny_02.mp4 -> Big Buck Bunny
 *  - 小猪佩奇 第3集.mp4 / 小猪佩奇 第4集.mp4        -> 小猪佩奇
 *  - Peppa.Pig.S01E03.mp4 / Peppa.Pig.S01E04.mp4   -> Peppa Pig
 */
object Series {

    private val patterns = listOf(
        // S01E03 / s1e3 以及后面的内容
        Regex("""(?i)[\s_\-.]*s\d{1,2}\s*e\d{1,3}\b.*$"""),
        // 第3集 / 第 12 话 / 第三期（数字形式）
        Regex("""[\s_\-.]*第\s*\d{1,4}\s*[集话期回部].*$"""),
        // EP03 / Episode 3 / Part 2
        Regex("""(?i)[\s_\-.]*(ep|episode|part|vol)\.?\s*\d{1,4}\b.*$"""),
        // 结尾的 (3)
        Regex("""[\s_\-.]*[(（]\s*\d{1,3}\s*[)）]\s*$"""),
        // 结尾用分隔符接的数字：_01 / -2 / . 3 / 空格 04
        Regex("""[\s_\-.·]+\d{1,4}\s*$"""),
        // 结尾直接跟两位以上数字：动画12
        Regex("""\d{2,4}\s*$"""),
    )

    /** 返回用于分组的系列名；猜不出来时返回去掉扩展名的原文件名。 */
    fun seriesName(fileName: String): String {
        val base = fileName.substringBeforeLast('.').ifBlank { fileName }
        var current = base
        // 反复剥离，处理 "动画_第3集_1080P" 这类叠加写法
        var changed = true
        var guard = 0
        while (changed && guard < 4) {
            changed = false
            for (pattern in patterns) {
                val next = current.replace(pattern, "").trim()
                if (next.isNotEmpty() && next != current) {
                    current = next
                    changed = true
                }
            }
            guard++
        }
        val pretty = current
            .replace('_', ' ')
            .replace('.', ' ')
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim('-', '·', ' ')
        return pretty.ifBlank { base }
    }
}
