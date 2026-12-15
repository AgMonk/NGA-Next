package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.requireOk
import com.nga.webapi.model.EditHistoryItem
import com.nga.webapi.model.MedalInfo
import com.nga.webapi.model.NgaUser
import com.nga.webapi.model.TopicHeader
import com.nga.webapi.model.TopicPage
import com.nga.webapi.model.TopicPost
import com.nga.webapi.model.TopicUserMeta
import com.nga.webapi.model.VoteParser
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 主题正文（`TopicReadApi.md` §5）。
 *
 * 请求形态：`GET /read.php?tid=&page=&authorid=&__output=8&__inchst=UTF8`。
 *
 * **编码例外**：`read.php` 的 `__output=8` **不是 UTF-8**，实测响应头
 * `Content-Type: text/javascript; charset=GBK`，且带不带 `__inchst=UTF8` 都一样
 * （`00-conventions.md` §9.53）。所以这里用「UTF-8 严格优先 → 回退 GB18030」双解码，
 * 而不是 `thread.php` / `forum.php` 那种纯 UTF-8。
 *
 * **截断容错**（`00-conventions.md` §9.5）：服务端**概率性**返回被截断的响应
 * （实测同一条 `tid=48101003&page=1`：完整 26788 B，截断 17859 B；与 `Accept-Encoding`
 * 无关，压缩开着也会偶发）。所以取页走三段式，和 web-vite `api/topicRead.ts` 的
 * `requestTopic` 同口径：
 * 1. JSON 形态（`__output=8`）解析失败 → **退避重试**（概率性，重试常能拿到完整包）；
 * 2. 仍失败 → **降级为无 `__output` 的 HTML 页**（[TopicHtmlParser] 自解析）；
 * 3. 都失败才抛 [NgaApiException.ParseError]，文案里带两侧原因。
 *
 * 业务错误（官方 `error` 文案、限流 503、未登录 403）**不降级**，原样上抛——
 * 那是「接口说不行」，不是「包坏了」。
 *
 * 三个容易踩的点都写在这里，不要在上层重复判断：
 * - `__R` 是**数字键对象**而不是数组，键不能当 pid 用；
 * - `page=e` 表示最后一页（`[实测]` 有效），枚举值从 [TopicPage.page] 回来的是实际页码；
 * - 审核/隐藏楼层**整行不返回**，`lou` 槽位仍保留，UI 按 [TopicPage.slotRange] 补占位。
 */
