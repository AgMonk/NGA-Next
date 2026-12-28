package com.nga.next.ui.webview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView

/**
 * BBCode WebView 引擎（渲染层 B）的展示壳，开发计划 §6.3。
 *
 * 关键决策（与 nga-kot 的 `BbsCodeWebView` 同思路）：
 * - **WebView 不自己滚动**：高度 WRAP_CONTENT、禁滚动条，滚动完全交给外层 `LazyColumn`；
 * - **baseUrl 必须是真实 NGA 域名**：正文相对路径已由 App 归一成绝对 URL，这里仍给
 *   `https://bbs.nga.cn`，站内相对跳转（`/read.php?...`）才能被正确解析；
 * - **JS 桥每次绑定时重挂**：池化复用后旧桥的实现对象必须被替换掉，
 *   否则楼层复用后回调打到旧 Compose 作用域（nga-kot 在子类构造里注册的教训）。
 */
@SuppressLint("SetJavaScriptEnabled")
class BbsCodeWebView(context: Context) : WebView(context) {

    private val mainHandler = Handler(Looper.getMainLooper())

    init {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = false
        settings.allowFileAccess = true // file:///android_asset 壳页
        settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        setBackgroundColor(Color.TRANSPARENT)
        layoutParams = android.view.ViewGroup.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    }

    private var lastBody: String? = null

    /**
     * 注入一段渲染好的 body 片段（[renderBbsCodeHtml] 的输出）。
     * 同内容幂等：Compose `update` 每次重组都会调用，靠 [lastBody] 去重避免整页重载。
     */
    fun load(bodyHtml: String, dark: Boolean) {
        if (bodyHtml == lastBody) {
            setDark(dark)
            return
        }
        lastBody = bodyHtml
        val html = SHELL_TEMPLATE
            .replace("%THEME%", if (dark) "dark" else "")
            .replace("%CONTENT%", bodyHtml)
        setDark(dark)
        loadDataWithBaseURL(BASE_URL, html, "text/html", "utf-8", null)
    }

    fun setDark(dark: Boolean) {
        evaluateJavascript("setTheme($dark)", null)
    }

    /** 复用前清空：摘出旧内容、解绑旧桥，避免池里的实例带着上一楼层的内容等待复用。 */
    fun recycle() {
        lastBody = null
        removeJavascriptInterface(BRIDGE_NAME)
        loadDataWithBaseURL(BASE_URL, "", "text/html", "utf-8", null)
    }

    fun attachBridge(bridge: BbsCodeJsBridge) {
        addJavascriptInterface(bridge, BRIDGE_NAME)
    }

    fun postToMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    companion object {
        const val BRIDGE_NAME = "android"
        const val BASE_URL = "https://bbs.nga.cn"

        /** 壳页模板由 App 启动时从 assets 读入（[BbsCodeWebViewPool] 负责）。 */
        lateinit var SHELL_TEMPLATE: String
            private set

        fun initTemplate(template: String) {
            SHELL_TEMPLATE = template
        }
    }
}

/**
 * JS → Native 桥。`@JavascriptInterface` 方法跑在 WebView 的 JS Binder 线程，
 * 一切 UI 操作经 [BbsCodeWebView.postToMain] 切回主线程。
 */
class BbsCodeJsBridge(
    private val callbacks: Callbacks,
    private val main: (block: () -> Unit) -> Unit,
) {
    interface Callbacks {
        fun onImageClick(url: String)
        fun onInternalLink(tag: String, id: String, tid: Long? = null)
        fun onPidPlus(pid: String)
        fun onExternalLink(url: String)
        fun onHeightChanged()
    }

    @JavascriptInterface
    fun onImageClick(url: String?) {
        val u = url ?: return
        main { callbacks.onImageClick(u) }
    }

    @JavascriptInterface
    fun onInternalLink(tag: String?, id: String?, tid: String?) {
        val t = tag ?: return
        val i = id ?: return
        val resolvedTid = tid?.trim()?.toLongOrNull()?.takeIf { it > 0L }
        main { callbacks.onInternalLink(t, i, resolvedTid) }
    }

    @JavascriptInterface
    fun onPidPlus(pid: String?) {
        val p = pid ?: return
        main { callbacks.onPidPlus(p) }
    }

    @JavascriptInterface
    fun onExternalLink(url: String?) {
        val u = url ?: return
        main { callbacks.onExternalLink(u) }
    }

    @JavascriptInterface
    fun onHeightChanged() {
        main { callbacks.onHeightChanged() }
    }
}
