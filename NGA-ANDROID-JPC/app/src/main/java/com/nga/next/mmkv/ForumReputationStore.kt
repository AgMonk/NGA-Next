package com.nga.next.mmkv

import android.content.Context
import com.nga.webapi.model.ForumReputationInfo
import com.nga.webapi.model.ForumReputationRequirement
import com.nga.webapi.model.isUidDerivedReputationName
import com.tencent.mmkv.MMKV
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** 声望种类关联的版面入口（名称缺失时兜底 `版面 #fid`）。 */
data class ForumReputationRef(
    val fid: Long,
    val name: String,
)

/** 随包内置的基线数据：`forum-privilege.json` 解析结果（只读兜底）。 */
internal data class ForumPrivilegeBaseline(
    val kinds: Map<Int, String>,
    val forums: Map<Long, List<ForumReputationRequirement>>,
    val forumNames: Map<Long, String> = emptyMap(),
)

/**
 * 版面「发布主题所需声望门槛」缓存。
 *
 * - 基线：随包 assets `forum-privilege.json`（由 GitHub Actions 每周扫描同步入仓，Gradle 构建时从
 *   `NGA-WEB-API/data/forum-privilege.json` 复制进 assets），应用升级即可更新；
 * - 覆盖层：打开某版权限弹窗 `view_privilege` 成功后，解析「可以发布主题」段写入独立 MMKV
 *   文件 `forum_reputation`（同一 fid 新观察值覆盖旧值，空列表也会覆盖以反映门槛被取消）；
 * - 读取时覆盖层优先、基线兜底；同时把权限页观察到的非派生种类名并入 [ReputationKindStore]。
 */
object ForumReputationStore {

    private const val FILE_ID = "forum_reputation"
    private const val KEY_OBSERVED = "observed_requirements"
    private const val ASSET_NAME = "forum-privilege.json"

    private val kv: MMKV by lazy { MMKV.mmkvWithID(FILE_ID) }

    @Volatile
    private var baseline: ForumPrivilegeBaseline = ForumPrivilegeBaseline(emptyMap(), emptyMap())

    @Volatile
    private var initialized = false

    @Volatile
    private var kindForumIndex: Map<Int, List<ForumReputationRef>>? = null

    /** App 启动时调用：读取 assets 基线并注入种类名兜底。缺失/坏数据不影响启动。 */
    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val raw = runCatching {
                context.applicationContext.assets.open(ASSET_NAME)
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
            }.getOrNull()
            val parsed = decodeForumPrivilegeBaseline(raw)
            baseline = parsed
            kindForumIndex = null
            ReputationKindStore.setBaseline(parsed.kinds)
            initialized = true
        }
    }

    /**
     * 记录一次权限页观察结果：合并种类名到 [ReputationKindStore]，并把发布主题门槛写入覆盖层。
     * 空门槛列表同样写入（覆盖基线，表示该版当前没有声望门槛）。
     */
    @Synchronized
    fun remember(fid: Long, info: ForumReputationInfo) {
        if (fid == 0L) return
        if (info.kindNames.isNotEmpty()) {
            runCatching { ReputationKindStore.merge(info.kindNames) }
        }
        val current = decodeObservedRequirements(kv.decodeString(KEY_OBSERVED)).toMutableMap()
        current[fid] = info.requirements
        kv.encode(KEY_OBSERVED, encodeObservedRequirements(current))
        kindForumIndex = null
    }

    /** 查询版面发布主题所需的声望门槛（覆盖层优先，基线兜底；都没有返回空列表）。 */
    fun requirementsOf(fid: Long): List<ForumReputationRequirement> {
        val observed = runCatching { decodeObservedRequirements(kv.decodeString(KEY_OBSERVED)) }
            .getOrDefault(emptyMap())
        observed[fid]?.let { return it }
        return baseline.forums[fid].orEmpty()
    }

    /**
     * 按声望种类反查涉及的版面（覆盖层优先、基线兜底的有效门槛）。
     * 同 kind 下 fid 去重升序；版面名取基线 `forumNames`，缺失兜底 `版面 #fid`。
     */
    @Synchronized
    fun forumsOfKind(kind: Int): List<ForumReputationRef> {
        val cached = kindForumIndex
        if (cached != null) return cached[kind].orEmpty()
        val observed = runCatching { decodeObservedRequirements(kv.decodeString(KEY_OBSERVED)) }
            .getOrDefault(emptyMap())
        val built = buildKindForumIndex(baseline, observed)
        kindForumIndex = built
        return built[kind].orEmpty()
    }

    /** 仅用于测试/诊断：当前内存基线。 */
    internal fun baselineForDebug(): ForumPrivilegeBaseline = baseline
}

/** 按有效门槛（覆盖层优先、基线兜底）构建 `kind -> 版面入口` 反向索引。 */
internal fun buildKindForumIndex(
    baseline: ForumPrivilegeBaseline,
    observed: Map<Long, List<ForumReputationRequirement>>,
): Map<Int, List<ForumReputationRef>> {
    val fids = (baseline.forums.keys + observed.keys).sorted()
    val byKind = linkedMapOf<Int, MutableSet<Long>>()
    fids.forEach { fid ->
        val reqs = if (observed.containsKey(fid)) observed[fid].orEmpty() else baseline.forums[fid].orEmpty()
        reqs.forEach { req ->
            byKind.getOrPut(req.kind) { linkedSetOf() }.add(fid)
        }
    }
    return byKind.mapValues { (_, fidSet) ->
        fidSet.sorted().map { fid ->
            val name = baseline.forumNames[fid]?.trim().orEmpty().ifEmpty { "版面 #$fid" }
            ForumReputationRef(fid, name)
        }
    }
}

