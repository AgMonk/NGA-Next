package com.nga.next.ui.image

/**
 * NGA 图片地址归一（开发计划 §7 图片管线，任务 8）。
 *
 * 服务端给的图片地址有三种形态，必须分档处理：
 * 1. **相对附件路径**：`[img]./mon_202612/10/xxx.jpg[/img]`，基于 `img.nga.cn/attachments/`
 *    （官方 `bbscode.js` 的 `_ATTACH_BASE_VIEW + '/attachments'`）。基址优先取
 *    `read.php` 的 `__GLOBAL._ATTACH_BASE_VIEW`（实测 `img.nga.cn/attachments`），
 *    拿不到再退回同一常量，避免服务端换域名后整批图裂。
 * 2. **绝对 URL**：站外图床（`http://` 一律升级成 `https://`，Android 9+ 默认禁明文）；
 *    老 178 域名（`img.nga.178.com` / `img4.nga.178.com`）**已全系失效**，统一改写到
 *    `img.nga.cn` / `img4.nga.cn`（见 [LEGACY_HOSTS]）。
 * 3. **旧 web 站的代理前缀**：`/static/attach/x`、`/static/res/x`。客户端没有 nginx，
 *    这类前缀要还原成直连地址；`/static/` 下其它路径一律判为不可用（返回 null）。
 *
 * 与 web-vite `utils/imageUrl.ts` 的 `toDirectUrl` 语义一致，只是没有 `/static/` 代理。
 */
object NgaImageUrl {

    /** 附件/头像基域。 */
    const val ATTACH_ORIGIN = "https://img.nga.cn"

    /** 静态资源基域（表情、徽章、版面图标）。 */
    const val RES_ORIGIN = "https://img4.nga.cn"

    /** `__GLOBAL._ATTACH_BASE_VIEW` 缺失时的兜底。 */
    private const val DEFAULT_BASE = "img.nga.cn/attachments"

    /**
     * 同后端的图床节点：主域 404/超时时轮到下一个重试。
     *
     * **2026-12-14 重测（原「三节点轮换」已作废）**：
     *
     * | 域名 | `/attachments/…` | `/ngabbs/medal/…` | 结论 |
     * |---|---|---|---|
     * | `img.nga.cn` | 200 | 404 | 附件 + 头像后端（唯一可用） |
     * | `img4.nga.cn` | 404 | 200 | `ngabbs/` 静态资源（徽章/表情/换脸） |
     * | `img9.nga.cn` | 连不上 | 连不上 | 已失效 |
     * | `img8/2/3/5/6/7/10/11.nga.cn` | 403 / 404 | — | 别的后端，不是附件 |
     * | `img.nga.178.com`、`img4/img9.nga.178.com` | 连不上 | 连不上 | **全系 178 域名已失效** |
     *
     * 所以候选表里只剩一个真的能出图的节点；[LEGACY_HOSTS] 负责把正文/头像里残留的
     * `*.178.com` 旧地址改写到活域名上，而不是拿旧域名去碰运气。
     */
    private val NODE_HOSTS = listOf("img.nga.cn")

    /**
     * 已失效的老域名 → 活域名。
     *
     * 关注列表/老贴里的头像与附件仍大量是 `img.nga.178.com`、`img4.nga.178.com`
     * （web-vite 的 `toProxyUrl` 就是这么映射的）；`img.nga.178.com` 与 `img.nga.cn`
     * 历史上是同一附件后端，所以直接换域名即可，路径不用动。
     */
    private val LEGACY_HOSTS = mapOf(
        "img.nga.178.com" to "img.nga.cn",
        "img4.nga.178.com" to "img4.nga.cn",
        "img9.nga.178.com" to "img.nga.cn",
    )

