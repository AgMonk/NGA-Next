package com.nga.next.ui.forum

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
 * 版面主题列表右下角浮动按钮组（对齐旧 App `res/layout/activity_topic_list.xml`）。
 *
 * 旧 App 三个浮动控件：
 * - `float_button_post`：发新帖（最上方）；
 * - `float_button_refresh`：刷新本页（与页码 chip 同一行、居左）；
 * - `float_button_pager`：页码 chip「当前页/总页」，点开跳页弹窗（最下最右）。
 *
 * 样式与 `ui/read/TopicReadFloatingControls` 保持同一套：圆形 Surface + IconButton，
 * 页码 chip 不锁宽度、`maxLines = 1`，三位数页码（如 1/1000）不会撑破。
 * 列表底部安全区由调用方在 LazyColumn `contentPadding` 里留约 96dp。
 *
 * @param page 当前页（从 1 起）
 * @param totalPages 估算总页，仅用于 chip 展示与跳页夹值（见 `TopicListUiState.totalPages`）
 * @param refreshing 是否正在加载：刷新钮在加载中禁用，避免连点重复请求
 * @param onPagerClick 点页码 chip：宿主打开跳页弹窗
 * @param onRefresh 点刷新图标：宿主重载当前页
 * @param onPost 发帖入口；`null` 表示本屏暂未接「发新帖」路由，发帖钮隐藏（TODO 见调用方）
 */
@Composable
fun TopicListFloatActions(
    page: Int,
    totalPages: Int,
    refreshing: Boolean,
    onPagerClick: () -> Unit,
    onRefresh: () -> Unit,
    onPost: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.End,
    ) {
        // 发帖钮（旧 App `float_button_post`）：本项目目前只有「编辑现有楼层」入口，
        // 还没有发新帖的路由页；onPost 传 null 即整钮隐藏，待发帖路由落地后再挂回。
        if (onPost != null) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                tonalElevation = 6.dp,
                shadowElevation = 4.dp,
            ) {
                IconButton(
                    onClick = onPost,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        NgaIcons.Forum,
                        contentDescription = "发新帖",
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 刷新钮（旧 App `float_button_refresh`）：与页码 chip 同一基线、在其左侧。
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                tonalElevation = 6.dp,
                shadowElevation = 4.dp,
            ) {
                IconButton(
                    onClick = onRefresh,
                    enabled = !refreshing,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        NgaIcons.Refresh,
                        contentDescription = "刷新",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // 页码 chip（旧 App `float_button_pager`，文案形如 `1/1000`）。
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                tonalElevation = 2.dp,
                shadowElevation = 2.dp,
                modifier = Modifier.clickable(onClick = onPagerClick),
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
