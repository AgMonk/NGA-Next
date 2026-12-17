package com.nga.next.ui.floor

import com.nga.webapi.model.FloorSlot
import com.nga.webapi.model.TopicPost
import com.nga.webapi.model.floorSlotRange
import com.nga.webapi.model.floorSlots

/**
 * 正文页的楼层槽位（5.20）。
 *
 * - **全部楼层**：按 `lou` 槽位补齐，审核中 / 隐藏 / 已删的楼层补占位，楼层号不跳号；
 * - **筛选视角**（只看楼主 / 只看 TA / 只看我 / 只看匿名）：服务端分页仍按绝对 `lou` 槽位
 *   （每页固定 20 个槽位，`__ROWS` 为该视角最大 lou + 1），页内缺失的槽位同样补占位；
 *   实测 tid=37938704 只看作者 page1 为 lou 0..19 中可见 19 行、page2 为 lou 20..39 中可见 2 行。
 */
fun uiFloorSlots(
    posts: List<TopicPost>,
    page: Int,
    rowsPage: Int,
    totalRows: Int,
): List<FloorSlot> =
    floorSlots(posts, floorSlotRange(page, rowsPage, totalRows))
