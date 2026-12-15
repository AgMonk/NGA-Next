package com.nga.webapi.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * 主题头（`read.php?__output=8` 的 `data.__T`，字段见 `TopicReadApi.md` §5）。
 *
 * 注意两点（都是实测踩过的）：
 * - `__T` **没有 `__ST`**，合集 id 要从 `topic_misc` 解包（[TopicMisc.stid]）；
 * - `__F` 只有 `custom_level` / `name`，**没有 `fid`**，版面 id 只能从 [fid] 取。
 */
@Serializable
data class TopicHeader(
    val tid: Long = 0,
    val fid: Long = 0,
    val subject: String = "",
    val author: String = "",
    val authorid: Long = 0,
    val replies: Int = 0,
    val type: Int = 0,
    @Serializable(with = NgaEpochSerializer::class) val postdate: Long = 0,
    @Serializable(with = NgaEpochSerializer::class) val lastpost: Long = 0,
    val lastposter: String = "",
    @Serializable(with = NgaEpochSerializer::class) val lastmodify: Long = 0,
    val recommend: Int = 0,
    val digest: Int = 0,
    /** 0 = 未锁；非 0 时禁止回复（`flags` 位 1 对应此值）。 */
    val locked: Int = 0,
    @SerialName("quote_from") val quoteFrom: Long = 0,
    @SerialName("quote_to") val quoteTo: Long = 0,
    @SerialName("topic_misc") val topicMisc: String = "",
    @SerialName("this_visit_rows") val thisVisitRows: Int = 0,
) {
    val collectionId: Long get() = TopicMisc.stid(topicMisc)
}

/**
 * 一层楼（`data.__R` 的条目）。
 *
 * - `content` 是 **BBCode 原文**，换行是 `<br/>`（HTML 空标签）而非 `[br]`
 *   （`TopicReadApi.md` §5）；展示源码时要把这类换行标签还原成 `\n`。
 * - `lou` 是**主题内绝对楼层号**（主楼 0），审核中/隐藏楼层不返回行但槽位保留，
 *   所以「本页第几条」和 `lou` 不是一回事。
 */
@Serializable
data class TopicPost(
    val pid: Long = 0,
    val fid: Long = 0,
    val tid: Long = 0,
    val authorid: Long = 0,
    /** 0 普通回复，1 楼中楼评论等，语义见 `PostApi.md`。 */
    val type: Int = 0,
    val score: Int = 0,
    @SerialName("score_2") val score2: Int = 0,
    val recommend: Int = 0,
    @Serializable(with = NgaEpochSerializer::class) val postdate: Long = 0,
    val subject: String = "",
    /** 修改记录串；可能含**未转义制表符**。 */
    val alterinfo: String = "",
    val content: String = "",
    val lou: Int = 0,
    @SerialName("content_length") val contentLength: Int = 0,
    @SerialName("from_client") val fromClient: String = "",
    @SerialName("reply_to") val replyTo: Long = 0,
    @SerialName("postdatetimestamp") val postdateTimestamp: Long = 0,
    /**
     * 楼中楼（`comment`：**数字键对象**，子项与楼层同构但 `lou` 恒 0，不要当楼层号用）。
     * 键集合见 `TopicReadApi.md` §19。空串/缺失即无楼中楼。
     */
    @SerialName("comment")
    @Serializable(with = TopicPostListSerializer::class)
    val comments: List<TopicPost> = emptyList(),
    /** 热评（`hotreply`，结构同 [comments]，只给「热门回复」区块用）。 */
    @SerialName("hotreply")
    @Serializable(with = TopicPostListSerializer::class)
    val hotReplies: List<TopicPost> = emptyList(),
    /** 楼中楼回复的目标 `pid`（`comment_to_id`；`-1` 表示直接回主楼）。 */
    @SerialName("comment_to_id") val commentToId: Long = 0,
    /**
     * 附件（`attachs`：**数字键对象**，没挂附件时是空对象 `{}`）。
     *
     * 字段语义与「图片/文件」判定见 [AttachItem]；结构说明在 `TopicReadApi.md` §5 实测要点⑥。
     */
    @SerialName("attachs")
    @Serializable(with = AttachListSerializer::class)
    val attachs: List<AttachItem> = emptyList(),
)

