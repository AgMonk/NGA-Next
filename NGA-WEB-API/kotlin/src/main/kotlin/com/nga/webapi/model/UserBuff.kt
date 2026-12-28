package com.nga.webapi.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * 道具 buff 归一条目（8.7 / 6.21 共用）：`buffs` 两形态统一后的产物。
 *
 * 两形态实测（web-vite `buffAvatar.ts` 口径，`TopicReadApi.md` §18）：
 * - **form A** 数字键对象：`{0:from, 1:end, 2:bid, 3:v0, 4:v1, 5:id}`；
 * - **form B** 数字键对象：`{0:id, 1:bid, 5:end, 6:v0, 7:v1}`（判定依据 = 有下标 6）。
 *
 * `bid`：131 换脸 / 111 隐藏头像 / 120 头像特效；其它位号的道具名需 `item info`。
 */
@Serializable
data class Buff(
    /** 记录 id（越大越新；同 bid 多条时按它降序取最新）。 */
    val id: Long,
    val bid: Int,
    /** 主参数（131 为 `__AVATAR_LIST` 表键）。 */
    val v0: Int,
    val v1: Int,
    /** 生效时间（unix 秒；form A 下标 0，服务端不总给）。 */
    val from: Long?,
    /** 到期时间（unix 秒；null = 永久）。 */
    val end: Long?,
)

/** `bid → 该 bid 的生效记录列表`（同 bid 多条并存，按 `id` 降序）。 */
typealias BuffMap = Map<Int, List<Buff>>

/**
 * `buffs` 原始 JSON → [BuffMap]：两形态归一 + 过期记录丢弃。
 *
 * - **空数组 `[]` 是合法输入**（§9.59：字段缺失/无 buff 时服务端给空数组），返回空表；
 * - 单条解析失败丢条不崩；
 * - 同 bid 多条记录全部保留（按 `id` 降序），供明细卡展示历史叠加；
 *   「取最新一条」的旧语义由调用方 `firstOrNull()` 承担。
 */
fun parseBuffs(raw: JsonElement?, nowSec: Long): BuffMap {
    val obj = raw as? JsonObject ?: return emptyMap()
    val out = LinkedHashMap<Int, MutableList<Buff>>()
    fun put(rec: JsonElement) {
        parseBuffRecord(rec, nowSec)?.let { buff ->
            out.getOrPut(buff.bid) { mutableListOf() }.add(buff)
        }
    }
    for ((_, value) in obj) {
        // 分组形态（read.php 的 __U[uid].buffs）：`{"131":{"0":{…}}}` 组内是「下标 → 记录」；
        // 扁平形态（ucp）：`{"0":{…},"1":{…}}` 值本身就是一条记录（§9.59：组内还可能是数组）
        val grouped = (value as? JsonObject)?.get("0") is JsonObject ||
            (value as? JsonArray)?.isNotEmpty() == true
        if (grouped && value is JsonArray) {
            value.forEach { put(it) }
        } else if (grouped && value is JsonObject) {
            value.values.forEach { put(it) }
        } else {
            put(value)
        }
    }
    for ((_, list) in out) list.sortByDescending { it.id }
    return out
}

private fun parseBuffRecord(rec: JsonElement, nowSec: Long): Buff? {
    val o = rec as? JsonObject ?: return null
    fun num(index: Int): Int? = (o[index.toString()] as? JsonPrimitive)?.let { p ->
        if (p.isString && p.content.isBlank()) null else p.content.trim().toDoubleOrNull()?.toInt()
    }

    fun numLong(index: Int): Long? = num(index)?.toLong()

    return if (o["6"] != null) {
        // form B：{0:id, 1:bid, 2:from, 5:end, 6:v0, 7:v1}（3/4 是 to/start，8/9 是名字与附加）
        val bid = num(1) ?: return null
        val end = numLong(5)
        if (end != null && end < nowSec) return null
        Buff(
            id = numLong(0) ?: 0L,
            bid = bid,
            v0 = num(6) ?: 0,
            v1 = num(7) ?: 0,
            from = numLong(2),
            end = end,
        )
    } else {
        // form A：{0:from, 1:end, 2:bid, 3:v0, 4:v1, 5:id}
        val bid = num(2) ?: return null
        val end = numLong(1)
        if (end != null && end < nowSec) return null
        Buff(
            id = numLong(5) ?: 0L,
            bid = bid,
            v0 = num(3) ?: 0,
            v1 = num(4) ?: 0,
            from = numLong(0),
            end = end,
        )
    }
}
