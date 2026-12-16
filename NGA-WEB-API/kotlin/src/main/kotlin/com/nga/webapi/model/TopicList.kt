package com.nga.webapi.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import java.util.Base64

/**
 * 作者 id 兼容序列化：普通行是数字，**匿名行是 `#anony_<hex>` 字符串**（实测
 * `fid=-7`：`"authorid":"#anony_d336230eb421f412160655e58c448a62"`）。
 * 按 Long 解会整行 decode 失败被 mapNotNull 静默丢行，这里统一存原串，
 * 数字语义走 [TopicSummary.authorUid]。
 */
object FlexibleIdSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor = String.serializer().descriptor

    override fun deserialize(decoder: Decoder): String = try {
        decoder.decodeLong().toString()
    } catch (_: Exception) {
        decoder.decodeString()
    }

    override fun serialize(encoder: Encoder, value: String) {
        val asLong = value.toLongOrNull()
        if (asLong != null) encoder.encodeLong(asLong) else encoder.encodeString(value)
    }
}

/** 列表状态角标（web-vite `typeBadges` 同源：Kotlin `ReplyStatus.kt` 的 type 位）。 */
data class TypeBadge(
    val key: String,
    val label: String,
    /** `warn`=红/警示色，`info`=主题色，`mute`=弱化灰。 */
    val kind: String,
)

/**
 * 主题列表条目（`thread.php?__output=11` 的 `data.__T[]`，字段见 `TopicListApi.md` §1）。
 *
 * `topic_misc` 是 base64 位串，服务端另有 `topic_misc_var` 把同一份内容解成
 * `{"字段号": 值}`（实测 `fid=-7` 行：`["2":47206901]` 即合集 id）。
 * 两者都在时优先用 `topic_misc_var`，见 [stid]。
 */
