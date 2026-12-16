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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 「增强」分页（对齐 nga-kot `EnhancementsConfigFragment`）。
 *
 * 旧 App 这里是三个配置入口：回复历史 / 额外屏蔽 / 表情包。
 *  - 回复历史：仍属 B1.6 大项目，本端只保留槽位并标「暂未开放（规划中）」，不实现观察用户 /
 *    观察主题与后台扫描、监控任务；
 *  - 额外屏蔽（B2.7）：已落地本地规则管理页，入口走 [onOpenBlockList] 进 `Screen.BlockList`；
 *  - 表情包（B7.5）：入口走 [onOpenEmojiConfig] 进独立管理页，页内按分组预览表情、
 *    勾选启用 / 关闭分组（本地落盘，不写服务端）。
 *
 * 远端静态资源（官方 BBCode 脚本 / UI 资源）与第三方表情开关已移除：不再拉官方 bbcode 脚本，
 * 第三方表情保持停用，表情仓库直接返回空表，纯走内置 / 空态。
 */
@Composable
fun EnhancementsTab(
    /** 打开屏蔽列表管理页（B2.7 / B3.5）；未接路由时给空 lambda。 */
    onOpenBlockList: () -> Unit = {},
    /** 打开独立表情包管理页（B7.5）；未接路由时给空 lambda。 */
    onOpenEmojiConfig: () -> Unit = {},
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DisabledEntryRow(
            title = "回复历史",
            description = "记录「看到过」的回复内容以供查询，可根据用户或主题记录，并可配置后台任务自动扫描或监控。",
            status = "暂未开放（规划中）",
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
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "表情包", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "管理在发帖界面显示的表情包，并可预览表情包内容。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onOpenEmojiConfig) { Text("管理") }
            }
        }
    }
}

/**
 * 一条「暂未开放」的增强页入口：标题 + 说明 + 右侧禁用的「配置」按钮与占位状态。
 *
 * 对应能力（如回复历史，B1.6）尚未落地，入口槽位保留以对齐 nga-kot 功能清单；
 * 按钮禁用、不做跳转，状态文案明确告知用户规划中，不再外露开发者 TODO 备注。
 */
@Composable
private fun DisabledEntryRow(
    title: String,
    description: String,
    status: String,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = title, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = {}, enabled = false) { Text("配置") }
            }
        }
    }
}
