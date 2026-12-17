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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nga.next.data.ExtraBlockConfig
import com.nga.next.data.ExtraBlockUser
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
 * 被屏蔽回复占位提示行（A05）：弱化配色（`onSurfaceVariant`）+ 左侧 3dp 警示竖条，
 * 视觉口径对齐 `ui/floor/HiddenFloor.kt`。命中备注时次行展示备注原文。
 */
@Composable
fun BlockedReplyNotice(
    user: ExtraBlockUser,
    modifier: Modifier = Modifier,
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
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "已屏蔽该用户",
                style = MaterialTheme.typography.labelMedium,
                color = muted,
            )
            val remark = user.remark?.trim()?.ifBlank { null }
            if (remark != null) {
                Text(
                    text = "备注：$remark",
                    style = MaterialTheme.typography.labelSmall,
                    color = muted,
                )
            }
        }
    }
}
