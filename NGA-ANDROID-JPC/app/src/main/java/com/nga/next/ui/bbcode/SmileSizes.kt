package com.nga.next.ui.bbcode

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.unit.IntSize
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Size
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 官方表情的**原始像素尺寸**（进程级缓存）。
 *
 * 为什么需要单独探测：Compose 的行内图片（`InlineTextContent` + `Placeholder`）必须在**排版前**
 * 就知道占位框大小，而表情图的实际宽高只有解码后才知道。官方网页里表情是 `<img>` 直接按
 * 图片的 CSS px 铺开（1 图片像素 = 1 CSS px），移动端对齐这个口径就是「1 图片像素 = 1 dp」。
 *
 * 做法：正文渲染时把本段用到的表情地址交给 [resolve]，由它用 **界面同一个**
 * [SingletonImageLoader]（`NgaApp` 里装配了 UA/大写 SNI 的图片客户端）按
 * `Size.ORIGINAL` 并发解码一次，拿到 [coil3.Image.width] / `height` 后落进 [sizes]。
 * 只管「量尺寸」，不做缩放决策——真正的 dp 换算与上限裁剪在 [dpOf]。
 *
 * 缓存与去重：
 * - [sizes]：URL → 原始像素宽高，命中后不再请求；
 * - [failed]：探测失败（网络错误 / 解码失败 / 尺寸非法）的标记，**不重试**，避免每帧一次
 *   网络请求；这些表情由调用方回落到 1.35em 占位；
 * - [inflight]：正在请求中的 URL。同一 URL 常被多个正文块同时引用（主楼 + 引用），
 *   靠它保证「同一地址只请求一次」；
 * - [revision]：Compose 的失效信号。尺寸是后台协程写入的，界面读这个 Int 就能在
 *   有尺寸到达时重组一次；写入只增不减，不会出现「重组 → 再写入」的循环。
 *
 * 线程约定：读（[sizesOf] / [revision]）在组合线程；写（[sizes] / [failed] / [revision]）
 * 只在 [resolve] 收尾处做，而 [resolve] 由 `LaunchedEffect` 调用，收尾时已回到主线程。
 */
internal object SmileSizes {

    /**
     * 小于这个边长的「图片」当探测失败处理：1×1 的追踪像素之类只会渲染成看不见的空白，
     * 还不如回落到 1.35em 的表情占位。
     */
    private const val MIN_SIDE_PX = 4

/**
     * 单边展示上限（dp，因 1px = 1dp 这里直接按像素判）。
     *
     * 2026-12-15 实机验收修正：早期上限 200dp，结果一张 96px 的「大表情」直接把楼层正文的
     * 行高压过去了——Compose 的行内图片不会按占位框自动撑高**段落**的行距，
     * 图片底部会盖住下一行（主楼的日期被表情压住，实测截图确认）。
     * 现在改成 3em（14sp 正文 ≈ 42dp）：比原 1.35em（≈19dp）大一圈，宽高比严格保持，
     * 同时正文块把 `lineHeight` 抬到同等高度（见 `BbCodeContent`），行距与图片高度对齐、不重叠。
     * 超过 42dp 的表情按最长边等比缩到 42dp，仍不拉伸。
     */
    private const val MAX_SIDE_PX = 42

    private val sizes = ConcurrentHashMap<String, IntSize>()
    private val failed: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val inflight: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val revisionState = mutableIntStateOf(0)

    /** 尺寸表版本号：组合里读一下即可在有新尺寸到达时重组；值只增不减。 */
    val revision: Int get() = revisionState.intValue

    /** 取已探测到的原始像素尺寸；没有的不放进结果（调用方据此回落 1.35em）。 */
    fun sizesOf(urls: Collection<String>): Map<String, IntSize> {
        if (urls.isEmpty()) return emptyMap()
        val out = HashMap<String, IntSize>(urls.size)
        for (url in urls) {
            sizes[url]?.let { out[url] = it }
        }
        return out
    }

    /**
     * 原始像素尺寸 → 展示尺寸（dp），宽高比严格保持。
     *
     * 不合法（非正、过小）返回 null，调用方回落 1.35em；超过 [MAX_SIDE_PX] 时等比缩到上限。
     */
    fun dpOf(px: IntSize): IntSize? {
        if (px.width < MIN_SIDE_PX || px.height < MIN_SIDE_PX) return null
        val longest = max(px.width, px.height)
        if (longest <= MAX_SIDE_PX) return px
        val scale = MAX_SIDE_PX.toFloat() / longest
        return IntSize(
            // 极限细长图缩完可能不足 1dp，兜个 1：0 宽占位在 Text 里是一根看不见的缝
            (px.width * scale).roundToInt().coerceAtLeast(1),
            (px.height * scale).roundToInt().coerceAtLeast(1),
        )
    }

    /**
     * 补齐 [urls] 里还没探测过的表情尺寸。可重复调用（幂等）：已命中、已失败、正在请求的
     * 地址都会跳过，只有真正没量过的才会发起请求。
     *
     * 在 `LaunchedEffect` 里调用；请求并发（`async` + `awaitAll`），一张慢图不拖累其它表情，
     * 解压全在 `Dispatchers.IO`，主线程只做最后的状态写入。
     */
    suspend fun resolve(context: Context, urls: Collection<String>) {
        if (urls.isEmpty()) return
        // ConcurrentHashMap 的 `in` 会被编译成 containsValue（KT-18053 → 编译器直接报错），
        // 这里必须显式用 containsKey / contains 判存在
        val todo = urls.filter { !sizes.containsKey(it) && !failed.contains(it) && inflight.add(it) }
        if (todo.isEmpty()) return
        try {
            val loader = SingletonImageLoader.get(context)
            val fetched = coroutineScope {
                todo.map { url -> async { url to probe(loader, context, url) } }.awaitAll()
            }
            var changed = false
            for ((url, px) in fetched) {
                if (px != null) {
                    sizes[url] = px
                    changed = true
                } else {
                    failed.add(url)
                }
            }
            if (changed) revisionState.intValue += 1
        } finally {
            // 成功/失败都已落库，取消（块被移出组合等）则放回，交给下次组合重试
            for (url in todo) inflight.remove(url)
        }
    }

    /** 量一张图的原始像素宽高；任何失败都返回 null（由调用方当成「无尺寸」）。 */
    private suspend fun probe(loader: ImageLoader, context: Context, url: String): IntSize? {
        // 单张失败不能拖垮整段正文：除取消外一律吞成「无尺寸」，界面回落 1.35em
        return try {
            withContext(Dispatchers.IO) {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    // Size.ORIGINAL：不做采样，解码出来就是图片自己的像素尺寸
                    .size(Size.ORIGINAL)
                    // 探测请求的尺寸键与界面上那次请求不同（界面按占位框的像素尺寸取图），
                    // 内存缓存复用不到，留着只是白占内存；磁盘缓存保持默认，界面取图仍能命中。
                    .memoryCachePolicy(CachePolicy.DISABLED)
                    .build()
                when (val result = loader.execute(request)) {
                    is SuccessResult -> {
                        val image = result.image
                        IntSize(image.width, image.height)
                    }
                    else -> null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            null
        }
    }
}