/*
 * BbsCodeHtml 单测：AST → HTML 的关键语义逐条钉住。
 * 断言用「包含关键片段」而不是整串相等，避免脆弱；结构类的（列表/表格）才做全串。
 */

package com.nga.bbscode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BbsCodeHtmlTest {

    private fun render(src: String, rewriter: HtmlUrlRewriter? = null): String =
        renderBbsCodeHtml(parse(src).children, HtmlRenderOptions(urlRewriter = rewriter))

    // ---------- 附件（6.13） ----------

    /** `[attach]` 命中附件表：图片也只出附件行（不出 <img>），文件出下载行，认不出降级占位。 */
    @Test
    fun `attach resolved by app table renders file row not image`() {
        val resolver = object : HtmlAttachResolver {
            override fun attach(raw: String): HtmlAttach? = when (raw.trim()) {
                "img.jpg" -> HtmlAttach(
                    url = "https://img.nga.cn/attachments/mon/a.jpg",
                    isImage = true,
                    label = "捕获.PNG",
                    sizeText = "146 KB",
                )
                "doc.zip" -> HtmlAttach(
                    url = "https://img.nga.cn/attachments/mon/a.zip",
                    isImage = false,
                    label = "资料.zip",
                    sizeText = "2.0 MB",
                )
                else -> null
            }
        }
        val options = HtmlRenderOptions(attachResolver = resolver)

        // 命中的图片附件：附件行 / 链接，绝不输出 <img>
        val imgHtml = renderBbsCodeHtml(parse("[attach]img.jpg[/attach]").children, options)
        assertFalse(imgHtml.contains("<img"), imgHtml)
        assertTrue(imgHtml.contains("""class="bb-link bb-attach""""), imgHtml)
        assertTrue(imgHtml.contains("捕获.PNG"), imgHtml)

        val fileHtml = renderBbsCodeHtml(parse("[attach]doc.zip[/attach]").children, options)
        assertTrue(fileHtml.contains("""class="bb-link bb-attach""""), fileHtml)
        assertTrue(fileHtml.contains("""href="https://img.nga.cn/attachments/mon/a.zip""""), fileHtml)
        assertTrue(fileHtml.contains("资料.zip"), fileHtml)
        assertTrue(fileHtml.contains("(2.0 MB)"), fileHtml)
        assertFalse(fileHtml.contains("<img"), fileHtml)

        // 认不出 → 不猜地址，走附件占位分支
        val missHtml = renderBbsCodeHtml(parse("[attach]未知.bin[/attach]").children, options)
        assertTrue(missHtml.contains("[附件"), missHtml)
        assertFalse(missHtml.contains("<img"), missHtml)
    }

    /** 没有注入解析器时：`[attach]路径` 出附件链接 / 占位，不猜图片（不出 <img>）。 */
    @Test
    fun `attach without resolver renders attach link not image`() {
        val html = render("[attach]./mon_202301/a.jpg[/attach]", rewriter = object : HtmlUrlRewriter {
            override fun image(raw: String): String? = "https://img.nga.cn/attachments/" + raw.removePrefix("./")
            override fun smile(node: TagNode): String? = null
        })
        assertFalse(html.contains("<img"), html)
        assertTrue(html.contains("""class="bb-link bb-attach""""), html)
        assertTrue(html.contains("a.jpg"), html)
    }

    // ---------- 骰子 ----------

    @Test
    fun `dice renders roll expression breakdown and total`() {
        val html = renderBbsCodeHtml(
            parse("[dice]2d6+3[/dice]").children,
            HtmlRenderOptions(authorId = 1L, topicId = 2L, postId = 3L),
        )
        assertTrue(html.contains("ROLL : 2d6+3</b>="), html)
        assertTrue(html.contains("+d6("), html)
        assertTrue(html.contains("<b>"), html)
        // 官方 `table.dice` 是带边框的结果框：块级容器 + 表达式段与总和加粗
        assertTrue(html.contains("""<div class="bb-dice"><b>ROLL : 2d6+3</b>="""), html)
        assertTrue(html.contains("=<b>"), html)
        // 不再残留旧的纯占位文案 `[骰子: ...]`
        assertFalse(html.contains("[骰子:"), html)
    }

    @Test
    fun `dice invalid expression degrades to muted placeholder`() {
        val html = renderBbsCodeHtml(parse("[dice]abc[/dice]").children, HtmlRenderOptions())
        assertTrue(html.contains("""[骰子: abc]"""), html)
        assertFalse(html.contains("ROLL :"), html)
    }

    @Test
    fun `dice seed metadata changes deterministic result`() {
        val a = renderBbsCodeHtml(parse("[dice]1d100[/dice]").children, HtmlRenderOptions(postId = 1L))
        val b = renderBbsCodeHtml(parse("[dice]1d100[/dice]").children, HtmlRenderOptions(postId = 2L))
        assertTrue(a.contains("<b>26</b>"), a)
        assertTrue(b.contains("<b>30</b>"), b)
    }

    // ---------- 行内 ----------

    @Test
    fun `basic inline styles`() {
        // [del] 是删除线（[s] 是表情别名，无参数时按文本保留——解析层契约）
        val html = render("[b]粗[/b][i]斜[/i][u]下[/u][del]删[/del][sup]上[/sup][sub]下[/sub]")
        assertTrue(html.contains("<b>粗</b>"))
        assertTrue(html.contains("<i>斜</i>"))
        assertTrue(html.contains("<u>下</u>"))
        assertTrue(html.contains("<s>删</s>"))
        assertTrue(html.contains("<sup>上</sup>"))
        assertTrue(html.contains("<sub>下</sub>"))
    }

    @Test
    fun `color hex rgb named`() {
        assertTrue(render("[color=#ff0000]x[/color]").contains("""style="color:#ff0000""""))
        assertTrue(render("[color=rgb(1,2,3)]x[/color]").contains("color:rgb(1,2,3)"))
        assertTrue(render("[color=crimson]x[/color]").contains("color:crimson"))
        // 标准 CSS 命名色（之前缺 tomato/chocolate/coral/orangered/deeppink 等）
        assertTrue(render("[color=tomato]x[/color]").contains("color:tomato"))
        assertTrue(render("[color=chocolate]x[/color]").contains("color:chocolate"))
        assertTrue(render("[color=coral]x[/color]").contains("color:coral"))
        assertTrue(render("[color=orangered]x[/color]").contains("color:orangered"))
        assertTrue(render("[color=deeppink]x[/color]").contains("color:deeppink"))
        assertTrue(render("[color=purple]x[/color]").contains("color:purple"))
        // 未知颜色名降级 inherit，不吞文本
        assertTrue(render("[color=nosuch]字[/color]").contains(">字<"))
        assertTrue(render("[color=nosuch]字[/color]").contains("color:inherit"))
    }

    @Test
    fun `size percent and nga tiers`() {
        assertTrue(render("[size=150%]x[/size]").contains("font-size:150%"))
        assertTrue(render("[size=3]x[/size]").contains("font-size:115%"))
        assertTrue(render("[size=0]x[/size]").contains("font-size:75%"))
    }

    @Test
    fun `heading is bold`() {
        assertTrue(render("[h]标题[/h]").contains("<b>标题</b>"))
    }

    // ---------- 链接 ----------

    @Test
    fun `url with and without arg`() {
        val withArg = render("[url=https://bbs.nga.cn]文字[/url]")
        assertTrue(withArg.contains("""href="https://bbs.nga.cn""""))
        assertTrue(withArg.contains(">[文字]</a>"))
        val noArg = render("[url]https://bbs.nga.cn[/url]")
        assertTrue(noArg.contains("""href="https://bbs.nga.cn""""))
    }

    @Test
    fun `internal link carries data attrs`() {
        val html = render("[tid=47389174]看看[/tid]")
        assertTrue(html.contains("""data-tag="tid""""))
        assertTrue(html.contains("""data-id="47389174""""))
        assertTrue(html.contains(">[看看]</a>"))
        assertTrue(html.contains("nga-int"))
    }

    @Test
    fun `at user`() {
        // [at] 是非自闭合标签：必须带闭合标记才进 AST（[at=名] 不闭合会被解析层当文本保留）
        // 显示口径与官方/ web-vite 一致：`@名字`，不再带方括号
        assertTrue(render("[at]某人[/at]").contains(">@某人<"))
    }

    @Test
    fun `linkify plain text urls`() {
        val html = render("看这个 https://img4.nga.cn/a.gif 看完")
        assertTrue(html.contains("""<a class="bb-link" href="https://img4.nga.cn/a.gif">[https://img4.nga.cn/a.gif]</a>"""))
        // URL 之外的原文本不丢
        assertTrue(html.contains("看这个 "))
    }

    // ---------- 表情 / 图片 ----------

    @Test
    fun `smile uses rewriter and falls back`() {
        val rewriter = object : HtmlUrlRewriter {
            override fun image(raw: String): String? = null
            override fun smile(node: TagNode): String? = "https://img4.nga.cn/smile.gif".takeIf { node.name == "smile" }
        }
        assertTrue(render("[s:ac:愁]", rewriter).contains("""class="bb-smile" src="https://img4.nga.cn/smile.gif""""))
        // 无 rewriter：降级占位不吞内容
        assertTrue(render("[s:ac:愁]").contains("[表情]"))
    }

    @Test
    fun `image relative path through rewriter`() {
        val rewriter = object : HtmlUrlRewriter {
            override fun image(raw: String): String? =
                "https://img.nga.cn/attachments/${raw.removePrefix("./")}".takeIf { raw.startsWith("./") }
            override fun smile(node: TagNode): String? = null
        }
        val html = render("[img]./mon_202608/x.jpg[/img]", rewriter)
        assertTrue(html.contains("""class="bb-img" src="https://img.nga.cn/attachments/mon_202608/x.jpg""""))
        // 纯数字 aid：无法映射时占位（不猜 URL）
        assertTrue(render("[attach]12345[/attach]").contains("[附件 #12345]"))
        // rewriter 返回 null：占位
        assertTrue(render("[img]./mon_x.jpg[/img]").contains("[图片]"))
    }

    @Test
    fun `image fallback is rendered as data-fallback for webview onerror`() {
        val rewriter = object : HtmlUrlRewriter {
            override fun image(raw: String): String? = "https://img.nga.cn/${raw.removePrefix("./")}"
            override fun imageFallback(raw: String): String? = image(raw)?.removeSuffix(".medium.jpg")
            override fun smile(node: TagNode): String? = null
        }
        val html = render("[img]./mon_a.jpg.medium.jpg[/img]", rewriter)
        assertTrue(
            html.contains(
                """src="https://img.nga.cn/mon_a.jpg.medium.jpg" data-fallback="https://img.nga.cn/mon_a.jpg"""",
            ),
        )
        // 无缩略后缀时回退地址与首选相同，不输出冗余属性
        assertFalse(render("[img]./mon_b.jpg[/img]", rewriter).contains("data-fallback"))
    }

    // ---------- 引用 / 折叠 / 列表 / 代码 ----------

    @Test
    fun `quote plain body without special header`() {
        val html = render("[quote]Reply to 楼主 by 某人[/quote]正文")
        assertTrue(html.contains("""<blockquote class="bb-quote">"""))
        // 对齐 web-vite：无 value 不生成引用头，子内容按普通 BBCode 完整保留渲染
        assertFalse(html.contains("bb-quote-from"))
        assertTrue(html.contains("Reply to 楼主 by 某人"))
        assertTrue(html.endsWith("正文"))
        val withValue = render("[quote=某人]引用正文[/quote]")
        assertTrue(withValue.contains("""<div class="bb-quote-head">引用 某人</div>"""))
        assertTrue(withValue.contains("引用正文"))
    }

    @Test
    fun `collapse details summary and randomblock`() {
        val html = render("[collapse=点我看]内容[/collapse]")
        assertTrue(html.contains("""<details class="bb-collapse"><summary>点我看</summary>"""))
        assertTrue(html.contains("内容</details>"))
        // randomblock 多图渲染为轮播；无图片/版头布局块退回子节点
        assertTrue(render("[randomblock]x[/randomblock]").contains("x"))
        val passthrough = object : HtmlUrlRewriter {
            override fun image(raw: String): String = raw
            override fun smile(node: TagNode): String? = null
        }
        val carousel = render(
            "[randomblock][img]https://img.nga.cn/a.jpg[/img][img]https://img.nga.cn/b.jpg[/img][/randomblock]",
            passthrough,
        )
        assertTrue(carousel.contains("bb-carousel"))
        assertEquals(2, Regex("bb-carousel-slide").findAll(carousel).count())
        assertTrue(carousel.contains("a.jpg") && carousel.contains("b.jpg"))
        assertEquals(2, Regex("class=\"bb-carousel-dot[ \"]").findAll(carousel).count())
        // 连续的多个 randomblock（每块一张图）合并成一个轮播图
        val grouped = render(
            "[randomblock][img]https://img.nga.cn/a.jpg[/img][/randomblock]\n" +
                "[randomblock][img]https://img.nga.cn/b.jpg[/img][/randomblock]\n" +
                "[randomblock][img]https://img.nga.cn/c.jpg[/img][/randomblock]",
            passthrough,
        )
        assertEquals(1, Regex("class=\"bb-carousel\"").findAll(grouped).count())
        assertEquals(3, Regex("bb-carousel-slide").findAll(grouped).count())
        assertTrue(grouped.contains("data-count=\"3\""))
        assertTrue(grouped.contains("a.jpg") && grouped.contains("b.jpg") && grouped.contains("c.jpg"))
        // tid=38789197 的 randomblock 内是一整个 fixsize 版头：直接渲染该版头，不拆成轮播
        val header = render(
            "[randomblock][fixsize height 19.3 width 90 153 background #080605]" +
                "[style width 50% height 100% left 0 top 0][img]./mon_202603/17/mask.png[/img][/style]" +
                "[/fixsize][/randomblock]",
        )
        assertFalse(header.contains("bb-carousel"))
        assertTrue(header.contains("bb-fixblk"))
        assertTrue(header.contains("bb-style"))
    }

    @Test
    fun `link tags render rich inner children and bbslink`() {
        val urlHtml = render("[url=https://a.com][b]粗体[/b]链接[/url]")
        assertTrue(urlHtml.contains("""<a class="bb-link" href="https://a.com">[<b>粗体</b>链接]</a>"""))
        val tidHtml = render("[tid=42][i]主题[/i][/tid]")
        assertTrue(tidHtml.contains("""data-tag="tid" data-id="42">[<i>主题</i>]</a>"""))
        val pidHtml = render("[pid=9001][b]回复[/b][/pid]")
        assertTrue(pidHtml.contains("""data-tag="pid" data-id="9001">[<b>回复</b>]</a>"""))
        val bbsHtml = render("[bbslink=https://bbs.nga.cn/read.php?tid=1][b]看帖[/b][/bbslink]")
        assertTrue(bbsHtml.contains("""<a class="bb-link" href="https://bbs.nga.cn/read.php?tid=1">[<b>看帖</b>]</a>"""))
        val fallbackTid = render("[tid=42][/tid]")
        assertTrue(fallbackTid.contains("""data-tag="tid" data-id="42">[[tid=42]]</a>"""))
    }

    @Test
    fun `list ordered and unordered`() {
        val ol = render("[list=1][*]甲[*]乙[/list]")
        assertTrue(ol.contains("<ol><li>甲</li><li>乙</li></ol>"))
        val ul = render("[list][*]甲[*]乙[/list]")
        assertTrue(ul.contains("<ul><li>甲</li><li>乙</li></ul>"))
    }

    @Test
    fun `code pre escaped`() {
        val html = render("[code]<b>x & y[/code]")
        assertTrue(html.contains("""<pre class="bb-code">"""))
        assertFalse(html.contains("<pre class=\"bb-code\"><b>"))
        assertTrue(html.contains("&lt;b&gt;x &amp; y"))
    }

    // ---------- 表格 ----------

    @Test
    fun `table with merged cells`() {
        val html = render("[table][tr][td]A[/td][td colspan=2 rowspan=1 top]B[/td][/tr][/table]")
        assertTrue(html.contains("""<table class="bb-table">"""))
        assertTrue(html.contains("<tr><td>A</td>"))
        assertTrue(html.contains("""<td colspan="2" rowspan="1" style="vertical-align:top;">B</td>"""))
    }

    @Test
    fun `table width percent and th row`() {
        val html = render("[table width=60][tr th][td]头[/td][/tr][/table]")
        assertTrue(html.contains("""style="width:60%""""))
        assertTrue(html.contains("<th>头</th>"))
    }

    // ---------- 版头 ----------

    @Test
    fun `fixsize renders three layer box`() {
        val html = render("[fixsize height 19.3 width 90 153 background #080605]内容[/fixsize]")
        assertTrue(html.contains("""class="bb-fixblk""""))
        assertTrue(html.contains("height:250.9px")) // 19.3 * 13
        assertTrue(html.contains("max-width:1989px")) // 153 * 13
        assertTrue(html.contains("min-width:1170px")) // 90 * 13
        assertTrue(html.contains("background:#080605"))
        assertTrue(html.contains("内容"))
    }

    @Test
    fun `fixsize out of range degrades to plain div`() {
        val html = render("[fixsize height 500 width 90]内容[/fixsize]")
        assertFalse(html.contains("bb-fixblk"))
        assertTrue(html.contains("内容"))
    }

    @Test
    fun `style absolute positioning and font`() {
        val html = render("[style left 1 top 0.5 font 2 #fff serif]徽标[/style]")
        assertTrue(html.contains("""class="bb-style""""))
        assertTrue(html.contains("position:absolute"))
        assertTrue(html.contains("left:13px"))
        assertTrue(html.contains("top:6.5px"))
        assertTrue(html.contains("font-size:26px"))
        assertTrue(html.contains("color:#fff"))
        assertTrue(html.contains("font-family:serif"))
    }

    @Test
    fun `style percent sizes drop blank newlines and dybg background`() {
        val rewriter = object : HtmlUrlRewriter {
            override fun image(raw: String): String? = "https://img.nga.cn/attachments/${raw.removePrefix("./")}".takeIf { raw.startsWith("./") }
            override fun smile(node: TagNode): String? = null
        }
        val html = render(
            "[style width 50% height 100% left 0 top 0 dybg 125%;50%;50%;8%;8%;./mon_202612/16/bg.webp]<br/>" +
                "[img]./mon_202603/17/mask.png[/img][/style]",
            rewriter,
        )
        // 百分比尺寸不再被 toFloatOrNull 吞掉
        assertTrue(html.contains("width:50%"))
        assertTrue(html.contains("height:100%"))
        // style 内的空换行被过滤，不把绝对定位内容下推
        assertFalse(html.contains("<br>"))
        // dybg 输出背景图尺寸/位置/不重复/过渡，对齐 web-vite
        assertTrue(html.contains("background-image:url('https://img.nga.cn/attachments/mon_202612/16/bg.webp')"))
        assertTrue(html.contains("background-size:125%"))
        assertTrue(html.contains("background-position:50% 50%"))
        assertTrue(html.contains("background-repeat:no-repeat"))
        assertTrue(html.contains("transition:background-position 0.1s linear"))
    }

    @Test
    fun `fixsize drops blank lines before absolute children`() {
        val html = render("[fixsize height 19.3 width 90 153]<br/><br/>[style left 0 top 0]x[/style][/fixsize]")
        assertTrue(html.contains("bb-fixblk"))
        assertTrue(html.contains("class=\"bb-style\""))
        // 版头内容前不应有 <br><br> 把遮罩图往下推
        assertFalse(Regex("bb-fix-inner\">\\s*<br>").containsMatchIn(html))
    }

    @Test
    fun `style src renders img`() {
        val rewriter = object : HtmlUrlRewriter {
            override fun image(raw: String): String? = "https://img.nga.cn/p.png".takeIf { raw.startsWith("./") }
            override fun smile(node: TagNode): String? = null
        }
        val html = render("[style src=./mon_x.png width 5]fallback[/style]", rewriter)
        assertTrue(html.contains("""src="https://img.nga.cn/p.png""""))
        assertFalse(html.contains("fallback"))
    }

    // ---------- 降级 ----------

    @Test
    fun `unknown tag keeps raw text`() {
        // 解析层不认识未知标签 → 整段（含闭合标记）按纯文本保留（§9.36：不吞文本）
        val html = render("[mytag=1]正文[/mytag]")
        assertTrue(html.contains("[mytag=1]正文[/mytag]"))
    }

    @Test
    fun `newline becomes br and text escaped`() {
        val html = render("行一\n<b>加</b> & <")
        assertTrue(html.contains("行一<br>"))
        assertTrue(html.contains("&lt;b&gt;"))
        assertTrue(html.contains("&amp; &lt;"))
    }

    @Test
    fun `float collapse drops blank lines before block tags`() {
        val html = render("[r][img]https://x/a.png[/img][/r]\n\n[quote]引[/quote]")
        // [r] 后的两个换行被折叠，quote 紧跟
        assertFalse(html.contains("</div><br><br><blockquote"))
        assertTrue(html.contains("<blockquote"))
    }
}
