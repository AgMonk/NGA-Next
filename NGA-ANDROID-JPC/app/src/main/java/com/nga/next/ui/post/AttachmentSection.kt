package com.nga.next.ui.post

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nga.webapi.api.PostApi
import com.nga.webapi.model.AttachItem

/**
 * 附件区（12.4）：新增上传 + 已有列表 + 删除，PostScreen/EditScreen 共用。
 *
 * - 文件选择走 SAF（`ActivityResultContracts.GetContent` 通配 MIME），经 contentResolver
 *   读字节与显示名，不申请存储权限；
 * - 「已随帖发布」列表由调用方传入（编辑页从 prepare 的 `attachs` 解析、**墓碑行已过滤**）；
 * - 删除走服务端裁决（超时楼拒绝的原话由 Snackbar 透出），成功即本地移除；
 * - 「插入正文」（12.13）：非图片直接回调 `[attach]`，图片先弹尺寸选择再回调 `[img]`，
 *   实际落点由宿主（PostEditor 内部光标处）承接。
 * - 「最近附件」（12.6）：回复 / 编辑表单附件区下方显式入口，点开才懒加载服务端最近上传的附件；
 *   点插入走与「插入正文」同一通道（图片先弹尺寸弹窗，非图片直插），BBCode 由接口层
 *   `AttachSnippet.bbCode` 生成。开关默认关，新主题发布页复用本组件不会误显示（与官方 post.js 口径一致）。
 */
