package com.nga.next.ui.me

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nga.next.data.BlockUserClickTarget
import com.nga.next.data.BlockUserToken
import com.nga.next.data.clickTarget
import com.nga.next.viewmodel.MeBlockUiState
import com.nga.next.viewmodel.MeBlockViewModel
import kotlinx.coroutines.launch

/**
 * 「我的 → 屏蔽管理」嵌入块（对齐 nga-kot `BlockConfigFragment`）。
 *
 * 分「屏蔽用户」「屏蔽关键词」两段：名单读取 / 写回都走 [MeBlockViewModel]，
 * 底层是 `ucp get_block_word` / `set_block_word`（整份写回，见 VM 的 KDoc）。
 *
 * 屏蔽用户条目可点进用户中心：token 自带 UID 直接跳；只有用户名时用 [resolveUid] 反查
 * （`SearchApi.resolveUidByUsername`，与正文页 @ 用户同一套口径）；查不到或两者都没有时
 * 通过 [onMessage] 提示，不留「点了没反应」的行。
 */
@Composable
fun MeBlockContent(
    vm: MeBlockViewModel,
    onNeedLogin: () -> Unit,
    onOpenUser: (Long) -> Unit = {},
    onMessage: (String) -> Unit = {},
    resolveUid: suspend (String) -> Long? = { null },
    /** 官方屏蔽是否在主题列表 / 楼层启用（本地开关，不写服务端；名单本身始终保留）。 */
    filterEnabled: Boolean = true,
    onFilterEnabledChange: (Boolean) -> Unit = {},
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    when (val s = state) {
        MeBlockUiState.Loading -> Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { CircularProgressIndicator() }

        is MeBlockUiState.Error -> {
            if (s.needLogin) {
                MeLoginHint(onNeedLogin = onNeedLogin, detail = "登录账号后，即可查看与管理屏蔽的用户和关键词。")
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(text = s.message, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { vm.reload() }) { Text("重试") }
                }
            }
        }

        is MeBlockUiState.Loaded -> BlockList(
            keywords = s.keywords,
            users = s.users,
            onAddKeyword = vm::addKeyword,
            onRemoveKeyword = vm::removeKeyword,
            onAddUser = vm::addUser,
            onRemoveUser = vm::removeUser,
            onUserClick = { token ->
                when (val target = token.clickTarget) {
                    is BlockUserClickTarget.Direct -> onOpenUser(target.uid)
                    is BlockUserClickTarget.ByName -> scope.launch {
                        val uid = resolveUid(target.name)
                        if (uid != null && uid > 0) {
                            onOpenUser(uid)
                        } else {
                            onMessage("找不到用户「${target.name}」")
                        }
                    }
                    BlockUserClickTarget.Unavailable -> onMessage("没有 UID，无法跳转")
                }
            },
            filterEnabled = filterEnabled,
            onFilterEnabledChange = onFilterEnabledChange,
        )
    }
}

@Composable
private fun BlockList(
    keywords: List<String>,
    users: List<BlockUserToken>,
    onAddKeyword: (String) -> Unit,
    onRemoveKeyword: (String) -> Unit,
    onAddUser: (String) -> Unit,
    onRemoveUser: (String) -> Unit,
    onUserClick: (BlockUserToken) -> Unit,
    filterEnabled: Boolean,
    onFilterEnabledChange: (Boolean) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(text = "在主题列表与楼层中过滤", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "服务端只保存名单、不做过滤；关闭后名单仍保留，只是本机不再按它隐藏或占位。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = filterEnabled,
                        onCheckedChange = onFilterEnabledChange,
                    )
                }
            }
        }
        item {
            Section(
                title = "屏蔽关键词",
                hint = "输入关键词，空格分隔的整段会作为一条加入",
                items = keywords,
                onAdd = onAddKeyword,
                onRemove = onRemoveKeyword,
            )
        }
        item {
            BlockUserSection(
                title = "屏蔽用户",
                hint = "输入 UID 或用户名，存量 UID/用户名 原样识别",
                users = users,
                onAdd = onAddUser,
                onRemove = onRemoveUser,
                onUserClick = onUserClick,
            )
        }
    }
}

/** 关键词段：每条一行纯文本，样式保持原样。 */
@Composable
private fun Section(
    title: String,
    hint: String,
    items: List<String>,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    var input by remember { mutableStateOf("") }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(hint) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                )
                TextButton(onClick = {
                    onAdd(input)
                    input = ""
                }) { Text("添加") }
            }

            if (items.isEmpty()) {
                Text(
                    text = "暂无",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                items.forEach { token ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = token,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { onRemove(token) }) {
                            Text("移出", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

/**
 * 屏蔽用户段：一行一个，主标题 [BlockUserToken.title]，有 UID 与用户名时次行展示
 * [BlockUserToken.subtitle]；移出按 token 原始串回调，由 VM 定位删除。
 * 整行可点（[BlockUserToken.clickTarget] 决定去向），点空白处也能进用户中心，不占额外按钮。
 */
@Composable
private fun BlockUserSection(
    title: String,
    hint: String,
    users: List<BlockUserToken>,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    onUserClick: (BlockUserToken) -> Unit,
) {
    var input by remember { mutableStateOf("") }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(hint) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                )
                TextButton(onClick = {
                    onAdd(input)
                    input = ""
                }) { Text("添加") }
            }

            if (users.isEmpty()) {
                Text(
                    text = "暂无",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                users.forEach { token ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onUserClick(token) }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = token.title, style = MaterialTheme.typography.bodyMedium)
                            token.subtitle?.let { subtitle ->
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        TextButton(onClick = { onRemove(token.raw) }) {
                            Text("移出", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
