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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nga.next.data.RevealCandidate
import com.nga.next.data.RevealRecord
import com.nga.next.database.RevealPhase
import com.nga.next.database.RevealStatus
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.viewmodel.AnonymousRevealUiState
import com.nga.next.viewmodel.AnonymousRevealViewModel
import com.nga.next.viewmodel.RevealCandidateInput
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 匿名识破页（A20 / §20.1；参考 web-vite `AnonymousRevealDialog.vue`）。
 *
 * 两种用法：① 选择 / 输入实名 UID 单独比对；② 留空扫描全主题候选，覆盖率 100% 命中即停，
 * 否则列出全部达标者。跑前弹提醒确认；请求期间可中止，未完成进度落库可续跑。
 *
 * `tid <= 0` 为纯历史模式：只展示全部历史报告，不显示比对 / 扫描入口。
 *
 * @param onBack 返回上一屏
 * @param onOpenTopic 点击历史记录回看主题（tid，锚点 pid 可为 null）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnonymousRevealScreen(
    vm: AnonymousRevealViewModel,
    onBack: () -> Unit,
    onOpenTopic: (Long, Long?) -> Unit = { _, _ -> },
) {
    val state by vm.uiState.collectAsStateWithLifecycle()

    // UID 输入框（预填主题作者 uid）；候选 chip 点击回填。
    var uidText by remember(state.defaultUid, state.historyOnly) {
        mutableStateOf(if (state.defaultUid > 0) state.defaultUid.toString() else "")
    }
    // 跑前提醒确认弹窗待触发动作：null = 未弹出
    var pendingAction by remember { mutableStateOf<PendingAction?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            NgaSectionTopBar(
                title = "匿名识破",
                onBack = onBack,
                actions = {
                    TextButton(
                        onClick = { confirmClear = true },
                        enabled = !state.running && state.history.isNotEmpty(),
                    ) { Text("清空") }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!state.historyOnly) {
                TargetLine(state)
                HintBlock()

                OutlinedTextField(
                    value = uidText,
                    onValueChange = { uidText = it },
                    label = { Text("实名用户 UID（留空可扫描全主题）") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                )

                CandidateChips(
                    candidates = state.candidates,
                    disabled = state.running,
                    onPick = { uid, _ -> uidText = uid.toString() },
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TextButton(
                        enabled = !state.running,
                        onClick = { pendingAction = PendingAction.Single },
                    ) { Text("比对所选用户") }
                    TextButton(
                        enabled = !state.running,
                        onClick = { pendingAction = PendingAction.Scan },
                    ) { Text("扫描全主题用户") }
                }

                ProgressBlock(state = state, onAbort = vm::abort)
                VerdictBlock(state = state)
                MatchesBlock(state = state)
            } else {
                Text(
                    text = "识破历史报告（仅保存在本机）",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            HistoryList(
                state = state,
                onResume = vm::resume,
                onDelete = vm::deleteRecord,
                onOpenTopic = onOpenTopic,
            )
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空匿名识破数据？") },
            text = {
                Text(
                    "将删除本机保存的全部匿名识破记录（共 ${state.history.size} 条），此操作不可撤销。" +
                        "登录账号、设置与缓存不受影响。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    vm.clearAll()
                }) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            },
        )
    }

    pendingAction?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingAction = null },
            title = { Text("开始匿名识破") },
            text = { Text(vm.revealReminder()) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingAction = null
                        when (action) {
                            PendingAction.Single -> {
                                val uid = uidText.trim().toLongOrNull() ?: 0L
                                val name = state.candidates.firstOrNull { it.uid == uid }?.name.orEmpty()
                                vm.startSingle(uid, name)
                            }
                            PendingAction.Scan -> vm.startScan()
                        }
                    },
                ) { Text("开始") }
            },
            dismissButton = { TextButton(onClick = { pendingAction = null }) { Text("取消") } },
        )
    }

    state.message?.let { message ->
        AlertDialog(
            onDismissRequest = vm::consumeMessage,
            title = { Text("提示") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = vm::consumeMessage) { Text("知道了") } },
        )
    }
}

private enum class PendingAction { Single, Scan }

