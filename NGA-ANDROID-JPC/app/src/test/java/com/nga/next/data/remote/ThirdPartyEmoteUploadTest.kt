/*
 * 12.11 第三方表情包上传纯函数单测：路径拼接 / thumb 优先级顺延 / 分类 JSON 结构 /
 * name 留空省略键 / [code] 回复正文包裹。对齐 web-vite `api/thirdPartyEmote.ts`。
 */

package com.nga.next.data.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThirdPartyEmoteUploadTest {

    private val testJson = Json { ignoreUnknownKeys = true }

    @Test
    fun `emote img path joins dir and file with leading dot`() {
        assertEquals("./mon_202612/12/x.jpg", emoteImgPath("mon_202612/12", "x.jpg"))
        // 目录里的前导 ./ 与尾部斜杠都归一
        assertEquals("./mon_202612/12/x.jpg", emoteImgPath("./mon_202612/12/", "x.jpg"))
        // 目录为空 → 只保留 ./<file>
        assertEquals("./x.jpg", emoteImgPath("", "x.jpg"))
        assertEquals("./x.jpg", emoteImgPath("  ", "x.jpg"))
    }

    @Test
    fun `split attach url into dir and file`() {
        assertEquals(
            "mon_202612/12" to "-laxlQ59-8rif.jpg",
            splitAttachUrl("mon_202612/12/-laxlQ59-8rif.jpg"),
        )
        // 没有目录：目录为空、文件名取整段
        assertEquals("" to "x.jpg", splitAttachUrl("x.jpg"))
        // 空白容错
        assertEquals("" to "x.jpg", splitAttachUrl("  x.jpg  "))
    }

    @Test
    fun `preferred img path picks thumbnail by thumb bitmask`() {
        val url = "mon_202612/12/-laxlQ59-8rif.jpg"
        val name = "-laxlQ59-8rif.jpg"

        // t & 32 → .thumb.jpg
        assertEquals("./mon_202612/12/-laxlQ59-8rif.jpg.thumb.jpg", preferredEmoteImgPath(url, name, "32"))
        // t & 16 → .thumb_s.jpg
        assertEquals("./mon_202612/12/-laxlQ59-8rif.jpg.thumb_s.jpg", preferredEmoteImgPath(url, name, "16"))
        // t & 8 → .thumb_ss.jpg
        assertEquals("./mon_202612/12/-laxlQ59-8rif.jpg.thumb_ss.jpg", preferredEmoteImgPath(url, name, "8"))
        // t & 64 → .medium.jpg
        assertEquals("./mon_202612/12/-laxlQ59-8rif.jpg.medium.jpg", preferredEmoteImgPath(url, name, "64"))

        // 旧版数字档位（1/2/3）同样顺延
        assertEquals("./mon_202612/12/-laxlQ59-8rif.jpg.thumb.jpg", preferredEmoteImgPath(url, name, "1"))
        assertEquals("./mon_202612/12/-laxlQ59-8rif.jpg.thumb_s.jpg", preferredEmoteImgPath(url, name, "2"))
        assertEquals("./mon_202612/12/-laxlQ59-8rif.jpg.thumb_ss.jpg", preferredEmoteImgPath(url, name, "3"))

        // 无对应位 / 空 thumb / 非法值 → 原图
        assertEquals("./mon_202612/12/-laxlQ59-8rif.jpg", preferredEmoteImgPath(url, name, "0"))
        assertEquals("./mon_202612/12/-laxlQ59-8rif.jpg", preferredEmoteImgPath(url, name, null))
        assertEquals("./mon_202612/12/-laxlQ59-8rif.jpg", preferredEmoteImgPath(url, name, "xx"))
    }

    @Test
    fun `build category json keeps structure and omits blank name`() {
        val items = listOf(
            NewEmoteUploadItem(img = "./mon_202612/12/a.jpg", name = "开心"),
            NewEmoteUploadItem(img = "./mon_202612/12/b.jpg", name = "   "),
        )
        val json = buildEmoteCategoryJson("大肥鱼", "作者名", "pix_148349094", items)

        assertEquals("大肥鱼", json.jsonObject["name"]!!.jsonPrimitive.content)
        val group = json.jsonObject["groups"]!!.jsonArray.single().jsonObject
        assertEquals("作者名", group["author"]!!.jsonPrimitive.content)
        assertEquals("pix_148349094", group["name"]!!.jsonPrimitive.content)

        val data = group["data"]!!.jsonArray
        assertEquals(2, data.size)
        assertEquals("./mon_202612/12/a.jpg", data[0].jsonObject["img"]!!.jsonPrimitive.content)
        assertEquals("开心", data[0].jsonObject["name"]!!.jsonPrimitive.content)
        // 留空表情名：整键省略，不写成空串 / null
        assertEquals("./mon_202612/12/b.jpg", data[1].jsonObject["img"]!!.jsonPrimitive.content)
        assertNull(data[1].jsonObject["name"])
    }

    @Test
    fun `build reply body wraps json in code block without extra newlines`() {
        val body = buildEmoteReplyBody(
            categoryName = "大肥鱼",
            author = "",
            groupName = "pix_148349094",
            items = listOf(NewEmoteUploadItem(img = "./mon_202612/12/a.jpg", name = null)),
        )

        assertTrue(body.startsWith("[code]"))
        assertTrue(body.endsWith("[/code]"))
        assertTrue(body.contains("\"name\": \"大肥鱼\""))
        assertTrue(body.contains("\"img\": \"./mon_202612/12/a.jpg\""))
        // 2 空格缩进（prettyPrint）：JSON 内有换行
        assertTrue(body.contains("\n"))
        // 首尾不加额外换行
        assertFalse(body.startsWith("[code]\n"))
        assertFalse(body.endsWith("\n[/code]"))

        // 回读 JSON 合法
        val inner = body.removePrefix("[code]").removeSuffix("[/code]")
        val parsed: JsonObject = testJson.decodeFromString(inner)
        assertEquals("大肥鱼", parsed["name"]!!.jsonPrimitive.content)
    }

    @Test
    fun `can build category requires names and at least one ready item`() {
        assertTrue(canBuildEmoteCategory("大肥鱼", "pix_148349094", 2))
        assertFalse(canBuildEmoteCategory("", "pix_148349094", 2))
        assertFalse(canBuildEmoteCategory("大肥鱼", "", 2))
        assertFalse(canBuildEmoteCategory("大肥鱼", "pix_148349094", 0))
        assertFalse(canBuildEmoteCategory("  ", "  ", 1))
    }
}
