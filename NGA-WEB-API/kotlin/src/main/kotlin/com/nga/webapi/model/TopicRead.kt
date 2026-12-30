package com.nga.webapi.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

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
    /**
     * 楼层礼物（帖子道具）原始值：回复对象根部 `"14"`，值是 **道具 sub_type → 数量** 的对象，
     * 也兼容 `[{id,count}]` 数组与 `"id,count,…"` 成对字符串（HTML 降级形态）。
     * 留默认值 null，保证老缓存与 `encodeDefaults=true` 序列化不炸；归一结果见 [gifts]。
     */
    @SerialName("14") val giftRaw: JsonElement? = null,
    /**
     * 主楼 `post_misc_var` 数字键对象；礼物取其 `"14"` 键（回复对象根部 `"14"` 优先，兜底用这里）。
     */
    @SerialName("post_misc_var") val postMiscVar: JsonElement? = null,
) {
    /** 归一后的礼物列表（解析失败 / 无礼物时为空，容错口径见 [GiftCatalog.parse]）。 */
    val gifts: List<PostGift>
        get() = PostGift.parse(giftRaw ?: (postMiscVar as? JsonObject)?.get("14"))

    /**
     * `type` 状态位徽章（与 web-vite `replyTypeBadges` 同一口径）：
     * 锁定 / 隐藏 / 审核(位 9/14 合并) / 审核未通过(位 26) / 编辑 / 不提示 / 举报 / 合集入口 / 版面入口。
     * 楼层本身与热评、楼中楼子项都复用该属性。
     */
    val statusBadges: List<TypeBadge>
        get() = replyTypeStatusBadges(type)
}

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
 * 一条用户声望明细（`__U[uid].reputation` 串按 `,` 拆项后的一项）。
 *
 * [value] 保留原始文本：普通整数原样保留，`***` 表示未公开（UI 展示为「未公开」）。
 */
data class ReputationEntry(
    val kind: Int,
    val value: String,
)

/**
 * 解析 `__U[uid].reputation` 逗号串（`种类id_值`，如 `61_284,102_240,191_45`）。
 *
 * 口径与 web-vite `parseReputationString` 一致：按第一个 `_` 切分；保留原顺序；
 * 负种类 id / 负值照常解析；`***` 保留占位；空串与非法片段跳过；
 * 同种类重复出现时取最后一项（保留首次出现的位置）。
 */
