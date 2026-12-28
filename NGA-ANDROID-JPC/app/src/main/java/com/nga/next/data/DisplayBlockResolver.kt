package com.nga.next.data

import com.nga.webapi.model.TopicSummary

/**
 * 主题行命中屏蔽后的统一判定结果。
 *
 * @property mode 展示方式：B2.7 显式规则按用户设置；官方 / 额外屏蔽未配方式时使用调用方传入的默认方式（缺省 [BlockMode.BANNER]）
 * @property reasons 命中原因（可多条，占位条合并展示）
 */
data class TopicBlockDecision(
    val mode: BlockMode,
    val reasons: List<String>,
)

/**
 * 楼层 / 楼中楼命中屏蔽后的统一判定结果。
 *
 * @property reasons 命中原因（如「已屏蔽该用户」「正文命中屏蔽关键词「xx」」）
 * @property remark 额外屏蔽用户自带的备注（有则随提示展示）
 */
data class ReplyBlockDecision(
    val reasons: List<String>,
    val remark: String? = null,
)

/**
 * 展示层屏蔽统一判定（三套数据合并）：
 *
 * 1. **B2.7 本地规则**（主题 tid / 关键词 × 三态）——显式规则优先决定展示方式（多规则取最严，HIDE 最优先）；
 * 2. **额外屏蔽**（A04，uid 精确 + 备注 / 关键词）——命中原因并入占位条；
 * 3. **官方屏蔽**（`get_block_word` 名单，[officialEnabled] 控制是否生效）——命中原因并入占位条。
 *
 * 纯函数，不改原始数据、不删条目：调用方负责按 [TopicBlockDecision.mode] 渲染占位 / 折叠 / 隐藏，
 * 保证分页、回复数与楼层号（lou）与服务端一致。
 */
object DisplayBlockResolver {

    /**
     * 主题列表行判定。版面 / 合集入口行（[TopicSummary.isEntryRow]）直接放行。
     * 未命中任何一套规则返回 null。
     */
    fun resolveTopic(
        topic: TopicSummary,
        rules: List<BlockEntry> = emptyList(),
        official: OfficialBlockRules = OfficialBlockRules.EMPTY,
        officialEnabled: Boolean = true,
        extra: ExtraBlockConfig = ExtraBlockConfig(),
        defaultMode: BlockMode = BlockMode.BANNER,
    ): TopicBlockDecision? {
        if (topic.isEntryRow) return null

        val reasons = mutableListOf<String>()
        val matchedRules = rules.filter { matchesTopic(it, topic) }
        matchedRules.forEach { reasons += ruleReason(it) }

        // 额外屏蔽：作者 uid 精确（匿名 uid 非正不命中）+ 标题关键词
        topic.authorUid?.takeIf { it > 0L }?.let { uid ->
            extra.userOf(uid)?.let { user ->
                val remark = user.remark?.trim()?.ifBlank { null }
                reasons += if (remark != null) "已屏蔽该用户（备注：$remark）" else "已屏蔽该用户"
            }
        }
        extra.keywordOf(topic.subject)?.let { reasons += "标题命中屏蔽关键词「${it.value}」" }

        // 官方屏蔽：作者（uid / 用户名）+ 标题关键词
        if (officialEnabled && !official.isEmpty) {
            official.matchAuthor(topic.authorUid, topic.displayAuthor)?.let {
                reasons += "作者在官方屏蔽名单"
            }
            official.matchKeyword(topic.subject)?.let { hit ->
                reasons += "标题命中官方屏蔽关键词「${hit.value}」"
            }
        }

        if (reasons.isEmpty()) return null
        val mode = matchedRules.minByOrNull { it.mode.severity }?.mode ?: defaultMode
        return TopicBlockDecision(mode = mode, reasons = reasons.distinct())
    }

    /**
     * 楼层（主楼 / 回复）与楼中楼（评论 / 热评）判定。
     *
     * @param content 楼层正文原文（BBCode）
     * @param subject 楼层标题（主楼即主题标题；楼中楼传评论自带标题，没有则 null）
     * @param authorUid 作者 uid（匿名楼层传非正值或 null，不参与用户规则匹配）
     * @param authorName 作者展示名（匿名 / 空不参与用户名匹配）
     */
    fun resolveReply(
        content: String?,
        subject: String? = null,
        authorUid: Long? = null,
        authorName: String? = null,
        official: OfficialBlockRules = OfficialBlockRules.EMPTY,
        officialEnabled: Boolean = true,
        extra: ExtraBlockConfig = ExtraBlockConfig(),
    ): ReplyBlockDecision? {
        val reasons = mutableListOf<String>()
        var remark: String? = null

        // 额外屏蔽：用户（uid 精确，带备注）+ 关键词（正文 / 标题）
        if (authorUid != null && authorUid > 0L) {
            extra.userOf(authorUid)?.let { user ->
                reasons += "已屏蔽该用户"
                remark = user.remark?.trim()?.ifBlank { null }
            }
        }
        extra.keywordOf(content)?.let { reasons += "正文命中屏蔽关键词「${it.value}」" }
        if (!subject.isNullOrBlank()) {
            extra.keywordOf(subject)?.let { reasons += "标题命中屏蔽关键词「${it.value}」" }
        }

        // 官方屏蔽：作者 + 正文 / 标题关键词
        if (officialEnabled && !official.isEmpty) {
            official.matchAuthor(authorUid, authorName)?.let { reasons += "作者在官方屏蔽名单" }
            official.matchKeyword(content)?.let { hit ->
                reasons += "正文命中官方屏蔽关键词「${hit.value}」"
            }
            if (!subject.isNullOrBlank()) {
                official.matchKeyword(subject)?.let { hit ->
                    reasons += "标题命中官方屏蔽关键词「${hit.value}」"
                }
            }
        }

        if (reasons.isEmpty() && remark == null) return null
        return ReplyBlockDecision(reasons = reasons.distinct(), remark = remark)
    }

    /** B2.7 本地规则命中原因文案。 */
    private fun ruleReason(entry: BlockEntry): String = when (entry.type) {
        BlockTargetType.TOPIC -> "命中本地屏蔽规则（主题 #${entry.targetId}）"
        BlockTargetType.FORUM -> "所在版面被屏蔽"
        BlockTargetType.KEYWORD -> "标题命中本地屏蔽关键词「${entry.targetName.orEmpty()}」"
    }
}