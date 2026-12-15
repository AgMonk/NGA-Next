package com.nga.next.ui.forum

import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * 主题列表行「发布时间｜最后回复时间」共用的短格式（2026-12-15 验收口径）。
 *
 * 五档，按时间由近到远：
 * 1. 1 小时内：`x分钟前`（不足 1 分钟也记 1 分钟，避免出现「0分钟前」）；
 * 2. 当天：`HH:mm`；
 * 3. 昨天 / 前天：`昨天HH:mm` / `前天HH:mm`；
 * 4. 今年内：`MM-dd`；
 * 5. 更早：`yyyy-MM-dd`。
 *
 * 「超过一个月」另由 [isStaleTopicTime] 判定，行内把该时间加上高亮底色（旧主题在列表里靠后，
 * 底色让「多久以前的帖子」一眼可辨；与 web-vite `isStaleDate` 的 30 天口径一致）。
 *
 * 纯 JVM 实现（不依赖 Android），单测见 `TopicTimeTextTest`。
 */

private val HH_MM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val MM_DD: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")
private val YYYY_MM_DD: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

/** 「久远」阈值：30 天（秒）。 */
const val STALE_SECONDS: Long = 30L * 24 * 60 * 60

/**
 * unix 秒 → 列表短格式文本。[now] 可注入，便于单测与「同一帧内两个时间用同一个 now」。
 * `<= 0` 或缺失返回空串（调用方按空文案渲染，不占位造数据）。
 */
fun topicTimeLabel(epochSeconds: Long, now: ZonedDateTime = ZonedDateTime.now()): String {
    if (epochSeconds <= 0L) return ""
    val time = Instant.ofEpochSecond(epochSeconds).atZone(now.zone)
    val minutes = ChronoUnit.MINUTES.between(time, now)
    // 1 小时内（含未来时间戳的兜底）：分钟数下限 1
    if (minutes < 60L) return "${minutes.coerceAtLeast(1)}分钟前"
    val day = time.toLocalDate()
    val today = now.toLocalDate()
    return when {
        day == today -> time.format(HH_MM)
        day == today.minusDays(1) -> "昨天" + time.format(HH_MM)
        day == today.minusDays(2) -> "前天" + time.format(HH_MM)
        day.year == today.year -> time.format(MM_DD)
        else -> time.format(YYYY_MM_DD)
    }
}

/** 是否「超过一个月」（>= 30 天）：行内给该时间加高亮底色。 */
fun isStaleTopicTime(epochSeconds: Long, now: ZonedDateTime = ZonedDateTime.now()): Boolean {
    if (epochSeconds <= 0L) return false
    return now.toEpochSecond() - epochSeconds >= STALE_SECONDS
}