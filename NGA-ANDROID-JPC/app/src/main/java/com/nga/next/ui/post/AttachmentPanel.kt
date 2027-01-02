package com.nga.next.ui.post

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import android.widget.Toast
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nga.webapi.api.PostApi
import com.nga.webapi.model.AttachItem

/**
 * 附件一级面板内的二级标签（对齐旧 App `PostAttachmentFragment` 二级 Tab + 用户口径：
 * 本次上传 / 已有附件 / 最近附件三档）。
 */
private enum class AttachTab(val label: String) {
    Upload("本次上传"),
    Existing("已有附件"),
    Recent("最近附件"),
}

/** 用户从系统选择器选中的一个待上传附件。 */
data class AttachmentPick(
    val fileName: String,
    val bytes: ByteArray,
    val contentType: String,
)

/** 待插入附件的弹窗载荷：图片先选尺寸档，非图片直插。 */
private sealed interface DialogTarget {
    data class PendingUrl(val url: String) : DialogTarget
    data class ExistingUrl(val url: String) : DialogTarget
    data class RecentItem(val item: AttachItem) : DialogTarget
}

/** 长图裁剪弹窗排队态（一次只弹一张，确认/取消后继续下一张） */
private data class CropPromptState(
    val pick: AttachmentPick,
    val size: LongImageSize,
    val preview: ImageBitmap?,
    val queueIndex: Int,
    val queueTotal: Int,
    val decision: CompletableDeferred<LongImageCropDecision>,
)

/** 一次待上传计划项：group 不为 null 表示属于某张长图的自动插入组（同一组必须全部上传成功才插） */
private data class PlannedUpload(
    val pick: AttachmentPick,
    val group: Int?,
)

/**
 * 附件面板（复刻旧 App 底部「附件」一级页内的二级 Tab：本次上传 / 已有附件 / 最近附件）。
 *
 * 三屏口径：
 * - **新帖 / 回复 / 引用 / 编辑**：三档齐全（回复页 prepare 的 `auth`/`attach_url`/`attachs`
 *   驱动本次上传与已有附件，最近附件走 12.6）；
 * - **贴条 / 无上传链路场景**：可关掉 [uploadEnabled] 或 [recentEnabled] 降级。
 *
 * 插入正文对齐旧 App `ON_CLICK_ATTACHMENT`：**点击附件条目（图片/zip/附件）即插入对应 BBCode**
 * （图片先弹尺寸档、非图片插 `[attach]…[/attach]`，压缩包同样点击插入，无需手输附件代码）。
 * 数据与回调沿用既有 12.4 / 12.6 口径：上传走 SAF 选文件；最近附件显式点开才懒加载。
 * 组件自身不持有 ViewModel。
 */
