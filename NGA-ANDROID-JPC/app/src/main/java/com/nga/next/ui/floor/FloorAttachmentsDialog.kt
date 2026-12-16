package com.nga.next.ui.floor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nga.next.ui.image.NgaImageUrl
import com.nga.webapi.model.AttachItem

/**
 * 7.17 楼层「附件」弹窗（只读打开 / 预览）。
 *
 * 口径与楼层内已有的 `AttachBlock`（7.14）一致：
 * - 图片附件给缩略图，点击走宿主既有图片查看器（[onPreviewImage]，归一后的直连地址）；
 * - 非图片附件给「文件名 + 大小」行，点击走系统「打开方式」（[onOpenFile]）。
 *
 * 只负责把本楼附件集中列出；图片序列 / 文件打开的宿主状态在 `TopicReadScreen` 挂载。
 * 调用方应先用 [attachmentsAvailable] 判定，空列表不要弹窗。
 *
 * @param attachs 本楼附件（`post.attachs`）
 * @param attachBase 附件相对路径基址（`LocalAttachBase.current` / `state.attachBase`）
 */
@Composable
fun FloorAttachmentsDialog(
    attachs: List<AttachItem>,
    attachBase: String?,
    onPreviewImage: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val images = remember(attachs, attachBase) {
        attachs.filter { it.isImage }.mapNotNull { item ->
            NgaImageUrl.direct(item.source, attachBase)?.let { item to it }
        }
    }
    val files = remember(attachs, attachBase) {
        attachs.filter { !it.isImage }.mapNotNull { item ->
            NgaImageUrl.direct(item.source, attachBase)?.let { item to it }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(attachmentDialogTitle(attachs.size)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (images.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        images.forEach { (item, url) ->
                            AsyncImage(
                                model = url,
                                contentDescription = item.displayName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clickable { onPreviewImage(url) },
                            )
                        }
                    }
                }
                files.forEach { (item, url) ->
                    Text(
                        text = attachmentRowLabel(item),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenFile(url) },
                    )
                }
                if (images.isEmpty() && files.isEmpty()) {
                    Text(
                        text = "（本楼没有可打开的附件）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}
