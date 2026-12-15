package com.nga.next.ui.webview

import android.content.Context
import android.view.ViewGroup

/**
 * BBCode WebView 池（nga-kot `BbsCodeWebViewPool` 的 Compose 版）。
 *
 * 长帖一页几十个楼层，每层一个 WebView 太重；池上限 8 个（超限 LRU 销毁）。
 * 取用 → `attachBridge` + `load`；释放 → 从视图树摘下、解绑旧桥、清内容。
 */
class BbsCodeWebViewPool(private val appContext: Context) {

    private val instances = ArrayDeque<BbsCodeWebView>()
    private val busy = mutableSetOf<BbsCodeWebView>()

    init {
        val template = appContext.assets.open("bbscode_web/shell.html")
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        BbsCodeWebView.initTemplate(template)
    }

    fun obtain(): BbsCodeWebView {
        val free = instances.firstOrNull { it !in busy }
        val web = if (free != null) {
            // 复用：挪到队尾（LRU）
            instances.remove(free)
            instances.addLast(free)
            free
        } else if (instances.size < MAX_POOL) {
            BbsCodeWebView(appContext).also { instances.addLast(it) }
        } else {
            // 全忙且到上限：复用最旧的（最不可能还在屏上）
            val oldest = instances.removeFirst()
            oldest.recycle()
            instances.addLast(oldest)
            oldest
        }
        busy += web
        return web
    }

    /** 宿主（Compose AndroidView.onRelease / 回收）释放：摘树、解桥、清内容。 */
    fun release(web: BbsCodeWebView) {
        (web.parent as? ViewGroup)?.removeView(web)
        web.recycle()
        busy -= web
    }

    /** JS 桥线程 → 主线程（WebView 的 @JavascriptInterface 回调必须切线程）。 */
    fun postToMain(block: () -> Unit) {
        handler.post(block)
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    private companion object {
        const val MAX_POOL = 8
    }
}
