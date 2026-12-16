package com.nga.bbscode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 与 web-vite `NGA-WEB-VITE/src/utils/bbscode` 对齐的用例集：
 * 前 40 条来自 `NGA-BBSCODE-TO-JSON/typescript/test/test-parser.mjs`，
 * 末尾一组是 Android 侧实测踩过的坑（2026-12-09 / 12-10 tid=48057453、48071974、38789197）。
 */
class BbsCodeParserTest {

    private fun nodes(input: String, options: ParseOptions = ParseOptions()) = parse(input, options).children

    private fun tag(input: String, index: Int = 0): TagNode {
        val node = nodes(input)[index]
        assertTrue(node is TagNode, "期望 TagNode，实际 ${node.type}")
        return node
    }

    // ===== 1. 纯文本 =====
    @Test
    fun `纯文本`() {
        val c = nodes("hello world")
        assertEquals(1, c.size)
        assertEquals("hello world", (c[0] as TextNode).content)
    }

    // ===== 2. 基础样式 =====
    @Test
    fun `加粗`() {
        val b = tag("[b]bold[/b]")
        assertEquals("bold", b.name)
        assertEquals("bold", (b.children[0] as TextNode).content)
    }

    @Test
    fun `斜体`() = assertEquals("italic", tag("[i]italic[/i]").name)

    @Test
    fun `下划线`() = assertEquals("underline", tag("[u]underline[/u]").name)

    @Test
    fun `删除线`() = assertEquals("strikethrough", tag("[del]strike[/del]").name)

    @Test
    fun `颜色合法名`() {
        val c = tag("[color=red]text[/color]")
        assertEquals("color", c.name)
        assertEquals("red", c.params["value"])
    }

    @Test
    fun `颜色HEX值`() = assertEquals("#ff0000", tag("[color=#ff0000]text[/color]").params["value"])

    @Test
    fun `颜色任意值`() = assertEquals("任意值", tag("[color=任意值]text[/color]").params["value"])

    @Test
    fun `字号百分比`() = assertEquals("120%", tag("[size=120%]big[/size]").params["value"])

    @Test
    fun `字体`() = assertEquals("Arial", tag("[font=Arial]text[/font]").params["value"])

    // ===== 3. 嵌套 =====
    @Test
    fun `嵌套样式`() {
        val b = tag("[b]bold [i]italic[/i][/b]")
        assertEquals(2, b.children.size)
        assertEquals("bold ", (b.children[0] as TextNode).content)
        assertEquals("italic", (b.children[1] as TagNode).name)
    }

    @Test
    fun `三层嵌套`() {
        val b = tag("[b][i][u]deep[/u][/i][/b]")
        val i = b.children[0] as TagNode
        val u = i.children[0] as TagNode
        assertEquals("bold", b.name)
        assertEquals("italic", i.name)
        assertEquals("underline", u.name)
    }

    // ===== 4. 链接 =====
    @Test
    fun `URL带参数`() {
        val url = tag("[url=https://nga.178.com]NGA[/url]")
        assertEquals("url", url.name)
        assertEquals("https://nga.178.com", url.params["value"])
    }

    // ===== 5. 引用 =====
    @Test
    fun `简单引用`() {
        val q = tag("[quote]quoted text[/quote]")
        assertEquals("quote", q.name)
        assertEquals("quoted text", (q.children[0] as TextNode).content)
    }

    @Test
    fun `嵌套引用`() {
        val q = tag("[quote]outer [quote]inner[/quote][/quote]")
        assertEquals("quote", (q.children[1] as TagNode).name)
    }

    // ===== 6. 列表 =====
    @Test
    fun `无序列表`() {
        val list = tag("[list][*]a[*]b[*]c[/list]")
        assertEquals("list", list.name)
        assertTrue(list.children.size >= 3)
    }

    @Test
    fun `有序列表带参数`() = assertEquals("1", tag("[list=1][*]a[/list]").params["value"])

    @Test
    fun `无序列表无参数`() = assertNull(tag("[list][*]a[/list]").params["value"])

    // ===== 7. 代码块 =====
    @Test
    fun `代码块内部不递归`() {
        val code = tag("[code]let [b]x[/b] = 1;[/code]")
        assertEquals("code", code.name)
        assertEquals(1, code.children.size)
        assertEquals("let [b]x[/b] = 1;", (code.children[0] as TextNode).content)
    }

    @Test
    fun `带语言代码块`() = assertEquals("javascript", tag("[code=javascript]var x = 1;[/code]").params["value"])

    // ===== 8. 图片 =====
    @Test
    fun `图片`() = assertEquals("img", tag("[img]https://example.com/a.jpg[/img]").name)

    @Test
    fun `img无等号负号参数`() {
        val img = tag("[img-1]url[/img]")
        assertEquals("img", img.name)
        assertEquals("-1", img.params["value"])
    }

