package com.nga.webapi.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * 版面搜索结果条目（`GET /forum.php?key=&__output=11` 的 `data[]`，字段见 `ForumApi.md` §1）。
 *
 * 实测（2026-12-14，`key=少前`，8 项）：字段为
 * `fid / stid / name / index / relevance / descrip / url / parent / topic_misc_var`。
 *
 * 两个要注意的点：
 * - **合集也会出现在结果里**：`stid != 0` 的条目其实是合集，`fid` 是它所属的版面；
 * - `index` 是**关键词索引的十六进制 GBK 串**（`c9d9c7b0` = 「少前」），不是明文，
 *   要展示或高亮就经 [indexText] 解出来；`relevance` 是 **double**（如 `9.63817691802979`）。
 */
@Serializable
data class ForumSearchItem(
    val fid: Long = 0,
    val stid: Long = 0,
    val name: String = "",
    /** 十六进制 GBK 关键词串，见 [indexText]。 */
    val index: String = "",
    val relevance: Double = 0.0,
    val descrip: String = "",
    val url: String = "",
    val parent: JsonElement? = null,
    @SerialName("topic_misc_var") val topicMiscVar: JsonElement? = null,
) {
    val isCollection: Boolean get() = stid != 0L

    /**
     * `index` 解成可读文本（GBK）；解不出来回空串。
     *
     * 注意整串**不全是**十六进制：实测形如
     * `bac3d3d1 d3d1d5d0 d5d0c4bc c9d9c7b0 … FID 60157311 STID28803353`，
     * 所以按空格逐 token 解：偶数长度的纯十六进制 token 按 GBK 还原，其余（`FID`/`STID`/纯数字）原样保留。
     */
    val indexText: String
        get() = index.split(' ', '\t')
            .filter { it.isNotBlank() }
            .joinToString(" ") { token ->
                decodeHexGbk(token).ifEmpty { token }
            }

    companion object {
        /** `"c9d9c7b0"` → `少前`；非偶数长度或非十六进制时返回空串，不抛异常。 */
        fun decodeHexGbk(hex: String): String {
            val clean = hex.filterNot { it == ' ' || it == '\t' }.lowercase()
            if (clean.isEmpty() || clean.length % 2 != 0) return ""
            val bytes = ByteArray(clean.length / 2)
            for (i in bytes.indices) {
                val hi = Character.digit(clean[i * 2], 16)
                val lo = Character.digit(clean[i * 2 + 1], 16)
                if (hi < 0 || lo < 0) return ""
                bytes[i] = ((hi shl 4) or lo).toByte()
            }
            return String(bytes, java.nio.charset.Charset.forName("GB18030"))
        }
    }
}

/**
 * 收藏的版面（`nuke.php?__lib=forum_favor2&__act=forum_favor&action=get&__output=11` 的
 * `data[组][项]`）。实测字段只有 `id / fid / name / info`，`info` 可能为 `null`。
 */
@Serializable
data class FavorForum(
    val id: Long = 0,
    val fid: Long = 0,
    val name: String = "",
    val info: JsonElement? = null,
    /** 合集收藏 ID（`forum_favor2` 合集条目为 `{id, stid, name}`，`fid` 缺失；普通版面为 0）。 */
    val stid: Long = 0,
) {
    /**
     * 合集收藏判据：优先看 `stid > 0`；旧形态 `id != fid` 仍兼容。
     * 注意：合集条目 `fid` 缺失（默认 0），跳转必须走 `stid` 通道，不能把 `id` 当 `fid`。
     */
    val isCollection: Boolean get() = stid > 0L || (id != 0L && id != fid)
}

/** 收藏版面按分组（`data` 是「数组的数组」）。 */
data class FavorGroup(
    val index: Int,
    val forums: List<FavorForum>,
) {
    val isEmpty: Boolean get() = forums.isEmpty()
}
