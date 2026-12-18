package com.nga.next.data

import com.nga.webapi.api.TopicListApi
import com.nga.webapi.api.TopicOrder
import com.nga.webapi.model.PrivilegePage
import com.nga.webapi.model.TopicListPage
import kotlinx.serialization.json.Json

/**
 * 版面 / 合集主题列表 + 列表内搜索（4.2–4.7）的薄封装。
 *
 * 抽接口是为了让 [com.nga.next.viewmodel.TopicListViewModel] 的状态机能在 JVM 单测里跑，
 * 不依赖真实网络；实现只做参数分流，不加工数据。
 */
interface TopicListRepository {

    /**
     * 列表页。**合集与版面是两套入口**：合集只能 `stid=`，版面只能 `fid=`。
     *
     * @param digestOnly 精华模式：版面走 `recommend=1`，合集走 `key=&content=36`
     *   （`TopicListApi.md` §2 / §11），两者不可互换。
     * @param force 忽略列表缓存（`cache_entry` scope=`topic_list`，TTL 2 分钟）重新请求；
     *   手动刷新 / 错误重试传 true（D20），翻页 / 首次进入传 false 可命中缓存。
     */
    suspend fun list(
        fid: Long,
        stid: Long?,
        page: Int,
        orderBy: TopicOrder?,
        digestOnly: Boolean,
        force: Boolean = false,
    ): TopicListPage

    /**
     * 列表内搜索（4.4 版面 / 4.6 合集）：[fid] 与 [stid] 互斥，
     * 服务端同传时 `stid` 会被静默忽略（`TopicListApi.md` §3.1），所以这里按调用方给的范围二选一。
     */
    suspend fun search(
        keyword: String,
        content: Int,
        fid: Long,
        stid: Long?,
        page: Int,
    ): TopicListPage

    /**
     * 版面权限页（`TopicListApi.md` §7）。
     *
     * **带默认实现返回空页**：既有 fake / 未接的实现不用改也能编译，弹窗按「无权限内容」展示；
     * 生产实现覆盖为接口调用。错误由 UI 层兜文案，仓库不吞异常。
     */
    suspend fun privileges(fid: Long): PrivilegePage = PrivilegePage(emptyList())
}

/**
 * 生产实现：转发 [TopicListApi]，并给列表页加一层 `cache_entry` 缓存（scope=`topic_list`）。
 *
 * 口径：
 * - TTL [TTL_MILLIS] = 2 分钟（与正文缓存一致，相对时长 D19 第一类）；
 * - key 含 当前账号 / `fid` 或 `stid` / 排序 / 精华开关 / 页码——任一项不同都不能共用；
 * - 命中且未过期直接返回，不重复打接口；手动刷新（`force = true`）跳过缓存并回写新结果；
 * - 缓存失败不挡列表展示：payload 超 [MAX_PAYLOAD_BYTES] 或编解码异常时当作未命中；
 * - 搜索（[search]）与权限页不缓存。
 */
open class DefaultTopicListRepository(
    private val api: TopicListApi,
    private val cache: CacheRepository? = null,
    /** 当前登录账号 uid：缓存按账号隔离；未登录按 0（游客）。 */
    private val currentUid: () -> Long = { 0L },
    /** 注入时钟，便于单测验证 TTL。 */
    private val now: () -> Long = { System.currentTimeMillis() },
) : TopicListRepository {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    override suspend fun list(
        fid: Long,
        stid: Long?,
        page: Int,
        orderBy: TopicOrder?,
        digestOnly: Boolean,
        force: Boolean,
    ): TopicListPage {
        val c = cache ?: return fetchList(fid, stid, page, orderBy, digestOnly)
        val uid = currentUid()
        val key = listKey(uid, fid, stid, page, orderBy, digestOnly)
        if (!force) {
            c.getEntry(key, SCOPE, uid, now())?.let { hit ->
                val decoded = runCatching { json.decodeFromString(TopicListPage.serializer(), hit.payload) }
                    .getOrNull()
                if (decoded != null) return decoded
                // 解析不动说明 schema 变过，当未命中并清掉这一条
                c.invalidate(key, uid)
            }
        }
        val result = fetchList(fid, stid, page, orderBy, digestOnly)
        runCatching { json.encodeToString(TopicListPage.serializer(), result) }
            .getOrNull()
            ?.takeIf { it.toByteArray(Charsets.UTF_8).size <= MAX_PAYLOAD_BYTES }
            ?.let { c.put(key, SCOPE, it, TTL_MILLIS, uid, now()) }
        return result
    }

    /** 实际发接口请求；单测可覆写绕过网络。 */
    protected open suspend fun fetchList(
        fid: Long,
        stid: Long?,
        page: Int,
        orderBy: TopicOrder?,
        digestOnly: Boolean,
    ): TopicListPage = if (stid != null) {
        api.collectionList(stid = stid, page = page, orderBy = orderBy, digestOnly = digestOnly)
    } else {
        api.forumList(fid = fid, page = page, orderBy = orderBy, digestOnly = digestOnly)
    }

    override suspend fun search(
        keyword: String,
        content: Int,
        fid: Long,
        stid: Long?,
        page: Int,
    ): TopicListPage = if (stid != null) {
        api.search(key = keyword, content = content, stid = stid, page = page)
    } else {
        api.search(key = keyword, content = content, fids = listOf(fid), page = page)
    }

    override suspend fun privileges(fid: Long): PrivilegePage = api.viewPrivilege(fid)

    private fun listKey(
        uid: Long,
        fid: Long,
        stid: Long?,
        page: Int,
        orderBy: TopicOrder?,
        digestOnly: Boolean,
    ): String {
        val target = if (stid != null) "stid:$stid" else "fid:$fid"
        val order = orderBy?.value ?: "default"
        val digest = if (digestOnly) 1 else 0
        return "topic_list:$uid:$target:order:$order:digest:$digest:page:$page"
    }

    companion object {
        /** `cache_entry` 分区。 */
        const val SCOPE = "topic_list"

        /** 2 分钟：与正文缓存同口径，翻页/返回可复用，又不至于长时间看不到新回复。 */
        const val TTL_MILLIS: Long = 2 * 60 * 1000L

        /** 单条 payload 上限（与正文缓存对齐）；超限跳过不缓存。 */
        const val MAX_PAYLOAD_BYTES: Int = 512 * 1024
    }
}