@Composable
private fun TargetLine(state: AnonymousRevealUiState) {
    val parts = mutableListOf<String>()
    if (state.anonymLou > 0) parts += "${state.anonymLou} 楼"
    if (state.anonymName.isNotBlank()) parts += state.anonymName
    parts += "pid ${state.anonymPid}"
    Text(
        text = "目标匿名楼层：${parts.joinToString(" · ")}",
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

@Composable
private fun HintBlock() {
    Text(
        text = "判定口径：两侧 __ROWS 一致、可见楼层号无交集、并集数量 ≥ __ROWS 的 90%。" +
            "结果是基于筛选视图的推断，不等同于服务端实名信息。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

@Composable
private fun CandidateChips(
    candidates: List<RevealCandidateInput>,
    disabled: Boolean,
    onPick: (uid: Long, name: String) -> Unit,
) {
    if (candidates.isEmpty()) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        candidates.take(6).forEach { candidate ->
            AssistChip(
                enabled = !disabled,
                onClick = { onPick(candidate.uid, candidate.name) },
                label = {
                    Text(
                        text = "${candidate.name} (${candidate.uid})",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
private fun ProgressBlock(state: AnonymousRevealUiState, onAbort: () -> Unit) {
    if (!state.running) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.padding(end = 12.dp))
            Column {
                val phaseText = when (state.phase) {
                    "author" -> "只看作者视图"
                    "anon" -> "只看匿名视图"
                    else -> "比对中"
                }
                Text(text = phaseText, style = MaterialTheme.typography.bodyMedium)
                if (state.totalPages > 0) {
                    Text(
                        text = "第 ${state.page} / ${state.totalPages} 页",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.scanTotal > 0) {
                    Text(
                        text = "比对用户 ${state.scanDone}/${state.scanTotal}" +
                            (state.scanName.ifBlank { "" }.let { if (it.isBlank()) "" else "：$it" }),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.waitText.isNotBlank()) {
                    Text(
                        text = state.waitText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        TextButton(onClick = onAbort) { Text("中止识破", color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun VerdictBlock(state: AnonymousRevealUiState) {
    val verdict = state.verdict ?: return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = verdict.reason,
            style = MaterialTheme.typography.bodyMedium,
            color = if (verdict.matched) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.error,
        )
        MetricRow("实名 __ROWS", "${verdict.author.rows}" + recoveredTag(verdict.author.rowsRecovered))
        MetricRow("匿名 __ROWS", "${verdict.anonymous.rows}" + recoveredTag(verdict.anonymous.rowsRecovered))
        MetricRow(
            "实名可见楼层",
            "${verdict.author.lous.size} 层 / ${verdict.author.pages} 页",
        )
        MetricRow(
            "匿名可见楼层",
            "${verdict.anonymous.lous.size} 层 / ${verdict.anonymous.pages} 页",
        )
        MetricRow("交集楼层", "${verdict.intersection.size} 个")
        MetricRow(
            "并集覆盖",
            "${verdict.unionCount} / ${verdict.author.rows}（${formatPercent(verdict.coverage)}）",
        )
        Text(
            text = "实名可见：${joinLous(verdict.author.lous)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "匿名可见：${joinLous(verdict.anonymous.lous)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MatchesBlock(state: AnonymousRevealUiState) {
    if (state.scanInfo.isBlank()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = state.scanInfo,
            style = MaterialTheme.typography.bodyMedium,
            color = if (state.matches.isEmpty()) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.primary,
        )
        if (state.matches.isEmpty()) {
            Text(
                text = "未找到满足判定口径的用户。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            state.matches.forEach { candidate -> MatchRow(candidate) }
        }
    }
}

@Composable
private fun MatchRow(candidate: RevealCandidate) {
    val result = candidate.result
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = "${candidate.name}（${candidate.uid}）",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = "__ROWS ${result.author.rows} · 实名 ${result.author.lous.size} 层 · 匿名 ${result.anonymous.lous.size} 层",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "并集覆盖：${result.unionCount} / ${result.author.rows}（${formatPercent(result.coverage)}）",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun HistoryList(
    state: AnonymousRevealUiState,
    onResume: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onOpenTopic: (Long, Long?) -> Unit,
) {
    if (state.history.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "还没有识破记录",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = "比对过的主题 / 楼层会出现在这里；记录仅保存在本机",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        return
    }

    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(state.history, key = { it.id }) { record ->
            HistoryRow(
                record = record,
                onResume = onResume,
                onDelete = onDelete,
                onOpenTopic = onOpenTopic,
            )
            HorizontalDivider()
        }
    }
}

@Composable
private fun HistoryRow(
    record: RevealRecord,
    onResume: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onOpenTopic: (Long, Long?) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val target = record.targetName.ifBlank { "UID ${record.targetUid}" }
            Text(
                text = "#${record.tid} · $target",
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${statusLabel(record.status)} · ${phaseLabel(record.phase)} · ${formatTime(record.updatedAt)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (record.status == RevealStatus.DONE) {
                Text(
                    text = "覆盖率 ${formatPercent(record.matchScore)} · 实名 ${record.authorLous.size} 层 / 匿名 ${record.anonLous.size} 层",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { onOpenTopic(record.tid, null) }) { Text("回看") }
            if (record.status != RevealStatus.DONE) {
                TextButton(onClick = { onResume(record.id) }) { Text("继续") }
            }
            TextButton(onClick = { onDelete(record.id) }) {
                Text("删除", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private fun statusLabel(status: RevealStatus): String = when (status) {
    RevealStatus.RUNNING -> "进行中"
    RevealStatus.DONE -> "已完成"
    RevealStatus.ABORTED -> "已中止"
    RevealStatus.FAILED -> "失败"
}

private fun phaseLabel(phase: RevealPhase): String = when (phase) {
    RevealPhase.AUTHOR -> "作者视图"
    RevealPhase.ANON -> "匿名视图"
    RevealPhase.COMPARE -> "比对收尾"
}

private fun recoveredTag(rowsRecovered: Boolean): String = if (rowsRecovered) "（末页还原）" else ""

/** 结论指标行：左列指标名、右列值（两端对齐）。 */
@Composable
private fun MetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun formatPercent(coverage: Double): String = String.format(Locale.getDefault(), "%.1f%%", coverage * 100)

private fun joinLous(lous: List<Int>): String {
    if (lous.isEmpty()) return "（无可见楼层）"
    val head = lous.take(120).joinToString(", ")
    return if (lous.size > 120) "$head …（共 ${lous.size} 个）" else head
}

private val historyTimeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

private fun formatTime(epochMillis: Long): String =
    if (epochMillis <= 0L) "—" else historyTimeFormat.format(Date(epochMillis))
