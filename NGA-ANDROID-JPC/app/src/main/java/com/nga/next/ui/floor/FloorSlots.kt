package com.nga.next.ui.floor

import com.nga.webapi.model.FloorSlot
import com.nga.webapi.model.TopicPost
import com.nga.webapi.model.floorSlotRange
import com.nga.webapi.model.floorSlots

/**
 * 正文页的楼层槽位（5.20）。
 *
 * - **无筛选**（全部楼层）：按 `lou` 槽位补齐，审核中 / 隐藏 / 已删的楼层补占位，楼层号不跳号；
 * - **筛选视角**（只看楼主 / 只看 TA / 只看我）：分页是**过滤后的偏移**，与 `lou` 槽位不对应，
 *   硬套会凭空造出占位，所以**不补**，按服务端返回的顺序铺开。
 */
fun uiFloorSlots(
    posts: List<TopicPost>,
    page: Int,
    rowsPage: Int,
    totalRows: Int,
    isFiltered: Boolean,
): List<FloorSlot> =
    if (isFiltered) {
        posts.map { FloorSlot(it.lou, it) }
    } else {
        floorSlots(posts, floorSlotRange(page, rowsPage, totalRows))
    }
