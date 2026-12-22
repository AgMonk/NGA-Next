package com.nga.next.routes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.BlockEntry
import com.nga.next.data.BlockMode
import com.nga.next.data.BlockTargetType
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.viewmodel.BlockListViewModel

/**
 * 屏蔽列表管理页（B2.7 / B3.5）：查看全部本地屏蔽规则、按类型分组、逐条解除、一键清空。
 *
 * 纯客户端：规则只存本机 [com.nga.next.data.BlockStore]，不发服务端写接口、不改服务端状态。
 * VM 在本屏内装配（与 [ForumIndexScreen] / [MeScreen] 同口径）；路由条目由主控在
 * `HomeScreen.kt` 接 `Screen.BlockList`（见交付报告待接线 patch）。
 *
 * @param onBack 返回上一屏
 */
@Composable
fun BlockListScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val vm: BlockListViewModel = viewModel(key = "block-list") {
        BlockListViewModel(container.blockStore)
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }
    // 本屏 VM 同样是 Activity 级复用：从列表页回到本页时重读一次，避免展示上一轮的旧规则快照。
    LaunchedEffect(Unit) { vm.reload() }

    // 「添加规则」弹窗状态；null = 未弹出
    var showAddDialog by remember { mutableStateOf(false) }
    // 清空整份规则的二次确认弹窗状态；null = 未弹出
    var pendingClear by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            NgaSectionTopBar(
                title = "屏蔽管理",
                onBack = onBack,
                actions = {
                    TextButton(onClick = { showAddDialog = true }) { Text("添加") }
                    TextButton(onClick = { pendingClear = true }) { Text("清空") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            // 新增规则默认屏蔽方式：只在添加弹窗里能选的话，每次新加都得重选；这里给常驻设置
            DefaultModeSection(
                defaultMode = state.defaultMode,
                onSelect = vm::setDefaultMode,
            )
            if (state.empty) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "还没有屏蔽规则",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "按主题、版面 / 子版块或关键词添加屏蔽；规则只保存在本机",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    BlockTargetType.entries.forEach { type ->
                        val group = state.entries.filter { it.type == type }
                        if (group.isEmpty()) return@forEach
                        item(key = "header-${type.name}") {
                            Text(
                                text = groupTitle(type),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        items(group, key = { it.key }) { entry ->
                            BlockRuleRow(
                                entry = entry,
                                onRemove = { vm.remove(entry) },
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddBlockRuleDialog(
            defaultMode = state.defaultMode,
            onDismiss = { showAddDialog = false },
            onSubmit = { type, first, second, mode ->
                when (type) {
                    BlockTargetType.TOPIC -> vm.addTopic(first.toLongOrNull() ?: 0L, second, mode)
                    BlockTargetType.FORUM -> vm.addForum(
                        fid = first.toLongOrNull(),
                        stid = null,
                        name = second.ifBlank { null },
                        mode = mode,
                    )
                    BlockTargetType.KEYWORD -> vm.addKeyword(first, mode)
                }
                showAddDialog = false
            },
        )
    }

    if (pendingClear) {
        AlertDialog(
            onDismissRequest = { pendingClear = false },
            title = { Text("清空屏蔽规则") },
            text = { Text("确定清空全部本地屏蔽规则吗？此操作不可恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingClear = false
                        vm.clearAll()
                    },
                ) { Text("清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingClear = false }) { Text("取消") } },
        )
    }
}

/** 分组标题文案。 */
private fun groupTitle(type: BlockTargetType): String = when (type) {
    BlockTargetType.TOPIC -> "主题"
    BlockTargetType.FORUM -> "版面 / 子版块"
    BlockTargetType.KEYWORD -> "关键词"
}

/** 默认屏蔽方式选择（常驻在管理页顶部，空态也可设置）。 */
@Composable
private fun DefaultModeSection(
    defaultMode: BlockMode,
    onSelect: (BlockMode) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = "默认屏蔽方式",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BlockMode.entries.forEach { candidate ->
                FilterChip(
                    selected = defaultMode == candidate,
                    onClick = { onSelect(candidate) },
                    label = { Text(candidate.label) },
                )
            }
        }
        Text(
            text = "作用于官方屏蔽、额外屏蔽以及新增本地规则；已有本地规则保持各自选定的方式。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    HorizontalDivider()
}

/** 单条屏蔽规则行：主标题 + 次行（id / 方式）+ 解除按钮。 */
@Composable
private fun BlockRuleRow(
    entry: BlockEntry,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = entryTitle(entry),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = entrySubtitle(entry),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = entry.mode.label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onRemove) { Text("解除") }
    }
}

/** 行主标题：优先名称 / 关键词，缺省给「类型 #id」占位。 */
private fun entryTitle(entry: BlockEntry): String = when (entry.type) {
    BlockTargetType.TOPIC -> entry.targetName ?: "主题 #${entry.targetId}"
    BlockTargetType.FORUM -> entry.targetName ?: "版面 #${entry.targetId}"
    BlockTargetType.KEYWORD -> entry.targetName ?: "(空关键词)"
}

/** 行次行：主题给 tid；版面给 fid/stid；关键词给类型说明。 */
private fun entrySubtitle(entry: BlockEntry): String = when (entry.type) {
    BlockTargetType.TOPIC -> "tid ${entry.targetId}"
    BlockTargetType.FORUM -> "fid/stid ${entry.targetId}"
    BlockTargetType.KEYWORD -> "标题关键词"
}

/**
 * 添加规则弹窗：类型（主题 / 版面 / 关键词）+ 标识输入 + 屏蔽方式选择。
 *
 * [first] / [second] 语义随类型变：
 * - TOPIC：first = tid（数字），second = 可选标题快照；
 * - FORUM：first = fid 或合集 stid（数字，可空；匹配时同时比对 fid 与 stid），second = 版面名（可空，至少给一个）；
 * - KEYWORD：first = 关键词，second 忽略。
 */
@Composable
private fun AddBlockRuleDialog(
    defaultMode: BlockMode,
    onDismiss: () -> Unit,
    onSubmit: (type: BlockTargetType, first: String, second: String, mode: BlockMode) -> Unit,
) {
    var type by remember { mutableStateOf(BlockTargetType.TOPIC) }
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(defaultMode) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加屏蔽规则") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BlockTargetType.entries.forEach { candidate ->
                        FilterChip(
                            selected = type == candidate,
                            onClick = { type = candidate },
                            label = { Text(groupTitle(candidate)) },
                        )
                    }
                }
                when (type) {
                    BlockTargetType.TOPIC -> OutlinedTextField(
                        value = first,
                        onValueChange = { first = it },
                        label = { Text("主题 tid") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    BlockTargetType.FORUM -> {
                        OutlinedTextField(
                            value = first,
                            onValueChange = { first = it },
                            label = { Text("版面 fid 或合集 stid（可空）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = second,
                            onValueChange = { second = it },
                            label = { Text("版面名（可空）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    BlockTargetType.KEYWORD -> OutlinedTextField(
                        value = first,
                        onValueChange = { first = it },
                        label = { Text("关键词") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BlockMode.entries.forEach { candidate ->
                        FilterChip(
                            selected = mode == candidate,
                            onClick = { mode = candidate },
                            label = { Text(candidate.label) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = when (type) {
                    BlockTargetType.TOPIC -> first.trim().toLongOrNull() != null
                    BlockTargetType.FORUM -> {
                        val f = first.trim()
                        val s = second.trim()
                        // 数字 id 可为空（按版面名匹配）；填了就必须是合法数字（fid / stid）
                        (f.isEmpty() || f.toLongOrNull() != null) && (f.isNotEmpty() || s.isNotEmpty())
                    }
                    BlockTargetType.KEYWORD -> first.trim().isNotBlank()
                },
                onClick = { onSubmit(type, first.trim(), second.trim(), mode) },
            ) { Text("添加") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
