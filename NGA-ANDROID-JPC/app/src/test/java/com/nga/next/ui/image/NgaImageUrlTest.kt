package com.nga.next.ui.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 图片地址归一（任务 8）。
 *
 * 规则来源：web-vite `utils/imageUrl.ts` 的 `toDirectUrl`，加实测基址
 * `__GLOBAL._ATTACH_BASE_VIEW = img.nga.cn/attachments`（`00-conventions.md` §9.54）。
 */
class NgaImageUrlTest {

    @Test
    fun `相对附件路径按 attachBase 拼`() {
        assertEquals(
            "https://img.nga.cn/attachments/mon_202612/10/a.jpg",
            NgaImageUrl.direct("./mon_202612/10/a.jpg", "img.nga.cn/attachments"),
        )
    }

    @Test
    fun `attachBase 缺失时用默认基址`() {
        assertEquals(
            "https://img.nga.cn/attachments/mon_202612/10/a.jpg",
            NgaImageUrl.direct("mon_202612/10/a.jpg", null),
        )
    }

    @Test
    fun `相对路径自带 attachments 前缀不重复拼`() {
        assertEquals(
            "https://img.nga.cn/attachments/mon_202612/10/a.jpg",
            NgaImageUrl.direct("attachments/mon_202612/10/a.jpg", "img.nga.cn/attachments"),
        )
    }

    @Test
    fun `http 绝对地址升级为 https`() {
        assertEquals(
            "https://i.example.com/a.png",
            NgaImageUrl.direct("http://i.example.com/a.png"),
        )
    }

    @Test
    fun `协议相对地址补 https`() {
        assertEquals("https://img.nga.cn/a.png", NgaImageUrl.direct("//img.nga.cn/a.png"))
    }

    @Test
    fun `站外 https 绝对地址原样保留`() {
        assertEquals(
            "https://raw.giteeusercontent.com/AgMonk/nga-common-asset/raw/master/emotes/x.png",
            NgaImageUrl.direct("https://raw.giteeusercontent.com/AgMonk/nga-common-asset/raw/master/emotes/x.png"),
        )
    }

    @Test
    fun `旧 web 代理前缀还原为直连`() {
        assertEquals(
            "https://img.nga.cn/attachments/mon_x.jpg",
            NgaImageUrl.direct("/static/attach/attachments/mon_x.jpg"),
        )
        assertEquals(
            "https://img4.nga.cn/ngabbs/post/smile/smile.gif",
            NgaImageUrl.direct("/static/res/ngabbs/post/smile/smile.gif"),
        )
    }

    @Test
    fun `无法识别的站内路径判为不可用`() {
        assertNull(NgaImageUrl.direct("/static/other/a.png"))
        assertNull(NgaImageUrl.direct("   "))
        assertNull(NgaImageUrl.direct(null))
    }

    /** 178 全系已失效（2026-12-14 重测连不上），所以候选表里只剩 `img.nga.cn` 一个真节点。 */
    @Test
    fun `站内图床只剩一个可用节点`() {
        val list = NgaImageUrl.candidates("https://img.nga.cn/attachments/mon_x.jpg")
        assertEquals(listOf("https://img.nga.cn/attachments/mon_x.jpg"), list)
    }

    @Test
    fun `老178域名改写到活域名`() {
        assertEquals(
            "https://img.nga.cn/attachments/mon_x.jpg",
            NgaImageUrl.direct("http://img.nga.178.com/attachments/mon_x.jpg"),
        )
        assertEquals(
            "https://img.nga.cn/avatars/000/00/63/10000002_0.jpg",
            NgaImageUrl.direct("https://img.nga.178.com/avatars/000/00/63/10000002_0.jpg"),
        )
        assertEquals(
            "https://img4.nga.cn/ngabbs/medal/260.gif",
            NgaImageUrl.direct("https://img4.nga.178.com/ngabbs/medal/260.gif"),
        )
        // 老域名进 candidates 也不该被「轮换」成别的节点
        assertEquals(
            listOf("https://img.nga.cn/attachments/mon_x.jpg"),
            NgaImageUrl.candidates(NgaImageUrl.direct("https://img.nga.178.com/attachments/mon_x.jpg")!!),
        )
    }

    /** 头像串里也会出现 178 老域（关注列表老头像），走同一套改写。 */
    @Test
    fun `头像串的老域名也改写`() {
        assertEquals(
            listOf("https://img.nga.cn/avatars/000/00/63/10000002_0.jpg"),
            NgaImageUrl.avatarUrls("http://img.nga.178.com/avatars/000/00/63/10000002_0.jpg"),
        )
    }

    @Test
    fun `多头像串拆成全部头像并补全变体路径`() {
        assertEquals(
            listOf(
                "https://img.nga.cn/avatars/000/00/63/10000002_0.jpg",
                "https://img.nga.cn/avatars/000/00/63/10000002_1.jpg?n",
            ),
            NgaImageUrl.avatarUrls(
                "https://img.nga.cn/avatars/000/00/63/10000002_0.jpg|.a/10000002_1.jpg?n",
            ),
        )
    }

    @Test
    fun `站外域名不参与节点轮换`() {
        assertEquals(
            listOf("https://i.example.com/a.png"),
            NgaImageUrl.candidates("https://i.example.com/a.png"),
        )
    }

