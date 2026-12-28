package com.nga.next.routes

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.nga.next.app.AppContainer
import com.nga.next.data.DefaultEmoteUploadRepository
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.viewmodel.EmoteUploadItem
import com.nga.next.viewmodel.EmoteUploadStatus
import com.nga.next.viewmodel.EmoteUploadViewModel
import com.nga.webapi.api.PostApi
import kotlinx.coroutines.launch

/**
 * 12.11 第三方表情包上传（`/emote-upload` 对应页）。
 *
 * 图片先作为该主题回复的附件逐张上传；提交时在同一回复里写入 `[code]` 包裹的第三方表情
 * 分类 JSON（结构见 `data/remote/ThirdPartyEmoteUpload.kt`）。未发布的附件是临时文件，
 * 由服务端自动清理；本地移除不调删除接口。
 *
 * 入口在主题详情顶部「更多」菜单（requireLogin）；返回回到来源屏。
 */
@Composable
fun EmoteUploadScreen(
    container: AppContainer,
    tid: Long,
    fid: Long,
    onBack: () -> Unit,
    onPosted: () -> Unit,
) {
    val vm: EmoteUploadViewModel = viewModel(key = "emote-upload-$tid") {
        EmoteUploadViewModel(
            repo = DefaultEmoteUploadRepository(PostApi(container.ngaClient)),
            tid = tid,
            fid = fid,
        )
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(state.successMessage) {
        state.successMessage?.let {
            snackbar.showSnackbar(it)
            onPosted()
        }
    }
    LaunchedEffect(state.submitError) {
        state.submitError?.let { snackbar.showSnackbar(it) }
    }

    // 选图（SAF，多图）：contentResolver 读字节与显示名，不申请存储权限。
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val resolver = context.contentResolver
        uris.forEach { uri ->
            runCatching {
                val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return@forEach
                val name = resolver.query(uri, null, null, null, null)?.use { cursor ->
                    val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
                } ?: uri.lastPathSegment ?: "attachment"
                val type = resolver.getType(uri) ?: "image/*"
                vm.addFile(fileName = name, bytes = bytes, contentType = type, displayName = name, previewUri = uri.toString())
            }.onFailure { scope.launch { snackbar.showSnackbar("读取图片失败：${it.message ?: "未知错误"}") } }
        }
    }

    val body = vm.categoryJson()
    val canSubmit = vm.canSubmit()

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            NgaSectionTopBar(
                title = "第三方表情包上传",
                onBack = onBack,
                actions = {
                    TextButton(
                        onClick = { vm.submit() },
                        enabled = canSubmit,
                    ) { Text(if (state.submitting) "发布中…" else "发布") }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "主题 tid=$tid${if (fid != 0L) "（版面 $fid）" else ""}",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "图片作为该主题回复的附件上传；回复正文只包含 [code] 包裹的表情分类 JSON，发布后可在楼层 code 块复制取回。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            state.prepareError?.let { err ->
                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            if (state.preparing) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp))
                    Text("正在准备回复…", style = MaterialTheme.typography.labelSmall)
                }
            }

            // 分类 / 分组 / 作者
            OutlinedTextField(
                value = state.categoryName,
                onValueChange = { vm.updateMeta(it, state.groupName, state.author) },
                label = { Text("分类名 *") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = state.groupName,
                onValueChange = { vm.updateMeta(state.categoryName, it, state.author) },
                label = { Text("分组名 *") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = state.author,
                onValueChange = { vm.updateMeta(state.categoryName, state.groupName, it) },
                label = { Text("作者（可留空）") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { picker.launch("image/*") },
                    enabled = !state.preparing && state.prepareError == null,
                ) { Text("选择图片") }
                Text(
                    text = "表情名默认取原文件名（去扩展名），可逐张修改；留空则 JSON 不写 name。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            state.items.forEach { item ->
                EmoteUploadRow(
                    item = item,
                    onNameChange = { vm.updateItemName(item.id, it) },
                    onRetry = { vm.retry(item.id) },
                    onRemove = { vm.removeItem(item.id) },
                )
            }

            Spacer(Modifier.height(4.dp))
            Text("将发布的回复正文", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
            if (body == null) {
                Text(
                    "填写分类名、分组名并上传至少一张图片后生成",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                ) {
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(
                    text = "已上传 ${state.items.count { it.status == EmoteUploadStatus.DONE }} 张；正文 ${body.length} 字符",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 单张图片上传行：预览 + 表情名编辑 + 状态 / 重试 / 移除。 */
@Composable
private fun EmoteUploadRow(
    item: EmoteUploadItem,
    onNameChange: (String) -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        AsyncImage(
            model = item.previewUri,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.fileName, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
                value = item.name,
                onValueChange = onNameChange,
                label = { Text("表情名，可留空") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = item.status != EmoteUploadStatus.UPLOADING,
            )
            when (item.status) {
                EmoteUploadStatus.UPLOADING -> Text(
                    "上传中…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                EmoteUploadStatus.DONE -> Text(
                    item.attachment?.url ?: "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                EmoteUploadStatus.ERROR -> Text(
                    item.error ?: "上传失败",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (item.status == EmoteUploadStatus.ERROR) {
                TextButton(onClick = onRetry) { Text("重试") }
            }
            TextButton(onClick = onRemove) {
                Text("移除", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
