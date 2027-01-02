package com.nga.next.ui.post

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 长图裁剪弹窗（Android 端，Compose；2027-01，对齐 Web `LongImageCropDialog.vue` 最终口径）。
 *
 * - 左侧整图总览条：画出全部切点 + 当前可视窗口，点击任意位置跳转；
 * - 右侧可滚动主预览：默认按视口宽度适应（最多 2 倍），20%~300% 缩放 +「适应宽度」；
 * - 切线覆盖层可直接上下拖动（自动滚动贴边），拖动夹取保证相邻切点至少隔 1px；
 * - 「添加切线」插在当前主预览可视区垂直中心；双击空白处加切线并选中，双击已有切线删除；
 * - 工具栏：删除选中 / 清除所有 / 重置均分（默认按 2000px 均分）；
 * - 底部分段高度标签：可点击，第 N 段跳到该段起始切线并选中，第 1 段回到顶部并取消选中；
 * - 单段高度不设硬上限：超过 2000px 仅橙色提示「可能被压缩，仍可继续裁剪并上传」，确认按钮不拦截。
 */
@Composable
fun LongImageCropDialog(
    fileName: String,
    imageSize: LongImageSize,
    preview: ImageBitmap?,
    queueIndex: Int,
    queueTotal: Int,
    onDecide: (LongImageCropDecision) -> Unit,
) {
    val imgW = imageSize.width
    val imgH = imageSize.height
    val canCrop = preview != null && canCropSize(imageSize)

    var cuts by remember(fileName, imgH) { mutableStateOf(defaultCuts(imgH)) }
    var selectedLine by remember(fileName, imgH) { mutableStateOf<Int?>(null) }
    var autoInsert by remember(fileName) { mutableStateOf(true) }
    var draggingIndex by remember { mutableStateOf<Int?>(null) }
    // null = 适应宽度；否则为绝对缩放倍数（源像素 → 物理像素）
    var zoom by remember(fileName) { mutableStateOf<Float?>(null) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var viewportRootTop by remember { mutableStateOf(0f) }
    var viewportRootBottom by remember { mutableStateOf(0f) }
    var stageCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var decided by remember(fileName) { mutableStateOf(false) }

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()

    val fitScale = if (viewportSize.width > 0 && imgW > 0) {
        (viewportSize.width.toFloat() / imgW).coerceIn(0.05f, 2f)
    } else {
        1f
    }
    val scale = (zoom ?: fitScale).coerceIn(0.2f, 3f)
    val stageWpx = imgW * scale
    val stageHpx = imgH * scale
    val validation = validateCuts(cuts, imgH)
    val slices = validation.slices
    val lineHalfPx = with(density) { 12.dp.toPx() }

    fun pxToDp(px: Float) = with(density) { px.toDp() }

    fun decide(decision: LongImageCropDecision) {
        if (decided) return
        decided = true
        onDecide(decision)
    }

    fun applyZoom(target: Float?) {
        val oldStageH = stageHpx.coerceAtLeast(1f)
        val centerRatio = if (viewportSize.height > 0) {
            (vScroll.value + viewportSize.height / 2f) / oldStageH
        } else {
            0f
        }
        zoom = target
        val newScale = (target ?: fitScale).coerceIn(0.2f, 3f)
        val newStageH = imgH * newScale
        scope.launch {
            // 等新尺寸完成测量后再滚动，否则会被旧内容高度/滚动范围吞掉
            androidx.compose.runtime.withFrameNanos { }
            androidx.compose.runtime.withFrameNanos { }
            val targetY = (centerRatio * newStageH - viewportSize.height / 2f).toInt().coerceAtLeast(0)
            vScroll.scrollTo(targetY.coerceAtMost(vScroll.maxValue.coerceAtLeast(0)))
        }
    }

    fun jumpToSlice(sliceIndex: Int) {
        if (sliceIndex <= 0) {
            selectedLine = null
            scope.launch { vScroll.scrollTo(0) }
            return
        }
        selectedLine = sliceIndex - 1
        val target = (slices[sliceIndex].start * scale - viewportSize.height * 0.3f).toInt().coerceAtLeast(0)
        scope.launch { vScroll.scrollTo(target) }
    }

    Dialog(
        onDismissRequest = { decide(LongImageCropDecision.Cancel) },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (queueTotal > 1) "长图裁剪（第 $queueIndex/$queueTotal 张）" else "长图裁剪",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = fileName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (preview != null && canCrop) {
                    Text(
                        text = "原图 ${imgW}×${imgH}px，高度超过 ${LONG_IMAGE_MAX_HEIGHT}px，NGA 会明显压缩长图。" +
                            "建议拆成 ${max(1, defaultCuts(imgH).size + 1)} 张上传，保留清晰度。" +
                            "可拖动切线调整位置，或双击空白处添加/双击切线删除。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OverviewPanel(
                            preview = preview,
                            cuts = cuts,
                            imgWidth = imgW,
                            imgHeight = imgH,
                            selectedLine = selectedLine,
                            scrollTopFraction = if (stageHpx > 0f) vScroll.value / stageHpx else 0f,
                            viewportHeightFraction = if (stageHpx > 0f) viewportSize.height / stageHpx else 1f,
                            onJumpFraction = { ratio ->
                                val target = (ratio * stageHpx - viewportSize.height * 0.5f).toInt().coerceAtLeast(0)
                                scope.launch { vScroll.scrollTo(target) }
                            },
                            modifier = Modifier
                                .width(48.dp)
                                .fillMaxHeight(),
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            // 缩放工具条
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "预览",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                CompactButton(
                                    text = "−",
                                    enabled = scale > 0.2f,
                                    onClick = { applyZoom((scale - 0.2f).coerceAtLeast(0.2f)) },
                                )
                                Text(
                                    text = "${(scale * 100).roundToInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.widthIn(min = 40.dp),
                                )
                                CompactButton(
                                    text = "＋",
                                    enabled = scale < 3f,
                                    onClick = { applyZoom((scale + 0.2f).coerceAtMost(3f)) },
                                )
                                CompactButton(
                                    text = "适应宽度",
                                    enabled = zoom != null,
                                    onClick = { applyZoom(null) },
                                )
                            }

                            // 主预览视口（可纵向/横向滚动）
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                    .onGloballyPositioned { coords ->
                                        viewportSize = coords.size
                                        val p = coords.positionInRoot()
                                        viewportRootTop = p.y
                                        viewportRootBottom = p.y + coords.size.height
                                    },
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(vScroll)
                                        .horizontalScroll(hScroll),
                                ) {
                                    val contentWpx = max(stageWpx, viewportSize.width.toFloat())
                                    Box(
                                        modifier = Modifier
                                            .width(pxToDp(contentWpx))
                                            .height(pxToDp(stageHpx)),
                                        contentAlignment = Alignment.TopCenter,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(pxToDp(stageWpx), pxToDp(stageHpx))
                                                .onGloballyPositioned { stageCoords = it }
                                                .pointerInput(scale, imgH) {
                                                    val lineHitHalfPx = with(density) { 22.dp.toPx() }
                                                    val edgePx = with(density) { 44.dp.toPx() }
                                                    val touchSlop = viewConfiguration.touchSlop
                                                    val doubleTapTimeout = viewConfiguration.doubleTapTimeoutMillis
                                                    var lastTapTime = 0L
                                                    var lastTapRoot = Offset.Unspecified
                                                    var lastTapLine: Int? = null
                                                    var lastTapSourceY = 0f

                                                    fun stageTop(): Float = stageCoords?.positionInRoot()?.y ?: 0f

                                                    fun handleTap(
                                                        downTime: Long,
                                                        downRoot: Offset,
                                                        sourceY: Float,
                                                        hitLine: Int?,
                                                    ) {
                                                        val isDouble = lastTapTime != 0L &&
                                                            downTime - lastTapTime in 0..doubleTapTimeout &&
                                                            lastTapRoot != Offset.Unspecified &&
                                                            (downRoot - lastTapRoot).getDistance() <= touchSlop * 2
                                                        if (isDouble) {
                                                            val targetLine = hitLine ?: lastTapLine
                                                            if (targetLine != null && targetLine in cuts.indices) {
                                                                cuts = cuts.toMutableList().also { it.removeAt(targetLine) }
                                                                selectedLine = null
                                                            } else {
                                                                val inserted = insertCutAt(cuts, sourceY, imgH)
                                                                if (inserted != null) {
                                                                    cuts = inserted.cuts
                                                                    selectedLine = inserted.index
                                                                }
                                                            }
                                                            lastTapTime = 0L
                                                            lastTapRoot = Offset.Unspecified
                                                            lastTapLine = null
                                                        } else {
                                                            lastTapTime = downTime
                                                            lastTapRoot = downRoot
                                                            lastTapLine = hitLine
                                                            lastTapSourceY = sourceY
                                                            selectedLine = hitLine
                                                        }
                                                    }

                                                    fun updateCutFromPointer(rootY: Float) {
                                                        val idx = draggingIndex ?: return
                                                        if (idx !in cuts.indices) return
                                                        val raw = (rootY - stageTop()) / scale
                                                        val clamped = clampCut(cuts, idx, raw, imgH)
                                                        if (cuts[idx] != clamped) {
                                                            cuts = cuts.toMutableList().also { it[idx] = clamped }
                                                        }
                                                    }

                                                    coroutineScope {
                                                        awaitEachGesture {
                                                            val down = awaitFirstDown(requireUnconsumed = false)
                                                            val downStageTop = stageTop()
                                                            val downRoot = Offset(down.position.x, downStageTop + down.position.y)
                                                            val sourceYAtDown = down.position.y / scale
                                                            val hit = cuts.indices
                                                                .minByOrNull { abs(cuts[it] * scale - down.position.y) }
                                                                ?.takeIf { abs(cuts[it] * scale - down.position.y) <= lineHitHalfPx }
                                                            if (hit != null) {
                                                                down.consume()
                                                                selectedLine = hit
                                                                draggingIndex = hit
                                                                var dragged = false
                                                                var lastRootY = downRoot.y
                                                                var lastTime = down.uptimeMillis
                                                                val autoScrollJob = launch {
                                                                    while (true) {
                                                                        val vpTop = viewportRootTop
                                                                        val vpBottom = viewportRootBottom
                                                                        var dy = 0f
                                                                        if (vpBottom > vpTop) {
                                                                            if (lastRootY < vpTop + edgePx) {
                                                                                dy = -min(18f, max(1f, (vpTop + edgePx - lastRootY) / 4f))
                                                                            } else if (lastRootY > vpBottom - edgePx) {
                                                                                dy = min(18f, max(1f, (lastRootY - (vpBottom - edgePx)) / 4f))
                                                                            }
                                                                        }
                                                                        if (dy != 0f) {
                                                                            val consumed = vScroll.scrollBy(dy)
                                                                            if (consumed != 0f) updateCutFromPointer(lastRootY)
                                                                        }
                                                                        delay(16)
                                                                    }
                                                                }
                                                                try {
                                                                    while (true) {
                                                                        val event = awaitPointerEvent()
                                                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                                                        if (!change.pressed) {
                                                                            change.consume()
                                                                            break
                                                                        }
                                                                        change.consume()
                                                                        lastTime = change.uptimeMillis
                                                                        val rootY = stageTop() + change.position.y
                                                                        lastRootY = rootY
                                                                        if (abs(change.position.y - down.position.y) > touchSlop) dragged = true
                                                                        updateCutFromPointer(rootY)
                                                                    }
                                                                } finally {
                                                                    autoScrollJob.cancel()
                                                                    draggingIndex = null
                                                                }
                                                                if (!dragged) {
                                                                    handleTap(down.uptimeMillis, downRoot, sourceYAtDown, hit)
                                                                }
                                                            } else {
                                                                // 空白处：不消费事件，把拖动留给父级滚动；只识别点击/双击
                                                                var moved = false
                                                                while (true) {
                                                                    val event = awaitPointerEvent()
                                                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                                                    if (!change.pressed) break
                                                                    val dist = (change.position - down.position).getDistance()
                                                                    if (dist > touchSlop || (change.isConsumed && dist > 1f)) {
                                                                        moved = true
                                                                        break
                                                                    }
                                                                }
                                                                if (!moved) {
                                                                    handleTap(down.uptimeMillis, downRoot, sourceYAtDown, null)
                                                                }
                                                            }
                                                        }
                                                    }
                                                },
                                        ) {
                                            Image(
                                                bitmap = preview,
                                                contentDescription = "长图预览",
                                                modifier = Modifier.fillMaxSize(),
                                                contentScale = ContentScale.FillBounds,
                                            )
                                            // 切线与刀位标签
                                            Canvas(modifier = Modifier.fillMaxSize()) {
                                                cuts.forEachIndexed { i, cut ->
                                                    val y = cut * scale
                                                    val active = i == selectedLine || i == draggingIndex
                                                    drawLine(
                                                        color = if (active) Color(0xFF2F80ED) else Color(0xFFFF8F1F),
                                                        start = Offset(0f, y),
                                                        end = Offset(size.width, y),
                                                        strokeWidth = if (active) 2.5.dp.toPx() else 1.5.dp.toPx(),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                // 刀位标签固定在视口右缘（跟随纵向滚动，不随横向滚动跑出视野）
                                Box(modifier = Modifier.matchParentSize()) {
                                    cuts.forEachIndexed { i, cut ->
                                        val active = i == selectedLine || i == draggingIndex
                                        val labelOffset = (cut * scale - vScroll.value - lineHalfPx).roundToInt()
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(24.dp)
                                                .offset { IntOffset(0, labelOffset) },
                                        ) {
                                            Text(
                                                text = "✂ ${formatCutPx(cut)}px",
                                                color = Color.White,
                                                fontSize = 10.sp,
                                                modifier = Modifier
                                                    .align(Alignment.CenterEnd)
                                                    .background(
                                                        color = if (active) Color(0xFF2F80ED) else Color(0xCC1F1F1F),
                                                        shape = RoundedCornerShape(4.dp),
                                                    )
                                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 切线工具栏
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CompactOutlinedButton("＋添加切线") {
                            val centerSourceY = (vScroll.value + viewportSize.height / 2f) / scale
                            val inserted = insertCutAt(cuts, centerSourceY, imgH)
                            if (inserted != null) {
                                cuts = inserted.cuts
                                selectedLine = inserted.index
                            }
                        }
                        CompactOutlinedButton(
                            text = "删除选中切线",
                            enabled = selectedLine != null && selectedLine!! in cuts.indices,
                            onClick = {
                                val idx = selectedLine
                                if (idx != null && idx in cuts.indices) {
                                    cuts = cuts.toMutableList().also { it.removeAt(idx) }
                                    selectedLine = null
                                }
                            },
                        )
                        CompactOutlinedButton(
                            text = "清除所有切线",
                            enabled = cuts.isNotEmpty(),
                            onClick = {
                                cuts = emptyList()
                                selectedLine = null
                            },
                        )
                        CompactOutlinedButton("重置均分") {
                            cuts = defaultCuts(imgH)
                            selectedLine = null
                        }
                    }

                    // 底部分段高度标签（可点击跳转到对应切线）
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        slices.forEachIndexed { i, slice ->
                            val oversize = isOversizeSlice(slice)
                            val isSelected = (i == 0 && selectedLine == null) ||
                                (i > 0 && selectedLine == i - 1)
                            val bg = when {
                                isSelected -> MaterialTheme.colorScheme.primary
                                oversize -> Color(0xFFFFF0D9)
                                else -> Color(0xFFE8F5E9)
                            }
                            val fg = when {
                                isSelected -> MaterialTheme.colorScheme.onPrimary
                                oversize -> Color(0xFF9A5B00)
                                else -> Color(0xFF2E7D32)
                            }
                            val borderColor = when {
                                oversize -> Color(0xFFE6A23C)
                                else -> Color(0xFF67C23A).copy(alpha = 0.55f)
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = bg,
                                modifier = Modifier
                                    .border(1.dp, borderColor, RoundedCornerShape(6.dp))
                                    .clickable { jumpToSlice(i) },
                            ) {
                                Text(
                                    text = "第 ${i + 1} 段 · ${slice.height}px" + if (oversize) " ⚠" else "",
                                    color = fg,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }

                    if (!validation.ok) {
                        Text(
                            text = validation.error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    val oversized = slices.filter { isOversizeSlice(it) }
                    if (oversized.isNotEmpty()) {
                        Text(
                            text = oversized.joinToString("；") { "第 ${it.index + 1} 段（${it.height}px）" } +
                                " 超过 ${LONG_IMAGE_MAX_HEIGHT}px，上传后可能被 NGA 压缩；仍可继续裁剪并上传。",
                            color = Color(0xFFB26A00),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (slices.size > LONG_IMAGE_MANY_SLICES) {
                        Text(
                            text = "将拆成 ${slices.size} 张，数量较多，可能触及单帖附件数量上限，也可能影响阅读；可考虑「原图上传」。",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = autoInsert,
                            enabled = canCrop,
                            onCheckedChange = { autoInsert = it },
                        )
                        Text(
                            text = "裁剪上传后自动插入正文（折叠收起，按顺序连排）",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = if (preview == null) {
                            "图片预览生成失败，无法裁剪；可原图上传或取消。"
                        } else {
                            "原图 ${imgW}×${imgH}px，像素超过 ${LONG_IMAGE_MAX_PIXELS / 1_000_000} 千万，内存占用过大，" +
                                "当前仅支持原图上传或取消。"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { decide(LongImageCropDecision.Cancel) }) {
                        Text("取消")
                    }
                    OutlinedButton(onClick = { decide(LongImageCropDecision.Original) }) {
                        Text("原图上传")
                    }
                    Button(
                        enabled = canCrop && validation.ok,
                        onClick = {
                            decide(LongImageCropDecision.Slices(cuts.sorted(), autoInsert))
                        },
                    ) {
                        Text("裁剪并上传")
                    }
                }
            }
        }
    }
}

/** 左侧整图总览条：切点 + 当前可视窗口，点击任意位置跳转 */
@Composable
private fun OverviewPanel(
    preview: ImageBitmap,
    cuts: List<Int>,
    imgWidth: Int,
    imgHeight: Int,
    selectedLine: Int?,
    scrollTopFraction: Float,
    viewportHeightFraction: Float,
    onJumpFraction: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var ovSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val renderWpx: Float
    val renderHpx: Float
    if (ovSize.width > 0 && ovSize.height > 0 && imgWidth > 0 && imgHeight > 0) {
        val ovScale = min(ovSize.width.toFloat() / imgWidth, ovSize.height.toFloat() / imgHeight)
        renderWpx = imgWidth * ovScale
        renderHpx = imgHeight * ovScale
    } else {
        renderWpx = 0f
        renderHpx = 0f
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .onGloballyPositioned { ovSize = it.size },
        contentAlignment = Alignment.Center,
    ) {
        if (renderWpx > 0f && renderHpx > 0f) {
            Box(
                modifier = Modifier
                    .size(
                        with(density) { renderWpx.toDp() },
                        with(density) { renderHpx.toDp() },
                    )
                    .pointerInput(renderWpx, renderHpx) {
                        detectTapGestures { pos ->
                            onJumpFraction((pos.y / renderHpx).coerceIn(0f, 1f))
                        }
                    },
            ) {
                Image(
                    bitmap = preview,
                    contentDescription = "长图总览",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.FillBounds,
                )
                Canvas(modifier = Modifier.fillMaxSize()) {
                    cuts.forEachIndexed { i, cut ->
                        val y = size.height * cut / imgHeight
                        drawLine(
                            color = if (i == selectedLine) Color(0xFF2F80ED) else Color(0xFFFF8F1F),
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = if (i == selectedLine) 2.dp.toPx() else 1.dp.toPx(),
                        )
                    }
                }
                val topFrac = scrollTopFraction.coerceIn(0f, 1f)
                val heightFrac = viewportHeightFraction.coerceIn(0.02f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(with(density) { (renderHpx * heightFrac).toDp() })
                        .offset { IntOffset(0, (renderHpx * topFrac).roundToInt()) }
                        .background(Color(0x332F80ED))
                        .border(1.dp, Color(0xFF2F80ED)),
                )
            }
        }
    }
}

@Composable
private fun CompactButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp),
    ) {
        Text(text, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun CompactOutlinedButton(
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
    ) {
        Text(text, fontSize = 12.sp, maxLines = 1)
    }
}
