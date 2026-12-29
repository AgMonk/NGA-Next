package com.nga.next.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

/**
 * 旧 App `res/menu/common_menu.xml` 的 Compose 版（`MainActivity` 里挂在每个 tab 的 Toolbar 上）。
 *
 * 条目、顺序与文案逐条对齐 nga-kot：提醒 → 私信 → 主题历史 → 回复历史 → 举报记录 → 收藏夹 → 找人 → Base64转换器。
 * 差别两处：① nga-kot 的「提醒」是 `showAsAction="ifRoom"` 的独立图标，其余进溢出菜单，
 * 这里**全部进溢出菜单**，避免顶栏在 411dp 宽度下塞三个图标把标题挤成「社…」；
 * ② 渲染顺序按「能不能点」分组——页面级条目与已接入的通用条目在上，未接入的统一收进
 * 底部「以下入口待接入」分组，不再让六条灰项把可用入口顶出屏幕。
 *
 * **未接入的能力不删除、只禁用**：`onXxx = null` 时该项仍占位，分组内标「待接入」。
 * 理由——canonical 功能清单（nga-kot）里有的入口，界面上必须能看见缺口在哪，
 * 否则下一轮排期会以为这块没要求（对应 功能追踪表 第 20 章 `B*` 条目）。
 *
 * 扩展位：`showNotices = false` 隐藏菜单内「提醒」行（页面已把提醒提到顶栏时用）；
 * `showFindUser = false` 隐藏菜单内「找人」行（主题详情页按用户口径不再提供该入口）；
 * `hiddenEntries` 按文案隐藏指定通用条目（主题详情页把主题历史/回复历史/举报记录收进「跳转到」二级菜单时用）；
 * `trailing` 是调用方页面级菜单项，渲染在通用条目之前，`dismiss` 关闭下拉。
 *
 * Base64 转换器自 2026-12-28 起改为独立路由页（上下两半多行输入框），宿主通过
 * [onOpenBase64] 跳转；未接线时该条目置灰。
 */
@Composable
fun NgaCommonMenuButton(
    onNotices: (() -> Unit)? = null,
    onMessages: (() -> Unit)? = null,
    onTopicHistory: (() -> Unit)? = null,
    onReplyHistory: (() -> Unit)? = null,
    onReportHistory: (() -> Unit)? = null,
    onFavorites: (() -> Unit)? = null,
    onFindUser: (() -> Unit)? = null,
    onOpenBase64: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    showNotices: Boolean = true,
    showFindUser: Boolean = true,
    hiddenEntries: Set<String> = emptySet(),
    trailing: (@Composable (dismiss: () -> Unit) -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }

    IconButton(modifier = modifier, onClick = { expanded = true }) {
        Icon(NgaIcons.MoreVert, contentDescription = "更多")
    }

    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        // 排序：能用的入口全在前，未接入的收进底部分组。
        // 旧版把「私信/主题历史/回复历史/举报记录/收藏夹/找人」六条灰项排在最前，
        // 下拉一打开半屏都是「待接入」，真正的排序/精华区被挤到下面看不见（2026-12-15 真机验收）。
        val entries = listOf(
            CommonEntry("提醒", onNotices),
            CommonEntry("私信", onMessages),
            CommonEntry("主题历史", onTopicHistory),
            CommonEntry("回复历史", onReplyHistory),
            CommonEntry("举报记录", onReportHistory),
            CommonEntry("收藏夹", onFavorites),
            CommonEntry("找人", onFindUser),
        ).filter {
            (showNotices || it.label != "提醒") &&
                (showFindUser || it.label != "找人") &&
                it.label !in hiddenEntries
        }

        // 页面级条目（排序 / 精华区 / 复制 / 收藏版面）优先——它们都是当前页真正能点的。
        trailing?.invoke { expanded = false }

        entries.filter { it.handler != null }.forEach { entry ->
            // 图标一律不画：旧 App 走的是系统溢出菜单（无图标），混着画会让有图标/无图标两段
            // 文字缩进不齐（真机验收里「收藏夹待接入」还因此和「待接入」贴在一起）。
            DropdownMenuItem(
                text = { Text(entry.label) },
                onClick = {
                    expanded = false
                    entry.handler?.invoke()
                },
            )
        }

        // Base64 转换器是纯本地工具，不依赖登录与网络；独立路由页，由宿主提供跳转。
        DropdownMenuItem(
            enabled = onOpenBase64 != null,
            text = { Text("Base64转换器") },
            onClick = {
                expanded = false
                onOpenBase64?.invoke()
            },
        )

        val pending = entries.filter { it.handler == null }
        if (pending.isNotEmpty()) {
            HorizontalDivider()
            Text(
                text = "以下入口待接入",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
            )
            pending.forEach { entry ->
                // 未接入的能力不删除、只禁用：仍然占位，让缺口在界面上可见（见文件 KDoc）。
                DropdownMenuItem(
                    enabled = false,
                    text = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(entry.label)
                            Text(
                                text = "待接入",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    onClick = {},
                )
            }
        }
    }
}

/** 一条通用菜单项：`handler == null` 即「旧 App 有、本项目还没接」的占位条目。 */
private data class CommonEntry(
    val label: String,
    val handler: (() -> Unit)?,
)

/**
 * 更多菜单里的二级菜单入口（主题详情页「对主题」「跳转到」、主题列表页「对版面」「跳转到」共用）：
 * 点击父项在父下拉菜单左侧展开子级 DropdownMenu，子项由 [content] 提供；
 * 纵向偏移抵消锚点高度使子菜单与当前一级项顶部对齐。
 */
@Composable
fun NgaMoreSubMenu(
    label: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    var anchorHeightPx by remember { mutableIntStateOf(0) }
    var subMenuWidthPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    Box {
        DropdownMenuItem(
            text = { Text(label) },
            trailingIcon = { Text("›") },
            onClick = { onExpandedChange(true) },
            modifier = Modifier.onSizeChanged { anchorHeightPx = it.height },
        )
        // 二级菜单显示在一级菜单的左边（而不是下方）：按量到的子菜单宽度左移一个子菜单宽 + 间距。
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            offset = DpOffset(
                x = with(density) { -(subMenuWidthPx + 8.dp.toPx()).toDp() },
                y = with(density) { -anchorHeightPx.toDp() },
            ),
            modifier = Modifier.onSizeChanged { subMenuWidthPx = it.width },
        ) {
            content()
        }
    }
}