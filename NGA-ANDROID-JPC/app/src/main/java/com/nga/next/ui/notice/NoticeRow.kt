package com.nga.next.ui.notice

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nga.next.data.noticeUpvoteText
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
 * 本地未读提示（§9.21.1：服务端拉取即已读，未读由客户端本地已读表判定）：
 * - [unread] 为 true 时左侧画红色竖条、动作行加粗并显示「未读」角标；
 * - **点击已读**：整行任意位置可点，点击行为对下方一排跳转按钮中的第一个保持一致；
 *   没有跳转按钮时仅回调 [onMarkRead] 标记已读。未读条目的动作行还单独提供「标为已读」入口（只标已读不跳转）。
 *   楼层按钮 / 查看主题 / 查看私信同样标已读；缺 tid 的楼层按钮只提示不标已读（与 web-vite 同口径）。
 *
 * 链接按钮口径对齐 web-vite `NoticesDrawer.vue`：
 * - 楼层按钮由 [noticeFloorActions] 按类型生成（文案 + 目标 pid），点击走
 *   [onOpenTopicAtPid]（tid+pid，`to=1` 定位）；缺 tid 时回调 [onMissingTopic] 提示；
 * - 「查看主题」：[noticeTopicVisible]（tid>0 且非私信组），点击 [onOpenTopic]；
 * - 「查看私信」：[noticeMessageVisible]（bit=MSG），点击 [onOpenMessage]（mid=field 6，
 *   含 `#SYSTEM#` 系统私信，实测字段 6 即系统会话 id）；
 * - 行点击：按顺序执行第一个跳转按钮（楼层按钮 → 查看主题 → 查看私信）；没有跳转按钮时仅标为已读。
 *
 * 9.4 的行内「更多 → 关闭/开启该主题回复提醒」入口已按用户要求取消，本行不再有更多按钮。
 */
@Composable
fun NoticeRow(
    item: NoticeItem,
    unread: Boolean,
    onMarkRead: (NoticeItem) -> Unit,
    onOpenTopic: (Long) -> Unit,
    onOpenMessage: (Long) -> Unit,
    onOpenTopicAtPid: (Long, Long) -> Unit,
    onMissingTopic: () -> Unit,
) {
    val floors = noticeFloorActions(item)
    val topicVisible = noticeTopicVisible(item)
    val messageVisible = noticeMessageVisible(item)
    val unreadColor = MaterialTheme.colorScheme.error
    val openFloor: (NoticeFloorAction) -> Unit = { action ->
        when (val target = noticeFloorTarget(item, action.pid)) {
            is NoticeFloorTarget.TopicPid -> {
                onMarkRead(item)
                onOpenTopicAtPid(target.tid, target.pid)
            }
            NoticeFloorTarget.MissingTopic -> onMissingTopic()
            NoticeFloorTarget.None -> Unit
        }
    }
    val openTopic: () -> Unit = {
        onMarkRead(item)
        onOpenTopic(item.tid)
    }
    val openMessage: () -> Unit = {
        onMarkRead(item)
        onOpenMessage(noticeMessageMid(item))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                if (unread) {
                    drawRect(
                        color = unreadColor,
                        topLeft = Offset.Zero,
                        size = Size(3.dp.toPx(), size.height),
                    )
                }
            }
            .clickable {
                when (val jump = noticePrimaryJump(item)) {
                    is NoticePrimaryJump.Floor -> openFloor(jump.action)
                    NoticePrimaryJump.Topic -> openTopic()
                    NoticePrimaryJump.Message -> openMessage()
                    NoticePrimaryJump.None -> onMarkRead(item)
                }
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
                    fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.weight(1f),
                )
                if (unread) {
                    Text(
                        text = "未读",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onError,
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .background(unreadColor, RoundedCornerShape(3.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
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
            // type 17 的标题已包含在动作文案中，不再重复展示 subject 行。
            if (item.type != 17 && item.subject.isNotBlank()) {
                Text(
                    text = item.subject,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
            }
            if (item.reason.isNotBlank()) {
                Text(
                    text = "理由：${item.reason}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (unread || floors.isNotEmpty() || topicVisible || messageVisible) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (unread) {
                        LinkText("标为已读", onClick = { onMarkRead(item) })
                    }
                    floors.forEach { action ->
                        FloorLink(action = action, onClick = { openFloor(action) })
                    }
                    if (topicVisible) {
                        LinkText("查看主题", onClick = openTopic)
                    }
                    if (messageVisible) {
                        LinkText("查看私信", onClick = openMessage)
                    }
                }
            }
        }
    }
}

/** 行点击要执行的第一个跳转入口，顺序与下方按钮展示顺序一致。 */
internal sealed interface NoticePrimaryJump {
    data class Floor(val action: NoticeFloorAction) : NoticePrimaryJump
    data object Topic : NoticePrimaryJump
    data object Message : NoticePrimaryJump
    data object None : NoticePrimaryJump
}

/** 取下方一排跳转按钮中的第一个（楼层 → 查看主题 → 查看私信）；没有跳转入口返回 [NoticePrimaryJump.None]。 */
internal fun noticePrimaryJump(item: NoticeItem): NoticePrimaryJump {
    noticeFloorActions(item).firstOrNull()?.let { return NoticePrimaryJump.Floor(it) }
    return when {
        noticeTopicVisible(item) -> NoticePrimaryJump.Topic
        noticeMessageVisible(item) -> NoticePrimaryJump.Message
        else -> NoticePrimaryJump.None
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
internal fun actionLine(item: NoticeItem): String {
    // type 17 是系统点赞提醒，文案直接包含主题标题，不再拼接触发者。
    if (item.type == 17) return noticeUpvoteText(item.subject)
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
        else -> "发来一条提醒"
    }
    return "$actor $action"
}

private val TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm")

private fun formatTime(epochSeconds: Long): String {
    if (epochSeconds <= 0) return ""
    return Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).format(TIME_FMT)
}