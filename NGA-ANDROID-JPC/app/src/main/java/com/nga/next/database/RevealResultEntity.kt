package com.nga.next.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * A20 匿名识破结果本地表（开发计划 §20.1 / §8.2 E4）。
 *
 * 判定口径（web-vite `api/anonymousReveal.ts`）：对同一主题分别取「只看作者」
 * (`authorid=<uid>`) 与「只看匿名」(`pid=<pid>&opt=512`) 视图，抓完各自所有页后比较：
 * 1. 两侧 `__ROWS` 相等（筛选视图总行数，不是全帖楼层数）；
 * 2. 两侧可见楼层号集合无交集（`lou` 是全帖绝对槽位，筛选视图不重排）；
 * 3. 并集数量 ≥ `__ROWS × 90%`。
 * 同时满足即判定该实名用户与匿名楼为同一人。
 *
 * 本表只存本机推断结论，不等同服务端实名信息；无服务端历史查询接口（与 `report_history` 同口径）。
 * 时间统一 epoch 毫秒 Long（项目无 TypeConverter）。
 *
 * 表注册、版本迁移由 `NgaDatabase` 统一接线，本文件只交付实体、DAO 与建表 SQL 常量。
 */
@Entity(
    tableName = "reveal_result",
    indices = [
        // 唯一键 `(tid, anon_key, target_uid)`：同一主题同一匿名身份对同一用户重跑覆盖旧行。
        Index(
            name = "index_reveal_result_unique",
            value = ["tid", "anon_key", "target_uid"],
            unique = true,
        ),
        // 按主题回看历史报告（设置入口 / 正文页弹窗历史列表）。
        Index(name = "index_reveal_result_tid", value = ["tid"]),
    ],
)
data class RevealResultEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    /** 主题 tid。 */
    val tid: Long,
    /** 匿名身份键：匿名楼 pid（`opt=512` 视图锚点）；取不到 pid 时兜底 `#anony_<hex>`。 */
    @ColumnInfo(name = "anon_key") val anonKey: String,
    /** 被比对的实名用户 uid；扫描候选各自成行。 */
    @ColumnInfo(name = "target_uid") val targetUid: Long,
    /** 实名用户展示名（`__U.username`，缺失回空串）。 */
    @ColumnInfo(name = "target_name") val targetName: String,
    /** 匿名展示名（`anonymousNameOf` 换算后的中文匿名名，缺失回空串）。 */
    @ColumnInfo(name = "anon_name") val anonName: String,
    /** 匿名楼楼层号 `lou`（主楼 0；取不到为 0）。 */
    @ColumnInfo(name = "anon_lou") val anonLou: Int,
    /**
     * 任务状态：`running` / `done` / `aborted` / `failed`（[RevealStatus] 名字符串）。
     * `aborted` / `failed` 保留 [cursorPage] 与两侧 lou 集合，供冷启动续跑。
     */
    val status: String,
    /**
     * 当前阶段：`author`（只看作者视图）/ `anon`（只看匿名视图）/ `compare`（比对收尾）。
     * 续跑从该阶段 + [cursorPage] 接着抓。
     */
    val phase: String,
    /** 当前阶段已抓到的最后一页（1 起；0 = 尚未开始）。 */
    @ColumnInfo(name = "cursor_page") val cursorPage: Int,
    /** 服务端给出的总页数（多页视图来自 `__PAGE[1]`；单页主题为 1）。 */
    @ColumnInfo(name = "total_pages") val totalPages: Int,
    /** 作者视图还原后的 `__ROWS`（筛选后总数）。 */
    @ColumnInfo(name = "author_rows") val authorRows: Int,
    /** 匿名视图还原后的 `__ROWS`（筛选后总数）。 */
    @ColumnInfo(name = "anon_rows") val anonRows: Int,
    /** 作者视图可见楼层号集合（逗号串，升序去重；供续跑 / 比对展示）。 */
    @ColumnInfo(name = "author_lous") val authorLous: String,
    /** 匿名视图可见楼层号集合（逗号串，升序去重）。 */
    @ColumnInfo(name = "anon_lous") val anonLous: String,
    /** 并集覆盖率（0~1；未判定为 0）。 */
    @ColumnInfo(name = "match_score") val matchScore: Double,
    /** 命中交集楼层号（逗号串；判定成立时为空）。 */
    @ColumnInfo(name = "matched_lous") val matchedLous: String,
    /** 记录创建时间（epoch 毫秒）；列表按其倒序。 */
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** 最近一次更新时间（epoch 毫秒）；保存记录时刷新。 */
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

/** 任务状态枚举（落库存名字符串，与 web-vite / §20.1 表口径一致）。 */
enum class RevealStatus(val value: String) {
    RUNNING("running"),
    DONE("done"),
    ABORTED("aborted"),
    FAILED("failed"),
    ;

    companion object {
        fun fromValue(value: String): RevealStatus = entries.firstOrNull { it.value == value } ?: RUNNING
    }
}

