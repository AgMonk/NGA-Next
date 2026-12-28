package com.nga.next.ui.bbcode

import java.net.URI
import com.nga.bbscode.decodeHtmlEntities

/**
 * 站内链接识别（16.8）：把 `bbs.nga.cn/read.php?tid=…` 这类地址还原成可路由的目标。
 *
 * 为什么要有这一层：正文里的链接几乎都是**站内绝对地址**——`[url]`、裸链接、引用块里的
 * `read.php?pid=` 都算。如果统一丢给外部浏览器，用户会在浏览器和 App 之间来回跳。
 * 这里只做**纯解析**（不碰 Compose、不碰路由表），解析结果交给宿主决定怎么跳；
 * 解析不出来就返回 null，按外链处理。
 *
 * 覆盖范围（实测最常出现在正文里的四种）：
 * - `read.php?tid=N` / `read.php?tid=N&pid=P` / `read.php?pid=P`（老帖只带 pid）
 * - `thread.php?fid=N`（版面）、`thread.php?stid=N`（合集，fid 取 `-stid` 镜像）
 * - `nuke.php?func=ucp&uid=N`、`nuke.php?__lib=ucp&uid=N`、`space.php?uid=N`（用户）
 *
 * 这些脚本**不带域名**的站内相对形态（`/thread.php?fid=…`、`./read.php?…`、`read.php?…`）
 * 同样识别：画像分析导出的 `[url=]` 就是这种写法（2026-12-18 口径）。
 *
 * 域名白名单按后缀匹配：`bbs.nga.cn` / `nga.178.com` / `bbs.ngacn.cc` 等都算站内。
 * 形态判定只看第一个路径段，**不解析 fragment**（`#pidAnchor` 之类忽略）。
 */
sealed interface NgaRoute {
    /** 主题：带 pid 表示要定位到某楼（`tid` 可能为空——老帖 `read.php?pid=` 不带 tid）。 */
    data class Topic(val tid: Long, val pid: Long? = null) : NgaRoute

    /** 只有 pid（`read.php?pid=` 且没有 tid）：交给宿主按当前主题尝试定位。 */
    data class Floor(val pid: Long) : NgaRoute

    /** 版面；[stid] 非空表示合集（`thread.php?stid=…`），此时 [fid] 取合集镜像 `-stid`。 */
    data class Forum(val fid: Long, val stid: Long? = null) : NgaRoute

    /** 用户中心。 */
    data class User(val uid: Long) : NgaRoute
}

object NgaUrlRoutes {

    /** 站内域名后缀（含 178 系与历史域名；`img*.nga.cn` 是图床，不在此列）。 */
    private val INTERNAL_HOSTS = listOf(
        "bbs.nga.cn", "nga.178.com", "bbs.ngacn.cc", "ngacn.cc", "bbs.nga.178.com",
        "nga.donews.com", "bbs.nga.donews.com", "ngabbs.com", "bbs.ngabbs.com",
    )

    /** 正文里可能出现的短链域名（`b23.tv` 之类）不算站内，交给宿主。 */
    fun parse(url: String?): NgaRoute? {
        val raw = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        // 链接在正文里常被二次转义：query 分隔符 `&` 落下来是 `&amp;`，不先还原的话
        // `URI()` 会把 `amp;uid` 当成 query 键，解析直接落空。
        val text = unescapeHtml(raw)
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        val host = uri.host?.lowercase()
        // 没有 host 的**站内相对形态**也要认：`/read.php?tid=…`、`./read.php?…`、`read.php?…`
        // （画像分析导出的 `[url=]` 就是这种不带域名的写法，2026-12-18 补齐；
        // 只放行官方入口脚本，其它无域名地址仍按外链处理）。
        val siteRelative = host == null && SITE_RELATIVE.containsMatchIn(text)
        if (!siteRelative && (host == null || !isInternalHost(host))) return null

        val path = uri.path.orEmpty().substringAfterLast('/').lowercase()
        val query = parseQuery(uri.rawQuery)

        return when (path) {
            "read.php" -> {
                val tid = query["tid"]?.toLongOrNull()?.takeIf { it > 0 }
                val pid = query["pid"]?.toLongOrNull()?.takeIf { it > 0 }
                when {
                    tid != null -> NgaRoute.Topic(tid, pid)
                    pid != null -> NgaRoute.Floor(pid)
                    else -> null
                }
            }
            // NGA 版面号有负数（`-7` 网事杂谈、`-10000004` 个人测试版等），不能只认正数；
            // 只有 `fid=0` 和非数字视为无效。tid/pid 不存在负数，口径仍保持 `> 0`。
            // 合集走 `stid=`（画像分析导出的 `[url=/thread.php?stid=…]` 就是这种）：
            // 官方合集在 fid 维度上镜像成 `-stid`，宿主拿 stid 走合集通道、拿 fid 也能落到同一个版。
            "thread.php" -> {
                val stid = query["stid"]?.toLongOrNull()?.takeIf { it > 0 }
                val fid = query["fid"]?.toLongOrNull()?.takeIf { it != 0L }
                when {
                    fid != null -> NgaRoute.Forum(fid, stid)
                    stid != null -> NgaRoute.Forum(fid = -stid, stid = stid)
                    else -> null
                }
            }
            "nuke.php" -> {
                val isUserCenter = query["func"].equals("ucp", true) || query["__lib"].equals("ucp", true)
                if (!isUserCenter) return null
                query["uid"]?.toLongOrNull()?.takeIf { it != 0L }?.let { NgaRoute.User(kotlin.math.abs(it)) }
            }
            "space.php" -> query["uid"]?.toLongOrNull()?.takeIf { it != 0L }
                ?.let { NgaRoute.User(kotlin.math.abs(it)) }
            else -> null
        }
    }

    private fun isInternalHost(host: String): Boolean = INTERNAL_HOSTS.any { host == it || host.endsWith(".$it") }

    /** 站内相对形态：`[/./]read.php?…` 这类官方入口脚本（无域名）。 */
    private val SITE_RELATIVE =
        Regex("""^\.{0,2}/?(?:read|thread|nuke|space|forum)\.php(?:\?|$)""", RegexOption.IGNORE_CASE)

    /** `a=1&b=2` → map（键名小写；同名取第一个）。 */
    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isBlank()) continue
            val key = pair.substringBefore('=').lowercase()
            if (key.isEmpty() || out.containsKey(key)) continue
            out[key] = pair.substringAfter('=', "")
        }
        return out
    }

    /** 还原 URL 里的 HTML 实体：统一委托库内纯函数 [decodeHtmlEntities]。 */
    private fun unescapeHtml(raw: String): String = decodeHtmlEntities(raw)
}
