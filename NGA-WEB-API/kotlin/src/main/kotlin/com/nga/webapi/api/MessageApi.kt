package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.requireOk
import com.nga.webapi.model.MessageBlockedUser
import com.nga.webapi.model.MessageEntry
import com.nga.webapi.model.MessageParticipant
import com.nga.webapi.model.MessageThread
import com.nga.webapi.model.MessageThreadDetail
import com.nga.webapi.model.MessageThreadPage
import com.nga.webapi.model.MessageUserCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 私信/短消息（9.5–9.7），契约见 `MessageApi.md` + `00-conventions.md` §9.13/§9.15。
 *
 * - 读（`list`/`read`）走 `__output=8`（GBK 直出，web-vite 同款）；`data["0"]` 是业务对象，
 *   同层的 `currentPage`/`rowsPerPage` 是标量（遍历按「值为对象」过滤）。
 * - **`all_user` 值内含未转义真实制表符**（§9.13，`read.php` 同病）——JSON 解析前必须把
 *   裸 0x09 换成 `\t` 转义，否则 kotlinx 直接解析失败。
 * - 写（new/reply/add/leave_topic/del_topic）统一 web-vite 实测形态：
 *   query `act=<动作>&raw=3&__output=11&__inchst=UTF8` + 表单 body；回执 `data[0]="操作成功"`
 *   （11 形态是数组，8 形态是数字键对象，[Envelope.textAt] 双兼容）。
 * - `new`/`add` 受「你每天只能发起1个新对话」每日配额；`del_topic` 普通账号一律「权限不够」
 *   （§9.13/§9.14 实测，客户端报错透传）。
 */
class MessageApi(private val client: NgaClient) {

    /** 会话列表（9.5）：按 `last_modify` 倒序（服务端顺序不稳定，客户端统一排）。 */
    suspend fun list(page: Int = 1): MessageThreadPage = withContext(Dispatchers.IO) {
        val raw = client.getRaw(
            PATH,
            params = mapOf(
                "__lib" to LIB, "__act" to LIB, "act" to "list",
                "page" to page.toString(),
                "__output" to "8",
            ),
            decode = DecodeMode.GB18030,
        )
        val env = Envelope.parse(escapeTabs(raw)).requireOk(raw)
        val pageObj = env.element?.objAt("0")
            ?: throw NgaApiException.ParseError("message list data[0] 不是对象：${raw.take(120)}")

        val threads = mutableListOf<MessageThread>()
        for ((_, el) in pageObj) {
            val o = el as? JsonObject ?: continue // currentPage/rowsPerPage 等标量跳过
            val mid = o.longAt("mid") ?: continue
            threads += MessageThread(
                mid = mid,
                subject = o.strOr("subject") ?: "",
                bit = o.longAt("bit")?.toInt() ?: 0,
                posts = o.longAt("posts")?.toInt() ?: 0,
                time = o.longAt("time") ?: 0L,
                lastModify = o.longAt("last_modify") ?: 0L,
                from = o.longAt("from") ?: 0L,
                fromUsername = o.strOr("from_username") ?: "",
                lastFrom = o.longAt("last_from") ?: 0L,
                lastFromUsername = o.strOr("last_from_username") ?: "",
                participants = parseUserTabs(o.strOr("all_user")),
            )
        }
        threads.sortByDescending { it.lastModify }
        MessageThreadPage(
            threads = threads,
            currentPage = pageObj.primitiveAt("currentPage")?.content?.toIntOrNull() ?: page,
            rowsPerPage = pageObj.primitiveAt("rowsPerPage")?.content?.toIntOrNull() ?: 0,
        )
    }

