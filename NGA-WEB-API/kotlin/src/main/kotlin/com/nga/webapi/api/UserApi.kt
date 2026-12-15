package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.UcpUserHtml
import com.nga.webapi.core.requireOk
import com.nga.webapi.model.OldName
import com.nga.webapi.model.TopicListPage
import com.nga.webapi.model.TopicSummary
import com.nga.webapi.model.UserDetail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 用户中心（8.1–8.8 概要 / 8.5 曾用名 / 8.9 主题 / 8.17 回复）。
 *
 * 契约要点（`UserApi.md` 实测）：
 * - `ucp get` 必须带 `User-Agent: NGA_WP_JW`（NgaClient 固定注入），浏览器 UA 下
 *   username 被匿名化成 `UID<uid>` 且缺字段；**该端点限流约 8 次/90s**，用户中心单次
 *   请求可控，逐楼批量查询属另一场景（页面域，走 `func=ucp` HTML 形态）；
 * - `__output=11` 为 UTF-8 JSON（`8` 是 GBK），均有效；
 * - 曾用名 `ucp oldname&__output=11` 返回 `[[{time,username}]]` 两层数组，
 *   未改名用户返回空数组不报错；`usernameChanged == 0` 时**不要**发这个请求
 *   （省一次 ucp 限流窗口）；
 * - 用户主题/回复列表是 `thread.php?authorid=`（+`searchpost=1`），结构与 TopicListApi #1 同构。
 */
