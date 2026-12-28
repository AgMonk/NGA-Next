package com.nga.next.ui.floor

/** 楼层操作行的赞数（计数不为负），单独居中显示在「赞」「踩」之间。 */
internal fun floorAgreeCount(score: Int): Int = score.coerceAtLeast(0)

/** 楼层操作行的赞数文案：`赞 {赞数}`（计数不为负）。 */
internal fun floorAgreeLabel(score: Int): String = "赞 ${floorAgreeCount(score)}"

/**
 * 楼层操作行的踩数文案。
 *
 * 踩数为 0（或异常负值）时只显示「踩」，界面合起来即「赞 {赞数} 踩」；
 * 踩数大于 0 时才带数字「踩 {踩数}」。
 */
internal fun floorDisagreeLabel(score2: Int): String {
    val down = score2.coerceAtLeast(0)
    return if (down == 0) "踩" else "踩 $down"
}

/** 赞踩分色档位（对齐 web-vite `agreeType` 阈值：>30 danger / >20 warning / >10 success / >5 primary / 其余 info）。 */
internal enum class FloorRateTone { INFO, PRIMARY, SUCCESS, WARNING, DANGER }

internal fun floorRateTone(score: Int): FloorRateTone {
    val count = floorAgreeCount(score)
    return when {
        count > 30 -> FloorRateTone.DANGER
        count > 20 -> FloorRateTone.WARNING
        count > 10 -> FloorRateTone.SUCCESS
        count > 5 -> FloorRateTone.PRIMARY
        else -> FloorRateTone.INFO
    }
}