private val forumPrivilegeJson = Json { ignoreUnknownKeys = true; isLenient = true }

/** 解析基线 JSON（`{"kinds":{"61":"N币"},"forums":{"-61285727":[[91,-500],[-61285727,0]]}}`）。 */
internal fun decodeForumPrivilegeBaseline(raw: String?): ForumPrivilegeBaseline {
    if (raw.isNullOrBlank()) return ForumPrivilegeBaseline(emptyMap(), emptyMap())
    val root = runCatching { forumPrivilegeJson.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        ?: return ForumPrivilegeBaseline(emptyMap(), emptyMap())

    val kinds = buildMap {
        val obj = root["kinds"] as? JsonObject ?: return@buildMap
        obj.forEach { (key, value) ->
            val kind = key.toIntOrNull() ?: return@forEach
            val name = runCatching { value.jsonPrimitive.takeIf { it.isString }?.content }.getOrNull()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: return@forEach
            if (!isUidDerivedReputationName(kind, name)) put(kind, name)
        }
    }

    val forums = buildMap {
        val obj = root["forums"] as? JsonObject ?: return@buildMap
        obj.forEach { (key, value) ->
            val fid = key.toLongOrNull() ?: return@forEach
            val array = value as? JsonArray ?: return@forEach
            put(fid, decodeRequirementArray(array))
        }
    }

    val forumNames = buildMap {
        val obj = root["forumNames"] as? JsonObject ?: return@buildMap
        obj.forEach { (key, value) ->
            val fid = key.toLongOrNull() ?: return@forEach
            if (fid == 0L) return@forEach
            val name = runCatching { value.jsonPrimitive.takeIf { it.isString }?.content }.getOrNull()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: return@forEach
            put(fid, name)
        }
    }
    return ForumPrivilegeBaseline(kinds, forums, forumNames)
}

/** 解析 MMKV 覆盖层 `{"fid":[[kind,threshold],...]}`；坏数据返回空表。 */
internal fun decodeObservedRequirements(raw: String?): Map<Long, List<ForumReputationRequirement>> {
    if (raw.isNullOrBlank()) return emptyMap()
    val root = runCatching { forumPrivilegeJson.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        ?: return emptyMap()
    return buildMap {
        root.forEach { (key, value) ->
            val fid = key.toLongOrNull() ?: return@forEach
            val array = value as? JsonArray ?: return@forEach
            put(fid, decodeRequirementArray(array))
        }
    }
}

/** 编码 MMKV 覆盖层（按 fid 排序，稳定输出）。 */
internal fun encodeObservedRequirements(
    observed: Map<Long, List<ForumReputationRequirement>>,
): String = buildJsonObject {
    observed.keys.sorted().forEach { fid ->
        val reqs = observed[fid].orEmpty()
        put(
            fid.toString(),
            buildJsonArray {
                reqs.forEach { req ->
                    add(
                        buildJsonArray {
                            add(JsonPrimitive(req.kind))
                            add(JsonPrimitive(req.threshold))
                        },
                    )
                }
            },
        )
    }
}.toString()

private fun decodeRequirementArray(array: JsonArray): List<ForumReputationRequirement> =
    array.mapNotNull { entry ->
        val pair = entry as? JsonArray ?: return@mapNotNull null
        if (pair.size < 2) return@mapNotNull null
        val kind = runCatching { pair[0].jsonPrimitive.content.toIntOrNull() }.getOrNull() ?: return@mapNotNull null
        val threshold = runCatching { pair[1].jsonPrimitive.content.toIntOrNull() }.getOrNull() ?: return@mapNotNull null
        ForumReputationRequirement(kind, threshold)
    }

/** 编码测试辅助：可编码任意 baseline 形态。 */
internal fun encodeForumPrivilegeBaselineForTest(baseline: ForumPrivilegeBaseline): String =
    buildJsonObject {
        put(
            "kinds",
            buildJsonObject {
                baseline.kinds.toSortedMap().forEach { (kind, name) ->
                    put(kind.toString(), JsonPrimitive(name))
                }
            },
        )
        put(
            "forums",
            buildJsonObject {
                baseline.forums.keys.sorted().forEach { fid ->
                    put(
                        fid.toString(),
                        buildJsonArray {
                            baseline.forums[fid].orEmpty().forEach { req ->
                                add(
                                    buildJsonArray {
                                        add(JsonPrimitive(req.kind))
                                        add(JsonPrimitive(req.threshold))
                                    },
                                )
                            }
                        },
                    )
                }
            },
        )
        put(
            "forumNames",
            buildJsonObject {
                baseline.forumNames.toSortedMap().forEach { (fid, name) ->
                    put(fid.toString(), JsonPrimitive(name))
                }
            },
        )
    }.toString()
