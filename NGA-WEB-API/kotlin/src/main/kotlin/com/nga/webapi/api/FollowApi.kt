package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.requireOk
import com.nga.webapi.model.FollowDynamic
import com.nga.webapi.model.FollowDynamicPage
import com.nga.webapi.model.FollowListPage
import com.nga.webapi.model.FollowUser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * 关注（8.12 关注/取关 + 10.8 关注列表与动态），契约见 `00-conventions.md` §9.41。
 *
 * 三入口统一 `__output=8`（GBK 字节直出纯 JSON）：**`get_follow` 必须避开 `11`**
 * （返回 `["请求错误"]`）；`follow` 写回执在 `__output=8` 下是 `{"0":"操作成功"}`。
 *
 * 动态 `get_push_list` 的 `data` 是 5 段数字键对象：`0`=动态条目（35 条/页）、
 * `1`=用户表（uid→{username,avatar,…}）、`2`=总页数、`3`=当前页、`4`=主题表
 * （tid→{subject,…}）。**无关注时 `data[1]`/`data[4]` 是空串**——按「可能不是对象」处理。
 *
 * 关注列表 `get_follow` 不返回总页数：超出末页 `data[0]` 是空对象 → 客户端「请求下一页，空则到底」。
 */
class FollowApi(private val client: NgaClient) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    /** 关注动态（10.8）：35 条/页，总页数来自 `data[2]`。 */
    suspend fun pushList(page: Int = 1): FollowDynamicPage = withContext(Dispatchers.IO) {
        val raw = client.postRaw(
            PATH,
            params = mapOf("__lib" to LIB, "__act" to "get_push_list"),
            form = mapOf("page" to page.toString(), "__output" to "8"),
            decode = DecodeMode.GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        val data = env.element as? JsonObject ?: throw NgaApiException.ParseError("push data 不是对象：$raw")

        val entries = data.objAt(0) ?: JsonObject(emptyMap())
        val users = data.objAt(1) ?: JsonObject(emptyMap()) // 无关注时 data[1] 是空串（§9.41 ①）
        val topics = data.objAt(4) ?: JsonObject(emptyMap()) // data[4] 同上
        // data[2]（总页数）/ data[3]（当前页）是**裸数字**（§9.41 ① 表格），不是对象
        val totalPages = (data["2"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 1
        val currentPage = (data["3"] as? JsonPrimitive)?.content?.toIntOrNull() ?: page

        val dynamics = entries.mapNotNull { (_, el) ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val dynamicId = o.longAt(0) ?: return@mapNotNull null
            val uid = o.longAt(2) ?: 0L
            FollowDynamic(
                dynamicId = dynamicId,
                type = o.intAt(1) ?: 0,
                uid = uid,
                tid = o.longAt(3) ?: 0,
                pid = o.longAt(4) ?: 0,
                targetUid = o.longAt(5) ?: 0,
                time = o.longAt(6) ?: 0,
                summary = o["summary"]?.jsonPrimitive?.content ?: "",
                // 用户表/主题表查不到时由 UI 走 summary 兜底（契约：summary 自带 BBCode 文案）
                username = users.objAt(uid)?.strOr("username"),
                subject = topics.objAt(o.longAt(3) ?: 0L)?.strOr("subject"),
            )
        }
        FollowDynamicPage(
            items = dynamics,
            totalPages = totalPages,
            page = currentPage,
            users = users.mapValues { (_, v) -> v.toString() },
        )
    }

    /** 关注列表（8.12）：每页若干条；空对象 = 到底。 */
    suspend fun followList(page: Int = 1): FollowListPage = withContext(Dispatchers.IO) {
        val raw = client.postRaw(
            PATH,
            params = mapOf("__lib" to LIB, "__act" to "get_follow"),
            form = mapOf("page" to page.toString(), "__output" to "8"),
            decode = DecodeMode.GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        val data = env.element as? JsonObject ?: throw NgaApiException.ParseError("follow data 不是对象：$raw")
        val entries = data.objAt(0) ?: JsonObject(emptyMap()) // 超出末页 data[0] 空对象（§9.41 ②）
        val users = entries.mapNotNull { (_, el) ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val uid = o.longAt(0) ?: o.longAt("uid") ?: return@mapNotNull null
            FollowUser(
                uid = uid,
                username = o.strOr("username") ?: "",
                avatar = o.strOr("avatar")?.let { it.replace("img.nga.178.com", "img.nga.cn") },
            )
        }
        FollowListPage(items = users, page = page, hasMore = users.isNotEmpty())
    }

    /** 关注（follow=true → `type=1`）与取关（false → `type=8`）；服务端幂等。 */
    suspend fun toggleFollow(targetUid: Long, follow: Boolean): String = withContext(Dispatchers.IO) {
        val raw = client.postRaw(
            PATH,
            params = mapOf("__lib" to LIB, "__act" to "follow"),
            form = mapOf(
                "id" to targetUid.toString(),
                "type" to if (follow) "1" else "8",
                "__output" to "8",
            ),
            decode = DecodeMode.GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        env.textAt(0) ?: "操作成功"
    }

    private companion object {
        const val PATH = "/nuke.php"
        const val LIB = "follow_v2"
    }
}

// ---------- JSON 访问器（文件顶层，双形态数字键/数组兼容） ----------

private fun Envelope.objAt(key: String): JsonObject? =
    (element as? JsonObject)?.get(key) as? JsonObject

private fun JsonObject.objAt(key: Long): JsonObject? =
    this[key.toString()] as? JsonObject

private fun JsonObject.objAt(key: Int): JsonObject? =
    this[key.toString()] as? JsonObject

private fun JsonObject.longAt(key: String): Long? =
    (this[key] as? JsonPrimitive)?.content?.toLongOrNull()

private fun JsonObject.intAt(key: Int): Int? =
    (this[key.toString()] as? JsonPrimitive)?.content?.toIntOrNull()

private fun JsonObject.strOr(key: String): String? =
    (this[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" }
