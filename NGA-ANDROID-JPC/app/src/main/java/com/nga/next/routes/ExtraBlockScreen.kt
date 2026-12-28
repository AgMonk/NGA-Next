package com.nga.next.routes

import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.ExtraBlockKeyword
import com.nga.next.data.ExtraBlockUser
import com.nga.next.ui.common.ShareLinks
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.viewmodel.ExtraBlockViewModel

/** 添加弹窗的目标类型：用户 / 关键词。 */
private enum class AddTarget { USER, KEYWORD }

/** 导出弹窗的文本形态：原始 JSON / Base64。 */
private enum class ExportFormat { JSON, BASE64 }

/**
 * 额外屏蔽管理页（A04）：屏蔽用户（uid 精确）+ 屏蔽关键词（归一化子串），
 * 兼容「NGA优化摸鱼体验」脚本 JSON / Base64 导入导出。
 *
 * 纯客户端：规则只存本机 [com.nga.next.data.ExtraBlockStore]，不发服务端写接口。
 * VM 在本屏内装配（与 [BlockListScreen] 同口径）；路由条目由主控在 `HomeScreen.kt`
 * 接 `Screen.ExtraBlock`（见交付报告待接线 patch）。
 *
 * @param onBack 返回上一屏
 */
@Composable
fun ExtraBlockScreen(
    container: AppContainer,
    onBack: () -> Unit,
    /** 进「更多屏蔽」（B2.7 / B3.5：主题 / 版面 / 关键词 × 三态）管理页；null 时不显示入口。 */
    onOpenBlockList: (() -> Unit)? = null,
) {
    val vm: ExtraBlockViewModel = viewModel(key = "extra-block") {
        ExtraBlockViewModel(container.extraBlockStore)
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }
    // 本屏 VM 同样是 Activity 级复用：从列表页回到本页时重读一次，避免展示上一轮的旧快照。
    LaunchedEffect(Unit) { vm.reload() }

    // 「添加」弹窗状态；null = 未弹出
    var showAddDialog by remember { mutableStateOf(false) }
    // 「导入」弹窗状态；null = 未弹出
    var showImportDialog by remember { mutableStateOf(false) }
    // 「导出」弹窗状态；null = 未弹出
    var showExportDialog by remember { mutableStateOf(false) }
    // 清空整份规则的二次确认弹窗状态；null = 未弹出
    var pendingClear by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            NgaSectionTopBar(
                title = "额外屏蔽",
                onBack = onBack,
                actions = {
                    if (onOpenBlockList != null) {
                        TextButton(onClick = onOpenBlockList) { Text("更多屏蔽") }
                    }
                    TextButton(onClick = { showImportDialog = true }) { Text("导入") }
                    TextButton(onClick = { showExportDialog = true }) { Text("导出") }
                    TextButton(onClick = { pendingClear = true }) { Text("清空") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { showAddDialog = true }) { Text("添加屏蔽") }
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (state.empty) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "还没有额外屏蔽",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "按用户 UID 或关键词添加屏蔽；规则只保存在本机，可导入脚本配置",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    if (state.users.isNotEmpty()) {
                        item(key = "header-users") {
                            Text(
                                text = "屏蔽用户（${state.users.size}）",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        items(state.users, key = { "user-${it.uid}" }) { user ->
                            ExtraUserRow(user = user, onRemove = { vm.removeUser(user.uid) })
                            HorizontalDivider()
                        }
                    }
                    if (state.keywords.isNotEmpty()) {
                        item(key = "header-keywords") {
                            Text(
                                text = "屏蔽关键词（${state.keywords.size}）",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        items(state.keywords, key = { "kw-${it.value}" }) { keyword ->
                            ExtraKeywordRow(keyword = keyword, onRemove = { vm.removeKeyword(keyword.value) })
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddExtraBlockDialog(
            onDismiss = { showAddDialog = false },
            onSubmitUser = { uid, name, remark ->
                vm.addUser(uid, name, remark)
                showAddDialog = false
            },
            onSubmitKeyword = { value ->
                vm.addKeyword(value)
                showAddDialog = false
            },
        )
    }

    if (showImportDialog) {
        ImportExtraBlockDialog(
            error = state.error,
            onDismiss = {
                vm.consumeError()
                showImportDialog = false
            },
            onImport = { raw -> vm.importFromText(raw) },
            onFillClipboard = {
                val cm = context.getSystemService(ClipboardManager::class.java)
                readClipboardText(cm, context)
            },
        )
    }

    if (showExportDialog) {
        ExportExtraBlockDialog(
            onDismiss = { showExportDialog = false },
            onCopy = { text -> ShareLinks.copy(context, text, "已复制配置") },
            exportJson = vm::exportJson,
            exportBase64 = vm::exportBase64,
        )
    }

    if (pendingClear) {
        AlertDialog(
            onDismissRequest = { pendingClear = false },
            title = { Text("清空额外屏蔽") },
            text = { Text("确定清空全部额外屏蔽的用户与关键词吗？此操作不可恢复。") },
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

/** 单条屏蔽用户行：用户名 / uid + 备注 + 解除按钮。 */
@Composable
private fun ExtraUserRow(
    user: ExtraBlockUser,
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
                text = user.name?.takeIf { it.isNotBlank() } ?: "用户 #${user.uid}",
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    append("uid ${user.uid}")
                    user.remark?.takeIf { it.isNotBlank() }?.let { append(" · 备注：$it") }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(onClick = onRemove) { Text("解除") }
    }
}

/** 单条屏蔽关键词行：关键词 + 解除按钮。 */
@Composable
private fun ExtraKeywordRow(
    keyword: ExtraBlockKeyword,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = keyword.value,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onRemove) { Text("解除") }
    }
}

/**
 * 添加弹窗：先选「用户 / 关键词」，再填对应字段。
 * 用户：uid（必填数字）+ 用户名（可空）+ 备注（可空）；关键词：关键词原文（必填）。
 */
@Composable
private fun AddExtraBlockDialog(
    onDismiss: () -> Unit,
    onSubmitUser: (uid: Long, name: String?, remark: String?) -> Unit,
    onSubmitKeyword: (value: String) -> Unit,
) {
    var target by remember { mutableStateOf(AddTarget.USER) }
    var uid by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var remark by remember { mutableStateOf("") }
    var keyword by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加额外屏蔽") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = target == AddTarget.USER,
                        onClick = { target = AddTarget.USER },
                        label = { Text("用户") },
                    )
                    FilterChip(
                        selected = target == AddTarget.KEYWORD,
                        onClick = { target = AddTarget.KEYWORD },
                        label = { Text("关键词") },
                    )
                }
                when (target) {
                    AddTarget.USER -> {
                        OutlinedTextField(
                            value = uid,
                            onValueChange = { uid = it },
                            label = { Text("用户 UID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("用户名（可空，仅展示）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = remark,
                            onValueChange = { remark = it },
                            label = { Text("备注（可空）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    AddTarget.KEYWORD -> OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        label = { Text("关键词") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = when (target) {
                    AddTarget.USER -> uid.trim().toLongOrNull() != null
                    AddTarget.KEYWORD -> keyword.trim().isNotBlank()
                },
                onClick = {
                    when (target) {
                        AddTarget.USER -> onSubmitUser(uid.trim().toLongOrNull() ?: 0L, name.trim(), remark.trim())
                        AddTarget.KEYWORD -> onSubmitKeyword(keyword.trim())
                    }
                },
            ) { Text("添加") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/**
 * 导入弹窗：粘贴脚本配置文本（JSON 或 Base64），可一键从剪贴板填入；
 * 解码失败把 [error] 文案展示在输入框下方。
 */
@Composable
private fun ImportExtraBlockDialog(
    error: String?,
    onDismiss: () -> Unit,
    onImport: (raw: String) -> Unit,
    onFillClipboard: () -> String?,
) {
    var raw by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入脚本配置") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = raw,
                    onValueChange = { raw = it },
                    label = { Text("粘贴 JSON 或 Base64 配置") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4,
                    maxLines = 8,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { raw = onFillClipboard().orEmpty() }) {
                        Text("从剪贴板填入")
                    }
                }
                if (!error.isNullOrBlank()) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = raw.isNotBlank(),
                onClick = { onImport(raw) },
            ) { Text("导入") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/**
 * 导出弹窗：展示当前配置文本，可在 JSON / Base64 两种形态间切换并复制到剪贴板。
 */
@Composable
private fun ExportExtraBlockDialog(
    onDismiss: () -> Unit,
    onCopy: (text: String) -> Unit,
    exportJson: () -> String,
    exportBase64: () -> String,
) {
    var format by remember { mutableStateOf(ExportFormat.BASE64) }
    val text = if (format == ExportFormat.JSON) exportJson() else exportBase64()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导出配置") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = format == ExportFormat.JSON,
                        onClick = { format = ExportFormat.JSON },
                        label = { Text("JSON") },
                    )
                    FilterChip(
                        selected = format == ExportFormat.BASE64,
                        onClick = { format = ExportFormat.BASE64 },
                        label = { Text("Base64") },
                    )
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("配置文本") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4,
                    maxLines = 10,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onCopy(text) }) { Text("复制") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}
