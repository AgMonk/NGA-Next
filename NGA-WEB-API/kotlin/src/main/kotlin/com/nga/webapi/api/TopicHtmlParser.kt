package com.nga.webapi.api

import com.nga.webapi.core.LooseJson
import com.nga.webapi.model.AttachItem
import com.nga.webapi.model.AttachListSerializer
import com.nga.webapi.model.NgaUser
import com.nga.webapi.model.TopicHeader
import com.nga.webapi.model.TopicMisc
import com.nga.webapi.model.TopicPage
import com.nga.webapi.model.TopicPost
import com.nga.webapi.model.TopicUserMeta
import com.nga.webapi.model.VoteParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Entities

/**
 * `read.php` 的 **HTML 形态**解析（无 `__output`），是 JSON 形态的截断降级通道。
 *
 * 为什么需要：服务端**概率性**返回被截断的 JSON（实测 26788 B 全量 / 17859 B 半个包，
 * 与 `Accept-Encoding` 无关，压缩开着也会偶发），JSON 解不出来只能整页报错。
 * web-vite 的适配机制是「形态类失败 → 降级成无 `__output` 的 HTML 页自己解析」
 * （`NGA-WEB-VITE/src/api/topicRead.ts` 的 `requestTopic` / `parseTopicHtml`），
 * 这里按同一口径实现，字段取舍以本 App 的 [TopicPage] 为准。
 *
 * 页面里的三个脚本块是全部信息来源（实测 2026-12-14）：
 * - `postArg.setDefault(fid,stid,tid,authorid,…,type,回复数,…)`：主题级参数；
 * - `__PAGE = {0:'/read.php?tid=…',1:总页数,2:当前页,3:每页}`：分页；
 * - `userInfo.setAll({…})`：楼层作者表 + `__GROUPS` / `__MEDALS` / `__REPUTATIONS`，
 *   形状与 JSON 形态的 `__U` 一模一样，所以直接复用 [TopicUserTables]。
 *
 * 楼层正文取 `#postcontent<lou>` 的 innerHTML：内容是 **BBCode 源码 + `<br/>` 换行**，
 * 与 JSON 形态的 `content` 语义相同，去标签、`<br>`→`\n`、实体解码后交给同一个 BBCode 渲染器。
 *
 * 已知降级差异（HTML 页没有对应数据，调用方不要当 bug）：
 * - 没有 `__T.locked` / `__GLOBAL._ATTACH_BASE_VIEW`（`attachBase` 为 null，由 UI 兜底）；
 * - 没有 `__T.topic_misc`（合集 id）、`authorid` 之外的帖子状态位；
 * - `__F.custom_level` 换成页面里的 `__CUSTOM_LEVEL`（同格式，已兼容）。
 */
