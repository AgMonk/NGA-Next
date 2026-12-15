package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.requireOk
import com.nga.webapi.model.TopicListPage
import com.nga.webapi.model.TopicSummary
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** 主题列表排序（`forum.js:169-185`）：按发布时间 / 按最后回复，均为降序。 */
enum class TopicOrder(val value: String) {
    POST_DATE_DESC("postdatedesc"),
    LAST_POST_DESC("lastpostdesc"),
}

/**
 * 版面主题列表（`TopicListApi.md` §1）。
 *
 * 请求形态：`GET /thread.php?fid=&page=&order_by=&__output=11&__inchst=UTF8`。
 * `__output=11` 必带——不带会回整页 HTML（`[实测]` 两种形态都是 200，只能靠响应体判断）。
 */
class TopicListApi(private val client: NgaClient) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        // NGA 会把 `topic_misc` / `icon` 这类字段直接给 null，默认值要能兜住，
        // 否则整行 decode 失败被 mapNotNull 悄悄丢掉（实测 39 行只剩 5 行）。
        coerceInputValues = true
    }

    /**
     * @param page 从 1 开始
     * @param orderBy 为空时用版面默认排序（不传 `order_by`）
     * @param digestOnly 仅精华（`RecommendApi.md` §2 `forumRecommend`）：`recommend=1`，
     *   官方另带 `order_by=postdatedesc&admin=1`，实测 `admin=1` 可省略。
     */
    suspend fun forumList(
        fid: Long,
        page: Int = 1,
        orderBy: TopicOrder? = null,
        digestOnly: Boolean = false,
    ): TopicListPage {
        val params = buildMap {
            put("fid", fid.toString())
            put("page", page.toString())
            orderBy?.let { put("order_by", it.value) }
            if (digestOnly) put("recommend", "1")
        }
        return parsePage(request(params), page)
    }

    /**
     * 合集主题列表（`thread.php?stid=`）。
     *
     * 合集**只能**用 `stid=` 定位：`fid=t<stid>` 报「2048:参数错误 (fid)」、`fid=<stid>` 报
     * 「56:版面ID不存在」（`00-conventions.md` §9.23.1）。实测 `stid=47206901` 返回 37 项、
     * `__F.name` 是合集名。
     */
    suspend fun collectionList(
        stid: Long,
        page: Int = 1,
        orderBy: TopicOrder? = null,
        digestOnly: Boolean = false,
    ): TopicListPage {
        val params = buildMap {
            put("stid", stid.toString())
            put("page", page.toString())
            orderBy?.let { put("order_by", it.value) }
            // 合集没有 `recommend` 语义：官方 `common.js:166-168 digest(fid,stid)` 的
            // stid 分支是 `key=&content=36&stid=`（`TopicListApi.md` §11）
            if (digestOnly) {
                put("key", "")
                put("content", CONTENT_DIGEST)
            }
        }
        return parsePage(request(params), page)
    }

    /**
     * 主题搜索（`TopicListApi.md` §3 / §3.1 实测）。
     *
     * @param key 关键词
     * @param content 范围位：4=标题、5=标题+正文（1|4）、8=回复正文；官方三按钮即 4/5/8
     * @param fids 多版面（≤5 个，逗号连接）；**与 [stid] 互斥**——同传时 stid 被静默忽略
     * @param stid 单合集独占（不能与 fids 混用，合集 id 不得塞进 fid 列表）
     * @param onlyDigest 仅精华（位 32 + recommend=1，与 content 可叠加）
     *
     * 无结果时服务端回 HTTP 410 + `2048:没有符合条件的结果`——[NgaApiException.NoResult]
     * 会被抛出，调用方按「无结果」态展示官方文案，不当失败。
     */
    suspend fun search(
        key: String,
        content: Int = 4,
        fids: List<Long>? = null,
        stid: Long? = null,
        onlyDigest: Boolean = false,
        page: Int = 1,
    ): TopicListPage {
        require(fids == null || fids.size <= 5) { "官方搜索一次最多 5 个版面（commonSpec.js:1215）" }
        val params = buildMap {
            put("key", key)
            put("content", content.toString())
            fids?.takeIf { it.isNotEmpty() }?.let { put("fid", it.joinToString(",")) }
            stid?.let { put("stid", it.toString()) }
            if (onlyDigest) {
                put("recommend", "1")
                put("content", ((content or 32)).toString())
            }
            put("page", page.toString())
        }
        return parsePage(request(params), page)
    }

    private suspend fun request(extra: Map<String, String>): String {
        val params = buildMap {
            putAll(extra)
            put("__output", "11")
            put("__inchst", "UTF8")
        }
        return client.getRaw(PATH, params, DecodeMode.UTF8)
    }

    private fun parsePage(raw: String, page: Int): TopicListPage {
        val env = Envelope.parse(raw).requireOk(raw)
        val data = env.data ?: throw NgaApiException.ParseError("thread data")

        // page 超出可翻页深度时服务端直接给 `__T: null`（实测 page=300），
        // 这里当成空页而不是解析失败——调用方靠 rawRowCount == 0 判定到底。
        // `__output=8` 的 `__T` 是数字键对象（web-vite `normalizeTopicRows` 同款归一），
        // 两种形态都要能读，否则合集精华这类走 8 的请求会被判成空页。
        val rawItems = data["__T"]?.let { el ->
            runCatching { el.jsonArray }.getOrElse { (el as? JsonObject)?.values?.toList().orEmpty() }
        }.orEmpty()
        val items = rawItems.mapNotNull { el ->
            runCatching { json.decodeFromJsonElement(TopicSummary.serializer(), el) }.getOrNull()
        }

        // `__F` 在搜索/收藏夹响应里是**空数组 `[]`**（2026-12-14 实测），直接 `jsonObject`
        // 会抛 `Element class JsonArray is not a JsonObject`，把整页结果变成一条看不懂的错误。
        val forum = data["__F"] as? JsonObject
        val cu = data["__CU"] as? JsonObject
        return TopicListPage(
            items = items,
            totalRows = data["__ROWS"]?.jsonPrimitive?.content?.toIntOrNull() ?: items.size,
            rowsPage = data["__T__ROWS_PAGE"]?.jsonPrimitive?.content?.toIntOrNull()
                ?: data["__T__ROWS"]?.jsonPrimitive?.content?.toIntOrNull()
                ?: items.size,
            page = page,
            rawRowCount = rawItems.size,
            forumName = forum?.get("name")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() },
            currentUid = cu?.get("uid")?.jsonPrimitive?.content?.toLongOrNull(),
        )
    }

    private companion object {
        const val PATH = "/thread.php"

        /** 合集精华区 `content` 位组合：`32`（仅精华）| `4`（标题），官方固定 `36`。 */
        const val CONTENT_DIGEST = "36"
    }
}
