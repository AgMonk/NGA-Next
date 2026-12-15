package com.nga.next.database

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * 通用响应缓存（替代旧 App 的 22 个 ngaphp 下的 json，见 开发计划 §5.8）。
 * 一条 key 一条记录，payload 是序列化后的 JSON 字符串。
 * 列名统一 snake_case，与 §5.8 的建表 SQL 一字不差，便于回灌时对照。
 */
@Entity(
    tableName = "cache_entry",
    indices = [
        Index(value = ["scope", "uid"]),
        Index(value = ["expires_at"]),
    ],
)
data class CacheEntry(
    @PrimaryKey val key: String,
    val scope: String,
    val uid: Long = 0L,
    val payload: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "expires_at") val expiresAt: Long,
)

/**
 * 主题正文缓存。键必须带 view_mode，否则「只看楼主」和正常视图互相污染（D22）。
 */
@Entity(
    tableName = "topic_read_cache",
    primaryKeys = ["tid", "page", "view_mode", "anon_key", "uid"],
    indices = [Index(value = ["expires_at"])],
)
data class TopicReadCache(
    val tid: Long,
    val page: Int,
    @ColumnInfo(name = "view_mode") val viewMode: String,
    @ColumnInfo(name = "anon_key") val anonKey: String = "",
    val uid: Long = 0L,
    val flags: Int = 0,
    val payload: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "expires_at") val expiresAt: Long,
)

@Dao
interface CacheEntryDao {
    @Query("SELECT * FROM cache_entry WHERE `key` = :key AND uid = :uid LIMIT 1")
    suspend fun find(key: String, uid: Long = 0L): CacheEntry?

    @Query("SELECT COUNT(*) FROM cache_entry")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM cache_entry")
    suspend fun count(): Int

    @Query("SELECT COALESCE(SUM(LENGTH(payload)), 0) FROM cache_entry")
    suspend fun payloadBytes(): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: CacheEntry)

    @Query("DELETE FROM cache_entry WHERE `key` = :key AND uid = :uid")
    suspend fun invalidate(key: String, uid: Long = 0L)

    @Query("DELETE FROM cache_entry WHERE expires_at <= :now")
    suspend fun purgeExpired(now: Long = System.currentTimeMillis()): Int

    @Query("DELETE FROM cache_entry")
    suspend fun clearAll()
}

@Dao
interface TopicReadCacheDao {
    @Query("SELECT * FROM topic_read_cache WHERE tid = :tid AND page = :page AND view_mode = :viewMode AND anon_key = :anonKey AND uid = :uid LIMIT 1")
    suspend fun find(tid: Long, page: Int, viewMode: String, anonKey: String = "", uid: Long = 0L): TopicReadCache?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: TopicReadCache)

    @Query("DELETE FROM topic_read_cache WHERE tid = :tid AND page = :page AND view_mode = :viewMode AND anon_key = :anonKey AND uid = :uid")
    suspend fun delete(tid: Long, page: Int, viewMode: String, anonKey: String = "", uid: Long = 0L)

    /** 写操作后按主题整组失效（发帖/回复后「发完看不到自己帖子」）。 */
    @Query("DELETE FROM topic_read_cache WHERE tid = :tid")
    suspend fun deleteByTopic(tid: Long)

    @Query("SELECT COUNT(*) FROM topic_read_cache")
    suspend fun count(): Int

    @Query("SELECT COALESCE(SUM(LENGTH(payload)), 0) FROM topic_read_cache")
    suspend fun payloadBytes(): Long

    @Query("DELETE FROM topic_read_cache WHERE expires_at <= :now")
    suspend fun purgeExpired(now: Long = System.currentTimeMillis()): Int

    @Query("DELETE FROM topic_read_cache")
    suspend fun clearAll()
}

@Database(
    entities = [CacheEntry::class, TopicReadCache::class, AccountEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class NgaDatabase : RoomDatabase() {
    abstract fun cacheEntryDao(): CacheEntryDao
    abstract fun topicReadCacheDao(): TopicReadCacheDao
    abstract fun accountDao(): AccountDao

    companion object {
        private const val NAME = "nga-next.db"

        /**
         * v1 → v2：新增 `account` 表（多账号 Cookie 三元组）。
         * 手写迁移而不是 destructive：缓存丢了无所谓，但账号丢了要重新登录，体验代价更大。
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `account` (
                        `uid` INTEGER NOT NULL,
                        `uname` TEXT NOT NULL,
                        `uname_encoded` TEXT NOT NULL,
                        `cid` TEXT NOT NULL,
                        `is_active` INTEGER NOT NULL,
                        `added_at` INTEGER NOT NULL,
                        `last_verified_at` INTEGER NOT NULL,
                        PRIMARY KEY(`uid`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun create(context: Context): NgaDatabase =
            Room.databaseBuilder(context.applicationContext, NgaDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
