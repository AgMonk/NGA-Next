package com.nga.next.ui.webview

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.nga.bbscode.BbsNode
import com.nga.bbscode.HtmlAttach
import com.nga.bbscode.HtmlAttachResolver
import com.nga.bbscode.HtmlRenderOptions
import com.nga.bbscode.HtmlUrlRewriter
import com.nga.bbscode.TagNode
import com.nga.bbscode.renderBbsCodeHtml
import com.nga.next.app.NgaApp
import com.nga.next.ui.bbcode.BbCodeAttaches
import com.nga.next.ui.bbcode.Smiles
import com.nga.next.ui.image.LocalAttachBase
import com.nga.next.ui.image.NgaImageUrl
import com.nga.webapi.model.AttachItem

/**
 * BBCode 引擎 B 的 Compose 入口：AST → HTML（Kotlin）→ WebView 壳（assets）。
 *
 * 附件/表情 URL 归一在渲染前完成（[NgaImageUrl] / [Smiles]），壳页里不再出现
 * `./mon_…` 相对路径。站内链接经 JS 桥回传（[BbsCodeJsBridge.Callbacks.onInternalLink]）
 * 由宿主路由打开；外链同理交给宿主决定浏览器。
 *
 * 生命周期：`factory` 里从池取 WebView 并挂桥；离开组合（DisposableEffect onDispose）
 * 时归还池——摘树、解桥、清内容。池上限 8 个，超限 LRU 复用。
 */
@Composable
fun BbsCodeWebViewBlock(
    nodes: List<BbsNode>,
    modifier: Modifier = Modifier,
    dark: Boolean,
    onOpenTid: ((Long) -> Unit)? = null,
    onOpenStid: ((Long) -> Unit)? = null,
    onOpenUid: ((Long) -> Unit)? = null,
    onOpenUrl: ((String) -> Unit)? = null,
    onImageClick: ((String) -> Unit)? = null,
    /** `[pid]` 点击：`(pid, tid?)`，对齐原生引擎/ web-vite（tid 缺失时宿主反查）。 */
    onOpenPid: ((Long, Long?) -> Unit)? = null,
    /** `[pid]` 尾部「+」速览回调。 */
    onOpenPidPlus: ((Long) -> Unit)? = null,
    /** 本楼附件表：`[attach]落盘名[/attach]` 要靠它还原成图片/下载行（6.13）。 */
    attaches: List<AttachItem> = emptyList(),
    /** 骰子种子元数据：作者 ID（默认 0；三者皆 0 时骰子降级显示，不崩）。 */
    authorId: Long = 0L,
    /** 骰子种子元数据：主题 ID。 */
    topicId: Long = 0L,
    /** 骰子种子元数据：楼层 / 回复 ID。 */
    postId: Long = 0L,
) {
    val context = LocalContext.current
    val pool = remember(context) {
        (context.applicationContext as NgaApp).container.webViewPool
    }
    val attachBase = LocalAttachBase.current

    val html = remember(nodes, attaches, attachBase, authorId, topicId, postId) {
        val rewriter = object : HtmlUrlRewriter {
            override fun image(raw: String): String? = NgaImageUrl.direct(raw, attachBase)
            override fun imageFallback(raw: String): String? =
                NgaImageUrl.original(raw, attachBase)?.takeIf { it != NgaImageUrl.direct(raw, attachBase) }
            override fun smile(node: TagNode): String? = Smiles.urlOf(node)
        }
        val attachResolver = object : HtmlAttachResolver {
            override fun attach(raw: String): HtmlAttach? =
                when (val display = BbCodeAttaches.displayOf(raw, attaches)) {
                    is BbCodeAttaches.AttachDisplay.Resolved -> HtmlAttach(
                        url = BbCodeAttaches.downloadUrl(display.item, attachBase),
                        isImage = display.item.isImage,
                        label = display.item.displayName,
                        sizeText = BbCodeAttaches.sizeText(display.item.size).takeIf { it.isNotEmpty() },
                    )
                    is BbCodeAttaches.AttachDisplay.Path -> HtmlAttach(
                        url = BbCodeAttaches.downloadUrl(display.raw, attachBase),
                        isImage = false,
                        label = display.name,
                    )
                    is BbCodeAttaches.AttachDisplay.Placeholder -> null
                }
        }
        renderBbsCodeHtml(
            nodes,
            HtmlRenderOptions(
                urlRewriter = rewriter,
                attachResolver = attachResolver,
                authorId = authorId,
                topicId = topicId,
                postId = postId,
            ),
        )
    }

    // 桥按楼层创建：回调捕获当前宿主的跳转 lambda，复用 WebView 时整体替换
    val bridge = remember(html, dark, onOpenTid, onOpenStid, onOpenUid, onOpenUrl, onImageClick, onOpenPid, onOpenPidPlus) {
        BbsCodeJsBridge(
            callbacks = object : BbsCodeJsBridge.Callbacks {
                override fun onImageClick(url: String) {
                    onImageClick?.invoke(url)
                }

                override fun onInternalLink(tag: String, id: String, tid: Long?) {
                    val value = id.toLongOrNull() ?: return
                    when (tag) {
                        "tid" -> onOpenTid?.invoke(value)
                        "stid" -> onOpenStid?.invoke(value)
                        "uid" -> onOpenUid?.invoke(value)
                        "pid" -> {
                            val handler = onOpenPid
                            if (handler != null) handler(value, tid)
                            else onOpenUrl?.invoke("https://bbs.nga.cn/read.php?pid=$id")
                        }
                        else -> onOpenUrl?.invoke("https://bbs.nga.cn/read.php?$tag=$id")
                    }
                }

                override fun onPidPlus(pid: String) {
                    val value = pid.toLongOrNull() ?: return
                    onOpenPidPlus?.invoke(value)
                }

                override fun onExternalLink(url: String) {
                    onOpenUrl?.invoke(url)
                }

                override fun onHeightChanged() {
                    // WRAP_CONTENT 高度由 WebView 自身 requestLayout 处理；
                    // 回调保留给「列表项高度重算」与全屏查看器（A15）用。
                }
            },
            main = pool::postToMain,
        )
    }

    // factory 与 onDispose 之间传 WebView 实例的小容器
    val holder = remember { WebViewHolder() }

    AndroidView(
        factory = { _ ->
            val web = pool.obtain()
            holder.web = web
            web.attachBridge(bridge)
            web.load(html, dark)
            web
        },
        update = { web ->
            web.load(html, dark)
        },
        modifier = modifier.fillMaxWidth(),
    )

    DisposableEffect(pool) {
        onDispose {
            holder.web?.let { pool.release(it) }
            holder.web = null
        }
    }
}

private class WebViewHolder {
    var web: BbsCodeWebView? = null
}
