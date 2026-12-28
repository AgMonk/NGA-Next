/*
 * 骰子表达式解析与 LCG 确定性掷骰（官方 `bbscode.js` 的 `sRand` / 旧 App `DiceUtils` 口径）。
 *
 * 两引擎（Compose / HTML）共用这一份纯逻辑，保证同一份种子算出的结果一致：
 * - 初始种子 = authorId + topicId + postId（Long 相加，对齐旧 App
 *   `DiceUtils.calculate(nodes, authorUid + topicId + replyId)`）；
 * - 每掷一颗骰推进一次 LCG：`seed = (seed × 9301 + 49297) mod 233280`；
 * - 单颗骰结果：`floor(seed / 233280 × M) + 1`，落在 [1, M]；
 * - 表达式格式：`+固定值+NdM+固定值...`，如 `2d6+3`、`1d100+2d50`；
 * - 非法 / 空表达式优雅降级：[DiceResult.valid] 为 false，total 为 null，不抛异常。
 *
 * 纯 Kotlin、无 Android 依赖；App 侧直接调用本对象即可。
 */

package com.nga.bbscode

object BbsCodeDice {

    private const val MOD = 233280
    private const val MULT = 9301
    private const val INC = 49297

    /** 官方上限：骰子个数 > 10 或面数 > 100000 视为非法（bbscode.js 同口径）。 */
    private const val MAX_DICE = 10
    private const val MAX_FACES = 100_000

    /** `NdM`：N 可省略（默认 1），M 为面数；大小写 d 都吃。 */
    private val DICE_RE = Regex("""^(\d{0,10})[dD](\d{1,10})$""")

    /** 一次掷骰项：面数为 0 表示固定值。 */
    data class Roll(
        val faces: Int,
        val values: List<Int>,
        val fixed: Int,
    )

    /**
     * 骰子计算结果。
     *
     * @param expression 原始表达式（已 trim）。
     * @param valid 表达式是否可解析；false 时 [total] 为 null，展示降级为 `[骰子: 表达式]`。
     * @param total 所有骰子结果与固定值之和；非法为 null。
     * @param breakdown 明细，对齐官方输出（无前导 `+`，如 `d6(4)+d6(2)+3`；
     *   官方 `bbscode.js` 在拼 `ROLL : 表达式=明细=总和` 时用 `substr(1)` 去掉了首个 `+`）。
     */
    data class DiceResult(
        val expression: String,
        val valid: Boolean,
        val total: Int?,
        val breakdown: String,
        val rolls: List<Roll>,
    ) {
        /** 双引擎统一展示文案：合法 `ROLL : 表达式=明细=总和`；非法 `[骰子: 表达式]`。 */
        val displayText: String
            get() = if (valid) "ROLL : $expression=$breakdown=$total" else "[骰子: $expression]"
    }

    /** 按作者 / 主题 / 楼层 ID 组合种子求值。 */
    fun evaluate(expr: String, authorId: Long, topicId: Long, postId: Long): DiceResult =
        evaluate(expr, authorId + topicId + postId)

    /** 直接给定初始种子求值（单测可复现用）。 */
    fun evaluate(expr: String, seed: Long): DiceResult {
        val raw = expr.trim()
        if (raw.isEmpty()) return invalid(raw)

        val tokens = raw.split('+').map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return invalid(raw)

        var current = seed
        val rolls = mutableListOf<Roll>()
        var total = 0
        val breakdown = StringBuilder()

        for (token in tokens) {
            val diceMatch = DICE_RE.matchEntire(token)
            if (diceMatch != null) {
                val count = diceMatch.groupValues[1].ifEmpty { "1" }.toIntOrNull() ?: return invalid(raw)
                val faces = diceMatch.groupValues[2].toIntOrNull() ?: return invalid(raw)
                if (count !in 1..MAX_DICE || faces !in 1..MAX_FACES) return invalid(raw)

                val values = ArrayList<Int>(count)
                repeat(count) {
                    current = ((current * MULT + INC) % MOD + MOD) % MOD
                    // floor(seed / 233280 × M) + 1；current 非负，整数除法即 floor
                    values.add(((current * faces / MOD) + 1).toInt())
                }
                for (v in values) {
                    if (breakdown.isNotEmpty()) breakdown.append('+')
                    breakdown.append("d").append(faces).append('(').append(v).append(')')
                    total += v
                }
                rolls += Roll(faces, values, fixed = 0)
            } else {
                val fixed = token.toIntOrNull() ?: return invalid(raw)
                total += fixed
                if (fixed >= 0 && breakdown.isNotEmpty()) breakdown.append('+')
                breakdown.append(fixed)
                rolls += Roll(faces = 0, values = emptyList(), fixed = fixed)
            }
        }

        return DiceResult(
            expression = raw,
            valid = true,
            total = total,
            breakdown = breakdown.toString(),
            rolls = rolls,
        )
    }

    private fun invalid(raw: String): DiceResult =
        DiceResult(expression = raw, valid = false, total = null, breakdown = "", rolls = emptyList())
}
