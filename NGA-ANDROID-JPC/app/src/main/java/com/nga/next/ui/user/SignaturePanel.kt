package com.nga.next.ui.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import com.nga.next.ui.bbcode.BbCodeContent
import com.nga.next.ui.bbcode.BbCodeContext
import com.nga.next.ui.bbcode.ReplyTemplate
import com.nga.next.ui.bbcode.markdownCompatEnabled
import com.nga.next.ui.bbcode.parseBbCode
import com.nga.next.ui.image.ImageViewerDialog
import com.nga.next.ui.image.LocalImageOpener
import com.nga.next.ui.image.NgaImageUrl
import com.nga.next.ui.image.collectImageUrls
import com.nga.next.viewmodel.UserUiState

/**
 * 签名页（B5.3）。
 *
 * 读：`AccountApi.getSignature(uid)` 回的 BBCode 原文，与正文同一套可交互渲染管线
 * （[BbCodeContent]）：支持 `[url]` / `[tid]` / `[uid]` / `[pid]` / `[s:ac:…]` / 图片等，
 * 点击跳转与正文 BBCode 保持一致；图片进全屏查看器。
 *
 * 写：仅本人用户中心（[selfUid] 非空且等于资料 uid）显示「编辑签名」入口；看别人保持只读、
 * 未登录不出现按钮。[signatureOverride] 用于保存成功后先按回读原文刷新本地展示（服务端缓存
 * 滞后时仍如实展示旧值，提示条说明延迟）。
 */
@Composable
fun SignaturePanel(
    state: UserUiState.Ready,
    selfUid: Long? = null,
    signatureOverride: String? = null,
    onEdit: () -> Unit = {},
    bbContext: BbCodeContext = BbCodeContext.None,
) {
    val raw = signatureOverride
        ?: state.signature?.takeIf { it.isNotBlank() }
        ?: state.user.sign.takeIf { it.isNotBlank() }

    val markdownCompat = markdownCompatEnabled()
    val ast = remember(raw, markdownCompat) {
        raw?.let { parseBbCode(ReplyTemplate.normalize(it), markdownCompat).children }.orEmpty()
    }
    val images = remember(ast) { collectImageUrls(ast, null) }
    var viewerIndex by remember { mutableStateOf<Int?>(null) }
    var albumImages by remember { mutableStateOf<List<String>?>(null) }
    val context = remember(bbContext) {
        bbContext.copy(
            onOpenAlbum = { rawUrls ->
                val urls = rawUrls.mapNotNull { NgaImageUrl.original(it, null) }
                if (urls.isNotEmpty()) albumImages = urls
            },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 编辑入口（2.4）：本人可见，且放在**签名渲染区上方**（2026-12-15 用户口径：
        // 长签名会把底部按钮顶到几屏之外，入口必须一眼可见）；未登录 / 看别人不渲染
        if (selfUid != null && selfUid == state.user.uid) {
            item {
                OutlinedButton(
                    onClick = onEdit,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("编辑签名")
                }
            }
        }

        when {
            raw != null -> item {
                CompositionLocalProvider(
                    LocalImageOpener provides { url ->
                        val index = images.indexOf(url)
                        viewerIndex = if (index >= 0) index else 0
                    },
                ) {
                    SelectionContainer {
                        BbCodeContent(nodes = ast, context = context)
                    }
                }
            }
            state.signature == null -> item {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "签名加载中…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            else -> item {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "未设置签名",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    viewerIndex?.let { index ->
        ImageViewerDialog(
            images = images,
            startIndex = index,
            onDismiss = { viewerIndex = null },
        )
    }
    albumImages?.let { gallery ->
        ImageViewerDialog(
            images = gallery,
            startIndex = 0,
            onDismiss = { albumImages = null },
        )
    }
}