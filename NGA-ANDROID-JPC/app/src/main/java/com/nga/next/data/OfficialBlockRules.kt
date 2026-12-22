package com.nga.next.data

import com.nga.webapi.model.BlockConfig

/**
 * 官方屏蔽配置（`ucp get_block_word` 三行）的命中类型。
 */
enum class OfficialBlockKind {
    /** 屏蔽用户（第三行名单）：按 uid 或用户名命中。 */
    USER,

    /** 屏蔽关键词（第二行）：按归一化子串命中。 */
    KEYWORD,
}

/**
 * 一次官方屏蔽命中：[value] 是命中的规则原文（用户 uid / 用户名 token 或关键词）。
 */
data class OfficialBlockHit(
    val kind: OfficialBlockKind,
    val value: String,
)

/**
 * 官方屏蔽配置编译后的匹配模型（纯函数，JVM 可测）。
 *
 * 服务端只存配置串、不做过滤，展示层按这里编译出的三组规则在本地判定：
 * - [userUids]：屏蔽用户行中的 UID token（含存量 `uid/用户名` 的 UID 部分）；
 * - [userNames]：屏蔽用户行中的纯用户名（归一化后精确匹配，`#anony_` 匿名桶忽略）；
 * - [keywords]：屏蔽关键词行的空格分隔 token。
 *
 * 口径与 web-vite `blockMatch.ts` 一致：关键词同时匹配原文与去 BBCode 标签文本；
 * 匿名作者（uid 非正 / 无用户名的匿名行）不参与用户规则匹配。
 */
data class OfficialBlockRules(
    val userUids: Set<Long> = emptySet(),
    val userNames: Set<String> = emptySet(),
    val keywords: List<String> = emptyList(),
) {
    val isEmpty: Boolean
        get() = userUids.isEmpty() && userNames.isEmpty() && keywords.isEmpty()

    /**
     * 作者命中：uid 精确优先（楼层数据通常只有 authorid）；用户名按归一化精确。
     * uid 为空 / 非正（匿名、游客）直接放行。
     */
    fun matchAuthor(uid: Long?, name: String?): OfficialBlockHit? {
        if (uid == null || uid <= 0L) return null
        if (uid in userUids) return OfficialBlockHit(OfficialBlockKind.USER, uid.toString())
        val normalized = normalizeOfficialName(name) ?: return null
        if (normalized in userNames) return OfficialBlockHit(OfficialBlockKind.USER, normalized)
        return null
    }

    /**
     * 关键词命中：原文与去 BBCode 标签文本各比一次（`[b]敏[/b]感` 插标签时只看其一都会漏），
     * 两边都过 [normalizeBlockText] 并去掉空白（与 [matchesKeyword] 同口径）。
     */
    fun matchKeyword(text: String?): OfficialBlockHit? {
        if (keywords.isEmpty() || text.isNullOrEmpty()) return null
        val raw = normalizeBlockText(text).replace(" ", "")
        val plain = normalizeBlockText(stripBbCodeTags(text)).replace(" ", "")
        if (raw.isEmpty() && plain.isEmpty()) return null
        keywords.forEach { keyword ->
            val needle = normalizeBlockText(keyword).replace(" ", "")
            if (needle.isEmpty()) return@forEach
            if (raw.contains(needle) || (plain.isNotEmpty() && plain.contains(needle))) {
                return OfficialBlockHit(OfficialBlockKind.KEYWORD, keyword)
            }
        }
        return null
    }

    companion object {
        val EMPTY = OfficialBlockRules()

        /** 把 [BlockConfig] 编译成匹配模型；token 形态兼容 `12345`、`某用户`、`12345/某用户`。 */
        fun from(config: BlockConfig): OfficialBlockRules {
            val uids = LinkedHashSet<Long>()
            val names = LinkedHashSet<String>()
            config.users.split(' ', '\t', '\n')
                .filter { it.isNotBlank() }
                .forEach { raw ->
                    val slash = raw.indexOf('/')
                    val left = if (slash > 0) raw.substring(0, slash) else ""
                    if (slash > 0 && left.isNotEmpty() && left.all { it.isDigit() }) {
                        left.toLongOrNull()?.takeIf { it > 0L }?.let { uids += it }
                        raw.substring(slash + 1).let { normalizeOfficialName(it)?.let { n -> names += n } }
                        return@forEach
                    }
                    if (raw.all { it.isDigit() }) {
                        raw.toLongOrNull()?.takeIf { it > 0L }?.let { uids += it }
                    } else {
                        normalizeOfficialName(raw)?.let { names += it }
                    }
                }
            val kws = config.keywords.split(' ', '\t', '\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
            return OfficialBlockRules(uids, names, kws)
        }
    }
}

/** BBCode 标签（`[b]` / `[/b]` / `[pid=1,2]` 等）最大 200 字符，与 web-vite `BBCODE_TAG` 同口径。 */
private val bbCodeTagRegex = Regex("\\[[^\\[\\]]{0,200}]")

/** 去掉 BBCode 标签，只用于关键词二次匹配。 */
fun stripBbCodeTags(text: String?): String =
    if (text.isNullOrEmpty()) "" else text.replace(bbCodeTagRegex, "")

/** 作者名归一：过 [normalizeBlockText] + 去 BBCode 标签；空串 / 匿名临时名不参与用户名匹配。 */
private fun normalizeOfficialName(name: String?): String? {
    val normalized = normalizeBlockText(stripBbCodeTags(name))
    if (normalized.isEmpty() || normalized.startsWith("#anony_")) return null
    return normalized
}