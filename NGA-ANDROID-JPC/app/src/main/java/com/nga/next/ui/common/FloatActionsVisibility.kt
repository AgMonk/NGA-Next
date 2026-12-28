package com.nga.next.ui.common

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow

/**
 * 列表滚动驱动的浮动按钮组显隐（主题列表页 / 主题正文页共用同一套，2026-12-15 用户口径：
 * 「别复制粘贴两份实现」）。
 *
 * 手感对齐 nga-kot `AbstractPagerListActivity.dispatchTouchEvent`：
 * **向下滚（内容上移）隐藏、向上滚或翻回更靠前的位置恢复**。
 * 判据是懒列表的「首可见项下标 + 项内偏移」，所以阈值天然是「一项移动的距离」，
 * 不需要额外的 dy 累积器；隐藏期间列表底部 96dp 安全区仍保留，最后一行不会被遮挡。
 */
@Composable
fun rememberFloatActionsVisible(listState: LazyListState): Boolean {
    var visible by remember(listState) { mutableStateOf(true) }
    LaunchedEffect(listState) {
        var lastIndex = listState.firstVisibleItemIndex
        var lastOffset = listState.firstVisibleItemScrollOffset
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (index, offset) ->
                visible = nextFloatActionsVisible(
                    prevIndex = lastIndex,
                    prevOffset = lastOffset,
                    index = index,
                    offset = offset,
                    current = visible,
                )
                lastIndex = index
                lastOffset = offset
            }
    }
    return visible
}

/**
 * 一次滚动事件的显隐判定（纯函数，便于 JVM 单测）。
 *
 * - 首可见项变大（往下翻了一屏）→ 隐藏；
 * - 首可见项变小（往上翻，含翻回顶部）→ 显示；
 * - 同一项内偏移变大 = 内容上移 = 往下滚 → 隐藏；变小 → 显示；
 * - 没动（下标与偏移都不变，例如点「回到顶部」后的静止帧）→ 保持原状。
 */
internal fun nextFloatActionsVisible(
    prevIndex: Int,
    prevOffset: Int,
    index: Int,
    offset: Int,
    current: Boolean,
): Boolean = when {
    index > prevIndex -> false
    index < prevIndex -> true
    offset > prevOffset -> false
    offset < prevOffset -> true
    else -> current
}