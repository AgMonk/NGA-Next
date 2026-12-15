package com.nga.next.ui.checkin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.viewmodel.CheckInUiState
import com.nga.next.viewmodel.CheckInViewModel
import com.nga.next.worker.AutoCheckInWorker
import com.nga.webapi.model.CheckInWallet
import com.nga.webapi.model.MissionInfo

/**
 * 签到与任务（2.3 / 14.1 / 14.2 同页）。
 *
 * 页面结构对齐 web-vite 的 `CheckInView.vue`：状态卡（连续 / 累计 / 上次签到 / 金币 / N币）+
 * 每日文案 + 任务区；额外的两块是 App 侧语义：
 * - 「自动签到 / 自动任务」是**按账号**的开关，后台 Worker 在启动与每日定时执行（14.2）；
 * - 每次写操作后都重载，任务列表跟着服务端走（签到会推进任务计数）。
 *
 * 入口挂在账号页（[com.nga.next.ui.account.AccountScreen]），不动共享的首页路由表。
 *
 * 「我的」tab 把同一份状态拆成 [CheckInTabContent]（签到）与 [MissionTabContent]（任务）两屏，
 * 两个嵌入块复用下面的私有行组件，避免两套排版各改一遍。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckInScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val vm: CheckInViewModel = viewModel(key = "checkin") {
        CheckInViewModel(
            repo = container.checkInRepository,
            selfUid = { container.accountRepository.cachedUid },
            autoStore = container.autoCheckInStore,
            onAutoEnabled = { AutoCheckInWorker.enqueueOnStart(context) },
        )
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

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("签到与任务") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                actions = { TextButton(onClick = { vm.refresh() }) { Text("刷新") } },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            when {
                state.loading && state.status == null -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator() }

                state.needLogin -> Hint(
                    title = "签到需要登录",
                    detail = "在账号页登录后回到这里，即可查看连续签到天数并一键签到。",
                )

                state.error != null && state.status == null -> Hint(
                    title = "加载失败",
                    detail = state.error.orEmpty(),
                    action = "重试" to { vm.refresh() },
                )

                else -> CheckInContent(
                    state = state,
                    onSign = { vm.sign() },
                    onCompleteMission = { vm.complete(it) },
                    onAutoCheckIn = { vm.setAutoCheckIn(it) },
                    onAutoMission = { vm.setAutoMission(it) },
                )
            }
        }
    }
}

/**
 * 「我的」容器里的**签到**嵌入块：状态卡 + 每日文案 + 自动签到开关。
 *
 * 与原 `CheckInScreen` 同一份 [CheckInUiState]，只是按 tab 拆开展示；任务列表不在这里。
 */
