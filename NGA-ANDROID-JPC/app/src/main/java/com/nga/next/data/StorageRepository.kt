package com.nga.next.data

import android.content.Context
import com.nga.next.database.AccountDao
import com.nga.next.database.IpTraceDao
import java.io.File

/**
 * 存储占用统计与清理（设置页「缓存占用 / 清空缓存」）。
 *
 * 分四块统计，因为它们的失效语义完全不同（D7 / D14 / D22）：
 *
 * | 分区 | 位置 | 清空后影响 |
 * |---|---|---|
 * | 通用缓存 `cache_entry` | Room 主库 | 版面索引/版面信息等 12h 级别的缓存、更新检查 6h，下个页面重取即可 |
 * | 用户信息缓存 `cache_entry#user` | Room 主库（scope=`user`） | 用户资料 / 曾用名 3h 级缓存，进用户中心重取 |
 * | 正文缓存 `topic_read_cache` | Room 主库 | 2 分钟 TTL 的正文页，重开主题重取 |
 * | 图片缓存 | `cacheDir/image_cache`（Coil DiskCache） | 缩略图/配图全部回源重下 |
 * | 主库文件本身 | `databases/nga-next.db`（含 -wal / -shm） | 只用于显示「数据库占多少」，**不在清理范围** |
 *
 * **不清的东西**：`account` 表（登录态，清了要重新登录）、后续的 IP 轨迹与
 * 匿名识破结果（D15/D17 都是用户数据，不是缓存）。账号表不再出现在缓存清单里，
 * 但 [accountDao] 仍作为「清理边界」的协作者保留：[clearAll] 绝不能对它做任何写操作，
 * 纯 JVM 单测注入可记录调用的 fake 来钉住这条边界。
 */