internal object TopicHtmlParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    /**
     * `__PAGE = {0:'/read.php?tid=…',1:3,2:1,3:20}` 是 JS 字面量，值带单引号，不能直接 JSON.parse。
     *
     * ⚠️ 花括号必须两侧都转义：`([^}]*)}` 在 JVM 上能编，**Android 的 ICU 正则直接抛
     * `PatternSyntaxException`**（实测装机后 `<clinit>` 崩溃）——API 模块的静态 Regex 都会走到设备上，
     * 写的时候按 Android 口径校验。
     */
    private val PAGE_RE = Regex("""__PAGE\s*=\s*\{([^}]*)\}""")
    private val PAGE_NUM_RE = Regex("""(?:^|[,{\s])['"]?(\d)['"]?\s*:\s*(-?\d+)""")
    // HTML 页的 `__CUSTOM_LEVEL=[…]` 行尾没有分号（直接换行接 `__AUTO_TRANS_FID`），
    // 不能强制要求 `;`；按行匹配并兼容分号可选，避免贪婪跨行吞掉后续脚本。
    private val CUSTOM_LEVEL_RE = Regex("""__CUSTOM_LEVEL\s*=\s*(\[.*])[ \t]*;?[ \t]*$""", RegexOption.MULTILINE)
    private val ATTACH_BASE_RE = Regex("""__ATTACH_BASE_VIEW\s*=\s*['"]([^'"]+)['"]""")

    /** `commonui.postArg.proc( … )` / `commonui.postArg.setDefault( … )` 的参数串。 */
    private const val MARK_PROC = "commonui.postArg.proc"
    private const val MARK_SET_DEFAULT = "commonui.postArg.setDefault"
    private const val MARK_SET_ALL = "commonui.userInfo.setAll"
    private const val MARK_ALERT = "commonui.loadAlertInfo"
    private const val MARK_ATTACH = "ubbcode.attach.load"

    fun parse(
        html: String,
        tid: Long,
        pageHint: String?,
        filterAuthorId: Long? = null,
        filterAnonym: Boolean = false,
    ): TopicPage {
        val doc = Jsoup.parse(html)

        val setDefault = splitArgs(balancedArgs(html, MARK_SET_DEFAULT).orEmpty())
        val fid = num(setDefault.getOrNull(0)) ?: 0L
        val stid = num(setDefault.getOrNull(1)) ?: 0L
        val topicId = num(setDefault.getOrNull(2))?.takeIf { it > 0 } ?: tid
        val authorId = num(setDefault.getOrNull(3)) ?: 0L
        val typeBits = num(setDefault.getOrNull(10))?.toInt() ?: 0
        val allReplies = num(setDefault.getOrNull(11))?.toInt() ?: 0
        val lastPostTime = num(setDefault.getOrNull(12)) ?: 0L

        val pageRaw = PAGE_RE.find(doc.html())?.groupValues?.get(1)
        var totalPages = 1
        var curPage = pageHint?.toIntOrNull() ?: 1
        var rowsPage = 20
        if (pageRaw != null) {
            val nums = PAGE_NUM_RE.findAll(pageRaw).associate { it.groupValues[1] to it.groupValues[2].toInt() }
            totalPages = nums["1"] ?: 1
            curPage = nums["2"] ?: curPage
            rowsPage = nums["3"] ?: 20
        }

        val userTable = parseSetAll(html)
        val users: Map<Long, NgaUser> = TopicUserTables.users(userTable)
        val groups = TopicUserTables.groups(userTable?.get("__GROUPS"))
        val medals = TopicUserTables.medals(userTable?.get("__MEDALS"))
        val reputationEl = userTable?.get("__REPUTATIONS")
        val reputation = TopicUserTables.reputation(reputationEl)
        val reputationNames = reputation?.names ?: TopicUserTables.reputationNames(reputationEl)
        val customLevels = TopicUserTables.customLevels(CUSTOM_LEVEL_RE.find(html)?.groupValues?.get(1))

        val posts = parsePosts(doc, topicId, fid)
        val maxLou = posts.lastOrNull()?.lou ?: 0
        // HTML 页没有 `__ROWS`（实测 2026-12-30，TopicReadApi.md §17 更正）：
        // - 多页视图：筛选视图（只看作者/只看匿名）取「末页起点 + 末槽 lou」兜下限；全帖视图直接用全帖回复数+1；
        // - 单页视图（无 `__PAGE`）：`__ROWS` 仍是**筛选后**总楼层数（lou 为 0 起连续筛选序列号），
        //   取 maxLou+1；**不能**用 `setDefault[11]+1`（全帖回复数+1）——只看作者的单页筛选视图
        //   （如 tid=37938704&authorid=60871278：7 行 lou=0..6，__ROWS=7）会被算成 227111 层 → 分页器
        //   显示全帖页数（本次修复的 bug）。全帖单页视图才用 allReplies+1。
        // 注意：`setDefault[3]`（上面的 authorId）是**主题作者**（= `__T.authorid`），不是筛选条件，
        // 筛选只能由调用方传进来（HTML 里没有 DOM/变量可直接区分当前是否只看作者）。
        val filterView = (filterAuthorId ?: 0L) > 0 || filterAnonym
        val totalRows = when {
            filterView && totalPages > 1 -> maxOf((totalPages - 1) * rowsPage + 1, maxLou + 1)
            filterView -> maxOf(maxLou + 1, posts.size, 1)
            allReplies > 0 -> allReplies + 1
            totalPages > 1 -> maxOf((totalPages - 1) * rowsPage + 1, maxLou + 1)
            else -> maxOf(maxLou + 1, posts.size, 1)
        }

        val title = doc.getElementById("currentTopicName")?.text()?.trim().orEmpty()
        val author = users[authorId]
        val mainPost = posts.firstOrNull { it.lou == 0 }
        val header = TopicHeader(
            tid = topicId,
            fid = fid,
            subject = title,
            author = author?.username.orEmpty(),
            authorid = authorId,
            replies = if (allReplies > 0) allReplies else (totalRows - 1).coerceAtLeast(0),
            type = typeBits,
            postdate = mainPost?.postdate ?: 0L,
            lastpost = lastPostTime,
            // HTML 没有 __T.topic_misc，但 setDefault[1] 就是合集 stid；回填最小合法串，
            // 让 TopicHeader.collectionId 在降级页仍可用。
            topicMisc = TopicMisc.encodeStid(stid),
        )
        val attachBase = ATTACH_BASE_RE.find(html)?.groupValues?.get(1)?.trim()?.trimEnd('/')
            ?.takeIf { it.isNotEmpty() }?.let { "$it/attachments" }

        return TopicPage(
            header = header,
            posts = posts,
            users = users,
            totalRows = totalRows,
            page = curPage,
            rowsPage = rowsPage,
            forumName = doc.getElementById("currentForumName")?.text()?.trim()?.takeIf { it.isNotEmpty() },
            // HTML 页有 __ATTACH_BASE_VIEW（不带 /attachments 后缀），按官方 bbscode.js 口径补全；
            // 缺失时留 null，由 UI 按 img.nga.cn/attachments 兜底。
            attachBase = attachBase,
            userMeta = TopicUserMeta(
                groups = groups,
                medals = medals,
                reputationKind = reputation?.kind,
                reputationName = reputation?.name,
                reputationNames = reputationNames,
                reputationValues = reputation?.values.orEmpty(),
                customLevels = customLevels,
            ),
            // 投票 / 投注（5.10）：HTML 降级形态里投票是 postArg.setDefault 的第 9 个实参（下标 8），
            // 与 JSON 形态的 __T.post_misc_var.vote 是同一份数据（§9.44 第 1 条）。
            vote = VoteParser.parse(unquote(setDefault.getOrNull(8)), topicId),
        )
    }

    /**
     * 逐楼解析：每个 `table.forumbox.postbox` 后面紧跟一段 `<script>`，
     * 里面的 `postArg.proc(…)` 参数与官方 `arg` 表一致（去掉 `$(…)` DOM 实参后的下标）：
     * `0=lou, 3=pid, 4=type, 6=authorid, 7=postTime, 8="recommend,score,score2", 12=fromClient,
     * 15=atItem`（礼物 `id,count,…` 成对串，对应 JSON 形态根部 `"14"`）。
     */
    private fun parsePosts(doc: Document, topicId: Long, fid: Long): List<TopicPost> {
        val out = ArrayList<TopicPost>(doc.getElementsByClass("postbox").size)
        doc.getElementsByClass("postbox").forEach { box ->
            val script = box.nextElementSibling()?.takeIf { it.tagName() == "script" }?.data() ?: return@forEach
            val args = splitArgs(balancedArgs(script, MARK_PROC).orEmpty())
                .filterNot { it.startsWith("$") }
            if (args.size < 5) return@forEach
            val lou = num(args.getOrNull(0))?.toInt() ?: return@forEach
            val rec = args.getOrNull(8)?.split(',')
            val timestamp = num(args.getOrNull(7)) ?: 0L
            val content = contentOf(doc.getElementById("postcontent$lou"))
            out += TopicPost(
                pid = num(args.getOrNull(3)) ?: 0L,
                fid = fid,
                tid = topicId,
                authorid = num(args.getOrNull(6)) ?: 0L,
                type = num(args.getOrNull(4))?.toInt() ?: 0,
                recommend = rec?.getOrNull(0)?.trim()?.toIntOrNull() ?: 0,
                score = rec?.getOrNull(1)?.trim()?.toIntOrNull() ?: 0,
                score2 = rec?.getOrNull(2)?.trim()?.toIntOrNull() ?: 0,
                postdate = timestamp,
                subject = doc.getElementById("postsubject$lou")?.text()?.trim().orEmpty(),
                alterinfo = alterInfoOf(doc, lou),
                content = content,
                lou = lou,
                contentLength = num(args.getOrNull(9))?.toInt() ?: content.length,
                fromClient = unquote(args.getOrNull(12)).orEmpty(),
                postdateTimestamp = timestamp,
                // 楼中楼：`#comment_for_<lou>` 区块内的 `.comment_c` 项（与 JSON `comment` 字段同构）。
                comments = parseCommentList(doc, box, topicId, fid, "comment_for_"),
                // 热评：`#hightlight_for_<lou>` 区块内的 `.comment_c` 项（与 JSON `hotreply` 同构）。
                hotReplies = parseCommentList(doc, box, topicId, fid, "hightlight_for_"),
                attachs = attachmentsOf(doc, lou),
                // 礼物（帖子道具）：atItem 成对串（`id,count,id,count…`），字符串形态交给
                // PostGift.parse 归一；缺实参留 null，按无礼物处理。
                giftRaw = args.getOrNull(15)?.let { unquote(it) }?.takeIf { it.isNotEmpty() }
                    ?.let { JsonPrimitive(it) },
            )
        }
        return out.sortedBy { it.lou }
    }

    /**
     * 楼中楼 / 热点回复列表：`#<prefix><lou>` 下的每个 `.comment_c` 是一条评论。
     * 热评前缀实测是 `hightlight_for_`（官方拼写就是 `hightlight`），普通楼中楼是 `comment_for_`；
     * 两者 DOM 与 proc 参数完全同构（普通楼中楼 `type=1`，热评 `type` 为热评标识）。
     *
     * 评论脚本也是 `commonui.postArg.proc(...)`，但 `signC` / `postBtnC` 在页面里是 `null`
     * 而不是 `$()`，所以**不能先过滤 `$()` 再按紧凑下标取值**；这里保留原始实参位置，
     * 按官方 `postArg.arg` 表直取：`0=i`、`10=pid`、`11=type`、`13=pAid`、`14=postTime`、
     * `15=recommend,score,score_2`、`16=cLength`、`19=fromClient`、`22=atItem`。
     * HTML 里评论 proc 不提供 `comment_to_id` / `reply_to` / `alterinfo` / `attachs`。
     */
    private fun parseCommentList(
        doc: Document,
        box: Element,
        topicId: Long,
        fid: Long,
        containerPrefix: String,
    ): List<TopicPost> {
        val container = box.selectFirst("[id^=$containerPrefix]") ?: return emptyList()
        val out = ArrayList<TopicPost>()
        container.getElementsByClass("comment_c").forEach { item ->
            val script = item.getElementsByTag("script").firstOrNull()?.data() ?: return@forEach
            val args = splitArgs(balancedArgs(script, MARK_PROC).orEmpty())
            val commentId = unquote(args.getOrNull(0)) ?: return@forEach
            val pid = num(args.getOrNull(10))?.takeIf { it > 0 } ?: return@forEach
            val content = contentOf(doc.getElementById("postcomment$commentId"))
            val rec = unquote(args.getOrNull(15))?.split(',')
            val timestamp = num(args.getOrNull(14)) ?: 0L
            out += TopicPost(
                pid = pid,
                fid = fid,
                tid = topicId,
                authorid = num(args.getOrNull(13)) ?: 0L,
                type = num(args.getOrNull(11))?.toInt() ?: 0,
                recommend = rec?.getOrNull(0)?.trim()?.toIntOrNull() ?: 0,
                score = rec?.getOrNull(1)?.trim()?.toIntOrNull() ?: 0,
                score2 = rec?.getOrNull(2)?.trim()?.toIntOrNull() ?: 0,
                postdate = timestamp,
                subject = doc.getElementById("postcommentsubject$commentId")?.text()?.trim().orEmpty(),
                content = content,
                lou = 0,
                contentLength = num(args.getOrNull(16))?.toInt() ?: content.length,
                fromClient = unquote(args.getOrNull(19)).orEmpty(),
                postdateTimestamp = timestamp,
                giftRaw = args.getOrNull(22)?.let { unquote(it) }?.takeIf { it.isNotEmpty() && it != "0" }
                    ?.let { JsonPrimitive(it) },
            )
        }
        return out
    }

    /**
     * 改动 / 处罚记录：`#alertc<lou>` 紧跟的 `<script>commonui.loadAlertInfo('<alterinfo>','alertc<lou>')</script>`。
     * 首参是原始 `alterinfo` 串（含实际制表符，内容可能为空）；与 JSON `__R[n].alterinfo` 同值。
     */
    private fun alterInfoOf(doc: Document, lou: Int): String {
        val script = doc.getElementById("alertc$lou")
            ?.nextElementSibling()
            ?.takeIf { it.tagName() == "script" }
            ?.data()
            ?: return ""
        val args = splitArgs(balancedArgs(script, MARK_ALERT).orEmpty())
        return unquoteJs(args.getOrNull(0)).orEmpty()
    }

    /**
     * 楼层附件：`#postattach<lou>` 紧跟的
     * `<script>ubbcode.attach.load('postattach<lou>','postcontent<lou>',[ {aid:'',url:'…',…} ],…)</script>`。
     * 第 3 个实参是单引号 + 裸键 JS 数组，经 [LooseJson.normalize] 后交给 [AttachListSerializer]。
     */
    private fun attachmentsOf(doc: Document, lou: Int): List<AttachItem> {
        val script = doc.getElementById("postattach$lou")
            ?.nextElementSibling()
            ?.takeIf { it.tagName() == "script" }
            ?.data()
            ?: return emptyList()
        val args = splitArgs(balancedArgs(script, MARK_ATTACH).orEmpty())
        val arrayRaw = args.getOrNull(2)?.trim()?.takeIf { it.startsWith("[") } ?: return emptyList()
        val normalized = runCatching {
            LooseJson.normalize(jsSingleQuotedToJson(arrayRaw))
        }.getOrNull() ?: return emptyList()
        val element = runCatching { json.parseToJsonElement(normalized) }.getOrNull() ?: return emptyList()
        return runCatching { AttachListSerializer.parse(element) }.getOrDefault(emptyList())
    }

    /** 把 JS 单引号字符串字面量转成 JSON 双引号字符串字面量（只改字符串，不动裸键）。 */
    private fun jsSingleQuotedToJson(raw: String): String {
        val sb = StringBuilder(raw.length + 16)
        var i = 0
        while (i < raw.length) {
            when (val c = raw[i]) {
                '\'' -> {
                    sb.append('"')
                    i++
                    while (i < raw.length) {
                        val ch = raw[i]
                        if (ch == '\\' && i + 1 < raw.length) {
                            val n = raw[i + 1]
                            when (n) {
                                '\'' -> sb.append('\'')
                                '"' -> sb.append("\\\"")
                                else -> sb.append('\\').append(n)
                            }
                            i += 2
                        } else if (ch == '\'') {
                            sb.append('"')
                            i++
                            break
                        } else if (ch == '"') {
                            sb.append("\\\"")
                            i++
                        } else {
                            sb.append(ch)
                            i++
                        }
                    }
                }
                '"' -> {
                    sb.append(c)
                    i++
                    while (i < raw.length) {
                        val ch = raw[i]
                        sb.append(ch)
                        i++
                        if (ch == '\\' && i < raw.length) {
                            sb.append(raw[i])
                            i++
                        } else if (ch == '"') {
                            break
                        }
                    }
                }
                else -> {
                    sb.append(c)
                    i++
                }
            }
        }
        return sb.toString()
    }

    /** `#postcontent<lou>` 的 innerHTML → BBCode 源码：`<br>`→`\n`、块级标签补换行、实体两遍解码。 */
    private fun contentOf(el: Element?): String {
        if (el == null) return ""
        var s = el.html()
        s = s.replace(Regex("(?i)<br\\s*/?>"), "\n")
        s = s.replace(Regex("(?i)</(div|p|li|tr|table|blockquote)\\s*>"), "\n")
        s = s.replace(Regex("<[^>]*>"), "")
        // 服务端会把正文里的 `&` 转义成 `&amp;`，BBCode 源码里常常是 `&amp;amp;`（两遍）
        s = Entities.unescape(Entities.unescape(s))
        return s.trim()
    }

    /** `userInfo.setAll({…})`：括号平衡提取（签名里有 `);` 序列，朴素正则会被截断）。 */
    private fun parseSetAll(html: String): JsonObject? {
        val raw = balancedArgs(html, MARK_SET_ALL)?.takeIf { it.isNotBlank() } ?: return null
        val normalized = runCatching { LooseJson.normalize(raw) }.getOrNull() ?: return null
        return runCatching { json.parseToJsonElement(normalized) as? JsonObject }.getOrNull()
    }

    /* ==================== JS 实参解析 ==================== */

    /**
     * 从 `marker( … )` 里取出括号内的参数串（引号感知 + 括号深度平衡）。
     *
     * `marker` 不带 `(`，本函数自己跳到第一个 `(`；遇到字符串外的 `;` 说明这不是一次调用，
     * 直接放弃（避免一路吸到页面末尾）。
     */
    internal fun balancedArgs(src: String, marker: String): String? {
        val mark = src.indexOf(marker)
        if (mark < 0) return null
        var i = mark + marker.length
        while (i < src.length && src[i] != '(') {
            if (src[i] == ';' || src[i] == '<') return null
            i++
        }
        if (i >= src.length) return null
        val sb = StringBuilder(256)
        var depth = 0
        var quote = '\u0000'
        while (i < src.length) {
            val c = src[i]
            if (quote != '\u0000') {
                if (c == quote) quote = '\u0000'
                sb.append(c)
            } else {
                when (c) {
                    '\'', '"' -> { quote = c; sb.append(c) }
                    '(' -> { depth++; if (depth > 1) sb.append(c) }
                    ')' -> {
                        depth--
                        if (depth == 0) return sb.toString()
                        sb.append(c)
                    }
                    else -> sb.append(c)
                }
            }
            i++
        }
        return null
    }

    /** 按顶层逗号切参数，引号内与括号/方括号内的逗号不切（`"0,44,0"`、`$('postcontent0')`）。 */
    internal fun splitArgs(src: String): List<String> {
        if (src.isBlank()) return emptyList()
        val out = ArrayList<String>(24)
        val sb = StringBuilder()
        var depth = 0
        var quote = '\u0000'
        for (c in src) {
            when {
                quote != '\u0000' -> {
                    sb.append(c)
                    if (c == quote) quote = '\u0000'
                }
                c == '\'' || c == '"' -> { quote = c; sb.append(c) }
                c == '(' || c == '[' || c == '{' -> { depth++; sb.append(c) }
                c == ')' || c == ']' || c == '}' -> { depth--; sb.append(c) }
                c == ',' && depth == 0 -> { out += sb.toString().trim(); sb.setLength(0) }
                else -> sb.append(c)
            }
        }
        if (sb.isNotBlank()) out += sb.toString().trim()
        return out
    }

    /** JS 实参里的数字：可能是裸数字 `0`，也可能被引号包成字符串 `'67072949'`（实测作者 uid 就是这种）。 */
    private fun num(raw: String?): Long? = unquote(raw)?.toLongOrNull()

    /** JS 单/双引号字符串字面量 → 原值；`null` / 空串返回 null。 */
    private fun unquote(raw: String?): String? {
        val s = raw?.trim() ?: return null
        if (s.isEmpty() || s == "null") return null
        return if (s.length >= 2 && (s.first() == '\'' || s.first() == '"') && s.last() == s.first()) {
            s.substring(1, s.length - 1).trim().ifEmpty { null }
        } else {
            s
        }
    }

    /**
     * 保留内部空白并解 JS 转义的字符串字面量（`alterinfo` 用，首尾制表符有意义）。
     * 仅支持常见转义 `\\ \' \" \n \r \t \uXXXX`；其他 `\x` 原样保留字符 x。
     */
    private fun unquoteJs(raw: String?): String? {
        val s = raw?.trim() ?: return null
        if (s.isEmpty() || s == "null") return null
        val quote = s.first()
        if (s.length < 2 || (quote != '\'' && quote != '"') || s.last() != quote) return s
        val inner = s.substring(1, s.length - 1)
        val sb = StringBuilder(inner.length)
        var i = 0
        while (i < inner.length) {
            val c = inner[i]
            if (c == '\\' && i + 1 < inner.length) {
                when (val n = inner[i + 1]) {
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    '\\' -> sb.append('\\')
                    '\'' -> sb.append('\'')
                    '"' -> sb.append('"')
                    'u' -> {
                        if (i + 5 < inner.length) {
                            val code = inner.substring(i + 2, i + 6).toIntOrNull(16)
                            if (code != null) {
                                sb.append(code.toChar())
                                i += 6
                                continue
                            }
                        }
                        sb.append('u')
                    }
                    else -> sb.append(n)
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString().ifEmpty { null }
    }
}

private fun splitArgs(src: String) = TopicHtmlParser.splitArgs(src)
private fun balancedArgs(src: String, marker: String) = TopicHtmlParser.balancedArgs(src, marker)