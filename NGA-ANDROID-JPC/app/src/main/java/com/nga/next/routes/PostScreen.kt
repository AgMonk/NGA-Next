package com.nga.next.routes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.DefaultPostRepository
import com.nga.next.ui.post.AttachmentSection
import com.nga.next.viewmodel.PostUiState
import com.nga.next.viewmodel.PostViewModel
import com.nga.webapi.api.PostApi

/**
 * 发新主题（12.1/12.2/12.5）：`fid` 指定版面，进入先 prepare（计费说明/版面名）+ 拉分类。
 *
 * - 分类（12.5）：官方把选中分类名拼在标题前（服务端按前缀校验），**灰底分类强制**；
 * - 正文：长度/编码由服务端按 GBK 字节裁决，客户端只拦空；
 * - 成功（`__MESSAGE[0]` 空）回调 [onPosted]（新 tid，宿主跳主题；tid 拿不到时仍回调 null 语义
 *   由宿主自行兜底——本页只负责发出）。
 * 依赖在 VM 工厂自建（AppContainer 无新字段，导航挂载由 HomeScreen 统一合并）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostScreen(
    container: AppContainer,
    fid: Long,
    onBack: () -> Unit,
    onPosted: (Long?) -> Unit = {},
) {
    val vm: PostViewModel = viewModel(key = "post-$fid") {
        PostViewModel(DefaultPostRepository(PostApi(container.ngaClient)), fid)
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val attachments by vm.attachments.collectAsStateWithLifecycle()
    val uploading by vm.uploading.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var keyMenuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }
    LaunchedEffect(state) {
        val s = state as? PostUiState.Success ?: return@LaunchedEffect
        snackbar.showSnackbar(s.message)
        onPosted(s.newTid)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("发新主题") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (val s = state) {
                PostUiState.Loading -> Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { CircularProgressIndicator() }

                is PostUiState.Error -> Text(
                    text = if (s.needLogin) "${s.message}（请先登录）" else s.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (s.needLogin) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )

                is PostUiState.Success -> Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(s.message, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    OutlinedButton(onClick = onBack) { Text("返回") }
                }

                is PostUiState.Ready -> {
                    Text(
                        text = s.forumName,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    // 分类（12.5）：灰底=强制；名称自带 [xx] 形态，直接拼在标题前
                    if (s.keys.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { keyMenuOpen = true }) {
                                Text(vm.selectedKey?.name ?: if (s.keys.any { it.gray }) "分类（必选）" else "分类（可选）")
                            }
                            DropdownMenu(expanded = keyMenuOpen, onDismissRequest = { keyMenuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("不选分类") },
                                    onClick = { keyMenuOpen = false; vm.selectKey(null) },
                                )
                                s.keys.forEach { key ->
                                    DropdownMenuItem(
                                        text = { Text(key.name + if (key.gray) "（必选）" else "") },
                                        onClick = { keyMenuOpen = false; vm.selectKey(key) },
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = vm.subject,
                        onValueChange = vm::updateSubject,
                        label = { Text("标题") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = vm.content,
                        onValueChange = vm::updateContent,
                        label = { Text("正文（支持 BBCode）") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp),
                    )
                    AttachmentSection(
                        pending = attachments,
                        existing = emptyList(),
                        busy = uploading,
                        onPick = vm::addAttachment,
                        onRemovePending = vm::removeAttachment,
                        onDeleteExisting = {},
                    )
                    if (s.costInfo.isNotBlank()) {
                        // 官方不渲染的计费说明（匿名 50 银币 等），SPA 自行展示（红字）
                        Text(
                            text = s.costInfo,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (s.warning.isNotBlank()) {
                        Text(
                            text = s.warning,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Button(
                        onClick = vm::submit,
                        enabled = vm.subject.isNotBlank() && vm.content.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("发布") }

                    Text(
                        text = "正文长度由服务端按 GBK 字节校验（6~65530）；含表情符号等字符可能触发误报。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
