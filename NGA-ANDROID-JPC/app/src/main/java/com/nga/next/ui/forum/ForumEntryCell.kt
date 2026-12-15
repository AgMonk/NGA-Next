package com.nga.next.ui.forum

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 版面/合集入口格（社区页「版面分组」网格与「收藏版面」网格共用同一套外观）。
 *
 * 对齐 nga-kot `item_forum_entry.xml`：竖排「图标在上（40dp、圆角 4dp）、名称在下」，
 * 名称居中、最多两行后省略；合集在名称后直接拼「[合]」，不另起标签。
 *
 * @param fid 版面 fid；合集只有 stid 时传 `null` 或 0，图标留首字占位
 * @param name 版面名（调用方负责兜底文案）
 * @param isCollection 是否合集收藏/合集入口（决定名称后缀）
 * @param onClick 点击进入该版面/合集主题列表
 */
@Composable
fun ForumEntryCell(
    fid: Long?,
    name: String,
    isCollection: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val displayName = name.ifBlank { "未知版面" }
    val label = if (isCollection) "$displayName[合]" else displayName
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ForumEntryIcon(fid = fid, name = displayName)
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}