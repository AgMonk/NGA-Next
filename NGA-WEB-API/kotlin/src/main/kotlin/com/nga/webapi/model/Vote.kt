package com.nga.webapi.model

import kotlinx.serialization.Serializable

/**
 * 投票 / 投注 / 评分（`read.php` 的 `vote` 字段，5.10）。
 *
 * 契约来源（按优先级）：官方 `NGA-OFFICIAL-JS/data/read.js` 的 `commonui.vote`
 * （`voteFormat` / `voteFormatGroup` / `voteDefault` / `voteBet`，
 * 2026-12-14 逐行核对）> `00-conventions.md` §9.44 + `TopicReadApi.md` §11
 * > web-vite `api/topicRead.ts` 的 `parseVote`。
 *
 * `vote` 是**`~` 分隔的键值流**（官方 `__NUKE.scDe` 按 2 个一段取 pairs），
 * 实测样本：
 * ```
 * 215170~选项甲~215171~选项乙~max_select~1~end~1796783906~_215170~0,0,0~_215171~0,0,0
 * ```
 * - **纯数字键** = 选项 id → 选项文本（官方键名 `til`）；**id 0 恒跳过**（官方 `if(k|0)==0 continue`）；
 * - `_<选项id>` = 该选项统计段 `票数,投注铜币,总人数`（总人数取各条最大值）；
 * - 其余键：`max_select`（最多可选）、`end`（结束时间，unix 秒）、`type`
 *   （0 投票 / 1 投注 / 2 主题评分 / 3 回复评分 / 4 问答图）、`min`/`max`（投注额上下限）、
 *   `done`（**逗号分隔**的胜出选项 id，可多项）、`opt`（结果可见方式位）、
 *   `priv`（声望门槛，形如 `r-21000_圈内人`）。
 *
 * 与 web-vite 的三处差异（**以官方为准**）：
 * 1. 选项 **id 0** 被跳过（web-vite 未跳过）；
 * 2. 分组标记是「选项文本**以** `===` **开头**」（官方 `til.substr(0,3)`），
 *    且**只有** `tid > 38056407` 时才切组；老主题里该选项是**普通选项**（计入本组票数），
 *    web-vite 一律丢弃；
 * 3. 已截止判定是 **now > end**（官方 `atv = !x.end || now <= x.end`），边界秒仍可投票。
 */
enum class VoteKind {
    /** 普通投票（`type=0`）。 */
    VOTE,

    /** 投注（`type=1`），带铜币上下限。 */
    BET,

    /** 主题评分（`type=2`）。 */
    SCORE,

    /** 回复评分（`type=3`）。 */
    SCORE_REPLY,

    /** 问答图（`type=4`，官方 `TYPE_QACHART`）：展示型，不参与投票。 */
    QA_CHART,
}

/**
 * 一个投票选项。
 *
 * [countPer] / [moneyPer] 是**组内**占比（0~1，官方 `voteFormatGroup`：进度条按组归一）；
 * [countBar] / [moneyBar] 是**进度条实际宽度**（0~1）：官方在占比上再乘一个倍率
 * `mul = max(0.75 / mostrate, 1)`，使本组最高项至少占 75% 宽。
 */
@Serializable
data class VoteOption(
    /** 选项 id（提交投票时的 `voteid` 入参）。 */
    val id: Long = 0,
    /** 选项文本。 */
    val label: String = "",
    /** 分组序号（分组标记处切组）。 */
    val group: Int = 0,
    /** 被选次数（票数）。 */
    val count: Int = 0,
    /** 投注铜币（只有投注型非 0）。 */
    val money: Long = 0,
    /** 组内票数占比 0~1。 */
    val countPer: Double = 0.0,
    /** 组内投注额占比 0~1。 */
    val moneyPer: Double = 0.0,
    /** 票数进度条宽度 0~1（占比 × 官方倍率）。 */
    val countBar: Double = 0.0,
    /** 投注额进度条宽度 0~1。 */
    val moneyBar: Double = 0.0,
    /** 已结算时该选项是否胜出。 */
    val winner: Boolean = false,
)