/**
 * 徽章（`__U.__MEDALS`：子类型 id → `[icon, 名称, 描述, id]`）。
 *
 * 图标基址 `https://img4.nga.cn/ngabbs/medal/`（**178 全系已失效**，2026-12-14 实测），[icon] 只是文件名。
 */
@Serializable
data class MedalInfo(
    val id: Long = 0,
    val name: String = "",
    val description: String = "",
    val icon: String = "",
)

/**
 * 版面自定义声望等级（`__F.custom_level`）。
 *
 * 原始值是**字符串里的裸键 JSON**（`[{r:-21000,n:"妹妹酱"},…]`，按 rank 升序存），
 * 解析后按 rank **降序**排，取值时从高往低找第一个 `value >= rank`。
 */
@Serializable
data class CustomLevel(
    val rank: Int = 0,
    val name: String = "",
)

/**
 * 楼层作者信息（`data.__U[uid]`）。
 *
 * 游客请求时 `username` 被匿名化成 `UID:<uid>`、`avatar` 为空串——
 * **"无头像"不能由空 avatar 推断**：空串说明是游客视角或用户真没设头像，
 * 渲染时按占位处理即可，不要据此改用户名。
 */
@Serializable
data class NgaUser(
    val uid: Long = 0,
    val username: String = "",
    val nickname: String = "",
    /** 头像路径（相对），基址 `img.nga.cn/ngabbs/nga_classic/` 之类，按设置拼代理。 */
    val avatar: String = "",
    val credit: Int = 0,
    val rvrc: Int = 0,
    val postnum: Int = 0,
    val groupid: Int = 0,
    val memberid: Int = 0,
    /** 逗号分隔的徽章子类型 id，需配合 `__MEDALS` 取名。 */
    val medal: String = "",
    /** 「种类_值」逗号串，配合 `__REPUTATIONS` 解读。 */
    val reputation: String = "",
    val signature: String = "",
    val site: String = "",
    val honor: String = "",
    val regdate: Long = 0,
    @SerialName("mute_time") val muteTime: Long = 0,
    @SerialName("thisvisit") val thisVisit: Long = 0,
    /** 账号状态位，与 [bitData] 同值；不同接口只给其中一个，所以两个都收。 */
    @Serializable(with = LooseLongSerializer::class) val bit: Long = 0,
    @Serializable(with = LooseLongSerializer::class) @SerialName("bit_data") val bitData: Long = 0,
    /**
     * 生效中的道具 buff（`__U[uid].buffs`，`bid` 为键）：131 = 头像换脸、111 = 隐藏头像，
     * 换脸还会给正文追加小尾巴（官方 `append`）。原样保留，解读在 `ui/user/BuffAvatar.kt`。
     */
    val buffs: JsonElement? = null,
) {
    /** 楼层上要标的账号状态；正常账号为 null（判定见 `ui/user/NgaAccountStatus.kt`）。 */
    val accountBits: Long get() = if (bit != 0L) bit else bitData

    /**
     * [`reputation`] 解包：`"61_0,157_30,-7_-525"` → `{61:0, 157:30, -7:-525}`。
     *
     * 键是**声望种类 id**，具体显示哪个种类由 [TopicPage.reputationKind] 决定。
     */
    val reputations: Map<Int, Int>
        get() = buildMap {
            reputation.split(',').forEach { pair ->
                val i = pair.indexOf('_')
                if (i <= 0) return@forEach
                val kind = pair.substring(0, i).trim().toIntOrNull() ?: return@forEach
                val value = pair.substring(i + 1).trim().toIntOrNull() ?: return@forEach
                put(kind, value)
            }
        }

    /** [`medal`] 解包：逗号分隔的徽章子类型 id（`"423,260"`、空串或 `"0"` 都表示没有）。 */
    val medalIds: List<Long>
        get() = medal.split(',')
            .mapNotNull { it.trim().toLongOrNull() }
            .filter { it > 0 }
}

/**
 * 楼层上要显示的「用户元信息」，全部来自同一份 `read.php` 响应的 `__U` / `__F`：
 * `__GROUPS`（用户组）、`__MEDALS`（徽章成品）、`__REPUTATIONS`（本版声望种类 + 值表）、
 * `__F.custom_level`（版面自定义声望等级）。首页/列表页不返回这些，只有正文页有。
 *
 * 口径对齐 web-vite `api/topicRead.ts` 的 `normalizeUserContext` + `parseCustomLevels`：
 * 游客视角下这些表也可能为空，此时各 `xxxOf` 返回 null，UI 直接不显示。
 */
