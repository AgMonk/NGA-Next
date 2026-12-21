package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.requireOk
import com.nga.webapi.model.TopicListPage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 搜索门面（11.1–11.6）：
 * - 搜贴：`TopicListApi.search`（thread.php?key=，content 位 4/5/8，fid/stid 互斥，410=无结果）；
 * - 搜版面：`ForumApi.search`（forum.php?key=&__output=11，UTF-8，100 项上限）；
 * - 搜人：UID 纯数字直接用（不做反查），用户名走 [resolveUidByUsername]
 *   （`ucp get&username=`，**只能取 uid**——返回的 username 字段被服务端匿名化为 `UID<uid>`）。
 */
class SearchApi(
    private val client: NgaClient,
    private val topicListApi: TopicListApi = TopicListApi(client),
    private val forumApi: ForumApi = ForumApi(client),
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = false; coerceInputValues = true }

    /** 搜贴（参数语义见 [TopicListApi.search]）。 */
    suspend fun topics(
        key: String,
        content: Int = 4,
        fids: List<Long>? = null,
        stid: Long? = null,
        onlyDigest: Boolean = false,
        page: Int = 1,
    ): TopicListPage = topicListApi.search(key, content, fids, stid, onlyDigest, page)

    /** 搜版面（`ForumApi.md` 实测形态；`relevance` 是 double、合集条目 stid != 0）。 */
    suspend fun forums(key: String, page: Int? = null) = forumApi.search(key, page)

    /**
     * 用户名 → uid（11.4/11.6）。需登录态；失败原样上抛由 UI 展示。
     *
     * 实测形态（2026-12-14，`username=Demonsist`）：`data` 是**数组** `[{uid:…,username:"Demonsist",…}]`，
     * 用户名原样回显（没有此前文档推测的匿名化）；老版本返回单对象的情况一并兼容。
     */
    suspend fun resolveUidByUsername(username: String): Long {
        val raw = client.getRaw(
            "/nuke.php",
            params = mapOf(
                "__lib" to "ucp",
                "__act" to "get",
                "username" to username,
                "__output" to "11",
                "__inchst" to "UTF8",
            ),
            decode = DecodeMode.UTF8,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        val node = (env.data ?: env.array?.firstOrNull()) as? kotlinx.serialization.json.JsonObject
            ?: throw NgaApiException.ParseError("ucp get user")
        val uid = node["uid"]?.jsonPrimitive?.content?.toLongOrNull()
            ?: throw NgaApiException.ParseError("ucp get 未返回 uid：$raw")
        return uid
    }

    /**
     * 正文 `[@xxx]` 提及的目标解析（用户中心入口）。
     *
     * 规则（用户要求 2026-12-21）：@ 后面是纯数字时**优先按用户名**反查；
     * 用户名不存在时再按 **uid** 处理。非纯数字且查不到 → null。
     */
    suspend fun resolveUserByNameOrUid(rawName: String): Long? {
        val name = rawName.trim()
        if (name.isEmpty()) return null
        runCatching { resolveUidByUsername(name) }.getOrNull()?.let { return it }
        return uidFallbackOf(name)
    }

    companion object {
        /** `[@]` 纯数字回退为 uid 的目标值；非纯数字 / 0 返回 null。 */
        fun uidFallbackOf(raw: String): Long? {
            val t = raw.trim()
            if (t.isEmpty() || !t.all { it in '0'..'9' }) return null
            return t.toLongOrNull()?.takeIf { it > 0L }
        }
    }
}
