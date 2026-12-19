package com.nga.next.routes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.nga.next.data.DistributionMode
import com.nga.next.data.DistributionRow
import com.nga.next.data.ForumBucket
import com.nga.next.data.ForumTopicGroup
import com.nga.next.data.ProfileExport
import com.nga.next.data.ProfileReportData
import com.nga.next.data.ProfileReportRecord
import com.nga.next.data.ProfileStats
import com.nga.next.database.ProfileReportPhase
import com.nga.next.database.ProfileReportStatus
import com.nga.next.ui.common.NgaDatePickerField
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.ui.components.NgaIcons
import com.nga.next.viewmodel.ProfileAnalysisUiState
import com.nga.next.viewmodel.ProfileAnalysisViewModel

/**
 * 用户画像分析页（A21 / E5，参考 web-vite `ProfileAnalysisView.vue`）。
 *
 * 分区：查询参数 → 任务进度 → 结果（三个版面分布 + 主题明细）→ 历史报告 → 导出。
 * 抓取编排 / 持久化 / 聚合口径都在 VM 与引擎，本屏只负责输入、进度展示与结果渲染。
 *
 * @param onBack 返回上一屏
 * @param onOpenTopic 主题跳转；参数为 `(tid, fid?)`，fid 未知传 null
 * @param onExportBbcode 导出 BBCode（复制 / 落盘由外层 A22 接线）
 * @param onExportHtml 导出单文件 HTML
 * @param onExportPng 导出 PNG
 * @param forumNames fid → 版面名映射；未命中回退「版面 <fid>」
 */