@Serializable
data class TopicUserMeta(
    /** `__U.__GROUPS`：memberid → 用户组名。 */
    val groups: Map<Int, String> = emptyMap(),
    /** `__U.__MEDALS`：徽章子类型 id → 徽章详情。 */
    val medals: Map<Long, MedalInfo> = emptyMap(),
    /** 本版声望种类 id（`__U.__REPUTATIONS` 的第一个键）。 */
    val reputationKind: Int? = null,
    /** 本版声望种类名（`__U.__REPUTATIONS[kind]["0"]`，如「圈内人」）。 */
    val reputationName: String? = null,
    /**
     * 本版声望值兜底表（`__U.__REPUTATIONS[kind]` 的 uid → 值）。
     *
     * 正常从 [NgaUser.reputations] 取（那一串里有**所有**种类），这里只兜
     * 「`__U[uid].reputation` 缺该项目」的情况（实测两者偶尔不同步）。
     */
    val reputationValues: Map<Long, Int> = emptyMap(),
    /** `__F.custom_level` 解析结果，按 rank 降序。 */
    val customLevels: List<CustomLevel> = emptyList(),
) {
    /** 用户组名；无 `memberid` 或表里没有该组时为 null。 */
    fun groupNameOf(user: NgaUser?): String? =
        user?.let { groups[it.memberid] }?.takeIf { it.isNotBlank() }

    /** 本版声望值：作者没该项时按 0；整页没有种类表时为 null。 */
    fun reputationOf(user: NgaUser?): Int? {
        user ?: return null
        val kind = reputationKind ?: return null
        return user.reputations[kind] ?: reputationValues[user.uid] ?: 0
    }

    /** 作者徽章（按 [NgaUser.medalIds] 顺序，表里查不到就跳过）。 */
    fun medalsOf(user: NgaUser?): List<MedalInfo> =
        user?.medalIds?.mapNotNull { medals[it] }.orEmpty()

    /** 声望等级名：从高往低找第一个 `value >= rank`；够不到最低档返回 null。 */
    fun levelNameOf(value: Int): String? = customLevels.firstOrNull { value >= it.rank }?.name
}

/**
 * 一页主题正文。
 *
 * [posts] 只含**实际返回**的楼层：缺行意味着该槽位不可见（审核/隐藏/已删），
 * 由 UI 按 `lou` 槽位补占位；不要用 `posts.size` 当本页行数上限。
 */
@Serializable
data class TopicPage(
    val header: TopicHeader?,
    val posts: List<TopicPost>,
    val users: Map<Long, NgaUser>,
    val totalRows: Int,
    val page: Int,
    val rowsPage: Int,
    val forumName: String? = null,
    /**
     * `__GLOBAL._ATTACH_BASE_VIEW`，实测 `img.nga.cn/attachments`。
     *
     * 正文里 `[img]./mon_202612/…` 这类**相对路径**要拼在它后面（`00-conventions.md` §9.54 附注）；
     * 缺字段时调用方按 `img.nga.cn/attachments` 兜底。
     */
    val attachBase: String? = null,
    /** 用户组 / 徽章 / 声望 / 自定义等级（见 [TopicUserMeta]）。 */
    val userMeta: TopicUserMeta = TopicUserMeta(),
    /**
     * 主题投票 / 投注 / 评分（5.10）。
     *
     * 数据源是 @@BT@@__T.post_misc_var.vote@@BT@@，兜底取主楼 @@BT@@__R[0].vote@@BT@@（同一份字符串，
     * page 级都会下发）；解析见 [VoteParser]。没有投票时为 null。
     */
    val vote: VoteData? = null,
) {
    fun user(uid: Long): NgaUser? = users[uid]

    fun groupNameOf(user: NgaUser?): String? = userMeta.groupNameOf(user)

    fun reputationOf(user: NgaUser?): Int? = userMeta.reputationOf(user)

    fun medalsOf(user: NgaUser?): List<MedalInfo> = userMeta.medalsOf(user)

    fun levelNameOf(value: Int): String? = userMeta.levelNameOf(value)

    /** 本页槽位区间（含端点），用于补「不可见楼层」（见 [floorSlotRange]）。 */
    fun slotRange(): IntRange = floorSlotRange(page, rowsPage, totalRows)
}
