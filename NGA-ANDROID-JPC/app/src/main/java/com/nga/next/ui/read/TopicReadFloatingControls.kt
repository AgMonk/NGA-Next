package com.nga.next.ui.read

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nga.next.ui.components.NgaIcons

/**
 * 主题正文页右下角浮动按钮组（对齐 nga-kot `activity_reply_list.xml` 的 `float_button_*`）。
 *
 * 旧 App 三个浮动控件：
 * - `float_button_pager`：页码 chip「当前页/总页数」，点开跳页对话框；
 * - `float_button_refresh`：刷新本页；
 * - `float_button_post`：发回复（打开快速回复弹窗）。
 *
 * 布局对齐旧 XML：回复按钮在最上，下方一行左刷新、右页码 chip；右边距/底边距沿用旧
 * App 的 ~20dp。页码 chip 不锁宽度、`maxLines = 1`，三位数长帖（1/1000）不会撑破。
 *
 * 安全区：正文列表底部另留约 96dp 内边距（见 `TopicReadScreen` 的 LazyColumn
 * `contentPadding`），保证最后一楼不被这组按钮挡住。
 */
@Composable
fun TopicReadFloatingControls(
    /** 当前页（从 1 起）。 */
    page: Int,
    /** 总页数（`TopicReadUiState.totalPages`）。 */
    totalPages: Int,
    /** 是否允许回复（`flags` 里的 canReply；锁帖/游客视角为 false）。 */
    canReply: Boolean,
    /** 是否正在加载：刷新按钮在加载中禁用，避免连点重复请求。 */
    loading: Boolean,
    /** 点页码 chip：弹出现有跳页对话框。 */
    onJumpPage: () -> Unit,
    /** 点刷新：强制重取当前页。 */
    onRefresh: () -> Unit,
    /** 点回复：打开现有快速回复弹窗（主楼 pid=0）。 */
    onReply: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.End,
    ) {
        // 发回复（旧 App `float_button_post`，在最上方）
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary,
            tonalElevation = 6.dp,
            shadowElevation = 4.dp,
        ) {
            IconButton(
                onClick = onReply,
                enabled = canReply,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    NgaIcons.Forum,
                    contentDescription = "回复",
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 刷新（旧 App `float_button_refresh`，与页码 chip 同一基线、在其左侧）
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                tonalElevation = 6.dp,
                shadowElevation = 4.dp,
            ) {
                IconButton(
                    onClick = onRefresh,
                    enabled = !loading,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        NgaIcons.Refresh,
                        contentDescription = "刷新",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // 页码 chip（旧 App `float_button_pager`）：只显示「当前页/总页数」，点开跳页
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                tonalElevation = 2.dp,
                shadowElevation = 2.dp,
                modifier = Modifier.clickable(onClick = onJumpPage),
            ) {
                Text(
                    text = "$page/$totalPages",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
    }
}