    /**
     * NGA 帖子导出/粘贴时可能带上的缩略图后缀（对齐官方 `post.js` 的 `getDispThumb` 与
     * web-vite `originalImageUrl`）。图床会把 `.medium.jpg` 等 302 到原图（实测
     * pid=513779288：`...jpg.medium.jpg` → 302 → `...jpg`）；查看器/保存直接取原图，
     * 也避免图片客户端把 302 当成站点跳转处理。
     */
    private val THUMB_SUFFIX = Regex("""\.(?:medium|thumb|thumb_s|thumb_ss)\.(?:jpg|jpeg)$""", RegexOption.IGNORE_CASE)

    /** 去掉官方缩略图后缀，得到原图地址；无后缀时原样返回。 */
    fun stripThumb(url: String): String = url.replace(THUMB_SUFFIX, "")

    /**
     * 复制 BBCode 用的地址归一（2026-12-28 口径）：
     *
     * - **站内附件**统一转成相对路径 `./...`（相对 `attachments/`），即帖子里能直接复用的写法：
     *   `https://img.nga.cn/attachments/mon_x.jpg[.thumb.jpg]` → `./mon_x.jpg[.thumb.jpg]`；
     *   `./mon_x.jpg`、`attachments/mon_x.jpg`、`/static/attach/attachments/mon_x.jpg`、
     *   旧 `img.nga.178.com/attachments/...` 同样归一为 `./mon_x.jpg`。
     * - **外站绝对地址**保持原样（仅 trim），不升级 scheme、不改写域名。
     * - **不剔除缩略图后缀**（`.medium.jpg` / `.thumb.jpg` / `.thumb_s.jpg` / `.thumb_ss.jpg`
     *   等保留）；去后缀取原图是「保存原图」的口径，见 [stripThumb] / [original]。
     *
     * 注意：`img4.nga.cn` 上的 `ngabbs/` 静态资源（徽章、表情）不是附件，不转相对路径。
     */
    fun bbCodeRelative(url: String?): String {
        val u = url?.trim().orEmpty()
        if (u.isEmpty()) return u

        // 已是相对路径形态
        if (u.startsWith("./")) return u
        if (u.startsWith("attachments/", ignoreCase = true)) {
            return "./" + u.substring("attachments/".length)
        }
        // 旧 web 站代理前缀 `/static/attach/...`
        if (u.startsWith("/static/attach/")) {
            val rest = u.removePrefix("/static/attach/").trimStart('/')
            val rel = if (rest.startsWith("attachments/", ignoreCase = true)) {
                rest.substring("attachments/".length)
            } else {
                rest
            }
            return "./$rel"
        }

        // 绝对 URL（含 `//` 协议相对）
        val schemeEnd = when {
            u.startsWith("https://", ignoreCase = true) -> "https://".length
            u.startsWith("http://", ignoreCase = true) -> "http://".length
            u.startsWith("//") -> 2
            else -> return "./$u" // 无 scheme、无 ./ 前缀：按附件相对路径处理
        }
        val rest = u.substring(schemeEnd)
        val host = rest.substringBefore('/').lowercase()
        val tail = rest.substring(host.length).trimStart('/')
        val normalizedHost = LEGACY_HOSTS[host] ?: host
        if (normalizedHost == "img.nga.cn" && tail.startsWith("attachments/", ignoreCase = true)) {
            val rel = tail.substring("attachments/".length)
            if (rel.isNotEmpty()) return "./$rel"
        }
        return u
    }

    /** 直连地址 → 原图地址（用于全屏查看器 / 保存 / 缩略图 404 回退）。 */
    fun original(url: String?, attachBase: String? = null): String? =
        direct(url, attachBase)?.let(::stripThumb)

