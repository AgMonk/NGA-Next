package com.nga.next.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nga.next.data.AnalyticsDataManager
import com.nga.next.data.AnalyticsDataStats
import com.nga.next.mmkv.SettingsStore
import kotlinx.coroutines.launch

/**
 * A24 设置页「分析数据管理」分组：
 *  ① 开关「记录 IP 属地轨迹」（[SettingsStore.ipTraceEnabled]，默认开，数据仅存本机 `ip_trace` 表）；
 *  ② 占用展示（条数 + 可读字节；加载中 / 失败可重试）；
 *  ③「清空分析数据」按钮 + 二次确认弹窗，清空后刷新统计并提示已清空。
 *
 * 当前纳入统计的：IP 属地轨迹（`ip_trace`，A23）、匿名识破结论（`reveal_result`，A20）、
 * 用户画像报告（`profile_report`，A21/A22）；由 [AnalyticsDataManager] 汇总，本组件不硬编码表名。
 *
 * 开关口径与「显示作者 IP 属地」（[SettingsStore.showIpLoc]，正文是否展示）互不影响：
 * 本开关只管**是否落库记录轨迹**，关掉后正文原本展示的属地也不会再补查。
 *
 * @param manager 分析数据管理仓库（统计 / 清空）；由设置页容器注入，便于替换实现与单测。
 * @param modifier 外层布局修饰符。
 */
@Composable
fun AnalyticsDataSection(
    manager: AnalyticsDataManager,
    modifier: Modifier = Modifier,
) {
    var traceEnabled by remember { mutableStateOf(SettingsStore.ipTraceEnabled) }
    var stats by remember { mutableStateOf<AnalyticsDataStats?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var clearedNote by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        loading = true
        error = false
        try {
            stats = manager.stats()
        } catch (e: Exception) {
            error = true
            stats = null
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsSectionHeader("分析数据")

        SettingsSwitchRow(
            title = "记录 IP 属地轨迹",
            description = "数据仅保存在本机 `ip_trace` 表；关闭后不再记录新的属地轨迹，已有记录可在下方手动清空。",
            checked = traceEnabled,
            onCheckedChange = {
                traceEnabled = it
                SettingsStore.ipTraceEnabled = it
            },
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                when {
                    loading -> Text(
                        text = "正在计算…",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    error -> Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "占用读取失败",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { scope.launch { refresh() } }) {
                            Text("重试")
                        }
                    }
                    else -> stats?.let { snapshot ->
                        Text(
                            text = "${snapshot.totalRows} 条 · " +
                                AnalyticsDataManager.formatBytes(snapshot.totalBytes),
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
                Text(
                    text = "当前统计范围：IP 属地轨迹（ip_trace）、匿名识破结论（reveal_result）、用户画像报告（profile_report）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Button(
            onClick = { confirmClear = true },
            enabled = !loading && !clearing && stats?.isEmpty == false,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (clearing) "正在清空…" else "清空分析数据")
        }

        if (clearedNote) {
            Text(
                text = "已清空分析数据",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空分析数据？") },
            text = {
                Text(
                    "将删除本机保存的全部分析数据：IP 属地轨迹、匿名识破结论、用户画像报告（共 ${stats?.totalRows ?: 0} 条），此操作不可撤销。" +
                        "登录账号与其他设置不受影响。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    scope.launch {
                        clearing = true
                        try {
                            manager.clearAll()
                            refresh()
                            clearedNote = true
                        } finally {
                            clearing = false
                        }
                    }
                }) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            },
        )
    }
}