open class StorageRepository(
    /**
     * 只用来定位图片缓存目录与主库文件；**允许为 null**（纯 JVM 单测里没有 Android Context，
     * 子类覆写 [imageCacheBytes] / [databaseBytes] 后就不需要它了）。
     */
    private val context: Context?,
    private val cacheRepository: CacheRepository,
    private val topicReadCache: TopicReadCacheRepository,
    /**
     * 账号表 DAO：仅作为「清理边界」协作者持有，缓存清单不再展示账号一行；
     * [clearAll] 不调用它的任何写方法（单测用记录型 fake 断言）。
     */
    private val accountDao: AccountDao,
    /** Coil 磁盘缓存的清理入口（由 `NgaApp` 注入，避免 repo 层依赖 Coil 单例）。 */
    private val clearImageCache: suspend () -> Unit,
    /** IP 属地轨迹表（`ip_trace`）：用户数据，只在缓存页单独展示 / 单独清理，不参与 [clearAll]。 */
    private val ipTraceDao: IpTraceDao? = null,
) {

    /** 一份占用快照；单位都是字节。 */
    data class Usage(
        val cacheBytes: Long = 0,
        val cacheCount: Int = 0,
        val topicBytes: Long = 0,
        val topicCount: Int = 0,
        val imageBytes: Long = 0,
        val databaseBytes: Long = 0,
        /** scope=`user` 的用户资料 / 曾用名缓存（与通用缓存同表，单独分区统计）。 */
        val userBytes: Long = 0,
        val userCount: Int = 0,
        /** IP 属地轨迹条数与文案占用（字符数口径，与缓存行同口径）。 */
        val ipTraceCount: Int = 0,
        val ipTraceBytes: Long = 0,
    ) {
        /** 可清理缓存部分（不含数据库文件与 IP 属地用户数据）。 */
        val clearableBytes: Long get() = cacheBytes + userBytes + topicBytes + imageBytes
    }

    /**
     * 一行「这张表/这个目录存了什么」。设置页按这行显示，顺便当**缓存清单**：
     * 用户问「哪些数据参与 Room 缓存」时，答案就是这里列出来的东西（D7 / D14 / D19 / D22）。
     */
    data class StoreRow(
        /** 展示名（中文，避免直接暴露表名给用户）。 */
        val label: String,
        /** 物理位置（表名或目录名，排障用）。 */
        val location: String,
        val rows: Int,
        val bytes: Long,
        /** 是否可清理（缓存项参与「清空缓存」，IP 属地数据只能点对应卡片单独清理）。 */
        val clearable: Boolean,
        /** 失效口径（TTL 说明），帮用户理解为什么有些数字会自己变小。 */
        val ttlHint: String,
    )

    suspend fun usage(): Usage {
        // user 分区与通用缓存同表；通用缓存数字必须扣掉 user scope，否则同一批数据算两遍、
        // 清空时「已释放」也重复计。
        val userBytes = cacheRepository.bytesByScope(DefaultUserRepository.SCOPE_USER)
        val userCount = cacheRepository.countByScope(DefaultUserRepository.SCOPE_USER)
        return Usage(
            cacheBytes = cacheRepository.usedBytes() - userBytes,
            cacheCount = cacheRepository.count() - userCount,
            topicBytes = topicReadCache.usedBytes(),
            topicCount = topicReadCache.count(),
            imageBytes = imageCacheBytes(),
            databaseBytes = databaseBytes(),
            userBytes = userBytes,
            userCount = userCount,
            ipTraceCount = ipTraceDao?.count() ?: 0,
            ipTraceBytes = ipTraceDao?.bytes() ?: 0L,
        )
    }

    /** 缓存清单（顺序即展示顺序）。 */
    suspend fun stores(): List<StoreRow> {
        val usage = usage()
        return listOf(
            StoreRow(
                label = "通用缓存",
                location = LOCATION_GENERIC_CACHE,
                rows = usage.cacheCount,
                bytes = usage.cacheBytes,
                clearable = true,
                ttlHint = "版面索引 12h，任务信息/签到状态次日 00:00 失效，主题列表 2 分钟，更新检查 6 小时",
            ),
            StoreRow(
                label = "用户信息缓存",
                location = LOCATION_USER_CACHE,
                rows = usage.userCount,
                bytes = usage.userBytes,
                clearable = true,
                ttlHint = "用户资料 / 曾用名 3 小时",
            ),
            StoreRow(
                label = "正文缓存",
                location = LOCATION_TOPIC_CACHE,
                rows = usage.topicCount,
                bytes = usage.topicBytes,
                clearable = true,
                ttlHint = "按页 2 分钟，发帖/回复后整贴失效",
            ),
            StoreRow(
                label = "图片缓存",
                location = IMAGE_DIR,
                rows = 0,
                bytes = usage.imageBytes,
                clearable = true,
                ttlHint = "图片磁盘缓存，上限 256 MB，超出上限按最近最少使用淘汰",
            ),
            StoreRow(
                label = "IP 属地数据",
                location = IP_TRACE_LOCATION,
                rows = usage.ipTraceCount,
                bytes = usage.ipTraceBytes,
                clearable = true,
                ttlHint = "本机记录的作者 IP 属地轨迹；点击卡片可单独清空，不随“清空缓存”一起删除",
            ),
        )
    }

    /** 单独清空 IP 属地轨迹；返回清理前占用（字符数口径）。不触碰缓存与账号。 */
    suspend fun clearIpTrace(): Long {
        val dao = ipTraceDao ?: return 0L
        val before = dao.bytes()
        dao.clear()
        return before
    }

    /** 按缓存清单的一项单独清空；返回清理前占用，供提示「已释放 X」。 */
    suspend fun clearStore(location: String): Long = when (location) {
        LOCATION_GENERIC_CACHE -> {
            val userBytes = cacheRepository.bytesByScope(DefaultUserRepository.SCOPE_USER)
            val before = (cacheRepository.usedBytes() - userBytes).coerceAtLeast(0L)
            cacheRepository.clearExceptScope(DefaultUserRepository.SCOPE_USER)
            before
        }
        LOCATION_USER_CACHE -> {
            val before = cacheRepository.bytesByScope(DefaultUserRepository.SCOPE_USER)
            cacheRepository.clearScope(DefaultUserRepository.SCOPE_USER)
            before
        }
        LOCATION_TOPIC_CACHE -> {
            val before = topicReadCache.usedBytes()
            topicReadCache.clearAll()
            before
        }
        IMAGE_DIR -> {
            val before = imageCacheBytes()
            clearImageCache()
            before
        }
        IP_TRACE_LOCATION -> clearIpTrace()
        else -> 0L
    }

    /** 清空可清理的缓存；返回清理前的字节数，供设置页提示「已释放 X」。 */
    suspend fun clearAll(): Long {
        val before = usage().clearableBytes
        cacheRepository.clearAll()
        topicReadCache.clearAll()
        clearImageCache()
        return before
    }

    /** 图片缓存目录下所有数据文件的总大小（Coil 不在前台时也能算，不必等它初始化）。 */
    protected open fun imageCacheBytes(): Long =
        context?.let { dirBytes(File(it.cacheDir, IMAGE_DIR)) } ?: 0L

    protected open fun databaseBytes(): Long {
        val ctx = context ?: return 0L
        val db = ctx.getDatabasePath(DB_NAME)
        return listOf(db, File(db.path + "-wal"), File(db.path + "-shm"))
            .filter { it.exists() }
            .sumOf { it.length() }
    }

    /**
     * 目录占用。**跳过 `journal`**：Coil 的磁盘缓存把索引写在这个文件里，
     * `diskCache.clear()` 之后它仍在（还会写 30 多字节），算进来会让「已清空」显示成 31 B。
     */
    private fun dirBytes(dir: File): Long {
        if (!dir.exists()) return 0
        return dir.walkTopDown()
            .filter { it.isFile && it.name != "journal" }
            .sumOf { it.length() }
    }

    companion object {
        /** 与 `NgaApp.newImageLoader` 的 `DiskCache` 目录保持一致。 */
        const val IMAGE_DIR = "image_cache"

        /** 缓存清单里各分区的定位键（与 `StoreRow.location` 对应）。 */
        const val LOCATION_GENERIC_CACHE = "cache_entry"
        const val LOCATION_USER_CACHE = "cache_entry#user"
        const val LOCATION_TOPIC_CACHE = "topic_read_cache"
        const val IP_TRACE_LOCATION = "ip_trace"

        /** 与 `NgaDatabase` 的库名保持一致。 */
        const val DB_NAME = "nga-next.db"
    }
}

/** 字节数 → 人类可读（设置页只用这一种格式）。 */
fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return if (index == 0) "${bytes} B" else String.format(java.util.Locale.US, "%.1f %s", value, units[index])
}
