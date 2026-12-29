package com.nga.next.ui.settings

import com.nga.next.data.CacheRepository
import com.nga.next.database.GithubProxyEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 版本升级（B7.4）与启动静默检查（B1.9）的纯逻辑层。
 *
 * 仓库来源说明：本机旧 nga-kot 副本（`<本地源码>\android\nga-kot`）当前不存在，
 * owner/repo 取本项目实际发布仓库 `AgMonk/NGA-Next`——依据 web-vite
 * `src/views/InstallView.vue` 的 `RELEASE_ASSET`（`github.com/AgMonk/NGA-Next`），
 * 与开发计划 §14.10 发布链路 Secrets 中 `-R AgMonk/NGA-Next` 一致。
 *
 * 网络访问沿用仓库内既有 GitHub 加速方式（`NGA-WEB-VITE/src/views/InstallView.vue`、
 * `deploy-auto.ps1`、`installer/install.ps1.template` 的默认代理前缀 `https://v4.gh-proxy.org/`）：
 * 请求与下载均**代理优先、直连兜底**。
 *
 * 本文件不做任何自动下载 / 安装 / 写文件；网络只发 GET，下载按钮由界面交给系统下载服务。
 */

/** GitHub Release 资产条目（挑 APK 与展示下载次数需要的字段）。 */
@Serializable
data class GithubAsset(
    val name: String? = null,
    @SerialName("browser_download_url")
    val browserDownloadUrl: String? = null,
    /** 该资产被下载的次数（GitHub 累计值，随接口返回；旧数据/缺字段时为 null）。 */
    @SerialName("download_count")
    val downloadCount: Int? = null,
)

/**
 * GitHub Release 条目。
 *
 * @property tagName 版本 tag（如 `v0.2.0` / `0.2.0-beta`）
 * @property name Release 标题（可能为空，展示时回退 tagName）
 * @property body 更新说明正文（GitHub Release 的 Markdown 原文，更新页按 Markdown 渲染）
 * @property htmlUrl Release 页面地址（「在浏览器打开」用）
 * @property apkAsset 从 [assets] 里挑出的 `.apk` 资产；没有 APK 资产时为 null
 * @property apkAssetUrl 从 [assets] 里挑出的 `.apk` 下载地址；没有 APK 资产时为 null
 * @property apkDownloadCount [apkAsset] 的下载次数；没有资产或缺字段时为 null
 * @property publishedAt 发布时间（ISO 8601 字符串，原始值；展示请用 [formatReleaseTime] 转系统时区）
 */
@Serializable
data class GithubRelease(
    @SerialName("tag_name")
    val tagName: String? = null,
    @SerialName("name")
    val name: String? = null,
    @SerialName("body")
    val body: String? = null,
    @SerialName("html_url")
    val htmlUrl: String? = null,
    val assets: List<GithubAsset> = emptyList(),
    @SerialName("published_at")
    val publishedAt: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
) {
    /** 挑扩展名 `.apk` 的资产（按文件名或下载 URL 后缀判断，大小写不敏感）；挑不到返回 null。 */
    val apkAsset: GithubAsset?
        get() = assets.firstOrNull { asset ->
            asset.name?.endsWith(".apk", ignoreCase = true) == true ||
                asset.browserDownloadUrl?.endsWith(".apk", ignoreCase = true) == true
        }

    /** APK 资产的下载地址；挑不到返回 null。 */
    val apkAssetUrl: String?
        get() = apkAsset?.browserDownloadUrl

    /** APK 资产的下载次数；没有 APK 资产或接口未返回该字段时为 null。 */
    val apkDownloadCount: Int?
        get() = apkAsset?.downloadCount
}

/** 更新页发布时间展示格式：系统时区下的 `yyyy-MM-dd HH:mm`。 */
private val RELEASE_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/**
 * GitHub `published_at`（ISO 8601，如 `2026-12-15T10:00:00Z`）→ 当前系统时区 `yyyy-MM-dd HH:mm`。
 *
 * GitHub 返回的是 UTC 时刻（`Z` 后缀），直接展示会比本地时间早 8 小时；这里统一换算到
 * [zone]（默认 [ZoneId.systemDefault]，即设备当前系统时区）后再格式化。
 * 空串 / null 返回 null（调用方不渲染该行）；无法解析的非标准串原样返回，既不崩也不丢信息。
 *
 * @param publishedAt 接口返回的 ISO 8601 时间串
 * @param zone 目标时区（单测注入用，默认系统时区）
 */
