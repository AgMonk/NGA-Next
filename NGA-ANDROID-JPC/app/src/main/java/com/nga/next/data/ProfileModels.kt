package com.nga.next.data

/**
 * 用户画像分析的数据模型（A21 / A22 共用，口径照抄 web-vite `src/utils/profileStats.ts`）。
 *
 * 数据来源（`thread.php` 抓取，35 行/页主题、20 行/页回复）：
 * - 主题记录的 `time` = 主题 `postdate`；
 * - 回复记录的 `time` = `__P.postdate`（回复时刻），`fid` 为所属版面。
 *
 * 页面聚合、报告持久化与三种导出（BBCode / HTML / PNG）都以这里的模型为唯一事实源，
 * 不要在导出层另建一套口径。
 */

/** 一条该用户的发言记录。 */
data class ActivityRecord(
    val kind: ActivityKind,
    /** 主题 id（回复记录也带所属主题，便于跳转）。 */
    val tid: Long,
    /** 版面 id（负数：合集 = -stid，个人版面 = -uid）。 */
    val fid: Long,
    /** 主题标题。 */
    val subject: String,
    /** 该用户这次发言的时间（unix 秒）。 */
    val time: Long,
    /** 实际版面名（分析时解析并随记录落库；旧报告可能为空，显示时再按 fid 回填）。 */
    val forumName: String = "",
)

enum class ActivityKind { TOPIC, REPLY }

/** 版面聚合结果（聚合口径只按所属版面）。 */
data class ForumBucket(
    val fid: Long,
    val topics: Int,
    val replies: Int,
    val total: Int,
    /** 记录中保存的实际版面名；空串表示旧记录尚未回填。 */
    val name: String = "",
)

/** 某版面的主题明细（按时间倒序），用于「选版面 → 翻页看主题」。 */
data class ForumTopicGroup(
    val fid: Long,
    val count: Int,
    val topics: List<ActivityRecord>,
    /** 记录中保存的实际版面名；空串表示旧记录尚未回填。 */
    val name: String = "",
)

/** 图表 / 表格里的一行分布。 */
data class DistributionRow(
    val fid: Long,
    /**
     * 合集 id：仅当 `fid = -stid` 且该 stid 能解析出合集名时由视图补上。
     * 有值时导出 / 跳转走合集（`stid=` / `[stid=]`），否则走版面（含负 fid 的个人版面）。
     */
    val stid: Long? = null,
    /** 版面名（由视图用 forumNames 解析后填入）。 */
    val name: String,
    val value: Int,
    /** 占比（0-1）。 */
    val ratio: Double,
    /** 该版面的主题数（合计维度时用于表格分列展示）。 */
    val topics: Int,
    /** 该版面的回复数（同上）。 */
    val replies: Int,
)

/** 结果集的时间跨度（unix 秒）。 */
data class TimeSpan(val first: Long, val last: Long)

/** 分布维度的三种口径（主题 / 回复 / 合计）。 */
enum class DistributionMode(val label: String) {
    TOPIC("主题"),
    REPLY("回复"),
    ALL("合计"),
}

/**
 * 一份完整画像报告（A21 产出，A22 导出消费）。
 *
 * @param records 已按 tid / 回复 pid 去重后的全部发言记录
 * @param truncated 是否触达安全页数上限（报告需标注「结果可能不完整」）
 */
data class ProfileReportData(
    val uid: Long,
    val uname: String,
    val rangeStart: Long,
    val rangeEnd: Long,
    val records: List<ActivityRecord> = emptyList(),
    val truncated: Boolean = false,
    /** 报告创建 / 完成时间（毫秒时间戳）。 */
    val createdAt: Long = 0L,
    val finishedAt: Long = 0L,
) {
    val topicCount: Int get() = records.count { it.kind == ActivityKind.TOPIC }
    val replyCount: Int get() = records.count { it.kind == ActivityKind.REPLY }
    val totalCount: Int get() = records.size

    /** 参与聚合的版面数（按出现过的 fid 去重）。 */
    val forumCount: Int get() = records.map { it.fid }.distinct().size

    /** 结果集实际时间跨度；无记录时为 null。 */
    val timeSpan: TimeSpan? get() = ProfileStats.timeSpanOf(records)
}