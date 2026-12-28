package com.nga.next.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 画像分析聚合与格式化纯函数（A21 / A22 共用）。
 *
 * 逐条对应 web-vite `src/utils/profileStats.ts`：聚合口径只按所属版面；
 * 主题明细只收主题、回复不参与；排序保持与 TS 一致（稳定规则）。
 */
object ProfileStats {

    /** 按版面聚合并排序（合计数倒序；同数则主题数倒序，再按 fid 升序稳定）。 */
    fun buildForumBuckets(records: List<ActivityRecord>): List<ForumBucket> {
        val map = LinkedHashMap<Long, Triple<Int, Int, Int>>()
        val names = HashMap<Long, String>()
        for (r in records) {
            val cur = map[r.fid] ?: Triple(0, 0, 0)
            val topics = cur.first + if (r.kind == ActivityKind.TOPIC) 1 else 0
            val replies = cur.second + if (r.kind == ActivityKind.REPLY) 1 else 0
            map[r.fid] = Triple(topics, replies, cur.third + 1)
            if (r.forumName.isNotBlank() && names[r.fid].isNullOrBlank()) names[r.fid] = r.forumName
        }
        return map.map { (fid, v) -> ForumBucket(fid, v.first, v.second, v.third, names[fid].orEmpty()) }
            .sortedWith(compareByDescending<ForumBucket> { it.total }
                .thenByDescending { it.topics }
                .thenBy { it.fid })
    }

    /**
     * 按所属版面把**主题**分组（回复不参与主题明细）。
     * 分组按主题数倒序、组内按发言时间倒序，供「主题明细」按版面筛选后分页展示。
     */
    fun buildForumTopicGroups(records: List<ActivityRecord>): List<ForumTopicGroup> {
        val map = LinkedHashMap<Long, MutableList<ActivityRecord>>()
        val names = HashMap<Long, String>()
        for (r in records) {
            if (r.kind != ActivityKind.TOPIC) continue
            map.getOrPut(r.fid) { mutableListOf() }.add(r)
            if (r.forumName.isNotBlank() && names[r.fid].isNullOrBlank()) names[r.fid] = r.forumName
        }
        return map.map { (fid, list) ->
            val sorted = list.sortedWith(compareByDescending<ActivityRecord> { it.time }.thenBy { it.tid })
            ForumTopicGroup(fid = fid, count = sorted.size, topics = sorted, name = names[fid].orEmpty())
        }.sortedWith(compareByDescending<ForumTopicGroup> { it.count }.thenBy { it.fid })
    }

    /** 由版面聚合取某一维度的分布（`TOPIC` / `REPLY` / `ALL`）。 */
    fun distributionOf(
        buckets: List<ForumBucket>,
        mode: DistributionMode,
        nameOf: (Long) -> String,
    ): List<DistributionRow> {
        fun pick(b: ForumBucket): Int = when (mode) {
            DistributionMode.TOPIC -> b.topics
            DistributionMode.REPLY -> b.replies
            DistributionMode.ALL -> b.total
        }
        val rows = buckets
            .map { b -> DistributionRow(fid = b.fid, name = b.name.ifBlank { nameOf(b.fid) }, value = pick(b), ratio = 0.0, topics = b.topics, replies = b.replies) }
            .filter { it.value > 0 }
            .sortedWith(compareByDescending<DistributionRow> { it.value }.thenBy { it.fid })
        val total = rows.sumOf { it.value }
        return rows.map { r -> r.copy(ratio = if (total > 0) r.value.toDouble() / total else 0.0) }
    }

    /**
     * 图表用：取前 `n` 项，其余合并为「其他（N 个版面）」（避免长尾把条形压得看不见）。
     * 表格仍展示完整分布。
     */
    fun topWithOther(rows: List<DistributionRow>, n: Int): List<DistributionRow> {
        if (n < 0 || rows.size <= n) return rows
        val head = rows.take(n)
        val rest = rows.drop(n)
        if (rest.isEmpty()) return rows
        val other = DistributionRow(
            fid = 0L,
            stid = null,
            name = "其他（${rest.size} 个版面）",
            value = rest.sumOf { it.value },
            ratio = rest.sumOf { it.ratio },
            topics = rest.sumOf { it.topics },
            replies = rest.sumOf { it.replies },
        )
        return head + other
    }

    /** 结果集的时间跨度（unix 秒）；无记录时返回 null。 */
    fun timeSpanOf(records: List<ActivityRecord>): TimeSpan? {
        if (records.isEmpty()) return null
        var first = Long.MAX_VALUE
        var last = 0L
        for (r in records) {
            if (r.time < first) first = r.time
            if (r.time > last) last = r.time
        }
        return if (first != Long.MAX_VALUE) TimeSpan(first, last) else null
    }

    /** unix 秒 → `yy-MM-DD HH:mm`（指定时区，默认系统时区；年份只保留后两位）。 */
    fun fmtTime(sec: Long?, zone: ZoneId = ZoneId.systemDefault()): String {
        if (sec == null || sec <= 0L) return "—"
        return Instant.ofEpochSecond(sec).atZone(zone).format(DateTimeFormatter.ofPattern("yy-MM-dd HH:mm"))
    }

    /** 毫秒时间戳 → `yy-MM-DD HH:mm:ss`（指定时区，默认系统时区；年份只保留后两位）。 */
    fun fmtMs(ms: Long?, zone: ZoneId = ZoneId.systemDefault()): String {
        if (ms == null || ms <= 0L) return "—"
        return Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ofPattern("yy-MM-dd HH:mm:ss"))
    }

    /** 毫秒时间戳 → `HH:mm:ss`（指定时区，默认系统时区）。 */
    fun fmtClock(ms: Long?, zone: ZoneId = ZoneId.systemDefault()): String {
        if (ms == null || ms <= 0L) return "—"
        return Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm:ss"))
    }

    /** 毫秒 → 「x 秒 / x 分 y 秒 / x 小时 y 分」。 */
    fun fmtDuration(ms: Long?): String {
        if (ms == null || ms < 0L) return "—"
        val total = Math.round(ms / 1000.0)
        if (total < 60) return "$total 秒"
        val min = total / 60
        if (min < 60) return "$min 分 ${total % 60} 秒"
        return "${min / 60} 小时 ${min % 60} 分"
    }

    /** 日期（`YYYY-MM-DD`）→ 当天 00:00:00 的 unix 秒。 */
    fun dayStartSec(date: String, zone: ZoneId = ZoneId.systemDefault()): Long {
        val parts = date.split('-')
        val y = parts.getOrNull(0)?.toIntOrNull() ?: 1970
        val m = parts.getOrNull(1)?.toIntOrNull() ?: 1
        val d = parts.getOrNull(2)?.toIntOrNull() ?: 1
        return LocalDate.of(y, m, d).atStartOfDay(zone).toEpochSecond()
    }

    /** 日期（`YYYY-MM-DD`）→ 当天 23:59:59 的 unix 秒。 */
    fun dayEndSec(date: String, zone: ZoneId = ZoneId.systemDefault()): Long = dayStartSec(date, zone) + 86399
}