@Composable
fun ProfileAnalysisScreen(
    vm: ProfileAnalysisViewModel,
    onBack: () -> Unit,
    onOpenTopic: (Long, Long?) -> Unit = { _, _ -> },
    onExportBbcode: (ProfileReportData) -> Unit = {},
    onExportHtml: (ProfileReportData) -> Unit = {},
    onExportPng: (ProfileReportData) -> Unit = {},
    forumNames: Map<Long, String> = emptyMap(),
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }

    val recordedNames: Map<Long, String> = buildMap {
        state.buckets.forEach { if (it.name.isNotBlank()) put(it.fid, it.name) }
        state.groups.forEach { if (it.name.isNotBlank()) put(it.fid, it.name) }
        state.report?.records?.forEach { if (it.forumName.isNotBlank()) put(it.fid, it.forumName) }
    }
    val nameOf: (Long) -> String = { fid ->
        forumNames[fid]?.takeIf { it.isNotBlank() }
            ?: recordedNames[fid]?.takeIf { it.isNotBlank() }
            ?: if (fid < 0L) "个人版面 ${-fid}" else "版面 $fid"
    }

    Scaffold(
        topBar = {
            NgaSectionTopBar(
                title = "用户画像分析",
                onBack = onBack,
                actions = {
                    TextButton(
                        onClick = { confirmClear = true },
                        enabled = state.history.isNotEmpty() && state.status != ProfileReportStatus.RUNNING,
                    ) { Text("清空") }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { QueryCard(state = state, vm = vm) }

            if (state.history.isNotEmpty()) {
                item {
                    HistoryCard(
                        history = state.history,
                        onOpen = { vm.loadReport(it.id) },
                        onResume = { vm.resume(it.id) },
                        onDelete = { vm.deleteReport(it.id) },
                        onFavorite = { vm.toggleFavorite(it) },
                    )
                }
            }

            if (state.status != ProfileReportStatus.IDLE) {
                item { ProgressCard(state = state) }
            }

            val report = state.report
            if (report != null && state.totalCount > 0) {
                item {
                    ResultCard(
                        buckets = state.buckets,
                        groups = state.groups,
                        nameOf = nameOf,
                        onOpenTopic = onOpenTopic,
                    )
                }
                item {
                    ExportCard(
                        report = report,
                        onExportBbcode = onExportBbcode,
                        onExportHtml = onExportHtml,
                        onExportPng = onExportPng,
                    )
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空画像分析数据？") },
            text = {
                Text(
                    "将删除本机保存的全部画像分析报告（共 ${state.history.size} 份），此操作不可撤销。" +
                        "登录账号、设置与缓存不受影响。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    vm.clearAllReports()
                }) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            },
        )
    }
}

// ------------------------------------------------------------ 查询参数

@Composable
private fun QueryCard(state: ProfileAnalysisUiState, vm: ProfileAnalysisViewModel) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("查询参数", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = state.uidInput,
                onValueChange = vm::setUidInput,
                label = { Text("用户 uid 或用户名") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NgaDatePickerField(
                    value = state.startDate,
                    onValueChange = vm::setStartDate,
                    label = "开始日期",
                    modifier = Modifier.weight(1f),
                )
                NgaDatePickerField(
                    value = state.endDate,
                    onValueChange = vm::setEndDate,
                    label = "结束日期",
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (state.status) {
                    ProfileReportStatus.RUNNING -> {
                        Button(onClick = vm::pause) { Text("暂停") }
                    }
                    ProfileReportStatus.PAUSED, ProfileReportStatus.ERROR -> {
                        Button(onClick = { vm.retry() }) { Text("继续") }
                    }
                    else -> {
                        Button(onClick = { vm.startAnalysis(state.startDate, state.endDate) }) { Text("开始分析") }
                    }
                }
            }
            state.errorMessage?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

// ------------------------------------------------------------ 进度

@Composable
private fun ProgressCard(state: ProfileAnalysisUiState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(statusLabel(state.status), style = MaterialTheme.typography.labelLarge)
                Text(phaseLabel(state.phase), style = MaterialTheme.typography.bodyMedium)
                Text(
                    "第 ${state.cursorPage} 页",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "主题 ${state.topicCount} / 回复 ${state.replyCount}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val pct = state.progressPct
            // 仅查询进行中 / 暂停时展示进度条；分析完成后不再显示加载动画。
            if (state.status == ProfileReportStatus.RUNNING || state.status == ProfileReportStatus.PAUSED) {
                if (pct != null) {
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { pct / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else if (state.status == ProfileReportStatus.RUNNING) {
                    androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            if (state.topicsTotal != null) {
                Text(
                    "主题检索共 ${state.topicsTotal} 条（回复检索不返回总数，按页推进到时间窗起点即停）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.truncated) {
                Text(
                    "结果受翻页上限 / 限流影响可能不完整，已如实标注",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            val span = state.report?.timeSpan
            Text(
                "结果跨度：${span?.let { ProfileStats.fmtTime(it.first) } ?: "—"} → " +
                    "${span?.let { ProfileStats.fmtTime(it.last) } ?: "—"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "操作：${ProfileStats.fmtMs(state.createdAt)} → " +
                    "${if (state.finishedAt > 0) ProfileStats.fmtMs(state.finishedAt) else "进行中"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ------------------------------------------------------------ 结果

@Composable
private fun ResultCard(
    buckets: List<ForumBucket>,
    groups: List<ForumTopicGroup>,
    nameOf: (Long) -> String,
    onOpenTopic: (Long, Long?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        DistributionSection(
            title = "主题的版面分布",
            buckets = buckets,
            mode = DistributionMode.TOPIC,
            nameOf = nameOf,
        )
        DistributionSection(
            title = "回复的版面分布",
            buckets = buckets,
            mode = DistributionMode.REPLY,
            nameOf = nameOf,
        )
        DistributionSection(
            title = "主题 + 回复的版面分布",
            buckets = buckets,
            mode = DistributionMode.ALL,
            nameOf = nameOf,
        )
        TopicDetailSection(groups = groups, nameOf = nameOf, onOpenTopic = onOpenTopic)
    }
}

@Composable
private fun DistributionSection(
    title: String,
    buckets: List<ForumBucket>,
    mode: DistributionMode,
    nameOf: (Long) -> String,
) {
    val rows = ProfileStats.distributionOf(buckets, mode, nameOf)
    val chartRows = ProfileStats.topWithOther(rows, CHART_TOP_N)
    val maxValue = chartRows.maxOfOrNull { it.value } ?: 1

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                Text(
                    "共 ${rows.sumOf { it.value }} 条 · ${rows.size} 个版面",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (rows.isEmpty()) {
                Text("（无记录）", style = MaterialTheme.typography.bodySmall)
                return@Column
            }

            // 条形图：前 N 项，其余合并「其他」
            chartRows.forEach { row ->
                BarRow(row = row, maxValue = maxValue)
            }
        }
    }
}

@Composable
private fun BarRow(row: DistributionRow, maxValue: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            row.name,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(140.dp),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            androidx.compose.material3.Surface(
                modifier = Modifier
                    .fillMaxWidth(fraction = (row.value.toFloat() / maxValue).coerceIn(0f, 1f))
                    .height(14.dp),
                color = MaterialTheme.colorScheme.primary,
                shape = MaterialTheme.shapes.small,
            ) {}
        }
        Text(
            "${row.value} ${(row.ratio * 100).format1f()}%",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.width(88.dp),
        )
    }
}

@Composable
private fun TopicDetailSection(
    groups: List<ForumTopicGroup>,
    nameOf: (Long) -> String,
    onOpenTopic: (Long, Long?) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("主题明细", style = MaterialTheme.typography.titleMedium)
            if (groups.isEmpty()) {
                Text("（无主题记录）", style = MaterialTheme.typography.bodySmall)
                return@Column
            }
            groups.forEach { group ->
                Text(
                    "${nameOf(group.fid)}（${group.count}）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                group.topics.forEach { topic ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            ProfileStats.fmtTime(topic.time),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            nameOf(topic.fid),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TextButton(
                            onClick = { if (topic.tid > 0L) onOpenTopic(topic.tid, null) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                ProfileExport.stripSubjectTags(topic.subject).ifBlank { "（无标题）" },
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

// ------------------------------------------------------------ 历史报告

@Composable
private fun HistoryCard(
    history: List<ProfileReportRecord>,
    onOpen: (ProfileReportRecord) -> Unit,
    onResume: (ProfileReportRecord) -> Unit,
    onDelete: (ProfileReportRecord) -> Unit,
    onFavorite: (ProfileReportRecord) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("历史报告", style = MaterialTheme.typography.titleMedium)
            history.forEach { record ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "${record.uname.ifBlank { "uid ${record.uid}" }}（uid ${record.uid}）",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            "${statusLabel(record.status)} · ${ProfileStats.fmtMs(record.updatedAt)} · " +
                                "主题 ${record.topicCount} / 回复 ${record.replyCount}" +
                                (if (record.truncated) " · 可能不完整" else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onFavorite(record) }) {
                        Icon(
                            imageVector = NgaIcons.Star,
                            contentDescription = "收藏",
                            tint = if (record.favorite) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { onOpen(record) }) { Text("回看") }
                    if (record.incomplete) {
                        TextButton(onClick = { onResume(record) }) { Text("继续") }
                    }
                    TextButton(onClick = { onDelete(record) }) {
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

// ------------------------------------------------------------ 导出

@Composable
private fun ExportCard(
    report: ProfileReportData,
    onExportBbcode: (ProfileReportData) -> Unit,
    onExportHtml: (ProfileReportData) -> Unit,
    onExportPng: (ProfileReportData) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("导出", style = MaterialTheme.typography.titleMedium)
            Text(
                "三个分布区只出图（前 $CHART_TOP_N 个版面，其余归入「其他」）；完整明细见 HTML / BBCode。" +
                    "BBCode 复制到剪贴板，HTML / PNG 保存到公共下载目录的 nga-next 文件夹。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onExportBbcode(report) }) { Text("复制 BBCode") }
                Button(onClick = { onExportHtml(report) }) { Text("HTML") }
                Button(onClick = { onExportPng(report) }) { Text("PNG") }
            }
        }
    }
}

// ------------------------------------------------------------ 文案

private fun statusLabel(status: String): String = when (status) {
    ProfileReportStatus.IDLE -> "未开始"
    ProfileReportStatus.RUNNING -> "查询中"
    ProfileReportStatus.PAUSED -> "已暂停"
    ProfileReportStatus.DONE -> "已完成"
    ProfileReportStatus.ERROR -> "出错"
    else -> status
}

private fun phaseLabel(phase: String): String = when (phase) {
    ProfileReportPhase.TOPICS -> "查询主题"
    ProfileReportPhase.REPLIES -> "查询回复"
    ProfileReportPhase.DONE -> "已完成"
    else -> phase
}

private fun Double.format1f(): String = String.format("%.1f", this)

/** 图表最多展示的版面数（其余合并「其他」；与 web-vite `CHART_TOP_N = 12` 一致）。 */
private const val CHART_TOP_N = 12
