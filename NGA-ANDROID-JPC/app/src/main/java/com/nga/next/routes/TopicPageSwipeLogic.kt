package com.nga.next.routes

/**
 * 主题正文页左右滑翻页的纯逻辑（对齐旧 App ViewPager 的手感：内容跟手、越界有阻力、
 * 过阈值才翻页、翻页后新页从对应侧滑入）。抽成纯函数便于 JVM 单测。
 */

/**
 * 翻页滑动方向系数：
 * - `+1`：下一页（新页从**右侧**滑入，起始 translationX = +宽度）；
 * - `-1`：上一页（新页从**左侧**滑入，起始 translationX = -宽度）；
 * - `0`：页码没变（刷新 / 筛选重置 / 首次进入），不播滑入动画。
 */
internal fun pageSlideDir(fromPage: Int, toPage: Int): Float = when {
    toPage > fromPage -> 1f
    toPage < fromPage -> -1f
    else -> 0f
}

/**
 * 拖动时的跟手位移（px）：朝「没有对应页」的方向拖（第 1 页右滑 / 末页左滑）按 [edgeResistance]
 * 加阻力，只跟一小段就拉不动，避免把整页拖出空白；有页可翻时 1:1 跟手。
 */
internal fun swipeFollowOffset(
    dragX: Float,
    hasPrev: Boolean,
    hasNext: Boolean,
    edgeResistance: Float = 0.25f,
): Float {
    val towardEdge = (dragX > 0f && !hasPrev) || (dragX < 0f && !hasNext)
    return if (towardEdge) dragX * edgeResistance else dragX
}

/**
 * 抬手判定：
 * - `-1`：右滑超过阈值且有上一页 → 翻上一页；
 * - `+1`：左滑超过阈值且有下一页 → 翻下一页；
 * - `0`：未过阈值或该方向没有页 → 回弹，不翻页。
 */
internal fun resolveSwipeFlip(
    dragX: Float,
    threshold: Float,
    hasPrev: Boolean,
    hasNext: Boolean,
): Int = when {
    dragX > threshold && hasPrev -> -1
    dragX < -threshold && hasNext -> 1
    else -> 0
}