    /**
     * 原始地址 → 直连地址。不可用时返回 null（调用方按「无图」处理，不要拼出半截 URL）。
     *
     * @param attachBase `__GLOBAL._ATTACH_BASE_VIEW`，形如 `img.nga.cn/attachments`
     */
    fun direct(url: String?, attachBase: String? = null): String? {
        val u = url?.trim().orEmpty()
        if (u.isEmpty()) return null

        // 旧 web 站代理前缀 → 直连
        if (u.startsWith("/static/attach/")) return ATTACH_ORIGIN + "/" + u.removePrefix("/static/attach/")
        if (u.startsWith("/static/res/")) return RES_ORIGIN + "/" + u.removePrefix("/static/res/")
        if (u.startsWith("/static/")) return null

        if (u.startsWith("//")) return rewriteLegacyHost("https:$u")
        if (u.startsWith("https://", ignoreCase = true) || u.startsWith("http://", ignoreCase = true)) {
            val https = if (u.startsWith("http://", ignoreCase = true)) "https://" + u.substring(7) else u
            return rewriteLegacyHost(https)
        }

        val base = attachBase?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_BASE
        val host = base.substringBefore('/')
        val dir = base.substringAfter('/', "attachments").trim('/').ifEmpty { "attachments" }
        val rel = u.removePrefix("./").trimStart('/')
        // `attachBase` 已含 attachments 时要防止拼成 attachments/attachments/...
        val path = if (rel.startsWith("attachments/", ignoreCase = true)) rel.substring("attachments/".length) else rel
        return "https://$host/$dir/$path"
    }

    /**
     * 头像串 → 候选地址（首个优先），规则同 web-vite `avatarUrlsOf`：
     *
     * - `|` 分隔多张头像（用户设了多张就随机用一张，这里取第一张）；
     * - `|.a` 是**同目录变体**（`.a/<uid>_<n>.<ext>`），前缀按首个 `/` 截出来重组；
     * - `http://` 一律升 https。
     *
     * 空串返回空列表（游客视角 `avatar` 就是空串），调用方按占位头像处理。
     */
    fun avatarUrls(avatar: String?, attachBase: String? = null): List<String> {
        val raw = avatar?.trim().orEmpty()
        if (raw.isEmpty()) return emptyList()
        val https = if (raw.startsWith("http://", ignoreCase = true)) "https://" + raw.substring(7) else raw
        val parts = when {
            https.contains("|.a") -> {
                val chunks = https.split("|.a")
                val prefix = chunks.first().substringBeforeLast('/')
                chunks.map { prefix + it.removePrefix(prefix) }
            }
            https.contains('|') -> https.split("|")
            else -> listOf(https)
        }
        return parts.mapNotNull { direct(it, attachBase) }.distinct()
    }

    /**
     * 老 178 域名 → 活域名（见 [LEGACY_HOSTS]）。只改域名，路径与参数原样保留。
     */
    private fun rewriteLegacyHost(url: String): String {
        val rest = url.substring(url.indexOf("://") + 3)
        val host = rest.substringBefore('/').lowercase()
        val target = LEGACY_HOSTS[host] ?: return url
        return url.substring(0, url.indexOf("://") + 3) + target + rest.substring(host.length)
    }

    /**
     * 同一张图的候选地址（首个优先）。
     *
     * 站外域名只有它自己；站内附件域按 [NODE_HOSTS] 轮换——**现在只剩 `img.nga.cn`
     * 一个真节点**（178 全系与 `img9.nga.cn` 均已失效，实测见 [NODE_HOSTS] 的表），
     * 所以返回长度通常是 1，调用方的「换下一个节点」循环自然退化为重试同一地址。
     */
    fun candidates(url: String): List<String> {
        val u = url.trim()
        val scheme = when {
            u.startsWith("https://", ignoreCase = true) -> "https://"
            u.startsWith("http://", ignoreCase = true) -> "https://"
            else -> return (listOf(u) + stripThumb(u)).distinct()
        }
        val rest = u.substring(u.indexOf("://") + 3)
        val host = rest.substringBefore('/')
        val tail = rest.substring(host.length)
        val primary = if (host.lowercase() in NODE_HOSTS) {
            val ordered = listOf(host.lowercase()) + NODE_HOSTS.filter { it != host.lowercase() }
            ordered.map { "$scheme$it$tail" }
        } else {
            listOf(u)
        }
        // 缩略图地址优先（命中时省流量），404 时由调用方换到去掉后缀的原图地址
        return (primary + primary.map(::stripThumb)).distinct()
    }
}
