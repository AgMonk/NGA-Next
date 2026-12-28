package com.nga.next.data

/**
 * 发帖提示（12.7，`get_post_hint`）纯 JVM 解析 / 匹配逻辑。
 *
 * 契约来源：官方 `post.js:3487-3542`；接口层 `PostApi.getPostHint` 只回原始缓存文本，
 * 规则解析、正则编译、标题/正文匹配都在本文件完成，不依赖 Android / MMKV，可直接单测。
 *
 * 缓存文本格式（官方 `post.js:3491-3503`）：按换行切分，首行是过期时间戳（unix 秒）；
 * 其后成对出现——奇数行匹配模式、下一行为提示文案。
 */

/** 一条发帖提示规则：[pattern] 匹配模式（`/` 开头按正则体，否则字面量），[message] 命中后的提示文案。 */
data class PostHintRule(val pattern: String, val message: String)

/** 解析后的发帖提示表：[expiresAt] 过期时间戳（unix 秒）；[rules] 成对规则。 */
data class PostHint(val expiresAt: Long, val rules: List<PostHintRule>)

/** 命中结果：[index] 命中规则下标，[message] 提示文案，[matchedText] 命中的原文片段（官方弹窗展示用）。 */
data class PostHintMatch(val index: Int, val message: String, val matchedText: String?)

/**
 * 解析 `get_post_hint` 回包文本。
 *
 * - `raw` 为 null / 空白、首行时间戳非法、已过期 → 返回 null（不拦截发帖）；
 * - 规则按成对下标解析，模式为空的坏行跳过；落单的尾行丢弃；
 * - 任何格式问题都容错返回，不抛异常。
 *
 * @param nowMs 当前时间戳（毫秒）；过期判定口径对齐官方 `(x[0]|0) > __NOW`（秒）。
 */
fun parsePostHint(raw: String?, nowMs: Long): PostHint? {
    if (raw.isNullOrBlank()) return null
    val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val expiresAt = lines.firstOrNull()?.trim()?.toLongOrNull() ?: return null
    if (expiresAt <= nowMs / 1000) return null

    val rules = mutableListOf<PostHintRule>()
    var i = 1
    while (i + 1 < lines.size) {
        val pattern = lines[i]
        val message = lines[i + 1]
        if (pattern.isNotBlank() && message.isNotBlank()) rules += PostHintRule(pattern, message)
        i += 2
    }
    return PostHint(expiresAt, rules)
}

/**
 * 匹配前清理正文：剥掉 `[url=…]` / `[flash=…]` 标签里的地址与 `[img]…[/img]` 的图片地址，
 * 口径对齐官方 `post.js:3507` 的替换正则（只处理 BBCode 标签内的 URL，正文普通文本不动）。
 */
fun normalizePostHintText(text: String): String {
    var out = text
    // [url=...] / [flash=...]：去掉等号后的 URL，保留标签头
    out = Regex("""\[(url|flash)=[^\]]*\]""").replace(out) { m -> "[${m.groupValues[1]}]" }
    // [img]...[/img]：去掉图片地址（保留标签头，直到下一个 `[` 或结尾）
    out = Regex("""\[img\][^\[]*""").replace(out, "[img]")
    return out
}

/**
 * 把单条模式编译为正则；非法正则返回 null（跳过该规则，不崩发帖链路）。
 *
 * - 模式以 `/` 开头：去掉首尾 `/` 后作为正则体（官方 `post.js:3495-3496`）；
 * - 否则：ASCII 字符（0x00-0x7f）转义成 `\xHH`（制表符 9 → `\t`），非 ASCII 保留原样，
 *   对齐官方 `post.js:3497-3501` 的 JS 字节口径；编译出的正则等价于字面量匹配。
 */
fun buildRegex(pattern: String): Regex? = runCatching {
    if (pattern.startsWith("/")) {
        val body = pattern.removePrefix("/").removeSuffix("/")
        Regex(body)
    } else {
        val escaped = buildString {
            pattern.forEach { c ->
                val code = c.code
                when {
                    code == 9 -> append("\\t")
                    code < 128 -> append("\\x" + code.toString(16).padStart(2, '0'))
                    else -> append(c)
                }
            }
        }
        Regex(escaped)
    }
}.getOrNull()

private data class CompiledRule(val index: Int, val rule: PostHintRule, val regex: Regex)

/**
 * 命中检查：先匹配主题标题，再匹配正文（正文先经 [normalizePostHintText] 剥 URL）。
 * 按规则顺序返回第一条命中；[hint] 为 null / 无规则 / 全部未命中 → null。
 */
fun matchPostHint(hint: PostHint?, subject: String, content: String): PostHintMatch? {
    hint ?: return null
    val compiled = hint.rules.mapIndexedNotNull { index, rule ->
        buildRegex(rule.pattern)?.let { CompiledRule(index, rule, it) }
    }
    if (compiled.isEmpty()) return null

    // 官方把全部规则拼成一个交替正则：先在标题里找**最靠前**的命中，再在正文里找；
    // 同一位置多条命中时按规则先后取前者（与 `a|b` 左优先一致）。
    for (target in listOf(subject, normalizePostHintText(content))) {
        var best: MatchResult? = null
        var bestRule: CompiledRule? = null
        for (c in compiled) {
            val m = c.regex.find(target) ?: continue
            if (best == null || m.range.first < best!!.range.first) {
                best = m
                bestRule = c
            }
        }
        if (best != null && bestRule != null) {
            return PostHintMatch(bestRule.index, bestRule.rule.message, best.value)
        }
    }
    return null
}
