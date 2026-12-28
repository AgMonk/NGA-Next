package com.nga.next.data.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 一份落盘缓存条目：正文 + 协商缓存头 + 抓取时刻。
 *
 * @property serialized 远端响应正文（JSON 清单 / 脚本文本，原样保留）
 * @property etag 响应 `ETag`；未带则 null
 * @property lastModified 响应 `Last-Modified` 原始串；未带则 null
 * @property fetchedAt 抓取时刻（epoch 毫秒），TTL 判新旧以此为准
 */
@Serializable
data class StoredAssetEntry(
    val serialized: String,
    val etag: String? = null,
    val lastModified: String? = null,
    val fetchedAt: Long,
)

/**
 * 缓存存储抽象：生产走文件侧车目录，纯 JVM 单测走内存 Map。
 * 接口不含任何 Android 类型，方便单测注入记录型 fake。
 */
interface RemoteCacheStore {
    fun read(key: String): StoredAssetEntry?
    fun write(key: String, entry: StoredAssetEntry)
    fun remove(key: String)
    fun clear()
}

/** 内存存储（进程内兜底 / 单测用）。 */
class InMemoryRemoteCacheStore : RemoteCacheStore {
    private val map = ConcurrentHashMap<String, StoredAssetEntry>()

    override fun read(key: String): StoredAssetEntry? = map[key]
    override fun write(key: String, entry: StoredAssetEntry) {
        map[key] = entry
    }
    override fun remove(key: String) {
        map.remove(key)
    }
    override fun clear() {
        map.clear()
    }
}

/**
 * 文件侧车存储：`<dir>/<safe-key>.json`，条目本身就是 JSON（正文已被 JSON 转义）。
 *
 * 只做静态资源缓存：不读登录态、不写业务库；目录交给调用方定位（app cache 目录）。
 */
class FileRemoteCacheStore(private val dir: File) : RemoteCacheStore {

    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    override fun read(key: String): StoredAssetEntry? {
        val file = File(dir, safeName(key))
        if (!file.isFile) return null
        return runCatching {
            json.decodeFromString(StoredAssetEntry.serializer(), file.readText())
        }.getOrNull()
    }

    override fun write(key: String, entry: StoredAssetEntry) {
        runCatching {
            dir.mkdirs()
            File(dir, safeName(key)).writeText(
                json.encodeToString(StoredAssetEntry.serializer(), entry),
            )
        }
    }

    override fun remove(key: String) {
        runCatching { File(dir, safeName(key)).delete() }
    }

    override fun clear() {
        dir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    private fun safeName(key: String): String =
        key.map { if (it.isLetterOrDigit()) it else '_' }.joinToString("")
}

/**
 * TTL 缓存：命中 = 条目存在且未过期。
 *
 * 降级口径：远端 / 解析失败时，**过期条目仍允许作为回退快照读出**（[readExpired]），
 * 保证断网、404 下页面拿着上一次成功的内容渲染，绝不返回空列表把首屏卡成 loading。
 * 冷启动且无任何缓存时，调用方才回退到内置资源 / 空表。
 */
class RemoteJsonCache(
    private val store: RemoteCacheStore,
    private val ttlMillis: Long,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    /** 未过期命中；过期 / 不存在返回 null。 */
    fun hit(key: String): StoredAssetEntry? {
        val entry = store.read(key) ?: return null
        val age = clock() - entry.fetchedAt
        return if (age in 0..ttlMillis) entry else null
    }

    /** 读条目不判 TTL：仅供远端失败时拿过期快照兜底。 */
    fun readExpired(key: String): StoredAssetEntry? = store.read(key)

    /** 写一条新缓存（刷新时刻与协商头）。 */
    fun put(key: String, serialized: String, etag: String? = null, lastModified: String? = null) {
        store.write(
            key,
            StoredAssetEntry(
                serialized = serialized,
                etag = etag,
                lastModified = lastModified,
                fetchedAt = clock(),
            ),
        )
    }

    /** 失效单条（用户手动清缓存 / 远端 410 之类）。 */
    fun invalidate(key: String) = store.remove(key)

    fun clear() = store.clear()
}