fun formatReleaseTime(
    publishedAt: String?,
    zone: ZoneId = ZoneId.systemDefault(),
): String? {
    val raw = publishedAt?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return runCatching {
        OffsetDateTime.parse(raw).atZoneSameInstant(zone).format(RELEASE_TIME_FORMATTER)
    }.getOrDefault(raw)
}

/** 容错 JSON 配置：忽略未知字段、宽松解析、缺失值给默认，和仓库内其它解析器口径一致。 */
internal val releaseJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    encodeDefaults = true
}

/**
 * 容错解析 GitHub Release JSON。
 *
 * 字段缺失 / 空串 / 非 JSON 一律返回 null，不抛异常；`tag_name` 缺失或空白视为无效条目。
 */
fun parseRelease(json: String, jsonDecoder: Json = releaseJson): GithubRelease? = runCatching {
    val release = jsonDecoder.decodeFromString(GithubRelease.serializer(), json)
    if (release.tagName.isNullOrBlank()) null else release
}.getOrNull()

/** 正式版最多展示最近 5 个 Release。 */
const val STABLE_RELEASE_LIMIT = 5

/** 开发版最多展示最近 5 个预发布 Release（与正式版一致）。 */
const val DEV_RELEASE_LIMIT = 5

/**
 * 从 GitHub `/releases` 列表 JSON 里挑出最近的 Android 正式版：
 * 非草稿、非预发布、tag 以 [ANDROID_STABLE_TAG_PREFIX] 开头（列表已按创建时间倒序），
 * 按原顺序最多取 [limit] 个（默认 [STABLE_RELEASE_LIMIT]）。
 *
 * 仓库里同时存在 `web-*` 等其他产品的正式 Release，不能直接用 `releases/latest`
 * （它按创建时间取全仓库最新正式版，Web 发版后会指向 Web 的 zip 包）。
 * 非法 JSON 返回空列表。
 */
fun parseStableReleases(
    json: String,
    jsonDecoder: Json = releaseJson,
    limit: Int = STABLE_RELEASE_LIMIT,
): List<GithubRelease> = runCatching {
    val releases = jsonDecoder.decodeFromString(ListSerializer(GithubRelease.serializer()), json)
    releases.asSequence()
        .filter { !it.draft && !it.prerelease && it.tagName.isAndroidStableTag() }
        .take(limit.coerceAtLeast(0))
        .toList()
}.getOrDefault(emptyList())

/** 最新一个 Android 正式版；兼容旧调用口径。 */
fun parseLatestStableRelease(json: String, jsonDecoder: Json = releaseJson): GithubRelease? =
    parseStableReleases(json, jsonDecoder, limit = 1).firstOrNull()

private fun String?.isAndroidStableTag(): Boolean =
    !isNullOrBlank() && trim().startsWith(ANDROID_STABLE_TAG_PREFIX, ignoreCase = true)

/**
 * 从 GitHub `/releases` 列表 JSON 里挑出最近的 Android 开发版：
 * 非草稿、预发布、tag 为 `android-jpc-dev-yyyyMMdd-HHmmss`（按列表返回顺序，最新在前），
 * 最多取 [limit] 个（默认 [DEV_RELEASE_LIMIT]）。非法 JSON 返回空列表。
 */
fun parseDevReleases(
    json: String,
    jsonDecoder: Json = releaseJson,
    limit: Int = DEV_RELEASE_LIMIT,
): List<GithubRelease> = runCatching {
    val releases = jsonDecoder.decodeFromString(ListSerializer(GithubRelease.serializer()), json)
    releases.asSequence()
        .filter { !it.draft && it.prerelease && it.tagName.isAndroidDevTag() }
        .take(limit.coerceAtLeast(0))
        .toList()
}.getOrDefault(emptyList())

