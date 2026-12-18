package com.nga.next.ui.user

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 道具 buff 头像解析（移植 web-vite `buffAvatar.ts`）。
 *
 * 样本口径来自 `00-conventions.md` §9.10：`__U[uid].buffs` 按 bid 分组，
 * 组内「下标 → 紧凑记录」；同 bid 多条取 `id` 最大者（`id` 不是施加顺序）。
 */
class BuffAvatarTest {

    private val json = Json

    private fun obj(raw: String): JsonElement = json.parseToJsonElement(raw)

    /** 分组形态：`{"131":{"0":{...}}}`，form B 记录（有下标 6）。 */
    @Test
    fun `分组形态 131 换脸 命中头像表`() {
        val buffs = BuffAvatar.normalize(
            obj("""{"131":{"0":{"0":1719416,"1":131,"2":0,"3":0,"4":1790000000,"5":1890000000,"6":1,"7":0}}}"""),
            nowSec = 1794000000,
        )

        val portrait = BuffAvatar.resolvePortrait("./mon_202001/01/abc.jpg", null, buffs)

        assertEquals("https://img4.nga.cn/ngabbs/face/a_sheep.png", portrait.url)
        assertTrue(portrait.faceBuffed)
        assertFalse(portrait.hidden)
        assertEquals("变羊有尾巴", "咩", portrait.append)
    }

    /** 同 bid 多条：先丢过期，再取 id 最大；id 大者不代表「后施加」。 */
    @Test
    fun `同 bid 多条取 id 最大且丢弃过期`() {
        val buffs = BuffAvatar.normalize(
            obj(
                """
                {"131":{
                  "0":{"0":769493,"1":131,"2":0,"3":0,"4":1790000000,"5":1890000000,"6":1,"7":0},
                  "1":{"0":1719416,"1":131,"2":0,"3":0,"4":1790000000,"5":1890000000,"6":7,"7":0},
                  "2":{"0":1800000,"1":131,"2":0,"3":0,"4":1789000000,"5":1793000000,"6":12,"7":0}
                }}
                """.trimIndent(),
            ),
            nowSec = 1794000000,
        )

        // List 语义：同 bid 多条按 id 降序，firstOrNull 即 id 最大的 1719416（v0=7 变 POI）
        assertEquals("id 最大的 1719416（v0=7 变 POI）生效", 1719416L, buffs[131]?.firstOrNull()?.id)
        assertEquals(7, buffs[131]?.firstOrNull()?.v0)

        val portrait = BuffAvatar.resolvePortrait("./a.jpg", null, buffs)
        assertEquals("https://img4.nga.cn/ngabbs/face/a_sheep_c.png", portrait.url)
        assertEquals("poi", portrait.append)
    }

    /** 整条过期 → 直接当没有 buff，头像保持原样。 */
    @Test
    fun `全部过期则回到原头像`() {
        val buffs = BuffAvatar.normalize(
            obj("""{"131":{"0":{"0":1,"1":131,"2":0,"3":0,"4":1700000000,"5":1700000001,"6":1,"7":0}}}"""),
            nowSec = 1794000000,
        )

        val portrait = BuffAvatar.resolvePortrait("./mon_202001/01/abc.jpg", null, buffs)

        assertTrue("过期记录不应留在表里", buffs.isEmpty())
        assertEquals("https://img.nga.cn/attachments/mon_202001/01/abc.jpg", portrait.url)
        assertFalse(portrait.faceBuffed)
        assertNull(portrait.append)
    }

    /** 111 隐藏头像优先于 131，但**尾巴照旧**（官方与头像无关地追加）。 */
    @Test
    fun `111 隐藏头像且保留小尾巴`() {
        val buffs = BuffAvatar.normalize(
            obj(
                """
                {"131":{"0":{"0":1719416,"1":131,"2":0,"3":0,"4":1790000000,"5":1890000000,"6":1,"7":0}},
                 "111":{"0":{"0":1719417,"1":111,"2":0,"3":0,"4":1790000000,"5":1890000000,"6":0,"7":0}}}
                """.trimIndent(),
            ),
            nowSec = 1794000000,
        )

        val portrait = BuffAvatar.resolvePortrait("./a.jpg", null, buffs)

        assertNull("隐藏时不显示头像", portrait.url)
        assertTrue(portrait.hidden)
        assertFalse(portrait.faceBuffed)
        assertEquals("咩", portrait.append)
    }

