package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.delay

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String, val isClosed: Boolean) : MarkdownBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MarkdownBlock
    data class BlockQuote(val text: String) : MarkdownBlock
    data class ListItem(val marker: String, val text: String, val indentLevel: Int) : MarkdownBlock
    data object Divider : MarkdownBlock
}

@Composable
fun MarkdownFormattedText(
    markdown: String,
    appendCursor: String = "",
    baseStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    textColor: Color = MaterialTheme.colorScheme.onBackground,
    modifier: Modifier = Modifier
) {
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }
    val colorScheme = MaterialTheme.colorScheme

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        blocks.forEachIndexed { index, block ->
            val isLast = index == blocks.lastIndex
            val cursorSuffix = if (isLast) appendCursor else ""

            when (block) {
                is MarkdownBlock.Heading -> {
                    val headingStyle = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        2 -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        else -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    }
                    val renderedHeading = remember(block.text, cursorSuffix, colorScheme) {
                        buildInlineMarkdown(
                            text = block.text + cursorSuffix,
                            colorScheme = colorScheme
                        )
                    }
                    Text(
                        text = renderedHeading,
                        style = headingStyle,
                        color = textColor,
                        modifier = Modifier.padding(top = if (index == 0) 0.dp else 4.dp)
                    )
                }

                is MarkdownBlock.Paragraph -> {
                    val renderedParagraph = remember(block.text, cursorSuffix, colorScheme) {
                        buildInlineMarkdown(
                            text = block.text + cursorSuffix,
                            colorScheme = colorScheme
                        )
                    }
                    Text(
                        text = renderedParagraph,
                        style = baseStyle,
                        color = textColor
                    )
                }

                is MarkdownBlock.CodeBlock -> {
                    MarkdownCodeCard(
                        language = block.language,
                        code = block.code + cursorSuffix
                    )
                }

                is MarkdownBlock.Table -> {
                    MarkdownTableCard(
                        headers = block.headers,
                        rows = block.rows
                    )
                    if (cursorSuffix.isNotEmpty()) {
                        Text(
                            text = cursorSuffix.trimStart(),
                            style = baseStyle,
                            color = textColor
                        )
                    }
                }

                is MarkdownBlock.BlockQuote -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .clip(RoundedCornerShape(topEnd = 10.dp, bottomEnd = 10.dp))
                            .background(colorScheme.surfaceContainerLow)
                            .padding(end = 10.dp, top = 8.dp, bottom = 8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(colorScheme.primary.copy(alpha = 0.75f))
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        val renderedQuote = remember(block.text, cursorSuffix, colorScheme) {
                            buildInlineMarkdown(
                                text = block.text + cursorSuffix,
                                colorScheme = colorScheme
                            )
                        }
                        Text(
                            text = renderedQuote,
                            style = baseStyle.copy(fontStyle = FontStyle.Italic),
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                }

                is MarkdownBlock.ListItem -> {
                    val startPad = (block.indentLevel.coerceIn(0, 3) * 14).dp
                    val renderedItem = remember(block.text, cursorSuffix, colorScheme) {
                        buildInlineMarkdown(
                            text = block.text + cursorSuffix,
                            colorScheme = colorScheme
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = startPad),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = block.marker,
                            style = baseStyle.copy(fontWeight = FontWeight.SemiBold),
                            color = colorScheme.primary,
                            modifier = Modifier.widthIn(min = 20.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = renderedItem,
                            style = baseStyle,
                            color = textColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                MarkdownBlock.Divider -> {
                    HorizontalDivider(
                        color = colorScheme.outlineVariant,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MarkdownCodeCard(
    language: String,
    code: String
) {
    val clipboardManager = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1500L)
            copied = false
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.75f))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = language.ifBlank { "código" },
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            clipboardManager.setText(AnnotatedString(code))
                            copied = true
                        }
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Filled.Check else NucleoIcons.ContentCopy,
                        contentDescription = "Copiar código",
                        tint = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (copied) "Copiado" else "Copiar",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            SelectionContainer {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp)
                ) {
                    Text(
                        text = code,
                        style = TextStyle(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun MarkdownTableCard(
    headers: List<String>,
    rows: List<List<String>>
) {
    val colorScheme = MaterialTheme.colorScheme
    val columnCount = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
    val columnWidths = remember(headers, rows, columnCount) {
        List(columnCount) { col ->
            val headerLen = headers.getOrNull(col)?.length ?: 0
            val maxRowLen = rows.maxOfOrNull { it.getOrNull(col)?.length ?: 0 } ?: 0
            val maxChars = maxOf(headerLen, maxRowLen)
            (maxChars * 8.5f + 28f).dp.coerceIn(96.dp, 230.dp)
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .background(colorScheme.surfaceContainerHighest)
                ) {
                    for (col in 0 until columnCount) {
                        val cellText = headers.getOrNull(col).orEmpty()
                        val renderedHeader = remember(cellText, colorScheme) {
                            buildInlineMarkdown(cellText, colorScheme)
                        }
                        Box(
                            modifier = Modifier
                                .width(columnWidths[col])
                                .fillMaxHeight()
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = renderedHeader,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = colorScheme.onSurface
                            )
                        }
                    }
                }

                rows.forEachIndexed { rowIndex, row ->
                    HorizontalDivider(color = colorScheme.outlineVariant)
                    val rowBg = if (rowIndex % 2 == 1) {
                        colorScheme.surfaceContainerLow
                    } else {
                        Color.Transparent
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .background(rowBg)
                    ) {
                        for (col in 0 until columnCount) {
                            val cellText = row.getOrNull(col).orEmpty()
                            val renderedCell = remember(cellText, colorScheme) {
                                buildInlineMarkdown(cellText, colorScheme)
                            }
                            Box(
                                modifier = Modifier
                                    .width(columnWidths[col])
                                    .fillMaxHeight()
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = renderedCell,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private val ORDERED_LIST_REGEX = Regex("^(\\s*)(\\d+)\\.\\s+(.*)$")
private val UNORDERED_LIST_REGEX = Regex("^(\\s*)[-*•+]\\s+(.*)$")
private val HEADING_REGEX = Regex("^(#{1,4})\\s+(.*)$")
private val DIVIDER_REGEX = Regex("^\\s*([-*_])\\1{2,}\\s*$")
private val TABLE_SEP_REGEX = Regex("^\\s*\\|?(\\s*:?-{2,}:?\\s*\\|)+\\s*:?-{2,}:?\\s*\\|?\\s*$")

fun parseMarkdownBlocks(input: String): List<MarkdownBlock> {
    if (input.isEmpty()) return emptyList()
    val lines = input.replace("\r\n", "\n").split('\n')
    val blocks = mutableListOf<MarkdownBlock>()
    val paragraphBuffer = mutableListOf<String>()

    fun flushParagraph() {
        if (paragraphBuffer.isNotEmpty()) {
            blocks += MarkdownBlock.Paragraph(paragraphBuffer.joinToString("\n"))
            paragraphBuffer.clear()
        }
    }

    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()

        // 1. Fenced code block ```lang
        if (trimmed.startsWith("```")) {
            flushParagraph()
            val lang = trimmed.removePrefix("```").trim()
            val codeLines = mutableListOf<String>()
            var closed = false
            i++
            while (i < lines.size) {
                if (lines[i].trim().startsWith("```")) {
                    closed = true
                    break
                }
                codeLines += lines[i]
                i++
            }
            blocks += MarkdownBlock.CodeBlock(
                language = lang,
                code = codeLines.joinToString("\n"),
                isClosed = closed
            )
            i++
            continue
        }

        // 2. Blank line
        if (trimmed.isEmpty()) {
            flushParagraph()
            i++
            continue
        }

        // 3. Markdown Table (header row + separator row)
        if (line.contains('|') && i + 1 < lines.size && TABLE_SEP_REGEX.matches(lines[i + 1])) {
            flushParagraph()
            val headers = splitTableRow(line)
            val rows = mutableListOf<List<String>>()
            i += 2
            while (i < lines.size) {
                val r = lines[i]
                if (r.isBlank() || !r.contains('|')) break
                rows += splitTableRow(r)
                i++
            }
            blocks += MarkdownBlock.Table(headers = headers, rows = rows)
            continue
        }

        // 4. Horizontal Divider
        if (DIVIDER_REGEX.matches(trimmed)) {
            flushParagraph()
            blocks += MarkdownBlock.Divider
            i++
            continue
        }

        // 5. Heading # .. ####
        HEADING_REGEX.matchEntire(trimmed)?.let { match ->
            flushParagraph()
            blocks += MarkdownBlock.Heading(
                level = match.groupValues[1].length,
                text = match.groupValues[2].trim()
            )
            i++
            continue
        }

        // 6. Blockquote >
        if (trimmed.startsWith(">")) {
            flushParagraph()
            val quoteLines = mutableListOf<String>()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                quoteLines += lines[i].trim().removePrefix(">").trimStart()
                i++
            }
            blocks += MarkdownBlock.BlockQuote(quoteLines.joinToString("\n"))
            continue
        }

        // 7. Ordered List
        ORDERED_LIST_REGEX.matchEntire(line)?.let { match ->
            flushParagraph()
            val indent = match.groupValues[1].length / 2
            val num = match.groupValues[2]
            val body = match.groupValues[3].trim()
            blocks += MarkdownBlock.ListItem(
                marker = "$num.",
                text = body,
                indentLevel = indent
            )
            i++
            continue
        }

        // 8. Unordered List
        UNORDERED_LIST_REGEX.matchEntire(line)?.let { match ->
            flushParagraph()
            val indent = match.groupValues[1].length / 2
            val body = match.groupValues[2].trim()
            blocks += MarkdownBlock.ListItem(
                marker = "•",
                text = body,
                indentLevel = indent
            )
            i++
            continue
        }

        paragraphBuffer += line
        i++
    }

    flushParagraph()
    return blocks
}

private fun splitTableRow(line: String): List<String> {
    val trimmed = line.trim().removePrefix("|").removeSuffix("|")
    return trimmed.split('|').map { it.trim() }
}

private fun buildInlineMarkdown(
    text: String,
    colorScheme: androidx.compose.material3.ColorScheme
): AnnotatedString = buildAnnotatedString {
    var i = 0
    val n = text.length

    while (i < n) {
        // Inline code: `code`
        if (text[i] == '`') {
            val end = text.indexOf('`', i + 1)
            if (end > i + 1) {
                val codeSpan = text.substring(i + 1, end)
                pushStyle(
                    SpanStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 13.sp,
                        background = colorScheme.surfaceContainerHighest,
                        color = colorScheme.primary
                    )
                )
                append(" $codeSpan ")
                pop()
                i = end + 1
                continue
            }
        }

        // Highlight / Grifo: ==texto==
        if (i + 1 < n && text[i] == '=' && text[i + 1] == '=') {
            val end = text.indexOf("==", i + 2)
            if (end > i + 2) {
                val inner = text.substring(i + 2, end)
                pushStyle(
                    SpanStyle(
                        background = colorScheme.primaryContainer,
                        color = colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.Medium
                    )
                )
                append(inner)
                pop()
                i = end + 2
                continue
            }
        }

        // Bold+Italic: ***texto***
        if (i + 2 < n && text.startsWith("***", i)) {
            val end = text.indexOf("***", i + 3)
            if (end > i + 3) {
                pushStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic))
                append(buildInlineMarkdown(text.substring(i + 3, end), colorScheme))
                pop()
                i = end + 3
                continue
            }
        }

        // Bold: **texto** ou __texto__
        if (i + 1 < n && (text.startsWith("**", i) || text.startsWith("__", i))) {
            val delim = text.substring(i, i + 2)
            val end = text.indexOf(delim, i + 2)
            if (end > i + 2) {
                pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                append(buildInlineMarkdown(text.substring(i + 2, end), colorScheme))
                pop()
                i = end + 2
                continue
            }
        }

        // Strikethrough: ~~texto~~
        if (i + 1 < n && text.startsWith("~~", i)) {
            val end = text.indexOf("~~", i + 2)
            if (end > i + 2) {
                pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = colorScheme.onSurfaceVariant))
                append(buildInlineMarkdown(text.substring(i + 2, end), colorScheme))
                pop()
                i = end + 2
                continue
            }
        }

        // Italic: *texto*
        if (text[i] == '*' && !(i + 1 < n && text[i + 1] == '*')) {
            val end = text.indexOf('*', i + 1)
            if (end > i + 1 && !text.substring(i + 1, end).contains('\n')) {
                pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                append(buildInlineMarkdown(text.substring(i + 1, end), colorScheme))
                pop()
                i = end + 1
                continue
            }
        }

        // Link: [label](url)
        if (text[i] == '[') {
            val closeBracket = text.indexOf(']', i + 1)
            if (closeBracket > i + 1 && closeBracket + 1 < n && text[closeBracket + 1] == '(') {
                val closeParen = text.indexOf(')', closeBracket + 2)
                if (closeParen > closeBracket + 2) {
                    val label = text.substring(i + 1, closeBracket)
                    pushStyle(
                        SpanStyle(
                            color = colorScheme.primary,
                            textDecoration = TextDecoration.Underline,
                            fontWeight = FontWeight.Medium
                        )
                    )
                    append(label)
                    pop()
                    i = closeParen + 1
                    continue
                }
            }
        }

        append(text[i])
        i++
    }
}
