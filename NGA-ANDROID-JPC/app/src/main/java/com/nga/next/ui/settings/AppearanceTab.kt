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
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.nga.next.data.AnalyticsDataManager
import com.nga.next.mmkv.SettingsStore
import com.nga.next.ui.bbcode.BbCodeEngineSetting
import com.nga.next.ui.theme.NgaThemeOption
import com.nga.next.ui.theme.ThemeState
import com.nga.next.ui.user.AvatarShape
import com.nga.next.ui.user.AvatarStyleState

/**
 * 「界面」分页：配色（官方四套 + 动态配色）、跟随系统深色、头像形状、签名，以及「显示与渲染」分组
 * （IP 属地开关 + 正文渲染引擎）。
 *
 * 分组口径对齐 web-vite `SettingsView` 的「界面」标签；交互行为与请求开关见 [BehaviorTab]。
 */
@Composable
fun AppearanceTab(analyticsManager: AnalyticsDataManager? = null) {
    var showSignature by remember { mutableStateOf(SettingsStore.showSignature) }
    var showIpLoc by remember { mutableStateOf(SettingsStore.showIpLoc) }
    var markdownCompat by remember { mutableStateOf(SettingsStore.markdownCompat) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ThemeCard()
        SettingsSwitchRow(
            title = "头像显示为方形原图",
            description = "默认圆形裁切（照旧 App）；开启后所有页面头像按方形原图展示，不再做圆形裁切；改动即时保存，全局统一跟随。",
            checked = AvatarStyleState.current == AvatarShape.SQUARE,
            onCheckedChange = { square ->
                AvatarStyleState.select(if (square) AvatarShape.SQUARE else AvatarShape.CIRCLE)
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

        SettingsSectionHeader(SettingsGrouping.GROUP_APPEARANCE_RENDER)
        SettingsSwitchRow(
            title = SettingsGrouping.OPTION_SHOW_IP_LOC,
            description = "正文页逐作者查询省级属地（串行 + 本地库缓存，同一作者 3 小时内不重复查）；改动即时保存，正文页下次进入生效。",
            checked = showIpLoc,
            onCheckedChange = {
                showIpLoc = it
                SettingsStore.showIpLoc = it
            },
        )
        EngineCard()
        SettingsSwitchRow(
            title = "Markdown 兼容解析",
            description = "仅少数版块使用 Markdown 形态正文（服务端 opt & 65536）；开启后正文按官方 bbscodeMd 规则把 Markdown 转为 BBCode 再解析。改动即时保存，正文页下次进入生效。",
            checked = markdownCompat,
            onCheckedChange = {
                markdownCompat = it
                SettingsStore.markdownCompat = it
            },
        )

        // A24 分析数据管理：开关 IP 轨迹记录 / 占用展示 / 清空分析数据。
        analyticsManager?.let { manager ->
            AnalyticsDataSection(manager = manager)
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
            Text(text = SettingsGrouping.OPTION_RENDER_ENGINE, style = MaterialTheme.typography.titleSmall)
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
 * 界面配色选择（官方四套 + 动态配色）。
 *
 * 写 MMKV（[ThemeState.select]）并更新可观察状态；选中后整棵 UI 即时重组换色，不需要重启 Activity。
 * 当前选中项直接读 [ThemeState.current]，重组即生效，不用 remember 快照。
 *
 * 「跟随系统深色模式」只对官方浅色三档生效：暗黑档恒深色，动态配色本身跟随系统。
 */
@Composable
private fun ThemeCard() {
    val current = ThemeState.current
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(text = "界面配色", style = MaterialTheme.typography.titleSmall)
            Text(
                text = "NGA 官方四套色板 + 系统动态配色；选中即时生效，全局（含正文/列表）统一换色",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            NgaThemeOption.entries.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = option == current) { ThemeState.select(option) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 小色块预览：官方档用该套 bg0 作底、border0 作中心内点；
                    // 动态配色没有固定色板，用当前主题主色做占位预览。
                    val swatchBg = if (option.dynamic) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        option.palette.bg0
                    }
                    val swatchDot = if (option.dynamic) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        option.palette.border0
                    }
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(swatchBg),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .align(Alignment.Center)
                                .clip(RoundedCornerShape(3.dp))
                                .background(swatchDot),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = option.label, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = if (option.dynamic) {
                                "系统 · Android 12+ Material You"
                            } else {
                                "官方·${option.official} / ${option.cssFile}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    RadioButton(selected = option == current, onClick = {
                        ThemeState.select(option)
                    })
                }
            }
            FollowSystemDarkRow(enabled = !current.dynamic)
        }
    }
}

/**
 * 「跟随系统深色模式」开关行；选中动态配色时禁用（动态方案本就跟随系统深浅）。
 */
@Composable
private fun FollowSystemDarkRow(enabled: Boolean) {
    var follow by remember { mutableStateOf(ThemeState.followSystemDark) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = "跟随系统深色模式", style = MaterialTheme.typography.titleSmall)
            Text(
                text = if (enabled) {
                    "开启后官方浅色配色在系统深色模式下按深色方案渲染；暗黑档与动态配色不受影响。"
                } else {
                    "动态配色本身跟随系统深浅，无需单独开关。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = follow,
            enabled = enabled,
            onCheckedChange = {
                follow = it
                ThemeState.updateFollowSystemDark(it)
            },
        )
    }
}
