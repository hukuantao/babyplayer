package com.babyplayer.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Markdown 解析后的块级元素。 */
internal sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class ListItem(val marker: String, val text: String, val indent: Int) : MarkdownBlock
    data class Code(val text: String) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
    data object Rule : MarkdownBlock
}

private const val TAG_URL = "URL"
private val CodeBg = Color(0xFFF2EEE6)
private val LinkColor = Color(0xFF1E88E5)

/**
 * 把 GitHub Release 等处的 Markdown 文本渲染成原生 Compose 内容：
 * 支持标题、段落、有序/无序/任务列表、行内代码、代码块、引用、分隔线、粗体、斜体、删除线和链接。
 */
@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    color: Color = Color(0xFF4E342E),
    fontSize: TextUnit = 13.sp,
) {
    val blocks = remember(markdown) { parseMarkdown(markdown) }
    val uriHandler = LocalUriHandler.current
    val openUrl: (String) -> Unit = { url -> runCatching { uriHandler.openUri(url) } }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Heading -> {
                    val size = when (block.level) {
                        1 -> (fontSize.value + 5f).sp
                        2 -> (fontSize.value + 3f).sp
                        3 -> (fontSize.value + 1f).sp
                        else -> fontSize
                    }
                    MarkdownInline(
                        text = block.text,
                        color = color,
                        fontSize = size,
                        fontWeight = FontWeight.Bold,
                        onOpenUrl = openUrl,
                    )
                }

                is MarkdownBlock.Paragraph -> MarkdownInline(
                    text = block.text,
                    color = color,
                    fontSize = fontSize,
                    onOpenUrl = openUrl,
                )

                is MarkdownBlock.ListItem -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = (block.indent.coerceAtMost(4) * 12).dp),
                ) {
                    Text(
                        text = block.marker,
                        color = color,
                        fontSize = fontSize,
                        lineHeight = fontSize * 1.5f,
                        modifier = Modifier.width(if (block.marker == "•" || block.marker == "☐" || block.marker == "☑") 16.dp else 26.dp),
                    )
                    MarkdownInline(
                        text = block.text,
                        color = color,
                        fontSize = fontSize,
                        modifier = Modifier.weight(1f),
                        onOpenUrl = openUrl,
                    )
                }

                is MarkdownBlock.Code -> Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = CodeBg,
                ) {
                    Text(
                        text = block.text,
                        color = Color(0xFF3E2723),
                        fontFamily = FontFamily.Monospace,
                        fontSize = (fontSize.value - 1).coerceAtLeast(10f).sp,
                        lineHeight = ((fontSize.value - 1).coerceAtLeast(10f) * 1.45f).sp,
                        modifier = Modifier.padding(10.dp),
                    )
                }

                is MarkdownBlock.Quote -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .background(Color(0xFFE0B48E), RoundedCornerShape(2.dp)),
                    )
                    Spacer(Modifier.width(8.dp))
                    MarkdownInline(
                        text = block.text,
                        color = color,
                        fontSize = fontSize,
                        modifier = Modifier.weight(1f),
                        onOpenUrl = openUrl,
                    )
                }

                MarkdownBlock.Rule -> HorizontalDivider(
                    color = Color(0xFFEADFD2),
                    thickness = 1.dp,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun MarkdownInline(
    text: String,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    fontStyle: FontStyle? = null,
    onOpenUrl: (String) -> Unit,
) {
    val annotated = remember(text, color) { buildMarkdownInline(text, color) }
    ClickableText(
        text = annotated,
        style = TextStyle(
            color = color,
            fontSize = fontSize,
            lineHeight = fontSize * 1.5f,
            fontWeight = fontWeight,
            fontStyle = fontStyle,
        ),
        modifier = modifier,
        onClick = { offset ->
            annotated
                .getStringAnnotations(TAG_URL, offset, offset)
                .firstOrNull()
                ?.let { onOpenUrl(it.item) }
        },
    )
}

/** 解析行内 Markdown，输出带样式和链接注解的 AnnotatedString。 */
internal fun buildMarkdownInline(text: String, color: Color): AnnotatedString =
    buildAnnotatedString { appendMarkdownInline(text, color) }

private fun AnnotatedString.Builder.appendMarkdownInline(
    text: String,
    color: Color,
    bold: Boolean = false,
    italic: Boolean = false,
    strike: Boolean = false,
) {
    var i = 0
    while (i < text.length) {
        val c = text[i]
        when {
            c == '`' -> {
                var ticks = 1
                while (i + ticks < text.length && text[i + ticks] == '`') ticks++
                val fence = "`".repeat(ticks)
                val close = text.indexOf(fence, i + ticks)
                if (close > i) {
                    val code = text.substring(i + ticks, close).trim()
                    pushStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = CodeBg,
                            color = Color(0xFF3E2723),
                            fontWeight = FontWeight.Medium,
                        ),
                    )
                    append(code)
                    pop()
                    i = close + ticks
                } else {
                    append(c)
                    i++
                }
            }

            c == '*' || c == '_' -> {
                val double = i + 1 < text.length && text[i + 1] == c
                if (double) {
                    val token = "$c$c"
                    val close = findClosingToken(text, token, i + 2)
                    if (close >= 0) {
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                        appendMarkdownInline(text.substring(i + 2, close), color, bold = true, italic = italic, strike = strike)
                        pop()
                        i = close + 2
                    } else {
                        append(c)
                        i++
                    }
                } else {
                    val token = c.toString()
                    val close = findClosingToken(text, token, i + 1)
                    if (close > i + 1) {
                        pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                        appendMarkdownInline(text.substring(i + 1, close), color, bold = bold, italic = true, strike = strike)
                        pop()
                        i = close + 1
                    } else {
                        append(c)
                        i++
                    }
                }
            }

            c == '~' && i + 1 < text.length && text[i + 1] == '~' -> {
                val close = text.indexOf("~~", i + 2)
                if (close > i) {
                    pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
                    appendMarkdownInline(text.substring(i + 2, close), color, bold = bold, italic = italic, strike = true)
                    pop()
                    i = close + 2
                } else {
                    append(c)
                    i++
                }
            }

            c == '[' -> {
                val labelEnd = text.indexOf(']', i + 1)
                if (labelEnd > i && labelEnd + 1 < text.length && text[labelEnd + 1] == '(') {
                    val urlEnd = text.indexOf(')', labelEnd + 2)
                    if (urlEnd > labelEnd + 1) {
                        val label = text.substring(i + 1, labelEnd)
                        val url = text.substring(labelEnd + 2, urlEnd).trim().substringBefore(' ')
                        if (url.isNotBlank()) {
                            pushStringAnnotation(TAG_URL, url)
                            pushStyle(
                                SpanStyle(
                                    color = LinkColor,
                                    textDecoration = TextDecoration.Underline,
                                ),
                            )
                            appendMarkdownInline(label, color, bold = bold, italic = italic, strike = strike)
                            pop()
                            pop()
                            i = urlEnd + 1
                        } else {
                            append(c)
                            i++
                        }
                    } else {
                        append(c)
                        i++
                    }
                } else {
                    append(c)
                    i++
                }
            }

            else -> {
                append(c)
                i++
            }
        }
    }
}

