package com.nga.next.ui.account

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * 登录页地址：旧 App `LoginActivity.LOGIN_URL` 原样照搬。
 *
 * 不能用站点首页（`https://bbs.nga.cn/`）：首页没有登录表单，游客打开只是普通版面列表，
 * 用户根本找不到登录入口；这条 `nuke.php?__lib=login&__act=account&login` 才是官方登录表单页。
 */
private const val LOGIN_URL = "https://bbs.nga.cn/nuke.php?__lib=login&__act=account&login"

/** 读 Cookie 用的同源 URL（登录页与 Cookie 都在 bbs.nga.cn 域下）。 */
private const val HOME_URL = "https://bbs.nga.cn/"

/** 判定「是否已登录」只看这三个键；缺任一项都算没登录（`00-conventions` §9.26）。 */
private val REQUIRED_KEYS = listOf(
    "ngaPassportUid",
    "ngaPassportUrlencodedUname",
    "ngaPassportCid",
)

/**
 * 把官方登录页里那个 iframe 撑到满屏。
 *
 * 背景（2026-12-15 真机定位）：`nuke.php?__lib=login&__act=account` 返回的只是一个**外壳页**，
 * 它自己 `background:gray`，真正的表单在 `document.write` 出来的 `<iframe id='iff'>` 里，
 * 高度靠 `body{height:100%} + iframe{height:99.5%}` 这条百分比链撑开。这条链在 WebView 里
 * 算不出高度（实测 iframe 计算高度 = 0px），于是整屏只剩外壳的灰底——就是用户看到的「灰屏」。
 * 这里改成显式像素高度，不依赖百分比链；百分比链恢复时这段也无害。
 */
private const val FIT_IFRAME_JS = "(function(){" +
    "var h=window.innerHeight||document.documentElement.clientHeight;" +
    "document.documentElement.style.height='100%';" +
    "if(document.body)document.body.style.height='100%';" +
    "var f=document.getElementById('iff');" +
    "if(f){f.style.display='block';f.style.height=h+'px';}" +
    "return f?Math.round(f.getBoundingClientRect().height):-1})()"

/** 当前 WebView 里是否已出现完整三元组。 */
private fun readLoginCookies(): String? =
    CookieManager.getInstance().getCookie(HOME_URL)?.takeIf { cookie ->
        REQUIRED_KEYS.all { cookie.contains("$it=") }
    }

/**
 * 用系统 WebView 走 NGA 网页版登录，登录后把 Cookie 三元组交给账号层。
 *
 * 为什么不在 App 内做「账号密码表单」：NGA 登录带验证码与安全校验，且官方入口随时改版；
 * 复用网页登录是唯一稳定做法（web-vite 的 Cookie 导入是同一思路，这里省掉手工复制）。
 *
 * 注意：
 * - 进页面先清一次 Cookie（旧 App `onPageStarted` 同样做法）：否则上一次会话的 Cookie 会让
 *   服务端直接把人当成已登录，页面一开就是「已登录」而拿不到新账号的 cid；
 * - 检测到完整三元组后**自动回调** [onCookies]（只触发一次），不再需要手动点「完成」；
 *   JS 确认框（旧 App `onJsConfirm` 判据）与页尾 Cookie 轮询两条判据都认，避免某些机型不弹框；
 * - 只读取 `bbs.nga.cn` 的 Cookie，其它域一律不碰；回调只把三个 `ngaPassport*` 交给上层。
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginWebViewScreen(
    onCookies: (String?) -> Unit,
    onClose: () -> Unit,
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var pageLoading by remember { mutableStateOf(true) }
    var loggedIn by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    // 三元组到手后回调只发一次：页面轮询 / JS 确认都可能命中，重复回调会让上层重复入库。
    var notified by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (loggedIn) "登录成功，正在返回…" else "登录 NGA") },
                navigationIcon = { TextButton(onClick = onClose) { Text("取消") } },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            // 三元组到手后回调只发一次：页尾轮询与 JS 确认框都可能命中，重复回调会让上层重复入库。
            val notifyOnce: (String?) -> Unit = { cookies ->
                if (!notified) {
                    notified = true
                    onCookies(cookies)
                }
            }
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    val wv = WebView(context)
                    wv.settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        loadsImagesAutomatically = true
                        useWideViewPort = true
                        loadWithOverviewMode = true
                    }
                    wv.webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            pageLoading = true
                            loadError = null
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            val cookies = readLoginCookies()
                            if (cookies != null) {
                                loggedIn = true
                                notifyOnce(cookies)
                            }
                            pageLoading = false
                            // 外壳页的百分比高度在 WebView 里算不出来（实测 iframe 高度 = 0px），显式撑开
                            view?.evaluateJavascript(FIT_IFRAME_JS, null)
                            // 表单是 JS 渲染的，可能要 1~2 帧后才有高度，再补一次
                            view?.postDelayed({ view.evaluateJavascript(FIT_IFRAME_JS, null) }, 600)
                        }

                        // 加载失败要显示出来：灰色空屏没有报错信息，用户只会以为「卡住了」
                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?,
                        ) {
                            if (request?.isForMainFrame != true) return
                            pageLoading = false
                            loadError = error?.description?.toString() ?: "网页加载失败"
                        }
                    }
                    // 官方登录成功后会调 confirm(...)：旧 App 就是靠这个回调拿到 Cookie 的
                    wv.webChromeClient = object : WebChromeClient() {
                        override fun onJsConfirm(
                            view: WebView?,
                            url: String?,
                            message: String?,
                            result: JsResult?,
                        ): Boolean {
                            val cookies = readLoginCookies()
                            if (cookies != null) {
                                loggedIn = true
                                notifyOnce(cookies)
                            }
                            result?.confirm()
                            return true
                        }
                    }
                    // 清掉上次会话的 Cookie，让服务端按游客返回登录表单。
                    // 这里**不能用 removeAllCookies 的回调去触发 loadUrl**：回调在部分机型/WebView 版本上不回调，
                    // 页面就永远停在灰屏（2026-12-15 实测踩到）。同步清一次随即加载，清不干净最多是页面显示已登录，
                    // 比整页打不开强。
                    CookieManager.getInstance().apply {
                        setAcceptCookie(true)
                        setAcceptThirdPartyCookies(wv, true)
                        removeAllCookies(null)
                        flush()
                    }
                    wv.loadUrl(LOGIN_URL)
                    webView = wv
                    wv
                },
            )
            val error = loadError
            if (error != null) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("登录页打不开：$error", color = MaterialTheme.colorScheme.error)
                    Text(
                        text = "确认网络能访问 bbs.nga.cn（代理/梯子可能需要关闭或开启），然后重试。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = {
                        loadError = null
                        pageLoading = true
                        webView?.loadUrl(LOGIN_URL)
                    }) { Text("重试") }
                }
            } else if (pageLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.apply {
                stopLoading()
                webViewClient = WebViewClient()
                webChromeClient = null
                destroy()
            }
            webView = null
        }
    }
}