private val androidDevTagRegex = Regex("^android-jpc-dev-\\d{8}-\\d{6}$")

private fun String?.isAndroidDevTag(): Boolean =
    !isNullOrBlank() && androidDevTagRegex.matches(trim())

private val versionCoreRegex = Regex("\\d+(?:\\.\\d+)*")

/** 解析后的版本号：数字段列表 + 预发布后缀；非法串按 0 处理，保证不崩。 */
private data class ParsedVersion(
    val core: List<Int>,
    val suffix: String,
    val isRelease: Boolean,
    /** 原串里是否含数字段；`latest` / `beta` 这类纯文字不是版本号，不能参与新旧判定。 */
    val hasDigits: Boolean,
)

private fun parseVersion(raw: String): ParsedVersion {
    val trimmed = raw.trim().lowercase().removePrefix("v")
    // 先去掉构建元数据（+...），再定位第一段数字版本：
    // - `v1.2.0` / `1.2.10-beta` / `1.2` 仍按原口径解析；
    // - 带产品前缀且含连字符的 tag（如 `android-jpc-v0.1.0`）提取出 `0.1.0`，
    //   不能按第一个 '-' 切（否则核心段变成 `android`，永远判不出新版本）；
    // - 找不到数字段（`latest`、`android-jpc-dev`、空串）保持 hasDigits=false，不误判更新。
    val withoutBuild = trimmed.substringBefore('+')
    val match = versionCoreRegex.find(withoutBuild)
        ?: return ParsedVersion(emptyList(), "", true, hasDigits = false)
    val core = match.value.split('.').map { it.toIntOrNull() ?: 0 }
    val rest = withoutBuild.substring(match.range.last + 1)
    val suffix = if (rest.startsWith('-')) rest.removePrefix("-") else ""
    return ParsedVersion(core, suffix, suffix.isBlank(), hasDigits = true)
}

/**
 * 语义化版本比较。
 *
 * - 忽略 `v` / `V` 前缀；按 `.` 分段逐段比较数字，缺失段按 0 补；
 * - `1.2.10 > 1.2.9`（数字段按数值比，不按字符串比）；
 * - `-beta` / `-debug` 之类后缀视为**预发布**：同核心版本下正式版 > 预发布版；
 * - 非版本串（如 `latest`、空串）不崩，数字段按 0 参与比较。
 *
 * @return 正数表示 a > b，负数表示 a < b，0 表示相等
 */
fun compareVersions(a: String, b: String): Int {
    val pa = parseVersion(a)
    val pb = parseVersion(b)
    val size = maxOf(pa.core.size, pb.core.size)
    for (i in 0 until size) {
        val x = pa.core.getOrElse(i) { 0 }
        val y = pb.core.getOrElse(i) { 0 }
        if (x != y) return x.compareTo(y)
    }
    // 同核心：正式版（无后缀）高于预发布版（有后缀）。
    val releaseCmp = pa.isRelease.compareTo(pb.isRelease)
    if (releaseCmp != 0) return releaseCmp
    return pa.suffix.compareTo(pb.suffix)
}

/**
 * 远端版本是否比本地新；版本串非法 / 相等时返回 false，不误判为「有新版本」。
 *
 * 「非法」= 任一侧没有数字段（`latest`、空串、`main` 之类）。这类串按 [compareVersions] 会
 * 当成 `0` 去比，反而可能把 `0.1.0` 判成「比最新版新」，所以这里先拦掉。
 */
fun isNewer(latestTag: String, currentVersion: String): Boolean {
    // 开发版 tag（android-jpc-dev / android-jpc-dev-yyyyMMdd-HHmmss）里的时间戳数字不能参与版本比较
    if (latestTag.trim().startsWith("android-jpc-dev", ignoreCase = true)) return false
    if (!parseVersion(latestTag).hasDigits || !parseVersion(currentVersion).hasDigits) return false
    return compareVersions(latestTag, currentVersion) > 0
}

/**
 * 当前安装的是否为开发版（`-debug` / `-dev` 等预发布后缀，或 Debug 构建的 `versionName`）。
 * 开发版不推送正式版更新提醒，但设置-更新页仍可手动查看正式版列表。
 */
