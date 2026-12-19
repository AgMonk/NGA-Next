package com.nga.next.ui.image

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import coil3.toBitmap
import com.nga.bbscode.BbsCodeMedia
import com.nga.bbscode.BbsMediaKind
import com.nga.bbscode.BbsNode
import com.nga.bbscode.TagNode
import com.nga.bbscode.TextNode
import com.nga.next.ui.common.ShareLinks
import com.nga.next.ui.components.NgaIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import coil3.SingletonImageLoader

/**
 * 正文图片的「点击放大」入口（A15）。
 *
 * 用 CompositionLocal 而不是给 `BbCodeContent` 的七八个递归组件逐个加参数：
 * 图片点击是全局行为，跟层级的形状无关。
 */
val LocalImageOpener = staticCompositionLocalOf<((String) -> Unit)?> { null }

/**
 * 把一层楼的 BBCode 里所有图片按出现顺序归一成直连地址（A15 全屏查看用）。
 *
 * 只收 `[img]` / `[attach]` 里**不是纯数字**的内容：纯数字是 `aid`，要 `attachs` 表映射，
 * 与 `BbCodeContent` 的占位口径保持一致，不猜 URL。相册 `[album]` 有自己的查看器序列，不收。
 *
 * 6.9 起按**地址后缀**过滤：`[img]./mon_x.mp4[/img]` 这类混写会被渲染成视频卡，
 * 不能进图片查看器；反过来 `[flash]./mon_x.jpg[/flash]` 是图片，要收进来。
 */
fun collectImageUrls(nodes: List<BbsNode>, attachBase: String?): List<String> {
    val out = ArrayList<String>()
    fun push(src: String) {
        if (src.isEmpty() || src.toLongOrNull() != null) return
        val kind = BbsCodeMedia.kindOf(src)
        if (kind == BbsMediaKind.VIDEO || kind == BbsMediaKind.AUDIO) return
        NgaImageUrl.original(src, attachBase)?.let { if (it !in out) out += it }
    }
    fun walk(list: List<BbsNode>) {
        for (node in list) {
            if (node !is TagNode) continue
            when (node.name) {
                // `[attach]` 里是落盘名/路径：查不到附件表也当路径试一次，与原口径一致
                "img", "attach" -> push(BbsCodeMedia.addressOf(node))
                // `[flash]`/`[media]` 只有后缀是图片才收（视频/音频归媒体卡）
                "flash", "media" -> {
                    val raw = BbsCodeMedia.addressOf(node)
                    if (BbsCodeMedia.kindOf(raw) == BbsMediaKind.IMAGE) push(raw)
                }
                else -> walk(node.children)
            }
        }
    }
    walk(nodes)
    return out
}

/**
 * 合并正文图集与附件图片：同一地址只保留第一次出现的位置，
 * 避免正文 `[img]`/`[attach]` 与 `attachs` 表是同一张图时在查看器里重复计数。
 */
internal fun mergeImageGallery(bodyUrls: List<String>, attachUrls: List<String>): List<String> =
    (bodyUrls + attachUrls).distinct()

/**
 * 全屏图片查看器：左右翻页 + 双指缩放 + 双击放大 + 保存到相册。
 *
 * 与旧 App 的 `ImagePreview` 对齐的三点：黑底、单图可捏合放大、多图可左右滑；
 * 保存走 MediaStore（Android 10+ 免权限），10 以下落到应用外部目录并提示实际路径。
 */
@Composable
fun ImageViewerDialog(
    images: List<String>,
    startIndex: Int,
    onDismiss: () -> Unit,
) {
    if (images.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = startIndex.coerceIn(0, images.lastIndex),
        pageCount = { images.size },
    )
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun save(url: String) {
        if (saving) return
        saving = true
        scope.launch {
            val outcome = saveToGallery(context, url)
            saving = false
            message = outcome.fold(
                onSuccess = { "已保存到 $it" },
                onFailure = { "保存失败：${it.message ?: "未知错误"}" },
            )
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxSize()) {
                HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                    ZoomableImage(
                        url = images[page],
                        onLongPress = { save(images[page]) },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter)
                        .systemBarsPadding()
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) { Text("关闭", color = Color.White) }
                    Text(
                        text = "${pagerState.currentPage + 1}/${images.size}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            val url = images[pagerState.currentPage]
                            ShareLinks.copy(context, ShareLinks.imageBbCode(url), "已复制 BBCode")
                        },
                    ) { Text("复制 BBCode", color = Color.White) }
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(end = 12.dp),
                            color = Color.White,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        TextButton(onClick = { save(images[pagerState.currentPage]) }) {
                            Text("保存", color = Color.White)
                        }
                    }
                }

                message?.let { text ->
                    Column(
                        modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(text, color = Color.White, style = MaterialTheme.typography.labelMedium)
                        TextButton(onClick = { message = null }) { Text("知道了", color = Color.White) }
                    }
                }
            }
        }
    }
}

