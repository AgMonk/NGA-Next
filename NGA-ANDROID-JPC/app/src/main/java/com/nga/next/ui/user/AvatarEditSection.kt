package com.nga.next.ui.user

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import com.nga.next.app.AppContainer
import com.nga.next.ui.common.LocalImage
import com.nga.next.viewmodel.AvatarEditState
import com.nga.next.viewmodel.AvatarEditViewModel
import com.nga.webapi.api.AvatarApi

/**
 * 头像编辑入口 + 弹窗（2.10，契约 `ResourceApi.md` §10 / §12，对标 web-vite `AvatarEditDialog.vue`）。
 *
 * 流程：`set_avatar get&edit=1` 取上下文 → 保留项（`keep` 小写）+ 新图 dataURL 上传 →
 * `set_avatar set` 持久化；`avatar=""` 清空全部头像。限制：最多 [AvatarEditViewModel.MAX] 张、
 * 单张 ≤15MB、png/jpeg/gif；服务端可能把图片转成 jpg，不能假设扩展名不变。
 *
 * 本组件只自带入口按钮与编辑弹窗，接入本人基础信息页由后续宿主完成；保存 / 清空成功后回调
 * [onChanged] 并关闭弹窗。
 */
@Composable
fun AvatarEditSection(
    container: AppContainer,
    uid: Long,
    onChanged: () -> Unit = {},
) {
    var open by remember { mutableStateOf(false) }
    val vm: AvatarEditViewModel = viewModel(key = "avatar-edit-$uid") {
        AvatarEditViewModel.factory(AvatarApi(container.ngaClient), uid)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val outcome by vm.outcome.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(open) {
        if (open) vm.load()
    }
    // 一次性回执：先 Toast 提示，再关闭弹窗并通知宿主刷新头像
    LaunchedEffect(outcome) {
        outcome?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            vm.consumeOutcome()
            open = false
            onChanged()
        }
    }

    OutlinedButton(onClick = { open = true }) {
        Text("编辑头像")
    }

    if (open) {
        AvatarEditDialog(
            state = state,
            onDismiss = { open = false },
            onPick = { vm.addImage(it) },
            onToggleRemove = { vm.toggleRemove(it) },
            onRemovePending = { vm.removePending(it) },
            onSave = { vm.save() },
            onRequestClear = { vm.requestClear() },
            onCancelClear = { vm.cancelClear() },
            onConfirmClear = { vm.clearAll() },
        )
    }
}

@Composable
private fun AvatarEditDialog(
    state: AvatarEditState,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
    onToggleRemove: (String) -> Unit,
    onRemovePending: (Int) -> Unit,
    onSave: () -> Unit,
    onRequestClear: () -> Unit,
    onCancelClear: () -> Unit,
    onConfirmClear: () -> Unit,
) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        LocalImage.read(context, uri, LocalImage.AVATAR_MIMES)
            .onSuccess { picked -> onPick(LocalImage.toDataUrl(picked.mime, picked.bytes)) }
            .onFailure { e ->
                Toast.makeText(context, e.message ?: "读取图片失败", Toast.LENGTH_SHORT).show()
            }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑头像") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "最多 ${AvatarEditViewModel.MAX} 张，单张 ≤15MB，支持 png/jpeg/gif；" +
                        "服务端可能把图片转成 jpg；当前 ${state.total}/${AvatarEditViewModel.MAX}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.error?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (state.loading) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    }
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        state.avatars.forEach { url ->
                            AvatarCell(
                                removed = url in state.removed,
                                toggleLabel = if (url in state.removed) "撤销" else "删除",
                                onClickToggle = { onToggleRemove(url) },
                            ) {
                                UserAvatar(avatar = url, size = 88.dp)
                            }
                        }
                        state.pending.forEachIndexed { index, dataUrl ->
                            AvatarCell(
                                toggleLabel = "移除",
                                onClickToggle = { onRemovePending(index) },
                            ) {
                                PendingThumb(dataUrl)
                            }
                        }
                        if (state.total < AvatarEditViewModel.MAX) {
                            AddTile(onClick = { launcher.launch("image/*") })
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onRequestClear) {
                    Text("删除全部头像", color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("取消") }
                Button(onClick = onSave, enabled = !state.busy && !state.loading) {
                    if (state.busy) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text("保存")
                    }
                }
            }
        },
    )

    if (state.confirmClear) {
        AlertDialog(
            onDismissRequest = onCancelClear,
            title = { Text("删除全部头像") },
            text = { Text("确定删除全部头像？删除后恢复需要重新上传。") },
            confirmButton = {
                TextButton(onClick = onConfirmClear) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelClear) { Text("取消") }
            },
        )
    }
}

@Composable
private fun AvatarCell(
    removed: Boolean = false,
    toggleLabel: String,
    onClickToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .alpha(if (removed) 0.3f else 1f),
        ) {
            content()
        }
        TextButton(onClick = onClickToggle) {
            Text(
                toggleLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** 待上传新图预览：dataURL 交给 Coil 直接加载，不走站内地址归一。 */
@Composable
private fun PendingThumb(dataUrl: String) {
    val context = LocalContext.current
    SubcomposeAsyncImage(
        model = ImageRequest.Builder(context).data(dataUrl).build(),
        contentDescription = "待上传头像",
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .size(88.dp)
            .clip(RoundedCornerShape(6.dp)),
        error = {
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "图片加载失败",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
    )
}

@Composable
private fun AddTile(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(88.dp)
            .clip(RoundedCornerShape(6.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "＋ 添加",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
