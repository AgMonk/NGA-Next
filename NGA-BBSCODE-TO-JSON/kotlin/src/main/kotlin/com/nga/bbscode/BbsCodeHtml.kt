/*
 * BBCode AST → 静态 HTML（渲染层 B 的内容部分，开发计划 §6.3）。
 *
 * WebView 引擎 B 只做「展示壳」：本文件把 AST 转成带 class 的静态 HTML，
 * App 侧壳页（assets/bbscode_web/）负责 CSS 主题与 JS 事件桥。
 * 视觉语义对齐 web-vite `BbsCodeRender.vue`（引用框 / 折叠 / 表格合并 / 处罚块），
 * `fixsize` / `style` 版头按官方 `ubbcode.parseFix` 的 CSS 移植（em 基准 13px），
 * 这正是引擎 B 相对 Compose 引擎 A 的核心增量（A 只做定高框简化还原）。
 *
 * 纯 Kotlin、无 Android 依赖；App 通过 [HtmlUrlRewriter] 注入附件/表情 URL 归一
 * （`NgaImageUrl` 的相对路径拼装与 178 域改写留在 App 侧，不进本库）。
 *
 * 解析层已知把「未知标签」当纯文本保留（含闭合标签字样），所以这里不会有未知
 * TagNode，else 分支只是防御。
 */

package com.nga.bbscode

/** App 注入的 URL 归一器；返回 null 表示「不渲染图片」，降级为占位文本。 */
interface HtmlUrlRewriter {
    /** `[img]` / `[attach]` / `[style src=…]`：相对附件路径或绝对 URL → 可加载地址。 */
    fun image(raw: String): String?

    /**
     * 图片首选地址的回退地址（如 NGA 图床缩略图 302/404 时切到原图）；
     * 默认无回退。渲染成 `data-fallback`，由壳页的 onerror 兜底切换。
     */
    fun imageFallback(raw: String): String? = null

    /** `[s:…]` 表情：解析后 TagNode → 图片地址。 */
    fun smile(node: TagNode): String?
}

/**
 * `[attach]落盘名[/attach]` 的还原结果（App 侧用 `__R[pid].attachs` 查表后回填）。
 *
 * 为什么单独一个接口而不是塞进 [HtmlUrlRewriter.image]：附件里既有图片也有压缩包/文档，
 * 后者不能当 `<img>` 渲染，得给下载行；这个区别只有查过附件表的 App 侧知道。
 */
data class HtmlAttach(
    /** 已归一的可加载地址；null = 拿不到地址（只显示文件名）。 */
    val url: String?,
    /** 能否当图片渲染。 */
    val isImage: Boolean,
    /** 展示用文件名（原始名优先，退回落盘名）。 */
    val label: String,
    /** 文件大小文案（如 `146 KB`），可空。 */
    val sizeText: String? = null,
)

/** App 注入的附件解析器：`[attach]` 内容 → 附件条目；null = 不认识（降级占位）。 */
interface HtmlAttachResolver {
    fun attach(raw: String): HtmlAttach?
}

data class HtmlRenderOptions(
    val urlRewriter: HtmlUrlRewriter? = null,
    /** 不注入就把 `[attach]` 按占位文本处理（纯解析场景/单测可省）。 */
    val attachResolver: HtmlAttachResolver? = null,
    /** 骰子种子元数据：作者 ID（默认 0；三者皆 0 时骰子降级显示，不崩）。 */
    val authorId: Long = 0L,
    /** 骰子种子元数据：主题 ID。 */
    val topicId: Long = 0L,
    /** 骰子种子元数据：楼层 / 回复 ID。 */
    val postId: Long = 0L,
)

/**
 * 顶层入口：把 AST 渲染成 body 片段（不含 `<html>` 外壳，壳页由 App 提供）。
 *
 * 布为完整 HTML 转义（含 `&`）——解析层的 [htmlEscape] 是「标签外文本」的预处理
 * 转义（不转 `&`，保留实体），不能复用；输出 HTML 必须先转 `&` 否则实体二次坍缩。
 */
fun renderBbsCodeHtml(
    nodes: List<BbsNode>,
    options: HtmlRenderOptions = HtmlRenderOptions(),
): String = HtmlRenderer(options).renderNodes(nodes)

/** `[fixsize]` / `[style]` 的空格参数解析结果：key → 按出现顺序的值列表。 */
private typealias FixArgs = Map<String, List<String>>

private class HtmlRenderer(private val options: HtmlRenderOptions) {

    private val sb = StringBuilder()

    fun renderNodes(nodes: List<BbsNode>): String {
        renderFloatCollapse(nodes)
        return sb.toString()
    }

    // ---------- 输出工具 ----------

