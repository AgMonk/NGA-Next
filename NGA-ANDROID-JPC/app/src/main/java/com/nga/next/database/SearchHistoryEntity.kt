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
 * 搜索历史（搜贴 / 搜版面 / 搜人 共用同一张表，靠 [type] 隔离）。
 *
 * - [type] 存 `TOPIC` / `FORUM` / `USER`（见 `SearchHistoryKind`）；
 * - 主键 `(type, keyword)`：同类同关键词只更新时间，不追加重复行；
 * - 每类保留条数由仓库层裁剪（默认 20 条），不在 SQL 里写死。
 */
@Entity(
    tableName = "search_history",
    primaryKeys = ["type", "keyword"],
    indices = [Index(value = ["type", "used_at"])],
)
data class SearchHistoryEntity(
    val type: String,
    val keyword: String,
    @ColumnInfo(name = "used_at") val usedAt: Long,
)

@Dao
interface SearchHistoryDao {

    /** 按最近使用时间倒序观察某一类历史。 */
    @Query("SELECT * FROM search_history WHERE type = :type ORDER BY used_at DESC LIMIT :limit")
    fun observe(type: String, limit: Int): Flow<List<SearchHistoryEntity>>

    @Query("SELECT * FROM search_history WHERE type = :type ORDER BY used_at DESC")
    suspend fun list(type: String): List<SearchHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SearchHistoryEntity)

    @Query("SELECT keyword FROM search_history WHERE type = :type ORDER BY used_at DESC LIMIT -1 OFFSET :keep")
    suspend fun overflowKeywords(type: String, keep: Int): List<String>

    @Query("DELETE FROM search_history WHERE type = :type AND keyword IN (:keywords)")
    suspend fun deleteKeywords(type: String, keywords: List<String>)

    @Query("DELETE FROM search_history WHERE type = :type AND keyword = :keyword")
    suspend fun delete(type: String, keyword: String)

    @Query("DELETE FROM search_history WHERE type = :type")
    suspend fun clear(type: String)

    @Query("DELETE FROM search_history")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM search_history WHERE type = :type")
    suspend fun count(type: String): Int
}