package com.nga.next.mmkv

import com.nga.webapi.model.KNOWN_REPUTATION_KIND_NAMES
import com.nga.webapi.model.isUidDerivedReputationName
import com.tencent.mmkv.MMKV
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * 声望种类 id → 名称的本地缓存。
 *
 * 名称来源：
 * 1. 内置已知名称（`61 = N币`）；
 * 2. 随包内置的基线数据（`forum-privilege.json` 的 `kinds`，由 [setBaseline] 注入）；
 * 3. 主题详情 `__U.__REPUTATIONS` 的**全部外层键**（`外层键 -> 对象["0"]`）与权限页 `view_privilege`
 *    观察到的名称，经 [merge] 写入独立 MMKV 覆盖层（新观察值覆盖旧值）。
 *
 * 「用户xxx(uid)的声望」属于按 uid 派生的个人版面声望名，不入库、不缓存；展示时用 uid 查用户名拼回。
 *
 * 独立 MMKV 文件，不与 [SettingsStore] 共享；写入前先读旧缓存合并，避免多来源互相覆盖。
 */
object ReputationKindStore {

    private val kv: MMKV by lazy { MMKV.mmkvWithID(FILE_ID) }

    /** 随包内置的基线种类名（只读），App 启动时由 ForumReputationStore 注入。 */
    @Volatile
    private var baselineNames: Map<Int, String> = emptyMap()

    /** 注入基线种类名（过滤空白名与 uid 派生名），不写入 MMKV。 */
    fun setBaseline(names: Map<Int, String>) {
        baselineNames = names.mapNotNull { (kind, rawName) ->
            val name = rawName.trim()
            when {
                name.isEmpty() -> null
                isUidDerivedReputationName(kind, name) -> null
                else -> kind to name
            }
        }.toMap()
    }

    /** 读取当前种类名缓存：内置已知 + 基线 + 本地观察覆盖（无缓存/坏数据返回空表）。 */
    fun load(): Map<Int, String> = buildMap {
        putAll(KNOWN_REPUTATION_KIND_NAMES)
        putAll(baselineNames)
        putAll(storedNames())
    }

    /** 合并新观察到的种类名：只写入本地覆盖层，trim 并忽略空名与 uid 派生名，新值覆盖旧值。 */
    @Synchronized
    fun merge(observed: Map<Int, String>) {
        val incoming = buildMap {
            observed.forEach { (kind, rawName) ->
                val name = rawName.trim()
                if (name.isNotEmpty() && !isUidDerivedReputationName(kind, name)) put(kind, name)
            }
        }
        if (incoming.isEmpty()) return
        val merged = storedNames().toMutableMap()
        merged.putAll(incoming)
        kv.encode(KEY_NAMES, encodeReputationKindNames(merged))
    }

    /** 查询单个种类名；未缓存返回 null。 */
    fun nameOf(kind: Int): String? = load()[kind]

    private fun storedNames(): Map<Int, String> = decodeReputationKindNames(kv.decodeString(KEY_NAMES))

    private const val FILE_ID = "reputation_kinds"
    private const val KEY_NAMES = "kind_names"
}

private val reputationKindJson = Json { ignoreUnknownKeys = true; isLenient = true }

/** 解析缓存 JSON 对象（`{"61":"N币"}`），忽略非法键、空白值与 uid 派生名。 */
internal fun decodeReputationKindNames(raw: String?): Map<Int, String> {
    if (raw.isNullOrBlank()) return emptyMap()
    val obj = runCatching { reputationKindJson.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        ?: return emptyMap()
    return buildMap {
        obj.forEach { (key, value) ->
            val kind = key.toIntOrNull() ?: return@forEach
            val name = (value as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
            if (!name.isNullOrEmpty() && !isUidDerivedReputationName(kind, name)) put(kind, name)
        }
    }
}

/** 把种类名映射编码成 JSON 对象（跳过 uid 派生名）。 */
internal fun encodeReputationKindNames(names: Map<Int, String>): String =
    buildJsonObject {
        names.forEach { (kind, name) ->
            val trimmed = name.trim()
            if (trimmed.isNotEmpty() && !isUidDerivedReputationName(kind, trimmed)) {
                put(kind.toString(), JsonPrimitive(trimmed))
            }
        }
    }.toString()
