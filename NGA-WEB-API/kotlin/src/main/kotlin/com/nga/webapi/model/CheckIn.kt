package com.nga.webapi.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 签到状态（`check_in get_stat` 的 `data[0]`，字段与 Kotlin 版 `CheckInStatus` 一一对应，
 * 见 `AccountApi.md` §1）。
 *
 * `now_day` / `last_day` 是**天数纪元**（自 1970-01-01 起的天数），不是 yyyymmdd；
 * 今日是否已签 = `now_day == last_day`，不需要客户端自己算时区。
 */
@Serializable
data class CheckInStatus(
    val uid: Long = 0,
    /** 连续签到天数。 */
    val continued: Int = 0,
    /** 累计签到天数。 */
    val sum: Int = 0,
    @SerialName("last_continued") val lastContinued: Int = 0,
    @SerialName("last_continued_day") val lastContinuedDay: Int = 0,
    @SerialName("last_time") val lastTime: Long = 0,
    @SerialName("last_day") val lastDay: Int = 0,
    @SerialName("now_day") val nowDay: Int = 0,
    /** 本周第几天。 */
    val week: Int = 0,
    /** 签到前为 null，签到后为字符串 `continued`，**不要当布尔用**。 */
    @SerialName("bak_continued") val bakContinued: String? = null,
) {
    val signedToday: Boolean get() = nowDay != 0 && nowDay == lastDay
}

/** `data[1]`：钱包段。`money` 是金币，`moneyN` 是 N 币。 */
@Serializable
data class CheckInWallet(
    val uid: Long = 0,
    val money: Long = 0,
    @SerialName("money_n") val moneyN: Long = 0,
    @SerialName("have_common_exam") val haveCommonExam: Int = 0,
)

/** 一次 `get_stat` 的完整结果：状态 + 钱包 + 每日随机文案（可能多句）。 */
data class CheckInOverview(
    val status: CheckInStatus,
    val wallet: CheckInWallet?,
    val messages: List<String>,
)

/** 一次 `check_in` 的结果：回执文案 + 签到后状态（没有钱包段与随机文案）。 */
data class CheckInResult(
    val message: String,
    val status: CheckInStatus?,
)
