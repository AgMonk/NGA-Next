package com.nga.next.data

import com.nga.webapi.model.BlockConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 官方屏蔽名单（`ucp get_block_word`）的展示层数据源。
 *
 * 服务端不做过滤，页面（主题列表 / 正文楼层）需要本地按官方名单判定，所以由容器持有一份
 * 按当前登录账号加载的规则状态：进页调 [ensure]（每账号只拉一次）、管理页保存 / 用户中心
 * 拉黑后调 [invalidate] 触发重拉，避免各页面各自打 ucp 接口撞限流窗口。
 */
interface OfficialBlockStore {

    /** 当前账号已编译的官方屏蔽规则；未加载 / 未登录时为空规则。 */
    val rules: StateFlow<OfficialBlockRules>

    /** 是否在主题列表 / 楼层启用官方屏蔽过滤（本地开关，默认开）。 */
    val enabled: StateFlow<Boolean>

    /** 写入本地开关。 */
    fun setEnabled(enabled: Boolean)

    /** 确保当前账号的官方名单已加载（切号时先落缓存再后台刷新）；[uid] 为空 / 非正时清空。 */
    suspend fun ensure(uid: Long?)

    /** 名单已变更（管理页保存 / 用户中心拉黑）：丢弃已加载状态并立即重拉。 */
    fun invalidate()
}

/**
 * 官方屏蔽名单的本地缓存与总开关存储（生产实现见 [com.nga.next.mmkv.OfficialBlockPrefs]）。
 * 抽接口只为一件事：单测不碰 MMKV。
 */
interface OfficialBlockCache {

    /** 读某账号最近一次成功的屏蔽配置；没有缓存返回 null。 */
    fun load(uid: Long): BlockConfig?

    /** 落盘某账号最近一次成功的屏蔽配置（用于离线/失败回退）。 */
    fun save(uid: Long, config: BlockConfig)

    /** 本地过滤开关（默认 true）。 */
    fun enabled(): Boolean

    /** 写入本地过滤开关。 */
    fun setEnabled(enabled: Boolean)
}

/**
 * [OfficialBlockStore] 的生产实现：拉取走传入的 [fetch]（容器接 `AccountApi.getBlockConfig`），
 * 结果编译成 [OfficialBlockRules] 并把原始配置写入 [cache]。
 *
 * - [ensure] 切号时先同步发布该账号的缓存规则，再拉取覆盖（失败静默保留缓存）；
 * - 同一账号的并发 [ensure] 用同一把 [Mutex] 串行化，后到者等前一次完成后直接命中已加载状态，
 *   不会重复发请求；
 * - [invalidate] 用容器 [scope] 后台重拉，调用方无需再手动 ensure。
 */
class OfficialBlockRepository(
    private val fetch: suspend (Long?) -> BlockConfig,
    private val cache: OfficialBlockCache,
    private val scope: CoroutineScope,
) : OfficialBlockStore {

    private val _rules = MutableStateFlow(OfficialBlockRules.EMPTY)
    override val rules: StateFlow<OfficialBlockRules> = _rules.asStateFlow()

    private val _enabled = MutableStateFlow(cache.enabled())
    override val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val mutex = Mutex()

    /** 最近一次 ensure 的账号（含失败标记，避免每次重组重复请求）。 */
    private var loadedUid: Long? = null

    /** 当前已加载结果是否已过期（invalidate 后置位）。 */
    @Volatile
    private var dirty: Boolean = true

    override fun setEnabled(enabled: Boolean) {
        _enabled.value = enabled
        cache.setEnabled(enabled)
    }

    override suspend fun ensure(uid: Long?) {
        if (uid == null || uid <= 0L) {
            mutex.withLock {
                loadedUid = null
                dirty = true
                _rules.value = OfficialBlockRules.EMPTY
            }
            return
        }
        mutex.withLock {
            val sameAccount = loadedUid == uid
            if (sameAccount && !dirty) return
            if (!sameAccount) {
                // 切号：先发布该账号缓存（没有则清空），避免沿用上一个账号的名单
                _rules.value = cache.load(uid)?.let { OfficialBlockRules.from(it) } ?: OfficialBlockRules.EMPTY
            }
            try {
                val config = fetch(uid)
                cache.save(uid, config)
                loadedUid = uid
                dirty = false
                _rules.value = OfficialBlockRules.from(config)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // 静默降级：保留缓存规则（或空规则），本轮不重复打接口
                loadedUid = uid
                dirty = false
            }
        }
    }

    override fun invalidate() {
        dirty = true
        val uid = loadedUid ?: return
        if (uid <= 0L) return
        scope.launch { ensure(uid) }
    }
}