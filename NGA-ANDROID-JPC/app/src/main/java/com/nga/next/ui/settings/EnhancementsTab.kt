package com.nga.next.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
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
import androidx.compose.ui.unit.dp
import com.nga.next.mmkv.RemoteAssetsPrefs

/**
 * 「增强功能」分页（对齐 nga-kot `EnhancementsConfigFragment`）。
 *
 * 旧 App 这里是三个配置入口：回复历史 / 额外屏蔽 / 表情包。回复历史与表情包对应配置页
 * 还没落地，按既有约定保留入口并标「待接入」；额外屏蔽（B2.7）已落地本地规则管理页，
 * 入口走 [onOpenBlockList] 进 `Screen.BlockList`。
 *
 * 远端静态资源 / 第三方表情两个开关落 [RemoteAssetsPrefs]（独立 MMKV 条目，不动 `SettingsStore`）：
 * 关掉后表情仓库返回空表、壳资源不发远端请求，纯走内置 / 空态。
 */
@Composable
fun EnhancementsTab(
    /** 打开屏蔽列表管理页（B2.7 / B3.5）；未接路由时给空 lambda。 */
    onOpenBlockList: () -> Unit = {},
) {
    var remoteEnabled by remember { mutableStateOf(RemoteAssetsPrefs.remoteAssetsEnabled) }
    var emoteEnabled by remember { mutableStateOf(RemoteAssetsPrefs.thirdPartyEmoteEnabled) }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsSwitchRow(
            title = "远端静态资源",
            description = "从官方服务器拉取 BBCode 核心脚本与 UI 资源并本地缓存；拉取失败自动回退内置版本，不影响阅读。",
            checked = remoteEnabled,
            onCheckedChange = {
                remoteEnabled = it
                RemoteAssetsPrefs.remoteAssetsEnabled = it
            },
        )
        SettingsSwitchRow(
            title = "第三方表情",
            description = "在发帖表情面板展示 gitee 第三方表情包；离线或加载失败时只保留官方表情。",
            checked = emoteEnabled,
            onCheckedChange = {
                emoteEnabled = it
                RemoteAssetsPrefs.thirdPartyEmoteEnabled = it
            },
        )
        PendingEntryRow(
            title = "回复历史",
            description = "记录「看到过」的回复内容以供查询，可根据用户或主题记录，并可配置后台任务自动扫描或监控。",
            todo = "TODO: 对齐 nga-kot `ReplyHistoryConfigActivity`，落地观察用户 / 观察主题与后台扫描、监控任务。",
        )
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "额外屏蔽", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "在官方功能以外按主题、版面 / 子版块或关键词本地屏蔽；规则只保存在本机，不写服务端。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onOpenBlockList) { Text("管理") }
            }
        }
        PendingEntryRow(
            title = "表情包",
            description = "管理在发帖界面显示的表情包，并可预览表情包内容。",
            todo = "TODO: 对齐 nga-kot `EmojiConfigActivity`，落地表情包勾选与长按预览。",
        )
    }
}
