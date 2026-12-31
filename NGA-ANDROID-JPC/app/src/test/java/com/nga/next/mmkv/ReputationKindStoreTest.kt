package com.nga.next.mmkv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 种类名缓存 JSON 编解码：忽略空白值、非法键、uid 派生名与坏数据。 */
class ReputationKindStoreTest {

    @Test
    fun `种类名映射可往返编解码 且 uid 派生个人声望名不入库`() {
        val names = mapOf(61 to "N币", -61285727 to "用户笨猫汤(61285727)的声望", 191 to "少前2：追放")
        val encoded = encodeReputationKindNames(names)
        assertEquals(mapOf(61 to "N币", 191 to "少前2：追放"), decodeReputationKindNames(encoded))
    }

    @Test
    fun `解码忽略非法键 空白值与坏 JSON`() {
        assertEquals(
            mapOf(91 to "脱非入欧", -61285727 to "瓜版声望"),
            decodeReputationKindNames("""{"91":" 脱非入欧 ","61":"  ","abc":"x","-61285727":"瓜版声望","191":5}"""),
        )
        assertTrue(decodeReputationKindNames("not-json").isEmpty())
        assertTrue(decodeReputationKindNames(null).isEmpty())
        assertTrue(decodeReputationKindNames("[]").isEmpty())
    }

    @Test
    fun `解码过滤 uid 派生名 即使个人声望缓存命中同名负 kind`() {
        assertEquals(
            emptyMap<Int, String>(),
            decodeReputationKindNames("""{"-61285727":"用户笨猫汤(61285727)的声望","-8":"用户某人(8)的声望"}"""),
        )
    }
}