@Serializable
data class TopicSummary(
    val tid: Long = 0,
    val fid: Long = 0,
    val subject: String = "",
    val author: String = "",
    @Serializable(with = FlexibleIdSerializer::class) val authorid: String = "0",
    val replies: Int = 0,
    val type: Int = 0,
    val postdate: Long = 0,
    val lastpost: Long = 0,
    val lastposter: String = "",
    val lastmodify: Long = 0,
    val recommend: Int = 0,
    val icon: Int = 0,
    val digest: Int = 0,
    @SerialName("quote_from") val quoteFrom: Long = 0,
    @SerialName("topic_misc") val topicMisc: String = "",
    @SerialName("tpcurl") val tpcurl: String = "",
    /** 收藏夹列表的受限行：`denied:"1"` + `error:"帐号权限不足"`（FavorApi.md #1 实测），须按不可点行渲染。 */
    val denied: String = "",
    val error: String = "",
    val jdata: JsonElement? = null,
    /** 合集子主题行才有：`{"0":fid,"1":colTid,"2":合集名}`，实测 `fid=-7` 为 `{0:510567,1:47206901,2:"[股市]技术分析"}`。 */
    val parent: JsonElement? = null,
    /** 搜索回复（content=8）的命中回复对象：`{tid,pid,authorid,subject,content,postdate,content_length}`，`content` 是完整 BBCode（§3.1 实测）。 */
    @SerialName("__P") val hitReply: JsonElement? = null,
    /** 服务端解好的位串：`{"1":字体位,"2":合集id,"3":...}`。 */
    @SerialName("topic_misc_var") val topicMiscVar: JsonElement? = null,
) {
    /** 数字形态的作者 uid；匿名行为 null（authorid 是 `#anony_<hex>` 串）。 */
    val authorUid: Long?
        get() = authorid.toLongOrNull()

    /** 匿名作者行（author/authorid 是 `#anony_<hex>`）。 */
    val isAnonymous: Boolean
        get() = isAnonymousAuthorId(authorid) || author.startsWith(ANONYMOUS_PREFIX)

    /** 作者展示名：匿名换中文匿名名，普通行原样。 */
    val displayAuthor: String
        get() = authorDisplayName(author, authorid)

    /** 本主题是否已被收藏：`tpcurl` 带 `fav=:F<HASH>` 标记（FavorApi.md #1 实测）。 */
    val isFavored: Boolean
        get() = tpcurl.contains("fav=")

    /** 合集 id；普通主题为 0。取 `topic_misc_var[2]` → `parent[1]` → `topic_misc` 解包。 */
    val stid: Long
        get() = topicMiscVar.longAt(2) ?: parentStid ?: TopicMisc.stid(topicMisc)

    /** `parent[1]` 合集 id；实测多数合集行**不带**这一位，只有 `{0:fid,2:名}`。 */
    val parentStid: Long?
        get() = (parent as? JsonObject)?.get("1")?.let {
            runCatching { it.jsonPrimitive.content.toLongOrNull() }.getOrNull()
        }

    /** 合集名（`parent[2]`）；不是合集子主题时为 null。 */
    val parentName: String?
        get() = (parent as? JsonObject)?.get("2")?.let {
            runCatching { it.jsonPrimitive.content }.getOrNull()
        }?.ifEmpty { null }

    /** 合集父版面 id（`parent[0]`）。 */
    val parentFid: Long?
        get() = (parent as? JsonObject)?.get("0")?.let {
            runCatching { it.jsonPrimitive.content.toLongOrNull() }.getOrNull()
        }

    /** 标题字体位：1 红 2 蓝 4 绿 8 橙 16 银 32 粗 64 斜 128 下划线。 */
    val fontBits: Int
        get() = topicMiscVar.longAt(TopicMisc.FIELD_FONT)?.toInt() ?: TopicMisc.fontBits(topicMisc)

    /**
     * type 字段状态位（web-vite `typeBadges` 子集，来自 Kotlin `ReplyStatus.kt`）：
     * 1=隐藏 5=被举报 6=不再提示 7=编辑(时间不受限) 9/14=审核中 10=锁定 15=合集入口 21=版面镜像。
     * 加 `digest > 0` 的「精华」位；去重保序。
     */
    val statusBadges: List<TypeBadge>
        get() {
            val out = mutableListOf<TypeBadge>()
            fun push(pos: Int, key: String, label: String, kind: String) {
                if (type and (1 shl pos) != 0 && out.none { it.label == label }) {
                    out += TypeBadge(key, label, kind)
                }
            }
            push(10, "locked", "锁定", "warn")
            push(1, "hidden", "隐藏", "warn")
            push(9, "verifying", "审核", "warn")
            push(14, "verifying2", "审核", "warn")
            push(7, "freeedit", "编辑", "info")
            push(6, "nohint", "不提示", "mute")
            push(5, "reported", "举报", "warn")
            push(15, "isset", "合集入口", "info")
            push(21, "isforum", "版面入口", "info")
            if (digest > 0) out += TypeBadge("digest", "精华", "info")
            return out
        }

    /** 版面/合集入口行（type 位 15/21）——非普通主题，点击应跳合集/版面而不是正文。 */
    val isEntryRow: Boolean
        get() = type and (1 shl 15) != 0 || type and (1 shl 21) != 0

    /** 收藏夹受限行：服务端给了 denied/error，行内容是占位文案，不可点击。 */
    val isDeniedRow: Boolean
        get() = denied == "1" || error.isNotBlank()

    /** 回复搜索命中的回复 pid（`hitReply.pid`）；非回复搜索行为 null。 */
    val hitPid: Long?
        get() = (hitReply as? JsonObject)?.get("pid")?.jsonPrimitive?.content?.toLongOrNull()

    /** 回复搜索命中的正文（完整 BBCode 原文，含 `<br>`/`[quote]`，按 BBCode 渲染）。 */
    val hitContent: String?
        get() = (hitReply as? JsonObject)?.get("content")?.jsonPrimitive?.content

    /**
     * 收藏取消键（`FavorApi.md` #5 实测语义）：裸 `tid` 删该主题的主楼收藏，`<tid>_<pid>` 删该楼层收藏。
     *
     * 夹内列表里同一 tid 可能有两行（主楼 + 楼层），只有带 `__P.pid` 的那行才是楼层——用错键
     * 服务端仍回「操作成功」但不生效，所以这个键必须由列表行自己算，不能按 tid 一刀切。
     */
    val favorRowKey: String
        get() = hitPid?.takeIf { it > 0 }?.let { "${tid}_$it" } ?: tid.toString()
}

