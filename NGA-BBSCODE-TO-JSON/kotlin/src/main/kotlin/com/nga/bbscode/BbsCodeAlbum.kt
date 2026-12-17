/*
 * `[album]…[/album]` 相册：收集图片与封面规则（官方 `bbscode.js:711-737`，与 web-vite
 * `AlbumBlock.vue` 的 `albumImagesOf` / `albumCoverOf` 逐条对齐）。
 *
 * 官方两种写法都收：
 * - 裸地址、每行一张（也允许空白/制表混排）：`[album=标题]https://a.jpg\n./b.jpg[/album]`
 * - 标签包裹：`[album]…[img]https://a.jpg[/img][url]https://b.jpg[/url]…[/album]`
 * 只认 `http(s)://` 与 `./` 开头的地址，去重保序。
 *
 * 封面 = 首图；附件域（含 `./` 相对路径）且没带 `.thumb.jpg` 时补缩略后缀。
 *
 * 纯 Kotlin：两套渲染引擎（Compose / HTML）共用这一份判定。
 */

package com.nga.bbscode

object BbsCodeAlbum {

    /** 附件域白名单（与 `NgaImageUrl` 的图床/附件域一致；178 系已失效但老帖仍可能引用）。 */
    private val ATTACH_HOST_RE = Regex(
        """^https?://(?:img\d?\.ngacn\.cc|img\d?\.nga\.cn|ngaimg\.178\.com|img\d?\.nga\.178\.com|img\.nga\.donews\.com|img\.nga\.bnbsky\.com|user-file\.nga\.178\.com)/""",
        RegexOption.IGNORE_CASE,
    )

    /** 相册内的图片地址（原始形态，不做 URL 归一），去重保序。 */
    fun imagesOf(tag: TagNode): List<String> {
        val out = LinkedHashSet<String>()

        fun push(raw: String?) {
            val value = raw?.trim().orEmpty()
            if (value.isEmpty()) return
            if (!looksLikeImageAddress(value)) return
            out += value
        }

        fun walk(nodes: List<BbsNode>) {
            for (node in nodes) {
                when (node) {
                    is TextNode -> {
                        // 裸地址可能一行多个、用空白/全角空格分隔
                        node.content.split(Regex("""[\s\u3000]+""")).forEach { push(it) }
                    }
                    is TagNode -> when (node.name) {
                        "img", "url" -> {
                            push(tagValue(node))
                            push(tagInnerText(node))
                        }
                        // `[attach]落盘名[/attach]` 不是地址，交给 attachNamesOf 用附件表解析
                        "attach" -> Unit
                        else -> walk(node.children)
                    }
                    else -> Unit
                }
            }
        }

        walk(tag.children)
        return out.toList()
    }

    /**
     * `[randomblock]` 是否包含版头布局块（`fixsize` / `style` / `parentfitwidth`）。
     *
     * 这类随机块（如 tid=38789197）里是一整个版头，必须按原布局整体渲染，不能把内部
     * 背景/按钮图拆成轮播；普通随机块则按多图轮播渲染。
     */
    fun randomBlockHasLayout(tag: TagNode): Boolean {
        fun hasLayout(nodes: List<BbsNode>): Boolean = nodes.any { node ->
            node is TagNode && (
                node.name == "fixsize" || node.name == "style" || node.name == "parentfitwidth" ||
                    hasLayout(node.children)
                )
        }
        return hasLayout(tag.children)
    }

    /** 连续的多个 `[randomblock]` 中只要有一个含版头布局块，就整体不走轮播。 */
    fun randomBlockHasLayout(tags: List<TagNode>): Boolean = tags.any(::randomBlockHasLayout)

    /** 连续 `[randomblock]` 合并后的图片地址（去重保序）；任一含版头布局块时返回空。 */
    fun randomBlockImagesOf(tags: List<TagNode>): List<String> {
        if (randomBlockHasLayout(tags)) return emptyList()
        val out = LinkedHashSet<String>()
        for (tag in tags) out += randomBlockImagesOf(tag)
        return out.toList()
    }

