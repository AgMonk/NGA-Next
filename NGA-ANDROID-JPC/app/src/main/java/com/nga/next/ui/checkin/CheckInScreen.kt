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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.viewmodel.CheckInUiState
import com.nga.next.viewmodel.CheckInViewModel
import com.nga.webapi.model.CheckInWallet
import com.nga.webapi.model.MissionInfo

/**
 * 签到与任务（2.3 / 14.1 / 14.2 同页）。
 *
 * 页面结构对齐 web-vite 的 `CheckInView.vue`：状态卡（连续 / 累计 / 上次签到 / 金币 / N币）+
 * 每日文案 + 任务区；额外的两块是 App 侧语义：
 * - 「自动签到 / 自动任务」是**按账号**的开关，打开本页时对所有开启的账号各跑一次（14.2）；
 * - 每次写操作后都重载，任务列表跟着服务端走（签到会推进任务计数）。
 *
 * 入口挂在账号页（[com.nga.next.ui.account.AccountScreen]），不动共享的首页路由表。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckInScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val vm: CheckInViewModel = viewModel(key = "checkin") {
        CheckInViewModel(
            repo = container.checkInRepository,
            selfUid = { container.accountRepository.cachedUid },
            autoStore = container.autoCheckInStore,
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
            AutoCard(
                autoCheckIn = state.autoCheckIn,
                autoMission = state.autoMission,
                onAutoCheckIn = onAutoCheckIn,
                onAutoMission = onAutoMission,
            )
        }

        if (state.autoResults.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    state.autoResults.forEach { r ->
                        Text(
                            text = buildString {
                                append("UID ${r.uid}：")
                                if (r.failed) {
                                    append(r.message)
                                } else {
                                    append(if (r.signed) "已签到" else "今天已签")
                                    if (r.missionsDone > 0) append("，完成 ${r.missionsDone} 个任务")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (r.failed) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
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
 * 14.2 的按账号开关。
 *
 * 文案刻意写清「打开本页时执行」：它不是后台定时任务（自动签到 Worker 是另一项 A19），
 * 用户不开页面就不会跑，避免误以为后台已经替自己签了。
 */
@Composable
private fun AutoCard(
    autoCheckIn: Boolean,
    autoMission: Boolean,
    onAutoCheckIn: (Boolean) -> Unit,
    onAutoMission: (Boolean) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "当前账号自动签到", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "打开本页时对已开启的账号各执行一次（先查已签，跳过不重复提交）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = autoCheckIn, onCheckedChange = onAutoCheckIn)
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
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
