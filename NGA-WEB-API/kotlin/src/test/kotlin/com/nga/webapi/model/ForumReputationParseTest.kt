package com.nga.webapi.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForumReputationParseTest {

    @Test
    fun `parses topic requirement only and supports multiple conditions and strict operators`() {
        val html = listOf(
            """
            <h4 class="til">满足以下条件可以访问</h4><div>注册用户</div>
            <h4 class="til">满足以下条件可以发布主题</h4>
            <div>需要 声望`手游瓜事件(91)`不少于-500 且 声望`用户笨猫汤(61285727)的声望(-61285727)`不少于0</div>
            <h4 class="til">可以发布回复</h4>
            <div>声望`历史研究(-7)`大于10</div>
            """.trimIndent(),
        )
        val page = privilegePageOf(html)
        val info = page.forumReputationInfo()
        assertEquals(
            listOf(
                ForumReputationRequirement(91, -500),
                ForumReputationRequirement(-61285727, 0),
            ),
            info.requirements,
        )
        // 91 入库；uid 派生名不入库；回复段只收名字，不进发布主题门槛
        assertEquals(mapOf(91 to "手游瓜事件", -7 to "历史研究"), info.kindNames)
    }

    @Test
    fun `strict greater-than maps to threshold plus one`() {
        val html = listOf(
            """<h4 class="til">可以发布主题</h4><div>声望`某声望(226)`超过 128，声望`另一个声望(847)`大于-7</div>""",
        )
        val info = privilegePageOf(html).forumReputationInfo()
        assertEquals(
            listOf(
                ForumReputationRequirement(226, 129),
                ForumReputationRequirement(847, -6),
            ),
            info.requirements,
        )
    }

    @Test
    fun `section without requirement yields empty list`() {
        val html = listOf(
            """<h4 class="til">可以发布主题</h4><div>无限制</div>""",
        )
        val info = privilegePageOf(html).forumReputationInfo()
        assertTrue(info.requirements.isEmpty())
        assertTrue(info.kindNames.isEmpty())
    }

    @Test
    fun `derived name detection and formatting`() {
        assertTrue(isUidDerivedReputationName(-61285727, "用户笨猫汤(61285727)的声望"))
        assertFalse(isUidDerivedReputationName(-61285727, "瓜版声望"))
        assertFalse(isUidDerivedReputationName(-61285727, "用户某人(123)的声望"))
        assertFalse(isUidDerivedReputationName(91, "用户某人(91)的声望"))
        assertEquals(61285727L, uidDerivedReputationUid(-61285727))
        assertNull(uidDerivedReputationUid(91))
        assertEquals("用户笨猫汤(61285727)的声望", uidDerivedReputationName(-61285727, "笨猫汤"))
        assertNull(uidDerivedReputationName(-61285727, "  "))
        assertEquals("N币", knownReputationKindName(61))
    }
}