/** 一份完整的投票 / 投注 / 评分数据。 */
@Serializable
data class VoteData(
    val kind: VoteKind = VoteKind.VOTE,
    /** 原始 `type`：0 投票 / 1 投注 / 2 主题评分 / 3 回复评分 / 4 问答图。 */
    val type: Int = 0,
    /** 最多可选 / 可投注项数（缺省 1）。 */
    val maxSelect: Int = 1,
    /** 结束时间（unix 秒）；null = 不限。 */
    val end: Long? = null,
    /** 是否已过截止时间（官方口径：`now > end` 才算截止，边界秒仍可投票）。 */
    val ended: Boolean = false,
    /** 投注额下限（铜币）。 */
    val min: Long? = null,
    /** 投注额上限（铜币）。 */
    val max: Long? = null,
    /** 结果可见方式位：1 = 提交后可查看，2 = 结束后可查看。 */
    val opt: Int = 0,
    /** 声望门槛原文（形如 `r-21000_圈内人`），展示时要剥前缀。 */
    val priv: String? = null,
    /** 参与人数（各选项统计段里总人数的最大值）。 */
    val totalPeople: Int = 0,
    /** 总票数。 */
    val totalCount: Int = 0,
    /** 总投注额（铜币）。 */
    val totalMoney: Long = 0,
    /** 已结算的胜出选项 id（可多项）。 */
    val winners: List<Long> = emptyList(),
    /** 是否已结算（`done` 非空）。 */
    val done: Boolean = false,
    /** 选项列表（保持服务端原始顺序）。 */
    val options: List<VoteOption> = emptyList(),
) {
    /** 评分型（主题评分 / 回复评分）：只显示均分，不显示票数占比。 */
    val isScore: Boolean get() = kind == VoteKind.SCORE || kind == VoteKind.SCORE_REPLY

    /** 投注型：额外显示投注额条。 */
    val isBet: Boolean get() = kind == VoteKind.BET

    /** 问答图（`type=4`）：只展示，不参与投票交互。 */
    val isQaChart: Boolean get() = kind == VoteKind.QA_CHART

    /** 多组投票时才需要分组表头。 */
    val grouped: Boolean get() = options.map { it.group }.distinct().size > 1
}

/**
 * `vote` 键值流 → [VoteData]。
 *
 * 纯函数、无状态：时间相关的 [VoteData.ended] 由调用方传入的 `nowSeconds` 决定，
 * 便于单测固定时间。
 */
object VoteParser {

    /**
     * 分组生效门槛：官方只对 `tid > 38056407` 的新主题认分组标记，
     * 老主题里标记项是**普通选项**（计入本组票数）。
     */
    const val MULTI_GROUP_TID = 38056407L

    /** 分组标记前缀（官方用 `substr(0,3)` 判前缀，不是全等）。 */
    private const val GROUP_MARK = "==="

    /** 进度条倍率下限：官方让本组最高项至少占 75% 宽。 */
    private const val BAR_MIN_RATIO = 0.75

