package com.nga.next.app

import java.net.URI
import java.net.URLDecoder

/**
 * A14 深链解析结果（系统 intent / 分享链接 → 站内路由）。
 *
 * 本文件只做**纯解析**：不碰 Compose、不碰路由表、不依赖 `android.net.Uri`，
 * 保证 JVM 单测无需 Robolectric。解析结果由 MainActivity / NgaAppRoot 消费成具体页面。
 */
sealed interface DeepLinkTarget {

    /**
     * 主题正文。
     *
     * @property tid 主题 ID（必须 > 0）。
     * @property page 指定页码（null = 从第 1 页开始；<= 0 的非法值按 null 处理）。
     * @property pid 楼层定位（null = 不定位；<= 0 的非法值按 null 处理）；
     *   来源可以是 query `pid=P`，也可以是 fragment `#pidP`。
     */
    data class Topic(
        val tid: Long,
        val page: Int? = null,
        val pid: Long? = null,
    ) : DeepLinkTarget

    /**
     * 版面列表。
     *
     * @property fid 版面 ID。NGA 版面号存在负数（`-7` 网事杂谈、`-10000004` 个人测试版），
     *   口径与站内链接改写一致：**非 0 即合法**，仅 `0` / 非数字视为无效。
     * @property stid 合集 ID（null = 普通版面；<= 0 的非法值按 null 处理）。
     */
    data class Forum(
        val fid: Long,
        val stid: Long? = null,
    ) : DeepLinkTarget

    /** 站内提醒消息页；提醒通知点击走 `nga://notices`。 */
    data object Notices : DeepLinkTarget

    /** 回复历史页；回复历史任务失败通知点击走 `nga://reply-history`。 */
    data object ReplyHistory : DeepLinkTarget
}

/**
 * 解析一条深链文本（intent `dataString` / 分享链接 / 正文相对路径）。
 *
 * **支持形态**
 * - `https://<host>/read.php?tid=123[&page=N][&pid=P][#pidP]`
 * - `http(s)://<host>/thread.php?fid=650[&stid=...]`
 * - `nga://topic/<tid>`、`nga://forum/<fid>`、`nga://notices`
 * - 相对路径 `/read.php?tid=...`、`/thread.php?fid=...`（无 host，直接按站内地址解析）
 *
 * **host 白名单**（大小写不敏感，含其二级子域）：`bbs.nga.cn` / `ngabbs.com` / `g.nga.cn` / `app.nga.cn`。
 *
 * **无效口径**（一律返回 null）：
 * - null / 空白；scheme 非 `http` / `https` / `nga`；host 不在白名单；
 * - 路径段不是 `read.php` / `thread.php`；缺主参数（tid / fid）；tid <= 0；fid = 0 或非数字；
 * - `thread.php?tid=...` 不属于 A14 范围（thread.php 不是主题正文入口），按无效处理，避免误跳；
 * - 其余无法识别的形态（外链、未知 scheme、畸形 URL）。
 *
 * **可选参数口径**：`page` / `pid` / `stid` 非法（非数字、<= 0）时**忽略该可选参数**，不影响主路由；
 * `to=1` 等无关参数直接忽略；query 与 fragment 里的百分号编码会做 URL 解码。
 */
fun parseDeepLink(raw: String?): DeepLinkTarget? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null

    // 相对路径：/read.php?...[#pidP] 按站内地址解析，不做 host 校验。
    if (text.startsWith('/')) {
        val hashIndex = text.indexOf('#')
        val fragment = if (hashIndex >= 0) text.substring(hashIndex + 1) else null
        val beforeHash = if (hashIndex >= 0) text.substring(0, hashIndex) else text
        val questionIndex = beforeHash.indexOf('?')
        val path = if (questionIndex >= 0) beforeHash.substring(0, questionIndex) else beforeHash
        val query = if (questionIndex >= 0) beforeHash.substring(questionIndex + 1) else null
        return resolvePath(path, query, fragment)
    }

    val uri = runCatching { URI(text) }.getOrNull() ?: return null
    return when (uri.scheme?.lowercase()) {
        "http", "https" -> {
            val host = uri.host?.lowercase() ?: return null
            if (!isWhitelistedHost(host)) return null
            resolvePath(uri.path.orEmpty(), uri.rawQuery, uri.rawFragment)
        }
        "nga" -> resolveNgaScheme(uri)
        else -> null
    }
}

