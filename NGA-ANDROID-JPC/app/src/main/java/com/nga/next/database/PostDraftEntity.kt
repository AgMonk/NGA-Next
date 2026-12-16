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
 * 发帖 / 回复 / 编辑草稿表：离开编辑页时存、进入页面回填标题 + 正文、发布成功后删除。
 *
 * 对应旧 App `database/entity/PostDraft.kt` + `PostDraftDao`；本表把旧的 `ZonedDateTime timestamp`
 * 换成本地时钟**毫秒**时间戳 `updated_at`，口径与 `topic_history` / `ip_trace` 一致。
 *
 * 主键 `uuid` 即 `${uid}_${argument}`（拼法见 `data/PostDraftRepository.draftUuid`），
 * 同一入口再次保存时覆盖更新，不追加新行。
 *
 * 表注册与版本迁移由 `NgaDatabase` 统一接线，本文件只交付实体与 DAO。
 */
@Entity(tableName = "post_draft")
data class PostDraftEntity(
    @PrimaryKey val uuid: String,
    val title: String,
    val content: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Dao
interface PostDraftDao {

    /** 按 uuid 取草稿；没有返回 null。 */
    @Query("SELECT * FROM post_draft WHERE uuid = :uuid LIMIT 1")
    suspend fun find(uuid: String): PostDraftEntity?

    /** 按 uuid 观察草稿（页面回填 / 编辑中实时刷新用）；没有发射 null。 */
    @Query("SELECT * FROM post_draft WHERE uuid = :uuid LIMIT 1")
    fun observe(uuid: String): Flow<PostDraftEntity?>

    /** 同 uuid 覆盖写入（REPLACE）。 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PostDraftEntity)

    @Query("DELETE FROM post_draft WHERE uuid = :uuid")
    suspend fun delete(uuid: String)

    @Query("SELECT COUNT(*) FROM post_draft")
    suspend fun count(): Int

    /** 草稿文案占用字节数（容量监控用）。 */
    @Query("SELECT COALESCE(SUM(LENGTH(title) + LENGTH(content)), 0) FROM post_draft")
    suspend fun bytes(): Long

    /** 容量裁剪：按 `updated_at` 保留最近 [keep] 条，其余删除。 */
    @Query("DELETE FROM post_draft WHERE rowid NOT IN (SELECT rowid FROM post_draft ORDER BY updated_at DESC LIMIT :keep)")
    suspend fun trim(keep: Int)

    @Query("DELETE FROM post_draft")
    suspend fun clear()
}
