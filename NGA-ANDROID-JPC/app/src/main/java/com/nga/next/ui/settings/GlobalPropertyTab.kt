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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nga.next.app.AppContainer
import com.nga.next.data.StorageRepository
import com.nga.next.data.formatBytes
import com.nga.next.mmkv.SettingsStore
import com.nga.next.ui.bbcode.BbCodeEngineSetting
import com.nga.next.ui.theme.NgaThemeOption
import com.nga.next.ui.theme.ThemeState
import com.nga.next.ui.user.AvatarShape
import com.nga.next.ui.user.AvatarStyleState
import com.nga.next.viewmodel.SettingsUiState
import com.nga.next.viewmodel.SettingsViewModel

/**
 * 「全局配置」分页（对齐 nga-kot `GlobalPropertyFragment`）。
 *
 * 分组顺序：先「显示与渲染」的外观/渲染开关（含界面配色），再「缓存」占用与清理，
 * 最后「关于」里的版本升级入口。
 * 按账号的自动签到/任务入口不在本页：存储层（`AutoCheckInStore`）、后台 Worker 与签到页都保留，
 * 只是不给设置入口。本项目还没落地的域名选择 / Bugly 开关不在此列，不凭空造没有读取方的设置项。
 *
 * @param state 缓存占用快照（占用合计、逐项清单、清理中状态、提示文案）
 * @param vm 缓存清理入口（刷新占用 / 清空可清理缓存）
 * @param onOpenRelease 跳版本升级页（[AppReleaseScreen]）；路由注册由主控接线，默认空实现
 */
@Composable
fun GlobalPropertyTab(
    container: AppContainer,
    state: SettingsUiState,
    vm: SettingsViewModel,
    onOpenRelease: () -> Unit = {},
) {
    var confirmClear by remember { mutableStateOf(false) }

    // MMKV 的读写都是普通 `var`，**不是 Compose 状态**：直接 `checked = SettingsStore.xxx` 时
    // 点一下虽然写进了 MMKV，但没有可观察对象变化 → 不重组 → 视觉上永远停在关闭。
    // 三个开关统一改成「本地 state 立即反映 + 同时写 MMKV」，重进设置页时从 MMKV 取初值。
    var showIpLoc by remember { mutableStateOf(SettingsStore.showIpLoc) }
    var showSignature by remember { mutableStateOf(SettingsStore.showSignature) }
    var showPagerDialog by remember { mutableStateOf(SettingsStore.showPagerDialog) }
    var checkReleaseOnStartup by remember { mutableStateOf(SettingsStore.checkReleaseOnStartup) }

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
            description = "正文页逐作者查询省级属地（串行 + 本地库缓存，同一作者 3 小时内不重复查）；改动即时保存，正文页下次进入生效。",
            checked = showIpLoc,
            onCheckedChange = {
                showIpLoc = it
                SettingsStore.showIpLoc = it
            },
        )
        SettingsSwitchRow(
            title = "显示作者签名",
            description = "在楼层正文下方显示作者的签名（BBCode）；改动即时保存，正文页下次进入生效。",
            checked = showSignature,
            onCheckedChange = {
                showSignature = it
                SettingsStore.showSignature = it
            },
        )
        SettingsSwitchRow(
            title = "长按主题列表弹页码选择",
            description = "对齐旧 App 的 GlobalProperty.showPagerDialog：开启时长按列表行弹「跳转页码 / 直达末页」，关闭时长按不再弹窗。",
            checked = showPagerDialog,
            onCheckedChange = {
                showPagerDialog = it
                SettingsStore.showPagerDialog = it
            },
        )
        // 头像形状直接读可观察状态 [AvatarStyleState]（不用 remember 快照，口径同 ThemeCard）：
        // 勾选 = 方形原图，未勾选 = 圆形裁切；点按即 select 写 MMKV，全局头像一起跟随。
        SettingsSwitchRow(
            title = "头像显示为方形原图",
            description = "默认圆形裁切（照旧 App）；开启后所有页面头像按方形原图展示，不再做圆形裁切；改动即时保存，全局统一跟随。",
            checked = AvatarStyleState.current == AvatarShape.SQUARE,
            onCheckedChange = { square ->
                AvatarStyleState.select(if (square) AvatarShape.SQUARE else AvatarShape.CIRCLE)
            },
        )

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

        SettingsSectionHeader("关于")
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "版本升级", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "检查 GitHub Release 新版本；本应用不自动下载安装，更新包交给系统浏览器 / 下载器打开。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onOpenRelease) { Text("打开") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            // B1.9 启动检查开关：关掉后冷启动不发那一次 `releases/latest` 请求
            // （与「版本升级」页里的手动「重新检查」互不影响）。
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "启动时检查新版本", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "冷启动后最多每 24 小时查一次 GitHub Release；失败静默，不下载、不安装。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = checkReleaseOnStartup,
                    onCheckedChange = {
                        checkReleaseOnStartup = it
                        SettingsStore.checkReleaseOnStartup = it
                    },
                )
            }
        }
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
