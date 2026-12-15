package com.nga.next.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nga.next.app.AppContainer
import com.nga.next.data.StorageRepository
import com.nga.next.data.UnameDecoder
import com.nga.next.data.formatBytes
import com.nga.next.mmkv.SettingsStore
import com.nga.next.ui.bbcode.BbCodeEngineSetting
import com.nga.next.ui.theme.NgaThemeOption
import com.nga.next.ui.theme.ThemeState
import com.nga.next.viewmodel.SettingsUiState
import com.nga.next.viewmodel.SettingsViewModel
import com.nga.next.worker.AutoCheckInWorker

/**
 * 「全局配置」分页（对齐 nga-kot `GlobalPropertyFragment`）。
 *
 * 分组顺序参照旧 App：先「显示与渲染」的外观/渲染开关（含界面配色），再「自动签到与任务」的按账号行为，
 * 最后「缓存」占用与清理。本项目还没落地的域名选择 / Bugly 开关不在此列，
 * 不凭空造没有读取方的设置项。
 *
 * @param state 缓存占用快照（占用合计、逐项清单、清理中状态、提示文案）
 * @param vm 缓存清理入口（刷新占用 / 清空可清理缓存）
 */
@Composable
fun GlobalPropertyTab(
    container: AppContainer,
    state: SettingsUiState,
    vm: SettingsViewModel,
) {
    var confirmClear by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsSectionHeader("显示与渲染")
        EngineCard()
        ThemeCard()
        SettingsSwitchRow(
            title = "显示作者 IP 属地",
            description = "正文页逐作者查询省级属地（串行 + 内存缓存，同一作者只查一次）；改动即时保存，正文页下次进入生效。",
            checked = SettingsStore.showIpLoc,
            onCheckedChange = { SettingsStore.showIpLoc = it },
        )
        SettingsSwitchRow(
            title = "显示作者签名",
            description = "在楼层正文下方显示作者的签名（BBCode）；改动即时保存，正文页下次进入生效。",
            checked = SettingsStore.showSignature,
            onCheckedChange = { SettingsStore.showSignature = it },
        )

        SettingsSectionHeader("自动签到与任务")
        AutoCheckInSection(container)

        SettingsSectionHeader("缓存")
        CacheUsageCard(state)
        state.stores.forEach { row -> StoreRowCard(row) }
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
}

/**
 * 按账号的「自动签到 / 顺手做任务」开关（14.2）。
 *
 * 为什么不做成一个全局开关：自动行为是按账号记的（[SettingsStore.autoCheckInUids] /
 * [SettingsStore.autoMissionUids] 存逗号分隔的 uid 串），多账号要各自勾选；
 * 取值/落盘走 [AppContainer.autoCheckInStore]，与签到页同一套存储，避免两处各写一份解析逻辑。
 */
@Composable
private fun AutoCheckInSection(container: AppContainer) {
    val store = container.autoCheckInStore
    val context = LocalContext.current
    // `accounts` 是普通 Flow（非 StateFlow），生命周期收集必须给初始值。
    val accounts by container.accountRepository.accounts.collectAsStateWithLifecycle(initialValue = emptyList())

    if (accounts.isEmpty()) {
        Text(
            text = "未登录账号；登录后可在这里按账号配置自动签到与任务。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    // store 是同步读 MMKV、不暴露状态流；切换后手动刷新本地集合快照来触发重组。
    var checkInUids by remember(store) { mutableStateOf(store.autoCheckInUids()) }
    var missionUids by remember(store) { mutableStateOf(store.autoMissionUids()) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        accounts.forEach { account ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = UnameDecoder.decode(account.uname).ifBlank { "UID ${account.uid}" },
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = "UID ${account.uid}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    SettingsSwitchRow(
                        title = "自动签到",
                        description = "启动应用与每日定时在后台执行（需联网），不必打开签到页；已签的账号只做状态查询。",
                        checked = account.uid in checkInUids,
                        onCheckedChange = { on ->
                            store.setAutoCheckIn(account.uid, on)
                            checkInUids = store.autoCheckInUids()
                            // 打开即补一次后台任务：不等下一次启动或 24h 周期
                            if (on) AutoCheckInWorker.enqueueOnStart(context)
                        },
                    )
                    SettingsSwitchRow(
                        title = "签到后顺手做任务",
                        description = "签到后只做「现在能做」的任务，逐个提交并展示服务端奖励回执。",
                        checked = account.uid in missionUids,
                        onCheckedChange = { on ->
                            store.setAutoMission(account.uid, on)
                            missionUids = store.autoMissionUids()
                        },
                    )
                }
            }
        }
        Text(
            text = "自动签到由后台 Worker 执行：应用启动补一次 + 每 24 小时兜底一次（需联网）。" +
                "签到页只做状态展示与手动补签。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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

/**
 * 界面配色选择（NGA 官方四套色板）。
 *
 * 写 MMKV（[ThemeState.select]）并更新可观察状态；选中后整棵 UI 即时重组换色，不需要重启 Activity。
 * 当前选中项直接读 [ThemeState.current]，重组即生效，不用 remember 快照。
 */
@Composable
private fun ThemeCard() {
    val current = ThemeState.current
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(text = "界面配色", style = MaterialTheme.typography.titleSmall)
            Text(
                text = "NGA 官方四套色板；选中即时生效，全局（含正文/列表）统一换色",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            NgaThemeOption.entries.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = option == current) {
                            ThemeState.select(option)
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 小色块预览：该套 bg0 作底，border0 作中心内点。
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(option.palette.bg0),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .align(Alignment.Center)
                                .clip(RoundedCornerShape(3.dp))
                                .background(option.palette.border0),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = option.label, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "官方·${option.official} / ${option.cssFile}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    RadioButton(selected = option == current, onClick = {
                        ThemeState.select(option)
                    })
                }
            }
        }
    }
}
