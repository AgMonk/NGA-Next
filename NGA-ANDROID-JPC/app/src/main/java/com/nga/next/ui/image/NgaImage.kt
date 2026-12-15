package com.nga.next.ui.image

import android.widget.Toast
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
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
 * 正文图片（`[img]` / `[attach]`）。
 *
 * - 地址归一交给 [NgaImageUrl.direct]（相对附件路径 → `img.nga.cn/attachments/…`）；
 * - 站内图床给了候选列表，**首个失败自动换下一个**（`img.nga.cn` 偶发 404/超时会重试；
 *   注意 178 全系与 `img9.nga.cn` 已失效，当前只剩 `img.nga.cn` 一个真节点，
 *   见 [NgaImageUrl] 的实测表），全部失败才显示「图片加载失败」；
 * - 不做点击放大（全屏查看放后续版本），保持与旧 App 的「正文内按宽铺满」一致。
 */
@Composable
fun NgaImage(
    url: String?,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val context = LocalContext.current
    val attachBase = LocalAttachBase.current
    // A15：点击进全屏查看器（正文里统一挂，楼层自己提供图集），长按直接存相册
    val opener = LocalImageOpener.current
    val scope = rememberCoroutineScope()
    val direct = remember(url, attachBase) { NgaImageUrl.direct(url, attachBase) }
    val clickable = if (direct == null) Modifier else Modifier.combinedClickable(
        onClick = { opener?.invoke(direct) },
        onLongClick = {
            scope.launch {
                val outcome = saveToGallery(context, direct)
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

    SubcomposeAsyncImage(
        model = ImageRequest.Builder(context)
            .data(model)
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
                Text("图片加载中…", style = MaterialTheme.typography.labelMedium)
            }
        },
        error = {
            // 换节点重试：只在还有候选时前进一格，避免无限循环
            if (index < candidates.lastIndex) {
                LaunchedEffect(index) { index += 1 }
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                    Text("换节点重试…", style = MaterialTheme.typography.labelMedium)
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