/**
 * 子版面条目（`__F.sub_forums`，契约见 `TopicListApi.md` §4.2 / §7、`00-conventions.md` §9.18.3）。
 *
 * `bit` 位语义（Kotlin `ForumStatus`，与 web-vite 对齐）：1=联合版面、2=用户可选、4/128/512=合并显示中、
 * 256/1024=已屏蔽、**16=合集**、32=版面镜像；[mirrorId] 是镜像版面 id（位 32 时有效）。
 */
data class SubForum(
    val id: Long,
    val name: String,
    val mirrorId: Long = 0,
    val bit: Int = 0,
) {
    /** 位 16：合集入口——点击应走 `stid` 通道，不能当普通版面跳转。 */
    val isCollection: Boolean get() = bit and 16 != 0
}

/** 一页主题列表。`totalRows` 是版面总主题数，`rowsPage` 是本页声明容量（可能因屏蔽少于它）。 */
data class TopicListPage(
    val items: List<TopicSummary>,
    /**
     * 版面**主题总数**（`__ROWS`，实测 `fid=7` 为 3770576），**不是**可翻页条数。
     *
     * 不要拿它算「还有几页」：这个值远大于实际可翻页深度，`items.size < totalRows`
     * 永远成立。判断有没有下一页只能看 [rawRowCount] 是否为 0。
     */
    val totalRows: Int,
    val rowsPage: Int,
    val page: Int,
    /** `__T` 的原始行数，含被模型丢弃的行；为 0 才算真正翻到底。 */
    val rawRowCount: Int = items.size,
    /** `__F.name`；`__F` 不一定带 `fid`，版面 id 一律从条目或请求参数取。 */
    val forumName: String? = null,
    /** 游客访问公开版面时 `__CU` 不出现，这里就是 null。 */
    val currentUid: Long? = null,
    /**
     * 父版面 id（`__F.fid`）。合集视图里它是**合集所在的父版面**，不是合集 id；
     * 普通版面视图可能不带 `fid`，这时为 null。
     */
    val forumFid: Long? = null,
    /**
     * 合集名（`__F.set_topic_subject`）。**坑**：合集视图的 `__F.name` 是父版面名，
     * 不能拿它当合集名（`TopicListApi.md` §4.2）；普通版面视图该字段缺失或等于版面名时为 null。
     */
    val collectionName: String? = null,
    /** `__F.sub_forums` 子版面 / 合集入口列表，顺序同服务端；无字段时为空。 */
    val subForums: List<SubForum> = emptyList(),
    /**
     * 版头主题 tid（`__F.topped_topic`）。列表接口**只给 tid、不给标题正文**——调用方还要再发
     * 一次 `read.php?tid=<它>` 取主楼。值为 `0` / 缺失 / 非数字时为 null。
     *
     * 属**版面级配置**：翻页、切排序都不变（web-vite `TopicListView` 对其做了内存缓存，
     * 只有工具条「刷新」才重新拉取）。
     */
    val forumHeaderTid: Long? = null,
) {
    val isEmpty: Boolean get() = items.isEmpty()
}

/**
 * `topic_misc` 位串解包（`TopicListApi.md` §1）。
 *
 * 编码是「5 字节一组 = 1 字节字段号 + 4 字节**大端**值」，整串 base64 且**不带 padding**。
 * 实测样本（2026-12-14，`fid=-7`）：
 * - `AgLQUfU` → `02 02 d0 51 f5` → 字段 2 = `47206901`（合集 id）
 * - `AwAAAP8BAAAAIg` → `03 00 00 00 ff` + `01 00 00 00 22` → 字段 3 = 255、字段 1 = 34（蓝 + 粗）
 *
 * 老版本按十进制串解析（`bits shr 24`），现保留为兜底：真机若有端点回十进制也能读。
 */
