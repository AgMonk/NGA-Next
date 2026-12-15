/*
 * 6.9 媒体：`[img]` / `[flash]` / `[media]` / `[iframe]` 的地址提取与后缀分派
 * （对齐 web-vite `utils/media.ts` 与 `BbsCodeRender.vue` 的 `mediaUrlOf`）。
 */

package com.nga.bbscode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BbsCodeMediaTest {

    private fun tag(src: String): TagNode = parse(src).children.filterIsInstance<TagNode>().first()

    private fun html(src: String): String = renderBbsCodeHtml(
        parse(src).children,
        HtmlRenderOptions(urlRewriter = object : HtmlUrlRewriter {
            override fun image(raw: String): String? =
                if (raw.startsWith("./")) "https://img.nga.cn/attachments/" + raw.removePrefix("./") else raw
            override fun smile(node: TagNode): String? = null
        }),
    )

    @Test
    fun `地址位置 尺寸参数与类型提示都不算地址`() {
        assertEquals("https://a.example/1.jpg", BbsCodeMedia.addressOf(tag("[img=800,600]https://a.example/1.jpg[/img]")))
        assertEquals("./mon/a.mp4", BbsCodeMedia.addressOf(tag("[flash=video]./mon/a.mp4[/flash]")))
        assertEquals("./mon/a.mp3", BbsCodeMedia.addressOf(tag("[media=audio]./mon/a.mp3[/media]")))
        // 老写法：地址落在参数位
        assertEquals("https://a.example/v.mp4", BbsCodeMedia.addressOf(tag("[flash=https://a.example/v.mp4]视频[/flash]")))
    }

    @Test
    fun `后缀分派 标签名不作数`() {
        assertEquals(BbsMediaKind.VIDEO, BbsCodeMedia.kindOf("./mon/a.mp4"))
        assertEquals(BbsMediaKind.AUDIO, BbsCodeMedia.kindOf("./mon/a.mp3"))
        assertEquals(BbsMediaKind.IMAGE, BbsCodeMedia.kindOf("./mon/a.JPG"))
        assertEquals(BbsMediaKind.OTHER, BbsCodeMedia.kindOf("https://a.example/old.swf"))
        assertEquals(BbsMediaKind.OTHER, BbsCodeMedia.kindOf(""))
        // 查询串/哈希不参与扩展名判断
        assertEquals(BbsMediaKind.VIDEO, BbsCodeMedia.kindOf("https://a.example/d?filename=x.mp4"))
        assertEquals(BbsMediaKind.IMAGE, BbsCodeMedia.kindOf("https://a.example/a.png#x"))
    }

    @Test
    fun `展示文件名 优先 filename 参数再退路径末段`() {
        assertEquals("原片.MP4", BbsCodeMedia.nameOf("https://a.example/d?filename=%E5%8E%9F%E7%89%87.MP4&x=1"))
        assertEquals("a.mp4", BbsCodeMedia.nameOf("https://a.example/mon/a.mp4"))
        assertEquals("a.mp4", BbsCodeMedia.nameOf("./mon/a.mp4"))
    }

    @Test
    fun `引擎 B 出 video audio img 与链接`() {
        val video = html("[flash]./mon/a.mp4[/flash]")
        assertTrue(video.contains("<video"), video)
        assertTrue(video.contains("src=\"https://img.nga.cn/attachments/mon/a.mp4\""), video)
        assertTrue(video.contains("controls"), video)

        val audio = html("[media]./mon/a.mp3[/media]")
        assertTrue(audio.contains("<audio"), audio)

        // 图塞进 media 也要出图
        val image = html("[media]./mon/a.jpg[/media]")
        assertTrue(image.contains("<img class=\"bb-img\""), image)

        // 混写：mp4 塞进 img 不能当图片
        val mixed = html("[img]./mon/a.mp4[/img]")
        assertTrue(mixed.contains("<video"), mixed)

        // 老 swf 降级成链接，不吞内容
        val other = html("[flash]https://a.example/old.swf[/flash]")
        assertTrue(other.contains("class=\"bb-link bb-media\""), other)
        assertTrue(other.contains("href=\"https://a.example/old.swf\""), other)
    }

    @Test
    fun `引擎 B 内嵌 iframe`() {
        val out = html("[iframe]https://a.example/embed/1[/iframe]")
        assertTrue(out.contains("<iframe class=\"bb-iframe\" src=\"https://a.example/embed/1\""), out)
        // 相对地址补成绝对地址，WebView 里才解析得到
        val rel = html("[iframe]./att/1.html[/iframe]")
        assertTrue(rel.contains("src=\"https://img.nga.cn/attachments/att/1.html\""), rel)
        // 空内容给占位
        assertTrue(html("[iframe][/iframe]").contains("[嵌入内容]"))
    }
}
