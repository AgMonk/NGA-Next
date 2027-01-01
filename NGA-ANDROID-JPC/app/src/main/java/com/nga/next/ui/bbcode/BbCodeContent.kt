package com.nga.next.ui.bbcode

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nga.bbscode.BbsCodeAlbum
import com.nga.bbscode.BbsCodeCrypt
import com.nga.bbscode.BbsCodeDice
import com.nga.bbscode.CssColors
import com.nga.bbscode.BbsCodeMedia
import com.nga.bbscode.BbsMediaKind
import com.nga.bbscode.BbsNode
import com.nga.bbscode.NewlineNode
import com.nga.bbscode.NukeLevel
import com.nga.bbscode.TagNode
import com.nga.bbscode.TextNode
import com.nga.bbscode.tagInnerText
import com.nga.bbscode.tagValue
import com.nga.next.ui.image.LocalAttachBase
import com.nga.next.ui.image.NgaImage
import com.nga.next.ui.image.NgaImageUrl
import com.nga.webapi.model.AttachItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * BBCode AST → Compose（渲染层 A，开发计划 §6.2）。
 *
 * 分工：
 * - **行内**（b/i/u/del/color/size/font/sup/sub/url/内部链接/提及）走 [appendInline]，拼成一条
 *   `AnnotatedString`，一段连续行内节点只产生一个 `Text`（避免每段文字一个节点）；
 * - **块级**（quote/collapse/list/code/table/img/smile/lessernuke/randomblock/crypt/未知结构）走
 *   [BlockTag]，各自渲染成独立组件，内部再递归回行内 / 块级。
 *
 * 跳转统一走 [BbCodeContext]：可点目标由 [BbCodeLinks] 判定（纯 Kotlin，有单测），
 * 这里只负责挂 `LinkAnnotation`；宿主没给回调的跳转不挂注解，不留死链。
 *
 * 与 web-vite 的分工一致：解析层只出 AST，渲染在这里；`fixsize/style` 这类版头绝对定位
 * 只做「定高框 + 横向滚动」的简化还原（逐块像素对齐放 M6）。
 */
object BbCodeStyle {

    /** `[color=red]` / `[color=#ff0000]` / `[color=rgb(1,2,3)]`；不认识给 Unspecified。 */
    fun color(arg: String?): Color {
        val v = arg?.trim()?.lowercase() ?: return Color.Unspecified
        // 标准 CSS 命名色（与 WebView 引擎同表，red 是 #FF0000、purple 是 #800080 等）
        CssColors.named(v)?.let { return Color(it) }
        if (v.startsWith("rgb(") && v.endsWith(")")) {
            val parts = v.removePrefix("rgb(").removeSuffix(")").split(',')
            if (parts.size == 3) {
                val rgb = parts.mapNotNull { it.trim().toIntOrNull()?.coerceIn(0, 255) }
                if (rgb.size == 3) return Color(rgb[0], rgb[1], rgb[2])
            }
        }
        val hex = v.removePrefix("#")
        val parsed = hex.toLongOrNull(16)
        return if (parsed != null && (hex.length == 6 || hex.length == 8)) {
            Color(if (hex.length == 6) (0xFF000000L or parsed) else parsed)
        } else {
            Color.Unspecified
        }
    }

    /** `[size=120%]` 按比例；`[size=3]` 按 NGA 档位（0 最小、4 最大）。 */
    fun sizeFactor(arg: String?): Float {
        val v = arg?.trim() ?: return 1f
        return if (v.endsWith("%")) {
            (v.dropLast(1).toFloatOrNull() ?: 100f) / 100f
        } else {
            when (v.toIntOrNull()) {
                0 -> 0.75f
                1 -> 0.9f
                2 -> 1f
                3 -> 1.15f
                4 -> 1.3f
                else -> 1f
            }
        }.coerceIn(0.5f, 2.5f)
    }

    fun align(arg: String?): TextAlign? = when (arg?.trim()?.lowercase()) {
        "center" -> TextAlign.Center
        "right" -> TextAlign.End
        "left" -> TextAlign.Start
        else -> null
    }
}

/** 行内样式累积（可变，递归时 copy 出新的）。 */
private data class InlineStyle(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    val code: Boolean = false,
    val quote: Boolean = false,
    val color: Color = Color.Unspecified,
    val linkColor: Color = Color.Unspecified,
    val sizeFactor: Float = 1f,
    val baseline: BaselineShift? = null,
)

/**
 * 这些标签是块级，遇到就断开当前行内段。
 *
 * `align` / `left` / `right` 必须算块级：它们影响的是**整段**排版，一旦当行内处理，
 * 里面的 `[img]` 会掉进行内分支、把附件路径当文字打出来（`tid=47389174` 主楼的实测现场）。
 */
private val BLOCK_TAGS = setOf(
    "quote", "collapse", "randomblock", "list", "code", "table", "img", "attach", "album",
    "flash", "media", "iframe", "lessernuke", "fixsize", "style", "parentfitwidth", "crypt", "dice",
    "align", "left", "right",
)

/**
 * 行内标签。
 *
 * `span` 按官方口径是**透明容器**：官方 `bbscode.js:3410` 只对 `span aligntable` 做特殊处理，
 * 其余写法输出的是「need option」注释，没有通用样式语义。所以这里不发明样式，原样透传
 * 子内容（web-vite 同样只包一层 span）。这条口径由 `BbCodeLinksTest` 里的 span 用例钉住。
 */
private val INLINE_ONLY_TAGS = setOf(
    "bold", "italic", "underline", "strikethrough", "superscript", "subscript", "color", "size",
    "font", "span", "url", "bbslink", "tid", "pid", "fid", "stid", "uid", "smile",
    "heading", "atUser", "urlreplace", "extendtop", "aligntobottom",
)

private fun isInline(tag: TagNode): Boolean = tag.name in INLINE_ONLY_TAGS && tag.name !in BLOCK_TAGS

/** 块级标签被迫出现在行内时显示的占位文案（空串 = 整块丢掉，只保留前后文字）。 */
private val INLINE_FALLBACK = mapOf(
    "img" to "[图片]",
    "attach" to "[图片]",
    "album" to "[相册]",
    "quote" to "[引用]",
    "collapse" to "[折叠内容]",
    "code" to "[代码]",
    "table" to "[表格]",
    "media" to "[视频/音频]",
    "flash" to "[视频/音频]",
    "iframe" to "[视频/音频]",
)

/**
 * 渲染一段 BBCode 源码。段落间距交给调用方，这里只负责内容。
 *
 * @param context 宿主注入的跳转能力（外链 / 主题 / 楼层 / 用户 / 版面 / 按名找人）。
 * @param textAlign 段内文本对齐（`[align=center]` / `[left]` / `[right]` 递归传入）。
 *        只影响文字；图片仍按宽铺满，这是移动端的既定口径。
 */
@Composable
fun BbCodeContent(
    nodes: List<BbsNode>,
    modifier: Modifier = Modifier,
    context: BbCodeContext = BbCodeContext.None,
    textAlign: TextAlign? = null,
) {
    val base = MaterialTheme.colorScheme.onSurface
    val linkColor = MaterialTheme.colorScheme.primary
    val blocks = remember(nodes) { splitBlocks(nodes) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        var blockIndex = 0
        while (blockIndex < blocks.size) {
            val block = blocks[blockIndex]
            // 连续的多个 [randomblock] 合并为一个轮播图（旧帖常按每块一张图连续书写）
            if (block is Block.Tag && block.node.name == "randomblock") {
                val tags = mutableListOf(block.node)
                blockIndex++
                while (blockIndex < blocks.size) {
                    val next = blocks[blockIndex]
                    if (next is Block.Tag && next.node.name == "randomblock") {
                        tags += next.node
                        blockIndex++
                    } else {
                        break
                    }
                }
                RandomBlockCarousel(tags, context, textAlign)
                continue
            }
            when (block) {
                is Block.Inline -> {
                    if (flowHasFlowContent(block.nodes)) {
                        FlowInlineContent(
                            nodes = block.nodes,
                            baseColor = base,
                            linkColor = linkColor,
                            context = context,
                            textAlign = textAlign,
                        )
                        blockIndex++
                        continue
                    }
                    // 表情是行内图片：AnnotatedString 用 appendInlineContent 占位，
                    // 真正的 AsyncImage 由 inlineContent 提供（见 Smiles.kt 的映射表）
                    val smiles = remember(block.nodes) { collectSmileUrls(block.nodes) }
                    // 表情按图片自身像素渲染（1px = 1dp，对齐官方网页的 CSS px 口径）：占位框必须在
                    // 排版前就定好大小，所以先并发量一次尺寸。量不到时沿用 1.35em 占位（见 SmileSizes）
                    val density = LocalDensity.current
                    val appContext = LocalContext.current
                    val smileRevision = SmileSizes.revision
                    LaunchedEffect(smiles) { SmileSizes.resolve(appContext, smiles) }
                    val smileSizes = remember(smiles, smileRevision) { SmileSizes.sizesOf(smiles) }
                    // 大表情所在段落如果整段抬高 lineHeight，旁边不含大表情的段落/换行会显得行距突变
                    // （tid=48119447 主楼：第一张图后的段落含 [s:ac:喷]，整段行距被撑大）。
                    // 所以按段内换行拆成逐行 Text：哪一行有大表情只抬哪一行的 lineHeight，
                    // 其余行保持 bodyMedium 默认行高；逐行间不额外加间距，视觉上仍是同一段。
                    val lines = remember(block.nodes) { splitInlineLines(block.nodes) }
                    if (lines.size <= 1) {
                        InlineLineText(
                            nodes = block.nodes,
                            smileSizes = smileSizes,
                            baseColor = base,
                            linkColor = linkColor,
                            context = context,
                            density = density,
                            textAlign = textAlign,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                            for (line in lines) {
                                InlineLineText(
                                    nodes = line,
                                    smileSizes = smileSizes,
                                    baseColor = base,
                                    linkColor = linkColor,
                                    context = context,
                                    density = density,
                                    textAlign = textAlign,
                                )
                            }
                        }
                    }
                }
                is Block.Tag -> BlockTag(block.node, base, linkColor, context, textAlign)
            }
            blockIndex++
        }
    }
}