fun isDevVersion(versionName: String): Boolean {
    val parsed = parseVersion(versionName)
    return parsed.hasDigits && !parsed.isRelease
}

/** 版本升级页正式版通道的终态：最多 [STABLE_RELEASE_LIMIT] 个最近 Android 正式版。 */
sealed interface ReleaseCheck {
    /**
     * 查询成功（或命中缓存）。
     *
     * @property releases 最近的 Android 正式 Release 列表，按 GitHub 返回顺序（最新在前），最多 5 个；可为空
     * @property currentVersion 当前应用版本名
     */
    data class Releases(
        val currentVersion: String,
        val releases: List<GithubRelease>,
    ) : ReleaseCheck {
        /** 当前不是开发版，且最新正式版版本号高于本地版本时才算可更新提醒。 */
        val hasUpdate: Boolean
            get() = !isDevVersion(currentVersion) &&
                releases.firstOrNull()?.let { isNewer(it.tagName.orEmpty(), currentVersion) } == true
    }

    /** 网络 / 解析失败，可重试。 */
    object Failed : ReleaseCheck
}

/** 开发版（预发布）检查终态；开发版不做版本号比较，存在即可下载，最多 [DEV_RELEASE_LIMIT] 个。 */
sealed interface DevReleaseCheck {
    /** 仓库里存在开发版 Release 列表，按 GitHub 返回顺序（最新在前），最多 5 个。 */
    data class Releases(val releases: List<GithubRelease>) : DevReleaseCheck

    /** 还没发布过符合 tag 规则的开发版。 */
    object NotFound : DevReleaseCheck

    /** 网络 / 解析失败，可重试。 */
    object Failed : DevReleaseCheck
}

/** 单次候选地址的请求结果（用于代理→直连逐个回退）。 */
private sealed interface ReleaseFetch {
    /**
     * 成功；[json] 保留服务端原文，供 `cache_entry` 落缓存（命中时用同一份解析器再还原，
     * 避免给 sealed 结果类型另造一套序列化）。
     */
    data class Success(val releases: List<GithubRelease>, val json: String) : ReleaseFetch
    /** 接口成功但列表里没有符合条件的 Release（如还没有 Android 正式版）。 */
    object Empty : ReleaseFetch
    object NotFound : ReleaseFetch
    object Failure : ReleaseFetch
}

/** 响应体提取结果：找到目标 Release / 接口成功但无目标条目 / 解析不出。 */
private sealed interface ExtractResult {
    data class Found(val releases: List<GithubRelease>, val json: String) : ExtractResult
    object Empty : ExtractResult
    object Invalid : ExtractResult
}

/**
 * 从 `/releases` 列表 JSON 里提取最近最多 [STABLE_RELEASE_LIMIT] 个 Android 正式版；
 * 缓存落筛选后的 Release 数组 JSON（只存最多 5 条，避免整页 30 条占空间）。
 */
private fun extractStableReleases(body: String): ExtractResult {
    val releases = parseStableReleases(body)
    if (releases.isEmpty()) return ExtractResult.Empty
    val json = releaseJson.encodeToString(ListSerializer(GithubRelease.serializer()), releases)
    return ExtractResult.Found(releases, json)
}

/** 从 `/releases` 列表 JSON 里提取最近最多 [DEV_RELEASE_LIMIT] 个 Android 开发版。 */
private fun extractDevReleases(body: String): ExtractResult {
    val releases = parseDevReleases(body)
    if (releases.isEmpty()) return ExtractResult.Empty
    val json = releaseJson.encodeToString(ListSerializer(GithubRelease.serializer()), releases)
    return ExtractResult.Found(releases, json)
}

/**
 * 依次尝试候选地址拉取并解析 Release JSON：成功即返回；
 * 全部失败时，优先归为 [ReleaseFetch.Empty]（有候选成功解析但没有目标条目），
 * 其次 [ReleaseFetch.NotFound]（有候选返回过 404），否则 [ReleaseFetch.Failure]。
 */