    /** 阅读会话（9.5）：消息按 time/id 正序；`nextPage` 空串 = 到底。 */
    suspend fun read(mid: Long, page: Int = 1): MessageThreadDetail = withContext(Dispatchers.IO) {
        val raw = client.getRaw(
            PATH,
            params = mapOf(
                "__lib" to LIB, "__act" to LIB, "act" to "read",
                "mid" to mid.toString(),
                "page" to page.toString(),
                "__output" to "8",
            ),
            decode = DecodeMode.GB18030,
        )
        val env = Envelope.parse(escapeTabs(raw)).requireOk(raw)
        val box = env.element?.objAt("0")
            ?: throw NgaApiException.ParseError("message read data[0] 不是对象：${raw.take(120)}")

        val messages = mutableListOf<MessageEntry>()
        when (val all = box["allmsgs"]) {
            is JsonArray -> all.forEach { addMessage(messages, it) }
            is JsonObject -> all.values.forEach { addMessage(messages, it) }
            else -> { /* 空会话无 allmsgs，保持空列表 */ }
        }
        messages.sortWith(compareBy({ it.time }, { it.id }))

        val users = linkedMapOf<String, MessageUserCard>()
        val info = box["userInfo"] as? JsonObject
        for ((k, v) in info ?: emptyMap()) {
            // userInfo 里混着 __GROUPS 之类元数据键，只收纯数字 uid 键（web-vite 同口径）
            if (!k.matches(Regex("\\d+"))) continue
            val o = v as? JsonObject ?: continue
            users[k] = MessageUserCard(
                uid = o.longAt("uid") ?: k.toLongOrNull() ?: 0L,
                username = o.strOr("username") ?: "",
                avatar = o.strOr("avatar"),
                groupid = o.longAt("groupid"),
                memberid = o.longAt("memberid"),
                honor = o.strOr("honor"),
            )
        }
        // nextPage 空串 = 到底；空串被 LooseJson 归一成 JsonNull（content 是 "null"），必须过滤
        val nextPage = (box["nextPage"] as? JsonPrimitive)
            ?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content?.trim().orEmpty()
        MessageThreadDetail(
            messages = messages,
            nextPage = nextPage,
            subjectBit = box.primitiveAt("subjectBit")?.content?.toIntOrNull() ?: 0,
            users = users,
        )
    }

    /** 新建私信（9.6）：`to` 逗号分隔 UID/用户名；普通账号每日 1 个新对话配额。 */
    suspend fun new(subject: String, content: String, to: String): String =
        write("new", mapOf("subject" to subject.trim(), "content" to content.trim(), "to" to to))

    /** 回复私信（9.6）：subject 可空（标题不变）；成功后由调用方刷新阅读页。 */
    suspend fun reply(mid: Long, content: String, subject: String = ""): String =
        write("reply", mapOf("mid" to mid.toString(), "subject" to subject, "content" to content))

    /** 添加参与者（9.6）：对被添加者等同新对话，受同一每日配额。 */
    suspend fun addParticipant(mid: Long, to: String): String =
        write("add", mapOf("mid" to mid.toString(), "to" to to))

    /** 移除参与者（9.6）：`luid=自己` 即退出会话；宽松语义（未参与也回成功，§9.13）。 */
    suspend fun removeParticipant(mid: Long, luid: Long): String =
        write("leave_topic", mapOf("mid" to mid.toString(), "luid" to luid.toString()))

    /** 删除会话（9.7）：`mid` 可逗号批量；普通账号实测一律「权限不够」，报错透传。 */
    suspend fun deleteThread(mids: List<Long>): String =
        write("del_topic", mapOf("mid" to mids.joinToString(",")))

    // ---------- 私信黑名单（9.8 / 2.6，§7–§9 均实测闭环） ----------

