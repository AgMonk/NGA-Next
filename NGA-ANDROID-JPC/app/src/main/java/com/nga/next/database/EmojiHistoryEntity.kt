package com.nga.next.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/**
 * 表情使用历史本地表（对齐旧 App `EmojiHistory`）：记录官方 `[s:...]` 表情与第三方表情包
 * 两类条目的使用次数 / 最近使用时间，供发帖 / 回复 / 编辑面板最前的「最常使用 / 最近使用」分组。
 *
 * 主键口径：
 * - 官方表情 [kind] = `smile`：[code] 为表情码（`[s:ac:干杯]`）；
 * - 第三方表情 [kind] = `img`：[code] 为附件相对路径（`./mon_xxx`）。
 *
 * [insertSnippet] 是可直接插入正文的完整串；[renderUrl] 是网格渲染用地址（官方查表 URL，
 * 第三方存相对路径，渲染时再走 `NgaImageUrl.direct`）。表注册与版本迁移由 `NgaDatabase` 接线，
 * 本文件只交付实体与 DAO。
 */
@Entity(
    tableName = "emoji_history",
    indices = [
        Index(value = ["use_count"]),
        Index(value = ["last_used"]),
    ],
)
data class EmojiHistoryEntity(
    /** 主键：官方表情码 / 第三方附件相对路径。 */
    @PrimaryKey val code: String,
    /** `smile` = 官方表情；`img` = 第三方附件表情。 */
    val kind: String,
    /** 可直接插入正文的完整 BBCode 串。 */
    @ColumnInfo(name = "insert_snippet") val insertSnippet: String,
    /** 网格渲染用地址（官方查表 URL；第三方附件相对路径）。 */
    @ColumnInfo(name = "render_url") val renderUrl: String,
    /** 累计使用次数。 */
    @ColumnInfo(name = "use_count") val useCount: Int,
    /** 最近一次使用时间戳（`System.currentTimeMillis()`）。 */
    @ColumnInfo(name = "last_used") val lastUsed: Long,
)

@Dao
interface EmojiHistoryDao {

    @Query("SELECT * FROM emoji_history WHERE code = :code LIMIT 1")
    suspend fun find(code: String): EmojiHistoryEntity?

    /** 同主键覆盖写入（REPLACE）；计数 / 时间由仓库层算好后落库。 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: EmojiHistoryEntity)

    /** 最常使用：按次数倒序。 */
    @Query("SELECT * FROM emoji_history ORDER BY use_count DESC, last_used DESC LIMIT :limit")
    suspend fun listByCount(limit: Int): List<EmojiHistoryEntity>

    /** 最近使用：按时间倒序。 */
    @Query("SELECT * FROM emoji_history ORDER BY last_used DESC LIMIT :limit")
    suspend fun listByTimestamp(limit: Int): List<EmojiHistoryEntity>

    @Query("DELETE FROM emoji_history WHERE code = :code")
    suspend fun delete(code: String)

    @Query("DELETE FROM emoji_history")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM emoji_history")
    suspend fun count(): Int
}
