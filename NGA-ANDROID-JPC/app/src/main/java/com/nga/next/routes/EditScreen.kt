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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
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
import com.nga.next.viewmodel.EditUiState
import com.nga.next.viewmodel.EditViewModel
import com.nga.webapi.api.PostApi

/**
 * 编辑主题/回复（12.3）：`tid`+`pid` 定位楼层，prepare 预填原文后提交 `action=modify`。
 *
 * - 正常编辑：subject/content 可改；
 * - **超时续写态**（prepare 回 `modify_append`）：黄色提示 + 「末尾/开头」单选（1/2 都有效，
 *   服务端自动插时间分隔线，正文框只填追加部分）+ 原文只读预览（`content_org`）；
 * - 成功（`__MESSAGE[0]` 空）回调 [onSaved]（楼层 pid，宿主刷新正文）。
 * 依赖在 VM 工厂自建；入口在 TopicReadScreen 楼层「⋯」菜单（main 的 7.17 地盘，挂载登记）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditScreen(
    container: AppContainer,
    tid: Long,
    pid: Long,
    onBack: () -> Unit,
    onSaved: (Long?) -> Unit = {},
) {
    val vm: EditViewModel = viewModel(key = "edit-$tid-$pid") {
        EditViewModel(DefaultPostRepository(PostApi(container.ngaClient)), tid, pid)
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val pending by vm.pendingAttachments.collectAsStateWithLifecycle()
    val existing by vm.existingAttachments.collectAsStateWithLifecycle()
    val attBusy by vm.attachmentBusy.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }
    LaunchedEffect(state) {
        val s = state as? EditUiState.Success ?: return@LaunchedEffect
        snackbar.showSnackbar(s.message)
        onSaved(s.newPid)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("编辑") },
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
                EditUiState.Loading -> Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { CircularProgressIndicator() }

                is EditUiState.Error -> Text(
                    text = if (s.needLogin) "${s.message}（请先登录）" else s.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (s.needLogin) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )

                is EditUiState.Success -> Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(s.message, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    TextButton(onClick = onBack) { Text("返回") }
                }

                is EditUiState.Ready -> {
                    if (s.appendMode != null) {
                        // 超时续写态（§实测补充 2026-12-10：时限完全由服务端表达，prepare 裁决）
                        Text(
                            text = "帖子超过修改时限，提交的内容将被追加到原帖；如需修改原帖请联系版主",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = vm.isAppendAtEnd(),
                                onClick = { vm.setAppendAtEnd(true) },
                                label = { Text("追加到末尾") },
                            )
                            FilterChip(
                                selected = !vm.isAppendAtEnd(),
                                onClick = { vm.setAppendAtEnd(false) },
                                label = { Text("追加到开头") },
                            )
                        }
                        if (s.contentOrg.isNotBlank()) {
                            Text(
                                text = "原文（只读）",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = s.contentOrg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()),
                            )
                        }
                        Text(
                            text = "追加内容",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        OutlinedTextField(
                            value = vm.subject,
                            onValueChange = vm::updateSubject,
                            label = { Text("标题") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    OutlinedTextField(
                        value = vm.content,
                        onValueChange = vm::updateContent,
                        label = { Text(if (s.appendMode != null) "要追加的内容（服务端自动加时间分隔线，请勿自带时间戳）" else "正文（支持 BBCode）") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp),
                    )
                    // 12.4：超时楼附件「可增不可删」——上传照常，删除被拒时服务端原话透出
                    AttachmentSection(
                        pending = pending,
                        existing = existing,
                        busy = attBusy,
                        onPick = vm::addAttachment,
                        onRemovePending = vm::removePending,
                        onDeleteExisting = vm::deleteExisting,
                    )
                    Button(
                        onClick = vm::submit,
                        enabled = vm.content.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (s.appendMode != null) "追加" else "保存") }
                }
            }
        }
    }
}
