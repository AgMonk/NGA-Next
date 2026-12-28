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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 「增强」分页（对齐 nga-kot `EnhancementsConfigFragment`）。
 *
 * 旧 App 这里是三个配置入口：回复历史 / 额外屏蔽 / 表情包；本端在原有入口基础上补全：
 *  - 回复历史（A09 / B1.6）：入口可用，跳 [onOpenReplyHistory]；页内含记录查询、任务 / 主题 / 用户
 *    三维观察与日志；
 *  - 额外屏蔽（A04，对齐旧 App `MoreBanConfigActivity`）：用户 + 关键字屏蔽（兼容「NGA优化摸鱼体验」
 *    脚本 JSON 导入导出）走 [onOpenExtraBlock]；
 *  - 更多屏蔽（B2.7 / B3.5）：按主题 / 版面（含合集）/ 关键词设置隐藏 / 折叠 / 提示条三态规则，
 *    走 [onOpenBlockList]；规则只保存在本机；
 *  - 举报记录（A10 / B1.7）：本地留存与查询入口走 [onOpenReportHistory]；
 *  - 表情包（B7.5）：入口走 [onOpenEmojiConfig]；
 *  - 原「发帖与后台」开关已移除：智能发帖优化移至「行为」tab，其余开关下线。
 */
@Composable
fun EnhancementsTab(
    /** 打开独立表情包管理页（B7.5）；未接路由时给空 lambda。 */
    onOpenEmojiConfig: () -> Unit = {},
    /** 打开额外屏蔽名单页（A04：用户 + 关键字）；未接路由时给空 lambda。 */
    onOpenExtraBlock: () -> Unit = {},
    /** 打开更多屏蔽管理页（B2.7 / B3.5：主题 / 版面 / 关键词 × 隐藏 / 折叠 / 提示条）；未接路由时给空 lambda。 */
    onOpenBlockList: () -> Unit = {},
    /** 打开回复历史页（A09 / B1.6）；未接路由时给空 lambda。 */
    onOpenReplyHistory: () -> Unit = {},
    /** 打开举报记录页（A10 / B1.7）；未接路由时给空 lambda。 */
    onOpenReportHistory: () -> Unit = {},
    /** A20 匿名识破：打开历史结论/续跑页（tid=0 纯历史）。 */
    onOpenAnonymousReveal: () -> Unit = {},
    /** A21 画像分析：打开独立分析页。 */
    onOpenProfileAnalysis: () -> Unit = {},
) {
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
            description = "按用户（可带备注）与关键字屏蔽，兼容「NGA优化摸鱼体验」脚本 JSON（Base64）导入导出；规则只保存在本机。",
            actionLabel = "管理",
            onAction = onOpenExtraBlock,
        )
        EntryCard(
            title = "更多屏蔽（主题 / 版面 / 关键词）",
            description = "按主题、版面（含合集）、标题关键词设置三种方式：完全隐藏、折叠灰显、只显示提示条；规则只保存在本机。",
            actionLabel = "管理",
            onAction = onOpenBlockList,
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