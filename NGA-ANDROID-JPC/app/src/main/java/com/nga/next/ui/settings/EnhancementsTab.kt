package com.nga.next.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.nga.next.mmkv.SettingsStore

/**
 * 「增强」分页（对齐 nga-kot `EnhancementsConfigFragment`）。
 *
 * 旧 App 这里是三个配置入口：回复历史 / 额外屏蔽 / 表情包；本端在原有入口基础上补全：
 *  - 回复历史（A09 / B1.6）：入口可用，跳 [onOpenReplyHistory]；页内含记录查询、任务 / 主题 / 用户
 *    三维观察与日志；这里提供「自动扫描监控」开关（默认关，≥30min、≤5 对象、末 2 页）；
 *  - 额外屏蔽（B2.7）：主题 / 版面 / 关键词屏蔽走 [onOpenBlockList]；
 *  - 额外屏蔽名单（A04）：用户 + 关键字屏蔽（兼容「NGA优化摸鱼体验」脚本 JSON 导入）走 [onOpenExtraBlock]；
 *  - 举报记录（A10 / B1.7）：本地留存与查询入口走 [onOpenReportHistory]；
 *  - 表情包（B7.5）：入口走 [onOpenEmojiConfig]；
 *  - 智能发帖优化（A06）：开关（默认关，250 字折叠 / 引用折叠 / 模板改写）；
 *  - WiFi 预加载表情图（A08）：开关（默认关，仅不计费网络下后台预载）。
 */
@Composable
fun EnhancementsTab(
    /** 打开屏蔽列表管理页（B2.7 / B3.5）；未接路由时给空 lambda。 */
    onOpenBlockList: () -> Unit = {},
    /** 打开独立表情包管理页（B7.5）；未接路由时给空 lambda。 */
    onOpenEmojiConfig: () -> Unit = {},
    /** 打开额外屏蔽名单页（A04：用户 + 关键字）；未接路由时给空 lambda。 */
    onOpenExtraBlock: () -> Unit = {},
    /** 打开回复历史页（A09 / B1.6）；未接路由时给空 lambda。 */
    onOpenReplyHistory: () -> Unit = {},
    /** 打开举报记录页（A10 / B1.7）；未接路由时给空 lambda。 */
    onOpenReportHistory: () -> Unit = {},
    /** A20 匿名识破：打开历史结论/续跑页（tid=0 纯历史）。 */
    onOpenAnonymousReveal: () -> Unit = {},
    /** A21 画像分析：打开独立分析页。 */
    onOpenProfileAnalysis: () -> Unit = {},
) {
    var smartPost by remember { mutableStateOf(SettingsStore.smartPostOptimize) }
    var emojiPreload by remember { mutableStateOf(SettingsStore.emojiPreloadWifi) }
    var replyHistoryAutoScan by remember { mutableStateOf(SettingsStore.replyHistoryAutoScan) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EntryCard(
            title = "回复历史",
            description = "记录「看到过」的回复内容以供查询，可按任务 / 主题 / 用户三维观察；后台自动扫描监控默认关闭，最多 5 个对象、间隔 ≥30 分钟、监控仅扫最后 2 页。",
            actionLabel = "管理",
            onAction = onOpenReplyHistory,
        )
        EntryCard(
            title = "额外屏蔽",
            description = "在官方功能以外按主题、版面 / 子版块或关键词本地屏蔽；规则只保存在本机，不写服务端。",
            actionLabel = "管理",
            onAction = onOpenBlockList,
        )
        EntryCard(
            title = "额外屏蔽名单（用户 / 关键字）",
            description = "按用户（可带备注）与关键字屏蔽回复，兼容「NGA优化摸鱼体验」脚本 JSON（Base64）导入导出；规则只保存在本机。",
            actionLabel = "管理",
            onAction = onOpenExtraBlock,
        )
        EntryCard(
            title = "举报记录",
            description = "本地留存提交过的举报，可查询与清理；服务端未提供举报历史查询接口。",
            actionLabel = "查看",
            onAction = onOpenReportHistory,
        )
        EntryCard(
            title = "表情包",
            description = "管理在发帖界面显示的表情包，并可预览表情包内容。",
            actionLabel = "管理",
            onAction = onOpenEmojiConfig,
        )
        EntryCard(
            title = "匿名识破（实验）",
            description = "按 web-vite 同口径比对主题内实名与匿名楼层；长任务 2 秒/请求、可中止、结论写入本地 reveal_result 可续跑。",
            actionLabel = "记录",
            onAction = onOpenAnonymousReveal,
        )
        EntryCard(
            title = "用户画像分析（实验）",
            description = "按主题/回复抓取指定用户发言并生成版面分布报告，支持暂停续跑与 BBCode / HTML / PNG 导出；结果仅保存在本机。",
            actionLabel = "打开",
            onAction = onOpenProfileAnalysis,
        )

        SettingsSectionHeader("发帖与后台")
        SettingsSwitchRow(
            title = "智能发帖优化",
            description = "开启后：引用内容超 250 字自动折叠、回复模板改写、发帖正文超 250 字自动加引用框；默认关闭。",
            checked = smartPost,
            onCheckedChange = {
                smartPost = it
                SettingsStore.smartPostOptimize = it
            },
        )
        SettingsSwitchRow(
            title = "WiFi 下预加载表情图",
            description = "仅在 WiFi / 不计费网络下后台预加载官方表情图到图片磁盘缓存；默认关闭。",
            checked = emojiPreload,
            onCheckedChange = {
                emojiPreload = it
                SettingsStore.emojiPreloadWifi = it
            },
        )
        SettingsSwitchRow(
            title = "回复历史自动扫描监控",
            description = "后台定期扫描观察中的任务 / 主题 / 用户（≥30 分钟一次、最多 5 个对象、监控仅扫最后 2 页）；默认关闭。",
            checked = replyHistoryAutoScan,
            onCheckedChange = {
                replyHistoryAutoScan = it
                SettingsStore.replyHistoryAutoScan = it
            },
        )
    }
}

/** 一条增强功能入口卡片：标题 + 说明 + 右侧可用按钮。 */
@Composable
private fun EntryCard(
    title: String,
    description: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}