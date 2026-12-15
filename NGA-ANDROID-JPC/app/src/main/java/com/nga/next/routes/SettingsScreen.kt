package com.nga.next.routes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import com.nga.next.data.StorageRepository
import com.nga.next.data.formatBytes
import com.nga.next.mmkv.SettingsStore
import com.nga.next.ui.bbcode.BbCodeEngineSetting
import com.nga.next.viewmodel.SettingsViewModel

/**
 * 设置页（任务 11）：缓存占用 + 缓存清单 + 清空缓存。
 *
 * 刻意只放缓存相关的三样东西：现在没有别的需要落盘的开关。
 * 清单里 `clearable = false` 的行（登录账号）只展示、不进清理范围，避免「一键清理」把登录态带走。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val vm: SettingsViewModel = viewModel { SettingsViewModel(container.storageRepository) }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    var confirmClear by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                actions = { TextButton(onClick = { vm.refresh() }) { Text("刷新") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = if (state.loading) "正在计算…" else formatBytes(state.usage.clearableBytes),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "可清理缓存合计（数据库文件 ${formatBytes(state.usage.databaseBytes)} 不含在内）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // BBCode 渲染引擎（§6.4）：auto 按内容自动分流，native/webview 手动指定
            EngineCard()

            // 7.7 正文页作者 IP 属地（默认关：开了要逐作者额外查 `func=ucp`）
            IpLocCard()
            // 7.9 正文页作者签名（默认关：签名是 BBCode，按需再开）
            SignatureCard()

            Text(
                text = "缓存清单",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.stores, key = { it.location }) { row -> StoreRowCard(row) }
            }

            Button(
                onClick = { confirmClear = true },
                enabled = !state.loading && !state.clearing && state.usage.clearableBytes > 0,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (state.clearing) "正在清理…" else "清空缓存")
            }
            Text(
                text = "只清通用缓存、正文缓存和图片缓存；登录账号、IP 轨迹等用户数据不动。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空缓存？") },
            text = {
                Text(
                    "将删除 ${formatBytes(state.usage.clearableBytes)} 缓存，" +
                        "图片需要重新下载，版面索引与正文下次进入会重新请求。登录状态不受影响。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    vm.clearCache()
                }) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            },
        )
    }
}

/** 一行缓存：名称 + 条数/占用 + TTL 说明；不可清理的行用灰字标注。 */
@Composable
private fun StoreRowCard(row: StorageRepository.StoreRow) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.label,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = buildString {
                        if (row.rows > 0) append("${row.rows} 条 · ")
                        append(formatBytes(row.bytes))
                        if (!row.clearable) append(" · 不清")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (row.clearable) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
            Text(
                text = "${row.location} · ${row.ttlHint}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 正文页作者 IP 属地开关（7.7）。
 *
 * 默认关：开启后每页 20 个作者要逐个查 `nuke.php?func=ucp`（每次约 12KB），
 * 只在需要判断地域时再开。改动即时写 MMKV，正文页**下次进入**生效（页内不热切）。
 */
@Composable
private fun IpLocCard() {
    var checked by remember { mutableStateOf(SettingsStore.showIpLoc) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "显示作者 IP 属地", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "正文页逐作者查询省级属地（串行 + 内存缓存，同一作者只查一次）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = checked,
                    onCheckedChange = { value ->
                        checked = value
                        SettingsStore.showIpLoc = value
                    },
                )
            }
        }
    }
}

/**
 * 正文页作者签名开关（7.9）。
 *
 * 默认关：签名是 BBCode 原文，渲染成正文块会拉长楼层；需要时再开。
 * 改动即时写 MMKV，正文页**下次进入**生效（页内不热切）。
 */
@Composable
private fun SignatureCard() {
    var checked by remember { mutableStateOf(SettingsStore.showSignature) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "显示作者签名", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "在楼层正文下方显示作者的签名（BBCode）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = checked,
                    onCheckedChange = { value ->
                        checked = value
                        SettingsStore.showSignature = value
                    },
                )
            }
        }
    }
}

/**
 * BBCode 渲染引擎选择（§6.4）。
 * 写 MMKV；正文页每次进入重新读取（页内不热切，翻页/刷新后生效）。
 */
@Composable
private fun EngineCard() {
    var current by remember { mutableStateOf(BbCodeEngineSetting.of(SettingsStore.bbcodeEngine)) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(text = "正文渲染引擎", style = MaterialTheme.typography.titleSmall)
            Text(
                text = "「自动」遇到版头/相册/合并表格时改用 WebView 渲染，其余走原生",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BbCodeEngineSetting.entries.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = option == current) {
                            current = option
                            SettingsStore.bbcodeEngine = option.key
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = option == current, onClick = {
                        current = option
                        SettingsStore.bbcodeEngine = option.key
                    })
                    Text(text = option.label, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