/**
 * 流式行内内容：文字、表情、`[img]`（含链接包裹）与 `[r]`/`[l]` 在同一行按 HTML 行内流排版。
 * 版头一排徽标、右侧两个 gif 与单元格里的图标都依赖这条路径；纯文字段落仍走轻量的 InlineLineText。
 */
@Composable
private fun FlowInlineContent(
    nodes: List<BbsNode>,
    baseColor: Color,
    linkColor: Color,
    context: BbCodeContext,
    textAlign: TextAlign? = null,
) {
    val rows = remember(nodes) { buildFlowRows(nodes) }
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        for (row in rows) {
            FlowRowLine(
                row = row,
                baseColor = baseColor,
                linkColor = linkColor,
                context = context,
                textAlign = textAlign,
            )
        }
    }
}

@Composable
private fun FlowRowLine(
    row: List<FlowItem>,
    baseColor: Color,
    linkColor: Color,
    context: BbCodeContext,
    textAlign: TextAlign?,
) {
    val rightAligned = row.filterIsInstance<FlowItem.Aligned>().filter { it.direction == "right" }
    if (rightAligned.isNotEmpty()) {
        val others = row.filter { !(it is FlowItem.Aligned && it.direction == "right") }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (others.isEmpty()) {
                Spacer(Modifier.weight(1f))
            } else {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.Start,
                    verticalArrangement = Arrangement.Center,
                ) {
                    for (item in others) {
                        FlowItemView(item, baseColor, linkColor, context, textAlign = null)
                    }
                }
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                for (aligned in rightAligned) {
                    for (subRow in aligned.rows) {
                        FlowRow(
                            horizontalArrangement = Arrangement.End,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            for (item in subRow) {
                                FlowItemView(item, baseColor, linkColor, context, textAlign = null)
                            }
                        }
                    }
                }
            }
        }
        return
    }
    val arrangement = when (textAlign) {
        TextAlign.Center -> Arrangement.Center
        TextAlign.End, TextAlign.Right -> Arrangement.End
        else -> Arrangement.Start
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = arrangement,
        verticalArrangement = Arrangement.Center,
    ) {
        for (item in row) {
            FlowItemView(item, baseColor, linkColor, context, textAlign)
        }
    }
}

@Composable
private fun FlowItemView(
    item: FlowItem,
    baseColor: Color,
    linkColor: Color,
    context: BbCodeContext,
    textAlign: TextAlign?,
) {
    when (item) {
        is FlowItem.Text -> FlowTextChunk(item.nodes, baseColor, linkColor, context, textAlign)
        is FlowItem.Image -> FlowImage(item.node, item.link, context)
        is FlowItem.Aligned -> {
            val arrangement = if (item.direction == "right") Arrangement.End else Arrangement.Start
            Column(
                horizontalAlignment = if (item.direction == "right") Alignment.End else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                for (subRow in item.rows) {
                    FlowRow(
                        horizontalArrangement = arrangement,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        for (sub in subRow) {
                            FlowItemView(sub, baseColor, linkColor, context, textAlign = null)
                        }
                    }
                }
            }
        }
        is FlowItem.Block -> BlockTag(
            tag = item.node,
            baseColor = baseColor,
            linkColor = linkColor,
            context = context,
            textAlign = textAlign,
        )
    }
}

@Composable
private fun FlowTextChunk(
    nodes: List<BbsNode>,
    baseColor: Color,
    linkColor: Color,
    context: BbCodeContext,
    textAlign: TextAlign?,
) {
    val density = LocalDensity.current
    val appContext = LocalContext.current
    val smiles = remember(nodes) { collectSmileUrls(nodes) }
    val smileRevision = SmileSizes.revision
    LaunchedEffect(smiles) { SmileSizes.resolve(appContext, smiles) }
    val smileSizes = remember(smiles, smileRevision) { SmileSizes.sizesOf(smiles) }
    InlineLineText(
        nodes = nodes,
        smileSizes = smileSizes,
        baseColor = baseColor,
        linkColor = linkColor,
        context = context,
        density = density,
        textAlign = textAlign,
    )
}

