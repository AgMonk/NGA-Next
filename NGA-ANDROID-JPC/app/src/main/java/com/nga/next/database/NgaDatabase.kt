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

    @Query("SELECT COUNT(*) FROM cache_entry WHERE scope = :scope")
    suspend fun countByScope(scope: String): Int

    @Query("SELECT COALESCE(SUM(LENGTH(payload)), 0) FROM cache_entry WHERE scope = :scope")
    suspend fun payloadBytesByScope(scope: String): Long

    @Query("DELETE FROM cache_entry WHERE scope = :scope")
    suspend fun clearScope(scope: String)

    /** 清空指定 scope 以外的全部通用缓存（设置页逐项清空「通用缓存」，保留 `user` 分区）。 */
    @Query("DELETE FROM cache_entry WHERE scope != :scope")
    suspend fun clearExceptScope(scope: String)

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
    entities = [
        CacheEntry::class,
        TopicReadCache::class,
        AccountEntity::class,
        TopicHistoryEntity::class,
        IpTraceEntity::class,
        PostDraftEntity::class,
        TopicBookmarkEntity::class,
        EmojiHistoryEntity::class,
        // 第 35 批：A09 / B1.6 回复历史（5 表） + A10 / B1.7 举报历史（1 表）
        ReplyHistoryEntity::class,
        ReplyHistoryTaskEntity::class,
        ReplyHistoryTaskLogEntity::class,
        ReplyHistoryObservationEntity::class,
        ReportHistoryEntity::class,
        // 第 37 批：A20 匿名识破结论（reveal_result） + A21 画像报告（profile_report）
        RevealResultEntity::class,
        ProfileReportEntity::class,
        // 第 38 批：搜索历史（搜贴 / 搜版面 / 搜人 共用一张表）
        SearchHistoryEntity::class,
        // 更新页 GitHub 代理地址配置（独立表 github_proxy）
        GithubProxyEntity::class,
    ],
    version = 14,
    exportSchema = true,
)
abstract class NgaDatabase : RoomDatabase() {
    abstract fun cacheEntryDao(): CacheEntryDao
    abstract fun topicReadCacheDao(): TopicReadCacheDao
    abstract fun accountDao(): AccountDao
    abstract fun topicHistoryDao(): TopicHistoryDao
    abstract fun ipTraceDao(): IpTraceDao
    abstract fun postDraftDao(): PostDraftDao
    abstract fun bookmarkDao(): TopicBookmarkDao
    abstract fun emojiHistoryDao(): EmojiHistoryDao
    abstract fun replyHistoryDao(): ReplyHistoryDao
    abstract fun reportHistoryDao(): ReportHistoryDao
    abstract fun revealResultDao(): RevealResultDao
    abstract fun profileReportDao(): ProfileReportDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun githubProxyDao(): GithubProxyDao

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

