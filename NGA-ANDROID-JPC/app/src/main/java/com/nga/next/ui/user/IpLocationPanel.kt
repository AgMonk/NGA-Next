package com.nga.next.ui.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nga.next.viewmodel.IpLocationRecord

/**
 * IP 轨迹页（B5.4）。
 *
 * 对齐 nga-kot `UserCenterTabIpLocationFragment`：按时间倒序列出属地记录。
 * 数据来自持久表 `ip_trace`（经 [IpLocationRecord] 传入），同一作者多次查到会有多条，
 * 由调用方按 `fetchedAt` 倒序提供；无记录时给空态文案。
 */
@Composable
fun IpLocationPanel(records: List<IpLocationRecord>) {
    if (records.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "暂无属地记录",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    // 倒序：最新一次查到的属地在最上面
    val sorted = records.sortedByDescending { it.fetchedAt }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(sorted, key = { it.fetchedAt }) { record ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = record.location,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = formatTime(record.fetchedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        }
    }
}