@Composable
fun CheckInTabContent(
    state: CheckInUiState,
    onSign: () -> Unit,
    onAutoCheckIn: (Boolean) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { StatusCard(state, onSign) }

        if (state.quips.isNotEmpty()) {
            item {
                Text(
                    text = state.quips.joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            AutoCheckInRow(
                autoCheckIn = state.autoCheckIn,
                onAutoCheckIn = onAutoCheckIn,
            )
        }

        // 后台 Worker 的上次回执（2026-12-15 口径：签到在后台跑，本页只做状态展示与手动补签，
        // 所以这里必须能看到「后台最近一次到底做了什么」，否则开关打开后用户没有任何反馈）。
        if (state.lastAutoReport.isNotBlank()) {
            item {
                Text(
                    text = "上次：${state.lastAutoReport}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 「我的」容器里的**任务**嵌入块：自动任务开关 + 今日任务列表。
 *
 * 任务进度与完成动作都来自 [CheckInUiState]（签到会推进计数，所以写操作后由 VM 统一重载）。
 */
@Composable
fun MissionTabContent(
    state: CheckInUiState,
    onCompleteMission: (Long) -> Unit,
    onAutoMission: (Boolean) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            AutoMissionRow(
                autoMission = state.autoMission,
                onAutoMission = onAutoMission,
            )
        }

        item {
            Text(
                text = "签到任务",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (state.missions.isEmpty()) {
            item {
                Text(
                    text = if (state.loading) "正在读取任务…" else "今天没有可做的签到任务",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(state.missions, key = { it.id }) { mission ->
                MissionRow(
                    mission = mission,
                    busy = state.busyMissionId == mission.id,
                    enabled = state.busyMissionId == null && CheckInTexts.missionEnabled(mission),
                    onClick = { onCompleteMission(mission.id) },
                )
            }
        }

        item {
            Text(
                text = "签到会推进任务计数，所以顺序固定为「先签到，再做任务」；" +
                    "任务结果以服务端回执为准，奖励文案原样展示。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 16.dp),
            )
        }
    }
}

/** 原账号页整页：签到与任务同列展示（保留旧入口的完整形态）。 */
@Composable
private fun CheckInContent(
    state: CheckInUiState,
    onSign: () -> Unit,
    onCompleteMission: (Long) -> Unit,
    onAutoCheckIn: (Boolean) -> Unit,
    onAutoMission: (Boolean) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { StatusCard(state, onSign) }

        if (state.quips.isNotEmpty()) {
            item {
                Text(
                    text = state.quips.joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AutoCheckInRow(state.autoCheckIn, onAutoCheckIn)
                AutoMissionRow(state.autoMission, onAutoMission)
            }
        }

        if (state.lastAutoReport.isNotBlank()) {
            item {
                Text(
                    text = "上次：${state.lastAutoReport}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            Text(
                text = "签到任务",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (state.missions.isEmpty()) {
            item {
                Text(
                    text = if (state.loading) "正在读取任务…" else "今天没有可做的签到任务",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(state.missions, key = { it.id }) { mission ->
                MissionRow(
                    mission = mission,
                    busy = state.busyMissionId == mission.id,
                    enabled = state.busyMissionId == null && CheckInTexts.missionEnabled(mission),
                    onClick = { onCompleteMission(mission.id) },
                )
            }
        }

        item {
            Text(
                text = "签到会推进任务计数，所以顺序固定为「先签到，再做任务」；" +
                    "任务结果以服务端回执为准，奖励文案原样展示。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 16.dp),
            )
        }
    }
}

@Composable
private fun StatusCard(state: CheckInUiState, onSign: () -> Unit) {
    val status = state.status
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = status?.continued?.toString() ?: "–",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = " 天连续 · 累计 ${status?.sum ?: 0} 天",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            Text(
                text = CheckInTexts.lastSignLabel(status),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "上次连续 ${status?.lastContinued ?: 0} 天",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            WalletLine(state.wallet)
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (state.signedToday) "今日已签到" else "今天还没签到",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = onSign,
                    enabled = !state.signing && !state.signedToday,
                ) {
                    Text(if (state.signing) "签到中…" else if (state.signedToday) "已签到" else "立即签到")
                }
            }
        }
    }
}

@Composable
private fun WalletLine(wallet: CheckInWallet?) {
    if (wallet == null) return
    Text(
        text = "金币 ${wallet.money} · N币 ${wallet.moneyN}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * 14.2 的按账号开关行（自动签到）。
 *
 * 签到在后台跑：应用启动与每日定时各执行一次（需联网），本页只做状态展示与手动补签；
 * 开关只决定该账号是否进入后台任务的范围。
 */
@Composable
private fun AutoCheckInRow(
    autoCheckIn: Boolean,
    onAutoCheckIn: (Boolean) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "当前账号自动签到", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "应用启动与每日定时在后台自动执行（需联网）；本页只做状态展示与手动补签",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = autoCheckIn, onCheckedChange = onAutoCheckIn)
        }
    }
}

/** 14.2 的按账号开关行（签到后顺手做任务）。 */
@Composable
private fun AutoMissionRow(
    autoMission: Boolean,
    onAutoMission: (Boolean) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "签到后顺手做任务", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "只做「现在能做」的任务，逐个提交并展示服务端奖励回执",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = autoMission, onCheckedChange = onAutoMission)
        }
    }
}

@Composable
private fun MissionRow(
    mission: MissionInfo,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = mission.name.ifBlank { "任务 ${mission.id}" }, style = MaterialTheme.typography.titleSmall)
                if (mission.stat.isNotBlank()) {
                    Text(
                        text = mission.stat.trim(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (mission.info.isNotBlank()) {
                    Text(
                        text = mission.info.trim(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            TextButton(onClick = onClick, enabled = enabled && !busy) {
                Text(if (busy) "提交中…" else CheckInTexts.missionActionLabel(mission))
            }
        }
    }
}

@Composable
private fun Hint(
    title: String,
    detail: String,
    action: Pair<String, () -> Unit>? = null,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = detail,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        action?.let { (label, onClick) -> TextButton(onClick = onClick) { Text(label) } }
    }
}
