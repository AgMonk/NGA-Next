package com.nga.next.ui.image

import android.widget.Toast
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import kotlinx.coroutines.launch

/**
 * 附件基址（`read.php` 的 `__GLOBAL._ATTACH_BASE_VIEW`）。
 *
 * 用 CompositionLocal 而不是逐层传参：`BbCodeContent` 的递归组件有六七个，
 * 每层加一个几乎恒定不变的参数只会让签名越来越长。
 */
val LocalAttachBase = staticCompositionLocalOf<String?> { null }

/** 楼层正文配图的最大高度：长截图按比例缩到这个高度以内，避免一楼占满整屏。 */
private val MAX_IMAGE_HEIGHT = 520.dp

/**
 * 正文图片按原始尺寸（1px = 1dp，对齐网页 CSS px）适配可用区域：
 * 小图保持原尺寸不放大，大图等比缩到 [maxWidthDp] / [maxHeightDp] 以内。
 *
 * @return 适配后的 `宽 to 高`（dp）；宽高校验不通过返回 null。
 */
internal fun fitNaturalImageSize(
    naturalWidth: Int,
    naturalHeight: Int,
    maxWidthDp: Float,
    maxHeightDp: Float,
): Pair<Float, Float>? {
    if (naturalWidth <= 0 || naturalHeight <= 0 || maxWidthDp <= 0f || maxHeightDp <= 0f) return null
    val scale = minOf(1f, maxWidthDp / naturalWidth, maxHeightDp / naturalHeight)
    return (naturalWidth * scale) to (naturalHeight * scale)
}

/**
 * 正文图片（`[img]` / `[attach]`）。
 *
 * - 地址归一交给 [NgaImageUrl.direct]（相对附件路径 → `img.nga.cn/attachments/…`）；
 * - 站内图床给了候选列表，**首个失败自动换下一个**（`img.nga.cn` 偶发 404/超时会重试；
 *   注意 178 全系与 `img9.nga.cn` 已失效，当前只剩 `img.nga.cn` 一个真节点，
 *   见 [NgaImageUrl] 的实测表），全部失败才显示「图片加载失败」；
 * - 正文图片传 [fitNaturalSize]：按原图尺寸（1px = 1dp）显示，小图不放大、大图限宽限高；
 *   对齐网页 `img { max-width: 100%; height: auto }` 的口径（老帖里 65×17 的徽标不会被拉成整屏）；
 * - 其他调用点保持按宽铺满。
 *
 * @param fitNaturalSize 是否按原图尺寸适配（正文 `[img]` 使用）
 * @param fillWidth 是否占满父容器宽度；行内流式图片（版头多个小图并排）传 false 按内容包裹
 * @param onClick 自定义点击行为（如 `[url][img]…[/img][/url]` 打开链接）；null 时沿用全屏查看器
 */
