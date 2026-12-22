package com.nga.next.ui.block

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nga.next.data.ExtraBlockConfig
import com.nga.next.data.ExtraBlockUser
import com.nga.next.data.ReplyBlockDecision
import com.nga.next.data.userOf

/**
 * 被屏蔽回复命中「带备注的用户屏蔽」时，按作者 uid 定位命中的屏蔽用户；
 * 匿名 / uid <= 0 不命中。
 */
fun blockedReplyUser(config: ExtraBlockConfig, authorId: Long): ExtraBlockUser? =
    config.userOf(authorId)

/**
 * 屏蔽提示文案：有备注时带上备注原文（`已屏蔽该用户（备注：xxx）`）；无备注给 `已屏蔽该用户`。
 */
fun blockedUserNoticeText(user: ExtraBlockUser): String {
    val remark = user.remark?.trim()?.ifBlank { null }
    return if (remark != null) {
        "已屏蔽该用户（备注：$remark）"
    } else {
        "已屏蔽该用户"
    }
}

/** 占位的左侧竖条色（对齐 [com.nga.next.ui.floor.HiddenFloor] 警示色 `#b88230`）。 */
private val NoticeAccent = Color(0xFFB88230)

/**
 * 被屏蔽回复占位提示行（A05，旧调用形态）：按命中用户展示「已屏蔽该用户」+ 备注。
 * 三套数据统一后由 [BlockedReplyNotice] 的 [ReplyBlockDecision] 重载接管；保留此重载兼容既有调用。
 */
@Composable
fun BlockedReplyNotice(
    user: ExtraBlockUser,
    modifier: Modifier = Modifier,
) {
    val remark = user.remark?.trim()?.ifBlank { null }
    BlockedNoticeFrame(
        reasons = listOf("已屏蔽该用户"),
        remark = remark,
        onExpand = null,
        modifier = modifier,
    )
}

/**
 * 被屏蔽回复占位提示行（A05 / 统一判定）：弱化配色（`onSurfaceVariant`）+ 左侧 3dp 警示竖条，
 * 视觉口径对齐 `ui/floor/HiddenFloor.kt`。
 *
 * [decision] 来自 `DisplayBlockResolver.resolveReply`（官方名单 / 额外屏蔽 / 关键词合并原因）；
 * [onExpand] 非空时右侧给「展开」按钮（本屏一次性展开，不改规则）。
 */
@Composable
fun BlockedReplyNotice(
    decision: ReplyBlockDecision,
    onExpand: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    label: String? = null,
) {
    BlockedNoticeFrame(
        reasons = decision.reasons.ifEmpty { listOf("已屏蔽") },
        remark = decision.remark,
        onExpand = onExpand,
        modifier = modifier,
        label = label,
    )
}

@Composable
private fun BlockedNoticeFrame(
    reasons: List<String>,
    remark: String?,
    onExpand: (() -> Unit)?,
    modifier: Modifier = Modifier,
    label: String? = null,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .padding(vertical = 4.dp)
                .background(NoticeAccent),
        )
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (!label.isNullOrBlank()) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = muted,
                )
            }
            reasons.forEachIndexed { index, reason ->
                Text(
                    text = reason,
                    style = if (index == 0) {
                        MaterialTheme.typography.labelMedium
                    } else {
                        MaterialTheme.typography.labelSmall
                    },
                    color = muted,
                )
            }
            if (!remark.isNullOrBlank()) {
                Text(
                    text = "备注：$remark",
                    style = MaterialTheme.typography.labelSmall,
                    color = muted,
                )
            }
        }
        if (onExpand != null) {
            TextButton(onClick = onExpand) { Text("展开") }
        }
    }
}