/** 扫描阶段枚举（落库存名字符串）。 */
enum class RevealPhase(val value: String) {
    AUTHOR("author"),
    ANON("anon"),
    COMPARE("compare"),
    ;

    companion object {
        fun fromValue(value: String): RevealPhase = entries.firstOrNull { it.value == value } ?: ANON
    }
}

@Dao
interface RevealResultDao {

    /** 唯一键查询：`(tid, anon_key, target_uid)`。 */
    @Query(
        "SELECT * FROM reveal_result " +
            "WHERE tid = :tid AND anon_key = :anonKey AND target_uid = :targetUid LIMIT 1",
    )
    suspend fun find(tid: Long, anonKey: String, targetUid: Long): RevealResultEntity?

    /** 按主键查询。 */
    @Query("SELECT * FROM reveal_result WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): RevealResultEntity?

    /** 按主题列出历史报告，按创建时间倒序。 */
    @Query("SELECT * FROM reveal_result WHERE tid = :tid ORDER BY created_at DESC")
    suspend fun listByTid(tid: Long): List<RevealResultEntity>

    /** 观察全部历史报告，按创建时间倒序（设置入口用）。 */
    @Query("SELECT * FROM reveal_result ORDER BY created_at DESC")
    fun observeAll(): Flow<List<RevealResultEntity>>

    /** 全部历史报告，按创建时间倒序。 */
    @Query("SELECT * FROM reveal_result ORDER BY created_at DESC")
    suspend fun listAll(): List<RevealResultEntity>

    /** 未完成记录（`running` / `aborted` / `failed`），供续跑入口。 */
    @Query(
        "SELECT * FROM reveal_result WHERE status IN (:running, :aborted, :failed) " +
            "ORDER BY updated_at DESC",
    )
    suspend fun listUnfinished(
        running: String = RevealStatus.RUNNING.value,
        aborted: String = RevealStatus.ABORTED.value,
        failed: String = RevealStatus.FAILED.value,
    ): List<RevealResultEntity>

    /** 唯一键 upsert：冲突时整行替换。 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RevealResultEntity)

    /** 按主键删除。 */
    @Query("DELETE FROM reveal_result WHERE id = :id")
    suspend fun delete(id: Long)

    /** 按唯一键删除。 */
    @Query(
        "DELETE FROM reveal_result WHERE tid = :tid AND anon_key = :anonKey AND target_uid = :targetUid",
    )
    suspend fun deleteByUniqueKey(tid: Long, anonKey: String, targetUid: Long)

    /** 计数（占用统计 / 排查用）。 */
    @Query("SELECT COUNT(*) FROM reveal_result")
    suspend fun count(): Int

    /** 文案占用（字符数口径；与 `ip_trace.bytes()` 同口径，供 A24 分析数据管理统计）。 */
    @Query(
        "SELECT COALESCE(SUM(LENGTH(target_name) + LENGTH(anon_name) + LENGTH(author_lous) + " +
            "LENGTH(anon_lous) + LENGTH(matched_lous)), 0) FROM reveal_result",
    )
    suspend fun bytes(): Long

    /** 清空全部识破结论（A24 设置页「清空分析数据」）。 */
    @Query("DELETE FROM reveal_result")
    suspend fun clear()
}

/**
 * 与 Room 将生成 schema **严格一致**的建表 / 索引 SQL，供 Organizer 写 `NgaDatabase` v8 → v9 迁移。
 *
 * 可空性对齐 Kotlin 类型：本实体全部字段 `NOT NULL`；主键 `id` 为
 * `INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL`。索引名与实体 `Index(name=...)` 一致。
 *
 * ⚠️ 若后续给实体加列 / 加索引，必须同步改这里，否则手写迁移与 Room 重建 schema 不一致。
 */
val REVEAL_RESULT_CREATE_SQL: List<String> = listOf(
    """
    CREATE TABLE IF NOT EXISTS `reveal_result` (
        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        `tid` INTEGER NOT NULL,
        `anon_key` TEXT NOT NULL,
        `target_uid` INTEGER NOT NULL,
        `target_name` TEXT NOT NULL,
        `anon_name` TEXT NOT NULL,
        `anon_lou` INTEGER NOT NULL,
        `status` TEXT NOT NULL,
        `phase` TEXT NOT NULL,
        `cursor_page` INTEGER NOT NULL,
        `total_pages` INTEGER NOT NULL,
        `author_rows` INTEGER NOT NULL,
        `anon_rows` INTEGER NOT NULL,
        `author_lous` TEXT NOT NULL,
        `anon_lous` TEXT NOT NULL,
        `match_score` REAL NOT NULL,
        `matched_lous` TEXT NOT NULL,
        `created_at` INTEGER NOT NULL,
        `updated_at` INTEGER NOT NULL
    )
    """.trimIndent(),
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_reveal_result_unique` ON `reveal_result` (`tid`, `anon_key`, `target_uid`)",
    "CREATE INDEX IF NOT EXISTS `index_reveal_result_tid` ON `reveal_result` (`tid`)",
)
