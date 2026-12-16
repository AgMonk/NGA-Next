package com.nga.webapi.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 楼层礼物（帖子道具）归一解析用例。
 *
 * 钉住三种原始形态（对象 / 数组 / 成对字符串）、`post_misc_var["14"]` 兜底、
 * 非法 id 过滤、count 缺省按 1、垃圾串不抛异常返回空、数量降序，以及目录兜底。
 * 契约口径对齐 web-vite `api/topicRead.ts` 的 `parseGifts` / `giftInfoOf`。
 */
class PostGiftTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private fun parse(raw: String): List<PostGift> =
        PostGift.parse(json.parseToJsonElement(raw))

    private fun parsePost(payload: String): TopicPost =
        json.decodeFromString(TopicPost.serializer(), payload)

    private fun List<PostGift>.ids() = map { it.id }
    private fun List<PostGift>.counts() = map { it.count }

    @Test
    fun `对象形态 解析为 id 数量并按数量降序`() {
        val gifts = parse("""{"10":3,"17":1}""")
        assertEquals(listOf(10, 17), gifts.ids())
        assertEquals(listOf(3, 1), gifts.counts())
    }

    @Test
    fun `数组形态 解析 id 与 count`() {
        val gifts = parse("""[{"id":10,"count":3},{"id":17,"count":1}]""")
        assertEquals(listOf(10, 17), gifts.ids())
        assertEquals(listOf(3, 1), gifts.counts())
    }

    @Test
    fun `字符串形态 id count 成对解析`() {
        val gifts = parse(""""10,3,17,1"""")
        assertEquals(listOf(10, 17), gifts.ids())
        assertEquals(listOf(3, 1), gifts.counts())
    }

    @Test
    fun `post_misc_var 兜底取 14 键 根部 14 优先`() {
        // 没有根部 "14"：兜底从 post_misc_var["14"] 取
        val fallback = parsePost(
            """{"pid":1,"authorid":9,"lou":2,"content":"x","post_misc_var":{"14":{"10":2}}}""",
        )
        assertEquals(listOf(10), fallback.gifts.ids())
        assertEquals(listOf(2), fallback.gifts.counts())

        // 根部 "14" 与 post_misc_var 同时存在：根部优先
        val rootFirst = parsePost(
            """{"pid":1,"authorid":9,"lou":2,"content":"x","14":{"17":5},"post_misc_var":{"14":{"10":2}}}""",
        )
        assertEquals(listOf(17), rootFirst.gifts.ids())
        assertEquals(listOf(5), rootFirst.gifts.counts())
    }

    @Test
    fun `id 小于等于 0 被丢弃`() {
        val gifts = parse("""{"0":5,"-3":2,"10":1}""")
        assertEquals(listOf(10), gifts.ids())
        assertEquals(listOf(1), gifts.counts())
    }

    @Test
    fun `count 非法或缺省按 1`() {
        // 对象形态：0 / 非数字都兜底为 1
        val objectGifts = parse("""{"10":0,"11":"x"}""")
        assertEquals(listOf(10, 11), objectGifts.ids())
        assertEquals(listOf(1, 1), objectGifts.counts())

        // 数组形态：缺 count 按 1；负数按 1
        val arrayGifts = parse("""[{"id":10},{"id":17,"count":-4}]""")
        assertEquals(listOf(10, 17), arrayGifts.ids())
        assertEquals(listOf(1, 1), arrayGifts.counts())
    }

    @Test
    fun `垃圾串 返回空且不抛异常`() {
        assertTrue(parse(""""abc,def,xyz"""").isEmpty())
        assertTrue(parse("\"\"").isEmpty())
        assertTrue(PostGift.parse(null).isEmpty())
        // 不成对的尾巴数字直接忽略，不报错
        assertTrue(parse(""""10,3,17"""").size == 1)
    }

    @Test
    fun `按数量降序 排序`() {
        val gifts = parse("""{"10":1,"17":5,"11":3}""")
        assertEquals(listOf(17, 11, 10), gifts.ids())
        assertEquals(listOf(5, 3, 1), gifts.counts())
    }

    @Test
    fun `同 id 重复出现 数量累加`() {
        val gifts = parse("""[{"id":10,"count":2},{"id":10,"count":3}]""")
        assertEquals(listOf(10), gifts.ids())
        assertEquals(listOf(5), gifts.counts())
    }

    @Test
    fun `目录兜底 名称与图标文件名`() {
        assertEquals("便当", GiftCatalog.nameOf(10))
        assertEquals("5_10.png", GiftCatalog.iconOf(10))
        assertEquals("坚硬法杖", GiftCatalog.nameOf(1))
        assertEquals("5_1.gif", GiftCatalog.iconOf(1))

        // 表外 id：名称「道具 <id>」，图标 `5_<id>.png`
        assertEquals("道具 99", GiftCatalog.nameOf(99))
        assertEquals("5_99.png", GiftCatalog.iconOf(99))

        // PostGift 上的派生属性与目录一致
        val unknown = PostGift(99, 2)
        assertEquals("道具 99", unknown.name)
        assertEquals("5_99.png", unknown.iconFile)
    }
}