@Composable
fun NgaImage(
    url: String?,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    fitNaturalSize: Boolean = false,
    fillWidth: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val attachBase = LocalAttachBase.current
    // A15：点击进全屏查看器（正文里统一挂，楼层自己提供图集），长按直接存相册
    val opener = LocalImageOpener.current
    val scope = rememberCoroutineScope()
    val direct = remember(url, attachBase) { NgaImageUrl.direct(url, attachBase) }
    // 查看器/保存统一用原图地址（去掉 `.medium.jpg` 等后缀），也与 collectImageUrls 的口径一致
    val original = remember(direct) { direct?.let(NgaImageUrl::stripThumb) }
    val clickAction: (() -> Unit)? = onClick ?: if (opener != null && original != null) {
        { opener(original) }
    } else {
        null
    }
    val clickable = if (original == null || clickAction == null) Modifier else Modifier.combinedClickable(
        onClick = { clickAction() },
        onLongClick = {
            scope.launch {
                val outcome = saveToGallery(context, original)
                val text = outcome.fold(
                    onSuccess = { "已保存到 $it" },
                    onFailure = { "保存失败：${it.message ?: "未知错误"}" },
                )
                Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
            }
        },
    )
    val candidates = remember(direct) { direct?.let(NgaImageUrl::candidates).orEmpty() }
    if (candidates.isEmpty()) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("图片地址不可用", style = MaterialTheme.typography.labelMedium)
        }
        return
    }

    var index by remember(candidates) { mutableIntStateOf(0) }
    val model = candidates.getOrNull(index)
    var naturalSize by remember(direct) { mutableStateOf<IntSize?>(null) }

    if (fitNaturalSize) {
        BoxWithConstraints(
            modifier = if (fillWidth) modifier.fillMaxWidth() else modifier,
            contentAlignment = if (fillWidth) Alignment.Center else Alignment.TopStart,
        ) {
            val fitted = naturalSize?.let { size ->
                fitNaturalImageSize(size.width, size.height, maxWidth.value, MAX_IMAGE_HEIGHT.value)
            }
            val placeholderModifier = if (fillWidth) {
                Modifier.fillMaxWidth().heightIn(min = 72.dp)
            } else {
                Modifier.size(36.dp)
            }
            // 请求尺寸按正文框宽度 / 高度上限换算成像素，避免首次加载被占位框尺寸下采样；
            // INEXACT 禁止 Coil 放大原图，保证小图仍按原始像素尺寸（1px = 1dp）显示。
            val density = LocalDensity.current
            val requestWidth = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
            val requestHeight = with(density) { MAX_IMAGE_HEIGHT.roundToPx() }.coerceAtLeast(1)
            val request = remember(context, model, requestWidth, requestHeight) {
                ImageRequest.Builder(context)
                    .data(model)
                    .size(requestWidth, requestHeight)
                    .precision(Precision.INEXACT)
                    .crossfade(true)
                    .build()
            }
            val loadingIndicator = @Composable {
                CircularProgressIndicator(
                    modifier = Modifier.size(if (fillWidth) 24.dp else 18.dp),
                    strokeWidth = 2.dp,
                )
            }
            SubcomposeAsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                onSuccess = { state ->
                    val intrinsic = state.painter.intrinsicSize
                    if (intrinsic.width > 0f && intrinsic.height > 0f) {
                        naturalSize = IntSize(intrinsic.width.toInt(), intrinsic.height.toInt())
                    }
                },
                // 加载中不给图片节点固定 36dp 占位约束，让 Coil 拿到的仍是正文可用宽度
                modifier = (if (fitted != null) Modifier.size(fitted.first.dp, fitted.second.dp) else Modifier)
                    .clip(RoundedCornerShape(6.dp))
                    .then(clickable),
                loading = {
                    Box(placeholderModifier, contentAlignment = Alignment.Center) {
                        loadingIndicator()
                    }
                },
                error = {
                    if (index < candidates.lastIndex) {
                        LaunchedEffect(index) { index += 1 }
                        Box(placeholderModifier, contentAlignment = Alignment.Center) {
                            loadingIndicator()
                        }
                    } else {
                        Box(placeholderModifier.padding(vertical = if (fillWidth) 8.dp else 0.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = if (fillWidth) "图片加载失败" else "[图片]",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                },
            )
        }
        return
    }

    SubcomposeAsyncImage(
        model = ImageRequest.Builder(context)
            .data(model)
            .precision(Precision.INEXACT)
            .crossfade(true)
            .build(),
        contentDescription = contentDescription,
        contentScale = ContentScale.FillWidth,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = MAX_IMAGE_HEIGHT)
            .clip(RoundedCornerShape(6.dp))
            .then(clickable),
        loading = {
            Box(Modifier.fillMaxWidth().heightIn(min = 72.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            }
        },
        error = {
            // 换节点重试：只在还有候选时前进一格，避免无限循环
            if (index < candidates.lastIndex) {
                LaunchedEffect(index) { index += 1 }
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            } else {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "图片加载失败",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        },
    )
}
