package com.nga.next.data

import com.nga.next.database.AccountDao
import com.nga.next.mmkv.SettingsStore
import com.nga.next.database.AccountEntity
import com.nga.webapi.model.NgaCookie
import com.nga.webapi.model.NgaCookieCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 账号仓库：Cookie 三元组的唯一入口（开发计划 §5.5）。
 *
 * 两个使用面：
 * - **同步**：[cachedHeader] 给 OkHttp 拦截器用（拦截器不能 suspend）；
 * - **异步**：Flow 给 UI 用（账号列表、当前账号）。
 *
 * 实现要点：内存里的 Cookie 头**不手工维护**，而是订阅 `observeActive()`
 * 这一条数据流自动跟随——写库、切号、登出都只改数据库，不会出现
 * 「库改了、内存还是旧 Cookie」的两份真值。
 */
class AccountRepository(
    private val dao: AccountDao,
    scope: CoroutineScope,
    /**
     * 粘贴导入缺 `ngaPassportUrlencodedUname` 时，用 uid + cid 两段 Cookie 查「自己的用户信息」拿用户名。
     * 返回明文用户名；查询失败 / Cookie 无效返回 null。默认 null 实现仅用于不涉及粘贴导入的测试装配。
     */
    private val lookupUname: suspend (NgaCookie) -> String? = { null },
) {
    private val _cachedHeader = MutableStateFlow<String?>(null)
    private val _cachedUid = MutableStateFlow<Long?>(null)

    /** 当前生效账号的 Cookie 头；未登录为 null。拦截器直接读它。 */
    val cachedHeader: String? get() = _cachedHeader.value

    /** 当前生效 uid；缓存主键与多账号隔离要用，未登录为 null。 */
    val cachedUid: Long? get() = _cachedUid.value

    val headerFlow: StateFlow<String?> = _cachedHeader.asStateFlow()

    val accounts: Flow<List<AccountEntity>> = dao.observeAll()

    val activeUid: Flow<Long?> = dao.observeActive().map { it?.uid }

    init {
        // 冷启动先用 MMKV 里的上次登录态顶上：Room 的 observeActive() 首次发射要等
        // 数据库打开 + 查询，首页/搜索/收藏夹那批请求经常跑在它前面，没 Cookie 会被当游客。
        _cachedUid.value = SettingsStore.activeUid.takeIf { it > 0 }
        _cachedHeader.value = SettingsStore.activeCookieHeader

        // 只在 IO 上跑一条常驻订阅；Activity 重建不影响它。
        scope.launch(Dispatchers.IO) {
            dao.observeActive().collect { row ->
                val header = row?.let {
                    NgaCookie(uid = it.uid, unameEncoded = it.unameEncoded, cid = it.cid).toHeader()
                }
                _cachedUid.value = row?.uid
                _cachedHeader.value = header
                // 双写：下次冷启动靠它，别等 Room
                SettingsStore.activeUid = row?.uid ?: 0L
                SettingsStore.activeCookieHeader = header
            }
        }

        // 存量行修复：与上面的常驻订阅相互独立，跑一次即结束，不留循环。
        scope.launch(Dispatchers.IO) {
            runCatching { repairUname() }
        }
    }

    /**
     * 登录成功后写入（WebView 拿到的 Cookie 串交给它）。
     * 库里还没有任何生效账号时，新账号自动成为生效账号。
     */
    suspend fun onLoggedIn(cookie: NgaCookie) {
        val now = System.currentTimeMillis()
        val existing = dao.find(cookie.uid)
        val shouldActivate = existing?.isActive ?: (dao.active() == null)
        dao.upsert(
            AccountEntity(
                uid = cookie.uid,
                uname = UnameDecoder.decode(cookie.unameEncoded),
                unameEncoded = cookie.unameEncoded,
                cid = cookie.cid,
                isActive = shouldActivate,
                addedAt = existing?.addedAt ?: now,
                lastVerifiedAt = now,
            )
        )
        if (shouldActivate) dao.activate(cookie.uid)
    }

    /**
     * 存量行用户名修复：老版本按固定 GB18030 解 `unameEncoded`，遇到 UTF-8 百分号
     * 编码就会落库成「涓枃」这类乱码。这里用原始串重新解码，凡与库里 `uname`
     * 不一致的回写；原始串没坏，**不需要用户重新登录**。解码失败会返回原串，
     * 不会写空串破坏 `uname TEXT NOT NULL` 约束。
     */
    suspend fun repairUname() {
        dao.allOnce().forEach { row ->
            val repaired = UnameDecoder.decode(row.unameEncoded)
            if (repaired != row.uname) dao.updateUname(row.uid, repaired)
        }
    }

    /** 手工粘贴 Cookie 串（WebView 登录回调走这里）；解析不出完整三元组返回 false。 */
    suspend fun onCookieHeader(raw: String): Boolean {
        val cookie = NgaCookieCodec.parse(raw) ?: return false
        onLoggedIn(cookie)
        return true
    }

    /**
     * 手工粘贴 Cookie 串（账号管理页弹窗）：允许省略 `ngaPassportUrlencodedUname`，
     * 省略时通过 [lookupUname] 用 uid + cid 查询自己的用户信息补齐用户名。
     * 结果用于给界面提示：格式不合法 / 查询不到用户信息 / 成功。
     */
    suspend fun importCookie(raw: String): CookieImportResult {
        val (result, cookie) = resolveImportedCookie(raw, lookupUname)
        if (result == CookieImportResult.Ok && cookie != null) onLoggedIn(cookie)
        return result
    }

    /**
     * 指定账号的 Cookie 头（14.2 多账号自动签到/任务用）。
     *
     * 与 [cachedHeader] 的区别：这个**不看当前生效账号**，按 uid 从库里取三元组，
     * 所以能在不切号的情况下替另一个账号发写请求。库里没有该账号返回 null。
     */
    suspend fun headerOf(uid: Long): String? {
        val row = dao.find(uid) ?: return null
        return NgaCookie(uid = row.uid, unameEncoded = row.unameEncoded, cid = row.cid).toHeader()
    }

    /**
     * 指定账号的展示用户名（自动/手动签到成功 Toast 用）；库里没有该账号返回 null。
     *
     * 与 `AccountManagerTab` / `SelfAvatar` 同一口径：库里的 `uname` 可能还是百分号编码
     * （旧版落库的行），展示前统一过一遍 [UnameDecoder.decode]；解完为空按缺失处理。
     */
    suspend fun unameOf(uid: Long): String? =
        dao.find(uid)?.uname?.let { UnameDecoder.decode(it).ifBlank { null } }

    suspend fun switchTo(uid: Long) = dao.activate(uid)

    suspend fun logout(uid: Long) = dao.delete(uid)

    /** 每次请求成功后可调用，用于「Cookie 是否还有效」的界面提示（不参与缓存 TTL）。 */
    suspend fun touch(uid: Long) = dao.touch(uid, System.currentTimeMillis())
}
