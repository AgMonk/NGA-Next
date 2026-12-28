package com.nga.next.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nga.next.ui.post.SmileGroup
import com.nga.next.ui.post.ThirdPartyEmoteGroupView

/**
 * 表情包独立管理页（`routes/EmojiConfigScreen.kt`）共享的预览渲染：分组网格弹窗 + 表情格子。
 *
 * 对齐 nga-kot `EmojiConfigActivity` / `EmojiGroupPreviewActivity` 的能力口径：列出分组并可预览；
 * 勾选启用 / 关闭分组的开关行与本地落盘在独立页内完成，本文件只负责把分组表情铺成网格，
 * 不向正文插入表情码、不发服务端写请求。
 *
 * 数据来源（不新增网络写请求，不伪造远端数据）：
 *  - 官方分组：内置静态表 [com.nga.next.ui.bbcode.Smiles]（`officialEmojiGroups()`，纯本地常量）；
 *  - 第三方分组：既有仓库 [com.nga.next.data.remote.RemoteAssets.thirdPartyEmoteCategories()]
 *    （缓存优先，失败回退空表），断网 / 未装配时第三方分组整块不出现，只剩官方分组。
 */

/** 预览弹窗的选中分组：官方分组 / 第三方分组二选一。 */
sealed interface EmojiPackagePreview {
    data class Official(val group: SmileGroup) : EmojiPackagePreview
    data class ThirdParty(val group: ThirdPartyEmoteGroupView) : EmojiPackagePreview
}

/**
 * 表情分组预览弹窗：网格铺开该分组的表情；弹窗内只做预览，不向正文插入表情码。
 *
 * 对应旧 App 长按分组进入的 `EmojiGroupPreviewActivity`；本端用弹窗承载同一预览能力。
 *
 * 网格在 AlertDialog 的 wrap-content 高度约束下不能只给 `heightIn(max)`：懒布局拿不到确定高度
 * 会被量成 0（整窗空白）。这里给外层容器稳定的最小 / 最大高度，网格内部仍可滚动。
 */
@Composable
fun EmojiPreviewDialog(
    preview: EmojiPackagePreview,
    onDismiss: () -> Unit,
) {
    val title = when (preview) {
        is EmojiPackagePreview.Official -> preview.group.label
        is EmojiPackagePreview.ThirdParty -> preview.group.label
    }
    val previewItems = when (preview) {
        is EmojiPackagePreview.Official -> officialPreviewItems(preview.group)
        is EmojiPackagePreview.ThirdParty -> thirdPartyPreviewItems(preview.group)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 220.dp, max = 280.dp),
            ) {
                if (previewItems.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "（该分组没有可预览的表情）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(48.dp),
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(previewItems) { item ->
                            EmojiPreviewCell(item)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

/**
 * 单个表情格子：归一后的直连图；地址缺失 / 加载失败给可辨识占位，不留空白格。
 * 背景铺 `surfaceVariant`，避免裂图时格子与弹窗底色融为一体。
 */
@Composable
private fun EmojiPreviewCell(item: EmojiPreviewItem) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val url = item.url
        if (url == null) {
            Text(
                text = "?",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val context = LocalContext.current
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(context).data(url).crossfade(true).build(),
                contentDescription = item.alt,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                error = {
                    Text(
                        text = "?",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
        }
    }
}