class UserApi(private val client: NgaClient) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    /** 用户概要（8.1/8.2/8.3/8.6/8.8 的数据源）。 */
    suspend fun info(uid: Long): UserDetail = withContext(Dispatchers.IO) {
        val raw = client.getRaw(
            PATH,
            params = mapOf(
                "__lib" to "ucp",
                "__act" to "get",
                "uid" to uid.toString(),
                "__output" to "11",
                "__inchst" to "UTF8",
            ),
            decode = DecodeMode.UTF8,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        // `__output=11` 下 data 是**数组** `[{...}]`（`__output=8` 才是数字键对象 `{"0":{...}}`）；
        // objectAt 两种形态都吃得下，直接取 data 是对象会在这里炸（实测 2026-12-14）。
        val user = env.objectAt(0) ?: throw NgaApiException.ParseError("ucp get 缺 data[0]：$raw")
        val detail = runCatching { json.decodeFromString(UserDetail.serializer(), user.toString()) }
            .getOrNull() ?: throw NgaApiException.ParseError("UserDetail 解析失败：$raw")
        if (detail.uid == 0L) throw NgaApiException.ParseError("用户不存在（uid=0）：$raw")
        detail
    }

    /**
     * 7.7 轻量 IP 属地（省级）：只取 `ipLoc`，供主题页逐楼展示。
     *
     * 走 **HTML 形态** `nuke.php?func=ucp&uid=`（`UserApi.md` §4 实测）：该端点**不受**
     * `ucp get` 的 8 次/90s 限流（30 次无间隔连发全 200），代价是响应约 12KB（JSON 形态 952B）。
     * 页面缺 `__UCPUSER`（异常页/游客化）时回退 JSON 形态 [info]——那条会吃限流，只能作兜底，
     * 逐楼批量查询不要走它；调用方仍需自行串行 + 内存缓存（`data/IpLocationStore.kt`）。
     *
     * @return 省级名（如 `广西`）；无属地数据或查询失败返回 null
     */
    suspend fun ipLocation(uid: Long): String? = withContext(Dispatchers.IO) {
        if (uid <= 0) return@withContext null
        val fromHtml = runCatching {
            val html = client.getRaw(
                PATH,
                params = mapOf("func" to "ucp", "uid" to uid.toString()),
                decode = DecodeMode.GB18030,
            )
            UcpUserHtml.extract(html)
                ?.let { runCatching { json.parseToJsonElement(it) }.getOrNull() }
                .let { it as? JsonObject }
                ?.get("ipLoc")
                ?.let { (it as? JsonPrimitive)?.content }
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
        fromHtml ?: runCatching { info(uid).ipLoc.takeIf { it.isNotBlank() } }.getOrNull()
    }

    /**
     * 曾用名（8.5）。`usernameChanged == 0` 的用户调用前应先判（见 [UserDetail.usernameChanged]），
     * 避免白吃一次 ucp 限流。
     */
    suspend fun oldNames(uid: Long): List<OldName> = withContext(Dispatchers.IO) {
        val raw = client.postRaw(
            PATH,
            params = mapOf(
                "__lib" to "ucp",
                "__act" to "oldname",
                "__output" to "11",
                "__inchst" to "UTF8",
            ),
            form = mapOf("uid" to uid.toString()),
            decode = DecodeMode.UTF8,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        // 两层数组：外层按 uid 分组，内层是该用户的曾用名；空数组=没改过名
        val arr = env.array ?: env.element?.let { runCatching { it.jsonArray }.getOrNull() }
        arr?.firstOrNull()
            ?.let { group -> runCatching { group.jsonArray }.getOrNull() }
            .orEmpty()
            .mapNotNull { el ->
                runCatching { json.decodeFromString(OldName.serializer(), el.toString()) }.getOrNull()
            }
    }

    /** 用户发布的主题（8.9）：`thread.php?authorid=<UID>`。 */
    suspend fun userTopics(uid: Long, page: Int = 1): TopicListPage =
        listPage(mapOf("authorid" to uid.toString(), "page" to page.toString()))

    /** 用户回复过的主题（8.17）：`thread.php?searchpost=1&authorid=<UID>`。 */
    suspend fun userReplies(uid: Long, page: Int = 1): TopicListPage =
        listPage(mapOf("searchpost" to "1", "authorid" to uid.toString(), "page" to page.toString()))

    /**
     * 最近主题（8.11）：`nuke.php?__lib=load_topic&__act=load_topic_by_uid&uid=<UID>&__output=11`。
     *
     * 契约（2026-12-14 实测，`UserApi.md` §6 的形态描述需按本节修正）：
     * - `data` 是**数字键对象** `{"0":{…},"1":{…}}`，不是文档里的两层数组；该端点也没有
     *   `__T/__ROWS/__F` 外壳，所以不能走 [listPage]；
     * - 条目字段 `tid/fid/subject/type/postdate/quote_from/authorid/recommend`，其中 **`recommend`
     *   是字符串** `"recommend"`（不是数字）→ 不能用 [TopicSummary] 的严格反序列化，逐字段取值；
     * - 无作者名字段（只有 `authorid`）→ `author` 留空，UI 侧走 [TopicSummary.displayAuthor] 的
     *   `UID<authorid>` 形态；
     * - `page` 参数无效（整份返回，官方前端只截前 11 条），故本方法不分页；
     * - 缺 `uid` 回 `{"error":["参数错误"]}`，匿名 Cookie 回空 `data` 不报错。
     */
    suspend fun recentTopics(uid: Long): List<TopicSummary> = withContext(Dispatchers.IO) {
        val raw = client.getRaw(
            PATH,
            params = mapOf(
                "__lib" to "load_topic",
                "__act" to "load_topic_by_uid",
                "uid" to uid.toString(),
                "__output" to "11",
            ),
            decode = DecodeMode.UTF8,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        // 两形态（同一端点会按用户/缓存状态切换，2026-12-14 实测）：
        //   A `{"data":{"0":{…},"1":{…}}}`             —— data 直接是数字键对象
        //   B `{"data":[{"1":{…},"2":{…}}]}`          —— data 是数组，首个元素才是数字键对象
        // B 形态下 `env.data` 为 null（element 是 JsonArray），只取 A 会静默返回空列表。
        val data = env.data ?: (env.array?.firstOrNull() as? JsonObject)
            ?: return@withContext emptyList()
        data.values
            .mapNotNull { (it as? JsonObject)?.let(::recentTopicOf) }
            .sortedWith(compareByDescending<TopicSummary> { it.postdate })
    }

    /** 单个最近主题条目：字段逐个取，`recommend` 是字符串会炸严格反序列化。 */
    private fun recentTopicOf(o: JsonObject): TopicSummary? {
        fun text(key: String): String? = (o[key] as? JsonPrimitive)?.content
        val tid = text("tid")?.toLongOrNull() ?: return null
        if (tid == 0L) return null
        return TopicSummary(
            tid = tid,
            fid = text("fid")?.toLongOrNull() ?: 0,
            subject = text("subject").orEmpty(),
            type = text("type")?.toIntOrNull() ?: 0,
            postdate = text("postdate")?.toLongOrNull() ?: 0,
            quoteFrom = text("quote_from")?.toLongOrNull() ?: 0,
            // 该端点不带作者名，只有 authorid；这个列表本身就是「某人的主题」，
            // 行内作者必然等于被查看者 → `author` 留空，UI 侧按空作者隐藏该列。
            authorid = text("authorid").orEmpty(),
        )
    }

    private suspend fun listPage(extra: Map<String, String>): TopicListPage = withContext(Dispatchers.IO) {
        val params = buildMap {
            putAll(extra)
            put("__output", "11")
            put("__inchst", "UTF8")
        }
        val raw = client.getRaw(TOPIC_PATH, params, DecodeMode.UTF8)
        val env = Envelope.parse(raw).requireOk(raw)
        val data = env.data ?: throw NgaApiException.ParseError("authorid list data")
        val rawItems = data["__T"]?.let { el -> runCatching { el.jsonArray }.getOrNull() }.orEmpty()
        val items = rawItems.mapNotNull { el ->
            runCatching { json.decodeFromString(TopicSummary.serializer(), el.toString()) }.getOrNull()
        }
        TopicListPage(
            items = items,
            totalRows = data["__ROWS"]?.jsonPrimitive?.content?.toIntOrNull() ?: items.size,
            rowsPage = data["__T__ROWS_PAGE"]?.jsonPrimitive?.content?.toIntOrNull()
                ?: data["__T__ROWS"]?.jsonPrimitive?.content?.toIntOrNull()
                ?: items.size,
            page = extra["page"]?.toIntOrNull() ?: 1,
            rawRowCount = rawItems.size,
            // `authorid` / `searchpost` 场景 `__F` 与 `__CU` 也是**空数组** `[]`（与搜索、收藏夹同，
            // 2026-12-14 真机「主题」tab 报 JsonArray is not a JsonObject）。
            forumName = (data["__F"] as? JsonObject)?.get("name")?.jsonPrimitive?.content,
            currentUid = (data["__CU"] as? JsonObject)?.get("uid")?.jsonPrimitive?.content?.toLongOrNull(),
        )
    }

    private companion object {
        const val PATH = "/nuke.php"
        const val TOPIC_PATH = "/thread.php"
    }
}