    /** 头像表未收录的 v0：不换脸，但**也不出尾巴**（官方同款）。 */
    @Test
    fun `未收录的换脸道具不替换头像`() {
        val buffs = BuffAvatar.normalize(
            obj("""{"131":{"0":{"0":1,"1":131,"2":0,"3":0,"4":1790000000,"5":1890000000,"6":999,"7":0}}}"""),
            nowSec = 1794000000,
        )

        val portrait = BuffAvatar.resolvePortrait("./a.jpg", null, buffs)

        assertEquals("https://img.nga.cn/attachments/a.jpg", portrait.url)
        assertFalse(portrait.faceBuffed)
        assertNull(portrait.append)
    }

    /** 扁平形态（`ucp` 的 `buffs`：`{"0":记录}`）用 form A 下标，没有 `6`。 */
    @Test
    fun `扁平形态 formA 记录可解析`() {
        val buffs = BuffAvatar.normalize(
            obj("""{"0":{"0":0,"1":1890000000,"2":131,"3":12,"4":0,"5":555}}"""),
            nowSec = 1794000000,
        )

        assertEquals(555L, buffs[131]?.firstOrNull()?.id)
        val portrait = BuffAvatar.resolvePortrait(null, null, buffs)
        assertEquals("https://img4.nga.cn/ngabbs/face/bronya1.png", portrait.url)
        assertEquals("待机中", portrait.append)
    }

    /** 空/异常输入不抛，返回空表与「无头像」。 */
    @Test
    fun `空输入不抛异常`() {
        assertTrue(BuffAvatar.normalize(null).isEmpty())
        assertTrue(BuffAvatar.normalize(obj("""{}""")).isEmpty())
        val portrait = BuffAvatar.resolvePortrait("", null, emptyMap())
        assertNull(portrait.url)
        assertFalse(portrait.hidden)
    }

    /**
     * 多头像用户（`a|b|c`）：官方 `selectAvatar` 用 `Math.random()` 取一张。
     * 主题楼层传随机策略；不传时保持「取第一张」（用户中心等入口行为不变）。
     */
    @Test
    fun `多头像按策略选择且默认取第一张`() {
        val raw = "https://img.nga.cn/attachments/a/1_1.jpg|https://img.nga.cn/attachments/a/1_2.jpg"

        assertEquals(
            "默认取第一张",
            "https://img.nga.cn/attachments/a/1_1.jpg",
            BuffAvatar.resolvePortrait(raw, null, emptyMap()).url,
        )
        assertEquals(
            "自定义策略生效",
            "https://img.nga.cn/attachments/a/1_2.jpg",
            BuffAvatar.resolvePortrait(raw, null, emptyMap()) { it.last() }.url,
        )
    }

    /** 随机策略必须落在候选内；换脸 buff 仍然覆盖抽中的原头像。 */
    @Test
    fun `多头像随机策略落在候选内且换脸优先`() {
        val first = "https://img.nga.cn/attachments/a/1_1.jpg"
        val second = "https://img.nga.cn/attachments/a/1_2.jpg"
        val raw = "$first|$second"
        repeat(20) {
            val url = BuffAvatar.resolvePortrait(raw, null, emptyMap()) { urls ->
                urls[Random.nextInt(urls.size)]
            }.url
            assertTrue(url == first || url == second)
        }

        val buffs = BuffAvatar.normalize(
            obj("""{"131":{"0":{"0":1719416,"1":131,"2":0,"3":0,"4":1790000000,"5":1890000000,"6":1,"7":0}}}"""),
            nowSec = 1794000000,
        )
        val portrait = BuffAvatar.resolvePortrait(raw, null, buffs) { it.last() }
        assertEquals("https://img4.nga.cn/ngabbs/face/a_sheep.png", portrait.url)
        assertTrue(portrait.faceBuffed)
    }

    /** 真实多头像串（`|.a` 变体）：拆分后 5 张，随机策略拿到的是其中一张。 */
    @Test
    fun `真实多头像串拆分后按策略选择`() {
        val raw = "https://img.nga.cn/avatars/2002/03e/5ff/002/39841854_0.jpg?91" +
            "|.a/39841854_2.jpg?63|.a/39841854_4.jpg?95|.a/39841854_1.jpg?36|.a/39841854_3.jpg?36"

        var seen: List<String> = emptyList()
        val portrait = BuffAvatar.resolvePortrait(raw, null, emptyMap()) { urls ->
            seen = urls
            urls.last()
        }

        assertEquals("5 张头像都拆出来了", 5, seen.size)
        assertEquals(
            "变体地址补成同目录完整 URL",
            "https://img.nga.cn/avatars/2002/03e/5ff/002/39841854_1.jpg?36",
            seen[3],
        )
        assertEquals("按策略取最后一张", seen.last(), portrait.url)
    }

    private fun JsonElement.toObj(): JsonObject = this as JsonObject
}
