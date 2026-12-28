package com.nga.next.data

import com.nga.webapi.model.FavorForum

/**
 * 14「收藏版面本地排序」的纯逻辑与存取接口。
 *
 * 纯函数（[favorForumKey] / [applyLocalOrder] / [moveItemUp] / [moveItemDown] / [moveItem] /
 * [dropSlotByOffset] / [dropAfterHorizontally]）不碰 MMKV、不碰 Android，JVM 单测直接覆盖；
 * 持久化接缝是 [FavoriteForumOrderStore]，生产实现见
 * [com.nga.next.mmkv.FavoriteForumOrderPrefs]。
 */

/** 收藏版面在本地顺序里的稳定 key：fid 与 id 都带上，合集（id ≠ fid）不会和普通版面撞键。 */
fun favorForumKey(forum: FavorForum): String = "${forum.fid}:${forum.id}"

/** 收藏条目的跳转目标：普通版面走 `fid`，合集必须走 `stid`（服务端合集条目 `fid` 缺失 / 为 0）。 */
data class FavorForumTarget(val fid: Long, val stid: Long?)

/**
 * 解析收藏条目的跳转参数：
 * - `stid > 0`（当前 `forum_favor2` 合集形态 `{id, stid, name}`）→ 走合集通道；
 * - 旧形态合集 `id != fid` 且 `id > 0` → 用 `id` 当 `stid`；
 * - 其余按普通版面 `fid`（含负 fid 个人版面）跳转。
 */
fun favorForumTarget(forum: FavorForum): FavorForumTarget {
    val stid = when {
        forum.stid > 0L -> forum.stid
        forum.isCollection && forum.id > 0L -> forum.id
        else -> null
    }
    return FavorForumTarget(fid = forum.fid, stid = stid)
}

/**
 * 按本地自定义顺序重排服务端返回的收藏版面：
 *
 * - 本地顺序里仍存在于当前服务端列表的项，按本地顺序排在前面；
 * - 服务端新出现、本地顺序里没有记录的项，按服务端原顺序补到末尾；
 * - 本地顺序里残留、服务端已删除的项直接忽略，不补空、不报错。
 */
fun <T> applyLocalOrder(
    server: List<T>,
    localKeys: List<String>,
    keyOf: (T) -> String,
): List<T> {
    if (localKeys.isEmpty()) return server
    val byKey = LinkedHashMap<String, T>()
    for (item in server) byKey[keyOf(item)] = item
    val ordered = ArrayList<T>(server.size)
    for (key in localKeys) {
        byKey.remove(key)?.let { ordered += it }
    }
    // 剩余（本地无记录的新项）按服务端原顺序追加到末尾
    ordered += byKey.values
    return ordered
}

/** 上移一位：index 越界或已是第 0 项时原样返回，边界不崩、不产生重复项。 */
fun moveItemUp(list: List<String>, index: Int): List<String> {
    if (index !in 1..list.lastIndex) return list
    val next = list.toMutableList()
    val item = next.removeAt(index)
    next.add(index - 1, item)
    return next
}

/** 下移一位：index 越界或已是末项时原样返回。 */
fun moveItemDown(list: List<String>, index: Int): List<String> {
    if (index !in 0 until list.lastIndex) return list
    val next = list.toMutableList()
    val item = next.removeAt(index)
    next.add(index + 1, item)
    return next
}

/**
 * 拖拽排序：把 [from] 槽位的项移动到 [to] 槽位（[to] 是移动前列表里的目标槽位）。
 *
 * 边界安全：空表、单项、[from]/[to] 越界、[from]==[to] 时原样返回；移动后不产生重复项、
 * 不丢项。泛型实现，key 列表与版面列表都能直接用。
 */
fun <T> moveItem(list: List<T>, from: Int, to: Int): List<T> {
    if (list.isEmpty()) return list
    if (from !in list.indices) return list
    if (to !in list.indices) return list
    if (from == to) return list
    val next = list.toMutableList()
    val item = next.removeAt(from)
    // add 允许 index == size（追加到末尾）；向右拖到原末槽位时正好追加到新表末尾。
    next.add(to, item)
    return next
}

/**
 * 拖拽落点槽位（竖向列表）：从 [startIndex] 按住后累计拖动 [offsetPx]（向下为正、向上为负），
 * 按每行高度 [rowHeightPx] 换算落点行号，夹在 0..[itemCount]-1 内。纯函数，便于 JVM 单测。
 *
 * [rowHeightPx] 非正时不换算，落点保持原槽位；[itemCount] 非正返回 0。
 */
fun dropSlotByOffset(startIndex: Int, offsetPx: Float, rowHeightPx: Float, itemCount: Int): Int {
    if (itemCount <= 0) return 0
    val step = if (rowHeightPx > 0f) offsetPx / rowHeightPx else 0f
    val raw = startIndex + Math.round(step)
    return raw.coerceIn(0, itemCount - 1)
}

/**
 * 指针在锚点卡片内的横向位置是否落到其「之后」：越过卡片水平中线算之后，否则之前。
 * 网格 / 列表拖拽判断插入到锚点前还是后用；左右坐标非正序时默认落到之后。
 */
fun dropAfterHorizontally(pointerX: Float, left: Float, right: Float): Boolean {
    if (right <= left) return true
    return pointerX >= (left + right) / 2f
}

/**
 * 收藏版面自定义顺序的本地存取接缝（14）。
 *
 * 抽成接口只为一件事：VM / 单测不碰 MMKV（`MMKV.mmkvWithID` 需要 Android）。纯客户端，
 * 不调服务端写接口。空列表表示「无自定义顺序，回到服务端默认」。
 */
interface FavoriteForumOrderStore {

    /** 已保存的版面 key 顺序；无自定义记录返回空列表。 */
    fun orderedKeys(): List<String>

    /** 整份替换顺序；空列表表示清除自定义顺序。 */
    fun replaceAll(keys: List<String>)
}
