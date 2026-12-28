package com.nga.next.data.remote

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray

/** 远端资源容错 JSON：忽略未知字段、宽松解析、缺失值给默认，口径同仓库其它解析器。 */
internal val remoteAssetJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    encodeDefaults = true
}

/** 分类合集序列化器（索引缓存的落盘 / 回读共用）。 */
private val categoryListSerializer = ListSerializer(ThirdPartyEmoteCategory.serializer())

/**
 * 第三方表情仓库（15.7，gitee `AgMonk/nga-common-asset`）。
 *
 * 链路（对齐 web-vite `api/thirdPartyEmote.ts`）：
 *  1. `emotes/url.json`：分类 JSON 绝对地址字符串数组；
 *  2. 各分类 JSON：`{name, groups:[{author,name,data:[{img,name?}]}]}`，
 *     `img` 是 NGA 附件相对路径（`./mon_xxx`），交 `NgaImageUrl.direct` 归一直连。
 *
 * 降级底线（断网 / 404 / 解析坏 JSON 都不许白屏）：
 *  - 未过期缓存命中 → 直接用缓存；
 *  - 远端失败 → 过期快照兜底；冷启动无缓存 → 空表；
 *  - 官方表情表（`Smiles`）与本仓库互不依赖，第三方只是少一组候选，主链路照常渲染。
 */
class ThirdPartyEmoteRepository(
    private val fetcher: RemoteAssetFetcher,
    private val cache: RemoteJsonCache,
    private val indexUrl: String = RemoteAssetConfig.EMOTE_INDEX_URL,
) {

    /**
     * 拉取全部分类（缓存优先，失败静默回退）。
     *
     * @param force 跳过缓存直拉；拉取失败仍回退过期快照 / 空表，不抛异常
     */
    suspend fun load(force: Boolean = false): List<ThirdPartyEmoteCategory> {
        if (!force) {
            cache.hit(KEY_INDEX)?.let { return decodeCategories(it.serialized) }
        }
        val fetched = runCatching { fetchAll() }.getOrElse { emptyList() }
        if (fetched.isNotEmpty()) return fetched
        // 远端 / 解析失败：过期快照兜底；冷启动无缓存 → 空表
        return cache.readExpired(KEY_INDEX)
            ?.let { decodeCategories(it.serialized) }
            .orEmpty()
    }

    /** 索引 + 各分类串行拉取；任一环节失败返回空表（由调用方兜底）。 */
    private suspend fun fetchAll(): List<ThirdPartyEmoteCategory> {
        val indexOutcome = fetcher.fetch(indexUrl, ifNoneMatch = null)
        val indexBody = (indexOutcome as? FetchOutcome.Ok)?.body ?: return emptyList()
        val urls = parseEmoteIndex(indexBody).mapNotNull { normalizeEmoteUrl(it) }
        if (urls.isEmpty()) return emptyList()

        val categories = urls.mapNotNull { url ->
            when (val out = fetcher.fetch(url, ifNoneMatch = null)) {
                is FetchOutcome.Ok -> parseEmoteCategory(out.body)
                FetchOutcome.NotModified,
                is FetchOutcome.Failed -> null
            }
        }.filter { it.name.isNotBlank() || it.groups.isNotEmpty() }

        if (categories.isEmpty()) return emptyList()
        cache.put(
            KEY_INDEX,
            remoteAssetJson.encodeToString(categoryListSerializer, categories),
        )
        return categories
    }

    companion object {
        const val KEY_INDEX = "third_party_emote_index"
    }
}

/**
 * 解析索引 JSON：字符串数组 → 去空白后的 URL 列表。
 *
 * 非字符串元素、坏 JSON 一律忽略，返回空列表（不抛异常）；
 * 具体地址归一在 [normalizeEmoteUrl] 处理。
 */
fun parseEmoteIndex(json: String): List<String> = runCatching {
    remoteAssetJson.parseToJsonElement(json).jsonArray
        .mapNotNull { element -> element.asPlainString() }
        .map { it.trim() }
        .filter { it.isNotEmpty() }
}.getOrElse { emptyList() }

/** 解析单个分类 JSON；结构非法 / 空分类返回 null。 */
fun parseEmoteCategory(json: String): ThirdPartyEmoteCategory? = runCatching {
    val category = remoteAssetJson.decodeFromString(ThirdPartyEmoteCategory.serializer(), json)
    if (category.name.isBlank() && category.groups.isEmpty()) null else category
}.getOrNull()

/** 解码缓存里的分类合集；坏缓存返回空列表（不抛异常）。 */
fun decodeCategories(serialized: String): List<ThirdPartyEmoteCategory> = runCatching {
    remoteAssetJson.decodeFromString(categoryListSerializer, serialized)
}.getOrElse { emptyList() }

/**
 * 分类 URL 归一：
 *  - `https://gitee.com/<owner>/<repo>/raw/<branch>/<path>` → 直连 raw 主机；
 *  - `https://raw.giteeusercontent.com/...` 原样保留；
 *  - 协议相对 `//gitee.com/...` 补 `https:`；`http://` 升 `https://`；
 *  - 空白 / 非 http(s) 方案 / 缺段 → null（调用方丢弃该条，不拼半截地址）。
 *
 * 出处：`00-conventions.md` §9.47 第 4 点，raw 主机路径与 gitee.com raw 同形。
 */
fun normalizeEmoteUrl(raw: String): String? {
    val trimmed = raw.trim().removeSuffix("/")
    if (trimmed.isEmpty()) return null

    val scheme = when {
        trimmed.startsWith("https://", ignoreCase = true) -> "https://"
        trimmed.startsWith("http://", ignoreCase = true) -> "https://"
        trimmed.startsWith("//") -> "https://"
        else -> return null
    }
    val rest = trimmed.removePrefix("https://").removePrefix("http://").removePrefix("//")
    val parts = rest.split('/')
    val host = parts.firstOrNull()?.lowercase().orEmpty()
    if (host.isEmpty()) return null

    when (host) {
        "gitee.com" -> {
            val owner = parts.getOrNull(1).orEmpty()
            val repo = parts.getOrNull(2).orEmpty()
            // gitee 的 raw 链接有两种写法：`/<owner>/<repo>/raw/<branch>/<path>`（页面上的「原始数据」）
            // 与 `/<owner>/<repo>/<branch>/<path>`。第 4 段是字面量 `raw` 时跳过它再取分支，
            // 否则会把 `raw` 当分支名、拼出 `raw/raw/master/...`（曾真出一遍，单测抓出）。
            val rawMarker = parts.getOrNull(3)?.lowercase() == "raw"
            val branchIndex = if (rawMarker) 4 else 3
            val branch = parts.getOrNull(branchIndex).orEmpty()
            val path = parts.drop(branchIndex + 1).joinToString("/")
            if (owner.isBlank() || repo.isBlank() || branch.isBlank() || path.isBlank()) return null
            return "https://raw.giteeusercontent.com/$owner/$repo/raw/$branch/$path"
        }
        "raw.giteeusercontent.com" -> return scheme + rest
        else -> return scheme + rest
    }
}

/** 取 JSON 元素的纯字符串值；数字 / 布尔 / 对象 / 数组都不当作 URL。 */
private fun JsonElement.asPlainString(): String? =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content
