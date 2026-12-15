package com.nga.next.routes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.ui.post.BbCodeToolbar
import com.nga.next.ui.post.applyBbCodeWrap
import com.nga.next.viewmodel.SignatureEditViewModel

/**
 * 签名编辑页（2.4 / B5.3 写入部分）。
 *
 * 独立页面而不是弹窗（2026-12-15 用户口径）：正文输入框 + 与发帖/回复同一套 BBCode 工具条
 * （[BbCodeToolbar]，插入逻辑在 `ui\post\BbCodeToolbar.kt`）。
 *
 * **附件上传按用户要求暂不接入**：本页没有附件区、也没有禁用的附件按钮占位。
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
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val outcome by vm.outcome.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { vm.load() }
    // 保存回执是一次性的：先提示再回用户中心（用户中心没有跨屏 Snackbar 通道，用 Toast 更直接）
    val context = LocalContext.current
    LaunchedEffect(outcome) {
        outcome?.let {
            vm.consumeOutcome()
            android.widget.Toast.makeText(context, it.message, android.widget.Toast.LENGTH_LONG).show()
            onSaved(it.message)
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
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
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
                Text(
                    text = "签名会显示在你发布的每个楼层下方；服务端缓存可能延迟数秒生效。" +
                        "图片请用 [img] 外链（本页不提供附件上传）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}