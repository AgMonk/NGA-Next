package com.nga.webapi.model

/** 会话/消息里的用户简项（`all_user` 制表符串拆出）。 */
data class MessageParticipant(
    val uid: Long,
    val username: String,
)

/** 私信会话列表项（`MessageApi.md` §1 + web-vite `message.ts` 同源字段，`__output=8`）。 */
data class MessageThread(
    val mid: Long,
    val subject: String,
    /** 置顶/系统等业务位（原样保留）。 */
    val bit: Int,
    val posts: Int,
    /** 创建时间（unix 秒）。 */
    val time: Long,
    /** 最后变更时间（unix 秒）——列表排序依据。 */
    val lastModify: Long,
    /** 发起人 uid（0 = 系统会话）。 */
    val from: Long,
    val fromUsername: String,
    val lastFrom: Long,
    val lastFromUsername: String,
    /** 参与者（含自己；`all_user` 是 `uid\t用户名\t…` 真实制表符串）。 */
    val participants: List<MessageParticipant>,
)

/** 会话列表页：`data["0"]` = 数字键会话 + `currentPage`/`rowsPerPage` 标量（标量跳过）。 */
data class MessageThreadPage(
    val threads: List<MessageThread>,
    val currentPage: Int,
    val rowsPerPage: Int,
)

/** 单条私信（`act=read` 的 `allmsgs` 条目）。 */
data class MessageEntry(
    val id: Long,
    /** 发送者 uid（0 = 系统）。 */
    val from: Long,
    val time: Long,
    val subject: String,
    val content: String,
    val bit: Int,
    /** 本条附带的参与者串（`data["2"]`；仅首条消息带，后续为空）。 */
    val participants: List<MessageParticipant>,
)

/** `userInfo` 用户卡片（阅读页按 uid 为键）。 */
data class MessageUserCard(
    val uid: Long,
    val username: String,
    val avatar: String?,
    val groupid: Long?,
    val memberid: Long?,
    /** 头衔文案（系统账号为「系统账号」）。 */
    val honor: String?,
)

/** 会话阅读结果。 */
data class MessageThreadDetail(
    val messages: List<MessageEntry>,
    /** 下页页码；**空串 = 没有更多**（实测形态是字符串）。 */
    val nextPage: String,
    val subjectBit: Int,
    /** uid → 用户卡片（系统会话含 uid=0 的 `#SYSTEM#` 卡）。 */
    val users: Map<String, MessageUserCard>,
) {
    /** 系统会话判定（§9.21/9.23 实测：只认 userInfo 卡片三特征，groupid/memberid 不可用）。 */
    val isSystemSession: Boolean
        get() = users.values.any {
            it.uid <= 0 || it.username.trim() == "#SYSTEM#" || it.honor?.trim() == "系统账号"
        }

    /**
     * 会话参与用户（阅读页展示/移除列表用）：先取 `userInfo` 卡片（排除 uid<=0 与 `#SYSTEM#`
     * 系统卡），再用首条消息 `data["2"]` 参与者串补齐；按 uid 去重，保持原顺序。
     * （§9.13 补充事实 2：参与者以 userInfo / 列表 all_user 为准，不逐条读 `data["2"]`。）
     */
    val participants: List<MessageParticipant>
        get() {
            val out = mutableListOf<MessageParticipant>()
            val seen = mutableSetOf<Long>()
            users.values
                .filter { it.uid > 0 && it.username.trim() != "#SYSTEM#" }
                .forEach { card -> if (seen.add(card.uid)) out += MessageParticipant(card.uid, card.username) }
            messages.flatMap { it.participants }.forEach { p ->
                if (p.uid > 0 && seen.add(p.uid)) out += p
            }
            return out
        }
}
