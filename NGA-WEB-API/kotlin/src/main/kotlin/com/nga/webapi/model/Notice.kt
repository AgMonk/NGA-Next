package com.nga.webapi.model

/**
 * 提醒消息条目（`NoticeApi.md` §1 实测形态 + `00-conventions.md` §9.21）。
 *
 * 字段名沿用官方 JS 的数字键（`_TYPE_*` / `_ABOUT_ID*`）；**字段 6 的语义按分组位区分**：
 * 回复类是 tid、私信类是会话 mid、系统类只是个数值。field 10（楼层/页号）语义存疑
 * （§9.21 附带发现 3），仅透传不参与跳转。
 */
data class NoticeItem(
    /** 类型枚举 1–17（`NoticeApi.md` §1 类型表）。 */
    val type: Int,
    /** field 1：回复类=fid；私信类=发起者 uid；道具评价=赠送者 uid；系统消息=0。 */
    val fid: Long,
    /** field 3：被提醒人（自己）。 */
    val uid: Long,
    /** field 2：触发者用户名；系统消息为 `#SYSTEM#`。 */
    val actorName: String,
    /** field 4：`UID:<uid>` 形态的引用串。 */
    val actorRef: String,
    /** field 5：主题标题 / 系统文案。 */
    val subject: String,
    /** field 6：回复类=tid；私信类=会话 mid；举报/系统=数值。 */
    val tid: Long,
    /**
     * field 7：type 1/2=**对方**的回复楼层 pid；type 15/17=**我的**被评价/被赞楼层 pid
     * （§9.21.3）；type 17 缺失即主楼（§9.21.3.1）。
     */
    val pid: Long,
    /** field 8：type 2/4 = 我被回复/被评论的楼层 pid。 */
    val relatedPid: Long,
    /** field 9：unix 秒时间戳（水位、排序、noticeKey 的唯一依据，§9.24.1）。 */
    val time: Long,
    /** field 10：语义存疑（实测非稳定页码），仅透传。 */
    val floor: Long,
    /** field 11：type 13/14 举报原因文本。 */
    val reason: String,
    /** field 13：type 13/14 举报分类。 */
    val category: String,
)

/** 私信事件类型（10=新私信 / 11=回复私信 / 12=邀请入会话），field 6 是会话 mid。 */
fun NoticeItem.isPrivateMessageEvent(): Boolean = type in 10..12

/**
 * 三分类信箱（官方 JS `notification.js:238` 的 tab 归并）：
 * - `reply`（tab 0）：分组 0 全部 + **分组 1 中的 type 10/11/12**（私信事件并入回复栏）；
 * - `message`（tab 1）：分组 1 中其余类型；
 * - `system`（tab 2）：分组 2（关键词监视 / IP 变化 / 点赞 type 17 等）。
 */
data class NoticeBox(
    val reply: List<NoticeItem> = emptyList(),
    val message: List<NoticeItem> = emptyList(),
    val system: List<NoticeItem> = emptyList(),
    /** 服务端 `unread` 标量：拉取即归零且观察到 256 等异常值（§9.21.1），仅供参考不可当未读数。 */
    val unread: Int = 0,
    /** 服务端 `lasttime` 标量：每次拉取都被刷新，不可做增量（§9.21.1）。 */
    val lasttime: Long = 0,
) {
    val isEmpty: Boolean get() = reply.isEmpty() && message.isEmpty() && system.isEmpty()
}
