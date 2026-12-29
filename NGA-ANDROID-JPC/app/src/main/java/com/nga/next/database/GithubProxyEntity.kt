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
 * 更新页 GitHub 代理地址配置（本地表 `github_proxy`）。
 *
 * - [prefix] 唯一：形如 `https://v4.gh-proxy.org/`，必须以 `/` 结尾，拼接时直接前缀 + GitHub 完整地址；
 * - [latencyMs] 最近一次测速结果：可达时为成功次数平均毫秒数，不可达为 null；
 * - [testedAt] 最近一次测速完成时刻（epoch 毫秒）：null = 从未测速；自动测速按每个地址各自
 *   的 [testedAt] 做 1 小时间隔判断，互不影响。
 */
@Entity(
    tableName = "github_proxy",
    indices = [Index(value = ["prefix"], unique = true)],
)
data class GithubProxyEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val label: String,
    val prefix: String,
    @ColumnInfo(name = "latency_ms") val latencyMs: Long? = null,
    @ColumnInfo(name = "tested_at") val testedAt: Long? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Dao
interface GithubProxyDao {

    @Query("SELECT * FROM github_proxy ORDER BY id ASC")
    fun observeAll(): Flow<List<GithubProxyEntity>>

    @Query("SELECT * FROM github_proxy ORDER BY id ASC")
    suspend fun listAll(): List<GithubProxyEntity>

    @Query("SELECT * FROM github_proxy WHERE prefix = :prefix LIMIT 1")
    suspend fun findByPrefix(prefix: String): GithubProxyEntity?

    @Query("SELECT * FROM github_proxy WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): GithubProxyEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: GithubProxyEntity): Long

    @Query("DELETE FROM github_proxy WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE github_proxy SET latency_ms = :latencyMs, tested_at = :testedAt WHERE id = :id")
    suspend fun updateTestResult(id: Long, latencyMs: Long?, testedAt: Long)
}