/** `nga://topic/<tid>` / `nga://forum/<fid>` / `nga://notices`；其余段名本期不支持，返回 null。 */
private fun resolveNgaScheme(uri: URI): DeepLinkTarget? {
    val kind = uri.host?.lowercase() ?: return null
    if (kind == "notices") return DeepLinkTarget.Notices
    if (kind == "reply-history") return DeepLinkTarget.ReplyHistory
    val idText = uri.path.trim('/').substringBefore('/')
    val id = idText.toLongOrNull() ?: return null
    return when (kind) {
        "topic" -> if (id > 0L) DeepLinkTarget.Topic(id) else null
        "forum" -> if (id != 0L) DeepLinkTarget.Forum(id) else null
        else -> null
    }
}

/** 按路径段分发到 read.php / thread.php；未知路径段返回 null。 */
private fun resolvePath(path: String, rawQuery: String?, fragment: String?): DeepLinkTarget? {
    val file = path.substringAfterLast('/').lowercase()
    val query = parseQuery(rawQuery)
    return when (file) {
        "read.php" -> {
            val tid = query["tid"]?.toLongOrNull()?.takeIf { it > 0L } ?: return null
            val page = query["page"]?.toIntOrNull()?.takeIf { it > 0 }
            val pid = query["pid"]?.toLongOrNull()?.takeIf { it > 0L } ?: fragmentPid(fragment)
            DeepLinkTarget.Topic(tid, page, pid)
        }
        "thread.php" -> {
            // 带 tid 的 thread.php 不是 A14 范围（主题正文入口是 read.php），按无效处理避免误跳
            if (query["tid"] != null) return null
            val fid = query["fid"]?.toLongOrNull()?.takeIf { it != 0L } ?: return null
            val stid = query["stid"]?.toLongOrNull()?.takeIf { it > 0L }
            DeepLinkTarget.Forum(fid, stid)
        }
        else -> null
    }
}

private fun isWhitelistedHost(host: String): Boolean =
    WHITELIST_HOSTS.any { host == it || host.endsWith(".$it") }

/** `#pid123` → 123；非 `pid` 前缀 / 非法数字 / <= 0 一律 null。 */
private fun fragmentPid(fragment: String?): Long? {
    if (fragment.isNullOrBlank()) return null
    if (!fragment.lowercase().startsWith("pid")) return null
    return fragment.lowercase().removePrefix("pid").toLongOrNull()?.takeIf { it > 0L }
}

/** `a=1&b=2` → map（键名小写、URL 解码；同名取第一个）。 */
private fun parseQuery(rawQuery: String?): Map<String, String> {
    if (rawQuery.isNullOrBlank()) return emptyMap()
    val out = LinkedHashMap<String, String>()
    for (pair in rawQuery.split('&')) {
        if (pair.isBlank()) continue
        val key = pair.substringBefore('=').lowercase()
        if (key.isEmpty() || out.containsKey(key)) continue
        val rawValue = pair.substringAfter('=', "")
        out[key] = runCatching { URLDecoder.decode(rawValue, "UTF-8") }.getOrDefault(rawValue)
    }
    return out
}

/** 深链 host 白名单（大小写不敏感；`ngabbs.com` 同时覆盖 `bbs.ngabbs.com` 等子域）。 */
private val WHITELIST_HOSTS = listOf(
    "bbs.nga.cn",
    "ngabbs.com",
    "g.nga.cn",
    "app.nga.cn",
)