/** 找强调标记的闭合位置；找不到返回 -1。 */
private fun findClosingToken(text: String, token: String, from: Int): Int {
    if (token.length == 1) {
        var search = from
        while (true) {
            val idx = text.indexOf(token, search)
            if (idx < 0) return -1
            // 忽略双写的一部分（例如 ** 里的单个 *）
            val prevSame = idx > 0 && text[idx - 1] == token[0]
            val nextSame = idx + 1 < text.length && text[idx + 1] == token[0]
            if (!prevSame && !nextSame) return idx
            search = idx + 1
        }
    }
    val idx = text.indexOf(token, from)
    return if (idx >= 0) idx else -1
}

/** 解析块级 Markdown。 */
internal fun parseMarkdown(markdown: String): List<MarkdownBlock> {
    val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val blocks = mutableListOf<MarkdownBlock>()
    val paragraph = StringBuilder()
    val code = StringBuilder()
    var inCode = false
    var fence = "```"

    fun flushParagraph() {
        if (paragraph.isNotBlank()) {
            blocks.add(MarkdownBlock.Paragraph(paragraph.toString().trim()))
            paragraph.setLength(0)
        }
    }

    var i = 0
    while (i < lines.size) {
        val raw = lines[i].trimEnd()
        if (inCode) {
            if (raw.trim().startsWith(fence)) {
                blocks.add(MarkdownBlock.Code(code.toString().trimEnd('\n')))
                code.setLength(0)
                inCode = false
            } else {
                code.append(raw).append('\n')
            }
            i++
            continue
        }

        val trimmed = raw.trim()
        when {
            trimmed.isEmpty() -> {
                flushParagraph()
                i++
            }

            trimmed.startsWith("```") -> {
                flushParagraph()
                inCode = true
                fence = trimmed.takeWhile { it == '`' }.ifEmpty { "```" }
                i++
            }

            else -> {
                val heading = Regex("^(#{1,6})\\s+(.*?)\\s*#*$").matchEntire(trimmed)
                if (heading != null) {
                    flushParagraph()
                    blocks.add(MarkdownBlock.Heading(heading.groupValues[1].length, heading.groupValues[2]))
                    i++
                    continue
                }
                if (Regex("^([-*_])(\\s*\\1){2,}\\s*$").matches(trimmed)) {
                    flushParagraph()
                    blocks.add(MarkdownBlock.Rule)
                    i++
                    continue
                }
                if (trimmed.startsWith(">")) {
                    flushParagraph()
                    val quoted = trimmed.removePrefix(">").trimStart()
                    if (quoted.isNotEmpty()) blocks.add(MarkdownBlock.Quote(quoted))
                    i++
                    continue
                }
                val listMatch = Regex("^(\\s*)([-*+]|\\d+[.)])\\s+(.*)$").matchEntire(raw)
                if (listMatch != null) {
                    flushParagraph()
                    val indent = listMatch.groupValues[1].length / 2
                    val markerRaw = listMatch.groupValues[2]
                    var content = listMatch.groupValues[3]
                    val marker = if (markerRaw.first().isDigit()) {
                        markerRaw
                    } else {
                        val task = Regex("^\\[([ xX])]\\s+(.*)$").matchEntire(content)
                        if (task != null) {
                            content = task.groupValues[2]
                            if (task.groupValues[1].equals("x", true)) "☑" else "☐"
                        } else {
                            "•"
                        }
                    }
                    blocks.add(MarkdownBlock.ListItem(marker, content, indent))
                    i++
                    continue
                }
                // 列表项的续行（缩进且上一块是列表项）
                val last = blocks.lastOrNull()
                if (last is MarkdownBlock.ListItem && (raw.startsWith(" ") || raw.startsWith("\t"))) {
                    blocks[blocks.lastIndex] = last.copy(text = last.text + " " + trimmed)
                    i++
                    continue
                }
                if (paragraph.isNotEmpty()) paragraph.append('\n')
                paragraph.append(trimmed)
                i++
            }
        }
    }
    if (inCode) blocks.add(MarkdownBlock.Code(code.toString().trimEnd('\n')))
    flushParagraph()
    return blocks
}
