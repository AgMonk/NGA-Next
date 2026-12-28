package com.nga.next.ui.post

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nga.webapi.api.PostApi

/**
 * 话题标签选择面板（复刻旧 App `PostTopicKeyFragment`：2 列网格，点击标签即插到标题最前）。
 *
 * 回复页挂进底部工具条第 4 个工具页：旧 App `PostActivity.bottomToolFragments` 在 reply /
 * quote / modify 下同样常驻 `PostTopicKeyFragment`，是否真有标签由 `topic_key` 接口决定。
 *
 * 对齐要点（2026-12-17 用户反馈）：
 * - **点击区与格子对齐**：整个格子（等宽 + 最小 48dp 高）都是点击热区，不再只有文字本身可点，
 *   文字在其中左对齐居中，避免「点格子空白处没反应 / 点位置和显示错位」；
 * - **必选标注**：`key.gray == true` 是版面强制分类（旧 App 锁定图标 / 新帖 `CategoryPickerPanel`
 *   的「（必选）」），在标签后追加「（必选）」，引导用户知道必须选一个。
 *
 * @param keys 版面话题标签（[PostApi.topicKeys] 结果；空表=版面没开标签）
 * @param loaded 是否已请求过一次（false 时显示加载中）
 * @param onPick 点击标签回调（传标签文本，如 `[同人创作]`）
 */
@Composable
fun TopicKeyPanel(
    keys: List<PostApi.TopicKey>,
    loaded: Boolean,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    when {
        !loaded -> Text(
            text = "正在加载话题标签…",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier.fillMaxWidth().padding(16.dp),
        )
        keys.isEmpty() -> Text(
            text = "本版面没有可选的话题标签",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier.fillMaxWidth().padding(16.dp),
        )
        else -> LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = modifier.fillMaxWidth().heightIn(max = 280.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(keys, key = { it.name }) { key ->
                val required = key.gray
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { onPick(key.name) }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = topicKeyLabel(key),
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (required) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }
        }
    }
}