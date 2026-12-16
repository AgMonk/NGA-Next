package com.nga.next.ui.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.webapi.api.UserApi
import com.nga.next.viewmodel.UserRemarkViewModel

/**
 * 用户备注分区（`UserApi.md` §10–12，版主/超管专属）。
 *
 * 独立卡片/分区，后续由 UserScreen 基础信息页在查看他人时接入（本文件不改 UserScreen）。
 * 不套 Scaffold、不占满整屏：内容用自适应高度的 Column，可直接作为 LazyColumn item 或
 * 嵌入父 Column 使用。
 *
 * 降级口径：
 * - 权限不够（普通/版主账号实测均如此）→ 只显示降级提示条，不渲染输入框/按钮；
 * - 其它失败 → 错误文案 + 重试；空列表给空态文案；写操作 busy 期间禁用连点。
 */
@Composable
fun UserRemarkSection(container: AppContainer, uid: Long) {
    val vm: UserRemarkViewModel = viewModel(key = "user-remark-$uid") {
        UserRemarkViewModel.factory(UserApi(container.ngaClient), uid)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) { vm.load() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    var confirmDelete by rememberSaveable { mutableStateOf<Long?>(null) }

    Box(modifier = Modifier.fillMaxWidth()) {
        Card(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "用户备注（版主/超管）",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "仅版主以上可见，普通账号会提示权限不够",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                when {
                    state.loading -> Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp,
                        )
                    }

                    state.unavailable -> Text(
                        text = UserRemarkViewModel.UNAVAILABLE_MESSAGE,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    )

                    else -> {
                        state.error?.let { msg ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { vm.load() }, enabled = !state.busy) {
                                    Text("重试")
                                }
                            }
                        }

                        // 备注列表
                        if (state.items.isEmpty()) {
                            Text(
                                text = "暂无备注",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            state.items.forEach { remark ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = remark.remark,
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        if (remark.pub) {
                                            Text(
                                                text = "公开",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    TextButton(
                                        onClick = { confirmDelete = remark.rid },
                                        enabled = !state.busy && remark.rid > 0,
                                    ) { Text("删除") }
                                }
                                HorizontalDivider()
                            }
                        }

                        // 添加区
                        OutlinedTextField(
                            value = state.draft,
                            onValueChange = vm::updateDraft,
                            label = { Text("备注内容") },
                            placeholder = { Text("写给该用户的备注，仅版主以上可见") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                            maxLines = 5,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Switch(
                                checked = state.pub,
                                onCheckedChange = vm::updatePub,
                                enabled = !state.busy,
                            )
                            Text(
                                text = "公开",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.weight(1f))
                            TextButton(
                                enabled = !state.busy && state.draft.isNotBlank(),
                                onClick = { vm.add(state.draft, state.pub) },
                            ) {
                                Text(if (state.busy) "提交中…" else "添加备注")
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    // 删除二次确认
    confirmDelete?.let { rid ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("删除备注") },
            text = { Text("确定删除这条备注吗？该操作不可恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    vm.delete(rid)
                    confirmDelete = null
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text("取消") }
            },
        )
    }
}