    @Test
    fun `缩略图后缀去掉后得到原图且作为候选回退`() {
        val medium = "https://img.nga.cn/attachments/mon_202105/06/-bqqbQj2r-6zv7KtT1kSe9-e8.jpg.medium.jpg"
        assertEquals(
            "https://img.nga.cn/attachments/mon_202105/06/-bqqbQj2r-6zv7KtT1kSe9-e8.jpg",
            NgaImageUrl.stripThumb(medium),
        )
        assertEquals(
            listOf(
                medium,
                "https://img.nga.cn/attachments/mon_202105/06/-bqqbQj2r-6zv7KtT1kSe9-e8.jpg",
            ),
            NgaImageUrl.candidates(medium),
        )
        assertEquals(
            "https://img.nga.cn/attachments/mon_202105/06/-bqqbQj2r-6zv7KtT1kSe9-e8.jpg",
            NgaImageUrl.original("./mon_202105/06/-bqqbQj2r-6zv7KtT1kSe9-e8.jpg.medium.jpg"),
        )
        // 其它官方缩略后缀同样处理；无后缀不变
        assertEquals("https://img.nga.cn/a.jpg", NgaImageUrl.stripThumb("https://img.nga.cn/a.jpg.thumb_s.jpg"))
        assertEquals("https://img.nga.cn/a.jpg", NgaImageUrl.stripThumb("https://img.nga.cn/a.jpg"))
    }

    // ---- 复制 BBCode 地址归一：站内附件转 ./ 相对路径，外站原样；不剔缩略后缀 ----

    @Test
    fun `绝对站内附件地址转相对路径`() {
        assertEquals(
            "./mon_202612/10/a.jpg",
            NgaImageUrl.bbCodeRelative("https://img.nga.cn/attachments/mon_202612/10/a.jpg"),
        )
    }

    @Test
    fun `复制 BBCode 保留缩略图后缀`() {
        // .medium.jpg / .thumb.jpg / .thumb_s.jpg / .thumb_ss.jpg 一律保留，不转原图
        assertEquals(
            "./mon_202612/10/a.jpg.thumb.jpg",
            NgaImageUrl.bbCodeRelative("https://img.nga.cn/attachments/mon_202612/10/a.jpg.thumb.jpg"),
        )
        assertEquals(
            "./mon_202612/10/a.jpg.medium.jpg",
            NgaImageUrl.bbCodeRelative("https://img.nga.cn/attachments/mon_202612/10/a.jpg.medium.jpg"),
        )
        assertEquals(
            "./mon_x.jpg.thumb_s.jpg",
            NgaImageUrl.bbCodeRelative("./mon_x.jpg.thumb_s.jpg"),
        )
    }

    @Test
    fun `已是相对路径原样保留`() {
        assertEquals("./mon_x.jpg", NgaImageUrl.bbCodeRelative("./mon_x.jpg"))
        assertEquals("./mon_x.jpg", NgaImageUrl.bbCodeRelative("attachments/mon_x.jpg"))
        assertEquals("./mon_x.jpg", NgaImageUrl.bbCodeRelative("mon_x.jpg"))
    }

    @Test
    fun `static_attach 代理前缀归一为相对路径`() {
        assertEquals(
            "./mon_x.jpg",
            NgaImageUrl.bbCodeRelative("/static/attach/attachments/mon_x.jpg"),
        )
        assertEquals(
            "./mon_x.jpg",
            NgaImageUrl.bbCodeRelative("/static/attach/mon_x.jpg"),
        )
    }

    @Test
    fun `旧178附件域名归一为相对路径`() {
        assertEquals(
            "./mon_x.jpg",
            NgaImageUrl.bbCodeRelative("https://img.nga.178.com/attachments/mon_x.jpg"),
        )
        assertEquals(
            "./mon_x.jpg",
            NgaImageUrl.bbCodeRelative("http://img.nga.178.com/attachments/mon_x.jpg"),
        )
    }

    @Test
    fun `外站绝对地址原样保留不升级scheme`() {
        assertEquals(
            "https://example.com/a.png",
            NgaImageUrl.bbCodeRelative("https://example.com/a.png"),
        )
        // http 外站不升级 https，原样返回
        assertEquals(
            "http://i.example.com/a.png",
            NgaImageUrl.bbCodeRelative("http://i.example.com/a.png"),
        )
    }

    @Test
    fun `静态资源域名不转相对路径`() {
        // img4.nga.cn/ngabbs/ 是徽章/表情等静态资源，不是附件
        assertEquals(
            "https://img4.nga.cn/ngabbs/medal/260.gif",
            NgaImageUrl.bbCodeRelative("https://img4.nga.cn/ngabbs/medal/260.gif"),
        )
        // 附件域上非 attachments/ 路径同样不转相对
        assertEquals(
            "https://img.nga.cn/ngabbs/medal/260.gif",
            NgaImageUrl.bbCodeRelative("https://img.nga.cn/ngabbs/medal/260.gif"),
        )
    }

    @Test
    fun `空地址返回空串`() {
        assertEquals("", NgaImageUrl.bbCodeRelative(""))
        assertEquals("", NgaImageUrl.bbCodeRelative(null))
        assertEquals("", NgaImageUrl.bbCodeRelative("   "))
    }
}
