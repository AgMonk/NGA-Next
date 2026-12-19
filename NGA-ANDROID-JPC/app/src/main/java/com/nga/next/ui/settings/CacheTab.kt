package com.nga.next.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nga.next.data.StorageRepository
import com.nga.next.data.formatBytes
import com.nga.next.viewmodel.SettingsUiState
import com.nga.next.viewmodel.SettingsViewModel

/**
 * 「缓存」分页（需求 11）：缓存占用合计、逐项清单与清空。
 *
 * 功能口径与原全局配置页的「缓存」分组完全一致：不清登录账号 / IP 轨迹等用户数据；
 * 二次确认弹窗保留，避免误触把图片 / 索引缓存清空后回源重取。
 *
 * @param state 缓存占用快照（占用合计、逐项清单、清理中状态、提示文案）
 * @param vm 缓存清理入口（刷新占用 / 清空可清理缓存）
 */
@Composable
fun CacheTab(
    state: SettingsUiState,
    vm: SettingsViewModel,
) {
    var confirmClear by remember { mutableStateOf(false) }
    var pendingClear by remember { mutableStateOf<StorageRepository.StoreRow?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CacheUsageCard(state)
        state.stores.forEach { row ->
            val hasData = row.rows > 0 || row.bytes > 0
            StoreRowCard(
                row = row,
                enabled = !state.loading && !state.clearing && state.clearingStore == null && hasData,
                clearing = state.clearingStore == row.location,
                onClick = { pendingClear = row },
            )
        }
        Button(
            onClick = { confirmClear = true },
            enabled = !state.loading && !state.clearing && state.clearingStore == null && state.usage.clearableBytes > 0,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (state.clearing) "正在清理…" else "清空缓存")
        }
        Text(
            text = "可点击上方任意一项单独清理；登录账号与设置不受影响。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    // 二次确认：清缓存虽然不动登录态，但图片/索引要回源重取，误触成本不低，先弹确认。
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

    pendingClear?.let { row ->
        AlertDialog(
            onDismissRequest = { pendingClear = null },
            title = { Text("清空${row.label}？") },
            text = {
                Text(
                    buildString {
                        append("将删除「${row.label}」（")
                        if (row.rows > 0) append("${row.rows} 条，")
                        append("占用 ${formatBytes(row.bytes)}），此操作不可撤销。")
                        append("登录账号、设置与其它缓存项不受影响。")
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = row.location
                    pendingClear = null
                    vm.clearStore(target)
                }) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { pendingClear = null }) { Text("取消") }
            },
        )
    }
}

/** 缓存占用合计：可清理部分（不含数据库文件本身，它清不掉）。 */
@Composable
private fun CacheUsageCard(state: SettingsUiState) {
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
}

/** 一行缓存：名称 + 条数/占用 + TTL 说明；点击卡片单独清理该项。 */
@Composable
private fun StoreRowCard(
    row: StorageRepository.StoreRow,
    enabled: Boolean,
    clearing: Boolean,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled && !clearing, onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.label,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (clearing) {
                        "正在清理…"
                    } else {
                        buildString {
                            if (row.rows > 0) append("${row.rows} 条 · ")
                            append(formatBytes(row.bytes))
                        }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (enabled || clearing) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
            // 只展示中文说明：表名 / 目录名等英文标识（row.location）属于排障信息，不给用户看
            Text(
                text = row.ttlHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