@Composable
private fun FlowImage(
    node: TagNode,
    link: TagNode?,
    context: BbCodeContext,
) {
    val raw = remember(node) { BbsCodeMedia.addressOf(node) }
    val kind = remember(raw) { BbsCodeMedia.kindOf(raw) }
    if (kind == BbsMediaKind.VIDEO || kind == BbsMediaKind.AUDIO) {
        MediaCard(raw, kind, context)
        return
    }
    if (raw.isEmpty() || raw.toLongOrNull() != null) {
        Text(
            text = "[图片]",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val click = remember(link, context) {
        link?.let { BbCodeLinks.of(it) }?.let { linkClickOf(it, context) }
    }
    WithImageSelectionMarker {
        NgaImage(
            url = raw,
            contentDescription = null,
            fitNaturalSize = true,
            fillWidth = false,
            onClick = click,
            showLongPressMenu = true,
        )
    }
}

/** 非表情图片的选择占位：透明 1dp 文本 `[图片]`，选区跨过图片时被选中并还原成纯文本 `[图片]`。 */
@Composable
private fun WithImageSelectionMarker(content: @Composable () -> Unit) {
    Box {
        content()
        Text(
            text = buildAnnotatedString {
                append(IMAGE_SELECTION_TEXT)
                addStringAnnotation(SELECTION_IMAGE_TAG, IMAGE_SELECTION_TEXT, 0, IMAGE_SELECTION_TEXT.length)
            },
            fontSize = 1.sp,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .size(1.dp)
                .alpha(0f)
                .clearAndSetSemantics {},
        )
    }
}

/**
 * 行内块里的一行：表情比一行高时只抬这一行的 lineHeight，避免同段其它行被连带撑高。
 *
 * 默认行高按字号 1.4 倍估算（M3 bodyMedium 的 fontSize 14sp → ≈19.6dp），只用来判断
 * 「表情是否比一行高」；拿到尺寸时框的大小就是图片自身像素数（1px = 1dp）。
 */
@Composable
private fun InlineLineText(
    nodes: List<BbsNode>,
    smileSizes: Map<String, IntSize>,
    baseColor: Color,
    linkColor: Color,
    context: BbCodeContext,
    density: Density,
    textAlign: TextAlign?,
) {
    val smiles = remember(nodes) { collectSmileUrls(nodes) }
    val bodyStyle = MaterialTheme.typography.bodyMedium
    val pidPlusEnabled = context.onPidPlus != null
    val pidPlusPids = remember(nodes, pidPlusEnabled) {
        if (pidPlusEnabled) collectPidPlusPids(nodes) else emptySet()
    }
    val inlineContent = remember(smiles, smileSizes, density, pidPlusPids, linkColor, context.onPidPlus) {
        smileInlineContents(smiles, smileSizes, density) +
            pidPlusInlineContents(
                pids = pidPlusPids,
                linkColor = linkColor,
                fontSizeSp = bodyStyle.fontSize.value,
                onPidPlus = context.onPidPlus,
            )
    }
    val baseLineHeightDp = bodyStyle.fontSize.value * 1.4f
    val lineSmileMaxHeightDp = smiles
        .mapNotNull { url -> smileSizes[url]?.let { SmileSizes.dpOf(it)?.height } }
        .maxOrNull() ?: 0
    val textStyle = if (lineSmileMaxHeightDp > baseLineHeightDp) {
        bodyStyle.copy(lineHeight = with(density) { lineSmileMaxHeightDp.dp.toSp() })
    } else {
        bodyStyle
    }
    Text(
        text = inlineString(
            nodes = nodes,
            baseColor = baseColor,
            baseSizeSp = bodyStyle.fontSize.value,
            linkColor = linkColor,
            context = context,
        ),
        style = textStyle,
        color = baseColor,
        textAlign = textAlign,
        inlineContent = inlineContent,
    )
}

/** 递归收集行内表情图片地址（表情可能被 `[color]` 之类包着）。 */
private fun collectSmileUrls(nodes: List<BbsNode>, out: MutableSet<String> = mutableSetOf()): Set<String> {
    for (node in nodes) {
        if (node is TagNode) {
            if (node.name == "smile") Smiles.urlOf(node)?.let { out += it }
            collectSmileUrls(node.children, out)
        }
    }
    return out
}

/**
 * 表情占位与图片：拿得到原始像素尺寸时按「1px = 1dp」铺开（等比，不拉伸），
 * 拿不到（未探测完 / 探测失败 / 尺寸非法）时沿用 1.35em 见方，与旧行为一致。
 *
 * 两点换算说明：
 * - `Placeholder` 的宽高是 [androidx.compose.ui.unit.TextUnit]（sp），而布局要的是 dp，
 *   所以用 [Density.toSp] 反算（`dp.toSp()` 会扣掉 fontScale，回填到排版时刚好等于 dp）；
 * - `ContentScale.Fit` 显式写死（它本来就是 `AsyncImage` 的默认值）：占位框与图片宽高比不一致
 *   （只有回落分支会遇到）时图等比缩进框里，不变形；拿到真实尺寸后框就是图片的宽高比，
 *   Fit 等价于 1:1 铺满。
 *
 * 拿到尺寸时框的大小就是「图片像素数 → dp」，所以非正方形表情按自身比例显示，不再被塞进
 * 1.35em 的方框里、左右（或上下）留一圈空隙。
 */
private fun smileInlineContents(
    urls: Set<String>,
    sizes: Map<String, IntSize>,
    density: Density,
): Map<String, InlineTextContent> {
    if (urls.isEmpty()) return emptyMap()
    return urls.associateWith { url ->
        val box = sizes[url]?.let { SmileSizes.dpOf(it) }
        InlineTextContent(
            Placeholder(
                width = box?.let { with(density) { it.width.dp.toSp() } } ?: 1.35f.em,
                height = box?.let { with(density) { it.height.dp.toSp() } } ?: 1.35f.em,
                placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
            ),
        ) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

// ========== 切块 ==========

internal sealed interface Block {
    data class Inline(val nodes: List<BbsNode>) : Block
    data class Tag(val node: TagNode) : Block
}

/**
 * 行内流式元素：`[img]` 和 `[r]`/`[l]` 不再必拆成独立块，而是留在段落里和文字/链接一起排版
 * （官方网页 `img` 是行内元素、`[r]` 是右浮动；旧帖版头一排徽标/右侧两个 gif 依赖这个语义）。
 */
private val FLOW_INLINE_TAGS = setOf("img", "right", "left")

private fun isFlowInline(tag: TagNode): Boolean = tag.name in FLOW_INLINE_TAGS

/** 流式内容：段落里含 `[img]` 或 `[r]`/`[l]` 时改用 [FlowInlineContent] 渲染。 */
internal fun flowHasFlowContent(nodes: List<BbsNode>): Boolean = nodes.any { node ->
    when (node) {
        is TagNode -> when {
            node.name == "img" || node.name == "right" || node.name == "left" -> true
            isInline(node) -> flowHasFlowContent(node.children)
            else -> false
        }
        else -> false
    }
}

/** 流式排版 token（纯数据，可 JVM 单测）。 */
internal sealed interface FlowItem {
    data class Text(val nodes: List<BbsNode>) : FlowItem
    data class Image(val node: TagNode, val link: TagNode?) : FlowItem
    data class Aligned(val direction: String, val rows: List<List<FlowItem>>) : FlowItem
    data class Block(val node: TagNode) : FlowItem
}

/**
 * 把段落 AST 拆成逻辑行与流式 token：
 * - `<br/>` / 换行符切新行（连续空行压掉，与旧版清理口径一致）；
 * - `[img]` 成为 [FlowItem.Image]，保留外层 `[url]` 作为点击链接；
 * - `[r]` / `[l]` 成为 [FlowItem.Aligned]，与同一行的其它内容并排（`[r]` 靠右浮动）；
 * - 行内标签包着图片时递归拆开，文字部分仍包回原标签保留颜色/粗体/链接样式。
 */
internal fun buildFlowRows(nodes: List<BbsNode>): List<List<FlowItem>> {
    val rows = mutableListOf<List<FlowItem>>()
    var current = mutableListOf<FlowItem>()
    fun pushRow() {
        if (current.isNotEmpty()) {
            rows += current
            current = mutableListOf()
        }
    }
    fun emitText(buf: MutableList<BbsNode>, wrappers: List<TagNode>) {
        if (buf.isEmpty()) return
        val emit: List<BbsNode> = if (wrappers.isEmpty()) {
            buf.toList()
        } else {
            var wrapped: BbsNode = wrappers.last().copy(children = buf.toList())
            for (i in wrappers.size - 2 downTo 0) wrapped = wrappers[i].copy(children = listOf(wrapped))
            listOf(wrapped)
        }
        current += FlowItem.Text(emit)
        buf.clear()
    }
    fun walk(list: List<BbsNode>, wrappers: List<TagNode>, link: TagNode?) {
        val buf = mutableListOf<BbsNode>()
        for (node in list) {
            when (node) {
                is NewlineNode -> {
                    emitText(buf, wrappers)
                    pushRow()
                }
                is TextNode -> buf += node
                is TagNode -> when {
                    node.name == "img" -> {
                        emitText(buf, wrappers)
                        current += FlowItem.Image(node, link)
                    }
                    node.name == "right" || node.name == "left" -> {
                        emitText(buf, wrappers)
                        val subRows = buildFlowRows(node.children)
                        if (subRows.isNotEmpty()) current += FlowItem.Aligned(node.name, subRows)
                    }
                    isInline(node) -> {
                        if (flowHasFlowContent(node.children)) {
                            emitText(buf, wrappers)
                            val nextLink = if (BbCodeLinks.of(node) != null) node else link
                            walk(node.children, wrappers + node, nextLink)
                        } else {
                            buf += node
                        }
                    }
                    else -> {
                        emitText(buf, wrappers)
                        current += FlowItem.Block(node)
                    }
                }
            }
        }
        emitText(buf, wrappers)
    }
    walk(nodes, emptyList(), null)
    pushRow()
    return rows
}

/** 连续行内节点合成一段；块级标签单独成块。行内容器里夹着块级标签时也会拆开渲染。 */
internal fun splitBlocks(nodes: List<BbsNode>): List<Block> {
    val result = mutableListOf<Block>()
    val run = mutableListOf<BbsNode>()
    fun flush() {
        if (run.isNotEmpty()) {
            // 纯换行 / 空白段落不单独成块：否则相邻块级图片之间会被夹一个空行，图片间隔被拉大。
            val cleaned = cleanInlineNewlines(run)
            if (cleaned.hasVisibleInline()) result += Block.Inline(cleaned)
            run.clear()
        }
    }
    fun containsBlock(node: BbsNode): Boolean = when (node) {
        is TagNode -> when {
            node.name == "img" -> false
            node.name == "right" || node.name == "left" -> node.children.any(::containsBlock)
            !isInline(node) -> true
            else -> node.children.any(::containsBlock)
        }
        else -> false
    }
    lateinit var splitInline: (TagNode, TagNode?) -> Unit
    fun pushBlock(child: BbsNode, linkWrapper: TagNode?) {
        flush()
        if (linkWrapper != null && child is TagNode) {
            // 保留 [url]/[bbslink] 等行内链接对块级图片的包裹语义（如版头可点横幅）。
            result += Block.Tag(linkWrapper.copy(children = listOf(child)))
        } else if (child is TagNode) {
            result += Block.Tag(child)
        }
    }
    splitInline = { tag, inheritedLink ->
        val linkHere = if (BbCodeLinks.of(tag) != null) tag else inheritedLink
        var chunk = mutableListOf<BbsNode>()
        fun flushChunk() {
            if (chunk.isEmpty()) return
            val synthetic = tag.copy(children = chunk)
            chunk = mutableListOf()
            run += synthetic
        }
        for (child in tag.children) {
            when {
                child is TagNode && isFlowInline(child) && !containsBlock(child) -> chunk += child
                child is TagNode && !isInline(child) -> {
                    flushChunk()
                    pushBlock(child, linkHere)
                }
                child is TagNode && containsBlock(child) -> {
                    flushChunk()
                    splitInline(child, linkHere)
                }
                else -> chunk += child
            }
        }
        flushChunk()
    }
    for (node in nodes) {
        when (node) {
            is TagNode -> {
                when {
                    isInline(node) -> {
                        if (containsBlock(node)) {
                            flush()
                            splitInline(node, null)
                        } else {
                            run += node
                        }
                    }
                    isFlowInline(node) -> {
                        if (containsBlock(node)) {
                            flush()
                            result += Block.Tag(node)
                        } else {
                            run += node
                        }
                    }
                    else -> {
                        flush()
                        result += Block.Tag(node)
                    }
                }
            }
            else -> run += node
        }
    }
    flush()
    return result
}

/** 把行内节点按换行切成逻辑行（空行保留，用于维持原段落的空行位置）。 */
internal fun splitInlineLines(nodes: List<BbsNode>): List<List<BbsNode>> {
    val out = mutableListOf<List<BbsNode>>()
    var current = mutableListOf<BbsNode>()
    for (node in nodes) {
        if (node is NewlineNode) {
            out += current
            current = mutableListOf()
        } else {
            current += node
        }
    }
    if (current.isNotEmpty()) out += current
    return out.ifEmpty { listOf(nodes) }
}

/** 段内是否存在可见内容（非纯换行、非空白文本、含行内标签）。 */
private fun List<BbsNode>.hasVisibleInline(): Boolean = any {
    when (it) {
        is TextNode -> it.content.isNotBlank()
        is NewlineNode -> false
        is TagNode -> true
    }
}

/**
 * 清理行内段首尾的换行，并把段内连续换行压缩为一个。
 *
 * 不清理的话，段首/段尾的 `<br/>` 会被 Compose Text 算成独立空行；这些空行还会继承被
 * 表情抬升的大行距（见 [BbCodeContent] 的 lineHeight 逻辑），一行正文被撑成上百 dp 的空白
 * （Bug③：tid=48109291 第 6 楼正文与配图之间大面积留白）。该贴主楼连续 `<br/><br/>`
 * 也会在段落间撑出整行空白，统一压缩为一个换行，段内合法单个换行保留。
 */
private fun cleanInlineNewlines(run: List<BbsNode>): List<BbsNode> {
    val out = ArrayList<BbsNode>(run.size)
    var prevNewline = false
    for (node in run) {
        if (node is NewlineNode) {
            if (!prevNewline) out += node
            prevNewline = true
        } else {
            out += node
            prevNewline = false
        }
    }
    while (out.isNotEmpty() && out.first() is NewlineNode) out.removeAt(0)
    while (out.isNotEmpty() && out.last() is NewlineNode) out.removeAt(out.lastIndex)
    return out
}

// ========== 行内渲染 ==========

private fun inlineString(
    nodes: List<BbsNode>,
    baseColor: Color,
    baseSizeSp: Float,
    linkColor: Color,
    context: BbCodeContext,
    style: InlineStyle = InlineStyle(),
): AnnotatedString = buildAnnotatedString {
    appendInline(this, nodes, style, baseColor, baseSizeSp, linkColor, context)
}

private fun appendInline(
    builder: AnnotatedString.Builder,
    nodes: List<BbsNode>,
    style: InlineStyle,
    baseColor: Color,
    baseSizeSp: Float,
    linkColor: Color,
    context: BbCodeContext,
    allowMentions: Boolean = true,
) {
    val span = style.toSpanStyle(baseColor, baseSizeSp)
    for (node in nodes) {
        when (node) {
            is TextNode -> {
                if (node.content.isEmpty()) continue
                if (allowMentions) {
                    appendTextWithMentions(builder, node.content, style, span, baseColor, baseSizeSp, linkColor, context)
                } else if (span != SpanStyle()) {
                    withStyleCompat(builder, span) { append(node.content) }
                } else {
                    builder.append(node.content)
                }
            }
            is NewlineNode -> {
                if (span != SpanStyle()) {
                    withStyleCompat(builder, span) { append('\n') }
                } else {
                    builder.append('\n')
                }
            }
            is TagNode -> {
                val link = if (node.name == "smile") null else BbCodeLinks.of(node)
                val anonymous = if (node.name == "uid") BbCodeLinks.anonymousDisplayOf(node) else null
                when {
                    // 表情：`[s::1]` / `[s:a2:干杯]` 归一成 `[smile=…]`，查表出图片；
                    // 查不到（新表情）降级成文字，避免整段正文消失
                    node.name == "smile" -> {
                        val url = Smiles.urlOf(node)
                        if (url != null) {
                            val code = Smiles.codeOf(node) ?: "[表情]"
                            val start = builder.length
                            builder.appendInlineContent(id = url, alternateText = code)
                            builder.addStringAnnotation(SELECTION_SMILE_TAG, code, start, builder.length)
                        } else {
                            builder.append("[表情]")
                        }
                    }
                    // 块级标签落到行内上下文时只给占位：绝不能把 `[img]` 里的附件路径当文字打出来
                    // （`[align=center][img]…[/img][/align]` 早期就是这样漏出 `./mon_202608/…jpg` 的）
                    node.name in BLOCK_TAGS -> builder.append(INLINE_FALLBACK[node.name] ?: "")
                    // `[pid]`：原楼层链接（递归渲染标签间富文本）+ 尾部方框「+」速览按钮
                    // （对齐 web-vite `.bb-pid` / `.bb-pid-plus`）。
                    node.name == "pid" && link is BbCodeLink.Floor -> {
                        builder.appendLinkedNode(
                            node = node,
                            style = style,
                            baseColor = baseColor,
                            baseSizeSp = baseSizeSp,
                            linkColor = linkColor,
                            context = context,
                            onClick = linkClickOf(link, context),
                        )
                        if (context.onPidPlus != null && link.pid > 0L) {
                            val start = builder.length
                            builder.appendInlineContent(id = pidPlusId(link.pid), alternateText = " +")
                            builder.addStringAnnotation(SELECTION_IGNORE_TAG, "", start, builder.length)
                        }
                    }
                    // 匿名 uid：无用户中心可跳，显示匿名化名（web-vite `case 'uid'` 同口径）
                    anonymous != null -> {
                        val span = style.toSpanStyle(baseColor, baseSizeSp)
                        withStyleCompat(builder, span) { append(anonymous) }
                    }
                    // 其它可点目标：url / bbslink / tid / uid / fid / 提及（递归渲染标签间富文本）
                    link != null -> builder.appendLinkedNode(
                        node = node,
                        style = style,
                        baseColor = baseColor,
                        baseSizeSp = baseSizeSp,
                        linkColor = linkColor,
                        context = context,
                        onClick = linkClickOf(link, context),
                    )
                    // span 等透明容器：继续递归
                    else -> appendInline(builder, node.children, style.apply(node), baseColor, baseSizeSp, linkColor, context, allowMentions)
                }
            }
        }
    }
}

/**
 * 文本节点里的 `[@用户名]` 渲染成用户中心入口（官方 `bbscode.js:840`）：
 * 保留原文 `[@用户名]` 作链接文字；宿主提供了 [BbCodeContext.onOpenUserByName]
 * 才挂点击注解（与其它链接同口径，避免死链）。
 */
private fun appendTextWithMentions(
    builder: AnnotatedString.Builder,
    text: String,
    style: InlineStyle,
    span: SpanStyle,
    baseColor: Color,
    baseSizeSp: Float,
    linkColor: Color,
    context: BbCodeContext,
) {
    val segments = BbCodeMentions.split(text)
    if (segments.size == 1 && segments[0] is BbCodeMentions.Segment.Text) {
        if (span != SpanStyle()) withStyleCompat(builder, span) { append(text) }
        else builder.append(text)
        return
    }
    for (seg in segments) {
        when (seg) {
            is BbCodeMentions.Segment.Text -> {
                if (span != SpanStyle()) withStyleCompat(builder, span) { append(seg.text) }
                else builder.append(seg.text)
            }
            is BbCodeMentions.Segment.Mention -> {
                val open = context.onOpenUserByName
                if (open == null) {
                    if (span != SpanStyle()) withStyleCompat(builder, span) { append(seg.raw) }
                    else builder.append(seg.raw)
                } else {
                    val mentionSpan = style.copy(underline = true, linkColor = linkColor).toSpanStyle(baseColor, baseSizeSp)
                    val start = builder.length
                    withStyleCompat(builder, mentionSpan) { append(seg.raw) }
                    val end = builder.length
                    if (end > start) {
                        val name = seg.name
                        builder.addLink(
                            LinkAnnotation.Clickable(
                                tag = "bb-mention-$start",
                                styles = TextLinkStyles(),
                                linkInteractionListener = { open(name) },
                            ),
                            start,
                            end,
                        )
                    }
                }
            }
        }
    }
}

private fun pidPlusId(pid: Long): String = "bb-pid-plus-$pid"

/** 递归收集需要渲染「+」按钮的 pid（与 appendInline 的判定一致）。 */
private fun collectPidPlusPids(
    nodes: List<BbsNode>,
    out: MutableSet<Long> = linkedSetOf(),
): Set<Long> {
    for (node in nodes) {
        if (node is TagNode) {
            if (node.name == "pid") {
                (BbCodeLinks.of(node) as? BbCodeLink.Floor)?.pid?.takeIf { it > 0 }?.let { out += it }
            }
            collectPidPlusPids(node.children, out)
        }
    }
    return out
}

/** `[pid]` 尾部「+」方框按钮（对齐 web-vite `.bb-pid-plus` / 官方 `span.bb-pid` 尾随按钮）。 */
private fun pidPlusInlineContents(
    pids: Set<Long>,
    linkColor: Color,
    fontSizeSp: Float,
    onPidPlus: ((Long) -> Unit)?,
): Map<String, InlineTextContent> {
    if (pids.isEmpty() || onPidPlus == null) return emptyMap()
    return pids.associate { pid ->
        pidPlusId(pid) to InlineTextContent(
            Placeholder(
                width = 1.15f.em,
                height = 1.15f.em,
                placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
            ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(1.dp, linkColor, RoundedCornerShape(3.dp))
                    .clickable { onPidPlus(pid) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "+",
                    color = linkColor,
                    fontSize = (fontSizeSp * 0.85f).sp,
                    lineHeight = (fontSizeSp * 0.85f).sp,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 渲染一个链接类标签：递归渲染标签间子节点（保留加粗/颜色/表情等富文本），
 * 再给整段挂可点注解；子节点为空时退回 [BbCodeLinks.textOf] 的纯文本兜底。
 *
 * 对齐 web-vite `renderTag`：`url/tid/pid/fid/uid/bbslink` 均用 `renderNodes(node.children)` 作为
 * 锚内容，而不是只取纯文本或把子内容丢掉。
 */
private fun AnnotatedString.Builder.appendLinkedNode(
    node: TagNode,
    style: InlineStyle,
    baseColor: Color,
    baseSizeSp: Float,
    linkColor: Color,
    context: BbCodeContext,
    onClick: (() -> Unit)?,
) {
    val start = length
    val linkStyle = style.copy(underline = true, linkColor = linkColor)
    val prefix = if (node.name == "atUser") "@" else ""
    // 链接文字两端的中括号（对齐官方 `bbscode.js` `writelink` / `[uid]`；
    // `@提及` 按既有约定只显示 `@名字`，不加方括号）。
    val hasBrackets = node.name != "atUser"
    val linkSpan = linkStyle.toSpanStyle(baseColor, baseSizeSp)
    if (prefix.isNotEmpty()) {
        withStyleCompat(this, linkSpan) { append(prefix) }
    }
    if (hasBrackets) {
        withStyleCompat(this, linkSpan) { append('[') }
    }
    val contentStart = length
    if (node.children.isNotEmpty()) {
        appendInline(this, node.children, linkStyle, baseColor, baseSizeSp, linkColor, context, allowMentions = false)
    }
    if (length == contentStart) {
        val fallback = BbCodeLinks.textOf(node).let { if (prefix.isNotEmpty()) it.removePrefix(prefix) else it }
        if (fallback.isNotEmpty()) {
            withStyleCompat(this, linkSpan) { append(fallback) }
        }
    }
    if (hasBrackets) {
        withStyleCompat(this, linkSpan) { append(']') }
    }
    val end = length
    if (onClick != null && end > start) {
        addLink(
            LinkAnnotation.Clickable(
                tag = "bb-link-$start",
                styles = TextLinkStyles(),
                linkInteractionListener = { onClick() },
            ),
            start,
            end,
        )
    }
}

/** 目标 → 点击行为；宿主没提供对应回调时返回 null。 */
private fun linkClickOf(link: BbCodeLink, context: BbCodeContext): (() -> Unit)? = when (link) {
    is BbCodeLink.Url -> context.onOpenUrl?.let { open -> { open(link.url) } }
    is BbCodeLink.Topic -> context.onOpenTopic?.let { open -> { open(link.tid) } }
    is BbCodeLink.Floor -> context.onOpenFloor?.let { open -> { open(link.pid, link.tid) } }
    is BbCodeLink.User -> context.onOpenUser?.let { open -> { open(link.uid) } }
    is BbCodeLink.UserByName -> context.onOpenUserByName?.let { open -> { open(link.name) } }
    is BbCodeLink.Forum -> context.onOpenForum?.let { open -> { open(link.fid) } }
}

private inline fun withStyleCompat(
    builder: AnnotatedString.Builder,
    span: SpanStyle,
    crossinline block: AnnotatedString.Builder.() -> Unit,
) {
    val start = builder.length
    builder.block()
    if (builder.length > start) builder.addStyle(span, start, builder.length)
}

private fun InlineStyle.toSpanStyle(baseColor: Color, baseSizeSp: Float): SpanStyle {
    val decoration = when {
        underline && strike -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
        underline -> TextDecoration.Underline
        strike -> TextDecoration.LineThrough
        else -> null
    }
    val effectiveColor = when {
        color != Color.Unspecified -> color
        linkColor != Color.Unspecified -> linkColor
        quote -> baseColor.copy(alpha = 0.72f)
        else -> Color.Unspecified
    }
    return SpanStyle(
        color = effectiveColor,
        fontWeight = if (bold) FontWeight.Bold else null,
        fontStyle = if (italic) FontStyle.Italic else null,
        textDecoration = decoration,
        fontSize = if (sizeFactor != 1f) (baseSizeSp * sizeFactor).sp else androidx.compose.ui.unit.TextUnit.Unspecified,
        fontFamily = if (code) FontFamily.Monospace else null,
        baselineShift = baseline,
    )
}

private fun InlineStyle.apply(tag: TagNode): InlineStyle {
    val arg = tag.params["value"] ?: tag.rawParams?.removePrefix("=")
    return when (tag.name) {
        "bold", "heading" -> copy(bold = true)
        "italic" -> copy(italic = true)
        "underline" -> copy(underline = true)
        "strikethrough" -> copy(strike = true)
        "superscript" -> copy(baseline = BaselineShift.Superscript)
        "subscript" -> copy(baseline = BaselineShift.Subscript)
        "color" -> copy(color = BbCodeStyle.color(arg))
        "size" -> copy(sizeFactor = BbCodeStyle.sizeFactor(arg))
        "code" -> copy(code = true)
        "quote" -> copy(quote = true)
        else -> this
    }
}

// ========== 块级渲染 ==========

@Composable
private fun BlockTag(
    tag: TagNode,
    baseColor: Color,
    linkColor: Color,
    context: BbCodeContext,
    textAlign: TextAlign? = null,
) {
    when (tag.name) {
        // 段落对齐：文字居中/靠边，子块仍按顺序铺（图片按宽）
        "align", "left", "right" -> {
            val inner = when (tag.name) {
                "align" -> BbCodeStyle.align(tag.rawParams?.removePrefix("=") ?: tag.params["value"])
                "right" -> TextAlign.End
                else -> TextAlign.Start
            }
            BbCodeContent(tag.children, context = context, textAlign = inner)
        }
        "quote" -> QuoteBlock(tag, baseColor, context, textAlign)
        "collapse" -> CollapseBlock(tag, context, textAlign = textAlign)
        "randomblock" -> RandomBlockCarousel(listOf(tag), context, textAlign)
        // 行内链接包裹块级内容（splitBlocks 拆出的合成块）：整块可点跳转。
        "url", "bbslink", "tid", "pid", "uid", "fid", "atUser" -> {
            val click = BbCodeLinks.of(tag)?.let { linkClickOf(it, context) }
            if (click != null) {
                Box(modifier = Modifier.clickable { click() }) {
                    BbCodeContent(tag.children, context = context, textAlign = textAlign)
                }
            } else {
                BbCodeContent(tag.children, context = context, textAlign = textAlign)
            }
        }
        "list" -> ListBlock(tag, context, textAlign)
        "code" -> CodeBlock(tag)
        "table" -> TableBlock(tag, context, textAlign)
        "img", "attach" -> ImageOrMediaBlock(tag, context)
        "album" -> AlbumBlock(tag, context)
        "flash", "media" -> MediaBlock(tag, context)
        "iframe" -> EmbedBlock(tag, context)
        "lessernuke" -> NukeBlock(tag, context, textAlign)
        "crypt" -> CryptBlock(tag, context, textAlign)
        "fixsize", "style", "parentfitwidth" -> FixedBlock(tag, context)
        "dice" -> DiceBlock(tagInnerText(tag), context)
        else -> BbCodeContent(tag.children, context = context)
    }
}

/**
 * `[img]` / `[attach]`（6.6 / 6.9）。
 *
 * 官方口径是**按地址后缀**而不是标签名分派（web-vite `mediaKindOf`）：附件扩展名跟标签
 * 长期混用，`[img]./mon_x.mp4[/img]` 真的存在，按标签名渲染会得到一张「加载失败的图片」。
 * `[attach]` 先查本楼附件表；命中的图片附件**也只出附件行**（正文附件图由楼层
 * AttachBlock 独立展示，这里不再渲染 NgaImage）。
 */
@Composable
private fun ImageOrMediaBlock(tag: TagNode, context: BbCodeContext) {
    val raw = remember(tag) { BbsCodeMedia.addressOf(tag) }
    val kind = remember(raw) { BbsCodeMedia.kindOf(raw) }
    if (kind == BbsMediaKind.VIDEO || kind == BbsMediaKind.AUDIO) {
        MediaCard(raw, kind, context)
        return
    }
    if (tag.name == "attach") {
        when (val display = BbCodeAttaches.displayOf(raw, context.attaches)) {
            is BbCodeAttaches.AttachDisplay.Resolved -> AttachFileRow(display.item, context)
            is BbCodeAttaches.AttachDisplay.Placeholder -> Text(
                text = display.text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            is BbCodeAttaches.AttachDisplay.Path -> AttachPathRow(display.raw, display.name, context)
        }
        return
    }
    when {
        // 纯数字的旧 aid：现代 attachs 表里没有 aid 字段，不猜地址，给占位
        raw.isEmpty() || raw.toLongOrNull() != null -> Text(
            text = "[图片]",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        else -> WithImageSelectionMarker {
            NgaImage(url = raw, contentDescription = null, fitNaturalSize = true, showLongPressMenu = true)
        }
    }
}

/**
 * `[flash]` / `[media]`（6.9）：按后缀出 图片 / 视频卡 / 音频卡 / 外链卡。
 *
 * 真正的播放交给宿主（`onOpenUrl`）：引擎 A 里没有播放器，内嵌播放放 M6；
 * WebView 引擎那边直接出 `<video>`/`<audio>`，能就地播。
 */
@Composable
private fun MediaBlock(tag: TagNode, context: BbCodeContext) {
    val raw = remember(tag) { BbsCodeMedia.addressOf(tag) }
    if (raw.isEmpty()) {
        Text(
            text = "[视频/音频]",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val kind = remember(raw) { BbsCodeMedia.kindOf(raw) }
    when (kind) {
        BbsMediaKind.IMAGE -> WithImageSelectionMarker {
            NgaImage(url = raw, contentDescription = null, fitNaturalSize = true, showLongPressMenu = true)
        }
        BbsMediaKind.VIDEO, BbsMediaKind.AUDIO -> MediaCard(raw, kind, context)
        else -> MediaCard(raw, BbsMediaKind.OTHER, context)
    }
}

/** `[iframe]`：站内附件页 / 视频站播放器，引擎 A 只能给一个可点入口（真内嵌在引擎 B）。 */
@Composable
private fun EmbedBlock(tag: TagNode, context: BbCodeContext) {
    val url = remember(tag) {
        tagInnerText(tag).ifEmpty { tagValue(tag).orEmpty() }.trim()
    }
    if (url.isEmpty()) {
        Text(
            text = "[嵌入内容]",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    MediaCard(url, BbsMediaKind.OTHER, context, label = "嵌入内容")
}

/**
 * 媒体/外链卡片：图标 + 文件名 + 「点击打开」。
 *
 * 相对附件路径按 `attachBase` 归一后再交给宿主，否则浏览器打不开 `./mon_…`。
 * 宿主没给 `onOpenUrl` 时不可点（不留死链）。
 */
@Composable
private fun MediaCard(
    rawUrl: String,
    kind: BbsMediaKind,
    context: BbCodeContext,
    label: String? = null,
) {
    val attachBase = LocalAttachBase.current
    val url = remember(rawUrl, attachBase) { NgaImageUrl.direct(rawUrl, attachBase) ?: rawUrl }
    val name = remember(rawUrl, label) { label ?: BbsCodeMedia.nameOf(rawUrl) }
    val open = context.onOpenUrl
    val icon = when (kind) {
        BbsMediaKind.VIDEO -> "▶"
        BbsMediaKind.AUDIO -> "♪"
        else -> "🔗"
    }
    val hint = when (kind) {
        BbsMediaKind.VIDEO -> "视频 · 点击打开"
        BbsMediaKind.AUDIO -> "音频 · 点击打开"
        else -> BbsCodeMedia.nameOf(rawUrl).takeIf { it != name }?.let { "点击打开" } ?: "点击打开"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
            .clickable(enabled = open != null) { open?.invoke(url) }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Text(
            text = icon,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(end = 8.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 相册 `[album]`（6.13 / D7）：封面 + 「标题 · 共 N 张图片 点击查看全部」。
 *
 * 图片收集与封面规则在库侧 [BbsCodeAlbum]（两引擎共用，有单测）：裸地址按空白切、
 * `[img]`/`[url]` 包裹都收、去重保序、附件域首图补 `.thumb.jpg` 当封面。
 * 点击把**原始地址**整组交给宿主，由宿主归一 URL 后打开站内查看器——渲染层不认识
 * `attachBase`，也不该认识。
 */
@Composable
private fun AlbumBlock(tag: TagNode, context: BbCodeContext) {
    val images = remember(tag, context.attaches) {
        val collected = LinkedHashSet(BbsCodeAlbum.imagesOf(tag))
        // 相册里用 `[attach]落盘名[/attach]` 引用附件的写法（真实帖子有）：靠本楼附件表补地址
        for (name in BbsCodeAlbum.attachNamesOf(tag)) {
            BbCodeAttaches.resolve(name, context.attaches)?.source
                ?.takeIf { it.isNotBlank() }
                ?.let { collected += it }
        }
        collected.toList()
    }
    if (images.isEmpty()) {
        Text(
            text = "[相册]",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val title = remember(tag) { BbsCodeAlbum.titleOf(tag) }
    val cover = remember(tag) { BbsCodeAlbum.coverOf(images) }
    val open = context.onOpenAlbum
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
            .clickable(enabled = open != null) { open?.invoke(images) },
    ) {
        if (cover != null) {
            // 封面限高 400dp（官方封面限幅），宽度按可用宽铺满
            NgaImage(
                url = cover,
                modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp),
                contentDescription = title,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "  共 ${images.size} 张图片" + if (open != null) " 点击查看全部" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 非图片附件（压缩包 / 文档…）：`📎 文件名 (大小)`，整行可点击下载。
 *
 * 附件地址按 `attachBase` 归一后交给宿主，否则浏览器打不开 `./mon_…`；
 * 宿主没给 `onOpenUrl` 时不可点（不留死链）。
 */
@Composable
private fun AttachFileRow(attach: AttachItem, context: BbCodeContext) {
    val attachBase = LocalAttachBase.current
    val url = remember(attach, attachBase) { BbCodeAttaches.downloadUrl(attach, attachBase) }
    val open = context.onOpenUrl
    val canOpen = open != null && !url.isNullOrBlank()
    val size = BbCodeAttaches.sizeText(attach.size)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
            .clickable(enabled = canOpen) { if (open != null && url != null) open(url) }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Text(text = "📎 ", style = MaterialTheme.typography.bodyMedium)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = attach.displayName,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                textDecoration = if (canOpen) TextDecoration.Underline else null,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (canOpen) {
                Text(
                    text = "点击下载",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (size.isNotEmpty()) {
            Text(
                text = size,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 无 resolver 的纯路径附件行：图标 + 文件名，点击经 `onOpenUrl` 打开归一后的地址；
 * 不把附件路径当图片渲染（对齐 web-vite `bb-attach` 链接口径）。
 */
@Composable
private fun AttachPathRow(raw: String, name: String, context: BbCodeContext) {
    val attachBase = LocalAttachBase.current
    val url = remember(raw, attachBase) { BbCodeAttaches.downloadUrl(raw, attachBase) }
    val open = context.onOpenUrl
    val canOpen = open != null && !url.isNullOrBlank()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
            .clickable(enabled = canOpen) { if (open != null && url != null) open(url) }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Text(text = "📎 ", style = MaterialTheme.typography.bodyMedium)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                textDecoration = if (canOpen) TextDecoration.Underline else null,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (canOpen) {
                Text(
                    text = "点击下载",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 引用块（对齐 web-vite `case 'quote'`）：普通引用不解析引用头，仅 `[quote=xxx]` 非空时显示
 * 「引用 xxx」头行；但开头的**回复/引用模板**由 [extractQuoteTemplateHeader] 特殊渲染——
 * 一行内依次是「回复」按钮（`[pid]`，点击仍走楼层跳转）、「+」按钮（仍在回复右侧，功能不变）、
 * 被回复人名字（可点跳用户中心）、`yyyy-MM-dd HH:mm` 时间（不带括号）。
 * 引用模板在模板头下方补一条分隔线；回复模板没有正文和分隔线。
 */
@Composable
private fun QuoteBlock(
    tag: TagNode,
    baseColor: Color,
    context: BbCodeContext,
    textAlign: TextAlign? = null,
) {
    val head = remember(tag) { tag.params["value"]?.trim()?.takeIf { it.isNotEmpty() } }
    val template = remember(tag) { extractQuoteTemplateHeader(tag.children) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f), RoundedCornerShape(6.dp))
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(6.dp),
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (template != null) {
            QuoteTemplateHeaderRow(template, context)
            if (template.kind == QuoteTemplateKind.QUOTE) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
            }
            if (template.body.isNotEmpty()) {
                BbCodeContent(
                    nodes = template.body,
                    context = context,
                    textAlign = textAlign,
                )
            }
        } else {
            if (head != null) {
                Text(
                    text = "引用 $head",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
            }
            BbCodeContent(
                nodes = tag.children,
                context = context,
                textAlign = textAlign,
            )
        }
    }
}

/**
 * 回复/引用模板头的一行特殊渲染：`回复` [+ ] 用户名 时间。
 *
 * - `[pid]` 显示成「回复」按钮，点击行为仍走 [linkClickOf]（`onOpenFloor` 原逻辑不变）；
 * - 「+」按钮紧跟其右，仍调 `context.onPidPlus(pid)`；
 * - 被回复人名字有有效 uid 时可点（`onOpenUser` → 用户中心）；
 * - 时间已由 [extractQuoteTemplateHeader] 按 `yyyy-MM-dd HH:mm` 提取，无括号；
 * - 引用模板在 [QuoteBlock] 里于本行下方补分隔线。
 */
@Composable
private fun QuoteTemplateHeaderRow(
    header: QuoteTemplateHeader,
    context: BbCodeContext,
) {
    val linkColor = MaterialTheme.colorScheme.primary
    val actionClick = header.action?.let { linkClickOf(it, context) }
    val userClick = header.uid?.let { linkClickOf(BbCodeLink.User(it), context) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (header.action != null) {
            Box(
                modifier = Modifier
                    .height(18.dp)
                    .border(1.dp, linkColor, RoundedCornerShape(3.dp))
                    .clip(RoundedCornerShape(3.dp))
                    .then(
                        if (actionClick != null) {
                            Modifier.clickable { actionClick() }
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "回复",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (actionClick != null) linkColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 12.sp,
                    maxLines = 1,
                )
            }
        }
        val floor = header.floor
        val onPidPlus = context.onPidPlus
        if (floor != null && onPidPlus != null) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .border(1.dp, linkColor, RoundedCornerShape(3.dp))
                    .clickable { onPidPlus(floor.pid) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "+",
                    color = linkColor,
                    fontSize = 12.sp,
                    lineHeight = 12.sp,
                    maxLines = 1,
                )
            }
        }
        Text(
            text = header.userName,
            style = MaterialTheme.typography.bodySmall,
            color = if (userClick != null) linkColor else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f, fill = false)
                .clip(RoundedCornerShape(4.dp))
                .then(
                    if (userClick != null) {
                        Modifier.clickable { userClick() }
                    } else {
                        Modifier
                    },
                ),
        )
        Text(
            text = header.time,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/**
 * `[randomblock]` 轮播图（对齐官方网页顶部多图轮播观感）：
 * - 连续的多个 `[randomblock]`（每块一张图）合并成一个轮播图；单块内多图也支持；
 * - 自动轮播（每 3 秒切下一张，手动拖动后继续）+ 手动左右滑动（HorizontalPager）；
 * - 右上角 `当前/总数` 角标 + 底部指示点（可点击切换）；
 * - 无图片时退回渲染子节点；包含版头布局块（fixsize/style，如 tid=38789197）时保持原布局，
 *   不把版头内部图片拆成轮播。
 */
@Composable
private fun RandomBlockCarousel(
    tags: List<TagNode>,
    context: BbCodeContext,
    textAlign: TextAlign? = null,
) {
    if (BbsCodeAlbum.randomBlockHasLayout(tags)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            tags.forEach { tag -> BbCodeContent(tag.children, context = context, textAlign = textAlign) }
        }
        return
    }
    val attachBase = LocalAttachBase.current
    val images = remember(tags, context.attaches, attachBase) {
        randomBlockImageUrls(tags, context.attaches, attachBase)
    }
    if (images.isEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            tags.forEach { tag -> BbCodeContent(tag.children, context = context, textAlign = textAlign) }
        }
        return
    }
    val pagerState = rememberPagerState(pageCount = { images.size })
    val scope = rememberCoroutineScope()
    if (images.size > 1) {
        LaunchedEffect(pagerState, images.size) {
            while (true) {
                delay(RANDOM_BLOCK_INTERVAL_MS)
                if (!pagerState.isScrollInProgress) {
                    val next = (pagerState.currentPage + 1) % images.size
                    pagerState.animateScrollToPage(next)
                }
            }
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth(),
            ) { page ->
                NgaImage(
                    url = images[page],
                    modifier = Modifier.fillMaxWidth(),
                    contentDescription = "轮播图 ${page + 1}/${images.size}",
                )
            }
            if (images.size > 1) {
                Text(
                    text = "${pagerState.currentPage + 1}/${images.size}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        if (images.size > 1) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(images.size) { index ->
                    val selected = pagerState.currentPage == index
                    Box(
                        modifier = Modifier
                            .size(if (selected) 8.dp else 6.dp)
                            .background(
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(50),
                            )
                            .clickable { scope.launch { pagerState.animateScrollToPage(index) } },
                    )
                }
            }
        }
    }
}

private const val RANDOM_BLOCK_INTERVAL_MS = 3000L

/** 收集一组连续 randomblock 内的图片地址并归一为可加载 URL（含 `[attach]` 附件表还原、去重保序）。 */
internal fun randomBlockImageUrls(
    tags: List<TagNode>,
    attaches: List<AttachItem>,
    attachBase: String?,
): List<String> {
    val collected = LinkedHashSet(BbsCodeAlbum.randomBlockImagesOf(tags))
    for (name in BbsCodeAlbum.randomBlockAttachNamesOf(tags)) {
        BbCodeAttaches.resolve(name, attaches)?.source
            ?.takeIf { it.isNotBlank() }
            ?.let { collected += it }
    }
    return collected.mapNotNull { raw ->
        NgaImageUrl.direct(raw, attachBase)?.takeIf { url ->
            val kind = BbsCodeMedia.kindOf(raw)
            kind != BbsMediaKind.VIDEO && kind != BbsMediaKind.AUDIO
        }
    }.distinct()
}

/**
 * 折叠框（`[collapse]`）展开状态的宿主。
 *
 * 楼层/评论这类「一条正文可能被滚出视口、也可能被跳转出去再返回」的宿主自己提供一份
 * 可保存的表（[rememberCollapseExpandedStates]），折叠框只按内容键读写它；弹窗、预览等
 * 一次性场景不提供，退化为块内 `rememberSaveable`。
 *
 * 2027-01-01 修：之前是块内 `remember(tag)`，跳转其他页再返回（整棵子树移出组合）后
 * 展开状态被复位。
 */
val LocalBbCodeCollapseStates = compositionLocalOf<MutableMap<String, Boolean>?> { null }

/**
 * 折叠框状态键：标题 + 该块 AST 的内容签名。
 *
 * 不用「第几个 collapse」这种位置序号：正文里的折叠块一旦被增删、或懒加载补进新楼层，
 * 位置就会漂移，状态会错配到别的块上。内容相同才共用状态（同一楼里两块标题与内容完全
 * 一样的折叠框，展开一个另一个跟着展开，视觉上也说得过去）。
 */
internal fun collapseStateKey(tag: TagNode, label: String): String {
    val signature = tag.toString()
    return "${signature.length}-${signature.hashCode()}-$label"
}

/**
 * 宿主侧持有折叠展开状态：snapshot map + 可保存（回退到本页、进程重建都能恢复）。
 *
 * @param scope 区分不同正文的稳定前缀（例如楼层 pid），避免同页多条正文用同一键。
 */
@Composable
fun rememberCollapseExpandedStates(scope: String): MutableMap<String, Boolean> {
    val suffix = rememberSaveable(scope, saver = CollapseStatesSaver) {
        mutableStateMapOf<String, Boolean>()
    }
    // 键上再拼正文作用域：map 本身按 host 独立保存，这里只是给 key 加上可读前缀，
    // 便于调试时看出状态属于哪一楼。
    return remember(scope, suffix) { PrefixedCollapseStates(scope, suffix) }
}

/**
 * 把「正文作用域前缀」透明地加到 key 上的 Map 视图。
 *
 * 只做前缀拼接，读写仍落到 [delegate]（snapshot map），所以重组、保存都由它负责。
 */
private class PrefixedCollapseStates(
    private val prefix: String,
    private val delegate: MutableMap<String, Boolean>,
) : MutableMap<String, Boolean> by delegate {
    private fun k(key: String) = "$prefix/$key"

    override fun get(key: String): Boolean? = delegate[k(key)]

    override fun put(key: String, value: Boolean): Boolean? = delegate.put(k(key), value)

    override fun containsKey(key: String): Boolean = delegate.containsKey(k(key))

    override fun remove(key: String): Boolean? = delegate.remove(k(key))
}

/** 折叠状态表的保存器：扁平成 `key, 0/1` 列表，Bundle 里只放字符串。 */
val CollapseStatesSaver = listSaver<MutableMap<String, Boolean>, String>(
    save = { map -> map.entries.flatMap { (key, value) -> listOf(key, if (value) "1" else "0") } },
    restore = { flat ->
        mutableStateMapOf<String, Boolean>().apply {
            for (i in flat.indices step 2) {
                val key = flat.getOrNull(i) ?: continue
                put(key, flat.getOrNull(i + 1) == "1")
            }
        }
    },
)

@Composable
private fun CollapseBlock(
    tag: TagNode,
    context: BbCodeContext,
    textAlign: TextAlign? = null,
    title: String? = null,
) {
    val label = title ?: tag.params["value"] ?: "折叠内容"
    val shared = LocalBbCodeCollapseStates.current
    val fallbackKey = remember(tag, label) { collapseStateKey(tag, label) }
    // 没有宿主时退化为块内可保存状态：仍用内容键，重建后同内容的块能拿回自己的状态。
    var localExpanded by rememberSaveable(fallbackKey) { mutableStateOf(false) }
    val expanded = shared?.get(fallbackKey) ?: localExpanded
    val toggleExpanded = {
        if (shared != null) {
            shared[fallbackKey] = !expanded
        } else {
            localExpanded = !expanded
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // 折叠框整体套一层描边（标题 + 展开内容同一个框），跟正文段落区分开
            // （2027-01-01 用户口径：增加边框，覆盖折叠框标题和内容）。
            .clip(RoundedCornerShape(6.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // 三角与标题同一行（对齐 WebView 引擎 `details/summary` 的 marker 排布），整行可点切换。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { toggleExpanded() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (expanded) "▼" else "▶",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (expanded) {
            BbCodeContent(tag.children, context = context, textAlign = textAlign)
        }
    }
}

/**
 * 按 `[*]` 切分列表条目，并丢掉没有可见内容的空条目。
 *
 * 服务端列表常见形态是 `[list]<br/>[*] 项1<br/>[*] 项2...[/list]`：条目之间/首尾的
 * `<br/>` 会被解析成 `NewlineNode`，若只按 `[*]` 切分就会留下只有换行的「空列表项」，
 * 渲染成一个孤零零的列表点。这里统一按可见内容过滤，渲染与单测共用。
 */
internal fun splitListItems(children: List<BbsNode>): List<List<BbsNode>> {
    val raw: MutableList<MutableList<BbsNode>> = mutableListOf(mutableListOf())
    for (child in children) {
        if (child is TagNode && child.name == "*") {
            // 只有当前条目真的承载过内容才开新条目；开头的空白 <br/> 不得把首项顶掉。
            if (raw.last().hasVisibleInline()) raw.add(mutableListOf())
        } else {
            raw.last() += child
        }
    }
    return raw.filter { it.hasVisibleInline() }
}

@Composable
private fun ListBlock(
    tag: TagNode,
    context: BbCodeContext,
    textAlign: TextAlign? = null,
) {
    val ordered = tag.params["value"]?.toIntOrNull() != null
    val items = remember(tag) { splitListItems(tag.children) }
    val bulletColor = MaterialTheme.colorScheme.onSurface
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        items.forEachIndexed { index, nodes ->
            Row(verticalAlignment = Alignment.Top) {
                if (ordered) {
                    Text(
                        text = "${index + 1}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = bulletColor,
                        modifier = Modifier.width(22.dp),
                    )
                } else {
                    // 实心圆点按 dp 画出固定大小：字符「·」在高分屏下太细小，且不受字体差异影响。
                    Box(
                        modifier = Modifier
                            .padding(top = 7.dp)
                            .size(5.dp)
                            .background(bulletColor, CircleShape),
                    )
                    Spacer(Modifier.width(8.dp))
                }
                BbCodeContent(
                    nodes = nodes,
                    modifier = Modifier.weight(1f),
                    context = context,
                    textAlign = textAlign,
                )
            }
        }
    }
}

@Composable
private fun CodeBlock(tag: TagNode) {
    val code = tag.children.filterIsInstance<TextNode>().joinToString("") { it.content }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .padding(10.dp),
    ) {
        Text(
            text = code,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        )
    }
}

/**
 * 骰子结果框配色：官方 `bbscode.js` 把结果包在 `<table class='dice'>` 里，观感是
 * 米黄底 + 棕色细边 + 深红字的卡片（旧 App `style.css` 的 `.dice-result` 是同一组色值）。
 * 两套主题都保持这张米色卡片，与官方「固定皮色结果框」一致。
 */
private object DicePalette {
    val background = Color(0xFFE1C8A7)
    val border = Color(0xFFB9986E)
    val text = Color(0xFF6B2D25)
}

/**
 * 骰子（`[dice]`，6.2x）：官方 JS 输出的是**带边框的结果框**，不是一行裸文本。
 *
 * 文案与求值都在 [BbsCodeDice]（两引擎共用），这里只补外观与加粗位置（对齐官方
 * `<b>ROLL : 表达式</b>=明细=<b>总和</b>`）：表达式段与总和加粗，明细不加粗。
 * 非法表达式仍降级成灰色 `[骰子: 表达式]`，不画空框。
 */
@Composable
private fun DiceBlock(expr: String, context: BbCodeContext) {
    val result = remember(expr, context.authorId, context.topicId, context.postId) {
        BbsCodeDice.evaluate(expr, context.authorId, context.topicId, context.postId)
    }
    val total = result.total
    if (!result.valid || total == null) {
        Text(
            text = result.displayText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Text(
        text = buildAnnotatedString {
            withStyleCompat(this, SpanStyle(fontWeight = FontWeight.Bold)) {
                append("ROLL : ")
                append(result.expression)
            }
            append('=')
            append(result.breakdown)
            append('=')
            withStyleCompat(this, SpanStyle(fontWeight = FontWeight.Bold)) { append(total.toString()) }
        },
        modifier = Modifier
            .padding(vertical = 6.dp)
            .background(DicePalette.background)
            .border(1.dp, DicePalette.border)
            .padding(10.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = DicePalette.text,
    )
}

/**
 * 表格（§6.4 / R8）：正文与版头共用这一套渲染。
 *
 * 网格模型与列宽规则在 [BbCodeTable]（纯函数，可 JVM 测）：
 * - 列宽按内容自适应，不再 `weight(1f)` 等分窄条；
 * - `colspan` / `rowspan` 归一化到固定槽位，被占槽不重复画；
 * - 宽表（内在最小宽之和 > 屏宽）外层 `horizontalScroll` 横滑，列宽不压到最小宽以下；
 * - 没有 `tr` / `td` 结构的退化表格退回普通 div 铺开（降级分支）。
 */
@Composable
private fun TableBlock(
    tag: TagNode,
    context: BbCodeContext,
    textAlign: TextAlign? = null,
) {
    val grid = remember(tag) { normalizeTable(tag) }
    if (grid.isEmpty) {
        BbCodeContent(tag.children, context = context, textAlign = textAlign)
        return
    }
    val lineColor = MaterialTheme.colorScheme.outlineVariant
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val available = maxWidth.value
        // 外框 1dp 线占掉两侧各 1dp，列宽按扣除后的可用宽分配，避免总宽多出 2dp 触发横向裁切。
        val innerWidth = (available - 2f).coerceAtLeast(1f)
        val widths = remember(grid, innerWidth) { layoutColumns(grid, innerWidth) }
        Box(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            // 连续网格：行列间距为 0，外框 + 单元格内部分隔线拼成一张完整表格，行与行不再断开。
            Column(modifier = Modifier.border(1.dp, lineColor)) {
                grid.rows.forEachIndexed { rowIndex, row ->
                    TableRowLayout(row, rowIndex, grid.columnCount, widths, context, textAlign, lineColor)
                }
            }
        }
    }
}

/** 单行网格布局：按归一化槽位画单元格，跨列单元格合并多个槽宽。 */
@Composable
private fun TableRowLayout(
    row: List<TableCell>,
    rowIndex: Int,
    columnCount: Int,
    widths: TableWidths,
    context: BbCodeContext,
    textAlign: TextAlign?,
    lineColor: Color,
) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.Start,
    ) {
        var col = 0
        for (cell in row) {
            while (col < cell.col) {
                Spacer(Modifier.width(widths.columnDp[col].dp))
                col++
            }
            val end = minOf(cell.col + cell.colspan, columnCount)
            val spanDp = (cell.col until end).sumOf { widths.columnDp[it].toDouble() }.toFloat()
            TableCellBox(Modifier.width(spanDp.dp), cell, rowIndex, context, textAlign, lineColor)
            col = end
        }
        while (col < columnCount) {
            Spacer(Modifier.width(widths.columnDp[col].dp))
            col++
        }
    }
}

/** 单元格盒子：底色 + 左/上分隔线（首列/首行不画，交给外框）；表头行底色略深。 */
@Composable
private fun TableCellBox(
    modifier: Modifier,
    cell: TableCell,
    rowIndex: Int,
    context: BbCodeContext,
    textAlign: TextAlign?,
    lineColor: Color,
) {
    val bg = if (cell.isHeader) {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    }
    Column(
        modifier = modifier
            .background(bg)
            .drawBehind {
                val stroke = 1.dp.toPx()
                if (cell.col > 0) {
                    drawLine(lineColor, Offset(0f, 0f), Offset(0f, size.height), stroke)
                }
                if (rowIndex > 0) {
                    drawLine(lineColor, Offset(0f, 0f), Offset(size.width, 0f), stroke)
                }
            }
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        BbCodeContent(cell.children, context = context, textAlign = textAlign)
    }
}

/**
 * 处罚遮罩（6.11）：分级文案与配色按官方 `lesserNuke`（[NukeLevel] 是两引擎共用的事实源）。
 *
 * - 级别 1（或不写数字）：crimson「用户因此帖中的发言被处罚」
 * - 级别 2：sienna「用户在主题中被处罚」
 * - 级别 3：crimson「被锁定账号发布的内容无法查看」
 *
 * 内容默认隐藏，点「点击查看」展开——与官方「先挡住、用户主动点开」的语义一致。
 */
@Composable
private fun NukeBlock(
    tag: TagNode,
    context: BbCodeContext,
    textAlign: TextAlign? = null,
) {
    var expanded by remember(tag) { mutableStateOf(false) }
    val nuke = remember(tag) { NukeLevel.of(tag) }
    val accent = if (nuke.crimson) BbCodeStyle.color("crimson") else BbCodeStyle.color("sienna")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(accent.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(modifier = Modifier.clickable { expanded = !expanded }) {
            Text(text = nuke.text, style = MaterialTheme.typography.labelMedium, color = accent)
            Text(
                text = if (expanded) "  收起" else "  点击查看",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (expanded) {
            BbCodeContent(tag.children, context = context, textAlign = textAlign)
        }
    }
}

/**
 * 加密内容（6.17）。
 *
 * 官方是**客户端解密**：`[crypt]` 里是 RC4 密文，用户输密码后由 `ubbcode.decrypt` 还原
 * （算法与符号编码见 [BbsCodeCrypt]）。解出来的明文是 BBCode，所以解完再解析渲染一遍。
 * 密文为空时只显示占位，不给输入框——避免让人对着空内容输密码。
 */
@Composable
private fun CryptBlock(
    tag: TagNode,
    context: BbCodeContext,
    textAlign: TextAlign? = null,
) {
    val cipher = tag.children.filterIsInstance<TextNode>().joinToString("") { it.content }.trim()
    var password by remember(tag) { mutableStateOf("") }
    var error by remember(tag) { mutableStateOf(false) }
    var plain by remember(tag) { mutableStateOf<String?>(null) }

    val decrypted = plain
    if (decrypted != null) {
        val md = markdownCompatEnabled()
        val nodes = remember(tag, decrypted, md) { parseBbCode(decrypted, md).children }
        BbCodeContent(nodes, context = context, textAlign = textAlign)
        return
    }
    if (cipher.isEmpty()) {
        Text(
            text = "[加密内容]",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "输入正确的密码以浏览加密的内容",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            OutlinedTextField(
                value = password,
                onValueChange = {
                    password = it
                    error = false
                },
                singleLine = true,
                isError = error,
                label = { Text("密码") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = {
                    val result = BbsCodeCrypt.decrypt(password, cipher)
                    if (result == null) {
                        error = true
                    } else {
                        plain = result
                        error = false
                    }
                },
            ) { Text("确认") }
        }
        if (error) {
            Text(
                text = "密码错误",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** 版头 `[fixsize]/[style]`：定高框 + 横向滚动（像素级对齐放 M6）。 */
@Composable
private fun FixedBlock(
    tag: TagNode,
    context: BbCodeContext,
) {
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        BbCodeContent(tag.children, context = context)
    }
}
