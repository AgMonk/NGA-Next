package com.nga.next.ui.markdown

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 渲染 GitHub Release 更新说明 Markdown。
 *
 * 标题、列表、代码块、引用、链接等按 Compose 原生文本绘制；链接点击交由 [onOpenUrl]，
 * 宿主未接时默认不挂点击跳转。
 */
@Composable
fun MarkdownContent(
    markdown: String,
    modifier: Modifier = Modifier,
    onOpenUrl: (String) -> Unit = {},
) {
    val blocks = remember(markdown) { parseMarkdown(markdown) }
    MarkdownBlocks(
        blocks = blocks,
        onOpenUrl = onOpenUrl,
        modifier = modifier,
    )
}

@Composable
private fun MarkdownBlocks(
    blocks: List<MdBlock>,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        blocks.forEach { block ->
            when (block) {
                is MdBlock.Heading -> {
                    val typography = MaterialTheme.typography
                    val style = when (block.level) {
                        1 -> typography.titleLarge
                        2 -> typography.titleMedium
                        3 -> typography.titleSmall
                        else -> typography.bodyLarge
                    }
                    MarkdownInlineText(
                        text = block.text,
                        style = style.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        onOpenUrl = onOpenUrl,
                    )
                }

                is MdBlock.Paragraph -> {
                    MarkdownInlineText(
                        text = block.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        onOpenUrl = onOpenUrl,
                    )
                }

                is MdBlock.ListBlock -> MarkdownList(
                    items = block.items,
                    onOpenUrl = onOpenUrl,
                )

                is MdBlock.CodeBlock -> MarkdownCodeBlock(block.code)

                is MdBlock.Quote -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.outlineVariant),
                        )
                        MarkdownBlocks(
                            blocks = block.blocks,
                            onOpenUrl = onOpenUrl,
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 10.dp),
                        )
                    }
                }

                MdBlock.Divider -> HorizontalDivider(
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun MarkdownList(
    items: List<MdListItem>,
    onOpenUrl: (String) -> Unit,
) {
    val counters = remember(items) { IntArray(6) }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        items.forEach { item ->
            val level = item.level.coerceIn(0, counters.lastIndex)
            for (deeper in level + 1 until counters.size) counters[deeper] = 0

            val task = splitTaskItem(item.text)
            val marker: String
            val text: String
            if (task != null) {
                marker = if (task.first) "☑" else "☐"
                text = task.second
            } else {
                text = item.text
                if (item.ordered) {
                    counters[level] += 1
                    marker = "${counters[level]}."
                } else {
                    marker = if (level == 0) "•" else "◦"
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = (level * 14).dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = marker,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(22.dp),
                )
                MarkdownInlineText(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    onOpenUrl = onOpenUrl,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun MarkdownCodeBlock(code: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                shape = RoundedCornerShape(6.dp),
            )
            .padding(vertical = 2.dp),
    ) {
        Text(
            text = code,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurface,
            softWrap = false,
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun MarkdownInlineText(
    text: String,
    style: TextStyle,
    color: Color,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBackground = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    val latestOnOpenUrl = rememberUpdatedState(onOpenUrl)
    val annotated = remember(text, color, linkColor, codeBackground, style.fontSize, style.fontWeight, style.fontStyle) {
        buildMarkdownAnnotatedString(
            text = text,
            baseStyle = SpanStyle(color = color),
            linkColor = linkColor,
            codeBackground = codeBackground,
            onOpenUrl = { url -> latestOnOpenUrl.value(url) },
        )
    }
    Text(
        text = annotated,
        style = style,
        color = color,
        modifier = modifier,
    )
}

private fun buildMarkdownAnnotatedString(
    text: String,
    baseStyle: SpanStyle,
    linkColor: Color,
    codeBackground: Color,
    onOpenUrl: (String) -> Unit,
): AnnotatedString {
    val inlines = parseMarkdownInline(text)
    return buildAnnotatedString {
        appendMarkdownInlines(
            inlines = inlines,
            baseStyle = baseStyle,
            linkColor = linkColor,
            codeBackground = codeBackground,
            onOpenUrl = onOpenUrl,
        )
    }
}

private fun AnnotatedString.Builder.appendMarkdownInlines(
    inlines: List<MdInline>,
    baseStyle: SpanStyle,
    linkColor: Color,
    codeBackground: Color,
    onOpenUrl: (String) -> Unit,
) {
    for (inline in inlines) {
        when (inline) {
            is MdInline.Text -> withStyle(baseStyle) { append(inline.text) }

            MdInline.LineBreak -> append('\n')

            is MdInline.Code -> withStyle(
                baseStyle.merge(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = codeBackground,
                        fontSize = 13.sp,
                    ),
                ),
            ) { append(inline.text) }

            is MdInline.Strong -> withStyle(baseStyle.merge(SpanStyle(fontWeight = FontWeight.Bold))) {
                appendMarkdownInlines(
                    inlines = inline.children,
                    baseStyle = baseStyle.merge(SpanStyle(fontWeight = FontWeight.Bold)),
                    linkColor = linkColor,
                    codeBackground = codeBackground,
                    onOpenUrl = onOpenUrl,
                )
            }

            is MdInline.Emphasis -> withStyle(baseStyle.merge(SpanStyle(fontStyle = FontStyle.Italic))) {
                appendMarkdownInlines(
                    inlines = inline.children,
                    baseStyle = baseStyle.merge(SpanStyle(fontStyle = FontStyle.Italic)),
                    linkColor = linkColor,
                    codeBackground = codeBackground,
                    onOpenUrl = onOpenUrl,
                )
            }

            is MdInline.Strikethrough -> withStyle(
                baseStyle.merge(SpanStyle(textDecoration = TextDecoration.LineThrough)),
            ) {
                appendMarkdownInlines(
                    inlines = inline.children,
                    baseStyle = baseStyle.merge(SpanStyle(textDecoration = TextDecoration.LineThrough)),
                    linkColor = linkColor,
                    codeBackground = codeBackground,
                    onOpenUrl = onOpenUrl,
                )
            }

            is MdInline.Link -> {
                val resolved = resolveMarkdownUrl(inline.url)
                val linkStyle = baseStyle.merge(
                    SpanStyle(
                        color = linkColor,
                        textDecoration = if (resolved != null) TextDecoration.Underline else null,
                    ),
                )
                val start = length
                appendMarkdownInlines(
                    inlines = inline.children,
                    baseStyle = linkStyle,
                    linkColor = linkColor,
                    codeBackground = codeBackground,
                    onOpenUrl = onOpenUrl,
                )
                val end = length
                if (resolved != null && end > start) {
                    addLink(
                        LinkAnnotation.Clickable(
                            tag = "md-link-$start",
                            styles = TextLinkStyles(),
                            linkInteractionListener = { onOpenUrl(resolved) },
                        ),
                        start,
                        end,
                    )
                }
            }

            is MdInline.Image -> {
                val label = inline.alt.trim().ifEmpty { "图片" }
                val resolved = resolveMarkdownUrl(inline.url)
                val linkStyle = baseStyle.merge(
                    SpanStyle(
                        color = linkColor,
                        textDecoration = if (resolved != null) TextDecoration.Underline else null,
                    ),
                )
                val start = length
                withStyle(linkStyle) { append("[图片] $label") }
                val end = length
                if (resolved != null && end > start) {
                    addLink(
                        LinkAnnotation.Clickable(
                            tag = "md-image-$start",
                            styles = TextLinkStyles(),
                            linkInteractionListener = { onOpenUrl(resolved) },
                        ),
                        start,
                        end,
                    )
                }
            }
        }
    }
}