class TopicReadApi(private val client: NgaClient) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        // 同 TopicListApi：`read.php` 也会把 `jdata` / `medal` 之类给成 null。
        coerceInputValues = true
    }

    /**
     * @param page 页码字符串，`"1"` 起步；`"e"` = 最后一页（实测有效）
     * @param authorId 只看该用户（`authorid`），筛选视角下分页是**过滤后的偏移**，不按 lou 槽位
     */
    suspend fun readTopic(
        tid: Long,
        page: String = "1",
        authorId: Long? = null,
    ): TopicPage {
        var lastJsonError: NgaApiException.ParseError? = null
        repeat(JSON_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(RETRY_DELAY_MS)
            try {
                return readTopicJson(tid, page, authorId)
            } catch (e: NgaApiException.ParseError) {
                lastJsonError = e
            }
        }

        val html = try {
            readTopicHtml(tid, page, authorId)
        } catch (e: NgaApiException.ParseError) {
            throw NgaApiException.ParseError(
                "read.php JSON 截断（重试 $JSON_ATTEMPTS 次）且 HTML 降级失败：" +
                    "${e.stage}；JSON 末次=${lastJsonError?.stage}",
                lastJsonError,
            )
        }
        return html
    }

    /**
     * 5.8 单楼速览：`GET read.php?pid=<pid>&__output=8`（`TopicReadApi.md` §1）。
     *
     * 返回的是**包含该楼的那一页**数据：JSON 形态通常只有 1 行（`__R__ROWS=1`），
     * HTML 降级形态会带整页，所以调用方一律按 `pid` 取楼层，不能拿 `posts.first()` 当结果。
     *
     * 截断策略与 [readTopic] 同口径：JSON 解析失败退避重试 → 无 `__output` 的 HTML 页 →
     * 都失败才抛 [NgaApiException.ParseError]（文案写「响应被截断」，不冒充「回复不存在」）。
     */
    suspend fun readReplyByPid(pid: Long): TopicPage {
        var lastJsonError: NgaApiException.ParseError? = null
        repeat(JSON_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(RETRY_DELAY_MS)
            try {
                val raw = client.getRaw(
                    PATH,
                    params = mapOf(
                        "pid" to pid.toString(),
                        "__output" to "8",
                        "__inchst" to "UTF8",
                    ),
                    decode = DecodeMode.UTF8_STRICT_THEN_GB18030,
                )
                return parsePage(raw, tid = 0, pageHint = null)
            } catch (e: NgaApiException.ParseError) {
                lastJsonError = e
            }
        }

        val html = try {
            val raw = client.getRaw(
                PATH,
                params = mapOf("pid" to pid.toString(), "__inchst" to "UTF8"),
                decode = DecodeMode.GB18030,
            )
            if (!raw.contains("postArg") || !raw.contains("__CURRENT_TID")) {
                throw NgaApiException.ParseError("read.php HTML 降级（页面不完整，len=${raw.length}）")
            }
            TopicHtmlParser.parse(raw, tid = 0, pageHint = null)
        } catch (e: NgaApiException.ParseError) {
            throw NgaApiException.ParseError(
                "read.php?pid=$pid JSON 截断（重试 $JSON_ATTEMPTS 次）且 HTML 降级失败：" +
                    "${e.stage}；JSON 末次=${lastJsonError?.stage}",
                lastJsonError,
            )
        }
        return html
    }

    /**
     * 5.12 编辑历史列表：`nuke.php?__lib=edit_history&__act=edit_history&tid=&pid=&page=`（§12）。
     *
     * - 只有**作者本人 / 版主**能查，他人主题回 `error[0]="权限不够"`（HTTP 200 信封内），
     *   由 [requireOk] 抛 [NgaApiException.ApiError]，UI 原样透出文案；
     * - 没有备份时 `data["0"]` 是**空对象** `{}`，不是错误 → 返回空列表；
     * - `__output=8`（GET）与官方 `__output=3`（POST）数据等价，这里用 GET + 8，少一次写形态。
     *
     * @param pid 主楼传 0（或调用方自己省掉），单层楼传该楼 `pid`
     */
    suspend fun editHistory(tid: Long, pid: Long = 0, page: Int = 1): List<EditHistoryItem> {
        val raw = client.getRaw(
            NUKE_PATH,
            params = buildMap {
                put("__lib", "edit_history")
                put("__act", "edit_history")
                put("tid", tid.toString())
                if (pid > 0) put("pid", pid.toString())
                put("page", page.toString())
                put("__output", "8")
                put("__inchst", "UTF8")
            },
            decode = DecodeMode.UTF8_STRICT_THEN_GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        return EditHistoryItem.list(env.objectAt(0))
    }

    /**
     * 5.12 历史版本正文：`read.php?tid=&pid=&view_edit_bakup=<backupId>&__output=8`（§3）。
     *
     * 返回结构与 [readTopic] 完全同构（同一套解析），正文前缀带 `[beforeeditby]<uid>`，
     * 由 UI 侧剥掉；不做 HTML 降级——HTML 形态官方页面不带 `__output`，解析口径不同，
     * 失败时按 `ParseError` 抛给 UI 提示重试即可。
     */
    suspend fun editVersion(tid: Long, pid: Long, backupId: Long): TopicPage {
        val raw = client.getRaw(
            PATH,
            params = buildMap {
                put("tid", tid.toString())
                if (pid > 0) put("pid", pid.toString())
                put("view_edit_bakup", backupId.toString())
                put("__output", "8")
                put("__inchst", "UTF8")
            },
            decode = DecodeMode.UTF8_STRICT_THEN_GB18030,
        )
        return parsePage(raw, tid = tid, pageHint = null)
    }

    /**
     * 5.13 举报理由预定义：`nuke.php?__lib=log_post&__act=get_report_predef&fid=&stid=`（§14）。
     *
     * `[实测]` `data` 是数字键对象，**每个分类一项**，值是该分类下用**制表符**分隔的理由串；
     * 官方前端只取 `common` 分类，这里按「common 优先，否则所有分类合并」取，保持顺序不变。
     *
     * 失败（游客/接口变更）返回空列表，由 UI 回退到内置词表，不要把异常抛到弹窗里——
     * 举报本身还能手写理由提交。
     */
    suspend fun reportReasons(fid: Long, stid: Long = 0): List<String> {
        val raw = runCatching {
            client.postRaw(
                path = NUKE_PATH,
                params = buildMap {
                    put("__lib", "log_post")
                    put("__act", "get_report_predef")
                    put("fid", fid.toString())
                    put("stid", stid.toString())
                },
                form = mapOf("__output" to "3", "__inchst" to "UTF8"),
                decode = DecodeMode.UTF8_STRICT_THEN_GB18030,
            )
        }.getOrNull() ?: return emptyList()
        val env = runCatching { Envelope.parse(raw).requireOk(raw) }.getOrNull() ?: return emptyList()
        val holder = env.objectAt(0) ?: return emptyList()
        val common = (holder["common"] as? JsonPrimitive)?.content
        val source = common ?: holder.values
            .mapNotNull { (it as? JsonPrimitive)?.content }
            .joinToString("\t")
        return source.split('\t')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    /**
     * 5.13 提交举报：`POST nuke.php?__lib=log_post&__act=report`，body `tid/pid/info/__output=3`（§8）。
     *
     * `[实测]` 成功回 `data[0]="操作成功"`；**重复举报不去重**（会再开一单），媒体/隐藏帖也能举报。
     * 主楼 `pid` 传 0 时不发该字段（官方总是传调用处的值，Kotlin 侧注释为 0/留空，两者等价）。
     *
     * @return 服务端回执文案（原样给 UI 展示，文案会变）
     */
    suspend fun report(tid: Long, pid: Long, info: String): String {
        val raw = client.postRaw(
            path = NUKE_PATH,
            params = mapOf("__lib" to "log_post", "__act" to "report"),
            form = buildMap {
                put("tid", tid.toString())
                if (pid > 0) put("pid", pid.toString())
                put("info", info)
                put("__output", "3")
                put("__inchst", "UTF8")
            },
            decode = DecodeMode.UTF8_STRICT_THEN_GB18030,
        )
        return Envelope.parse(raw).requireOk(raw).textAt(0).orEmpty()
    }

    /** JSON 形态（`__output=8`）：正常通道。 */
    private suspend fun readTopicJson(tid: Long, page: String, authorId: Long?): TopicPage {
        val params = buildMap {
            put("tid", tid.toString())
            put("page", page)
            authorId?.let { put("authorid", it.toString()) }
            put("__output", "8")
            put("__inchst", "UTF8")
        }
        val raw = client.getRaw(PATH, params, DecodeMode.UTF8_STRICT_THEN_GB18030)
        return parsePage(raw, tid = tid, pageHint = page)
    }

    /**
     * `__output=8` 的 JSON 页 → [TopicPage]。
     *
     * `readTopic`（tid+page）、`readReplyByPid`（pid）、`editVersion`（view_edit_bakup）
     * 三者的楼层/用户/主题头结构**完全同构**，所以解析只留这一份。
     */
    private fun parsePage(raw: String, tid: Long, pageHint: String?): TopicPage {
        val env = Envelope.parse(raw).requireOk(raw)
        val data = env.data ?: throw NgaApiException.ParseError("read data")

        val header = data["__T"]?.takeIf { it is JsonObject }?.let { el ->
            runCatching { json.decodeFromJsonElement(TopicHeader.serializer(), el) }.getOrNull()
        }

        // __R 为数字键对象：按插入顺序取值，键本身无意义
        val rawPosts = data["__R"]?.takeIf { it is JsonObject }?.jsonObject?.values.orEmpty()
        val firstFailure = ArrayList<Throwable>(1)
        val posts = rawPosts.mapNotNull { el ->
            runCatching { json.decodeFromJsonElement(TopicPost.serializer(), el) }
                .onFailure { if (firstFailure.isEmpty()) firstFailure += it }
                .getOrNull()
        }
        // 整页楼层全都解不出来 = 契约变了，不能当「这页没楼」静默返回空列表
        if (rawPosts.isNotEmpty() && posts.isEmpty() && firstFailure.isNotEmpty()) {
            throw NgaApiException.ParseError("read __R: ${firstFailure.first().message}", firstFailure.first())
        }

        val userTable = data["__U"]?.takeIf { it is JsonObject }?.jsonObject
        val users: Map<Long, NgaUser> = TopicUserTables.users(userTable)
        // `__U` 里混着三张「特殊键」表（不是用户），用户循环已按「键能不能转 Long」跳过；这里单独取
        val groups = TopicUserTables.groups(userTable?.get("__GROUPS"))
        val medals: Map<Long, MedalInfo> = TopicUserTables.medals(userTable?.get("__MEDALS"))
        val reputation = TopicUserTables.reputation(userTable?.get("__REPUTATIONS"))

        val totalRows = data["__ROWS"]?.jsonPrimitive?.content?.toIntOrNull()
            ?: (header?.replies ?: 0) + 1
        val rowsPage = data["__R__ROWS_PAGE"]?.jsonPrimitive?.content?.toIntOrNull() ?: 20
        val currentPage = data["__PAGE"]?.let { el ->
            // JSON 形态是数字；个别转发链路回 `{0:url,1:总页数,2:当前页,3:每页}` 对象。
            // 注意不能用 `el.jsonPrimitive`：对象形态会直接抛 IllegalArgumentException。
            (el as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
                ?: (el as? JsonObject)?.get("2")?.let {
                    runCatching { it.jsonPrimitive.content.toIntOrNull() }.getOrNull()
                }
        } ?: pageHint?.toIntOrNull() ?: 1

        // 投票 / 投注（5.10）：__T.post_misc_var.vote 优先，兜底主楼 __R[0].vote（同一份字符串）
        val vote = VoteParser.parse(extractVoteRaw(data, rawPosts), tid)

        return TopicPage(
            header = header,
            posts = posts,
            users = users,
            totalRows = totalRows,
            page = currentPage,
            rowsPage = rowsPage,
            forumName = data["__F"]?.takeIf { it is JsonObject }?.jsonObject
                ?.get("name")?.jsonPrimitive?.content,
            // `__GLOBAL._ATTACH_BASE_VIEW`：正文里 `[img]./mon_…` 的相对基址（实测 img.nga.cn/attachments）
            attachBase = data["__GLOBAL"]?.takeIf { it is JsonObject }?.jsonObject
                ?.get("_ATTACH_BASE_VIEW")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() },
            userMeta = TopicUserMeta(
                groups = groups,
                medals = medals,
                reputationKind = reputation?.kind,
                reputationName = reputation?.name,
                reputationValues = reputation?.values.orEmpty(),
                customLevels = TopicUserTables.customLevels(
                    data["__F"]?.takeIf { it is JsonObject }?.jsonObject?.get("custom_level")
                        ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content },
                ),
            ),
            vote = vote,
        )
    }

    /**
     * 投票串原文：`__T.post_misc_var.vote` 优先，兜底主楼（`lou == 0`）的 `vote` 字段。
     *
     * 两者是同一份字符串（§9.44 第 1 条），page 级都会下发，所以任意页都能渲染投票块。
     */
    private fun extractVoteRaw(data: JsonObject, rawPosts: Collection<JsonElement>): String? {
        val fromMisc = (data["__T"] as? JsonObject)?.get("post_misc_var")?.let { misc ->
            (misc as? JsonObject)?.get("vote")?.let { it as? JsonPrimitive }?.content
                ?: (misc as? JsonPrimitive)?.content
        }
        if (!fromMisc.isNullOrBlank()) return fromMisc
        return rawPosts.asSequence()
            .filterIsInstance<JsonObject>()
            .firstOrNull { (it["lou"] as? JsonPrimitive)?.content?.toIntOrNull() == 0 }
            ?.get("vote")?.let { it as? JsonPrimitive }?.content
            ?.takeIf { it.contains('~') }
    }

    /**
     * HTML 形态（无 `__output`）：截断降级通道。
     *
     * 编码仍是 GBK 系（`__inchst=UTF8` 对 `read.php` 无效，与 JSON 形态同一条实测结论），
     * 所以统一 GB18030 解码。页面里没有 `postArg` / `__PAGE` 说明拿到的也是半个包，
     * 按解析失败处理，不要拿残页当「这页没楼」。
     */
    private suspend fun readTopicHtml(tid: Long, page: String, authorId: Long?): TopicPage {
        val params = buildMap {
            put("tid", tid.toString())
            put("page", page)
            authorId?.let { put("authorid", it.toString()) }
            put("__inchst", "UTF8")
        }
        val raw = client.getRaw(PATH, params, DecodeMode.GB18030)
        if (!raw.contains("postArg") || !raw.contains("__CURRENT_TID")) {
            throw NgaApiException.ParseError("read.php HTML 降级（页面不完整，len=${raw.length}）")
        }
        return TopicHtmlParser.parse(raw, tid, page, authorId)
    }

    private companion object {
        const val PATH = "/read.php"

        /** `nuke.php`：编辑历史 / 举报这类「动作型」接口都在这条路径上。 */
        const val NUKE_PATH = "/nuke.php"

        /** JSON 形态最多尝试次数（首试 + 2 次重试）：截断是概率性的，重试成本远低于降级。 */
        const val JSON_ATTEMPTS = 3
        const val RETRY_DELAY_MS = 400L
    }
}