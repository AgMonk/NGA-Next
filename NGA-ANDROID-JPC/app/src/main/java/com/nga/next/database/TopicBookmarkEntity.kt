package com.nga.next.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 楼层书签本地表（分包 B）：用户在主题正文页收藏的具体楼层，跨会话保留。
 *
 * 复合主键 `(tid, pid)`：同一主题的同一楼层再次收藏时覆盖更新（刷新 `created_at`），
 * 不追加新行。与 `topic_history`（按 `tid` 记浏览轨迹）语义不同，不要混用：
 * - `topic_history` 一条主题一行，记上次读到的页码 / 楼层；
 * - 本表一个被收藏的楼层一行，同一主题可收藏多楼。
 *
 * 表注册与版本迁移由 `NgaDatabase` 统一接线，本文件只交付实体与 DAO。
 */
@Entity(
    tableName = "topic_bookmark",
    primaryKeys = ["tid", "pid"],
    indices = [Index(value = ["tid"])],
)
data class TopicBookmarkEntity(
    val tid: Long,
    val pid: Long,
    /** 楼层号 `lou`；`0` = 楼主。 */
    val lou: Int,
    /** 所在页码（1 起）。 */
    val page: Int,
    /** 主题标题快照。 */
    val title: String,
    /** 楼层摘要快照（仓库层只做去空白，BBCode 渲染 / 截断交给 UI）。 */
    val summary: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Dao
interface TopicBookmarkDao {

    /** 按收藏时间倒序；条数上限由仓库层裁剪，不在 SQL 里写死。 */
    @Query("SELECT * FROM topic_bookmark ORDER BY created_at DESC")
    fun observe(): Flow<List<TopicBookmarkEntity>>

    /** 取某主题收藏的楼层，按收藏时间倒序。 */
    @Query("SELECT * FROM topic_bookmark WHERE tid = :tid ORDER BY created_at DESC")
    fun listByTopic(tid: Long): Flow<List<TopicBookmarkEntity>>

    @Query("SELECT * FROM topic_bookmark WHERE tid = :tid AND pid = :pid LIMIT 1")
    suspend fun find(tid: Long, pid: Long): TopicBookmarkEntity?

    /** 同 `(tid, pid)` 覆盖写入（REPLACE）。 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TopicBookmarkEntity)

    @Query("DELETE FROM topic_bookmark WHERE tid = :tid AND pid = :pid")
    suspend fun delete(tid: Long, pid: Long)

    @Query("DELETE FROM topic_bookmark")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM topic_bookmark")
    suspend fun count(): Int

    /** 最旧的若干条（按 `created_at` 升序），供容量裁剪用。 */
    @Query("SELECT * FROM topic_bookmark ORDER BY created_at ASC LIMIT :limit")
    suspend fun oldest(limit: Int): List<TopicBookmarkEntity>
}
