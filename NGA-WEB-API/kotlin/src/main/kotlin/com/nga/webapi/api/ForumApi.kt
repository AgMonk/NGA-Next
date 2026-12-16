package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.requireOk
import com.nga.webapi.model.FavorForum
import com.nga.webapi.model.FavorGroup
import com.nga.webapi.model.ForumSearchItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * 版面相关接口（`ForumApi.md` §1–§9）。
 *
 * 读接口都走 `__output=11`（真 UTF-8）；写接口沿用 `nuke.php` 文本通道（GBK），
 * 所以这里两种解码档位并存，见 [DecodeMode]。
 */
class ForumApi(private val client: NgaClient) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    /**
     * 版面搜索（`GET /forum.php?key=&__output=11&__inchst=UTF8`）。
     *
     * `key` 支持中文，`HttpUrl` 会按 UTF-8 百分号编码；`data` 是**数组**（实测一次 100 项上限）。
     * 合集条目也在结果里（`stid != 0`），UI 要么归组要么标注，不能当成普通版面。
     */
    suspend fun search(key: String, page: Int? = null): List<ForumSearchItem> {
        val params = buildMap {
            put("key", key)
            page?.let { put("page", it.toString()) }
            put("__output", "11")
            put("__inchst", "UTF8")
        }
        val raw = client.getRaw(SEARCH_PATH, params, DecodeMode.UTF8)
        val env = Envelope.parse(raw).requireOk(raw)
        val data = env.element ?: return emptyList()
        val arr = data as? kotlinx.serialization.json.JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            runCatching { json.decodeFromJsonElement(ForumSearchItem.serializer(), el) }.getOrNull()
        }
    }

    /**
     * 收藏版面列表（`GET /nuke.php?__lib=forum_favor2&__act=forum_favor&action=get&__output=11`）。
     *
     * 响应 `data` 是「数组的数组」：第一层是分组，第二层是版面。实测单组 8 项、字段 `id/fid/name/info`。
     * 未登录时会走错误分支（业务码非 0），由 [requireOk] 抛出。
     */
    suspend fun favorList(): List<FavorGroup> {
        val raw = client.getRaw(
            NUKE_PATH,
            params = mapOf(
                "__lib" to "forum_favor2",
                "__act" to "forum_favor",
                "action" to "get",
                "__output" to "11",
                "__inchst" to "UTF8",
            ),
            decode = DecodeMode.UTF8,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        val groups = env.element as? kotlinx.serialization.json.JsonArray ?: return emptyList()
        return groups.mapIndexed { index, groupEl ->
            val forums = groupEl.jsonArray.mapNotNull { el ->
                runCatching { json.decodeFromJsonElement(FavorForum.serializer(), el) }.getOrNull()
            }
            FavorGroup(index = index, forums = forums)
        }
    }

    /**
     * 收藏版面（写）。合集用 `fid=t<stid>` 编码，普通版面直接传 `fid`（`ForumApi.md` §6）。
     *
     * @return 服务端文案（如「操作成功 请刷新页面」）
     */
    suspend fun favorAdd(fid: Long, stid: Long? = null): String {
        val encoded = if (stid != null) "t$stid" else fid.toString()
        return writeFavor(action = "add", key = "fid", value = encoded)
    }

    /**
     * 取消收藏（写）。合集场景官方 JS 用的是 **`stid=<stid>` 参数名**，不是 `fid=t<stid>`（§7）。
     */
    suspend fun favorDel(fid: Long, stid: Long? = null): String =
        if (stid != null) {
            writeFavor(action = "del", key = "stid", value = stid.toString())
        } else {
            writeFavor(action = "del", key = "fid", value = fid.toString())
        }

    /** 收藏同步（写，`action=sync`；跨端收藏状态不一致时用）。 */
    suspend fun favorSync(): String = writeFavor(action = "sync")

    /**
     * 屏蔽子版面（取消合并显示；开关从「合并」切到「屏蔽」时调用）。
     *
     * 契约（web-vite `blockSubForumAdd`，forum.ts §子版面）：
     * `POST nuke.php?__lib=user_option&__act=set&raw=3&add=<mirrorId>&__output=11`，
     * body：`fid=<主版面>&type=1&info=add_to_block_tids`。
     * 服务端语义是「屏蔽列表」：add = 屏蔽（不显示），del = 取消屏蔽（合并显示）。
     *
     * @return 服务端文案（如「操作成功 请刷新页面」）
     */
    suspend fun blockSubForumAdd(fid: Long, mirrorId: Long): String =
        setBlockSubForum(action = "add", fid = fid, mirrorId = mirrorId)

    /** 移除子版面屏蔽（恢复合并显示；开关从「屏蔽」切到「合并」时调用）。 */
    suspend fun blockSubForumDel(fid: Long, mirrorId: Long): String =
        setBlockSubForum(action = "del", fid = fid, mirrorId = mirrorId)

    private suspend fun setBlockSubForum(
        action: String,
        fid: Long,
        mirrorId: Long,
    ): String {
        val raw = client.postRaw(
            path = NUKE_PATH,
            params = mapOf(
                "__lib" to "user_option",
                "__act" to "set",
                "raw" to "3",
                action to mirrorId.toString(),
                "__output" to "11",
            ),
            form = mapOf(
                "fid" to fid.toString(),
                "type" to "1",
                "info" to "add_to_block_tids",
            ),
            decode = DecodeMode.UTF8_STRICT_THEN_GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        // 成功回执是 `data:["操作成功 请刷新页面"]`；拿不到文案就当作已受理
        return env.textAt(0) ?: "操作成功"
    }

    /**
     * 版面管理信息（`POST /nuke.php?__lib=modify_forum&__act=get_modify_info`，`fid` 与
     * `__output=3` 放 body）。返回原始 `data` 对象：该接口字段多且随权限变化，先不建模。
     */
    suspend fun modifyInfo(fid: Long): JsonObject {
        val raw = client.postRaw(
            path = NUKE_PATH,
            params = mapOf("__lib" to "modify_forum", "__act" to "get_modify_info"),
            form = mapOf("fid" to fid.toString(), "__output" to "3"),
            decode = DecodeMode.UTF8_STRICT_THEN_GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        return env.data ?: throw NgaApiException.ParseError("get_modify_info data")
    }

    private suspend fun writeFavor(
        action: String,
        key: String? = null,
        value: String? = null,
    ): String {
        val params = buildMap {
            put("__lib", "forum_favor2")
            put("__act", "forum_favor")
            // 写操作必须 11：`__output=3` 返回 GBK 的 `<html>…<script>window.script_muti_get_var_store=…`
            // 壳（ForumApi.md §写操作实测），当 JSON 解直接 ParseError，真机表现为「点了没反应 + 解析失败」。
            put("__output", "11")
            put("action", action)
            if (key != null && value != null) put(key, value)
        }
        val raw = client.postRaw(NUKE_PATH, params, decode = DecodeMode.UTF8_STRICT_THEN_GB18030)
        val env = Envelope.parse(raw).requireOk(raw)
        // 成功回执是 `data:{"0":"操作成功 请刷新页面"}`；拿不到文案就当作已受理
        return env.textAt(0) ?: ""
    }

    private companion object {
        const val SEARCH_PATH = "/forum.php"
        const val NUKE_PATH = "/nuke.php"
    }
}
