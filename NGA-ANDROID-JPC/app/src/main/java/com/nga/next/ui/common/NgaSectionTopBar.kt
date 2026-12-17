package com.nga.next.ui.common

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow
import com.nga.next.ui.components.NgaIcons

/**
 * 版面级页面顶栏（主题列表页 / 主题正文页共用同一套结构，2026-12-15 用户口径：
 * 「别在两页各写一套」）。
 *
 * 结构固定为三段：
 * 1. 左：返回（左箭头 [IconButton]，不是「返回」文字按钮）；
 * 2. 中：标题——过长时先由 `titleLarge` 降 `titleSmall` 换两行，再长才省略号；
 *    `TopAppBar` 高度固定 64dp，`titleSmall` 两行 ≈40dp，不会把顶栏撑高；
 * 3. 右：由宿主传入的图标按钮组（列表页是 提醒 / 搜索 / 更多，正文页是 搜索 / 刷新 / 更多），
 *    缺的能力统一由 `NgaCommonMenuButton` 的「待接入」条目承接，不在顶栏堆文字按钮。
 *
 * @param actions 右侧动作区，直接透传给 [TopAppBar] 的 `actions`
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NgaSectionTopBar(
    title: String,
    onBack: () -> Unit,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    TopAppBar(
        title = {
            var narrowTitle by remember(title) { mutableStateOf(false) }
            Text(
                text = title,
                maxLines = if (narrowTitle) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                style = if (narrowTitle) {
                    MaterialTheme.typography.titleSmall
                } else {
                    MaterialTheme.typography.titleLarge
                },
                onTextLayout = { layout ->
                    if (!narrowTitle && layout.hasVisualOverflow) narrowTitle = true
                },
            )
        },
        navigationIcon = { NgaBackButton(onClick = onBack) },
        actions = actions,
    )
}

/** 全站统一的顶栏返回键：左箭头图标按钮（不再用「返回」文字按钮）。 */
@Composable
fun NgaBackButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(NgaIcons.ArrowBack, contentDescription = "返回")
    }
}