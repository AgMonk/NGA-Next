package com.nga.next.ui.common

/**
 * 翻页 / 楼层跳转弹窗的纯逻辑（便于 JVM 单测，不依赖 Compose UI 类型）。
 *
 * 交互口径（2026-12-16 用户口径）：
 * - 弹窗打开即全选输入框内数字，用户直接输入即覆盖原有内容；
 * - 右下角同一行三个按钮：「首页」「尾页」「确认」，**无「取消」**；文案是「确认」不是「确定」；
 * - 输入只收数字、位数上限 [PAGE_JUMP_MAX_DIGITS]（沿用现状 7 位）；提交时夹值，非法输入回落默认页。
 */

/** 输入框允许的最大数字位数（沿用现状）。 */
internal const val PAGE_JUMP_MAX_DIGITS = 7

/** 按钮文案：首页。 */
internal const val PAGE_JUMP_LABEL_FIRST = "首页"

/** 按钮文案：尾页。 */
internal const val PAGE_JUMP_LABEL_LAST = "尾页"

/** 按钮文案：确认（注意：不是「确定」）。 */
internal const val PAGE_JUMP_LABEL_CONFIRM = "确认"

/** 楼层弹窗打开时的初值文本（沿用现状 "1"）。 */
internal const val FLOOR_JUMP_INITIAL_TEXT = "1"

/** 页码上界：`total` 非法（≤ 0）时兜底为 1。 */
internal fun pageMax(total: Int): Int = total.coerceAtLeast(1)

/** 楼层上界：楼层号从 0 起，`totalFloors ≤ 1` 时兜底为 0（楼主）。 */
internal fun floorMax(totalFloors: Int): Int = (totalFloors - 1).coerceAtLeast(0)

/** 页码弹窗初值：`current` 夹在 `1..max`。 */
internal fun pageInitial(current: Int, total: Int): Int =
    current.coerceIn(1, pageMax(total))

/** 输入过滤：仅保留数字，截断到 [PAGE_JUMP_MAX_DIGITS] 位。 */
internal fun filterDigits(input: String): String =
    input.filter { it.isDigit() }.take(PAGE_JUMP_MAX_DIGITS)

/**
 * 打开即全选的选区长度：选区恒为 `0..text.length`（起始 0、结束等于文本长度）。
 * 返回长度由 UI 层映射成 `TextRange(0, length)`；逻辑层不引 Compose 类型，便于 JVM 单测。
 */
internal fun fullSelectLength(text: String): Int = text.length

/**
 * 页码「确认」目标页：输入解析为 Int 后夹在 `1..max`；
 * 空串 / 非数字 / 溢出等非法输入回落当前页（当前页本身已夹在 `1..max`）。
 */
internal fun pageConfirmTarget(raw: String, current: Int, total: Int): Int {
    val max = pageMax(total)
    val fallback = current.coerceIn(1, max)
    return raw.toIntOrNull()?.coerceIn(1, max) ?: fallback
}

/**
 * 页码输入框加减按钮的目标值：先按 [pageConfirmTarget] 解析/回落当前页，再加 [delta] 并夹在 `1..max`。
 */
internal fun pageStepTarget(raw: String, delta: Int, current: Int, total: Int): Int {
    val max = pageMax(total)
    return (pageConfirmTarget(raw, current, total) + delta).coerceIn(1, max)
}

/**
 * 楼层「确认」目标楼层：输入解析为 Int 后夹在 `0..max`；非法输入回落 0（楼主）。
 */
internal fun floorConfirmTarget(raw: String, totalFloors: Int): Int {
    val max = floorMax(totalFloors)
    return raw.toIntOrNull()?.coerceIn(0, max) ?: 0
}

/**
 * 页码「尾页」目标：有服务端末页回调（`onJumpLast`，`hasLastOverride = true`）时由 UI 层走回调，
 * 这里返回 `null`；否则按本地 `max` 兜底。
 */
internal fun pageLastTarget(max: Int, hasLastOverride: Boolean): Int? =
    if (hasLastOverride) null else max
