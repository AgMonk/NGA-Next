package com.nga.next.ui.notice

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nga.next.ui.components.NgaIcons
import com.nga.webapi.model.NoticeFloorAction
import com.nga.webapi.model.NoticeFloorTarget
import com.nga.webapi.model.NoticeItem
import com.nga.webapi.model.isPrivateMessageEvent
import com.nga.webapi.model.noticeFloorActions
import com.nga.webapi.model.noticeFloorTarget
import com.nga.webapi.model.noticeMessageMid
import com.nga.webapi.model.noticeMessageVisible
import com.nga.webapi.model.noticeTopicVisible
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 提醒条目行（对齐 nga-kot `item_notice.xml`：动作描述 + 时间 + 类型图标/标签）。
 *
 * 链接按钮口径对齐 web-vite `NoticesDrawer.vue`：
 * - 楼层按钮由 [noticeFloorActions] 按类型生成（文案 + 目标 pid），点击走
 *   [onOpenTopicAtPid]（tid+pid，`to=1` 定位）；缺 tid 时回调 [onMissingTopic] 提示；
 * - 「查看主题」：[noticeTopicVisible]（tid>0 且非私信组），点击 [onOpenTopic]；
 * - 「查看私信」：[noticeMessageVisible]（bit=MSG），点击 [onOpenMessage]（mid=field 6，
 *   mid=0 进列表）；
 * - 行点击沿用既有口径：优先私信入口，其次主题入口；无可跳转入口时不可点。
 */
@Composable
fun NoticeRow(
    item: NoticeItem,
    onOpenTopic: (Long) -> Unit,
    onOpenMessage: (Long) -> Unit,
    onOpenTopicAtPid: (Long, Long) -> Unit,
    onMissingTopic: () -> Unit,
    onToggleNotice: (NoticeItem, Boolean) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val floors = noticeFloorActions(item)
    val topicVisible = noticeTopicVisible(item)
    val messageVisible = noticeMessageVisible(item)
    val clickable = topicVisible || messageVisible

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = clickable) {
                if (messageVisible) onOpenMessage(noticeMessageMid(item)) else onOpenTopic(item.tid)
            }
            .padding(vertical = 10.dp, horizontal = 16.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = noticeIcon(item),
            contentDescription = noticeTag(item),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = actionLine(item),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = noticeTag(item),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Text(
                    text = formatTime(item.time),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (item.subject.isNotBlank()) {
                Text(
                    text = item.subject,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (item.reason.isNotBlank()) {
                Text(
                    text = "理由：${item.reason}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (floors.isNotEmpty() || topicVisible || messageVisible) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    floors.forEach { action ->
                        FloorLink(
                            action = action,
                            onClick = {
                                when (val target = noticeFloorTarget(item, action.pid)) {
                                    is NoticeFloorTarget.TopicPid ->
                                        onOpenTopicAtPid(target.tid, target.pid)
                                    NoticeFloorTarget.MissingTopic -> onMissingTopic()
                                    NoticeFloorTarget.None -> Unit
                                }
                            },
                        )
                    }
                    if (topicVisible) {
                        LinkText("查看主题", onClick = { onOpenTopic(item.tid) })
                    }
                    if (messageVisible) {
                        LinkText("查看私信", onClick = { onOpenMessage(noticeMessageMid(item)) })
                    }
                }
            }
        }
        // 9.4 开关入口只对「有关联主题」的条目给出（type 9 IP 变化、type 16 fid 级监视没有）
        if (item.tid > 0 && item.type != 9 && item.type != 16) {
            IconButton(onClick = { menuOpen = true }) { Text("⋯") }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("关闭该主题的回复提醒") },
                    onClick = { menuOpen = false; onToggleNotice(item, true) },
                )
                DropdownMenuItem(
                    text = { Text("开启该主题的回复提醒") },
                    onClick = { menuOpen = false; onToggleNotice(item, false) },
                )
            }
        }
    }
}

@Composable
private fun FloorLink(action: NoticeFloorAction, onClick: () -> Unit) {
    LinkText(action.label, onClick = onClick)
}

@Composable
private fun LinkText(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** 类型 → 图标（只用 NgaIcons 现有矢量，不新增图标资源）。 */
private fun noticeIcon(item: NoticeItem): ImageVector = when {
    item.isPrivateMessageEvent() -> NgaIcons.Mail
    item.type in 1..4 -> NgaIcons.Forum
    item.type in 7..8 -> NgaIcons.Person
    item.type == 17 -> NgaIcons.Star
    else -> NgaIcons.Notifications
}

/** 类型 → 短标签（与基准 item_notice 的 tv_tag 对应）。 */
private fun noticeTag(item: NoticeItem): String = when {
    item.isPrivateMessageEvent() -> "私信"
    item.type in 1..4 -> "回复"
    item.type in 7..8 -> "提及"
    item.type == 17 -> "点赞"
    item.type in 13..14 -> "举报"
    else -> "提醒"
}

/** 「触发者 + 动作」行文案；类型语义对齐官方模板（type 17 按 §9.21.2 呈现为累积 10 赞）。 */
private fun actionLine(item: NoticeItem): String {
    val actor = when {
        item.actorName.isBlank() -> "有人"
        item.actorName == "#SYSTEM#" -> "系统消息"
        else -> item.actorName
    }
    val action = when (item.type) {
        1 -> "回复了你的主题"
        2 -> "回复了你的回复"
        3 -> "评论了你的主题"
        4 -> "评论了你的回复"
        5, 6 -> "触发了关键词监视"
        7, 8 -> "提到了你"
        9 -> "你的帐号记录到新的 IP"
        10 -> "发起了新的私信"
        11 -> "回复了私信"
        12 -> "邀请了新用户加入私信"
        13 -> "举报了你的主题"
        14 -> "举报了你的回复"
        15 -> "送了你道具 / 评价了你"
        16 -> "触发了版面关键词监视"
        17 -> "的主题累积又获得了 10 个赞"
        else -> "发来一条提醒"
    }
    return if (item.type == 17) "$actor 的主题累积又获得了 10 个赞" else "$actor $action"
}

private val TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm")

private fun formatTime(epochSeconds: Long): String {
    if (epochSeconds <= 0) return ""
    return Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).format(TIME_FMT)
}
