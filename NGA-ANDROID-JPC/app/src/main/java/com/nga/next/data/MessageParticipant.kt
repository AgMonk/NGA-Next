package com.nga.next.data

import com.nga.webapi.model.MessageParticipant
import com.nga.webapi.model.MessageThreadDetail

/**
 * 收件人/参与者输入归一化（新建私信、回复页邀请共用口径，对齐 web-vite `to` 字段与官方 JS）：
 * - 分隔符：英文逗号 `,`、中文逗号 `，`、空白（空格/制表/换行）；
 * - 去首尾空白；空串丢弃；
 * - 纯数字按 UID 记录；非数字按用户名原样记录；
 * - 数字 token 按 uid 去重；重复用户名同样去重；`uid <= 0` 丢弃。
 */
fun normalizeRecipients(raw: String): List<MessageParticipant> {
    val tokens = raw.split(Regex("[,，\\s]+")).map { it.trim() }.filter { it.isNotEmpty() }
    val out = mutableListOf<MessageParticipant>()
    val seenUids = mutableSetOf<Long>()
    val seenNames = mutableSetOf<String>()
    for (token in tokens) {
        val uid = token.toLongOrNull()
        if (uid != null) {
            if (uid <= 0 || !seenUids.add(uid)) continue
            out += MessageParticipant(uid, token)
        } else {
            if (!seenNames.add(token)) continue
            out += MessageParticipant(0L, token)
        }
    }
    return out
}

/** 组装写接口 `to` 表单串：UID 直用数字，用户名原样；逗号分隔（`act=new|add` 口径）。 */
fun List<MessageParticipant>.joinRecipients(): String =
    joinToString(",") { if (it.uid > 0) it.uid.toString() else it.username }

/** 展示用 token：UID 参与者显示 uid，用户名参与者显示名字（chip 文案兜底）。 */
fun MessageParticipant.displayToken(): String = if (uid > 0) uid.toString() else username

/** 收件人身份键：UID 参与者按 `u<uid>`，用户名参与者按 `n<名字>`，用于 chip 移除去重匹配。 */
fun MessageParticipant.recipientKey(): String = if (uid > 0) "u$uid" else "n$username"

/** 排除自己后的会话参与用户（邀请/移除列表展示用；系统卡已在模型层排除）。 */
fun MessageThreadDetail.participantsExcludingSelf(selfUid: Long?): List<MessageParticipant> =
    participants.filter { selfUid == null || it.uid != selfUid }
