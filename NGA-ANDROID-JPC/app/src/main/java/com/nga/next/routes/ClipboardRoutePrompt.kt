package com.nga.next.routes

import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nga.next.ui.bbcode.NgaRoute
import com.nga.next.ui.bbcode.NgaUrlRoutes

/**
 * B1.8 剪贴板里的 NGA 链接 → 「用本应用打开」。
 *
 * 只做**被动**识别（用户口径 2026-12-15）：进首屏时读一次剪贴板，命中站内链接就在页面顶部
 * 出一条可关闭的提示条，点「打开」才跳；不自动跳转、不轮询、不在后台读（Android 13 起读剪贴板
 * 还会弹系统提示，反复读会一直骚扰用户）。
 *
 * 识别一律走 [NgaUrlRoutes.parse]（16.8 已验证的那套：`read.php` / `thread.php` / `nuke.php ucp` /
 * `space.php`），本文件不自己写 NGA 链接的正则。
 */

/**
 * 从剪贴板文本里挑出第一个可路由的站内目标。
 *
 * 剪贴板里常有「一句话 + 链接」或「标题\n链接」的形态，所以先整体解析，失败再按空白切词逐个试；
 * 不认识的（外链、纯文本）返回 null，提示条就不出现。
 */
internal fun routeFromClipboardText(text: String?): NgaRoute? {
    val raw = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    NgaUrlRoutes.parse(raw)?.let { return it }
    for (token in raw.split(' ', '\n', '\r', '\t', '　')) {
        val t = token.trim()
        if (t.isEmpty()) continue
        NgaUrlRoutes.parse(t)?.let { return it }
    }
    // `read.php?pid=`（不带 tid）解析为 Floor，由宿主用 readReplyByPid 反查 tid 后再定位楼层
    return null
}

/** 提示条上的目标描述，给用户看清楚再决定点不点。 */
internal fun clipboardRouteLabel(route: NgaRoute): String = when (route) {
    is NgaRoute.Topic -> "主题 ${route.tid}"
    is NgaRoute.Floor -> "楼层 ${route.pid}"
    // 合集链接（`thread.php?stid=`）没有 fid 时按合集口径描述
    is NgaRoute.Forum -> if (route.stid != null) "合集 ${route.stid}" else "版面 ${route.fid}"
    is NgaRoute.User -> "用户 ${route.uid}"
}

/** 已经打开过（或用户点过忽略）的剪贴板文本记在这里，避免每次回前台重复弹同一条。 */
internal object ClipboardPromptMemory {
    var lastHandled: String? = null

    /** 这条文本是否还需要提示（同一条只提示一次）。 */
    fun shouldPrompt(text: String?): Boolean {
        val raw = text?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return raw != lastHandled
    }
}

/** 读一次系统剪贴板（只在首屏首次组合时调用；不做轮询）。 */
internal fun readClipboardText(cm: ClipboardManager?, context: android.content.Context): String? = runCatching {
    val clip = cm?.primaryClip ?: return null
    if (clip.itemCount <= 0) return null
    clip.getItemAt(0)?.coerceToText(context)?.toString()
}.getOrNull()

/**
 * 顶部提示条：`剪贴板里有 NGA 链接 · 主题 48111382` + 「打开」/「忽略」。
 *
 * 盖在内容上方而不是插进列表里，避免切换 tab 时把列表顶下去；重组成横幅也不拦截滚动。
 */
@Composable
fun ClipboardRouteBanner(
    label: String,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.secondaryContainer,
        tonalElevation = 3.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "剪贴板里有 NGA 链接 · $label",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onOpen) { Text("打开") }
            TextButton(onClick = onDismiss) { Text("忽略") }
        }
    }
}