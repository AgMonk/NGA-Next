/*
 * 6.13 / D7 相册：图片收集与封面规则（官方 bbscode.js:711-737）。
 */

package com.nga.bbscode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BbsCodeAlbumTest {

    private fun album(src: String): TagNode = parse(src).children.filterIsInstance<TagNode>().first()

    @Test
    fun `裸地址每行一张 空白与全角空格都切`() {
        val images = BbsCodeAlbum.imagesOf(
            album("[album]https://a.example/1.jpg\n./mon_1.jpg\u3000https://a.example/2.jpg[/album]"),
        )
        assertEquals(listOf("https://a.example/1.jpg", "./mon_1.jpg", "https://a.example/2.jpg"), images)
    }

    @Test
    fun `img 与 url 包裹的地址都收`() {
        val images = BbsCodeAlbum.imagesOf(
            album("[album][img]https://a.example/1.jpg[/img][url=https://a.example/2.jpg]看图[/url][/album]"),
        )
        assertEquals(listOf("https://a.example/1.jpg", "https://a.example/2.jpg"), images)
    }

    @Test
    fun `只认 http 与点斜杠 去重保序`() {
        val images = BbsCodeAlbum.imagesOf(
            album("[album]ftp://x/1.jpg https://a.example/1.jpg https://a.example/1.jpg ./b.jpg[/album]"),
        )
        assertEquals(listOf("https://a.example/1.jpg", "./b.jpg"), images)
    }

    /** 打回回归（tid=48077781 5 楼）：真实帖子里的相册地址**不一定带 `./`**，不能因此判丢。 */
    @Test
    fun `无点斜杠前缀的相对路径也收`() {
        val images = BbsCodeAlbum.imagesOf(
            album("[album]mon_202612/15/-abc.jpg\n/attachments/mon_202612/15/d.png\nplain.gif[/album]"),
        )
        assertEquals(
            listOf("mon_202612/15/-abc.jpg", "/attachments/mon_202612/15/d.png", "plain.gif"),
            images,
        )
        // 不是图片后缀的裸词仍然丢掉，避免把说明文字当图片
        assertTrue(BbsCodeAlbum.imagesOf(album("[album]说明文字 2026 年度合集[/album]")).isEmpty())
    }

    /** 相册里用 `[attach]落盘名[/attach]` 的写法：名字交给调用方查附件表。 */
    @Test
    fun `相册内的 attach 落盘名能被取出来`() {
        val node = album("[album][attach]-abc.jpg[/attach][attach]-def.png[/attach][img]https://a.example/1.jpg[/img][/album]")
        assertEquals(listOf("-abc.jpg", "-def.png"), BbsCodeAlbum.attachNamesOf(node))
    }

    @Test
    fun `封面 首图 附件域补 thumb`() {
        assertEquals("./mon_1.jpg.thumb.jpg", BbsCodeAlbum.coverOf(listOf("./mon_1.jpg", "./mon_2.jpg")))
        assertEquals(
            "https://img.nga.cn/attachments/a.jpg.thumb.jpg",
            BbsCodeAlbum.coverOf(listOf("https://img.nga.cn/attachments/a.jpg")),
        )
        // 已带 thumb 不重复追加
        assertEquals("./a.jpg.thumb.jpg", BbsCodeAlbum.coverOf(listOf("./a.jpg.thumb.jpg")))
        // 站外图不补后缀
        assertEquals("https://a.example/1.jpg", BbsCodeAlbum.coverOf(listOf("https://a.example/1.jpg")))
        assertNull(BbsCodeAlbum.coverOf(emptyList()))
    }

    @Test
    fun `标题缺省与自定义`() {
        assertEquals("查看相册", BbsCodeAlbum.titleOf(album("[album][img]https://a.example/1.jpg[/img][/album]")))
        assertEquals("旅行", BbsCodeAlbum.titleOf(album("[album=旅行][img]https://a.example/1.jpg[/img][/album]")))
    }

    @Test
    fun `引擎 B 渲染封面与张数`() {
        val html = renderBbsCodeHtml(
            parse("[album=旅行][img]https://a.example/1.jpg[/img][img]https://a.example/2.jpg[/img][/album]").children,
            HtmlRenderOptions(urlRewriter = object : HtmlUrlRewriter {
                override fun image(raw: String): String? = raw
                override fun smile(node: TagNode): String? = null
            }),
        )
        assertTrue(html.contains("bb-album-cover"), html)
        assertTrue(html.contains("""data-images="https://a.example/1.jpg|https://a.example/2.jpg""""), html)
        assertTrue(html.contains("旅行"), html)
        assertTrue(html.contains("共 2 张图片"), html)
    }

    @Test
    fun `空相册给占位`() {
        val html = renderBbsCodeHtml(parse("[album]这里没有图片[/album]").children)
        assertTrue(html.contains("[相册]"), html)
    }

    /** 相册里只有 `[attach]落盘名[/attach]`（真实帖写法）：靠注入的附件表补地址后再出封面。 */
    @Test
    fun `相册用 attach 引用附件时也能出封面`() {
        val resolver = object : HtmlAttachResolver {
            override fun attach(raw: String): HtmlAttach? =
                if (raw.trim() == "-abc.jpg") {
                    HtmlAttach(
                        url = "https://img.nga.cn/attachments/mon_202612/15/-abc.jpg",
                        isImage = true,
                        label = "照片.jpg",
                    )
                } else {
                    null
                }
        }
        val html = renderBbsCodeHtml(
            parse("[album=旅行][attach]-abc.jpg[/attach][/album]").children,
            HtmlRenderOptions(urlRewriter = object : HtmlUrlRewriter {
                override fun image(raw: String): String? = raw
                override fun smile(node: TagNode): String? = null
            }, attachResolver = resolver),
        )
        assertTrue(html.contains("bb-album-cover"), html)
        assertTrue(html.contains("共 1 张图片"), html)
    }
}