private fun fetchRelease(
    client: OkHttpClient,
    urls: List<String>,
    extract: (String) -> ExtractResult,
): ReleaseFetch {
    var sawEmpty = false
    var sawNotFound = false
    for (url in urls) {
        val outcome = runCatching {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                when {
                    response.code == 404 -> ReleaseFetch.NotFound
                    !response.isSuccessful -> ReleaseFetch.Failure
                    else -> when (val parsed = extract(response.body.string())) {
                        is ExtractResult.Found -> ReleaseFetch.Success(parsed.releases, parsed.json)
                        ExtractResult.Empty -> ReleaseFetch.Empty
                        ExtractResult.Invalid -> ReleaseFetch.Failure
                    }
                }
            }
        }.getOrElse { ReleaseFetch.Failure }
        when (outcome) {
            is ReleaseFetch.Success -> return outcome
            ReleaseFetch.Empty -> sawEmpty = true
            ReleaseFetch.NotFound -> sawNotFound = true
            ReleaseFetch.Failure -> Unit
        }
    }
    return when {
        sawEmpty -> ReleaseFetch.Empty
        sawNotFound -> ReleaseFetch.NotFound
        else -> ReleaseFetch.Failure
    }
}

/**
 * 更新检查结果的缓存口径：与主题列表 / 用户信息共用同一张 `cache_entry`，
 * 但单独分区（scope=`release`），在设置-缓存里归入「通用缓存」统计与清空范围。
 *
 * 为什么 6 小时：GitHub 正式版 Release 不会分钟级变化，页面来回切换不该每次都打一次
 * `api.github.com`（未登录时每小时只有 60 次额度）；6 小时既够用，也能保证一天内
 * 至少看到两轮更新。手动「刷新」用 `force = true` 绕过读取，不受 TTL 限制。
 */
const val RELEASE_CACHE_SCOPE = "release"

/** 更新检查结果缓存时长：6 小时。 */
const val RELEASE_CACHE_TTL_MILLIS = 6 * 60 * 60 * 1000L

/** 正式版缓存键带本地版本：升级装包后本地版本变了，旧判定不能复用；v4 = 新增资产下载次数（download_count），旧缓存无该字段需回源。 */
internal fun stableReleaseCacheKey(currentVersion: String): String = "release:stable:v4:$currentVersion"

/** 开发版缓存键；v3 = 改为 `/releases` 列表筛选最近最多 5 个 `android-jpc-dev-yyyyMMdd-HHmmss`。 */
internal const val DEV_RELEASE_CACHE_KEY = "release:dev:v3"

/** 版本比较的判定口径（缓存的 Release 列表也要走同一套，保证命中与回源结果一致）。 */
private fun judgeStable(releases: List<GithubRelease>, currentVersion: String): ReleaseCheck =
    ReleaseCheck.Releases(currentVersion, releases)

/**
 * 拉取最近最多 [STABLE_RELEASE_LIMIT] 个 Android 正式版 Release（升级页「检查更新 / 重试」用）。
 *
 * GET GitHub `releases` 列表（代理优先、直连兜底），按原顺序取非草稿、非预发布且 tag 以
 * [ANDROID_STABLE_TAG_PREFIX] 开头的条目最多 5 个；不用 `releases/latest`，因为仓库同时有
 * `web-*` 正式 Release，Web 发版后 `latest` 会指向 Web。任何异常都收敛成 [ReleaseCheck.Failed]。
 * 复用既有 OkHttp 客户端（建议 `AppContainer.clients.thirdParty`，第三方 30s 超时档），不新增依赖。
 *
 * @param cache 传 `AppContainer.cacheRepository` 即启用 6 小时缓存（scope=`release`）；
 *   命中直接用缓存列表重新判定，不打网络。失败 / 解析不出不写缓存，避免把一次网络抖动固化 6 小时。
 * @param force 手动刷新：跳过缓存读取，仍把新结果写回缓存
 * @param now 时钟（单测注入，TTL 边界由此判定）
 */
