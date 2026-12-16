package com.nga.next.data

import com.nga.webapi.api.AccountApi
import com.nga.webapi.api.FollowApi
import com.nga.webapi.api.UserApi
import com.nga.webapi.model.BlockConfig
import com.nga.webapi.model.OldName
import com.nga.webapi.model.TopicListPage
import com.nga.webapi.model.TopicSummary
import com.nga.webapi.model.UserDetail
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** 用户中心仓库（8.x 只读概要 + 主题/回复列表 + 8.16 屏蔽写入口）。抽接口是为了 VM 状态机可测。 */
interface UserRepository {

    /** 用户概要（8.1–8.8 的数据源）。 */
    suspend fun info(uid: Long): UserDetail

    /** 曾用名（8.5）。仅在 `UserDetail.usernameChanged != 0` 时调用（省 ucp 限流窗口）。 */
    suspend fun oldNames(uid: Long): List<OldName>

    /** 用户主题（8.9）；[fid] 非空且 >0 时限定当前版面（7.17 本版主题复用）。 */
    suspend fun topics(uid: Long, page: Int = 1, fid: Long? = null): TopicListPage

    /** 用户回复过的主题（8.17）；[fid] 非空且 >0 时即 7.17「本版回复」。 */
    suspend fun replies(uid: Long, page: Int = 1, fid: Long? = null): TopicListPage

    /** 最近主题（8.11）：`load_topic_by_uid`，整份返回、不分页（服务端 `page` 无效）。 */
    suspend fun recentTopics(uid: Long): List<TopicSummary>

    /**
     * 屏蔽 / 取消屏蔽该用户（8.16）：先整份重读再写回（三行制契约由
     * [AccountApi.toggleBlockUser] 内部处理，关键词行不被覆盖）。
     */
    suspend fun toggleBlock(selfUid: Long, targetUid: Long, block: Boolean): BlockConfig

    /** 关注 / 取关该用户（8.12，幂等；判态用 `UserDetail.isFollowed`）。 */
    suspend fun toggleFollow(targetUid: Long, follow: Boolean): String

    /**
     * 带持久缓存的用户概要（D23）。命中缓存返回 [UserSnapshot.fromCache] = true；
     * [UserSnapshot.version] 为该缓存行写入时间（命中 = 库里 `created_at`，刚请求成功 = now），
     * UI 的「数据版本」就用它。`force = true` 时忽略缓存强制重取并覆盖旧行。
     */
    suspend fun infoSnapshot(uid: Long, force: Boolean = false): UserSnapshot =
        UserSnapshot(info(uid), version = System.currentTimeMillis(), fromCache = false)

    /**
     * 带持久缓存的曾用名（D23，与资料同 scope、同 TTL）。`selfUid` 用于账号隔离口径，
     * 0 表示沿用仓库默认的当前账号来源（游客按 0 处理）。
     */
    suspend fun oldNames(uid: Long, force: Boolean = false, selfUid: Long = 0L): List<OldName> =
        oldNames(uid)

    /**
     * 带持久缓存的签名读取（B5.3，与资料同 scope=`user`、同 TTL 3h，key=`sign:<uid>`）。
     * 命中缓存直接返回；`force = true` 忽略缓存重取并覆盖旧行；读失败 / 未装配签名接口
     * 返回 null 且不写坏缓存。返回空串表示签名未设置（也是有效结果，会落缓存）。
     */
    suspend fun signature(uid: Long, force: Boolean = false): String? = null

    /**
     * 带持久缓存的 IP 属地读取（B5.4 的用户信息缓存层，scope=`user`，key=`ip:<uid>`，
     * TTL 与资料一致 3h）。命中缓存返回属地文案；无属地 / 失败返回 null，**不落缓存**
     * （与 `ip_trace`「确认无属地不落库」口径一致）；`force = true` 忽略缓存重取并覆盖。
     */
    suspend fun ipLocationCached(uid: Long, force: Boolean = false): String? = null

    /**
     * 主动失效该 uid 在用户缓存分区下的整组行（资料 / 曾用名 / 签名 / IP）。
     * 供签名写回等「本地已知内容变更」场景调用；未装配缓存时为 no-op。
     */
    suspend fun invalidateUserCache(uid: Long) = Unit
}

/**
 * 用户概要快照：[detail] 为资料本体，[version] 是该缓存行的写入时间（缓存命中时 = 库里
 * `created_at`；刚请求成功时 = now），[fromCache] 标识本次是否命中持久缓存；
 * [fromHtml] 标识本次概要是否由 JSON 主路径失败后回退 HTML 形态拿到（8.15，纯记录、无 UI 开关）。
 */
data class UserSnapshot(
    val detail: UserDetail,
    val version: Long,
    val fromCache: Boolean,
    val fromHtml: Boolean = false,
)