/**
 * 单张图：双指缩放（0.8–4×）+ 放大后拖动 + 双击 1×/2.5× 切换。
 *
 * 缩放用 `graphicsLayer` 而不是改内容尺寸，翻页时不会因为尺寸变化重排；
 * `offset` 只在放大后才允许拖动，避免 1× 时把图拖出屏幕。
 *
 * **6.13 修复点**：这里不能挂 `detectTransformGestures`——它无条件消费单指拖动，
 * 外层 `HorizontalPager` 收不到拖拽，页码就永远停在 `1/N`。
 * 改成自己收事件、按 [ViewerGesture.shouldClaim] 决定要不要消费：
 * 多指或已放大才接，1× 单指放行给 Pager 翻页。
 */
@Composable
private fun ZoomableImage(url: String, onLongPress: () -> Unit) {
    val context = LocalContext.current
    var scale by remember(url) { mutableFloatStateOf(1f) }
    var offset by remember(url) { mutableStateOf(Offset.Zero) }

    SubcomposeAsyncImage(
        model = ImageRequest.Builder(context)
            .data(url)
            // 不放大原图，避免大图查看器的缓存位图反过来影响正文图片的原始尺寸判断
            .precision(Precision.INEXACT)
            .crossfade(true)
            .build(),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(url) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var anyPressed = true
                    while (anyPressed) {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (ViewerGesture.shouldClaim(scale, pressedCount)) {
                            val zoomChange = event.calculateZoom()
                            val pan = event.calculatePan()
                            scale = ViewerGesture.nextScale(scale, zoomChange)
                            val (nx, ny) = ViewerGesture.nextOffset(
                                scale = scale,
                                offsetX = offset.x,
                                offsetY = offset.y,
                                panX = pan.x,
                                panY = pan.y,
                            )
                            offset = Offset(nx, ny)
                            // 只在真正接管时才消费：消费了 Pager 就翻不动
                            event.changes.forEach { if (it.pressed) it.consume() }
                        }
                        anyPressed = event.changes.any { it.pressed }
                    }
                }
            }
            .pointerInput(url) {
                detectTapGestures(
                    onDoubleTap = {
                        scale = ViewerGesture.toggleDoubleTap(scale)
                        offset = Offset.Zero
                    },
                    onLongPress = { onLongPress() },
                )
            }
            .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
        loading = {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
        },
        error = {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = NgaIcons.BrokenImage,
                    contentDescription = "图片加载失败",
                    tint = Color.White,
                    modifier = Modifier.size(56.dp),
                )
            }
        },
    )
}

/**
 * 保存一张图到系统相册。
 *
 * Android 10+ 用 `MediaStore` 直接写 `Pictures/NGA-Next`，不需要任何运行时权限；
 * 10 以下 `MediaStore` 插入需要 `WRITE_EXTERNAL_STORAGE`，本 App 不申请存储权限，
 * 因此降级写到应用外部目录并返回真实路径给用户看（不做静默失败）。
 */
internal suspend fun saveToGallery(context: Context, url: String): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        val loader = SingletonImageLoader.get(context)
        val request = ImageRequest.Builder(context).data(url).build()
        val result = loader.execute(request)
        val bitmap = (result as? coil3.request.SuccessResult)?.image?.toBitmap()
            ?: error("下载失败")
        val name = "NGA-Next_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.png"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/NGA-Next")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("无法写入相册")
            resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                ?: error("无法写入相册")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "相册/Pictures/NGA-Next"
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "NGA-Next")
            dir.mkdirs()
            val file = File(dir, name)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            file.absolutePath
        }
    }
}