@Composable
fun AttachmentSection(
    pending: List<PostApi.UploadedAttachment>,
    existing: List<PostApi.ExistingAttachment>,
    busy: Boolean,
    onPick: (fileName: String, bytes: ByteArray, contentType: String) -> Unit,
    onRemovePending: (PostApi.UploadedAttachment) -> Unit,
    onDeleteExisting: (PostApi.ExistingAttachment) -> Unit,
    /**
     * 「插入正文」回调：参数为相对路径、是否图片、所选尺寸档；null 时不显示插入动作。
     * 图片尺寸由弹窗选择，非图片固定传 [AttachSize.ORIGINAL]（尺寸被忽略）。
     */
    onInsert: ((url: String, isImg: Boolean, size: AttachSize) -> Unit)? = null,
    /**
     * 是否显示「添加附件」上传行：默认 true（发帖 / 编辑有上传通道）。
     * 回复页只有「最近附件」复用入口、没有随帖上传链路，传 false 免得出现点了没作用的死按钮。
     */
    uploadEnabled: Boolean = true,
    /**
     * 最近附件行开关（12.6）：默认关，只有回复 / 编辑表单的调用点传 true。
     * 新主题发布页复用同一组件时不会误显示（官方 web JS 最近附件行也只在回复 / 编辑模式出现）。
     */
    recentEnabled: Boolean = false,
    /** 最近附件列表（12.6）；空列表 = 无附件或失败。 */
    recentAttach: List<AttachItem> = emptyList(),
    /** 最近附件请求中标记（行内进度 + 重试禁用）。 */
    recentAttachLoading: Boolean = false,
    /**
     * 是否已经查过一次（12.6）：查之前不显示「没有可复用的最近附件」，
     * 否则用户还没点就把空态摆在脸上，看着像功能坏了。
     */
    recentAttachLoaded: Boolean = false,
    /** 最近附件失败文案；null = 无失败。空 / 失败在 UI 上提示一致。 */
    recentAttachError: String? = null,
    /** 点开「最近附件」时回调；[recentEnabled] 为 true 时调用点必须提供。 */
    onRecentAttachLoad: (() -> Unit)? = null,
    /** 最近附件插入回调：参数为原始附件、所选尺寸档；BBCode 在宿主侧用接口层 AttachSnippet 生成。 */
    onInsertRecent: ((item: AttachItem, size: AttachSize) -> Unit)? = null,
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

    // 待弹出尺寸选择弹窗的附件；null = 不弹窗。图片行点击先落这里，选完尺寸再回调 onInsert / onInsertRecent。
    var dialogTarget by remember { mutableStateOf<InsertTarget?>(null) }
    // 局部接住 onInsert，便于在 onClick 回调里安全调用（函数参数在嵌套 lambda 内不做智能转换）
    val insertAction = onInsert
    // 最近附件插入回调（12.6），同样局部接住避免嵌套 lambda 内智能转换失败
    val insertRecent = onInsertRecent

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (uploadEnabled) {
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
        }
        pending.forEach { up ->
            // 新上传条目没有 isImg 字段，按扩展名白名单判图片（忽略大小写与前导点号）
            val isImg = isImageExt(up.ext)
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
                if (insertAction != null) {
                    TextButton(onClick = {
                        if (isImg) {
                            dialogTarget = InsertTarget.ByUrl(up.url, true)
                        } else {
                            insertAction(up.url, false, AttachSize.ORIGINAL)
                        }
                    }) { Text("插入正文") }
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
                if (insertAction != null) {
                    TextButton(onClick = {
                        if (ex.isImg) {
                            dialogTarget = InsertTarget.ByUrl(ex.attachurl, true)
                        } else {
                            insertAction(ex.attachurl, false, AttachSize.ORIGINAL)
                        }
                    }) { Text("插入正文") }
                }
                TextButton(onClick = { onDeleteExisting(ex) }, enabled = !busy) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            }
        }

        // 最近附件（12.6）：显式入口，点开才懒加载——不绑页面进入自动发请求（弱网下进表单不被拖慢）。
        // 空列表 / 失败提示一致，都不打断发帖表单。开关默认关，仅回复 / 编辑调用点打开。
        if (recentEnabled) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { onRecentAttachLoad?.invoke() },
                    enabled = !busy && !recentAttachLoading,
                ) { Text("最近附件") }
                if (recentAttachLoading) CircularProgressIndicator(modifier = Modifier.padding(4.dp))
            }
            when {
                recentAttachLoading -> Unit
                // 还没查过：什么都不显示（不预先摆空态）
                !recentAttachLoaded && recentAttach.isEmpty() -> Unit
                recentAttach.isEmpty() -> Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = recentAttachError ?: "没有可复用的最近附件",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = { onRecentAttachLoad?.invoke() },
                        enabled = !busy,
                    ) { Text("重试") }
                }
                else -> recentAttachRows(recentAttach).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = row.title,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = row.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = {
                            // 与 12.13 既有「插入正文」同一通道：图片先弹尺寸弹窗，非图片直插
                            if (row.item.isImage) {
                                dialogTarget = InsertTarget.ByItem(row.item)
                            } else {
                                insertRecent?.invoke(row.item, AttachSize.ORIGINAL)
                            }
                        }) { Text("插入") }
                    }
                }
            }
        }
    }

    // 图片尺寸选择弹窗：5 档单选 + 取消 / 插入；非图片不走这里
    dialogTarget?.let { target ->
        InsertSizeDialog(
            title = when (target) {
                is InsertTarget.ByUrl -> target.url
                is InsertTarget.ByItem -> target.item.source
            },
            onDismiss = { dialogTarget = null },
            onConfirm = { size ->
                when (target) {
                    is InsertTarget.ByUrl -> insertAction?.invoke(target.url, target.isImg, size)
                    is InsertTarget.ByItem -> insertRecent?.invoke(target.item, size)
                }
                dialogTarget = null
            },
        )
    }
}

/** 待插入附件的弹窗载荷：12.13 既有通道按相对路径；12.6 最近附件按原始附件。 */
private sealed interface InsertTarget {
    /** 既有「插入正文」通道：相对路径 + 是否图片。 */
    data class ByUrl(val url: String, val isImg: Boolean) : InsertTarget

    /** 最近附件通道（12.6）：原始附件，BBCode 在宿主侧用接口层 AttachSnippet 生成。 */
    data class ByItem(val item: AttachItem) : InsertTarget
}

/** 可按图片插入的扩展名白名单（忽略大小写与前导点号）。 */
private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")

/** 判断扩展名是否命中图片白名单。 */
private fun isImageExt(ext: String): Boolean =
    ext.trim().removePrefix(".").lowercase() in IMAGE_EXTS

/**
 * 图片尺寸选择弹窗（12.13）：标题「插入尺寸」，5 个单选 + 取消 / 插入。
 * 选中档经 [onConfirm] 回传；取消直接关弹窗，不产生插入。
 */
@Composable
private fun InsertSizeDialog(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: (AttachSize) -> Unit,
) {
    var selected by remember(title) { mutableStateOf(AttachSize.ORIGINAL) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("插入尺寸") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                AttachSize.entries.forEach { size ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = size == selected,
                            onClick = { selected = size },
                        )
                        Text(size.label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selected) }) { Text("插入") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