suspend fun checkRelease(
    client: OkHttpClient,
    currentVersion: String,
    cache: CacheRepository? = null,
    force: Boolean = false,
    now: () -> Long = { System.currentTimeMillis() },
    proxies: List<GithubProxyEntity> = emptyList(),
    selectedProxyPrefix: String? = null,
): ReleaseCheck = withContext(Dispatchers.IO) {
    val key = stableReleaseCacheKey(currentVersion)
    if (!force && cache != null) {
        val cached = cache.getEntry(key, RELEASE_CACHE_SCOPE, now = now())?.payload
        val releases = cached?.let { parseStableReleases(it) }.orEmpty()
        if (releases.isNotEmpty()) return@withContext judgeStable(releases, currentVersion)
        // 坏行（比如老口径写入的单条 JSON）清掉，别一直占着位置又命中不了。
        if (cached != null) cache.invalidate(key)
    }
    when (
        val outcome = fetchRelease(
            client,
            if (proxies.isEmpty()) {
                gitHubRequestUrls(STABLE_RELEASES_URL)
            } else {
                releaseRequestUrls(STABLE_RELEASES_URL, proxies, selectedProxyPrefix)
            },
            ::extractStableReleases,
        )
    ) {
        is ReleaseFetch.Success -> {
            cache?.put(
                key = key,
                scope = RELEASE_CACHE_SCOPE,
                payload = outcome.json,
                ttlMillis = RELEASE_CACHE_TTL_MILLIS,
                now = now(),
            )
            judgeStable(outcome.releases, currentVersion)
        }
        // 仓库里还没有 Android 正式版：返回空列表，不当成网络失败
        ReleaseFetch.Empty -> ReleaseCheck.Releases(currentVersion, emptyList())
        ReleaseFetch.NotFound, ReleaseFetch.Failure -> ReleaseCheck.Failed
    }
}

/**
 * 拉取最近最多 [DEV_RELEASE_LIMIT] 个开发版 Release（预发布，tag 形如 `android-jpc-dev-yyyyMMdd-HHmmss`）。
 *
 * 与正式版一样拉 `/releases` 列表再按 tag/预发布条件筛选；代理优先、直连兜底。
 * 列表里没有符合条件的开发版返回 [DevReleaseCheck.NotFound]，
 * 其它网络 / 解析失败返回 [DevReleaseCheck.Failed]。
 *
 * @param cache 同 [checkRelease]：命中 6 小时缓存不打网络；无结果不写缓存，并清掉旧缓存
 *   （刚发布的开发版不应被旧条目挡住）
 * @param force 手动刷新：跳过缓存读取
 */
suspend fun checkDevRelease(
    client: OkHttpClient,
    cache: CacheRepository? = null,
    force: Boolean = false,
    now: () -> Long = { System.currentTimeMillis() },
    proxies: List<GithubProxyEntity> = emptyList(),
    selectedProxyPrefix: String? = null,
): DevReleaseCheck = withContext(Dispatchers.IO) {
    if (!force && cache != null) {
        val cached = cache.getEntry(DEV_RELEASE_CACHE_KEY, RELEASE_CACHE_SCOPE, now = now())?.payload
        val releases = cached?.let { parseDevReleases(it) }.orEmpty()
        if (releases.isNotEmpty()) return@withContext DevReleaseCheck.Releases(releases)
        if (cached != null) cache.invalidate(DEV_RELEASE_CACHE_KEY)
    }
    when (
        val outcome = fetchRelease(
            client,
            if (proxies.isEmpty()) {
                gitHubRequestUrls(DEV_RELEASES_URL)
            } else {
                releaseRequestUrls(DEV_RELEASES_URL, proxies, selectedProxyPrefix)
            },
            ::extractDevReleases,
        )
    ) {
        is ReleaseFetch.Success -> {
            cache?.put(
                key = DEV_RELEASE_CACHE_KEY,
                scope = RELEASE_CACHE_SCOPE,
                payload = outcome.json,
                ttlMillis = RELEASE_CACHE_TTL_MILLIS,
                now = now(),
            )
            DevReleaseCheck.Releases(outcome.releases)
        }
        ReleaseFetch.NotFound, ReleaseFetch.Empty -> {
            cache?.invalidate(DEV_RELEASE_CACHE_KEY)
            DevReleaseCheck.NotFound
        }
        ReleaseFetch.Failure -> DevReleaseCheck.Failed
    }
}

