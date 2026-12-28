package com.nga.next.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 首屏底部三个 tab，顺序与旧 App `activity_main_bottom_navigation_view_menu.xml` 一致：
 * 我的 → 社区 → 设置（旧 App 默认停在「社区」，index = 1）。
 *
 * 图标与旧 App 的菜单项一一对应：`ic_user_24` / `ic_home_24dp` / `ic_settings_24`。
 */
enum class MainTab(val label: String, val icon: ImageVector) {
    Me("我的", NgaIcons.Person),
    Community("社区", NgaIcons.Forum),
    Settings("设置", NgaIcons.Settings),
}

/**
 * 底部 tab 栏（旧 App 是 `BottomNavigationView` + Material 图标，图标在上、文字在下）。
 *
 * 图标 + 文字一起出：只有文字时一排三个词很难一眼分清是「导航」还是「按钮」，
 * 旧 App 的迁移用户也要靠图标认位置。选中态=主色图标 + 主色加粗文字。
 * 只在三个 tab 根页显示，二级页（主题正文/版面列表等）由调用方隐藏。
 */
@Composable
fun NgaBottomBar(
    selected: MainTab,
    onSelect: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxWidth(), tonalElevation = 3.dp, shadowElevation = 8.dp) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .height(64.dp)
                    .selectableGroup(),
            ) {
                MainTab.entries.forEach { tab ->
                    val active = tab == selected
                    val tint = if (active) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .selectable(selected = active, role = Role.Tab) { onSelect(tab) },
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = tint,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            color = tint,
                        )
                    }
                }
            }
        }
    }
}