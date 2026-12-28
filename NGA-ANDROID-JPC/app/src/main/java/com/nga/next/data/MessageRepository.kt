package com.nga.next.data

import com.nga.webapi.api.MessageApi
import com.nga.webapi.model.MessageBlockedUser
import com.nga.webapi.model.MessageThread
import com.nga.webapi.model.MessageThreadDetail
import com.nga.webapi.model.MessageThreadPage

/** 私信（9.5–9.8 / 2.6）仓库：会话列表/阅读 + 新建/回复 + 退出/删除 + 黑名单管理。抽接口为了 VM 状态机可测。 */
interface MessageRepository {

    /** 会话列表：`last_modify` 倒序已由 API 层排好。 */
    suspend fun list(page: Int = 1): MessageThreadPage

    /** 阅读会话：`nextPage` 空串 = 到底。 */
    suspend fun read(mid: Long, page: Int = 1): MessageThreadDetail

    /** 新建私信（`to` 逗号分隔 UID/用户名；普通账号每日 1 个新对话配额）。 */
    suspend fun new(subject: String, content: String, to: String): String

    /** 回复私信（成功后由调用方刷新阅读页）。 */
    suspend fun reply(mid: Long, content: String): String

    /** 邀请/添加参与者（`act=add`；对被添加者等同新对话，受同一每日配额）。 */
    suspend fun addParticipant(mid: Long, to: String): String

    /** 移除参与者（`act=leave_topic`，`luid=被移除用户`；宽松语义，§9.13）。 */
    suspend fun removeParticipant(mid: Long, uid: Long): String

    /** 退出会话（`luid=自己`；宽松语义，§9.13）。 */
    suspend fun leaveThread(mid: Long, selfUid: Long): String

    /** 删除会话（普通账号实测一律「权限不够」，报错透传）。 */
    suspend fun deleteThread(mid: Long): String

    /** 黑名单列表（9.8：§7–§9 实测闭环）。 */
    suspend fun blockList(): List<MessageBlockedUser>

    /** 加入黑名单（UID，可批量）。 */
    suspend fun blockAdd(uids: List<Long>): String

    /** 移出黑名单。 */
    suspend fun blockRemove(uids: List<Long>): String
}

class DefaultMessageRepository(private val api: MessageApi) : MessageRepository {

    override suspend fun list(page: Int) = api.list(page)

    override suspend fun read(mid: Long, page: Int) = api.read(mid, page)

    override suspend fun new(subject: String, content: String, to: String): String =
        api.new(subject, content, to)

    override suspend fun reply(mid: Long, content: String): String = api.reply(mid, content)

    override suspend fun addParticipant(mid: Long, to: String): String = api.addParticipant(mid, to)

    override suspend fun removeParticipant(mid: Long, uid: Long): String = api.removeParticipant(mid, uid)

    override suspend fun leaveThread(mid: Long, selfUid: Long): String = removeParticipant(mid, selfUid)

    override suspend fun deleteThread(mid: Long): String = api.deleteThread(listOf(mid))

    override suspend fun blockList(): List<MessageBlockedUser> = api.blockList()

    override suspend fun blockAdd(uids: List<Long>): String = api.blockAdd(uids)

    override suspend fun blockRemove(uids: List<Long>): String = api.blockRemove(uids)
}

/** 阅读页需要把「发送者 uid → 用户名」解析出来；列表项/消息条目的参与者表兜底。 */
fun MessageThreadDetail.usernameOf(uid: Long): String =
    users[uid.toString()]?.username
        ?: users.values.firstOrNull { it.uid == uid }?.username
        ?: ""

/** 会话行的展示标题（列表项参与者表兜底）。 */
fun MessageThread.displayTitle(): String = subject.ifBlank {
    participants.joinToString("、") { it.username }.ifBlank { "会话 $mid" }
}

/** 会话行是否系统会话（发起人 from=0；阅读页里还有 userInfo 卡片可确认）。 */
fun MessageThread.isSystemThread(): Boolean = from <= 0

/**
 * 阅读页消息的展示顺序（对齐 web-vite `MessagesView.vue` 的 `displayMessages`）：
 * - 普通会话：按服务端返回的时间升序（旧→新，与底部回复框衔接）；
 * - **系统会话**（`#SYSTEM#` 通知类，由系统发起、不可回复）：按时间**降序**（新→旧），最新通知置顶。
 *
 * 只在展示层排序，不动仓库层的原始列表（分页/刷新逻辑仍按服务端顺序处理）。
 */
fun messageThreadDisplayMessages(
    messages: List<com.nga.webapi.model.MessageEntry>,
    isSystemSession: Boolean,
): List<com.nga.webapi.model.MessageEntry> =
    if (!isSystemSession) messages else messages.sortedByDescending { it.time }
