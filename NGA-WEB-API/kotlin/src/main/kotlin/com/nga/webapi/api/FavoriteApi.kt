package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.requireOk
import com.nga.webapi.model.FavoriteFolder
import com.nga.webapi.model.FavoriteFolderPage
import com.nga.webapi.model.TopicListPage
import com.nga.webapi.model.TopicSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 收藏夹（`FavorApi.md`：#6 夹列表、#1 夹内内容；#3/#5/#7/#8 收藏、取消、改夹、删夹）。
 *
 * 写操作统一走 [write]：一律 `__output=11`（官方 JS 的 `__output=3`/`raw=3` 是 script 包裹的 GBK HTML，不可解析）；
 *
 * 契约要点（均为 `FavorApi.md` 实测）：
 * - `list_folder` 用 `__output=11`：`data` 是两元素数组 `[文件夹数组, 更多页标志]`；
 *   `__output=3` 返回的是 script 包裹 HTML，不可直接 JSON.parse，禁用；
 * - 夹条目 `type` 位即 opt 位掩码结果：`1`=公开、`2`=默认（`default:1` 与之同步）；
 *   `length` 是夹内收藏条数；
 * - 夹内内容 `GET /thread.php?favor=<夹ID>&page=`：结构同 TopicListApi #1，
 *   行带 `tpcurl`（`fav=:F<HASH>` = 已收藏标记）与楼层收藏行独有的 `__P`；
 *   受限行带 `denied:"1"` + `error:"帐号权限不足"`，按不可点行渲染。
 */
