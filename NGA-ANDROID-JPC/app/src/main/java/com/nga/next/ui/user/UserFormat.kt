package com.nga.next.ui.user

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 用户中心各页共用的时间格式化。
 *
 * 不引新库：统一走 `java.time`，时区取系统默认（与楼层卡、BUFF 明细口径一致）。
 */

private val TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private val DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd")
private val DATE_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
private val VERSION_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

/** unix 秒 → `yyyy-MM-dd HH:mm`；0 或缺失返回空串。 */
internal fun formatTime(epochSeconds: Long): String {
    if (epochSeconds <= 0) return ""
    return Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).format(TIME_FMT)
}

/** unix 秒 → `yyyy-MM-dd`；0 或缺失返回空串。 */
internal fun formatDate(epochSeconds: Long): String {
    if (epochSeconds <= 0) return ""
    return Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).format(DATE_FMT)
}

/**
 * unix 秒 → `yyyy-MM-dd HH:mm:ss`（精确到秒，用户中心「注册」行用）。
 *
 * `ucp` 的 `regdate` 是**秒级**时间戳（`00-conventions.md` §`__U[uid].regdate` 明确 unix 秒，
 * 实测 10 位），所以这里走 `ofEpochSecond`，不要喂 13 位毫秒。
 * 时区默认取系统时区；`zone` 可注入只为单测能断言跨时区换算。
 */
internal fun formatDateTime(epochSeconds: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    if (epochSeconds <= 0) return ""
    return Instant.ofEpochSecond(epochSeconds).atZone(zone).format(DATE_TIME_FMT)
}

/** 本地毫秒时间戳 → `yyyy-MM-dd HH:mm:ss`，底部「数据版本」用。 */
internal fun formatVersion(millis: Long): String {
    if (millis <= 0) return ""
    return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(VERSION_FMT)
}
