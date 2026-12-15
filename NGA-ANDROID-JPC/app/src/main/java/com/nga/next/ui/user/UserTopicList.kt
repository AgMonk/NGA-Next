package com.nga.next.ui.user

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nga.next.viewmodel.UserListTab
import com.nga.next.viewmodel.UserUiState
import com.nga.webapi.model.TopicSummary

/**
 * 基础信息页底部的主题/回复/最近主题列表（8.9 / 8.17 / 8.11）。
 *
 * 这部分沿用旧单页实现：tab 切换即加载、非最近主题显式翻页；渲染条目拆到这里，
 * 方便基础信息页按「概要卡 → 列表」顺序编排。
 */

@Composable
internal fun ListTabs(state: UserUiState.Ready, onSwitch: (UserListTab) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
        FilterChip(
            selected = state.list.tab == UserListTab.TOPICS,
            onClick = { onSwitch(UserListTab.TOPICS) },
            label = { Text("主题") },
        )
        FilterChip(
            selected = state.list.tab == UserListTab.REPLIES,
            onClick = { onSwitch(UserListTab.REPLIES) },
            label = { Text("回复") },
        )
        FilterChip(
            selected = state.list.tab == UserListTab.RECENT,
            onClick = { onSwitch(UserListTab.RECENT) },
            label = { Text("最近") },
        )
    }
}

@Composable
internal fun UserTopicRow(topic: TopicSummary, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = topic.subject.ifBlank { "(无标题)" },
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // 8.11 最近主题端点只有 postdate（没有 lastpost），回落到发帖时间
            val author = topic.displayAuthor
            if (author.isNotBlank()) {
                Text(
                    text = author,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "回复 ${topic.replies}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = formatTime(if (topic.lastpost > 0) topic.lastpost else topic.postdate),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun PagerRow(
    page: Int,
    hasPrev: Boolean,
    hasNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        OutlinedButton(onClick = onPrev, enabled = hasPrev) { Text("上一页") }
        Text("第 $page 页", modifier = Modifier.padding(horizontal = 12.dp))
        OutlinedButton(onClick = onNext, enabled = hasNext) { Text("下一页") }
    }
}