    /**
     * 黑名单列表（`act=list_block`）：web-vite 读取固定用 `__output=8`——
     * `data["0"]` 内为数字键用户对象（`{"0":{uid,username,avatar},"1":{…}}`）；
     * 无黑名单时 `data["0"]` 是空对象（合法空态，不是错误）。
     */
    suspend fun blockList(): List<MessageBlockedUser> =
        withContext(Dispatchers.IO) {
            val raw = client.getRaw(
                PATH,
                params = mapOf(
                    "__lib" to LIB, "__act" to LIB, "act" to "list_block",
                    "__output" to "8",
                ),
                decode = DecodeMode.GB18030,
            )
            val env = Envelope.parse(raw).requireOk(raw)
            val box = env.element?.objAt("0") ?: JsonObject(emptyMap())
            box.values.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val uid = o.longAt("uid") ?: return@mapNotNull null
                MessageBlockedUser(
                    uid = uid,
                    username = o.strOr("username") ?: "",
                    avatar = o.strOr("avatar"),
                )
            }.sortedBy { it.username }
        }

    /** 加入黑名单（§8 实测闭环）：`buids` 为 UID，可逗号批量；回执 `data[0]="操作成功"`。 */
    suspend fun blockAdd(uids: List<Long>): String =
        write("add_block", mapOf("buids" to uids.joinToString(",")))

    /** 移出黑名单（§9 实测闭环）：形态同上。 */
    suspend fun blockRemove(uids: List<Long>): String =
        write("del_block", mapOf("buids" to uids.joinToString(",")))

    // ---------- 内部 ----------

    /** 写操作统一形态（web-vite 实测：query raw=3 + __output=11 + __inchst=UTF8，表单 body）。 */
    private suspend fun write(act: String, form: Map<String, String>): String =
        withContext(Dispatchers.IO) {
            val raw = client.postRaw(
                PATH,
                params = mapOf(
                    "__lib" to LIB, "__act" to LIB, "act" to act,
                    "raw" to "3", "__output" to "11", "__inchst" to "UTF8",
                ),
                form = form,
                // 11 形态 Content-Type 是 UTF-8（§9.18.1）；写回执是新文案，无旧数据 mojibake 风险
                decode = DecodeMode.UTF8,
            )
            val env = Envelope.parse(raw).requireOk(raw)
            env.textAt(0) ?: "操作成功"
        }

    private fun addMessage(target: MutableList<MessageEntry>, el: JsonElement) {
        val o = el as? JsonObject ?: return
        target += MessageEntry(
            id = o.longAt("id") ?: 0L,
            from = o.longAt("from") ?: 0L,
            time = o.longAt("time") ?: 0L,
            subject = o.strOr("subject") ?: "",
            content = o.strOr("content") ?: "",
            bit = o.longAt("bit")?.toInt() ?: 0,
            // 只有首条消息带 data["2"] 参与者串，后续 data 为 {}（§9.10 补充事实 2）
            participants = parseUserTabs(o.objAt("data")?.strOr("2")),
        )
    }

    private companion object {
        const val PATH = "/nuke.php"
        const val LIB = "message"

        /**
         * `all_user` 里的裸 0x09 制表符换成 `\t` 转义序列。
         * 已有转义是「反斜杠+t」两字符、不含裸 0x09，替换不冲突。
         */
        fun escapeTabs(raw: String): String = raw.replace("\t", "\\t")
    }
}

// ---------- 解析细节（文件顶层） ----------

/** `uid\t用户名\tuid\t用户名` → 用户数组；uid 非法/<=0 的对丢弃（web-vite `parseUserTabs` 同口径）。 */
fun parseUserTabs(raw: String?): List<MessageParticipant> {
    if (raw.isNullOrBlank()) return emptyList()
    val parts = raw.split('\t').map { it.trim() }
    val out = mutableListOf<MessageParticipant>()
    var i = 0
    while (i + 1 < parts.size) {
        val uid = parts[i].toLongOrNull() ?: run { i += 2; continue }
        if (uid > 0) out += MessageParticipant(uid, parts[i + 1])
        i += 2
    }
    return out
}

private fun JsonElement?.objAt(key: String): JsonObject? =
    (this as? JsonObject)?.get(key) as? JsonObject

private fun JsonObject.objAt(key: String): JsonObject? =
    this[key] as? JsonObject

private fun JsonObject.primitiveAt(key: String): JsonPrimitive? =
    this[key] as? JsonPrimitive

private fun JsonObject.longAt(key: String): Long? =
    (this[key] as? JsonPrimitive)?.content?.toLongOrNull()

private fun JsonObject.strOr(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content
