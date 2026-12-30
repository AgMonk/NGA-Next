package com.nga.next.mmkv

import com.tencent.mmkv.MMKV
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * 声望种类 id → 名称的本地缓存。
 *
 * 名称来源是主题详情 `__U.__REPUTATIONS` 的**全部外层键**（`外层键 -> 对象["0"]`），
 * 在加载/解析 JSON 或 HTML 降级主题页时调用 [merge] 累积；点击楼层作者声望时解析
 * `__U[uid].reputation` 逗号串，用 [load] 的映射把种类 id 展示成名称，缺失则回退「声望种类 #ID」。
 *
 * 独立 MMKV 文件，不与 [SettingsStore] 共享；写入前先读旧缓存合并，新观察值覆盖旧值。
 */
object ReputationKindStore {

    private val kv: MMKV by lazy { MMKV.mmkvWithID(FILE_ID) }

    /** 读取当前种类名缓存（无缓存/坏数据返回空表）。 */
    fun load(): Map<Int, String> = decodeReputationKindNames(kv.decodeString(KEY_NAMES))

    /** 合并新观察到的种类名：先读旧缓存，trim 并忽略空名，新值覆盖旧值。 */
    @Synchronized
    fun merge(observed: Map<Int, String>) {
        val incoming = buildMap {
            observed.forEach { (kind, rawName) ->
                val name = rawName.trim()
                if (name.isNotEmpty()) put(kind, name)
            }
        }
        if (incoming.isEmpty()) return
        val merged = load().toMutableMap()
        merged.putAll(incoming)
        kv.encode(KEY_NAMES, encodeReputationKindNames(merged))
    }

    /** 查询单个种类名；未缓存返回 null。 */
    fun nameOf(kind: Int): String? = load()[kind]

    private const val FILE_ID = "reputation_kinds"
    private const val KEY_NAMES = "kind_names"
}

private val reputationKindJson = Json { ignoreUnknownKeys = true; isLenient = true }

/** 解析缓存 JSON 对象（`{"61":"N币"}`），忽略非法键与空白值。 */
internal fun decodeReputationKindNames(raw: String?): Map<Int, String> {
    if (raw.isNullOrBlank()) return emptyMap()
    val obj = runCatching { reputationKindJson.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        ?: return emptyMap()
    return buildMap {
        obj.forEach { (key, value) ->
            val kind = key.toIntOrNull() ?: return@forEach
            val name = (value as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
            if (!name.isNullOrEmpty()) put(kind, name)
        }
    }
}

/** 把种类名映射编码成 JSON 对象。 */
internal fun encodeReputationKindNames(names: Map<Int, String>): String =
    buildJsonObject {
        names.forEach { (kind, name) ->
            if (name.isNotBlank()) put(kind.toString(), JsonPrimitive(name.trim()))
        }
    }.toString()