fun parseReputationEntries(raw: String): List<ReputationEntry> {
    if (raw.isEmpty()) return emptyList()
    val byKind = LinkedHashMap<Int, String>()
    for (piece in raw.split(',')) {
        val text = piece.trim()
        if (text.isEmpty()) continue
        val sep = text.indexOf('_')
        if (sep <= 0) continue
        val kindText = text.substring(0, sep).trim()
        val valueText = text.substring(sep + 1).trim()
        val kind = kindText.toIntOrNull() ?: continue
        if (valueText != "***" && valueText.toIntOrNull() == null) continue
        byKind[kind] = valueText
    }
    return byKind.entries.map { (kind, value) -> ReputationEntry(kind, value) }
}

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
     * [`reputation`] 解包后的有序明细（含 `***` 占位；同种类取最后一项）。
     *
     * 键是**声望种类 id**，点击楼层声望后的明细弹窗按这个列表展示。
     */
    val reputationEntries: List<ReputationEntry>
        get() = parseReputationEntries(reputation)

    /**
     * [`reputation`] 旧口径数字映射：`"61_0,157_30,-7_-525"` → `{61:0, 157:30, -7:-525}`。
     *
     * 仅跳过 `***` / 非法数值项，保留与原实现一致的兼容读取。
     */
    val reputations: Map<Int, Int>
        get() = buildMap {
            reputationEntries.forEach { entry ->
                val value = entry.value.toIntOrNull() ?: return@forEach
                put(entry.kind, value)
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
     * `__U.__REPUTATIONS` **全部外层键**的种类名映射（种类 id → `"0"` 名称）。
     *
     * 楼层官方展示仍只取首个枚举键（[reputationKind]）；本表供客户端缓存全量
     * 「种类 id → 名称」，用于点击用户声望时解析 `__U[uid].reputation` 串展示明细。
     */
    val reputationNames: Map<Int, String> = emptyMap(),
    /**
     * 本版声望值兜底表（`__U.__REPUTATIONS[种类首键]` 的 uid → 值）。
     *
     * 对齐官方 `read.js#level` 后这是**唯一**取值来源，不再读 [NgaUser.reputations] 串
     * （官方忽略 fid 与用户串，只取 `__REPUTATIONS` 首个枚举键）；0/缺失由 `reputationOf` 归为无声望。
     */
    val reputationValues: Map<Long, Int> = emptyMap(),
    /** `__F.custom_level` 解析结果，按 rank 降序。 */
    val customLevels: List<CustomLevel> = emptyList(),
) {
    /**
     * 合并同主题另一页的用户元信息。
     *
     * 服务端每页的 `__GROUPS` / `__MEDALS` / `__REPUTATIONS` 只带**当前页用户引用到的条目**
     * （实测 tid=48163608 第 1 页有 66=Old God，第 2 页没有该组），所以跨页必须取并集，
     * 不能拿后加载页的整表覆盖主题级元信息，否则预加载邻页会把当前页楼层的组名/徽章冲掉。
     */
    fun merge(other: TopicUserMeta): TopicUserMeta {
        val kind = reputationKind ?: other.reputationKind
        val values = when {
            reputationKind == null -> other.reputationValues
            other.reputationKind == null || other.reputationKind == reputationKind ->
                reputationValues + other.reputationValues
            else -> reputationValues
        }
        val name = when {
            reputationName != null && (other.reputationKind == null || other.reputationKind == reputationKind) ->
                reputationName
            other.reputationKind == null || other.reputationKind == kind -> other.reputationName ?: reputationName
            else -> reputationName
        }
        return TopicUserMeta(
            groups = groups + other.groups,
            medals = medals + other.medals,
            reputationKind = kind,
            reputationName = name,
            reputationNames = reputationNames + other.reputationNames,
            reputationValues = values,
            customLevels = customLevels.ifEmpty { other.customLevels },
        )
    }

    /** 用户组名；无 `memberid` 或表里没有该组时为 null。 */
    fun groupNameOf(user: NgaUser?): String? =
        user?.let { groups[it.memberid] }?.takeIf { it.isNotBlank() }

    /**
     * 本版声望值：对齐官方 `read.js#level` —— 只取 `__REPUTATIONS` 首个枚举键的 uid 值表，
     * 不读 [NgaUser.reputation] 串；截断 ±21000；0 / 缺失视为无声望（返回 null，UI 不显示声望项）。
     */
    fun reputationOf(user: NgaUser?): Int? {
        user ?: return null
        val raw = reputationValues[user.uid] ?: return null
        return raw.coerceIn(-21000, 21000).takeIf { it != 0 }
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

/**
 * 楼层收到的礼物（帖子道具，JSON 根部 `"14"` / HTML `atItem` 实参）。
 *
 * 名称与图标目录逐字抄自官方 `read.js` `commonui.atItems._INFO`，与 web-vite
 * `api/topicRead.ts` 的 `GIFT_INFO` / `giftInfoOf` 同源；表外 id 由 [GiftCatalog] 兜底。
 */
data class PostGift(
    val id: Int,
    val count: Int,
) {
    /** 道具名（表外 id 兜底「道具 <id>」）。 */
    val name: String get() = GiftCatalog.nameOf(id)

    /** 图标文件名（表外 id 兜底 `5_<id>.png`）。 */
    val iconFile: String get() = GiftCatalog.iconOf(id)

    companion object {
        /** 归一解析：三种原始形态 → 礼物列表；任何异常都返回空列表，绝不抛出。 */
        fun parse(raw: JsonElement?): List<PostGift> = GiftCatalog.parse(raw)
    }
}

/**
 * 礼物目录与归一解析。
 *
 * 容错口径（对齐 web-vite `parseGifts`，实测契约见 `TopicReadApi.md` 礼物条目）：
 * - `id <= 0` 丢弃；`count` 非法或 < 1 按 1；
 * - 同一 id 重复出现时**数量累加**；结果按数量**降序**（稳定排序）；
 * - 空值 / 全非法 / 任何解析异常 → 空列表：解析失败只隐藏，绝不报错。
 */
object GiftCatalog {

    /** 官方 `atItems._INFO`：id → 名称 / 图标文件名（19 条全量抄录；1/2 是 `.gif`，其余 `.png`）。 */
    private val INFO: Map<Int, Pair<String, String>> = mapOf(
        1 to ("坚硬法杖" to "5_1.gif"),
        2 to ("锥形巨剑" to "5_2.gif"),
        10 to ("便当" to "5_10.png"),
        11 to ("查水表" to "5_11.png"),
        12 to ("肥皂" to "5_12.png"),
        13 to ("给跪" to "5_13.png"),
        14 to ("求交往" to "5_14.png"),
        15 to ("张嘴吃药" to "5_15.png"),
        16 to ("祝福" to "5_16.png"),
        17 to ("祖传DNA" to "5_17.png"),
        18 to ("RIOT" to "5_18.png"),
        19 to ("西山居" to "5_19.png"),
        20 to ("红包" to "5_20.png"),
        21 to ("高亮主题" to "5_21.png"),
        23 to ("浪" to "5_23.png"),
        24 to ("联盟" to "5_24.png"),
        25 to ("部落" to "5_25.png"),
        26 to ("播放视频/JS沙盒" to "5_26.png"),
        28 to ("嵌入JS" to "5_28.png"),
    )

    /** 道具名；表外 id 兜底「道具 <id>」。 */
    fun nameOf(id: Int): String = INFO[id]?.first ?: "道具 $id"

    /** 图标文件名；表外 id 兜底 `5_<id>.png`（服务端可能新增道具）。 */
    fun iconOf(id: Int): String = INFO[id]?.second ?: "5_$id.png"

    /**
     * 三种原始形态统一归一：
     * - 对象：`{"10":3,"17":1}`（sub_type → 数量，值可能是数字或字符串）；
     * - 数组：`[{"id":10,"count":3}]`；
     * - 字符串：`"10,3,17,1"`（`id,count` 成对，HTML 降级 `atItem`）。
     */
    fun parse(raw: JsonElement?): List<PostGift> = runCatching {
        val pairs = LinkedHashMap<Int, Int>()
        fun push(id: Int, count: Int) {
            if (id > 0) pairs[id] = pairs[id]?.plus(count) ?: count
        }

        when (raw) {
            is JsonObject -> raw.forEach { (key, value) ->
                val id = key.toIntOrNull() ?: return@forEach
                push(id, countOf(value))
            }

            is JsonArray -> raw.forEach { item ->
                val o = item as? JsonObject ?: return@forEach
                val id = o["id"]?.let { numberOf(it) } ?: return@forEach
                push(id, o["count"]?.let { countOf(it) } ?: 1)
            }

            is JsonPrimitive -> {
                val text = raw.content.trim()
                if (text.isEmpty()) return@runCatching emptyList<PostGift>()
                // 与 TS 口径一致：非数字位置记 null，成对解析；id 非法跳过，count 非法按 1
                val nums = text.split(',').map { it.trim().toIntOrNull() }
                var i = 0
                while (i + 1 < nums.size) {
                    val id = nums[i]
                    if (id != null && id > 0) {
                        val c = nums[i + 1]
                        push(id, if (c != null && c >= 1) c else 1)
                    }
                    i += 2
                }
            }

            null -> Unit
        }

        pairs.map { (id, count) -> PostGift(id, count) }
            .sortedByDescending { it.count }
    }.getOrDefault(emptyList())

    /** 从原始值取整数：数字键对象的值可能是裸数字，也可能被引号包成字符串；非法返回 null。 */
    private fun numberOf(el: JsonElement): Int? = runCatching {
        el.jsonPrimitive.content.trim().toIntOrNull()
    }.getOrNull()

    /** 数量取值：非法或 < 1 按 1。 */
    private fun countOf(el: JsonElement): Int = numberOf(el)?.takeIf { it >= 1 } ?: 1
}
