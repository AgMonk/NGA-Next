package com.nga.webapi.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 主题级用户元信息跨页合并：各页只带本页引用到的组 / 徽章 / 声望条目。 */
class TopicUserMetaTest {

    @Test
    fun `后加载页缺少的组名不会冲掉已加载页的组名`() {
        val page1 = TopicUserMeta(groups = mapOf(39 to "学徒", 42 to "警告等级1", 66 to "Old God"))
        val page2 = TopicUserMeta(groups = mapOf(39 to "学徒", 42 to "警告等级1"))

        val merged = page1.merge(page2)

        assertEquals("Old God", merged.groups[66])
        assertEquals("学徒", merged.groups[39])
        assertEquals("警告等级1", merged.groups[42])
        assertEquals("Old God", merged.groupNameOf(NgaUser(uid = 35252299, memberid = 66)))
    }

    @Test
    fun `徽章声望表取并集 自定义等级保留非空值`() {
        val medalA = MedalInfo(id = 1, name = "A", description = "a", icon = "a.gif")
        val medalB = MedalInfo(id = 2, name = "B", description = "b", icon = "b.gif")
        val page1 = TopicUserMeta(
            medals = mapOf(1L to medalA),
            reputationKind = 191,
            reputationName = "少前2：追放",
            reputationValues = mapOf(35252299L to 0),
            customLevels = listOf(CustomLevel(rank = 0, name = "赏金猎人")),
        )
        val page2 = TopicUserMeta(
            medals = mapOf(2L to medalB),
            reputationKind = 191,
            reputationName = "少前2：追放",
            reputationValues = mapOf(35330267L to 0),
        )

        val merged = page1.merge(page2)

        assertEquals(setOf(1L, 2L), merged.medals.keys)
        assertEquals(191, merged.reputationKind)
        assertEquals("少前2：追放", merged.reputationName)
        assertEquals(mapOf(35252299L to 0, 35330267L to 0), merged.reputationValues)
        assertEquals(listOf("赏金猎人"), merged.customLevels.map { it.name })
    }

    @Test
    fun `声望种类不一致时不串用另一页的值表`() {
        val page1 = TopicUserMeta(reputationKind = 191, reputationValues = mapOf(1L to 10))
        val page2 = TopicUserMeta(reputationKind = 75, reputationValues = mapOf(1L to 20))

        val merged = page1.merge(page2)

        assertEquals(191, merged.reputationKind)
        assertEquals(mapOf(1L to 10), merged.reputationValues)
    }

    @Test
    fun `空元信息合并保留原值`() {
        val page1 = TopicUserMeta(groups = mapOf(66 to "Old God"))
        assertEquals(page1, page1.merge(TopicUserMeta()))
        assertEquals(page1, TopicUserMeta().merge(page1))
        assertNull(TopicUserMeta().merge(TopicUserMeta()).reputationKind)
    }

    @Test
    fun `声望值只取首键表 不读用户 reputation 串`() {
        val meta = TopicUserMeta(reputationKind = 191, reputationValues = mapOf(1L to 50))
        val user = NgaUser(uid = 1, reputation = "191_999,61_20")
        assertEquals(50, meta.reputationOf(user))
    }

    @Test
    fun `声望值截断正负 21000 且 0 或缺失按无声望`() {
        val meta = TopicUserMeta(
            reputationKind = 428,
            reputationValues = mapOf(1L to 30000, 2L to -30000, 3L to 0),
        )
        assertEquals(21000, meta.reputationOf(NgaUser(uid = 1)))
        assertEquals(-21000, meta.reputationOf(NgaUser(uid = 2)))
        assertNull(meta.reputationOf(NgaUser(uid = 3)))
        assertNull(meta.reputationOf(NgaUser(uid = 4)))
    }

    @Test
    fun `用户声望串解析为有序明细 保留星号占位并跳过非法片段`() {
        val entries = parseReputationEntries("61_284,102_240,***, -7_-525 ,bad,12_***,61_300")
        assertEquals(
            listOf(
                ReputationEntry(61, "300"),
                ReputationEntry(102, "240"),
                ReputationEntry(-7, "-525"),
                ReputationEntry(12, "***"),
            ),
            entries,
        )
        assertEquals(emptyList<ReputationEntry>(), parseReputationEntries(""))
        assertEquals(
            listOf(ReputationEntry(61, "284"), ReputationEntry(12, "***")),
            parseReputationEntries("61_284,12_***"),
        )
    }

    @Test
    fun `声望种类名跨页合并取并集 新值与旧值都保留`() {
        val page1 = TopicUserMeta(reputationNames = mapOf(91 to "脱非入欧", 61 to "N币"))
        val page2 = TopicUserMeta(reputationNames = mapOf(-61285727 to "瓜版声望", 61 to "N币2"))
        val merged = page1.merge(page2)
        assertEquals(
            mapOf(91 to "脱非入欧", 61 to "N币2", -61285727 to "瓜版声望"),
            merged.reputationNames,
        )
    }
}