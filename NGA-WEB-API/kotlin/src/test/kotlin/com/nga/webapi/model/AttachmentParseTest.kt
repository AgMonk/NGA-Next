package com.nga.webapi.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 楼层附件解析（`__R[pid].attachs`，见 `TopicReadApi.md` §5 实测要点⑥）。
 *
 * 钉住的形态：数字键对象 vs 数组、`size`/`type` 数字与字符串两种给法、空对象、缺 `url` 的条目、
 * 以及 `url_utf8_org_name` 的**混合编码**（`%XX` 是字节，不能整串按 UTF-8 解）。
 */
class AttachmentParseTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private fun post(rawAttachs: String): TopicPost =
        json.decodeFromString(
            TopicPost.serializer(),
            """{"pid":1,"authorid":9,"lou":2,"content":"x","attachs":$rawAttachs}""",
        )

    @Test
    fun `数字键对象 数字型 size 与 type 都能解析`() {
        val post = post(
            """
            {"0":{"attachurl":"./mon_202612/10/a.jpg","url_utf8_org_name":"%E6%88%AA%E5%9B%BE.png",
                  "size":419,"type":0,"ext":"jpg","name":"-laxlQ71-dpqgK3ToS6o-4g.jpg","dscp":"说明"},
             "1":{"attachurl":"./mon_202612/10/b.zip","url_utf8_org_name":"%E5%8E%8B%E7%BC%A9%E5%8C%85.zip",
                  "size":"2048","type":"1","ext":"zip","name":"b.zip"}}
            """.trimIndent(),
        )

        assertEquals(2, post.attachs.size)
        val image = post.attachs[0]
        assertEquals("./mon_202612/10/a.jpg", image.source)
        assertEquals(419, image.size)
        assertEquals("截图.png", image.displayName)
        assertEquals("说明", image.description)
        assertTrue(image.isImage)

        val file = post.attachs[1]
        assertEquals(2048, file.size)
        assertEquals("压缩包.zip", file.displayName)
        assertFalse(file.isImage)
    }

    @Test
    fun `数组形态 与 空对象 都能解析`() {
        val list = post(
            """[{"url":"./mon/a.png","type":"0","ext":"png"},{"url":"./mon/b.gif","ext":"GIF"}]""",
        )
        assertEquals(2, list.attachs.size)
        assertTrue(list.attachs[0].isImage)
        // type 不是 0 时按扩展名兜底，且大小写不敏感
        assertTrue(list.attachs[1].isImage)

        assertTrue(post("{}").attachs.isEmpty())
        assertTrue(post("null").attachs.isEmpty())
    }

    @Test
    fun `缺 url 的条目跳过 其余照常`() {
        val post = post("""{"0":{"name":"only-name.jpg"},"1":{"url":"./mon/c.png"}}""")
        assertEquals(1, post.attachs.size)
        assertEquals("./mon/c.png", post.attachs[0].source)
        // 没有 url_utf8_org_name / name 时退回路径末段
        assertEquals("c.png", post.attachs[0].displayName)
    }

    @Test
    fun `原始文件名混合编码解码`() {
        // 全百分号：字节是一个 UTF-8 汉字序列
        assertEquals("截图.png", AttachItem.decodeOrgName("%E6%88%AA%E5%9B%BE.png"))
        // 混合：未编码 ASCII + 百分号字节
        assertEquals("shot_图.png", AttachItem.decodeOrgName("shot_%E5%9B%BE.png"))
        // 未编码中文原样返回
        assertEquals("中文名.zip", AttachItem.decodeOrgName("中文名.zip"))
        // 损坏的 %ZZ 不吞字符
        assertEquals("%ZZ.png", AttachItem.decodeOrgName("%ZZ.png"))
        assertEquals(null, AttachItem.decodeOrgName("   "))
    }
}
