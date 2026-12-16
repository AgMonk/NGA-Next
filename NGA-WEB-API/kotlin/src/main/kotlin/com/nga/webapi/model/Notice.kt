package com.nga.webapi.model

/**
 * 提醒消息分组位（对齐官方 JS `KEY._BIT_*` / web-vite `NoticeBit`）。
 *
 * - [REPLY] 0：回复 / 评论 / 提及 / 道具评价；
 * - [MSG] 1：私信会话（type 10/11/12）+ 举报（type 13/14）；
 * - [SYS] 2：系统（关键词监视 / IP 变化 / 点赞）。
 */
object NoticeBit {
    const val REPLY: Int = 0
    const val MSG: Int = 1
    const val SYS: Int = 2
}

/** 条目类型（官方 JS `_TYPE_*`，1–17；见 `NoticeApi.md` §1 类型表）。 */
object NoticeType {
    /** 回复主题：field7 = 对方的回复楼层。 */
    const val REPLY_TOPIC: Int = 1
    /** 回复回复：field7 = 对方回复楼层，field8 = 我的被回复楼层。 */
    const val REPLY_REPLY: Int = 2
    /** 评论主题。 */
    const val COMMENT_TOPIC: Int = 3
    /** 评论回复。 */
    const val COMMENT_REPLY: Int = 4
    /** 关键词监视（我的主题）。 */
    const val KEYWORD_WATCH_TOPIC: Int = 5
    /** 关键词监视（我的回复）。 */
    const val KEYWORD_WATCH_REPLY: Int = 6
    /** 提及主题。 */
    const val MENTION_TOPIC: Int = 7
    /** 提及回复。 */
    const val MENTION_REPLY: Int = 8
    /** IP 变化。 */
    const val IP_CHANGE: Int = 9
    /** 新私信会话。 */
    const val MESSAGE_NEW: Int = 10
    /** 回复私信。 */
    const val MESSAGE_REPLY: Int = 11
    /** 邀请加入私信会话。 */
    const val MESSAGE_ADD: Int = 12
    /** 举报主题。 */
    const val REPORT_TOPIC: Int = 13
    /** 举报回复。 */
    const val REPORT_REPLY: Int = 14
    /** 道具评价 / 帖子礼物：field7 = 我被评价的楼层。 */
    const val RECOMMEND_POST: Int = 15
    /** 版面级关键词监视。 */
    const val KEYWORD_WATCH: Int = 16
    /** 点赞：field7 = 被赞楼层；缺失即被赞主楼。 */
    const val UPVOTE: Int = 17
}

/**
 * 提醒消息条目（`NoticeApi.md` §1 实测形态 + `00-conventions.md` §9.21）。
 *
 * 字段名沿用官方 JS 的数字键（`_TYPE_*` / `_ABOUT_ID*`）；**字段 6 的语义按分组位区分**：
 * 回复类是 tid、私信类是会话 mid、系统类只是个数值。field 10（楼层/页号）语义存疑
 * （§9.21 附带发现 3），仅透传不参与跳转。
 *
 * [bit] 为服务端分组位（0/1/2）；解析自 `get_all` 的分组键。手工构造或老数据缺省时
 * 用 [noticeBitOf] 按类型回推兜底。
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
    /** 分组位（[NoticeBit]）；默认 [NoticeBit.REPLY]，缺省由 [noticeBitOf] 兜底。 */
    val bit: Int = NoticeBit.REPLY,
)

/** 私信事件类型（10=新私信 / 11=回复私信 / 12=邀请入会话），field 6 是会话 mid。 */
fun NoticeItem.isPrivateMessageEvent(): Boolean = type in 10..12

/**
 * 按类型回推分组位（官方 `TPL[_BIT_*]` 归属表）。
 *
 * 服务端分组键才是 bit 的权威来源；此函数仅用于手工构造条目 / 老数据缺字段时兜底。
 * 注意：举报 13/14 与私信 10/11/12 同属 [NoticeBit.MSG] 组。
 */
fun noticeBitOf(type: Int): Int = when (type) {
    in NoticeType.MESSAGE_NEW..NoticeType.REPORT_REPLY -> NoticeBit.MSG
    NoticeType.KEYWORD_WATCH_TOPIC,
    NoticeType.KEYWORD_WATCH_REPLY,
    NoticeType.IP_CHANGE,
    NoticeType.KEYWORD_WATCH,
    NoticeType.UPVOTE -> NoticeBit.SYS
    else -> NoticeBit.REPLY
}

/** 楼层入口动作（对齐 web-vite `floorsOf` 的 `{ label, pid }`）。 */
data class NoticeFloorAction(
    /** 按钮文案（如「查看对方回复」）。 */
    val label: String,
    /** 目标楼层 pid。 */
    val pid: Long,
)