    /** `[randomblock]` 内的图片地址（只收真正的图片/图片媒体标签，不把 `[url]` 指向的页面当图片）。 */
    fun randomBlockImagesOf(tag: TagNode): List<String> {
        if (randomBlockHasLayout(tag)) return emptyList()
        val out = LinkedHashSet<String>()
        fun push(raw: String?) {
            val value = raw?.trim().orEmpty()
            if (value.isEmpty()) return
            if (!looksLikeImageAddress(value)) return
            out += value
        }
        fun walk(nodes: List<BbsNode>) {
            for (node in nodes) {
                when (node) {
                    is TextNode -> {
                        node.content.split(Regex("""[\s\u3000]+""")).forEach { token ->
                            if (IMAGE_ADDRESS_RE.containsMatchIn(token)) push(token)
                        }
                    }
                    is TagNode -> when (node.name) {
                        "img" -> {
                            val raw = BbsCodeMedia.addressOf(node)
                            if (raw.isNotEmpty() && raw.toLongOrNull() == null) push(raw)
                        }
                        "media", "flash" -> {
                            val raw = BbsCodeMedia.addressOf(node)
                            if (BbsCodeMedia.kindOf(raw) == BbsMediaKind.IMAGE) push(raw)
                        }
                        "attach" -> Unit
                        else -> walk(node.children)
                    }
                    else -> Unit
                }
            }
        }
        walk(tag.children)
        return out.toList()
    }

    /** `[randomblock]` 里以 `[attach]` 引用的附件落盘名（与 [randomBlockImagesOf] 共用版头保护）。 */
    fun randomBlockAttachNamesOf(tag: TagNode): List<String> {
        if (randomBlockHasLayout(tag)) return emptyList()
        return attachNamesOf(tag)
    }

    /** 连续 `[randomblock]` 合并后的附件落盘名（去重保序）；任一含版头布局块时返回空。 */
    fun randomBlockAttachNamesOf(tags: List<TagNode>): List<String> {
        if (randomBlockHasLayout(tags)) return emptyList()
        val out = LinkedHashSet<String>()
        for (tag in tags) out += randomBlockAttachNamesOf(tag)
        return out.toList()
    }

    /**
     * 相册里以 `[attach]落盘名[/attach]` 引用附件的写法（官方编辑器允许），返回落盘名列表。
     *
     * 这类地址本身不是 URL，本对象判不出来，要由调用方拿**本楼附件表**解析——
     * 引擎 A 用 `BbCodeAttaches`、引擎 B 用 `HtmlAttachResolver`。
     */
    fun attachNamesOf(tag: TagNode): List<String> {
        val out = LinkedHashSet<String>()
        fun walk(nodes: List<BbsNode>) {
            for (node in nodes) {
                if (node !is TagNode) continue
                if (node.name == "attach") {
                    tagInnerText(node).ifEmpty { tagValue(node).orEmpty() }.trim()
                        .takeIf { it.isNotEmpty() }?.let { out += it }
                } else {
                    walk(node.children)
                }
            }
        }
        walk(tag.children)
        return out.toList()
    }

    /**
     * 宽松判定「这一串像图片地址」。
     *
     * 实测帖子里相册地址的写法很野：`./mon_…jpg`、`https://…`、`mon_202601/01/x.jpg`（没有 `./`）、
     * 甚至只有文件名 `x.jpg`。只认前两种会把整组图判丢，相册退化成「[相册]」占位——
     * 这就是 `tid=48077781` 5 楼被打回的原因。这里改成：协议/相对/站内绝对路径，
     * 或者「路径 + 图片扩展名」都收。
     */
    fun looksLikeImageAddress(value: String): Boolean {
        if (value.startsWith("http://", true) || value.startsWith("https://", true)) return true
        if (value.startsWith("./") || value.startsWith("/")) return true
        if (value.contains(' ')) return false
        return IMAGE_ADDRESS_RE.containsMatchIn(value)
    }

    /** 带图片扩展名的相对路径 / 纯文件名。 */
    private val IMAGE_ADDRESS_RE = Regex(
        """^[\w./\-]+\.(?:jpg|jpeg|jfif|png|gif|webp|bmp|avif|svg|ico)$""",
        RegexOption.IGNORE_CASE,
    )

    /** 封面：首图；附件域且未带 `.thumb.jpg` 的补缩略后缀（官方口径）。 */
    fun coverOf(images: List<String>): String? {
        val first = images.firstOrNull() ?: return null
        val isAttach = first.startsWith("./") || ATTACH_HOST_RE.containsMatchIn(first)
        return if (isAttach && !first.endsWith(".thumb.jpg", ignoreCase = true)) {
            "$first.thumb.jpg"
        } else {
            first
        }
    }

    /** `[album=标题]` 的标题；缺省给「查看相册」（web-vite 同文案）。 */
    fun titleOf(tag: TagNode): String =
        (tagValue(tag) ?: "").trim().ifEmpty { "查看相册" }
}
