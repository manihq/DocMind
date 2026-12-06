package com.manihq.docmind.designsystem.component

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.manihq.docmind.designsystem.theme.CodeTextStyle

/** Block-level markdown elements supported by [MarkdownText]. */
sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class Bullet(val text: String, val ordinal: String?) : MarkdownBlock
    data class Code(val code: String) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
}

/**
 * A small, dependency-free markdown parser for AI answers: headings, paragraphs, bullet and numbered lists,
 * fenced code blocks, block quotes, and inline **bold**, *italic*, `code` and [n] citation markers.
 * It tolerates incomplete input, which matters while an answer is still streaming.
 */
object MarkdownParser {
    private val ordered = Regex("^(\\d+)[.)]\\s+(.*)")

    fun parse(markdown: String): List<MarkdownBlock> {
        val blocks = mutableListOf<MarkdownBlock>()
        val paragraph = StringBuilder()
        fun flush() {
            if (paragraph.isNotBlank()) blocks += MarkdownBlock.Paragraph(paragraph.toString().trim())
            paragraph.clear()
        }
        val lines = markdown.replace("\r\n", "\n").split('\n')
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            when {
                trimmed.startsWith("```") -> {
                    flush()
                    val code = StringBuilder()
                    i++
                    while (i < lines.size && !lines[i].trim().startsWith("```")) {
                        code.appendLine(lines[i]); i++
                    }
                    blocks += MarkdownBlock.Code(code.toString().trimEnd())
                }
                trimmed.isEmpty() -> flush()
                trimmed.startsWith("#") -> {
                    flush()
                    val level = trimmed.takeWhile { it == '#' }.length.coerceIn(1, 6)
                    blocks += MarkdownBlock.Heading(level, trimmed.drop(level).trim())
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> {
                    flush(); blocks += MarkdownBlock.Bullet(trimmed.drop(2).trim(), null)
                }
                ordered.matches(trimmed) -> {
                    flush()
                    val match = ordered.find(trimmed)!!
                    blocks += MarkdownBlock.Bullet(match.groupValues[2], match.groupValues[1])
                }
                trimmed.startsWith(">") -> { flush(); blocks += MarkdownBlock.Quote(trimmed.drop(1).trim()) }
                else -> { if (paragraph.isNotEmpty()) paragraph.append(' '); paragraph.append(trimmed) }
            }
            i++
        }
        flush()
        return blocks
    }

    /** Inline styles. Unclosed markers are rendered literally so partial (streaming) text never breaks. */
    fun inline(text: String, codeBackground: Color, citationColor: Color): AnnotatedString = buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                text.startsWith("**", i) && text.indexOf("**", i + 2) > i + 2 -> {
                    val end = text.indexOf("**", i + 2)
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(text.substring(i + 2, end)) }
                    i = end + 2
                }
                c == '`' && text.indexOf('`', i + 1) > i + 1 -> {
                    val end = text.indexOf('`', i + 1)
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground)) { append(text.substring(i + 1, end)) }
                    i = end + 1
                }
                (c == '*' || c == '_') && text.indexOf(c, i + 1) > i + 1 && text.getOrNull(i + 1)?.isWhitespace() == false -> {
                    val end = text.indexOf(c, i + 1)
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(text.substring(i + 1, end)) }
                    i = end + 1
                }
                c == '[' && Regex("^\\[(\\d{1,2})]").find(text.substring(i)) != null -> {
                    val match = Regex("^\\[(\\d{1,2})]").find(text.substring(i))!!
                    withStyle(SpanStyle(color = citationColor, fontWeight = FontWeight.SemiBold)) { append(match.value) }
                    i += match.value.length
                }
                else -> { append(c); i++ }
            }
        }
    }
}

@Composable
fun MarkdownText(markdown: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    val blocks = remember(markdown) { MarkdownParser.parse(markdown) }
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val citation = MaterialTheme.colorScheme.secondary
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Heading -> Text(
                    MarkdownParser.inline(block.text, codeBg, citation),
                    style = if (block.level <= 2) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                    color = color,
                )
                is MarkdownBlock.Paragraph -> Text(MarkdownParser.inline(block.text, codeBg, citation), style = MaterialTheme.typography.bodyLarge, color = color)
                is MarkdownBlock.Bullet -> Row {
                    Text(block.ordinal?.let { "$it." } ?: "•", style = MaterialTheme.typography.bodyLarge, color = color, modifier = Modifier.width(22.dp))
                    Text(MarkdownParser.inline(block.text, codeBg, citation), style = MaterialTheme.typography.bodyLarge, color = color)
                }
                is MarkdownBlock.Quote -> Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
                    Text(MarkdownParser.inline(block.text, codeBg, citation), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(10.dp))
                }
                is MarkdownBlock.Code -> Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                    Text(block.code, style = CodeTextStyle, modifier = Modifier.horizontalScroll(rememberScrollState()).padding(12.dp))
                }
            }
        }
    }
}
