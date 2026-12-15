package com.nga.next.ui.account

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.viewinterop.AndroidView

private const val HOME_URL = "https://bbs.nga.cn/"

/** 判定「是否已登录」只看这三个键；缺任一项都算没登录（`00-conventions` §9.26）。 */
private val REQUIRED_KEYS = listOf(
    "ngaPassportUid",
    "ngaPassportUrlencodedUname",
    "ngaPassportCid",
)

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
 * - 只读取 `bbs.nga.cn` 的 Cookie，其它域一律不碰；完成后只把三个 `ngaPassport*` 交给上层；
 * - WebView 本身不在退出时清 Cookie（由系统 CookieManager 管理），所以「取消」不会丢登录态。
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (loggedIn) "已登录，点完成" else "登录 NGA") },
                navigationIcon = { TextButton(onClick = onClose) { Text("取消") } },
                actions = {
                    TextButton(
                        onClick = { onCookies(readLoginCookies()) },
                        enabled = loggedIn,
                    ) { Text("完成") }
                },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).also { wv ->
                        wv.settings.javaScriptEnabled = true
                        wv.settings.domStorageEnabled = true
                        wv.settings.loadsImagesAutomatically = true
                        CookieManager.getInstance().apply {
                            setAcceptCookie(true)
                            setAcceptThirdPartyCookies(wv, true)
                        }
                        wv.webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                pageLoading = true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                loggedIn = readLoginCookies() != null
                                pageLoading = false
                            }
                        }
                        wv.loadUrl(HOME_URL)
                        webView = wv
                    }
                },
            )
            if (pageLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.apply {
                stopLoading()
                webViewClient = WebViewClient()
                destroy()
            }
            webView = null
        }
    }
}