    @Test
    fun `img无等号正号参数`() = assertEquals("123", tag("[img123]url[/img]").params["value"])

    @Test
    fun `img无参数`() = assertTrue(tag("[img]url[/img]").params.isEmpty())

    // ===== 9. 表情 =====
    @Test
    fun `数字表情`() {
        val s = tag("[s:1]")
        assertEquals("smile", s.name)
        assertEquals("1", s.params["value"])
    }

    @Test
    fun `分组表情`() = assertEquals("ac:goodjob", tag("[s:ac:goodjob]").params["value"])

    // ===== 10. 内部链接 =====
    @Test
    fun `tid有等号`() {
        val t = tag("[tid=12345]标题[/tid]")
        assertEquals("tid", t.name)
        assertEquals("12345", t.params["value"])
    }

    @Test
    fun `tid无等号`() = assertEquals("123", tag("[tid123]标题[/tid]").params["value"])

    @Test
    fun `pid逗号不分割`() = assertEquals("123,456", tag("[pid=123,456]回复[/pid]").params["value"])

    @Test
    fun `pid无等号`() = assertEquals("123,456", tag("[pid123,456]回复[/pid]").params["value"])

    @Test
    fun `bbslink解析为带参数链接标签并保留子内容`() {
        val t = tag("[bbslink=https://bbs.nga.cn/read.php?tid=1]看帖[/bbslink]")
        assertEquals("bbslink", t.name)
        assertEquals("https://bbs.nga.cn/read.php?tid=1", t.params["value"])
        assertEquals("看帖", t.children.filterIsInstance<TextNode>().joinToString("") { it.content })
    }

    // ===== 11. 换行 =====
    @Test
    fun `br转换换行节点`() {
        val c = nodes("line1<br>line2")
        assertEquals(3, c.size)
        assertTrue(c[1] is NewlineNode)
    }

    @Test
    fun `自闭合br带斜杠`() {
        val c = nodes("a<br/>b")
        assertEquals(3, c.size)
        assertTrue(c[1] is NewlineNode)
    }

    // ===== 12. HTML 实体 =====
    @Test
    fun `HTML实体解码`() =
        assertEquals("Tom & Jerry", (tag("[b]Tom &amp; Jerry[/b]").children[0] as TextNode).content)

    // ===== 13. 混合内容 =====
    @Test
    fun `混合文本和标签`() {
        val c = nodes("你好 [b]世界[/b]！")
        assertEquals(3, c.size)
        assertEquals("你好 ", (c[0] as TextNode).content)
        assertEquals("！", (c[2] as TextNode).content)
    }

    // ===== 14. 骰子 =====
    @Test
    fun `骰子不递归内部`() {
        val d = tag("[dice]2d6+3[/dice]")
        assertEquals("dice", d.name)
        assertEquals("2d6+3", (d.children[0] as TextNode).content)
    }

    // ===== 15. 未闭合 =====
    @Test
    fun `未闭合标签当文本`() {
        val r = parse("[b]test")
        assertTrue(r.children.isNotEmpty())
        assertTrue(r.warnings.any { it.startsWith("Unclosed tag") })
    }

    // ===== 16. td 参数 =====
    @Test
    fun `td宽有等号`() = assertEquals("80", tag("[td width=80]cell[/td]").params["width"])

    @Test
    fun `td宽无等号`() = assertEquals("80", tag("[td width80]cell[/td]").params["width"])

    @Test
    fun `td合并列有等号`() = assertEquals("2", tag("[td colspan=2]cell[/td]").params["colspan"])

    @Test
    fun `td合并列无等号`() = assertEquals("2", tag("[td colspan2]cell[/td]").params["colspan"])

    @Test
    fun `td合并行加top`() {
        val td = tag("[td rowspan3 top]cell[/td]")
        assertEquals("3", td.params["rowspan"])
        assertEquals("top", td.params["verticalAlign"])
    }

    // ===== 17. 其它参数形态 =====
    @Test
    fun `iframe逗号尺寸`() = assertEquals("500,600", tag("[iframe=500,600]http://x[/iframe]").params["value"])

    @Test
    fun `color背景色前缀`() = assertEquals("bgred", tag("[color=bgred]text[/color]").params["value"])

    @Test
    fun `flash视频`() = assertEquals("video", tag("[flash=video]http://x[/flash]").params["value"])

    @Test
    fun `media音频`() = assertEquals("audio", tag("[media=audio]http://x[/media]").params["value"])

    // ===== 18. 版头/高级布局 =====
    @Test
    fun `fixsize空格交替参数`() {
        val f = tag("[fixsize height 19.3 width 60 153 background transparent transparent]x[/fixsize]")
        assertEquals("19.3", f.params["height"])
        assertEquals("60", f.params["width"])
        assertEquals("153", f.params["width_1"])
        assertEquals("transparent", f.params["background"])
        assertEquals("transparent", f.params["background_1"])
    }

