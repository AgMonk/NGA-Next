package com.nga.next.data

import com.nga.webapi.core.NgaApiException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 单作者的 IP 属地查询入口（7.7），实现见 [IpLocationStore]。 */
fun interface IpLocationLookup {
    suspend fun lookup(uid: Long): String?
}

/**
 * IP 属地（省级）查询：内存缓存 + **串行** + 同一作者只查一次。
 *
 * 数据源是 `UserApi.ipLocation`（`nuke.php?func=ucp` 的 HTML 形态，`UserApi.md` §4 实测：
 * 不受 `ucp get` 的 8 次/90s 限流）。即便如此仍按**一次一个**排队——正文页一页 20 个作者，
 * 并发只是省时间；真撞上限流时并发会让整页重来。
 *
 * 三态缓存与 `web-vite utils/ipLoc.ts` 同口径：
 * - 查到值 → 记 [cache]，后续楼层/主题直接命中；
 * - 确认没有属地（空串/无 `__UCPUSER` 且 JSON 兜底也没有）→ 记 [missing]，不再重复请求；
 * - 限流（503）→ **不落缓存**，下次还能再试（这里不排队重试，交给用户翻页/刷新自然重来）。
 */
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
 * 全站共用的 IP 属地查询实例。
 *
 * 数据源在正文页首次进入时装上（`TopicReadScreen`），之后**跨主题、跨页复用缓存**，
 * 满足「同一作者全站只查一次」。用对象而不是容器字段，是为了不改共享文件 `NgaApp.kt`。
 */
object AppIpLocations : IpLocationLookup {

    @Volatile
    private var store: IpLocationStore? = null

    /** 首次进入正文页时装上数据源；重复调用不覆盖（缓存要长期有效）。 */
    fun install(provider: suspend (Long) -> String?) {
        if (store == null) store = IpLocationStore(provider)
    }

    override suspend fun lookup(uid: Long): String? = store?.lookup(uid)
}