object TopicMisc {
    const val FIELD_FONT = 1
    const val FIELD_STID = 2
    const val FIELD_SFID = 3

    /** 解成 `字段号 → 值`；非法串返回空表，不抛异常。 */
    fun fields(misc: String): Map<Int, Long> {
        if (misc.isBlank()) return emptyMap()
        // 兜底：老形态十进制位串
        misc.trim().toLongOrNull()?.let { return mapOf(FIELD_STID to (it shr 24 and 0xFF)) }
        val bytes = decodeBase64(misc) ?: return emptyMap()
        val out = LinkedHashMap<Int, Long>()
        var i = 0
        while (i + 4 < bytes.size) {
            val id = bytes[i].toInt() and 0xFF
            var value = 0L
            for (k in 1..4) {
                value = (value shl 8) or (bytes[i + k].toLong() and 0xFF)
            }
            out[id] = value
            i += 5
        }
        return out
    }

    /** 合集 id；不属合集或串非法时为 0。 */
    fun stid(misc: String): Long = fields(misc)[FIELD_STID] ?: 0

    /** 标题字体位。 */
    fun fontBits(misc: String): Int = (fields(misc)[FIELD_FONT] ?: 0).toInt()

    /** NGA 的 base64 省了 `=`，还可能是 URL-safe 变体；两种都试。 */
    private fun decodeBase64(raw: String): ByteArray? {
        val padded = raw.trim().let { s ->
            val mod = s.length % 4
            if (mod == 0) s else s + "=".repeat(4 - mod)
        }
        return runCatching { Base64.getDecoder().decode(padded) }
            .recoverCatching { Base64.getUrlDecoder().decode(padded) }
            .getOrNull()
    }
}

/**
 * 数字键对象 / 数组按索引取值（`topic_misc_var`、`sub_forums` 行都用得到）。
 * `JsonNull` 与非数字都按 null 处理，不抛异常。
 */
internal fun JsonElement?.longAt(key: Int): Long? = when (this) {
    is JsonObject -> get(key.toString())
    is JsonArray -> getOrNull(key)
    else -> null
}?.let { runCatching { it.jsonPrimitive.content.toLongOrNull() }.getOrNull() }

/** 数字键对象 / 数组按索引取原始字符串；`null` / `JsonNull` 返回 null。 */
internal fun JsonElement?.textAt(key: Int): String? = when (this) {
    is JsonObject -> get(key.toString())
    is JsonArray -> getOrNull(key)
    else -> null
}?.let { (it as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content }

/**
 * `__F.sub_forums` 子版面列表归一（契约见 `TopicListApi.md` §4.2 / §7）。
 *
 * 两种形态都要能读，顺序保持服务端给的顺序：
 * - `__output=11`：数组 `[id, name, "", mirrorId, bit]`；
 * - `__output=8`：数字键对象 `{"0":id,"1":name,"2":"","3":mirrorId,"4":bit}`。
 *
 * 缺字段 / 非法行（id 解不出、名为空）整行跳过，不抛异常。
 */
internal fun parseSubForums(el: JsonElement?): List<SubForum> {
    val rows: List<JsonElement> = when (el) {
        is JsonArray -> el
        is JsonObject -> el.values.toList()
        else -> return emptyList()
    }
    return rows.mapNotNull { row ->
        val id = row.longAt(0) ?: return@mapNotNull null
        val name = row.textAt(1)?.trim().orEmpty()
        if (name.isEmpty()) return@mapNotNull null
        SubForum(
            id = id,
            name = name,
            mirrorId = row.longAt(3) ?: 0L,
            bit = row.longAt(4)?.toInt() ?: 0,
        )
    }
}