    /**
     * 解析 `vote` 串；没有投票（无 `~`）时返回 null。
     *
     * @param raw `vote` 原文（`__T.post_misc_var.vote` 或主楼 `__R[0].vote`）
     * @param tid 主题 id（决定分组标记是否生效）
     * @param nowSeconds 当前时间（unix 秒），用于算 [VoteData.ended]
     */
    fun parse(raw: String?, tid: Long = 0L, nowSeconds: Long = System.currentTimeMillis() / 1000): VoteData? {
        val text = raw?.trim().orEmpty()
        if (!text.contains('~')) return null

        // 键值流按 2 个一段切；末尾落单的半段直接丢弃（官方 scDe 同口径）
        val parts = text.split('~')
        val map = LinkedHashMap<String, String>()
        var i = 0
        while (i + 1 < parts.size) {
            map[parts[i]] = parts[i + 1]
            i += 2
        }

        val winners = map["done"].orEmpty()
            .split(',')
            .mapNotNull { it.trim().toLongOrNull() }
            .filter { it > 0 }

        // 选项：纯数字键 → 选项 id，值为文本；id 0 恒跳过（官方 if(k|0)==0 continue）
        val options = ArrayList<VoteOption>()
        var group = 0
        for ((key, value) in map) {
            if (key.isEmpty() || !key.all { it in '0'..'9' }) continue
            val id = key.toLongOrNull() ?: continue
            if (id == 0L) continue
            // 分组标记：文本以 === 开头；只有新主题才切组，老主题里它是普通选项
            if (value.startsWith(GROUP_MARK) && tid > MULTI_GROUP_TID) {
                group++
                continue
            }
            options += VoteOption(id = id, label = value.trim(), group = group, winner = id in winners)
        }

        // 统计段：下划线开头的选项 id = 票数,投注铜币,总人数（官方 voteFormat：缺项按 0，不崩）
        var totalPeople = 0
        for ((key, value) in map) {
            val optId = key.takeIf { it.startsWith('_') && it.length > 1 }
                ?.drop(1)
                ?.takeIf { it.all { c -> c in '0'..'9' } }
                ?.toLongOrNull()
                ?: continue
            val index = options.indexOfFirst { it.id == optId }
            if (index < 0) continue
            val stat = value.split(',')
            val count = stat.getOrNull(0)?.trim()?.toIntOrNull() ?: 0
            val money = stat.getOrNull(1)?.trim()?.toLongOrNull() ?: 0
            val people = stat.getOrNull(2)?.trim()?.toIntOrNull() ?: 0
            options[index] = options[index].copy(count = count, money = money)
            totalPeople = maxOf(totalPeople, people)
        }

        // 组内占比 + 进度条倍率（官方 voteFormatGroup）
        options.groupBy { it.group }.values.forEach { list ->
            val countSum = list.sumOf { it.count }
            val moneySum = list.sumOf { it.money }
            val countMost = list.maxOf { it.count.toLong() }
            val moneyMost = list.maxOf { it.money }
            val countMul = barMultiplier(countMost, countSum.toLong())
            val moneyMul = barMultiplier(moneyMost, moneySum)
            list.forEach { opt ->
                val index = options.indexOfFirst { it.id == opt.id }
                if (index < 0) return@forEach
                val countPer = if (countSum > 0) opt.count.toDouble() / countSum else 0.0
                val moneyPer = if (moneySum > 0) opt.money.toDouble() / moneySum else 0.0
                options[index] = options[index].copy(
                    countPer = countPer,
                    moneyPer = moneyPer,
                    countBar = (countPer * countMul).coerceIn(0.0, 1.0),
                    moneyBar = (moneyPer * moneyMul).coerceIn(0.0, 1.0),
                )
            }
        }

        val type = numOf(map, "type")?.toInt() ?: 0
        val end = numOf(map, "end")?.toLong()?.takeIf { it > 0 }
        return VoteData(
            kind = when (type) {
                1 -> VoteKind.BET
                2 -> VoteKind.SCORE
                3 -> VoteKind.SCORE_REPLY
                4 -> VoteKind.QA_CHART
                else -> VoteKind.VOTE
            },
            type = type,
            maxSelect = maxOf(1, numOf(map, "max_select")?.toInt() ?: 1),
            end = end,
            // 官方 atv = !x.end || now <= x.end → 边界秒仍算「未截止」
            ended = end != null && nowSeconds > end,
            min = numOf(map, "min")?.toLong(),
            max = numOf(map, "max")?.toLong(),
            opt = numOf(map, "opt")?.toInt() ?: 0,
            priv = map["priv"]?.takeIf { it.isNotBlank() },
            totalPeople = totalPeople,
            totalCount = options.sumOf { it.count },
            totalMoney = options.sumOf { it.money },
            winners = winners,
            done = winners.isNotEmpty(),
            options = options,
        )
    }

    /**
     * 官方进度条倍率：`mul = (mostrate < 0.75) ? (0.75 / mostrate) : 1`。
     *
     * 官方对投注额那一份（`scoMost`）的赋值写错了（恒等赋值，最高项算不出来），
     * 这里按**票数同口径**修正为组内最高投注额。
     */
    private fun barMultiplier(most: Long, sum: Long): Double {
        if (sum <= 0) return 1.0
        val mostRate = most.toDouble() / sum.toDouble()
        if (mostRate <= 0.0) return 1.0
        return if (mostRate < BAR_MIN_RATIO) BAR_MIN_RATIO / mostRate else 1.0
    }

    /**
     * 键值流里的数字：空串按 0（官方 `Number('')` 即 0），非数字按缺省处理。
     */
    private fun numOf(map: Map<String, String>, key: String): Double? {
        val raw = map[key] ?: return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return 0.0
        return trimmed.toDoubleOrNull()?.takeIf { it.isFinite() }
    }
}
