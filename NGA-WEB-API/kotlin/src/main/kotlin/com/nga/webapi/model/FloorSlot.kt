package com.nga.webapi.model

/**
 * 一页里的一格楼层槽位（5.20）。
 *
 * @param lou 主题内的**绝对楼层号**（主楼 = 0）
 * @param post 该槽位的楼层；null = **不可见楼层**（审核中 / 审核不通过 / 隐藏 / 已删，
 *   服务端整行不返回，但槽位仍在）
 */
data class FloorSlot(val lou: Int, val post: TopicPost?)

/**
 * 本页应覆盖的 lou 槽位区间（含端点）。
 *
 * 官方把楼层号当**固定槽位**：看不见的楼层不返回行，槽位仍在，服务端总分页也按槽位算
 * （[实测] 2026-12-15，tid=48045991 第 3 页：`__R` 19 行、lou 40..59 缺 55、`__R__ROWS_PAGE=20`）。
 */
fun floorSlotRange(page: Int, rowsPage: Int, totalRows: Int): IntRange {
    if (rowsPage <= 0 || page <= 0) return IntRange.EMPTY
    val start = (page - 1) * rowsPage
    val end = (page * rowsPage - 1).coerceAtMost((totalRows - 1).coerceAtLeast(start))
    return start..end
}

/**
 * 按槽位补齐不可见楼层（5.20）。
 *
 * 本页应覆盖 `[(page-1)*rowsPage, min(page*rowsPage-1, rows-1)]` 的连续 lou，缺哪一格补哪一格，
 * 免得楼层号「跳号」让人以为少加载了一页。
 *
 * ⚠️ 只在**无筛选**（全部楼层）时可用：只看作者 / 只看楼主的分页是**过滤后的偏移**，与 lou 槽位
 * 不对应，硬套会凭空造出占位（见 web-vite `TopicReadView.vue` 的 `floorSlots`）。
 */
fun floorSlots(posts: List<TopicPost>, slotRange: IntRange): List<FloorSlot> {
    if (slotRange.isEmpty()) return posts.map { FloorSlot(it.lou, it) }
    val byLou = LinkedHashMap<Int, TopicPost>()
    val extra = ArrayList<TopicPost>()
    for (post in posts) {
        if (byLou.putIfAbsent(post.lou, post) != null) extra += post
    }
    val slots = ArrayList<FloorSlot>(slotRange.count() + extra.size + 1)
    for (lou in slotRange) {
        slots += FloorSlot(lou, byLou.remove(lou))
    }
    // 越界行（理论上不该出现）与同 lou 的重复行原样追加，不丢数据
    for (post in extra) slots += FloorSlot(post.lou, post)
    for (post in byLou.values) slots += FloorSlot(post.lou, post)
    return slots
}

/** 本页槽位（含不可见楼层占位）。 */
fun TopicPage.floorSlots(): List<FloorSlot> = floorSlots(posts, slotRange())
