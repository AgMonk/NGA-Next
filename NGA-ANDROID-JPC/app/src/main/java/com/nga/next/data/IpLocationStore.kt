package com.nga.next.data

import com.nga.next.viewmodel.IpLocationRecord
import com.nga.webapi.core.NgaApiException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 单作者的 IP 属地查询入口（7.7），生产实现见 [IpTraceRepository]。 */
fun interface IpLocationLookup {
    suspend fun lookup(uid: Long): String?
}

/**
 * 旧版进程内 Map 实现。
 *
 * @deprecated 仅作测试双打保留：生产路径已改为 [IpTraceRepository] 经 `ip_trace` 表持久化，
 * 不要再把这个内存实现装进 [AppIpLocations] 门面——两套缓存并存会形成第二条事实源、互相污染。
 * 新代码请直接用 `IpTraceRepository(dao, provider)`。
 */
@Deprecated("仅作测试双打；生产用 IpTraceRepository + ip_trace 表，避免两条事实源。")
class IpLocationStore(private val provider: suspend (Long) -> String?) : IpLocationLookup {

    private val cache = ConcurrentHashMap<Long, String>()
    private val missing: MutableSet<Long> = Collections.newSetFromMap(ConcurrentHashMap())

    /** 串行闸：一次只发一个请求，避免 20 楼同时打 `ucp`。 */
    private val gate = Mutex()

    override suspend fun lookup(uid: Long): String? {
        if (uid <= 0L) return null
        cache[uid]?.let { return it }
        if (missing.contains(uid)) return null

        return gate.withLock {
            // 排队期间可能已被别的楼层查到，出闸再判一次
            cache[uid]?.let { return@withLock it }
            if (missing.contains(uid)) return@withLock null

            val resolved = try {
                provider(uid)?.takeIf { it.isNotBlank() }
            } catch (e: NgaApiException.RateLimited) {
                return@withLock null
            } catch (e: Exception) {
                null
            }
            if (resolved != null) cache[uid] = resolved else missing.add(uid)
            resolved
        }
    }
}

/**
 * 全站共用的 IP 属地查询门面。
 *
 * 数据源在正文页 / 用户中心首次进入时装上（`TopicReadScreen` / `UserScreen`），之后
 * **跨主题、跨页复用**。用对象而不是容器字段，是为了不改共享文件 `NgaApp.kt`。
 *
 * 持久轨迹读 [IpTraceRepository]（`ip_trace` 表）；门面本身只做转发与 records 出口，
 * 不持有第二份缓存。
 */
object AppIpLocations : IpLocationLookup {

    @Volatile
    private var lookup: IpLocationLookup? = null

    @Volatile
    private var ipTrace: IpTraceRepository? = null

    /**
     * 装上数据源；重复调用不覆盖（缓存 / 轨迹要长期有效）。
     *
     * @param lookup 实际查询实现，生产即 [IpTraceRepository] 实例
     * @param ipTrace 历史轨迹读取入口；未装机时 [records] 返回空表
     */
    fun install(lookup: IpLocationLookup, ipTrace: IpTraceRepository) {
        if (this.lookup == null) {
            this.lookup = lookup
            this.ipTrace = ipTrace
        }
    }

    override suspend fun lookup(uid: Long): String? = lookup?.lookup(uid)

    /** 读历史轨迹；未装机时返回空表，面板走空态。 */
    suspend fun records(uid: Long, limit: Int = 50): List<IpLocationRecord> =
        ipTrace?.records(uid, limit).orEmpty()
}