/** 生产实现：转发 [UserApi]；屏蔽走 [AccountApi]、关注走 [FollowApi]（可选装配，未装配时报错转提示）。 */
open class DefaultUserRepository(
    private val api: UserApi,
    private val accountApi: AccountApi? = null,
    private val followApi: FollowApi? = null,
    /** 持久缓存；null 时行为与改造前完全一致，现有调用点不必改。 */
    private val cache: CacheRepository? = null,
    /** 时钟注入，便于单测推进时间 / 校验版本号。 */
    private val now: () -> Long = { System.currentTimeMillis() },
    /**
     * 当前登录账号 uid 来源：缓存行的 `uid` 列存「当前登录账号」而不是被查看的 uid，
     * 切号后自然隔离；不设时按 0（游客）处理。
     */
    private val currentUid: () -> Long = { 0L },
) : UserRepository {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    override suspend fun info(uid: Long): UserDetail = loadInfo(uid)

    override suspend fun oldNames(uid: Long): List<OldName> = oldNames(uid, force = false, selfUid = 0L)

    override suspend fun topics(uid: Long, page: Int, fid: Long?): TopicListPage = api.userTopics(uid, page, fid)

    override suspend fun replies(uid: Long, page: Int, fid: Long?): TopicListPage = api.userReplies(uid, page, fid)

    override suspend fun recentTopics(uid: Long): List<TopicSummary> = api.recentTopics(uid)

    override suspend fun toggleBlock(selfUid: Long, targetUid: Long, block: Boolean): BlockConfig {
        val result = callToggleBlock(selfUid, targetUid, block)
        invalidateUser(targetUid)
        return result
    }

    override suspend fun toggleFollow(targetUid: Long, follow: Boolean): String {
        val result = callToggleFollow(targetUid, follow)
        invalidateUser(targetUid)
        return result
    }

    override suspend fun infoSnapshot(uid: Long, force: Boolean): UserSnapshot {
        val self = effectiveSelfUid(0L)
        val c = cache
        if (c != null) {
            if (!force) {
                c.getEntry(infoKey(uid), SCOPE_USER, self, now()).let { hit ->
                    if (hit != null) decodeInfo(hit.payload)?.let {
                        return UserSnapshot(it, version = hit.createdAt, fromCache = true)
                    }
                }
            }
            val detail = loadInfo(uid)
            c.put(
                key = infoKey(uid),
                scope = SCOPE_USER,
                payload = json.encodeToString(UserDetail.serializer(), detail),
                ttlMillis = TTL_MILLIS,
                uid = self,
                now = now(),
            )
            return UserSnapshot(detail, version = now(), fromCache = false, fromHtml = lastHtmlFallback)
        }
        val detail = loadInfo(uid)
        return UserSnapshot(detail, version = now(), fromCache = false, fromHtml = lastHtmlFallback)
    }

    override suspend fun oldNames(uid: Long, force: Boolean, selfUid: Long): List<OldName> {
        val self = effectiveSelfUid(selfUid)
        val c = cache
        if (c != null) {
            if (!force) {
                c.getEntry(oldNameKey(uid), SCOPE_USER, self, now()).let { hit ->
                    if (hit != null) decodeOldNames(hit.payload)?.let { return it }
                }
            }
            val names = loadOldNames(uid)
            c.put(
                key = oldNameKey(uid),
                scope = SCOPE_USER,
                payload = json.encodeToString(ListSerializer(OldName.serializer()), names),
                ttlMillis = TTL_MILLIS,
                uid = self,
                now = now(),
            )
            return names
        }
        return loadOldNames(uid)
    }

    override suspend fun signature(uid: Long, force: Boolean): String? {
        val self = effectiveSelfUid(0L)
        val c = cache
        if (c != null && !force) {
            c.getEntry(signKey(uid), SCOPE_USER, self, now()).let { hit ->
                if (hit != null) decodeString(hit.payload)?.let { return it }
            }
        }
        // 失败 / 未装配接口：原样返回 null，不往缓存里写坏值
        val raw = runCatching { loadSignature(uid) }.getOrNull() ?: return null
        if (c != null) {
            c.put(
                key = signKey(uid),
                scope = SCOPE_USER,
                payload = json.encodeToString(String.serializer(), raw),
                ttlMillis = TTL_MILLIS,
                uid = self,
                now = now(),
            )
        }
        return raw
    }

    override suspend fun ipLocationCached(uid: Long, force: Boolean): String? {
        if (uid <= 0L) return null
        val self = effectiveSelfUid(0L)
        val c = cache
        if (c != null && !force) {
            c.getEntry(ipKey(uid), SCOPE_USER, self, now()).let { hit ->
                if (hit != null) decodeString(hit.payload)?.takeIf { it.isNotBlank() }?.let { return it }
            }
        }
        // 无属地（null / 空串）或异常：不落缓存，交给上层会话 missing / 轨迹表口径处理
        val resolved = runCatching { loadIpLocation(uid)?.takeIf { it.isNotBlank() } }
            .getOrNull() ?: return null
        if (c != null) {
            c.put(
                key = ipKey(uid),
                scope = SCOPE_USER,
                payload = json.encodeToString(String.serializer(), resolved),
                ttlMillis = TTL_MILLIS,
                uid = self,
                now = now(),
            )
        }
        return resolved
    }

    override suspend fun invalidateUserCache(uid: Long) {
        val c = cache ?: return
        val self = currentUid()
        c.invalidate(infoKey(uid), self)
        c.invalidate(oldNameKey(uid), self)
        c.invalidate(signKey(uid), self)
        c.invalidate(ipKey(uid), self)
    }

    // ---------------------------------------------------------------- 内部接缝

    /**
     * 最近一次概要是否来自 HTML 回退路径（8.15）；仅供 [infoSnapshot] 打快照标记，
     * 串行加载下不存在并发覆盖。单测替换 [loadInfo] 时保持默认 false。
     */
    private var lastHtmlFallback = false

    /**
     * 拉取概要（8.15 回退接线）：先打 JSON 主路径 [loadJsonInfo]；主路径抛任意异常
     * （503 / ParseError / NoResult / 网络等）时再打 HTML 回退路径 [loadHtmlInfo]；
     * HTML 也失败则**原样抛 JSON 主路径的错误**，不伪造空资料。
     */
    protected open suspend fun loadInfo(uid: Long): UserDetail {
        val json = runCatching { loadJsonInfo(uid) }
        if (json.isSuccess) {
            lastHtmlFallback = false
            return json.getOrThrow()
        }
        val html = runCatching { loadHtmlInfo(uid) }
        if (html.isSuccess) {
            lastHtmlFallback = true
            return html.getOrThrow()
        }
        throw json.exceptionOrNull() ?: html.exceptionOrNull()
            ?: IllegalStateException("用户信息请求失败")
    }

    /** JSON 主路径（`ucp get`）；留 open 供单测替换假数据源。 */
    protected open suspend fun loadJsonInfo(uid: Long): UserDetail = api.info(uid)

    /** HTML 回退路径（`func=ucp`）；留 open 供单测替换假数据源。 */
    protected open suspend fun loadHtmlInfo(uid: Long): UserDetail = api.infoHtml(uid)

    /** 拉取曾用名；留 open 供单测替换假数据源并计数。 */
    protected open suspend fun loadOldNames(uid: Long): List<OldName> = api.oldNames(uid)

    /** 拉取签名（`AccountApi.getSignature`）；未装配接口返回 null。留 open 供单测替换。 */
    protected open suspend fun loadSignature(uid: Long): String? = accountApi?.getSignature(uid)

    /** 拉取 IP 属地（`UserApi.ipLocation`）；留 open 供单测替换假数据源并计数。 */
    protected open suspend fun loadIpLocation(uid: Long): String? = api.ipLocation(uid)

    /** 屏蔽写调用；留 open 供单测替换假数据源。 */
    protected open suspend fun callToggleBlock(
        selfUid: Long,
        targetUid: Long,
        block: Boolean,
    ): BlockConfig {
        val accountApi = accountApi ?: error("屏蔽功能不可用")
        return accountApi.toggleBlockUser(uid = selfUid, targetUid = targetUid, block = block)
    }

    /** 关注写调用；留 open 供单测替换假数据源。 */
    protected open suspend fun callToggleFollow(targetUid: Long, follow: Boolean): String {
        val followApi = followApi ?: error("关注功能不可用")
        return followApi.toggleFollow(targetUid, follow)
    }

    private fun effectiveSelfUid(explicit: Long): Long =
        if (explicit != 0L) explicit else currentUid()

    private fun decodeInfo(payload: String): UserDetail? =
        runCatching { json.decodeFromString(UserDetail.serializer(), payload) }.getOrNull()

    private fun decodeOldNames(payload: String): List<OldName>? =
        runCatching { json.decodeFromString(ListSerializer(OldName.serializer()), payload) }.getOrNull()

    private fun decodeString(payload: String): String? =
        runCatching { json.decodeFromString(String.serializer(), payload) }.getOrNull()

    /**
     * 写操作（屏蔽 / 关注）成功后，该 uid 的资料与曾用名缓存都可能变，整组失效。
     * 屏蔽 / 关注不改变签名与 IP 属地，故这两类缓存不在此处失效；签名写回走
     * [invalidateUserCache] 主动清整组。
     */
    private suspend fun invalidateUser(uid: Long) {
        val c = cache ?: return
        val self = currentUid()
        c.invalidate(infoKey(uid), self)
        c.invalidate(oldNameKey(uid), self)
    }

    companion object {
        /** 资料缓存 key：`<uid>`（如 `"39841854"`）。 */
        internal fun infoKey(uid: Long): String = uid.toString()

        /** 曾用名缓存 key：`"name:<uid>"`。 */
        internal fun oldNameKey(uid: Long): String = "name:$uid"

        /** 签名缓存 key：`"sign:<uid>"`。 */
        internal fun signKey(uid: Long): String = "sign:$uid"

        /** IP 属地缓存 key：`"ip:<uid>"`。 */
        internal fun ipKey(uid: Long): String = "ip:$uid"

        /** 用户资料 / 曾用名 / 签名 / IP 缓存分区（`cache_entry.scope`）。 */
        const val SCOPE_USER = "user"

        /** D23：用户资料 / 曾用名 3 小时，同批刷新。 */
        const val TTL_MILLIS: Long = 3L * 60 * 60 * 1000
    }
}
