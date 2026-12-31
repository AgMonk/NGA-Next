package com.nga.webapi.api

import com.nga.webapi.core.LooseJson
import com.nga.webapi.model.CustomLevel
import com.nga.webapi.model.MedalInfo
import com.nga.webapi.model.isUidDerivedReputationName
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * `read.php` 的两张「用户元信息表」解析：JSON 形态（`__output=8` 的 `__U`）与
 * HTML 形态（无 `__output`，`userInfo.setAll(<json>)` 里的同名字段）**形状一致**，
 * 所以两边共用这一份，不要各写一套。
 *
 * 表形状（`TopicReadApi.md` §18）：
 * - `__GROUPS`：`{"42":{"0":"警告等级1","1":98528,"2":42}}` → 取 `[0]` 名、`[2]` 作键；
 * - `__MEDALS`：`{"260":{"0":"260.gif","1":"一周年","2":"描述","3":260}}`；
 * - `__REPUTATIONS`：`{"75":{"63919389":-600,"0":"圈内人"}}`，首键即本版种类 id。
 */
internal object TopicUserTables {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    /** `__GROUPS`：memberid → 用户组名。 */
    fun groups(el: JsonElement?): Map<Int, String> {
        val obj = el as? JsonObject ?: return emptyMap()
        return buildMap {
            obj.values.forEach { item ->
                val arr = item as? JsonObject ?: return@forEach
                val id = arr.longAt(2)?.toInt() ?: return@forEach
                val name = arr.strAt(0).takeIf { it.isNotBlank() } ?: return@forEach
                put(id, name)
            }
        }
    }

    /** `__MEDALS`：子类型 id → 徽章详情。 */
    fun medals(el: JsonElement?): Map<Long, MedalInfo> {
        val obj = el as? JsonObject ?: return emptyMap()
        return buildMap {
            obj.values.forEach { item ->
                val arr = item as? JsonObject ?: return@forEach
                val id = arr.longAt(3) ?: return@forEach
                put(
                    id,
                    MedalInfo(
                        id = id,
                        name = arr.strAt(1),
                        description = arr.strAt(2),
                        icon = arr.strAt(0),
                    ),
                )
            }
        }
    }

    /** `__REPUTATIONS` 的解包结果。 */
    data class ReputationTable(
        val kind: Int,
        val name: String?,
        val values: Map<Long, Int>,
        /** 全部外层键 → `"0"` 名称（用于缓存声望种类 id → 名称映射）。 */
        val names: Map<Int, String> = emptyMap(),
    )

    /**
     * `__REPUTATIONS`：外层按 JS `for...in` 枚举顺序的首个键作为官方采用的声望种类 id
     * （`read.js#level` 的 fid 过滤被注释，永远是首个枚举键），`"0"` = 种类名，其余正数字键 = uid → 值。
     */
    fun reputation(el: JsonElement?): ReputationTable? {
        val obj = el as? JsonObject ?: return null
        val first = firstJsEnumerationEntry(obj) ?: return null
        val kind = first.key.toIntOrNull() ?: return null
        val entries = first.value as? JsonObject ?: return ReputationTable(kind, null, emptyMap())
        val values = buildMap {
            entries.forEach { (k, v) ->
                val uid = k.toLongOrNull() ?: return@forEach
                if (uid <= 0) return@forEach
                put(uid, v.asIntOrNull() ?: 0)
            }
        }
        return ReputationTable(
            kind = kind,
            name = entries.get("0")?.asStringOrNull(),
            values = values,
            names = reputationNames(obj),
        )
    }

    /**
     * 提取 `__REPUTATIONS` **全部外层键**的种类名（种类 id → `"0"` 名称），
     * 忽略非整数键、非对象条目与空白名称。
     */
    fun reputationNames(el: JsonElement?): Map<Int, String> {
        val obj = el as? JsonObject ?: return emptyMap()
        return buildMap {
            obj.forEach { (rawKind, entry) ->
                val kind = rawKind.toIntOrNull() ?: return@forEach
                val rec = entry as? JsonObject ?: return@forEach
                val name = rec.get("0")?.asStringOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEach
                // 「用户xxx(uid)的声望」按 uid 派生，不入缓存；展示时按 uid 查用户名拼回。
                if (isUidDerivedReputationName(kind, name)) return@forEach
                put(kind, name)
            }
        }
    }

    /**
     * 取 `for...in` 枚举的第一个键：JS 先按数值升序枚举数组索引键（0..2^32-2 的规范十进制串），
     * 再按插入顺序枚举其他字符串键。kotlinx `JsonObject` 只保留解析顺序，故需显式挑最小索引键；
     * 没有索引键时才取解析顺序首键（与 Web `Object.keys` 完全一致）。
     */
    private fun firstJsEnumerationEntry(obj: JsonObject): Map.Entry<String, JsonElement>? {
        var best: Map.Entry<String, JsonElement>? = null
        var bestIndex = Long.MAX_VALUE
        for (entry in obj.entries) {
            val index = jsArrayIndex(entry.key) ?: continue
            if (index < bestIndex) {
                bestIndex = index
                best = entry
            }
        }
        return best ?: obj.entries.firstOrNull()
    }

    private fun jsArrayIndex(key: String): Long? {
        if (key.isEmpty() || (key.length > 1 && key[0] == '0')) return null
        val n = key.toLongOrNull() ?: return null
        if (n < 0 || n > 4_294_967_294L || n.toString() != key) return null
        return n
    }

    /**
     * `custom_level`：值是**字符串里的裸键 JSON**（`[{r:-21000,n:"妹妹酱"},…]`，升序存）。
     * 必须走 [LooseJson.quoteBareKeys]，不能用整串正则补引号（会破坏字符串内部，见 `LooseJson` Kdoc）。
     * 结果按 rank 降序，方便「从高往低找第一个 value >= rank」。
     *
     * 两个来源都走这里：JSON 形态是 `__F.custom_level` 字符串；HTML 形态是页面里的
     * `__CUSTOM_LEVEL=[{r:100,n:"临时盒饭"},…]` 字面量。
     */
    fun customLevels(raw: String?): List<CustomLevel> {
        val text = raw?.takeIf { it.isNotBlank() } ?: return emptyList()
        val fixed = LooseJson.quoteBareKeys(text)
        val arr = runCatching { json.parseToJsonElement(fixed) as? JsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val name = o.get("n")?.asStringOrNull()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            CustomLevel(rank = o.get("r")?.asIntOrNull() ?: 0, name = name)
        }.sortedByDescending { it.rank }
    }

    /** 解析 `__U` / `setAll` 里的用户表（键能转数字的就是用户，负数是匿名桶）。 */
    fun users(el: JsonObject?): Map<Long, com.nga.webapi.model.NgaUser> {
        el ?: return emptyMap()
        return buildMap {
            el.forEach { (key, value) ->
                val uid = key.toLongOrNull() ?: return@forEach
                runCatching {
                    json.decodeFromJsonElement(com.nga.webapi.model.NgaUser.serializer(), value)
                }.getOrNull()?.let { put(uid, it) }
            }
        }
    }
}

internal fun JsonObject.strAt(index: Int): String = get(index.toString())?.asStringOrNull() ?: ""

internal fun JsonObject.longAt(index: Int): Long? = get(index.toString())?.asLongOrNull()

internal fun JsonElement.asStringOrNull(): String? =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun JsonElement.asLongOrNull(): Long? =
    (this as? JsonPrimitive)?.content?.trim()?.toLongOrNull()

internal fun JsonElement.asIntOrNull(): Int? =
    (this as? JsonPrimitive)?.content?.trim()?.toDoubleOrNull()?.toInt()