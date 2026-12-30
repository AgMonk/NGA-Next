package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.LooseJson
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
 * **只看匿名楼层视图**（`TopicReadApi.md` §17；`00-conventions.md` §9.47）：传 [anonymPid]
 * 时请求带 `pid=<匿名楼 pid>&opt=512`，与 `authorid` 视图**互斥使用**（调用方不会同时给）。
 * - `pid` 只是**入口锚点**：服务端返回主题内**全部匿名楼层**，按 `__R__ROWS_PAGE` 分页，
 *   `page` 照常生效；它不按匿名身份过滤；
 * - 该视图的 `__ROWS` 是**筛选后的总行数**，不是全帖总数；`lou` 仍是主题内绝对楼层号，
 *   不重新编号；
 * - 仅传 `opt=512` 不带 `pid` 无效，故 [anonymPid] 为 `null` 或 `<= 0` 时视同不传。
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
     * @param anonymPid 只看匿名楼层视图的入口锚点（某匿名楼的 `pid`）；`null` 或 `<= 0` 不进入该视图，
     *   与 [authorId] 互斥使用
     * @param pidAnchor 楼层定位锚点（某楼 `pid`）；非 null 且 `> 0` 时请求带 `pid=<pid>&to=1`。
     *   **`to=1` 是 302 定位**：服务端回 `Location: read.php?tid=…&page=N#pid<PID>`，本层**不跟随**
     *   （`followRedirects=false`，由 app 的 `RedirectInterceptor` 抛 `Redirect(location, page, pid)`）。
     *   正确用法：调用方捕获重定向拿到 `page` 后，再按该 page 正常读一次；**不能拿定位 URL 里自带的
     *   `page` 当准**（那是生成链接时的页码快照，楼层增删后即失效，见 `TopicReadApi.md` §7、
     *   `00-conventions.md` §9.31）。与 [anonymPid] 互斥；`null` / `0` / 负数视同不传。
     */
    suspend fun readTopic(
        tid: Long,
        page: String = "1",
        authorId: Long? = null,
        anonymPid: Long? = null,
        pidAnchor: Long? = null,
    ): TopicPage {
        var lastJsonError: NgaApiException.ParseError? = null
        repeat(JSON_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(RETRY_DELAY_MS)
            try {
                return readTopicJson(tid, page, authorId, anonymPid, pidAnchor)
            } catch (e: NgaApiException.ParseError) {
                lastJsonError = e
            }
        }

        val html = try {
            readTopicHtml(tid, page, authorId, anonymPid, pidAnchor)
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
                val page = parsePage(raw, tid = 0, pageHint = null)
                // 贴条（comment）本身也是 pid，但 JSON 通道对贴条行只返回占位
                // （pid/lou=0/subject="对主题发表了一条评论"/content 为空）；正文只在
                // 无 __output 的 HTML 页 `postcontent` 里。命中贴条占位时走非 to=1 HTML 兜底补齐。
                val target = page.posts.firstOrNull { it.pid == pid }
                if (target != null && target.content.isBlank()) {
                    runCatching { replyHtml(pid) }
                        .getOrNull()
                        ?.posts
                        ?.firstOrNull { it.pid == pid && it.content.isNotBlank() }
                        ?.let { filled ->
                            return page.copy(posts = page.posts.map { if (it.pid == pid) filled else it })
                        }
                }
                return page
            } catch (e: NgaApiException.ParseError) {
                lastJsonError = e
            }
        }

        val html = try {
            replyHtml(pid)
        } catch (e: NgaApiException.ParseError) {
            throw NgaApiException.ParseError(
                "read.php?pid=$pid JSON 截断（重试 $JSON_ATTEMPTS 次）且 HTML 降级失败：" +
                    "${e.stage}；JSON 末次=${lastJsonError?.stage}",
                lastJsonError,
            )
        }
        return html
    }

    /** 非 `to=1` 的 HTML 单帖页（`read.php?pid=<pid>` 无 `__output`）：贴条正文只在这个形态里。 */
    private suspend fun replyHtml(pid: Long): TopicPage {
        val raw = client.getRaw(
            PATH,
            params = mapOf("pid" to pid.toString(), "__inchst" to "UTF8"),
            decode = DecodeMode.GB18030,
        )
        if (!raw.contains("postArg") || !raw.contains("__CURRENT_TID")) {
            throw NgaApiException.ParseError("read.php HTML 降级（页面不完整，len=${raw.length}）")
        }
        return TopicHtmlParser.parse(raw, tid = 0, pageHint = null)
    }

    /**
     * 5.15 快速浏览（`lite=js`，`TopicReadApi.md` §13）：
     * `GET /read.php?lite=js&tid=<TID>&pid=<PID>&opt=<OPT>&page=<PAGE>&__inchst=UTF8`。
     *
     * 与 [readTopic] 的 `__output=8` 通道**数据结构同构**（`__R`/`__U`/`__T`/`__ROWS`/
     * `__F.custom_level` 同款产出），差别只在信封：官方**不传 `__output`**，响应体被
     * `window.script_muti_get_var_store=` 包裹（D2 形态，剥壳见 [parseLitePayload]）。
     * 编码同为 GBK 系，沿用 UTF-8 严格优先 → GB18030 回退。
     *
     * - [pid] 官方恒拼 `pid=<pid 或 0>`，仅作回复定位锚点；
     * - [opt] 是调用方 bit 标志（官方拼 `((more?16:0)|(pid?0:2))`），位含义未确认，不传则不拼；
     * - [page] 官方 JS 未拼该参数，这里留作可选页码透传，不传或空白则不拼。
     *
     * 本通道不做 HTML 降级：`lite=js` 本身就是轻量 JS 形态；截断 / 解析失败按
     * [NgaApiException.ParseError] 上抛，与既有 JSON 通道的失败口径一致。
     */
    suspend fun readTopicLite(
        tid: Long,
        pid: Long = 0L,
        opt: Int? = null,
        page: String? = null,
    ): TopicPage {
        val params = buildMap {
            // `lite=js` 是这个通道的**唯一标识**：不传就退化成普通 `read.php`，拿不到 script 包裹。
            put("lite", "js")
            put("tid", tid.toString())
            put("pid", pid.toString())
            opt?.let { put("opt", it.toString()) }
            if (!page.isNullOrBlank()) put("page", page)
            put("__inchst", "UTF8")
        }
        val raw = client.getRaw(PATH, params, DecodeMode.UTF8_STRICT_THEN_GB18030)
        val env = Envelope.of(parseLitePayload(raw)).requireOk(raw)
        val data = env.data ?: throw NgaApiException.ParseError("lite=js data")
        return parsePageData(data, tid, page)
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

    /**
     * 7.17 赞 / 踩单条回复（`TopicReadApi.md` §9 / §10，`__lib=topic_recommend&__act=add`）。
     *
     * 服务端是 **toggle** 语义：同一 `value` 再次请求即取消。
     * - `value = 1` 赞、`value = -1` 踩；
     * - 响应 `data[1]` 是本次变化量（+1 生效 / -1 取消），`data[2]` 语义未确认不取；
     * - 必须显式带 `raw=3` + `__output=11`，否则返回 HTML 包裹或非 JSON。
     *
     * @throws NgaApiException.ApiError 业务错误（如「不能支持或反对自己发布的帖子」「你必须先登录论坛」）
     */
    suspend fun rateReply(tid: Long, pid: Long, value: Int): RateResult {
        require(tid > 0L) { "tid 必须大于 0" }
        require(value == 1 || value == -1) { "value 只能是 1（赞）或 -1（踩）" }
        val raw = client.postRaw(
            path = NUKE_PATH,
            params = mapOf(
                "__lib" to "topic_recommend",
                "__act" to "add",
                "value" to value.toString(),
                "tid" to tid.toString(),
                "pid" to pid.toString(),
                "raw" to "3",
                "__output" to "11",
                "__inchst" to "UTF8",
            ),
            decode = DecodeMode.UTF8_STRICT_THEN_GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        return RateResult(
            message = env.textAt(0)?.takeIf { it.isNotBlank() } ?: "操作成功",
            delta = env.textAt(1)?.toIntOrNull() ?: 0,
        )
    }

    /** 赞 / 踩响应：提示文案 + 本次变化量（+1 生效 / -1 取消）。 */
    data class RateResult(val message: String, val delta: Int)

    /** JSON 形态（`__output=8`）：正常通道。 */
    private suspend fun readTopicJson(
        tid: Long,
        page: String,
        authorId: Long?,
        anonymPid: Long?,
        pidAnchor: Long?,
    ): TopicPage {
        val params = buildMap {
            put("tid", tid.toString())
            put("page", page)
            authorId?.let { put("authorid", it.toString()) }
            if (anonymPid != null && anonymPid > 0) {
                put("pid", anonymPid.toString())
                put("opt", "512")
            } else if (pidAnchor != null && pidAnchor > 0) {
                // `to=1` 楼层定位（302）：本层不跟随，见 [readTopic] 的 pidAnchor 注释。
                put("pid", pidAnchor.toString())
                put("to", "1")
            }
            put("__output", "8")
            put("__inchst", "UTF8")
        }
        val raw = client.getRaw(PATH, params, DecodeMode.UTF8_STRICT_THEN_GB18030)
        return parsePage(raw, tid = tid, pageHint = page)
    }

    /**
     * `lite=js` 响应剥壳 + 解析（纯函数，供单测直接喂样本字符串）。
     *
     * 与 [Envelope.parse] 的差别：本通道**强制**要求 `window.script_muti_get_var_store=` 前缀——
     * 裸 JSON / 数组 / 字符串 / 空响应一律按 [NgaApiException.ParseError] 抛出，与既有解析失败路径一致；
     * 剥壳后的裸键补引号、空串归一仍复用 [LooseJson]，不另写一套。
     *
     * @return 剥壳后的信封根对象（含 `data` / `error` / `time`），业务层再走 [Envelope.of] + [requireOk]
     */
    internal fun parseLitePayload(raw: String): JsonObject {
        if (raw.isBlank()) {
            throw NgaApiException.ParseError("lite=js 响应为空")
        }
        val trimmed = raw.trim()
        val marker = "window.script_muti_get_var_store="
        val idx = trimmed.indexOf(marker)
        if (idx < 0) {
            throw NgaApiException.ParseError("lite=js 缺少 script_muti_get_var_store 包裹前缀")
        }
        val body = trimmed.substring(idx + marker.length).trim().removeSuffix(";").trim()
        val normalized = LooseJson.normalize(body)
        val root = try {
            json.parseToJsonElement(normalized)
        } catch (e: Exception) {
            throw NgaApiException.ParseError("lite=js 包裹后不是合法 JSON：${e.message}", e)
        }
        if (root !is JsonObject) {
            throw NgaApiException.ParseError("lite=js 包裹后不是 JSON 对象（${root::class.simpleName}）")
        }
        return root
    }

    /**
     * `__output=8` 的 JSON 页 → [TopicPage]。
     *
     * `readTopic`（tid+page）、`readReplyByPid`（pid）、`editVersion`（view_edit_bakup）
     * 三者的楼层/用户/主题头结构**完全同构**，所以解析只留这一份；信封剥壳后的数据解析见
     * [parsePageData]，`lite=js` 通道（[readTopicLite]）也复用它。
     */
    private fun parsePage(raw: String, tid: Long, pageHint: String?): TopicPage {
        val env = Envelope.parse(raw).requireOk(raw)
        val data = env.data ?: throw NgaApiException.ParseError("read data")
        return parsePageData(data, tid, pageHint)
    }

    /** 信封剥壳后的 `data` 对象 → [TopicPage]（`__output=8` 与 `lite=js` 两条通道共用）。 */
    private fun parsePageData(data: JsonObject, tid: Long, pageHint: String?): TopicPage {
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
        val reputationEl = userTable?.get("__REPUTATIONS")
        val reputation = TopicUserTables.reputation(reputationEl)
        val reputationNames = reputation?.names ?: TopicUserTables.reputationNames(reputationEl)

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
                reputationNames = reputationNames,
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
    private suspend fun readTopicHtml(
        tid: Long,
        page: String,
        authorId: Long?,
        anonymPid: Long?,
        pidAnchor: Long?,
    ): TopicPage {
        val params = buildMap {
            put("tid", tid.toString())
            put("page", page)
            authorId?.let { put("authorid", it.toString()) }
            if (anonymPid != null && anonymPid > 0) {
                put("pid", anonymPid.toString())
                put("opt", "512")
            } else if (pidAnchor != null && pidAnchor > 0) {
                put("pid", pidAnchor.toString())
                put("to", "1")
            }
            put("__inchst", "UTF8")
        }
        val raw = client.getRaw(PATH, params, DecodeMode.GB18030)
        if (!raw.contains("postArg") || !raw.contains("__CURRENT_TID")) {
            throw NgaApiException.ParseError("read.php HTML 降级（页面不完整，len=${raw.length}）")
        }
        return TopicHtmlParser.parse(raw, tid, page, authorId, anonymPid != null && anonymPid > 0)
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