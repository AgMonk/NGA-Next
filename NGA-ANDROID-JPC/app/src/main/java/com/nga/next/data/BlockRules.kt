package com.nga.next.data

import com.nga.webapi.model.TopicSummary
import java.text.Normalizer

/**
 * 屏蔽对象类型（B2.7）。规则纯客户端，不落服务端。
 */
enum class BlockTargetType {
    /** 主题：按 [BlockEntry.targetId]（tid）精确命中。 */
    TOPIC,

    /** 版面 / 子版块：按 [BlockEntry.targetId]（fid，合集为 stid）或 [BlockEntry.targetName] 命中。 */
    FORUM,

    /** 关键词：按归一化后的标题子串命中。 */
    KEYWORD,
}

/**
 * 屏蔽命中后的展示方式。
 *
 * - [HIDE]：完全隐藏（默认），列表里不渲染该条目；
 * - [COLLAPSE]：折叠灰显，条目仍在但置灰 / 弱化，不可点进；
 * - [BANNER]：只显示提示条，内容不展开，占位行告知「已屏蔽」。
 */
enum class BlockMode(val label: String, val severity: Int) {
    HIDE("完全隐藏", 0),
    COLLAPSE("折叠灰显", 1),
    BANNER("只显示提示条", 2),
    ;

    companion object {
        /** 兜底解析：空串 / 未知 key 回落 [HIDE]。 */
        fun fromKey(raw: String?): BlockMode = entries.firstOrNull { it.name == raw } ?: HIDE
    }
}

/**
 * 一条本地屏蔽规则（B2.7）。纯客户端：只影响本机展示，不发服务端写接口、不改服务端状态。
 *
 * @property type 屏蔽对象类型
 * @property targetId 主题 tid / 版面 fid（合集 stid 同放这里）；KEYWORD 时为 0
 * @property targetName 版面名 / 关键词原文；TOPIC 时可记主题标题快照（可空）
 * @property mode 命中后的展示方式
 * @property createdAt 创建时刻（epoch 毫秒），管理页排序用；0 = 未记录
 */
data class BlockEntry(
    val type: BlockTargetType,
    val targetId: Long = 0L,
    val targetName: String? = null,
    val mode: BlockMode = BlockMode.HIDE,
    val createdAt: Long = 0L,
) {
    /** 稳定身份键：同类型 + 同标识；去重与解除都按它定位。 */
    val key: String
        get() = when (type) {
            BlockTargetType.TOPIC -> "topic:$targetId"
            BlockTargetType.FORUM -> "forum:$targetId:${targetName.orEmpty()}"
            BlockTargetType.KEYWORD -> "kw:${targetName.orEmpty()}"
        }
}

/**
 * 文本归一化：NFKC（全角→半角）+ 零宽字符去除 + 空白压缩 + 小写。
 * 与 web-vite `normalizeText` 同口径；匹配前两边都过一遍。
 */
fun normalizeBlockText(input: String?): String {
    if (input.isNullOrBlank()) return ""
    val nfkc = Normalizer.normalize(input, Normalizer.Form.NFKC)
    return nfkc
        .replace(Regex("[\\u200B-\\u200F\\u2060\\uFEFF]"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
        .lowercase()
}

/** 版面 / 子版块命中：id 精确（fid 或 stid 任一相等）或归一化名称相等。 */
fun matchesForum(rule: BlockEntry, fid: Long?, stid: Long?, name: String?): Boolean {
    if (rule.type != BlockTargetType.FORUM) return false
    val idHit = rule.targetId != 0L && (rule.targetId == fid || rule.targetId == stid)
    val nameHit = !rule.targetName.isNullOrBlank() &&
        normalizeBlockText(rule.targetName) == normalizeBlockText(name)
    return idHit || nameHit
}

/** 主题命中：tid 精确；关键词规则按归一化标题子串。版面规则不参与主题行命中。 */
fun matchesTopic(rule: BlockEntry, topic: TopicSummary): Boolean = when (rule.type) {
    BlockTargetType.TOPIC -> rule.targetId != 0L && rule.targetId == topic.tid
    BlockTargetType.KEYWORD -> matchesKeyword(rule, topic.subject)
    BlockTargetType.FORUM -> false
}

/**
 * 关键词命中：归一化后子串包含（两边都过归一化）。
 *
 * 比对时**额外丢掉空白**：标题里常混全角空格（`菠　菜`）或换行折叠出的空格，
 * 按「逐字子串」比会漏命中；关键词本身含空格的也一并对齐（`a b` 等同 `ab`）。
 * 归一化函数本身保留单空格（版面名比对用），只在关键词这一层去空白。
 */
fun matchesKeyword(rule: BlockEntry, text: String?): Boolean {
    if (rule.type != BlockTargetType.KEYWORD) return false
    val needle = normalizeBlockText(rule.targetName).replace(" ", "")
    if (needle.isEmpty()) return false
    return normalizeBlockText(text).replace(" ", "").contains(needle)
}

/** 规则列表里命中该主题的第一条规则；未命中返回 null。 */
fun List<BlockEntry>.matchTopic(topic: TopicSummary): BlockEntry? =
    firstOrNull { matchesTopic(it, topic) }

/** 规则列表里命中该版面的第一条规则；未命中返回 null。 */
fun List<BlockEntry>.matchForum(fid: Long?, stid: Long?, name: String?): BlockEntry? =
    firstOrNull { matchesForum(it, fid, stid, name) }

/**
 * 主题命中后生效的展示方式：多条规则同时命中时取严重度最高（HIDE 优先）的一条。
 * 未命中返回 null。
 */
fun effectiveMode(rules: List<BlockEntry>, topic: TopicSummary): BlockMode? =
    rules.filter { matchesTopic(it, topic) }
        .minByOrNull { it.mode.severity }
        ?.mode
