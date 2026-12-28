package com.nga.next.routes

import com.nga.next.ui.common.NgaBackButton

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.nga.next.app.AppContainer
import com.nga.next.ui.common.LocalImage
import com.nga.next.ui.post.BbCodeToolbar
import com.nga.next.ui.post.applyBbCodeWrap
import com.nga.next.viewmodel.SignatureEditState
import com.nga.next.viewmodel.SignatureEditViewModel
import com.nga.next.viewmodel.userMessage
import com.nga.webapi.api.SignImage
import com.nga.webapi.api.SignImageApi

/**
 * 签名编辑页（2.4 / B5.3 写入部分）。
 *
 * 独立页面而不是弹窗（2026-12-15 用户口径）：正文输入框 + 与发帖/回复同一套 BBCode 工具条
 * （[BbCodeToolbar]，插入逻辑在 `ui\post\BbCodeToolbar.kt`）。
 *
 * **普通附件上传仍不接入**：本页只有 2.11 签名图片槽位（图片区上传 / 删除 / 插入），没有附件区。
 *
 * 保存走 `AccountApi.setSignature`，成功后回用户中心并刷新签名渲染（宿主在 [onSaved] 里
 * 消费服务端文案 + 缓存延迟说明）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignatureEditScreen(
    container: AppContainer,
    uid: Long,
    /** 用户中心已读到的原始签名；为 null 时本页自己读一次。 */
    initialSignature: String?,
    onBack: () -> Unit,
    onSaved: (message: String) -> Unit,
) {
    val vm: SignatureEditViewModel = viewModel(key = "signature-edit-$uid") {
        SignatureEditViewModel.factory(
            accountApi = container.accountApi,
            uid = uid,
            initialSignature = initialSignature,
            signImageApi = SignImageApi(container.ngaClient),
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val outcome by vm.outcome.collectAsStateWithLifecycle()

    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.load() }
    // 保存回执是一次性的：先提示再回用户中心（用户中心没有跨屏 Snackbar 通道，用 Toast 更直接）
    LaunchedEffect(outcome) {
        outcome?.let {
            vm.consumeOutcome()
            android.widget.Toast.makeText(context, it.message, android.widget.Toast.LENGTH_LONG).show()
            onSaved(it.message)
        }
    }

    // 签名图片选择：image/*，经 LocalImage.read 校验 MIME / 15MB 后转 dataURL 交 VM 上传
    var confirmDelete by remember { mutableStateOf<SignImage?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        LocalImage.read(context, uri, LocalImage.SIGN_IMAGE_MIMES)
            .onSuccess { picked -> vm.uploadImage(LocalImage.toDataUrl(picked.mime, picked.bytes)) }
            .onFailure { e ->
                android.widget.Toast.makeText(context, e.userMessage("读取图片失败"), android.widget.Toast.LENGTH_SHORT).show()
            }
    }

    // 输入框带选区状态（工具条要在光标处插入），文本真源仍在 VM 里
    var field by remember { mutableStateOf(TextFieldValue(state.text, TextRange(state.text.length))) }
    // VM 侧文本被外部改掉（首次读回原文）时同步到输入框；用户打字时两边一致，不会来回打架
    LaunchedEffect(state.text) {
        if (state.text != field.text) {
            field = TextFieldValue(state.text, TextRange(state.text.length))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("编辑签名") },
                navigationIcon = { NgaBackButton(onClick = onBack) },
                actions = {
                    if (state.saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(end = 16.dp).size(20.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        TextButton(
                            enabled = !state.loading,
                            onClick = { vm.save() },
                        ) { Text("保存") }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            state.error?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.loading) {
                    CircularProgressIndicator(modifier = Modifier.padding(16.dp).size(24.dp), strokeWidth = 2.dp)
                }
                OutlinedTextField(
                    value = field,
                    onValueChange = { value ->
                        field = value
                        vm.updateText(value.text)
                    },
                    label = { Text("签名（支持 BBCode）") },
                    placeholder = { Text("留空并保存即删除签名") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 10,
                )
                // 与发帖/回复共用同一套工具条：按钮只抛动作，光标插入算法在 applyBbCodeWrap 里（有单测）
                BbCodeToolbar(
                    onAction = { wrap ->
                        val edit = applyBbCodeWrap(field.text, field.selection.start, field.selection.end, wrap)
                        field = TextFieldValue(edit.text, TextRange(edit.selectionStart, edit.selectionEnd))
                        vm.updateText(edit.text)
                    },
                )
                // 签名图片区（2.11）：列表 / 上传 / 删除 / 插入；权限不够时降级，不阻塞正文编辑
                SignatureImageSection(
                    vm = vm,
                    state = state,
                    onPickImage = { launcher.launch("image/*") },
                    onConfirmDelete = { target -> confirmDelete = target },
                )
                Text(
                    text = "签名会显示在你发布的每个楼层下方；服务端缓存可能延迟数秒生效。" +
                        "签名图片从下方图片区插入，外链图片仍可用 [img]。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    confirmDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("删除签名图片") },
            text = { Text("确定删除 ${target.name} 吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.deleteImage(target.name)
                        confirmDelete = null
                    },
                ) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("取消") } },
        )
    }
}

/**
 * 签名图片区（2.11）。纯展示 + 动作回传；状态全部在 [SignatureEditViewModel]。
 *
 * - [SignatureEditState.imageUnavailable]：只显示降级提示，不出上传按钮；
 * - [SignatureEditState.imageError]：错误文案 + 重试；
 * - [SignatureEditState.imageBusy]：禁用上传 / 插入 / 删除按钮。
 */
@Composable
private fun SignatureImageSection(
    vm: SignatureEditViewModel,
    state: SignatureEditState,
    onPickImage: () -> Unit,
    onConfirmDelete: (SignImage) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "签名图片",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "插入值为 [img].u/<文件名>[/img]；仅签名图片槽位，单张 ≤15MB",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        when {
            state.imageUnavailable -> Text(
                text = "当前账号无签名图片权限（权限不够），不影响签名正文编辑",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )

            state.imageLoading -> CircularProgressIndicator(
                modifier = Modifier.padding(8.dp).size(24.dp),
                strokeWidth = 2.dp,
            )

            else -> {
                state.imageError?.let { err ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { vm.loadImages() }) { Text("重试") }
                    }
                }

                state.images.forEach { image ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AsyncImage(
                            model = image.url,
                            contentDescription = image.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(64.dp).clip(RoundedCornerShape(6.dp)),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(image.short, style = MaterialTheme.typography.labelMedium)
                            Text(
                                image.name,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            enabled = !state.imageBusy,
                            onClick = { vm.insertSignImage(image.short) },
                        ) { Text("插入") }
                        TextButton(
                            enabled = !state.imageBusy,
                            onClick = { onConfirmDelete(image) },
                        ) { Text("删除") }
                    }
                }

                Button(enabled = !state.imageBusy, onClick = onPickImage) { Text("上传图片") }
            }
        }
    }
}
