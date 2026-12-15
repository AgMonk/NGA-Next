package com.nga.webapi.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 一条任务（`mission get` 的 `data[0][i]`，见 `MissionApi.md` §1/§5）。
 *
 * 服务端把「任务定义」和「我的进度」塞进两个**数字键对象**：
 * - `raw_detail`：任务定义（`6`=事件、`5`=冷却天数、`11`=结束时间…）；
 * - `raw_stat`：我的进度（`6`=本周期是否已完成、`4`=上次计数、`7`=本周期起点…）。
 *
 * 这里**不把数字键拆成具名字段**：`MissionApi.md` 只实测到签到任务（`id=30`）的键，
 * 其它任务的键集合没证据，硬编码具名反序列化器会在缺键/多键时整条丢弃。
 * 保留原始 JSON，按需用下面的语义访问器读，未知键自然被忽略。
 */
@Serializable
data class MissionInfo(
    val id: Long = 0,
    val name: String = "",
    val info: String = "",
    val detail: String = "",
    /** 进度的人话描述（服务端排版好的多行文本，直接展示）。 */
    val stat: String = "",
    @SerialName("raw_detail") val rawDetail: JsonElement = JsonObject(emptyMap()),
    @SerialName("raw_stat") val rawStat: JsonElement = JsonObject(emptyMap()),
) {

    /** 事件类型（`raw_detail[6]`）：1=签到。 */
    val event: Int get() = rawDetail(KEY_EVENT).toInt()

    /** 冷却天数（`raw_detail[5]`）。 */
    val cooldownDays: Int get() = rawDetail(KEY_COOLDOWN).toInt()

    /** 任务结束时间（`raw_detail[11]`，秒级；0 = 不限）。 */
    val endTime: Long get() = rawDetail(KEY_END)

    /** 本周期是否已完成（`raw_stat[6]`，实测未完成 `0` / 已完成 `1`）。 */
    val doneThisCycle: Boolean get() = rawStat(KEY_DONE) == 1L

    /** 上次计数（`raw_stat[4]`）：小于 [cycleStart] 即本周期还没做（§5 的可做判定）。 */
    val lastCount: Long get() = rawStat(KEY_LAST_COUNT)

    /** 本周期起点（`raw_stat[7]`，当天 00:00 +08:00 的秒级时间戳）。 */
    val cycleStart: Long get() = rawStat(KEY_CYCLE_START)

    /** 完成时间（`raw_stat[3]`）。 */
    val finishedAt: Long get() = rawStat(KEY_FINISHED_AT)

    /** 连续计数（`raw_stat[1]`，签到=连续天数）。 */
    val continued: Int get() = rawStat(KEY_CONTINUED).toInt()

    /** 累计计数（`raw_stat[2]`，签到=总天数）。 */
    val total: Int get() = rawStat(KEY_TOTAL).toInt()

    /**
     * 「现在能做」的判定。
     *
     * 以 `raw_stat[6]` 为准（§5 实测）；`6` 缺失时退回「上次计数 < 周期起点」这一条，
     * 两条都读不到就按「不能做」处理——宁可少显示按钮，也不要让用户点了必失败。
     */
    val actionable: Boolean
        get() = when {
            rawStatOrNull(KEY_DONE) != null -> !doneThisCycle
            rawStatOrNull(KEY_LAST_COUNT) != null && rawStatOrNull(KEY_CYCLE_START) != null ->
                lastCount < cycleStart
            else -> false
        }

    private fun rawDetail(key: Int): Long = rawNumber(rawDetail, key) ?: 0L

    private fun rawStat(key: Int): Long = rawStatOrNull(key) ?: 0L

    private fun rawStatOrNull(key: Int): Long? = rawNumber(rawStat, key)

    companion object {
        /** `raw_detail[6]`：事件类型。 */
        const val KEY_EVENT = 6
        const val KEY_COOLDOWN = 5
        const val KEY_END = 11

        /** `raw_stat` 的键位（§5 实测）。 */
        const val KEY_CONTINUED = 1
        const val KEY_TOTAL = 2
        const val KEY_FINISHED_AT = 3
        const val KEY_LAST_COUNT = 4
        const val KEY_DONE = 6
        const val KEY_CYCLE_START = 7

        /**
         * 数字键取值。值可能是数字也可能是数字字符串（统计字段实测两种都出现过），
         * 数组形态（若哪天改成按位输出）按 `key - 1` 兜底，取不到就返回 null。
         */
        internal fun rawNumber(raw: JsonElement, key: Int): Long? {
            val el: JsonElement? = when (raw) {
                is JsonObject -> raw[key.toString()]
                is JsonArray -> raw.getOrNull(key - 1)
                else -> null
            }
            return (el as? JsonPrimitive)?.content?.trim()?.toLongOrNull()
        }
    }
}

/** `mission checkin_count_add` 的回执（§5）。 */
data class MissionCheckResult(
    /** 是否判定为完成（`data[1][1][mid].raw_stat[6] == 1`；拿不到任务体时退化为「有回执文案」）。 */
    val completed: Boolean,
    /** 完成后的任务体（服务端回的最高真值；可空）。 */
    val mission: MissionInfo?,
    /** 奖励回执，服务端自然语言（如「获得声望 N币(61) 1, 」），原样展示。 */
    val message: String,
)