@Composable
fun AttachmentPanel(
    pending: List<PostApi.UploadedAttachment>,
    existing: List<PostApi.ExistingAttachment>,
    busy: Boolean,
    onPick: (files: List<AttachmentPick>) -> Unit,
    onRemovePending: (PostApi.UploadedAttachment) -> Unit,
    onDeleteExisting: (PostApi.ExistingAttachment) -> Unit,
    onInsert: ((url: String, isImg: Boolean, size: AttachSize) -> Unit)?,
    uploadEnabled: Boolean,
    recentEnabled: Boolean,
    recentAttach: List<AttachItem>,
    recentAttachLoading: Boolean,
    recentAttachLoaded: Boolean,
    recentAttachError: String?,
    onRecentAttachLoad: (() -> Unit)?,
    onInsertRecent: ((item: AttachItem, size: AttachSize) -> Unit)?,
    /** 长图裁剪流用：需要「中途失败即停 + 返回成功前缀」的串行上传；为 null 时退回 [onPick]（不自动插入正文） */
    onPickWithOutcome: ((files: List<AttachmentPick>, onFinished: (AttachmentUploadOutcome) -> Unit) -> Unit)? = null,
    /** 长图裁剪上传完成后自动插入正文的 BBCode 片段（宿主走既有 pendingInsert 通道在光标处插入） */
    onAutoInsertLongImage: ((bbcode: String) -> Unit)? = null,
) {
    val visibleTabs = buildList {
        if (uploadEnabled) add(AttachTab.Upload)
        add(AttachTab.Existing)
        if (recentEnabled) add(AttachTab.Recent)
    }
    var selected by remember(visibleTabs) { mutableStateOf(visibleTabs.firstOrNull() ?: AttachTab.Existing) }
    // 可见集合变化（如切场景）时把选中夹回可见档，避免落到空面板。
    val current = selected.takeIf { it in visibleTabs } ?: visibleTabs.first()

    // 切到「最近附件」tab 即自动发起查询（幂等：已加载/请求中由 VM 守卫，不重复请求）
    LaunchedEffect(current, recentAttachLoaded, recentEnabled) {
        if (current == AttachTab.Recent && recentEnabled && !recentAttachLoaded) {
            onRecentAttachLoad?.invoke()
        }
    }

    // 待弹出尺寸选择弹窗的附件；null = 不弹窗。
    var dialogTarget by remember { mutableStateOf<DialogTarget?>(null) }
    val insertAction = onInsert
    val insertRecent = onInsertRecent

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            visibleTabs.forEach { tab ->
                FilterChip(
                    selected = tab == current,
                    onClick = { selected = tab },
                    label = {
                        Text(
                            when (tab) {
                                AttachTab.Upload -> tab.label
                                AttachTab.Existing -> "${tab.label}(${existing.size})"
                                AttachTab.Recent -> tab.label
                            },
                        )
                    },
                )
            }
        }

        when (current) {
            AttachTab.Upload -> UploadTab(
                pending = pending,
                busy = busy,
                onPick = onPick,
                onPickWithOutcome = onPickWithOutcome,
                onAutoInsertLongImage = onAutoInsertLongImage,
                onRemovePending = onRemovePending,
                onInsert = { url, isImg ->
                    if (isImg) dialogTarget = DialogTarget.PendingUrl(url)
                    else insertAction?.invoke(url, false, AttachSize.ORIGINAL)
                },
            )
            AttachTab.Existing -> ExistingTab(
                existing = existing,
                busy = busy,
                onDeleteExisting = onDeleteExisting,
                onInsert = { url, isImg ->
                    if (isImg) dialogTarget = DialogTarget.ExistingUrl(url)
                    else insertAction?.invoke(url, false, AttachSize.ORIGINAL)
                },
            )
            AttachTab.Recent -> RecentTab(
                recentAttach = recentAttach,
                loading = recentAttachLoading,
                loaded = recentAttachLoaded,
                error = recentAttachError,
                onLoad = onRecentAttachLoad,
                onInsertRecent = { item ->
                    if (item.isImage) dialogTarget = DialogTarget.RecentItem(item)
                    else insertRecent?.invoke(item, AttachSize.ORIGINAL)
                },
            )
        }
    }

    dialogTarget?.let { target ->
        InsertSizeDialog(
            title = when (target) {
                is DialogTarget.PendingUrl -> target.url
                is DialogTarget.ExistingUrl -> target.url
                is DialogTarget.RecentItem -> target.item.source
            },
            onDismiss = { dialogTarget = null },
            onConfirm = { size ->
                when (target) {
                    is DialogTarget.PendingUrl -> insertAction?.invoke(target.url, true, size)
                    is DialogTarget.ExistingUrl -> insertAction?.invoke(target.url, true, size)
                    is DialogTarget.RecentItem -> insertRecent?.invoke(target.item, size)
                }
                dialogTarget = null
            },
        )
    }
}

// ---------------------------------------------------------------------------
// 上传附件
// ---------------------------------------------------------------------------

