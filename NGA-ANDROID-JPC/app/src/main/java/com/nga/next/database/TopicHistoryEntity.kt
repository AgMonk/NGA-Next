package com.nga.next.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 主题浏览历史（功能追踪表 B1.5 / A11）：记住用户最近读过的主题，以及上次停在的页码 / 楼层。
 *
 * 与 `topic_read_cache` 语义不同，不要混用：
 * - `topic_read_cache` 是按 `tid+page+视图+账号` 缓存楼层 JSON 的 TTL 缓存，会被失效删除；
 * - 本表是跨会话保留的浏览轨迹，只按容量裁剪（仓库层保留最新 100 条）。
 *
 * 主键即 `tid`：同一主题再次阅读时覆盖更新，不追加新行。
 */
@Entity(tableName = "topic_history")
data class TopicHistoryEntity(
    @PrimaryKey val tid: Long,
    val fid: Long,
    val title: String,
    @ColumnInfo(name = "forum_name") val forumName: String?,
    @ColumnInfo(name = "last_page") val lastPage: Int,
    /** 楼层号 `lou`；`0` = 没定位到具体楼层（只记到页码）。 */
    @ColumnInfo(name = "last_floor") val lastFloor: Int,
    @ColumnInfo(name = "reply_count") val replyCount: Int,
    @ColumnInfo(name = "last_read_at") val lastReadAt: Long,
    /**
     * 主题作者 uid（`__T.authorid`）；匿名主题为 0。
     *
     * v14 新增：历史页要复用主题列表行（`TopicRow`），行内要显示作者 / 最后回复者，
     * 所以把 `__T` 里的这几项一并落库。旧记录迁移后为 0 / 空串，页面按「未知」渲染，
     * 重新打开该主题即被补齐。
     */
    @ColumnInfo(name = "author_uid", defaultValue = "0") val authorUid: Long = 0,
    /** 主题作者用户名（`__T.author`）；空串 = 未知（旧记录或回包缺 `__T`）。 */
    @ColumnInfo(name = "author_name", defaultValue = "") val authorName: String = "",
    /** 最后回复者用户名（`__T.lastposter`）；未记录 = 空串。 */
    @ColumnInfo(name = "last_poster", defaultValue = "") val lastPoster: String = "",
    /** 主题发帖时间（秒，`__T.postdate`）；`0` = 未记录（旧记录）。 */
    @ColumnInfo(name = "post_date", defaultValue = "0") val postDate: Long = 0,
)

@Dao
interface TopicHistoryDao {

    /** 按最近阅读时间倒序；条数上限由仓库层裁剪，不在 SQL 里写死。 */
    @Query("SELECT * FROM topic_history ORDER BY last_read_at DESC")
    fun observe(): Flow<List<TopicHistoryEntity>>

    @Query("SELECT * FROM topic_history WHERE tid = :tid LIMIT 1")
    suspend fun find(tid: Long): TopicHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TopicHistoryEntity)

    @Query("DELETE FROM topic_history WHERE tid = :tid")
    suspend fun delete(tid: Long)

    @Query("DELETE FROM topic_history")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM topic_history")
    suspend fun count(): Int

    /** 最旧的若干条（按 `last_read_at` 升序），供容量裁剪用。 */
    @Query("SELECT tid FROM topic_history ORDER BY last_read_at ASC LIMIT :limit")
    suspend fun oldestIds(limit: Int): List<Long>
}