    @Test
    fun `style空格交替参数`() {
        val s = tag("[style left 0.3 top 0 width 19 padding 0 0]x[/style]")
        assertEquals("0.3", s.params["left"])
        assertEquals("0", s.params["top"])
        assertEquals("19", s.params["width"])
        assertEquals("0", s.params["padding"])
        assertEquals("0", s.params["padding_1"])
    }

    // ===== 19. 实测坑：表情后紧跟标签不能被吞 =====
    @Test
    fun `表情名不含方括号_后续标签不丢`() {
        val c = nodes("[s:ac:哭笑]<br/>[img]./x.jpg[/img]")
        assertEquals("smile", (c[0] as TagNode).name)
        assertEquals("ac:哭笑", (c[0] as TagNode).params["value"])
        assertTrue(c[1] is NewlineNode)
        assertEquals("img", (c[2] as TagNode).name)
    }

    // ===== 20. 实测坑：未知标签被短别名吞掉（[spoiler] 命中 s）=====
    @Test
    fun `spolier不得被表情别名吞掉`() {
        val c = nodes("[spoiler]隐藏[/spoiler]")
        assertTrue(c.all { it is TextNode }, "未知标签应整体按文本保留，实际 ${c.map { it.type }}")
        assertEquals("[spoiler]隐藏[/spoiler]", (c[0] as TextNode).content)
    }

    @Test
    fun `ispoiler同理`() {
        val c = nodes("[ispoiler]隐藏[/ispoiler]")
        assertTrue(c.all { it is TextNode })
    }

    // ===== 21. 实测坑：表情只认 [s:xxx] =====
    @Test
    fun `裸s无参数按表情节点处理`() {
        // 与 web-vite 等价：`[s]` 无参数，仍解析为自闭合 smile（params 空）；
        // 带字母参数（[s123]、[spoiler]）才按文本保留，见上两条用例。
        val c = nodes("[s]")
        assertEquals(1, c.size)
        assertEquals("smile", (c[0] as TagNode).name)
        assertTrue((c[0] as TagNode).params.isEmpty())
    }

    @Test
    fun `s带数字参数不是表情`() {
        val c = nodes("[s123]")
        assertTrue(c.all { it is TextNode })
    }

    // ===== 22. 实测坑：[fixsize] 无闭合包到作用域末尾 =====
    @Test
    fun `fixsize无闭合包到末尾`() {
        val c = nodes("前[fixsize height 20 width 100]块内")
        assertEquals(2, c.size)
        assertEquals("前", (c[0] as TextNode).content)
        val fix = c[1] as TagNode
        assertEquals("fixsize", fix.name)
        assertEquals("20", fix.params["height"])
        assertEquals("块内", (fix.children[0] as TextNode).content)
    }

    // ===== 23. 实测坑：stripbr 吞掉各种换行形态 =====
    @Test
    fun `stripbr吞掉后续换行`() {
        val c = nodes("x[stripbr]<br/>y")
        assertEquals(1, c.size)
        assertEquals("xy", (c[0] as TextNode).content)
    }

    // ===== 24. 注释标签移除 =====
    @Test
    fun `comment整体移除`() {
        val c = nodes("a[comment // 说明]b")
        assertEquals(1, c.size)
        assertEquals("ab", (c[0] as TextNode).content)
    }

    // ===== 25. Markdown 兼容模式 =====
    @Test
    fun `markdown兼容模式`() {
        val c = nodes("**粗** 与 *斜*", ParseOptions(markdownCompat = true))
        assertEquals("bold", (c[0] as TagNode).name)
        assertEquals("italic", (c[2] as TagNode).name)
    }

    @Test
    fun `默认不启用markdown`() {
        val c = nodes("**粗**")
        assertTrue(c[0] is TextNode)
    }

    // ===== 26. 工具函数 =====
    @Test
    fun `extractText去标签`() {
        assertEquals("你好 世界", extractText("你好 [b]世界[/b]"))
    }

    @Test
    fun `restoreNewlines还原`() {
        assertEquals("a\nb", restoreNewlines("a${NL_PLACEHOLDER}b"))
    }

    @Test
    fun `json输出包含节点信息`() {
        val json = BbsCodeJson.toJson(parse("[b]hello[/b]"))
        assertTrue(json.contains("\"name\":\"bold\""))
        assertTrue(json.contains("\"content\":\"hello\""))
    }

    // ===== 27. 嵌套深度上限 =====
    @Test
    fun `超深嵌套降级为文本`() {
        val deep = "[b]".repeat(30) + "x" + "[/b]".repeat(30)
        val r = parse(deep, ParseOptions(maxDepth = 5))
        assertNotNull(r.children)
        assertTrue(r.warnings.any { it.contains("Maximum nesting depth") })
    }
}