@Composable
private fun UploadTab(
    pending: List<PostApi.UploadedAttachment>,
    busy: Boolean,
    onPick: (files: List<AttachmentPick>) -> Unit,
    onPickWithOutcome: ((List<AttachmentPick>, (AttachmentUploadOutcome) -> Unit) -> Unit)?,
    onAutoInsertLongImage: ((String) -> Unit)?,
    onRemovePending: (PostApi.UploadedAttachment) -> Unit,
    onInsert: (url: String, isImg: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentOnPick by rememberUpdatedState(onPick)
    val currentOnPickWithOutcome by rememberUpdatedState(onPickWithOutcome)
    val currentOnAutoInsert by rememberUpdatedState(onAutoInsertLongImage)
    var cropPrompt by remember { mutableStateOf<CropPromptState?>(null) }
    var localProgress by remember { mutableStateOf<String?>(null) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val picks = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    runCatching {
                        val resolver = context.contentResolver
                        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return@mapNotNull null
                        val name = resolver.query(uri, null, null, null, null)?.use { cursor ->
                            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
                        } ?: uri.lastPathSegment ?: "attachment"
                        val type = resolver.getType(uri) ?: "application/octet-stream"
                        AttachmentPick(name, bytes, type)
                    }.getOrNull()
                }
            }
            if (picks.isEmpty()) return@launch

            // 只对白名单内静态图（jpg/jpeg/png）读尺寸；高度超过 2000px 的逐张弹窗，读尺寸失败按普通文件
            val tall = withContext(Dispatchers.Default) {
                picks.mapIndexedNotNull { idx, pick ->
                    if (!isCroppableAttachment(pick.fileName, pick.contentType)) return@mapIndexedNotNull null
                    val sz = runCatching { LongImageSlicer.readSize(pick.bytes) }.getOrNull()
                        ?: return@mapIndexedNotNull null
                    if (sz.height > LONG_IMAGE_MAX_HEIGHT) Triple(idx, sz, pick) else null
                }
            }
            val uploader = currentOnPickWithOutcome
            if (tall.isEmpty() || uploader == null) {
                currentOnPick(picks)
                return@launch
            }

            // 逐张弹窗询问：取消 / 原图上传 / 裁剪并上传
            val decisions = mutableMapOf<Int, LongImageCropDecision>()
            for ((n, item) in tall.withIndex()) {
                val (idx, sz, pick) = item
                localProgress = "正在准备长图预览：${pick.fileName}"
                val preview = withContext(Dispatchers.Default) {
                    runCatching { LongImageSlicer.decodePreview(pick.bytes)?.asImageBitmap() }.getOrNull()
                }
                localProgress = null
                val deferred = CompletableDeferred<LongImageCropDecision>()
                cropPrompt = CropPromptState(
                    pick = pick,
                    size = sz,
                    preview = preview,
                    queueIndex = n + 1,
                    queueTotal = tall.size,
                    decision = deferred,
                )
                val decision = try {
                    deferred.await()
                } finally {
                    cropPrompt = null
                }
                decisions[idx] = decision
            }

            // 按原选择顺序拼上传计划：普通文件原样，裁剪图替换为多段切片；仅勾选自动插入的组打组号
            val plan = mutableListOf<PlannedUpload>()
            var groupSeq = 0
            var cropFailed = 0
            for ((idx, pick) in picks.withIndex()) {
                when (val decision = decisions[idx]) {
                    null, is LongImageCropDecision.Original -> plan += PlannedUpload(pick, null)
                    is LongImageCropDecision.Cancel -> Unit
                    is LongImageCropDecision.Slices -> {
                        localProgress = "正在裁剪长图：${pick.fileName}"
                        val pieces = withContext(Dispatchers.Default) {
                            runCatching { LongImageSlicer.slice(pick.bytes, pick.fileName, decision.cuts) }
                        }
                        localProgress = null
                        val sliced = pieces.getOrNull()
                        if (sliced.isNullOrEmpty()) {
                            cropFailed += 1
                            val err = pieces.exceptionOrNull()
                            Toast.makeText(
                                context,
                                "长图裁剪失败（${pick.fileName}）：${err?.message ?: "未知错误"}",
                                Toast.LENGTH_LONG,
                            ).show()
                            continue
                        }
                        val group = if (decision.autoInsert) ++groupSeq else null
                        sliced.forEach { plan += PlannedUpload(it, group) }
                    }
                }
            }
            if (plan.isEmpty()) {
                localProgress = null
                if (cropFailed == 0) Toast.makeText(context, "已取消上传", Toast.LENGTH_SHORT).show()
                return@launch
            }

            // 按组记录计划下标：上传结果按顺序返回成功前缀，一组全部落在前缀里才自动插入
            val groups = LinkedHashMap<Int, MutableList<Int>>()
            plan.forEachIndexed { index, item ->
                val g = item.group
                if (g != null) groups.getOrPut(g) { mutableListOf() }.add(index)
            }
            localProgress = "正在上传附件…"
            uploader(plan.map { it.pick }) { outcome ->
                localProgress = null
                val blocks = mutableListOf<String>()
                for ((_, indices) in groups) {
                    if (indices.all { it < outcome.uploaded.size }) {
                        val block = longImageAutoInsertBbCode(indices.map { outcome.uploaded[it].url })
                        if (block.isNotEmpty()) blocks += block
                    }
                }
                if (blocks.isNotEmpty()) {
                    currentOnAutoInsert?.invoke(longImageAutoInsertSnippet(blocks))
                    Toast.makeText(context, "附件已上传，长图已按顺序插入正文", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { launcher.launch("*/*") },
                enabled = !busy && localProgress == null && cropPrompt == null,
            ) { Text("添加附件") }
            if (busy || localProgress != null) CircularProgressIndicator(modifier = Modifier.padding(4.dp))
            Text(
                text = localProgress ?: "未随帖发布的附件数分钟后会被系统清理",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        pending.forEach { up ->
            AttachRow(
                title = up.name.ifBlank { up.url },
                subtitle = "新附件 · ${up.ext} · ${up.size} B · 点击插入正文",
                onInsert = { onInsert(up.url, isImageExt(up.ext)) },
                actionLabel = "移除",
                actionColor = MaterialTheme.colorScheme.error,
                onAction = { onRemovePending(up) },
            )
        }
        if (pending.isEmpty()) {
            Text(
                text = "暂无本轮上传的附件",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    cropPrompt?.let { prompt ->
        LongImageCropDialog(
            fileName = prompt.pick.fileName,
            imageSize = prompt.size,
            preview = prompt.preview,
            queueIndex = prompt.queueIndex,
            queueTotal = prompt.queueTotal,
            onDecide = { decision -> prompt.decision.complete(decision) },
        )
    }
}

// ---------------------------------------------------------------------------
// 已有附件
// ---------------------------------------------------------------------------

@Composable
private fun ExistingTab(
    existing: List<PostApi.ExistingAttachment>,
    busy: Boolean,
    onDeleteExisting: (PostApi.ExistingAttachment) -> Unit,
    onInsert: (url: String, isImg: Boolean) -> Unit,
) {
    if (existing.isEmpty()) {
        Text(
            text = "本帖暂无已发布附件",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        return
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        existing.forEach { ex ->
            AttachRow(
                title = ex.attachurl.substringAfterLast('/').ifBlank { ex.name },
                subtitle = "已发布 · ${ex.ext} · ${ex.size} B · 点击插入正文",
                onInsert = { onInsert(ex.attachurl, ex.isImg) },
                actionLabel = "删除",
                actionColor = MaterialTheme.colorScheme.error,
                enabledAction = !busy,
                onAction = { onDeleteExisting(ex) },
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 最近附件
// ---------------------------------------------------------------------------

@Composable
private fun RecentTab(
    recentAttach: List<AttachItem>,
    loading: Boolean,
    loaded: Boolean,
    error: String?,
    onLoad: (() -> Unit)?,
    onInsertRecent: (item: AttachItem) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (loading) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.padding(4.dp))
                Text(
                    text = "正在加载最近附件…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        when {
            loading && recentAttach.isEmpty() -> Unit
            recentAttach.isEmpty() -> Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = error ?: if (loaded) "没有可复用的最近附件" else "最近附件尚未加载",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (onLoad != null) TextButton(onClick = onLoad) { Text("重试") }
            }
            else -> recentAttachRows(recentAttach).forEach { row ->
                AttachRow(
                    title = row.title,
                    subtitle = "${row.subtitle} · 点击插入正文",
                    onInsert = { onInsertRecent(row.item) },
                    actionLabel = null,
                    onAction = {},
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 通用行 + 尺寸弹窗
// ---------------------------------------------------------------------------

/** 单条附件行：点标题/信息区（整行左侧）即插入正文 BBCode；右侧动作按钮为移除 / 删除。 */
@Composable
private fun AttachRow(
    title: String,
    subtitle: String,
    onInsert: () -> Unit,
    actionLabel: String?,
    actionColor: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
    enabledAction: Boolean = true,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onInsert)
                .padding(vertical = 4.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (actionLabel != null) {
            TextButton(onClick = onAction, enabled = enabledAction) {
                Text(actionLabel, color = actionColor)
            }
        }
    }
}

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

/** 可按图片插入的扩展名白名单（忽略大小写与前导点号）。 */
private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")

/** 判断扩展名是否命中图片白名单。 */
private fun isImageExt(ext: String): Boolean =
    ext.trim().removePrefix(".").lowercase() in IMAGE_EXTS