        /**
         * v2 → v3：新增 `topic_history` 表（主题浏览历史，B1.5 / A11）。
         * 只建新表，不动既有 `cache_entry` / `topic_read_cache` / `account` 三张表。
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `topic_history` (
                        `tid` INTEGER NOT NULL,
                        `fid` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `forum_name` TEXT,
                        `last_page` INTEGER NOT NULL,
                        `last_floor` INTEGER NOT NULL,
                        `reply_count` INTEGER NOT NULL,
                        `last_read_at` INTEGER NOT NULL,
                        PRIMARY KEY(`tid`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * v3 → v4：新增 `ip_trace` 表（IP 属地轨迹，7.7 / A23）。
         *
         * 从 v4 起 IP 属地的**唯一事实源是这张表**：同一 uid 3 小时内命中即不发请求，
         * 过期再查（见 `IpTraceRepository.TTL_MILLIS`）。复合主键 `(uid, fetched_at)`
         * 让同一用户可以留多条历史（用户中心 IP 轨迹页按时间倒序展示）。
         * 只建新表，不动既有四张表；`fallbackToDestructiveMigration` 仍在，但正常升级走这条手写迁移。
         */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ip_trace` (
                        `uid` INTEGER NOT NULL,
                        `location` TEXT NOT NULL,
                        `fetched_at` INTEGER NOT NULL,
                        PRIMARY KEY(`uid`, `fetched_at`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ip_trace_fetched_at` ON `ip_trace` (`fetched_at`)")
            }
        }

        /**
         * v4 → v5：新增 `post_draft` 表（发帖 / 回复 / 编辑草稿，对齐旧 App `PostDraft`）。
         *
         * uuid = `${uid}_${argument}`（`new:<fid>` / `reply:<kind>:<tid>:<pid>` / `edit:<tid>:<pid>`），
         * 不限制保存条数；超过一周的草稿读取时视为未命中并删除。
         * 只建新表，不动既有五张表。
         */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `post_draft` (
                        `uuid` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`uuid`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * v5 → v6：新增 `topic_bookmark` 表（楼层书签，分包 B / A02 / B4.2）。
         *
         * 复合主键 `(tid, pid)`：同一主题的同一楼层再次收藏覆盖更新；一个主题可收藏多楼。
         * 只建新表，不动既有六张表；`fallbackToDestructiveMigration` 仍在，正常升级走这条手写迁移。
         */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `topic_bookmark` (
                        `tid` INTEGER NOT NULL,
                        `pid` INTEGER NOT NULL,
                        `lou` INTEGER NOT NULL,
                        `page` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        PRIMARY KEY(`tid`, `pid`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_topic_bookmark_tid` ON `topic_bookmark` (`tid`)")
            }
        }

        /**
         * v6 → v7：新增 `emoji_history` 表（表情使用历史，对齐旧 App `EmojiHistory`）。
         *
         * 官方表情 / 第三方表情两类条目按 `code` 主键累计次数与最近使用时间；只建新表，
         * 不动既有六张表。`fallbackToDestructiveMigration` 仍在，正常升级走这条手写迁移。
         */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `emoji_history` (
                        `code` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `insert_snippet` TEXT NOT NULL,
                        `render_url` TEXT NOT NULL,
                        `use_count` INTEGER NOT NULL,
                        `last_used` INTEGER NOT NULL,
                        PRIMARY KEY(`code`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_emoji_history_use_count` ON `emoji_history` (`use_count`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_emoji_history_last_used` ON `emoji_history` (`last_used`)")
            }
        }

        /**
         * v7 → v8：新增第 35 批 6 张表。
         *
         * - A09 / B1.6 回复历史：`reply_history` / `reply_history_task` /
         *   `reply_history_task_log` / `reply_history_topic` / `reply_history_user`；
         * - A10 / B1.7 举报历史：`report_history`。
         *
         * 建表 SQL 由对应实体文件维护（与 Room 导出 schema 严格一致），这里直接逐条执行；
         * 只建新表，不动既有八张表。
         */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                REPLY_HISTORY_CREATE_SQL.forEach { db.execSQL(it) }
                REPORT_HISTORY_CREATE_SQL.forEach { db.execSQL(it) }
            }
        }

        /**
         * v8 → v9：新增第 37 批 2 张表。
         *
         * - A20 匿名识破结论：`reveal_result`（唯一键 tid+anon_key+target_uid + tid 索引）；
         * - A21 画像分析报告：`profile_report`（uid 索引）。
         *
         * 建表 SQL 由对应实体文件维护（与 Room 导出 schema 严格一致），这里逐条执行；
         * 只建新表，不动既有表。
         */
        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                REVEAL_RESULT_CREATE_SQL.forEach { db.execSQL(it) }
                PROFILE_REPORT_CREATE_SQL.forEach { db.execSQL(it) }
            }
        }

        /**
         * v9 → v10：回复历史重建。
         *
         * - `reply_history` 改为 `(topic_id, reply_id, item_timestamp)` 复合主键，旧记录按
         *   `max(last_edit, post_date_time)` 折算条目时间戳后 `INSERT OR IGNORE` 迁入；
         * - 重建旧 App 口径的三个检索组合索引；
         * - 日志表追加 `page` / `attempt` / `result` 字段并回填旧日志结果；
         * - 清空旧版自动归集的观察主题/用户，改为用户显式配置（记录、任务与日志保留）。
         */
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reply_history_new` (
                        `reply_id` INTEGER NOT NULL,
                        `topic_id` INTEGER NOT NULL,
                        `item_timestamp` INTEGER NOT NULL,
                        `topic_title` TEXT,
                        `content` TEXT NOT NULL,
                        `floor_number` INTEGER NOT NULL,
                        `author_uid` INTEGER NOT NULL,
                        `username` TEXT NOT NULL,
                        `title` TEXT,
                        `anonymous` INTEGER NOT NULL,
                        `has_image` INTEGER NOT NULL,
                        `post_date_time` INTEGER NOT NULL,
                        `last_edit` INTEGER NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        PRIMARY KEY(`topic_id`, `reply_id`, `item_timestamp`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `reply_history_new` (
                        `reply_id`, `topic_id`, `item_timestamp`, `topic_title`, `content`,
                        `floor_number`, `author_uid`, `username`, `title`, `anonymous`,
                        `has_image`, `post_date_time`, `last_edit`, `created_at`
                    )
                    SELECT
                        `reply_id`, `topic_id`, MAX(`last_edit`, `post_date_time`), `topic_title`, `content`,
                        `floor_number`, `author_uid`, `username`, `title`, `anonymous`,
                        `has_image`, `post_date_time`, `last_edit`, `created_at`
                    FROM `reply_history`
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE `reply_history`")
                db.execSQL("ALTER TABLE `reply_history_new` RENAME TO `reply_history`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reply_history_reply_id` ON `reply_history` (`reply_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reply_history_topic_id` ON `reply_history` (`topic_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reply_history_author_uid` ON `reply_history` (`author_uid`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reply_history_item_timestamp` ON `reply_history` (`item_timestamp`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reply_history_post_date_time` ON `reply_history` (`post_date_time`)")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `search_0` ON `reply_history` (`topic_id`, `item_timestamp`, `has_image`, `anonymous`, `author_uid`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `search_1` ON `reply_history` (`item_timestamp`, `has_image`, `anonymous`, `author_uid`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `search_2` ON `reply_history` (`has_image`, `anonymous`, `author_uid`)",
                )

                db.execSQL("ALTER TABLE `reply_history_task_log` ADD COLUMN `page` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `reply_history_task_log` ADD COLUMN `attempt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `reply_history_task_log` ADD COLUMN `result` TEXT NOT NULL DEFAULT 'INFO'")
                db.execSQL(
                    "UPDATE `reply_history_task_log` SET `result` = CASE WHEN `code` = 200 THEN 'SUCCESS' ELSE 'FAILED' END",
                )

                db.execSQL("DELETE FROM `reply_history_topic`")
                db.execSQL("DELETE FROM `reply_history_user`")
            }
        }

        /** v10 → v11：观察主题与观察用户合并为一张 reply_history_observation 表，保留已有数据。 */
        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reply_history_observation` (
                        `kind` TEXT NOT NULL,
                        `target_id` INTEGER NOT NULL,
                        `target_name` TEXT NOT NULL,
                        `count` INTEGER NOT NULL,
                        PRIMARY KEY(`kind`, `target_id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_reply_history_observation_target_id` ON `reply_history_observation` (`target_id`)",
                )
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO `reply_history_observation` (`kind`, `target_id`, `target_name`, `count`)
                    SELECT 'TOPIC', `topic_id`, `title`, `count` FROM `reply_history_topic`
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO `reply_history_observation` (`kind`, `target_id`, `target_name`, `count`)
                    SELECT 'USER', `user_id`, `username`, `count` FROM `reply_history_user`
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE `reply_history_topic`")
                db.execSQL("DROP TABLE `reply_history_user`")
            }
        }

        /** v11 → v12：新增搜索历史表 `search_history`（三类搜索共用，主键 type+keyword）。 */
        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `search_history` (
                        `type` TEXT NOT NULL,
                        `keyword` TEXT NOT NULL,
                        `used_at` INTEGER NOT NULL,
                        PRIMARY KEY(`type`, `keyword`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_search_history_type_used_at` ON `search_history` (`type`, `used_at`)",
                )
            }
        }

        /** 更新页 GitHub 代理初始列表（与 gitee 脚本 `github-release-proxy.user.js` 的 4 项一致）。 */
        private val DEFAULT_GITHUB_PROXY_SEEDS = listOf(
            "v4ghproxy" to "https://v4.gh-proxy.org/",
            "ghproxyio" to "https://ghproxy.io/",
            "ghproxy" to "https://gh-proxy.org/",
            "cdnghproxy" to "https://cdn.gh-proxy.org/",
        )

        /** v12 → v13：新增 GitHub 代理地址配置表 `github_proxy`，并硬编码写入初始 4 个代理。 */
        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `github_proxy` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `label` TEXT NOT NULL,
                        `prefix` TEXT NOT NULL,
                        `latency_ms` INTEGER,
                        `tested_at` INTEGER,
                        `created_at` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_github_proxy_prefix` ON `github_proxy` (`prefix`)",
                )
                seedGithubProxyDefaults(db)
            }
        }

        /**
         * v13 → v14：`topic_history` 追加作者 / 最后回复者 / 发帖时间四列。
         *
         * 主题历史页改用主题列表行组件（`ui/forum/TopicRow`）展示，行内需要作者、
         * 最后回复者与发帖时间，故随 `__T` 一并落库：
         * `author_uid` / `author_name` / `last_poster` / `post_date`。
         * 全部带默认值，旧记录原样保留（作者未知、发帖时间留空），重读该主题后补齐。
         * 只加列，不重建表，账号与其它表一律不动。
         */
        private val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `topic_history` ADD COLUMN `author_uid` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `topic_history` ADD COLUMN `author_name` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `topic_history` ADD COLUMN `last_poster` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `topic_history` ADD COLUMN `post_date` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** 写入初始代理列表；升级迁移与全新安装（onCreate 回调）共用，均带 OR IGNORE 保证幂等。 */        internal fun seedGithubProxyDefaults(db: SupportSQLiteDatabase) {
            DEFAULT_GITHUB_PROXY_SEEDS.forEach { (label, prefix) ->
                db.execSQL(
                    "INSERT OR IGNORE INTO `github_proxy` (`label`, `prefix`, `created_at`) VALUES (?, ?, 0)",
                    arrayOf<Any>(label, prefix),
                )
            }
        }

        fun create(context: Context): NgaDatabase =
            Room.databaseBuilder(context.applicationContext, NgaDatabase::class.java, NAME)
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10,
                    MIGRATION_10_11,
                    MIGRATION_11_12,
                    MIGRATION_12_13,
                    MIGRATION_13_14,
                )
                .addCallback(
                    object : RoomDatabase.Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            seedGithubProxyDefaults(db)
                        }
                    },
                )
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
