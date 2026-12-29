package com.nga.next.ui.settings

import com.nga.next.database.GithubProxyEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 更新页代理地址配置的纯逻辑：初始值、地址规范化、拼接、排序、选择兜底与测速。
 *
 * 初始列表来自 `github-release-proxy.user.js`（硬编码在数据库 v12→v13 升级与全新安装初始化里，
 * 不在运行时联网拉取）。测速目标用 `api.github.com/rate_limit`：响应体小、不占未登录 API 配额，
 * 且与 Release 列表拉取使用同一 `api.github.com` 域名和同一套「前缀 + 完整 GitHub 地址」拼接方式。
 */

/** 测速目标地址（经代理前缀拼接后请求）。 */
const val GITHUB_PROXY_TEST_URL = "https://api.github.com/rate_limit"

/** 每个代理测速次数。 */
const val PROXY_TEST_ATTEMPTS = 4

/** 4 次中至少 3 次成功才算可达。 */
const val PROXY_TEST_MIN_SUCCESS = 3

/** 单次探测超时（毫秒）。 */
const val PROXY_TEST_TIMEOUT_MS = 5_000L

/** 自动测速最小间隔：每个地址按自己的最近测速时间独立计算，1 小时内不重复自动测。 */
const val PROXY_AUTO_TEST_INTERVAL_MS = 60L * 60L * 1000L

/** 初始代理列表（名称 → 前缀），与 gitee 脚本 `PROXIES` 中的 4 项一致。 */
val DEFAULT_GITHUB_PROXIES: List<Pair<String, String>> = listOf(
    "v4ghproxy" to "https://v4.gh-proxy.org/",
    "ghproxyio" to "https://ghproxy.io/",
    "ghproxy" to "https://gh-proxy.org/",
    "cdnghproxy" to "https://cdn.gh-proxy.org/",
)

/**
 * 把用户输入规范化为代理前缀：去空白，缺协议补 `https://`，路径末尾补 `/`，
 * 仅接受 http/https 且 host 非空的地址；非法返回 null。
 */
fun normalizeGithubProxyPrefix(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
    val url = withScheme.toHttpUrlOrNull() ?: return null
    if (url.scheme != "https" && url.scheme != "http") return null
    if (url.host.isBlank()) return null
    val path = url.encodedPath.let { if (it.endsWith("/")) it else "$it/" }
    return url.newBuilder().encodedPath(path).build().toString()
}

/** 未填名称时用 host 作为显示名。 */
fun defaultGithubProxyLabel(normalizedPrefix: String): String =
    normalizedPrefix.toHttpUrlOrNull()?.host ?: normalizedPrefix

/** GitHub 地址 → 指定代理前缀下的完整地址（空串原样返回；已带该前缀不重复拼接）。 */
fun buildGithubProxyUrl(prefix: String, url: String): String {
    val trimmedUrl = url.trim()
    if (trimmedUrl.isEmpty()) return trimmedUrl
    val normalizedPrefix = prefix.trim().let { if (it.endsWith("/")) it else "$it/" }
    if (normalizedPrefix.isEmpty() || normalizedPrefix == "/") return trimmedUrl
    if (trimmedUrl.startsWith(normalizedPrefix, ignoreCase = true)) return trimmedUrl
    return normalizedPrefix + trimmedUrl
}

/** 按展示口径排序：可达的在前并按响应时间升序，不可达/未测速在后按 id 升序。 */
fun sortGithubProxiesForDisplay(proxies: List<GithubProxyEntity>): List<GithubProxyEntity> =
    proxies.sortedWith(
        compareBy<GithubProxyEntity> { if (it.latencyMs != null) 0 else 1 }
            .thenBy { it.latencyMs ?: Long.MAX_VALUE }
            .thenBy { it.id },
    )

/**
 * 当前生效代理：优先沿用用户上次选择（且仍在列表中），否则取最快可达项，再否则取列表第一项；
 * 列表为空返回 null。
 */
fun resolveSelectedProxyPrefix(
    proxies: List<GithubProxyEntity>,
    selectedPrefix: String?,
): String? {
    val selected = selectedPrefix?.trim().orEmpty()
    if (selected.isNotEmpty() && proxies.any { it.prefix.equals(selected, ignoreCase = true) }) {
        return proxies.first { it.prefix.equals(selected, ignoreCase = true) }.prefix
    }
    val sorted = sortGithubProxiesForDisplay(proxies)
    return sorted.firstOrNull { it.latencyMs != null }?.prefix ?: sorted.firstOrNull()?.prefix
}

/**
 * Release 列表拉取候选地址：当前选中代理 → 其余可达代理（按响应时间升序）→ 直连，去重。
 * 未测出可达（latencyMs 为 null）的地址不参与候选，避免不可达代理拖慢检查。
 */
fun releaseRequestUrls(
    url: String,
    proxies: List<GithubProxyEntity>,
    selectedPrefix: String?,
): List<String> {
    val direct = url.trim()
    if (direct.isEmpty()) return emptyList()
    if (proxies.any { direct.startsWith(it.prefix, ignoreCase = true) }) return listOf(direct)
    val result = LinkedHashSet<String>()
    val selected = selectedPrefix?.trim().orEmpty()
    proxies.firstOrNull { it.prefix.equals(selected, ignoreCase = true) }
        ?.let { result.add(buildGithubProxyUrl(it.prefix, direct)) }
    sortGithubProxiesForDisplay(proxies)
        .filter { it.latencyMs != null && !it.prefix.equals(selected, ignoreCase = true) }
        .forEach { result.add(buildGithubProxyUrl(it.prefix, direct)) }
    result.add(direct)
    return result.toList()
}

/** 自动测速是否需要执行：从未测速或距上次测速已满 1 小时（每个地址各自按 testedAt 判断）。 */
fun GithubProxyEntity.needsAutoTest(nowMillis: Long): Boolean {
    val tested = testedAt ?: return true
    return nowMillis - tested >= PROXY_AUTO_TEST_INTERVAL_MS
}

/**
 * 对单个代理测速：连续发起 [attempts] 次 GET（单次超时 [timeoutMs]），
 * 成功次数不少于 [minSuccess] 时返回成功次数的平均毫秒数，否则返回 null（不可达）。
 */
suspend fun measureGithubProxyLatency(
    client: OkHttpClient,
    prefix: String,
    attempts: Int = PROXY_TEST_ATTEMPTS,
    minSuccess: Int = PROXY_TEST_MIN_SUCCESS,
    timeoutMs: Long = PROXY_TEST_TIMEOUT_MS,
    nowNanos: () -> Long = { System.nanoTime() },
): Long? = withContext(Dispatchers.IO) {
    val probeClient = client.newBuilder()
        .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()
    val target = buildGithubProxyUrl(prefix, GITHUB_PROXY_TEST_URL)
    var success = 0
    var totalNanos = 0L
    repeat(attempts) {
        val start = nowNanos()
        val ok = runCatching {
            val request = Request.Builder()
                .url(target)
                .header("Accept", "application/json")
                .get()
                .build()
            probeClient.newCall(request).execute().use { response -> response.isSuccessful }
        }.getOrDefault(false)
        if (ok) {
            success++
            totalNanos += (nowNanos() - start).coerceAtLeast(0L)
        }
    }
    if (success >= minSuccess) totalNanos / success / 1_000_000L else null
}