/**
 * 启动静默检查（B1.9）：供主控在应用启动时调用。
 *
 * 行为约定：**不弹窗、不下载、不安装**；当前为开发版时直接返回 null（不推送正式版更新提醒，
 * 也不发起网络请求）；网络失败 / 超时 / 解析失败 / 已是最新一律返回 null，
 * 只有「当前为正式版且远端版本确实更新」时才返回解析后的 [GithubRelease]。
 * 主控拿到结果后自行决定提示方式。只检查正式版（Android 正式 Release 列表，见 [STABLE_RELEASES_URL]），
 * 开发版由用户在「设置 → 更新」里手动切换查看。
 *
 * @param client 复用既有 OkHttp 客户端（建议 `AppContainer.clients.thirdParty`）
 * @param currentVersion 当前应用版本名（`BuildConfig.VERSION_NAME`）
 */
suspend fun checkOnStartup(
    client: OkHttpClient,
    currentVersion: String,
    proxies: List<GithubProxyEntity> = emptyList(),
    selectedProxyPrefix: String? = null,
): GithubRelease? {
    if (isDevVersion(currentVersion)) return null
    return when (
        val result = checkRelease(
            client = client,
            currentVersion = currentVersion,
            proxies = proxies,
            selectedProxyPrefix = selectedProxyPrefix,
        )
    ) {
        is ReleaseCheck.Releases -> if (result.hasUpdate) result.releases.firstOrNull() else null
        ReleaseCheck.Failed -> null
    }
}

/**
 * 仓库内既有 GitHub 加速代理前缀（与 `NGA-WEB-VITE/src/views/InstallView.vue` 的
 * `PROXY_PREFIX`、`deploy/deploy-auto.ps1` 的 `$GitHubProxy` 默认值保持一致）。
 * 用法：`前缀 + 完整 GitHub 地址`，API 与 Release 资产下载均支持；失败回退直连。
 */
const val GITHUB_PROXY_PREFIX = "https://v4.gh-proxy.org/"

/** GitHub 地址 → 代理地址（空串原样返回；已带代理前缀的不重复拼接）。 */
fun toGitHubProxyUrl(url: String): String {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return trimmed
    if (trimmed.startsWith(GITHUB_PROXY_PREFIX, ignoreCase = true)) return trimmed
    return GITHUB_PROXY_PREFIX + trimmed
}

/**
 * 请求候选地址：**代理优先、直连兜底**（去重）。
 * 空串返回空列表；已是代理地址的只返回自身。
 */
fun gitHubRequestUrls(url: String): List<String> {
    val direct = url.trim()
    if (direct.isEmpty()) return emptyList()
    if (direct.startsWith(GITHUB_PROXY_PREFIX, ignoreCase = true)) return listOf(direct)
    return listOf(GITHUB_PROXY_PREFIX + direct, direct)
}

/** GitHub API 仓库前缀；owner/repo 来源见文件头注释。 */
internal const val GITHUB_REPO_OWNER = "AgMonk"
internal const val GITHUB_REPO_NAME = "NGA-Next"
internal const val GITHUB_API_REPO_URL =
    "https://api.github.com/repos/$GITHUB_REPO_OWNER/$GITHUB_REPO_NAME"

/** Android 正式版 tag 前缀（`android-jpc-v<versionName>`，由 workflow 发布）。 */
internal const val ANDROID_STABLE_TAG_PREFIX = "android-jpc-v"

/** Android 正式版：拉取 Release 列表后按前缀/正式版条件筛选（避免拿到 Web 的正式 Release）。 */
internal const val STABLE_RELEASES_URL = "$GITHUB_API_REPO_URL/releases?per_page=30"

/** Android 开发版 tag 前缀（`android-jpc-dev-<yyyyMMdd-HHmmss>`，由 workflow 发布）。 */
internal const val DEV_RELEASE_TAG_PREFIX = "android-jpc-dev-"

/** Android 开发版：与正式版一样拉 Release 列表，按预发布 + 时间戳 tag 筛选。 */
internal const val DEV_RELEASES_URL = "$GITHUB_API_REPO_URL/releases?per_page=30"
