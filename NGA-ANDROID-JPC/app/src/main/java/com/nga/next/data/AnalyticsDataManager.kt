package com.nga.next.data

import com.nga.next.database.IpTraceDao
import com.nga.next.database.ProfileReportDao
import com.nga.next.database.RevealResultDao

/**
 * A24 设置页「分析数据管理」的占用快照。
 *
 * **占用口径注意**：[ipTraceBytes] / [totalBytes] 来自各 DAO 的 `SUM(LENGTH(col))`——SQLite `LENGTH`
 * 对字符串按**字符**计数（UTF-8 下中文一字 3 字节，这里只数字符数），且不含行头、二级索引与数据库空闲空间；
 * 所以它只是「文案占用」的友好估算，用于展示条数与量级，**不等于数据库文件的实际磁盘占用**。
 * 总条数 / 总占用按同一字符数口径汇总三类分析数据：`ip_trace`（A23）、`reveal_result`（A20）、
 * `profile_report`（A21/A22）。
 */
data class AnalyticsDataStats(
    /** `ip_trace` 表轨迹条数。 */
    val ipTraceRows: Int,
    /** `ip_trace` 表文案占用（字符数口径，见类注释；非磁盘字节）。 */
    val ipTraceBytes: Long,
    /** 当前纳入管理的分析数据总条数（`ip_trace` + `reveal_result` + `profile_report`）。 */
    val totalRows: Int,
    /** 当前纳入管理的分析数据总占用（字符数口径，见类注释）。 */
    val totalBytes: Long,
) {
    /** 是否一条分析数据都没有（清空按钮 / 空态文案的判定依据）。 */
    val isEmpty: Boolean
        get() = totalRows <= 0
}

/**
 * 分析数据管理纯逻辑 + 仓库（A24）：占用统计 / 一键清空。
 *
 * 纳入范围：IP 属地轨迹（`ip_trace` 表，A23）、匿名识破结论（`reveal_result` 表，A20）、
 * 用户画像报告（`profile_report` 表，A21/A22）。
 *
 * 本类不直接读 MMKV：记录开关的门控在 [IpTraceRepository] 内做；开关只影响新记录是否落库，
 * 历史数据仍由本类的统计 / 清空覆盖。
 *
 * @param ipTraceDao IP 轨迹 DAO；测试可传内存假 DAO，不建 inMemory Room。
 * @param revealResultDao 匿名识破结论 DAO（可空：仅统计 `ip_trace` 的旧接线 / 单测可省略）。
 * @param profileReportDao 用户画像报告 DAO（可空同上）。
 */
class AnalyticsDataManager(
    private val ipTraceDao: IpTraceDao,
    private val revealResultDao: RevealResultDao? = null,
    private val profileReportDao: ProfileReportDao? = null,
) {

    /** 汇总当前纳入管理的分析数据占用。 */
    suspend fun stats(): AnalyticsDataStats {
        val rows = ipTraceDao.count()
        val bytes = ipTraceDao.bytes()
        val revealRows = revealResultDao?.count() ?: 0
        val revealBytes = revealResultDao?.bytes() ?: 0L
        val profileRows = profileReportDao?.count() ?: 0
        val profileBytes = profileReportDao?.bytes() ?: 0L
        return AnalyticsDataStats(
            ipTraceRows = rows,
            ipTraceBytes = bytes,
            totalRows = rows + revealRows + profileRows,
            totalBytes = bytes + revealBytes + profileBytes,
        )
    }

    /** 清空全部纳入管理的分析数据（`ip_trace` / `reveal_result` / `profile_report`）；不清登录账号、设置等用户数据。 */
    suspend fun clearAll() {
        ipTraceDao.clear()
        revealResultDao?.clear()
        profileReportDao?.clear()
    }

    companion object {
        /**
         * 字节数 → 人类可读（B / KB / MB / GB，1024 进制）。
         * 委托数据层既有格式 [formatBytes]，避免两处各写一套换算；口径见 [AnalyticsDataStats]。
         */
        fun formatBytes(bytes: Long): String = com.nga.next.data.formatBytes(bytes)
    }
}
