package com.nga.next.ui.post

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nga.webapi.api.PostApi

/**
 * 附件区（12.4）：新增上传 + 已有列表 + 删除，PostScreen/EditScreen 共用。
 *
 * - 文件选择走 SAF（`ActivityResultContracts.GetContent` 通配 MIME），经 contentResolver
 *   读字节与显示名，不申请存储权限；
 * - 「已随帖发布」列表由调用方传入（编辑页从 prepare 的 `attachs` 解析、**墓碑行已过滤**）；
 * - 删除走服务端裁决（超时楼拒绝的原话由 Snackbar 透出），成功即本地移除。
 */
@Composable
fun AttachmentSection(
    pending: List<PostApi.UploadedAttachment>,
    existing: List<PostApi.ExistingAttachment>,
    busy: Boolean,
    onPick: (fileName: String, bytes: ByteArray, contentType: String) -> Unit,
    onRemovePending: (PostApi.UploadedAttachment) -> Unit,
    onDeleteExisting: (PostApi.ExistingAttachment) -> Unit,
) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val resolver = context.contentResolver
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return@rememberLauncherForActivityResult
            val name = resolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            } ?: uri.lastPathSegment ?: "attachment"
            val type = resolver.getType(uri) ?: "application/octet-stream"
            Triple(name, bytes, type)
        }.getOrNull()?.let { (name, bytes, type) ->
            onPick(name, bytes, type)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "附件",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { launcher.launch("*/*") },
                enabled = !busy,
            ) { Text("添加附件") }
            if (busy) CircularProgressIndicator(modifier = Modifier.padding(4.dp))
            Text(
                text = "未随帖发布的附件数分钟后会被系统清理",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        pending.forEach { up ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = up.name.ifBlank { up.url },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "新附件 · ${up.ext} · ${up.size} B",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { onRemovePending(up) }) {
                    Text("移除", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        existing.forEach { ex ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = ex.attachurl.substringAfterLast('/').ifBlank { ex.name },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "已发布 · ${ex.ext} · ${ex.size} B",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { onDeleteExisting(ex) }, enabled = !busy) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
