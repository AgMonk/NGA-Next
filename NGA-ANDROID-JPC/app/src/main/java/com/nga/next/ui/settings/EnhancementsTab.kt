package com.nga.next.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 「增强功能」分页（对齐 nga-kot `EnhancementsConfigFragment`）。
 *
 * 旧 App 这里是三个配置入口：回复历史 / 额外屏蔽 / 表情包。本项目对应配置页都还没落地，
 * 按既有约定保留入口并标「待接入」，不写没有读取方的本地开关；条目名称与说明逐条对齐旧 App，
 * 方便后续照清单补齐。
 */
@Composable
fun EnhancementsTab() {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PendingEntryRow(
            title = "回复历史",
            description = "记录「看到过」的回复内容以供查询，可根据用户或主题记录，并可配置后台任务自动扫描或监控。",
            todo = "TODO: 对齐 nga-kot `ReplyHistoryConfigActivity`，落地观察用户 / 观察主题与后台扫描、监控任务。",
        )
        PendingEntryRow(
            title = "额外屏蔽",
            description = "在官方功能以外提供更多的黑名单或屏蔽关键字，建议优先使用官方拉黑功能；可与《NGA优化摸鱼体验》脚本数据互通。",
            todo = "TODO: 对齐 nga-kot `MoreBanConfigActivity`，落地按 UID 屏蔽与关键字屏蔽。",
        )
        PendingEntryRow(
            title = "表情包",
            description = "管理在发帖界面显示的表情包，并可预览表情包内容。",
            todo = "TODO: 对齐 nga-kot `EmojiConfigActivity`，落地表情包勾选与长按预览。",
        )
    }
}