    /** HTML 转义：`&` 必须最先转，否则已有实体会被二次转义。 */
    private fun esc(text: String): String = buildString(text.length) {
        for (ch in text) when (ch) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&#39;")
            else -> append(ch)
        }
    }

    private fun attr(name: String, value: String): String =
        " $name=\"" + esc(value) + "\""

    // ---------- 官方 parseFix 的空格参数（对齐 web-vite parseSpaceArgs） ----------

    private val fixKeys = setOf(
        "width", "height", "background",
        "rotate", "scale", "margin", "padding", "clear", "float",
        "top", "right", "bottom", "left", "align",
        "border-radius", "line-height", "line", "font", "innerHTML", "src",
        "extendtop", "color", "background-repeat", "filter-drop-shadow",
        "dybg", "parentfitwidth", "aligntobottom", "randprop",
    )
    private val fixBoolKeys = setOf("parentfitwidth", "aligntobottom", "extendtop", "randprop")
    private val fixValueLimit = mapOf(
        "width" to 2, "background" to 2, "font" to 3, "margin" to 4, "padding" to 4,
    )

    /**
     * 按「key value key value…」解析。
     * 兼容 `key=value` 紧贴形态（`[style src=./mon_x.png]`）：官方/解析层两种写法
     * 都会出现，`=` 前是已知 key 时拆开按 key 处理（web-vite 不处理此形态，差异已登记）。
     */
    private fun parseFixArgs(raw: String?): Map<String, List<String>> {
        val map = mutableMapOf<String, MutableList<String>>()
        if (raw == null) return map
        var s = raw.trim()
        if (s.startsWith("=")) s = s.substring(1)
        if (s.isEmpty()) return map
        val tokens = s.split(Regex("[\\s,]+")).filter { it.isNotEmpty() }
        var i = 0
        while (i < tokens.size) {
            var key = tokens[i].lowercase()
            var inlineValue: String? = null
            val eq = key.indexOf('=')
            if (eq > 0) {
                val k = key.substring(0, eq)
                if (k in fixKeys) {
                    inlineValue = key.substring(eq + 1)
                    key = k
                }
            }
            if (key !in fixKeys) { i++; continue }
            val list = map.getOrPut(key) { mutableListOf() }
            inlineValue?.let { if (list.size < (fixValueLimit[key] ?: 1)) list += it }
            if (key in fixBoolKeys) { i++; continue }
            val limit = fixValueLimit[key] ?: 1
            while (i + 1 < tokens.size && list.size < limit) {
                val next = tokens[i + 1].lowercase()
                if (next in fixKeys || Regex("^[a-z-]+=").containsMatchIn(next)) break
                list += tokens[++i]
            }
            i++
        }
        return map
    }

    private fun argsFirst(args: FixArgs, key: String): String? = args[key]?.firstOrNull()
    private fun argsValues(args: FixArgs, key: String): List<String> = args[key] ?: emptyList()
    private fun argsHas(args: FixArgs, key: String): Boolean = args.containsKey(key)

    /** 数字输出：去掉 Float 的 `.0` 尾巴（`115.0%` → `115%`）。 */
    private fun num(n: Float): String {
        val s = n.toString()
        return if (s.endsWith(".0")) s.dropLast(2) else s
    }

    /** em → px（官方基准 13px）；`%`/`auto` 原样保留。 */
    private fun emPx(raw: String?): String? {
        if (raw == null) return null
        val t = raw.trim()
        if (t.isEmpty()) return null
        if (t == "auto") return "auto"
        return if (t.endsWith("%")) {
            val n = t.dropLast(1).toFloatOrNull() ?: return null
            "${num(n)}%"
        } else {
            val n = t.toFloatOrNull() ?: return null
            "${num(n * FIX_EM)}px"
        }
    }

    /** 与 web-vite `Number.parseFloat` 一致：`125%` → 125（忽略百分号）。 */
    private fun emNum(raw: String?): Float =
        raw?.trim()?.removeSuffix("%")?.toFloatOrNull() ?: 0f

    private fun hexColor(raw: String?): String? =
        raw?.trim()?.takeIf { Regex("^#[0-9a-fA-F]{3,8}$").matches(it) }

    // ---------- 换行折叠（web-vite collapseBlankAfterFloat） ----------

    private val blockTagsForCollapse = setOf(
        "quote", "align", "left", "right", "list", "table", "code", "collapse",
        "heading", "randomblock", "iframe", "album", "media", "flash",
    )

    /** `[l]/[r]` 浮动块后紧跟块级标签时折叠中间空行（否则浮动图顶部露出引用框上缘）。 */
    private fun renderFloatCollapse(nodes: List<BbsNode>) {
        var i = 0
        while (i < nodes.size) {
            val node = nodes[i]
            // 连续的多个 [randomblock] 合并为一个轮播图（官方旧帖常按每块一张图连续书写）
            if (node is TagNode && node.name == "randomblock") {
                val tags = mutableListOf(node)
                var last = i
                var j = i + 1
                while (j < nodes.size) {
                    val next = nodes[j]
                    when {
                        next is TagNode && next.name == "randomblock" -> {
                            tags += next
                            last = j
                            j++
                        }
                        next is NewlineNode || (next is TextNode && next.content.trim().isEmpty()) -> j++
                        else -> break
                    }
                }
                renderRandomBlock(tags)
                i = last + 1
                continue
            }
            renderNode(node)
            if (node is TagNode && (node.name == "left" || node.name == "right")) {
                var j = i + 1
                while (j < nodes.size) {
                    val t = nodes[j]
                    if (t is NewlineNode || (t is TextNode && t.content.trim().isEmpty())) j++ else break
                }
                val next = nodes.getOrNull(j)
                if (next is TagNode && next.name in blockTagsForCollapse) i = j - 1 // ++ 后指向块级标签
            }
            i++
        }
    }

    // ---------- 单节点 ----------

    private fun renderNode(node: BbsNode) {
        when (node) {
            is TextNode -> renderText(node.content)
            is NewlineNode -> sb.append("<br>")
            is TagNode -> renderTag(node)
        }
    }

    /** 文本：转义 + linkify（裸 URL 变链接，对齐官方 bbscode.js 的自动链接）。 */
    private fun renderText(content: String) {
        // 裸 \n（服务端只把 <br/> 写进正文，源码换行会残留）在 HTML 里是空白，输出成 <br>
        val escaped = esc(content).replace("\n", "<br>")
        val re = Regex("""(?:https?://)[^\s<>"']{2,}""")
        var last = 0
        for (m in re.findAll(escaped)) {
            if (m.range.first > last) sb.append(escaped, last, m.range.first)
            val url = m.value
            sb.append("<a class=\"bb-link\" href=\"").append(url).append("\">[").append(url).append("]</a>")
            last = m.range.last + 1
        }
        if (last < escaped.length) sb.append(escaped, last, escaped.length)
    }

    /** 嵌套渲染：拦截内部输出，返回片段（用于包一层标签）。 */
    private fun childrenInline(tag: TagNode): String = nodesInline(tag.children)

    /** 版头块（fixsize/style）里的 `<br>` 占位换行要丢掉，否则绝对定位子块被整体下推。 */
    private fun dropBlankNodes(nodes: List<BbsNode>): List<BbsNode> = nodes.filterNot {
        it is NewlineNode || (it is TextNode && it.content.trim().isEmpty())
    }

    private fun childrenInlineDropBlank(tag: TagNode): String = nodesInline(dropBlankNodes(tag.children))

    private fun nodesInline(nodes: List<BbsNode>): String {
        val mark = sb.length
        renderFloatCollapse(nodes)
        // 渲染期间内容写进了主缓冲；截回入口长度，把片段作为返回值交给调用方包装
        val fragment = sb.substring(mark)
        sb.setLength(mark)
        return fragment
    }

    private fun renderTag(tag: TagNode) {
        val arg = tag.params["value"]
        when (tag.name) {
            "bold", "heading" -> wrap("b", tag)
            "italic" -> wrap("i", tag)
            "underline" -> wrap("u", tag)
            "strikethrough" -> wrap("s", tag)
            "superscript" -> wrap("sup", tag)
            "subscript" -> wrap("sub", tag)
            "color" -> span("color:" + cssColor(arg), tag)
            "size" -> span("font-size:" + cssSize(arg), tag)
            "font" -> span("font-family:'" + esc(arg ?: "") + "'", tag)
            "span" -> wrap("span", tag)
            "url", "bbslink" -> renderUrl(tag, arg)
            "urlreplace" -> sb.append(childrenInline(tag))
            "atUser" -> {
                // `[@用户名]` / `[at=用户名]`：两种形态内容位置不同，取值统一走 atUserName
                sb.append("""<span class="bb-at b">@""").append(esc(atUserName(tag))).append("</span>")
            }
            "smile" -> renderSmile(tag)
            "quote" -> renderQuote(tag)
            "collapse" -> renderCollapse(tag, label = tag.params["value"] ?: "折叠内容")
            "randomblock" -> renderRandomBlock(listOf(tag))
            "list" -> renderList(tag)
            "code" -> {
                val code = tag.children.filterIsInstance<TextNode>().joinToString("") { it.content }
                sb.append("""<pre class="bb-code">""").append(esc(code)).append("</pre>")
            }
            "table" -> renderTable(tag)
            "img", "attach" -> renderImage(tag, kind = tag.name)
            "album" -> renderAlbum(tag)
            "flash", "media" -> renderMedia(tag)
            "iframe" -> renderIframe(tag)
            "lessernuke" -> renderNuke(tag)
            "crypt" -> sb.append("""<span class="bb-muted">[加密内容]</span>""")
            "dice" -> {
                val expr = tagInnerText(tag)
                val result = BbsCodeDice.evaluate(expr, options.authorId, options.topicId, options.postId)
                if (result.valid) {
                    // 官方 bbscode.js 出 `<table class='dice'>`（带边框的结果框）：
                    // 这里换成块级 `div.bb-dice`，边框/配色在 bbscode.css，表达式段与总和加粗同官方。
                    sb.append("""<div class="bb-dice"><b>ROLL : """)
                        .append(esc(result.expression)).append("</b>=").append(esc(result.breakdown))
                        .append("=<b>").append(result.total).append("</b></div>")
                } else {
                    sb.append("""<span class="bb-muted">[骰子: """).append(esc(result.expression)).append("]</span>")
                }
            }
            "align" -> {
                val v = (arg ?: tag.rawParams?.removePrefix("=") ?: "").trim().lowercase()
                val mapped = when (v) { "center" -> "center"; "right" -> "right"; "justify" -> "justify"; else -> "left" }
                sb.append("""<div style="text-align:$mapped">""").append(childrenInline(tag)).append("</div>")
            }
            "left", "right" -> {
                // 官方是浮动块（float:left/right）；移动端窄屏 v1 按 text-align 简化，与引擎 A 一致
                sb.append("""<div style="text-align:${tag.name}">""").append(childrenInline(tag)).append("</div>")
            }
            "fixsize" -> renderFixsize(tag)
            "style" -> renderStyle(tag)
            "parentfitwidth" -> sb.append("""<div class="bb-style">""").append(childrenInline(tag)).append("</div>")
            "extendtop" -> sb.append("<div>").append(childrenInline(tag)).append("</div>")
            "aligntobottom" -> sb.append("""<div style="position:absolute;bottom:0">""").append(childrenInline(tag)).append("</div>")
            "tid", "pid", "fid", "stid", "uid" -> renderInternalLink(tag)
            else -> {
                // 防御：解析层不会产出未知 TagNode（已被当文本保留），这里兜底不吞内容
                sb.append("""<span class="bb-muted">[""").append(esc(tag.name))
                if (arg != null) sb.append("=").append(esc(arg))
                sb.append("]</span>").append(childrenInline(tag))
            }
        }
    }

    private fun wrap(tagName: String, tag: TagNode) {
        sb.append('<').append(tagName).append('>')
        sb.append(childrenInline(tag))
        sb.append("</").append(tagName).append('>')
    }

    private fun span(style: String, tag: TagNode) {
        sb.append("<span style=\"").append(style).append("\">").append(childrenInline(tag)).append("</span>")
    }

    // ---------- 链接 ----------

    private fun renderUrl(tag: TagNode, arg: String?) {
        // 对齐 web-vite：`raw = value || textOf(children)`；锚内容渲染完整子节点（保留富文本），
        // 子节点为空时才退回 href 文本兜底。
        val innerText = tagInnerText(tag)
        val href = (tagValue(tag) ?: innerText).trim()
        var inner = if (tag.children.isNotEmpty()) childrenInline(tag) else ""
        if (inner.isEmpty()) {
            val fallback = innerText.trim().ifEmpty { href }
            inner = esc(fallback)
        }
        sb.append("<a class=\"bb-link\" href=\"").append(esc(href)).append("\">[").append(inner).append("]</a>")
    }

    private fun renderInternalLink(tag: TagNode) {
        // 对齐 web-vite：tid/pid 取值回落子节点文本；锚内容渲染完整子节点（保留富文本）
        val tagValueRaw = tag.params["value"] ?: tag.rawParams?.removePrefix("=") ?: ""
        val rawId = when (tag.name) {
            "tid", "pid" -> (tagValue(tag) ?: tagInnerText(tag)).trim()
            else -> tagValueRaw.trim()
        }
        val parts = if (tag.name == "pid") rawId.split(',').map { it.trim() } else emptyList()
        val pid = parts.getOrNull(0)?.toLongOrNull()
        // `[pid]` 无效 / <=0 对齐 web-vite：不生成链接，只渲染标签间纯内容
        if (tag.name == "pid" && (pid == null || pid <= 0L)) {
            if (tag.children.isNotEmpty()) sb.append(childrenInline(tag)) else sb.append(esc(tagInnerText(tag)))
            return
        }
        val id = if (tag.name == "pid") pid.toString() else rawId
        val tid = if (tag.name == "pid") parts.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L } else null
        var inner = if (tag.children.isNotEmpty()) childrenInline(tag) else ""
        if (inner.isEmpty()) inner = esc("[${tag.name}=$rawId]")
        sb.append("<a class=\"bb-link nga-int\"")
            .append(attr("data-tag", tag.name))
            .append(attr("data-id", id))
        if (tid != null) sb.append(attr("data-tid", tid.toString()))
        sb.append(">[").append(inner).append("]</a>")
        if (tag.name == "pid") {
            // 对齐 web-vite `.bb-pid-plus`：尾部方框「+」按钮，点击走速览回调
            sb.append("""<span class="bb-pid-plus" data-pid=""").append(esc(id)).append(""">+</span>""")
        }
    }

    // ---------- 表情 / 图片 ----------

    private fun renderSmile(tag: TagNode) {
        val url = options.urlRewriter?.smile(tag)
        if (url == null) {
            sb.append("""<span class="bb-muted">[表情]</span>""")
        } else {
            sb.append("<img class=\"bb-smile\" src=\"").append(esc(url)).append("\">")
        }
    }

    private fun renderImage(tag: TagNode, kind: String) {
        // 地址位置不固定（`[img=800,600]` 的参数是尺寸），统一走 BbsCodeMedia 取
        val raw = BbsCodeMedia.addressOf(tag)
        // 后缀是视频/音频就算写成 `[img]` 也按媒体渲染（附件扩展名与标签无关，实测常见）
        val mediaKind = BbsCodeMedia.kindOf(raw)
        if (mediaKind == BbsMediaKind.VIDEO || mediaKind == BbsMediaKind.AUDIO) {
            renderMediaElement(raw, mediaKind)
            return
        }
        // `[attach]` 一律走附件行 / 链接：命中附件表的图片也不输出 `<img>`
        // （正文附件图由楼层 AttachBlock 独立展示，这里只保留文件入口）。
        if (kind == "attach") {
            renderAttach(raw)
            return
        }
        val url = options.urlRewriter?.image(raw)
        when {
            raw.isEmpty() -> sb.append("""<span class="bb-muted">[图片]</span>""")
            // 纯数字是 aid（需要 __R.attachs 表映射，此处降级占位，不猜 URL）
            raw.toLongOrNull() != null && url == null -> sb.append("""<span class="bb-muted">[附件 #""").append(esc(raw)).append("]</span>")
            url == null -> sb.append("""<span class="bb-muted">[图片]</span>""")
            else -> {
                sb.append("<img class=\"bb-img\" src=\"").append(esc(url)).append("\"")
                appendImageFallback(raw, url)
                sb.append(">")
            }
        }
    }

    /** 追加 `data-fallback="…"`（仅当回退地址存在且不同于首选时），供壳页 onerror 切换。 */
    private fun appendImageFallback(raw: String, url: String) {
        val fallback = options.urlRewriter?.imageFallback(raw) ?: return
        if (fallback == url) return
        sb.append(" data-fallback=\"").append(esc(fallback)).append("\"")
    }

    /**
     * `[attach]` 正文渲染：图标 + 文件名（+ 大小），不猜图片。
     *
     * - 命中附件表：用解析出的地址 / 展示名 / 大小；`isImage` 也走附件行，不出 `<img>`；
     * - 无 resolver / 认不出：纯路径给附件链接（href 取归一后的地址，拿不到就用原路径），
     *   空串与纯数字 aid 给占位；任何分支都不把附件路径当图片渲染。
     */
    private fun renderAttach(raw: String) {
        val resolved = options.attachResolver?.attach(raw)
        val needle = raw.trim()
        val isAid = needle.toLongOrNull() != null
        val label: String
        val sizeSuffix: String
        val href: String?
        if (resolved != null) {
            label = esc(resolved.label)
            sizeSuffix = resolved.sizeText?.takeIf { it.isNotBlank() }?.let { " (" + esc(it) + ")" } ?: ""
            href = resolved.url
        } else {
            label = esc(BbsCodeMedia.nameOf(needle))
            sizeSuffix = ""
            // 纯数字 aid 现代附件表映射不了，不猜地址；解析器已装配但查不到（未知 token）同样不猜；
            // 纯路径才给归一后的链接
            val resolverMissed = options.attachResolver != null
            href = if (isAid || resolverMissed) null else options.urlRewriter?.image(raw) ?: needle.takeIf { it.isNotBlank() }
        }
        when {
            needle.isEmpty() -> sb.append("""<span class="bb-muted">[附件]</span>""")
            resolved == null && options.attachResolver != null ->
                sb.append("""<span class="bb-muted">[附件: """).append(label).append("]</span>")
            isAid && href == null ->
                sb.append("""<span class="bb-muted">[附件 #""").append(esc(needle)).append("]</span>")
            href != null ->
                sb.append("<a class=\"bb-link bb-attach\" href=\"").append(esc(href))
                    .append("\">[📎 ").append(label).append(sizeSuffix).append("]</a>")
            else ->
                sb.append("<span class=\"bb-attach\">📎 ").append(label).append(sizeSuffix).append("</span>")
        }
    }

    /**
     * `[flash]` / `[media]`：按地址后缀出 图片 / `<video>` / `<audio>` / 链接。
     *
     * 官方口径（web-vite `mediaKindOf`）：标签名不作数，`[media]x.jpg` 要出图、
     * `[flash]x.mp4` 要出视频；后缀认不出（老 `.swf` 等）降级成可点链接，不吞内容。
     */
    private fun renderMedia(tag: TagNode) {
        val raw = BbsCodeMedia.addressOf(tag)
        if (raw.isEmpty()) {
            sb.append("""<div class="bb-muted">[视频/音频]</div>""")
            return
        }
        when (val kind = BbsCodeMedia.kindOf(raw)) {
            BbsMediaKind.IMAGE -> {
                val url = options.urlRewriter?.image(raw)
                if (url != null) {
                    sb.append("<img class=\"bb-img\" src=\"").append(esc(url)).append("\"")
                    appendImageFallback(raw, url)
                    sb.append(">")
                } else {
                    sb.append("""<span class="bb-muted">[图片]</span>""")
                }
            }
            BbsMediaKind.VIDEO, BbsMediaKind.AUDIO -> renderMediaElement(raw, kind)
            BbsMediaKind.OTHER -> {
                // 站外媒体（B 站/优酷页、老 swf）：给可点链接，由壳页统一处理
                sb.append("<a class=\"bb-link bb-media\" href=\"").append(esc(absoluteOrSelf(raw)))
                    .append("\">[▶ ").append(esc(BbsCodeMedia.nameOf(raw))).append("]</a>")
            }
        }
    }

    /** `<video>` / `<audio>`：相对附件路径同样按 [HtmlUrlRewriter] 归一。 */
    private fun renderMediaElement(raw: String, kind: BbsMediaKind) {
        val src = options.urlRewriter?.image(raw) ?: raw
        val tag = if (kind == BbsMediaKind.VIDEO) "video" else "audio"
        val cls = if (kind == BbsMediaKind.VIDEO) "bb-video" else "bb-audio"
        sb.append('<').append(tag).append(" class=\"").append(cls).append('"')
            .append(" src=\"").append(esc(src)).append('"')
            .append(" controls preload=\"none\"")
        if (kind == BbsMediaKind.VIDEO) sb.append(" playsinline")
        sb.append("></").append(tag).append('>')
    }

    /** `[iframe]`：站内附件页 / bilibili 播放器之类，交给 WebView 内嵌（引擎 B 专用）。 */
    private fun renderIframe(tag: TagNode) {
        val url = tagInnerText(tag).ifEmpty { tagValue(tag).orEmpty() }.trim()
        if (url.isEmpty()) {
            sb.append("""<div class="bb-muted">[嵌入内容]</div>""")
            return
        }
        val src = absoluteOrSelf(url)
        sb.append("<iframe class=\"bb-iframe\" src=\"").append(esc(src))
            .append("\" loading=\"lazy\" referrerpolicy=\"no-referrer\" allowfullscreen></iframe>")
    }

    /** 相对地址在 WebView 里没法解析，统一按附件基址补成绝对地址。 */
    private fun absoluteOrSelf(raw: String): String {
        options.urlRewriter?.image(raw)?.let { return it }
        if (raw.startsWith("./")) return "https://img.nga.cn/attachments/" + raw.removePrefix("./")
        return raw
    }

    // ---------- 引用 / 折叠 / 列表 / 表格 ----------

    /**
     * 引用块对齐 web-vite `case 'quote'`：仅 `value` 非空时显示「引用 xxx」头行，正文按普通
     * BBCode 渲染全部子节点，不再生成「用户名+时间+查看原帖」特殊头行。
     */
    private fun renderQuote(tag: TagNode) {
        sb.append("""<blockquote class="bb-quote">""")
        val head = tagValue(tag)
        if (!head.isNullOrEmpty()) {
            sb.append("""<div class="bb-quote-head">引用 """).append(esc(head)).append("</div>")
        }
        val mark = sb.length
        renderFloatCollapse(tag.children)
        if (sb.length == mark) sb.append("""<span class="bb-muted">[引用]</span>""")
        sb.append("</blockquote>")
    }

    /**
     * `[randomblock]`：按顶部多图轮播渲染（对齐官方网页观感）；无图片或包含版头布局块
     * （`fixsize`/`style`）时退回渲染子节点。轮播切换/指示点/自动播放由壳页 `bbscode.js`
     * 处理，点击图片沿用图片桥。
     */
    private fun renderRandomBlock(tags: List<TagNode>) {
        if (BbsCodeAlbum.randomBlockHasLayout(tags)) {
            for (tag in tags) {
                val mark = sb.length
                renderFloatCollapse(tag.children)
                if (sb.length == mark) sb.append("""<span class="bb-muted">[随机内容]</span>""")
            }
            return
        }
        val rawImages = LinkedHashSet(BbsCodeAlbum.randomBlockImagesOf(tags))
        for (name in BbsCodeAlbum.randomBlockAttachNamesOf(tags)) {
            options.attachResolver?.attach(name)?.url?.let { rawImages += it }
        }
        val pairs = rawImages.map { raw -> raw to (options.urlRewriter?.image(raw) ?: raw) }
            .filter { it.second.isNotBlank() }
        val images = pairs.map { it.second }
        if (images.isEmpty()) {
            for (tag in tags) {
                val mark = sb.length
                renderFloatCollapse(tag.children)
                if (sb.length == mark) sb.append("""<span class="bb-muted">[随机内容]</span>""")
            }
            return
        }
        sb.append("<div class=\"bb-carousel\" data-count=\"").append(images.size).append("\" data-index=\"0\">")
        sb.append("""<div class="bb-carousel-track">""")
        images.forEachIndexed { index, url ->
            sb.append("""<img class="bb-img bb-carousel-slide""")
            if (index == 0) sb.append(" is-active")
            sb.append("\" src=\"").append(esc(url)).append("\"")
            appendImageFallback(pairs[index].first, url)
            sb.append(" alt=\"轮播图 ${index + 1}/${images.size}\">")
        }
        sb.append("</div>")
        if (images.size > 1) {
            sb.append("""<button type="button" class="bb-carousel-prev" aria-label="上一张">‹</button>""")
            sb.append("""<button type="button" class="bb-carousel-next" aria-label="下一张">›</button>""")
        }
        sb.append("""<span class="bb-carousel-badge">1/""").append(images.size).append("</span>")
        if (images.size > 1) {
            sb.append("""<div class="bb-carousel-dots">""")
            images.indices.forEach { i ->
                sb.append("""<button type="button" class="bb-carousel-dot""")
                if (i == 0) sb.append(" is-active")
                sb.append("\" data-index=\"").append(i).append("\" aria-label=\"第 ").append(i + 1).append(" 张\"></button>")
            }
            sb.append("</div>")
        }
        sb.append("</div>")
    }

    private fun renderCollapse(tag: TagNode, label: String) {
        sb.append("""<details class="bb-collapse"><summary>""").append(esc(label))
        sb.append("</summary>")
        sb.append(childrenInline(tag))
        sb.append("</details>")
    }

    /**
     * 处罚遮罩：分级文案对齐官方 `lesserNuke`（见 [NukeLevel]），默认收起。
     *
     * 官方是「文案 + 点击查看 + 隐藏 div」；`<details>` 的交互等价（summary 就是那句可点的
     * 提示），所以这里只把 summary 文案换成官方原话并带上级别 class，方便壳页按级配色。
     */
    private fun renderNuke(tag: TagNode) {
        val nuke = NukeLevel.of(tag)
        val cls = if (nuke.crimson) "crimson" else "sienna"
        sb.append("""<details class="bb-nuke lessernuke""").append(nuke.level).append('"')
            .append(" data-level=\"").append(nuke.level).append('"')
            .append("><summary><span class=\"").append(cls).append('"')
            .append('>').append(esc(nuke.text)).append("</span>")
            .append("""<span class="bb-nuke-more"> 点击查看</span></summary>""")
        sb.append(childrenInline(tag))
        sb.append("</details>")
    }

    /**
     * 相册（6.13 / D7）：封面 + 「共 N 张图片」。
     *
     * 图集本身通过 `data-images` 带给壳页（`|` 分隔）；引擎 A（Compose）那边点封面直接开
     * 站内查看器，这里先保证结构与信息完整，交互留给壳页按需接。
     */
    private fun renderAlbum(tag: TagNode) {
        val images = LinkedHashSet(BbsCodeAlbum.imagesOf(tag))
        // 相册里用 `[attach]落盘名[/attach]` 引用附件的写法：靠注入的附件表补地址
        for (name in BbsCodeAlbum.attachNamesOf(tag)) {
            options.attachResolver?.attach(name)?.url?.let { images += it }
        }
        if (images.isEmpty()) {
            sb.append("""<div class="bb-muted">[相册]</div>""")
            return
        }
        val cover = BbsCodeAlbum.coverOf(images.toList())
        val src = cover?.let { options.urlRewriter?.image(it) ?: it }
        sb.append("""<div class="bb-album">""")
        if (src != null) {
            sb.append("""<img class="bb-album-cover"""")
                .append(attr("data-images", images.joinToString("|")))
                .append(" src=\"").append(esc(src)).append("\"")
            appendImageFallback(cover, src)
            sb.append(" alt=\"\">")
        }
        sb.append("""<div class="bb-album-meta"><span class="bb-album-title">""")
            .append(esc(BbsCodeAlbum.titleOf(tag)))
            .append("""</span><span class="bb-album-count">共 """)
            .append(images.size)
            .append(" 张图片</span></div></div>")
    }

    private fun renderList(tag: TagNode) {
        val ordered = tag.params["value"]?.toIntOrNull() != null
        sb.append(if (ordered) "<ol>" else "<ul>")
        var open = false
        for (child in tag.children) {
            if (child is TagNode && child.name == "*") {
                if (open) sb.append("</li>")
                sb.append("<li>")
                open = true
            } else {
                renderNode(child)
            }
        }
        if (open) sb.append("</li>")
        sb.append(if (ordered) "</ol>" else "</ul>")
    }

    private fun renderTable(tag: TagNode) {
        val width = tag.params["width"]
        val tableStyle = when {
            width == null -> ""
            width == "auto" -> " style=\"width:auto\""
            else -> " style=\"width:" + num(width.toFloatOrNull() ?: 100f) + "%\""
        }
        // 6.4 / R8 表格口径：宽表不压缩、整表可横向滑动。
        // 表格外面包一层 `bb-table-wrap`（CSS `overflow-x:auto`），表格本身按内容宽度排版
        // （`width:max-content; min-width:100%`），列多时超出视口就横滑，不把字挤成竖排。
        sb.append("""<div class="bb-table-wrap">""")
        sb.append("""<table class="bb-table"""").append(tableStyle).append(">")
        var sawTr = false
        for (child in tag.children) {
            if (child is TagNode && child.name == "tr") {
                sawTr = true
                sb.append("<tr>")
                for (cell in child.children) {
                    if (cell is TagNode && cell.name == "td") renderTd(cell, th = child.params["th"] == "true")
                }
                sb.append("</tr>")
            }
        }
        if (!sawTr) sb.append(childrenInline(tag))
        sb.append("</table>")
        sb.append("</div>")
    }

    private fun renderTd(cell: TagNode, th: Boolean) {
        val name = if (th) "th" else "td"
        val style = StringBuilder()
        val colspan = cell.params["colspan"]?.toIntOrNull()?.takeIf { it > 0 }
        val rowspan = cell.params["rowspan"]?.toIntOrNull()?.takeIf { it > 0 }
        val width = cell.params["width"]
        val vAlign = cell.params["verticalAlign"]
        if (width == "auto") style.append("width:auto;")
        else width?.toFloatOrNull()?.let { style.append("width:").append(num(it)).append("%;") }
        if (vAlign == "top") style.append("vertical-align:top;")
        sb.append('<').append(name)
        if (colspan != null) sb.append(" colspan=\"").append(colspan).append('"')
        if (rowspan != null) sb.append(" rowspan=\"").append(rowspan).append('"')
        if (style.isNotEmpty()) sb.append(" style=\"").append(style).append('"')
        sb.append('>')
        sb.append(childrenInline(cell))
        sb.append("</").append(name).append('>')
    }

    // ---------- 版头（官方 ubbcode.parseFix 移植） ----------

    private fun renderFixsize(tag: TagNode) {
        val args = parseFixArgs(tag.rawParams)
        val boxW = emNum(argsFirst(args, "width"))
        val boxMaxW = emNum(argsValues(args, "width").getOrNull(1))
        val boxH = emNum(argsFirst(args, "height"))
        val bg = hexColor(argsValues(args, "background").getOrNull(0))
        val bg2 = hexColor(argsValues(args, "background").getOrNull(1))
        if (!(boxW > 0 && boxW < 300 && boxH > 0 && boxH < 300)) {
            sb.append("<div>").append(childrenInlineDropBlank(tag)).append("</div>")
            return
        }
        sb.append("""<div class="bb-fixblk" style="clear:both;overflow-x:auto;overflow-y:hidden">""")
        sb.append("<div class=\"bb-fixblk-box\" style=\"overflow:hidden;height:").append(px(boxH))
        sb.append(";background:").append(bg ?: "var(--nga-fill-light)").append("\">")
        sb.append("<div class=\"bb-fixblk-inner\" style=\"margin:auto;overflow:hidden;position:relative;z-index:0;height:")
        sb.append(px(boxH))
        if (boxMaxW > 0) {
            sb.append(";max-width:").append(px(boxMaxW)).append(";min-width:").append(px(boxW))
        } else {
            sb.append(";width:").append(px(boxW))
        }
        if (bg2 != null) sb.append(";background:").append(bg2)
        sb.append("\">")
        sb.append(childrenInlineDropBlank(tag))
        sb.append("</div></div></div>")
    }

    private fun px(em: Float): String = num(em * FIX_EM) + "px"

    private fun renderStyle(tag: TagNode) {
        val args = parseFixArgs(tag.rawParams)
        val css = styleCss(args)
        val src = argsFirst(args, "src")
        if (src != null && Regex("""^(?:\./|https?://)""").containsMatchIn(src)) {
            val url = options.urlRewriter?.image(src)
            if (url != null) {
                sb.append("<img src=\"").append(esc(url)).append("\"")
                appendImageFallback(src, url)
                sb.append(">")
                return
            }
        }
        sb.append("<div class=\"bb-style\" style=\"").append(css).append("\">")
        sb.append(childrenInlineDropBlank(tag))
        sb.append("</div>")
    }

    /** `[style]` 参数 → CSS（web-vite styleCssOf 的移植）。 */
    private fun styleCss(args: FixArgs): String {
        val css = StringBuilder("display:inline-block;")
        val transforms = mutableListOf<String>()
        emNum(argsFirst(args, "rotate")).takeIf { it != 0f }?.let { transforms.add("rotate(${num(it)}deg)") }
        emNum(argsFirst(args, "scale")).takeIf { it != 0f }?.let { transforms.add("scale(${num(it)})") }
        if (transforms.isNotEmpty()) css.append("transform:").append(transforms.joinToString(" ")).append(";")

        for (box in listOf("margin", "padding")) {
            val vals = argsValues(args, box).mapNotNull { emPx(it) }
            if (vals.isNotEmpty()) css.append(box).append(':').append(vals.joinToString(" ")).append(';')
        }
        if (argsFirst(args, "clear") == "both") css.append("clear:both;")
        when (argsFirst(args, "float")) {
            "left" -> css.append("float:left;")
            "right" -> css.append("float:right;")
        }
        var absolute = false
        for (pos in listOf("top", "right", "bottom", "left")) {
            emPx(argsFirst(args, pos))?.let {
                absolute = true
                css.append(pos).append(':').append(it).append(';')
            }
        }
        if (argsHas(args, "aligntobottom")) {
            absolute = true
            if (!argsHas(args, "bottom")) css.append("bottom:0;")
        }
        if (absolute) css.append("position:absolute;")
        when (argsFirst(args, "align")) {
            "justify-all" -> css.append("text-align:justify;")
            "center" -> css.append("text-align:center;")
            "left" -> css.append("text-align:left;")
            "right" -> css.append("text-align:right;")
        }
        for (prop in listOf("border-radius", "line-height", "width", "height")) {
            emPx(argsFirst(args, prop))?.let { css.append(prop).append(':').append(it).append(';') }
        }
        val fontVals = argsValues(args, "font")
        if (fontVals.isNotEmpty()) {
            emPx(fontVals[0])?.let { css.append("font-size:").append(it).append(';') }
            for (extra in fontVals.drop(1)) {
                hexColor(extra)?.let { css.append("color:").append(it).append(';') }
                if (extra == "serif") css.append("font-family:serif;")
            }
        }
        hexColor(argsFirst(args, "background"))?.let { css.append("background:").append(it).append(';') }
        hexColor(argsFirst(args, "color"))?.let { css.append("color:").append(it).append(';') }
        argsFirst(args, "background-repeat")?.let {
            css.append("background-repeat:").append(if (emNum(it) != 0f) "repeat" else "no-repeat").append(';')
        }
        argsFirst(args, "filter-drop-shadow")?.let { shadow ->
            val co = Regex("#[0-9a-fA-F]{3,8}").find(shadow)?.value
            if (co != null) {
                val nums = shadow.replace(co, "").let { s ->
                    Regex("-?[\\d.]+%?").findAll(s).map { m ->
                        val v = m.value
                        if (v.endsWith("%")) v else "${v}em"
                    }.toList()
                }
                if (nums.isNotEmpty()) css.append("filter:drop-shadow(").append(nums.joinToString(" ")).append(' ').append(co).append(");")
            }
        }
        // dybg：背景图（缩放%;x%;y%;横向活动;纵向活动;./路径）——对齐 web-vite 铺图尺寸与初始位置
        argsFirst(args, "dybg")?.let { dybg ->
            val segs = dybg.split(';')
            val path = segs.firstOrNull { it.startsWith("./") || it.startsWith("http") }
            val nums = segs.filter { Regex("""^-?[\d.]+%?$""").matches(it) }
            val url = path?.let { options.urlRewriter?.image(it) }
            if (url != null) {
                css.append("background-image:url('").append(esc(url)).append("');")
                nums.getOrNull(0)?.let { css.append("background-size:").append(num(emNum(it))).append("%;") }
                val px = nums.getOrNull(1) ?: "0%"
                val py = nums.getOrNull(2) ?: "0%"
                css.append("background-position:").append(px).append(' ').append(py).append(';')
                css.append("background-repeat:no-repeat;transition:background-position 0.1s linear;")
            }
        }
        return css.toString()
    }

    // ---------- 样式换算 ----------

    private fun cssColor(arg: String?): String {
        val v = arg?.trim()?.lowercase() ?: return "inherit"
        // CSS 认识的颜色名/rgb()/#hex 直接透传（完整标准命名色表，含 tomato/chocolate/coral 等）
        return when {
            Regex("^rgb\\([0-9,\\s]+\\)$").matches(v) || v.startsWith("#") -> v
            CssColors.named(v) != null -> v
            else -> "inherit"
        }
    }

    private fun cssSize(arg: String?): String {
        val v = arg?.trim() ?: return "100%"
        val pct = if (v.endsWith("%")) {
            (v.dropLast(1).toFloatOrNull() ?: 100f).coerceIn(50f, 250f)
        } else {
            when (v.toIntOrNull()) {
                0 -> 75f; 1 -> 90f; 2 -> 100f; 3 -> 115f; 4 -> 130f
                else -> 100f
            }
        }
        return "${num(pct)}%"
    }

    private companion object {
        const val FIX_EM = 13
    }
}
