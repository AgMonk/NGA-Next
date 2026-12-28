package com.nga.next.ui.forum

/**
 * 社区页一级 / 二级 tab 与 `HorizontalPager` 联动的纯逻辑（便于 JVM 单测，不依赖 Compose 状态类型）。
 *
 * 口径（2026-12-16 验收）：
 * - 一级 tab：0 = 收藏版面，1..n = 各分组；选中索引夹在合法区间。
 * - 二级 tab：点任意子组都直达对应页；一级分组切换 / 切回收藏版面时，二级复位到子组 0。
 */

/**
 * 一级 tab 选中索引夹取：`selected` 夹在 `0..totalTabs-1`；无 tab 时恒为 0。
 * `totalTabs` = 收藏版面 1 个 + 分组 `groups.size` 个。
 */
internal fun clampPrimaryTab(selected: Int, totalTabs: Int): Int =
    if (totalTabs <= 0) 0 else selected.coerceIn(0, totalTabs - 1)

/**
 * 二级 tab / pager 页索引夹取：`index` 夹在 `0..count-1`；子组数 ≤ 1 时恒为 0。
 */
internal fun clampTabIndex(index: Int, count: Int): Int =
    if (count <= 1) 0 else index.coerceIn(0, count - 1)

/** 复位纪元 +1：一级 tab 切换时递增，驱动二级 tab 回到子组 0。 */
internal fun nextResetEpoch(epoch: Int): Int = epoch + 1

/**
 * 一级分组切换或复位纪元变化时，二级页是否复位到 0：
 * 分组 id 变了，或复位纪元变了，都复位；两者都不变则保留当前二级页。
 */
internal fun shouldResetSecondary(
    groupId: String,
    epoch: Int,
    prevGroupId: String,
    prevEpoch: Int,
): Boolean = groupId != prevGroupId || epoch != prevEpoch