/**
 * 该条目可跳转的楼层目标（对齐 web-vite `floorsOf(item)`）：
 *
 * - type 1 回复主题 → 「查看对方回复」(pid)；
 * - type 2 回复回复 → 「查看对方回复」(pid) + 「查看我的回复」(pid2)；
 * - type 3 评论主题 / type 7 提及主题 → 「查看楼层」(pid)；
 * - type 4 评论回复 / type 8 提及回复 → 「查看对方回复」(pid) + 「查看我的回复」(pid2)；
 * - type 15 道具评价 → 「查看该楼层」(pid)；
 * - type 17 点赞 → 「查看被赞楼层」(pid)，无 pid 不显示；
 * - 其他类型无楼层按钮。
 *
 * pid 缺省 / 0 时对应按钮不生成（web-vite 以字段是否存在判空）。
 */
fun noticeFloorActions(item: NoticeItem): List<NoticeFloorAction> {
    val pid = item.pid
    val pid2 = item.relatedPid
    return when (item.type) {
        NoticeType.REPLY_TOPIC ->
            if (pid > 0L) listOf(NoticeFloorAction("查看对方回复", pid)) else emptyList()

        NoticeType.REPLY_REPLY -> buildList {
            if (pid > 0L) add(NoticeFloorAction("查看对方回复", pid))
            if (pid2 > 0L) add(NoticeFloorAction("查看我的回复", pid2))
        }

        NoticeType.COMMENT_TOPIC,
        NoticeType.MENTION_TOPIC ->
            if (pid > 0L) listOf(NoticeFloorAction("查看楼层", pid)) else emptyList()

        NoticeType.COMMENT_REPLY,
        NoticeType.MENTION_REPLY -> buildList {
            if (pid > 0L) add(NoticeFloorAction("查看对方回复", pid))
            if (pid2 > 0L) add(NoticeFloorAction("查看我的回复", pid2))
        }

        NoticeType.RECOMMEND_POST ->
            if (pid > 0L) listOf(NoticeFloorAction("查看该楼层", pid)) else emptyList()

        NoticeType.UPVOTE ->
            if (pid > 0L) listOf(NoticeFloorAction("查看被赞楼层", pid)) else emptyList()

        else -> emptyList()
    }
}

/**
 * 「查看主题」可见条件（对齐 web-vite `item.tid && item.bit !== NoticeBit.MSG`）：
 * 有关联主题号，且不属于私信组。
 */
fun noticeTopicVisible(item: NoticeItem): Boolean =
    item.tid > 0L && item.bit != NoticeBit.MSG

/**
 * 「查看私信」可见条件（对齐 web-vite `item.bit === NoticeBit.MSG`）：
 * 属于私信组即显示；tid=0 时点击进私信列表（不带会话）。
 */
fun noticeMessageVisible(item: NoticeItem): Boolean = item.bit == NoticeBit.MSG

/** 私信会话 id：field 6；0 表示进列表（对齐 web-vite `item.tid ? mid=tid : 列表`）。 */
fun noticeMessageMid(item: NoticeItem): Long = item.tid

/** 楼层点击解析结果（对齐 web-vite `gotoFloor` 的兜底分支）。 */
sealed interface NoticeFloorTarget {
    /** 可定位：带 (tid, pid) 走 `to=1` 定位。 */
    data class TopicPid(val tid: Long, val pid: Long) : NoticeFloorTarget

    /** 缺 tid：数据问题，提示「该提醒缺少主题信息，无法定位楼层」，不跳转。 */
    data object MissingTopic : NoticeFloorTarget

    /** 缺 pid：不出按钮，点击不触发。 */
    data object None : NoticeFloorTarget
}

/** 楼层点击兜底提示文案（与 web-vite `ElMessage.info` 同口径）。 */
const val NOTICE_MISSING_TOPIC_MESSAGE: String = "该提醒缺少主题信息，无法定位楼层"

/**
 * 解析楼层动作的跳转目标（对齐 web-vite `gotoFloor`）：
 * pid 缺失 → [NoticeFloorTarget.None]；tid 缺失 → [NoticeFloorTarget.MissingTopic]；
 * 否则 → [NoticeFloorTarget.TopicPid]。
 */
fun noticeFloorTarget(item: NoticeItem, pid: Long): NoticeFloorTarget = when {
    pid <= 0L -> NoticeFloorTarget.None
    item.tid <= 0L -> NoticeFloorTarget.MissingTopic
    else -> NoticeFloorTarget.TopicPid(item.tid, pid)
}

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