class FavoriteApi(private val client: NgaClient) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    /** 收藏夹列表（含他人收藏夹，传 `uid`）。 */
    suspend fun folderList(page: Int = 1, uid: Long? = null): FavoriteFolderPage =
        withContext(Dispatchers.IO) {
            val body = buildMap {
                put("__output", "11")
                put("page", page.toString())
                uid?.let { put("uid", it.toString()) }
            }
            val raw = client.postRaw(PATH, QUERY, body, DecodeMode.UTF8)
            val env = Envelope.parse(raw).requireOk(raw)
            // folderList 的 data 是数组（[文件夹数组, 更多标志]），要用 env.array 而不是 env.data
            val arr = env.array ?: env.element?.let { runCatching { it.jsonArray }.getOrNull() }
                ?: throw NgaApiException.ParseError("folder data 不是数组：$raw")
            val folders = arr.getOrNull(0)?.let { el ->
                runCatching { el.jsonArray }.getOrNull().orEmpty().mapNotNull { f ->
                    runCatching { json.decodeFromString(FavoriteFolder.serializer(), f.toString()) }
                        .getOrNull()
                }
            }.orEmpty()
            val more = arr.getOrNull(1)?.jsonPrimitive?.content?.toIntOrNull() ?: 0
            FavoriteFolderPage(folders = folders, hasMore = more != 0)
        }

    /** 夹内主题列表（分页）。 */
    /**
     * 夹内主题。`uid` 非空 = 看**别人**的公开夹（8.10 用户收藏夹）：服务端要
     * `thread.php?favor=<id>&uid=<uid>`，缺 `uid` 时按自己的夹处理（2026-12-14 实测：
     * 他人夹 26 条整页可读，`__CU` 仍是自己）。
     */
    suspend fun favorTopics(favorId: Long, page: Int = 1, uid: Long? = null): TopicListPage =
        withContext(Dispatchers.IO) {
            val params = buildMap {
                put("favor", favorId.toString())
                put("page", page.toString())
                if (uid != null) put("uid", uid.toString())
                put("__output", "11")
                put("__inchst", "UTF8")
            }
            val raw = client.getRaw(TOPIC_PATH, params, DecodeMode.UTF8)
            parsePage(raw, page)
        }

    /**
     * 与 TopicListApi.parsePage 同构（`__T` 数组 / `__ROWS` / `__T__ROWS_PAGE`）。
     *
     * 注意 `__F` 在收藏夹里是**空数组 `[]`**（不是对象）：直接 `jsonObject` 会抛
     * `Element class JsonArray is not a JsonObject`，必须安全转换。
     */
    private fun parsePage(raw: String, page: Int): TopicListPage {
        val env = Envelope.parse(raw).requireOk(raw)
        val data = env.data ?: throw NgaApiException.ParseError("favor topic data")
        val rawItems = data["__T"]?.let { el -> runCatching { el.jsonArray }.getOrNull() }.orEmpty()
        val items = rawItems.mapNotNull { el ->
            runCatching { json.decodeFromString(TopicSummary.serializer(), el.toString()) }.getOrNull()
        }
        val forum = data["__F"] as? JsonObject
        return TopicListPage(
            items = items,
            totalRows = data["__ROWS"]?.jsonPrimitive?.content?.toIntOrNull() ?: items.size,
            rowsPage = data["__T__ROWS_PAGE"]?.jsonPrimitive?.content?.toIntOrNull()
                ?: data["__T__ROWS"]?.jsonPrimitive?.content?.toIntOrNull()
                ?: items.size,
            page = page,
            rawRowCount = rawItems.size,
            forumName = forum?.get("name")?.jsonPrimitive?.content,
            currentUid = (data["__CU"] as? JsonObject)?.get("uid")?.jsonPrimitive?.content?.toLongOrNull(),
        )
    }

    /**
     * 收藏主题 / 楼层（`FavorApi.md` #3）。
     *
     * - `folderId` 必须是真实夹 ID（先 `folderList`）；传 `-1` = **随收藏新建夹**，
     *   服务端自动命名「未命名的收藏夹#NNN」（不要依赖它的默认标记，需要默认夹显式 `modifyFolder`）；
     * - `pid = 0` 收藏主楼；给该 tid 下的真实回复 pid 则收藏该楼层（去重键是 `(tid, pid)`）；
     * - 服务端对 `folder` 校验宽松（历史实测传 `null` 也"操作成功"并落进未知归属），所以客户端必须自己保证夹 ID 有效。
     */
    suspend fun addTopic(folderId: Long, tid: Long, pid: Long = 0): String = withContext(Dispatchers.IO) {
        val form = buildMap {
            put("folder", folderId.toString())
            put("tid", tid.toString())
            put("pid", pid.toString())
        }
        write(ACT_ADD, form)
    }

    /**
     * 批量取消收藏（`FavorApi.md` #5，v2）。
     *
     * `keys` 与 `add` 同构：裸 `tid` 只删主楼那条，`<tid>_<pid>` 只删楼层那条，两者互不影响；
     * 传不匹配的键服务端仍回「操作成功」但不生效，所以调用方必须按行带对的键（`favorRowKey`）。
     */
    suspend fun removeTopics(folderId: Long, keys: List<String>, page: Int = 1): String =
        withContext(Dispatchers.IO) {
            require(keys.isNotEmpty()) { "keys 不能为空" }
            val form = buildMap {
                put("tidarray", keys.joinToString(","))
                put("folder", folderId.toString())
                put("page", page.toString())
            }
            write(ACT_DEL, form)
        }

    /**
     * 改收藏夹（`FavorApi.md` #7）：`opt` 是位掩码 `1`=公开、`2`=默认（可组合）；
     * `name` 传空串表示保持原名。
     */
    suspend fun modifyFolder(folderId: Long, name: String = "", opt: Int): String =
        withContext(Dispatchers.IO) {
            val form = buildMap {
                put("name", name)
                put("opt", opt.toString())
                put("folder", folderId.toString())
            }
            write(ACT_MODIFY, form)
        }

    /** 删除收藏夹（`FavorApi.md` #8）。夹内收藏一并消失，不可逆。 */
    suspend fun deleteFolder(folderId: Long): String = withContext(Dispatchers.IO) {
        write(ACT_DEL_FOLDER, mapOf("folder" to folderId.toString()))
    }

    /**
     * 写操作统一出口。
     *
     * **必须带 `__output=11`**（`[实测]` 2026-12-14）：官方 JS 用的 `__output=3`/`raw=3`
     * 返回的是 `<script>window.script_muti_get_var_store={...}</script>` 包裹的 **GBK HTML**，
     * 直接当 JSON 解会抛 `ParseError(envelope(head=<html>…)`——真机「收藏」就是这么挂的；
     * `__output=11` 则是纯 UTF-8 JSON，成功文案在 `data` 数组里：`{"data":["操作成功"],"time":…}`。
     */
    private suspend fun write(act: String, form: Map<String, String>): String {
        val query = mapOf(
            "__lib" to "topic_favor_v2",
            "__act" to act,
            "__output" to "11",
        )
        val body = client.postRaw(PATH, query, form, DecodeMode.UTF8)
        val env = Envelope.parse(body).requireOk(body)
        return env.textAt(0)?.takeIf { it.isNotBlank() } ?: "操作成功"
    }

    private companion object {
        const val ACT_ADD = "add"
        const val ACT_DEL = "del"
        const val ACT_MODIFY = "modify_folder"
        const val ACT_DEL_FOLDER = "del_folder"
        const val PATH = "/nuke.php"
        val QUERY = mapOf(
            "__lib" to "topic_favor_v2",
            "__act" to "list_folder",
        )
        const val TOPIC_PATH = "/thread.php"
    }
}
