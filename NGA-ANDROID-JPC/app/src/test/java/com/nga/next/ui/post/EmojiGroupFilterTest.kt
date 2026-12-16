package com.nga.next.ui.post

import com.nga.next.data.remote.ThirdPartyEmoteItem
import com.nga.next.ui.settings.officialEmojiGroupKey
import com.nga.next.ui.settings.thirdPartyEmoteGroupKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 发帖 / 回复 / 编辑表情面板分组过滤纯函数单测：只读消费设置页隐藏集合，
 * 被关闭（隐藏）的官方 / 第三方分组不出现在面板，启用项保序保留。
 *
 * 键口径复用 [officialEmojiGroupKey] / [thirdPartyEmoteGroupKey]，与设置页独立页一致。
 */
class EmojiGroupFilterTest {

    private fun official(key: String, label: String) = SmileGroup(key = key, label = label, codes = listOf("[s::$key]"))

    private fun thirdParty(label: String) =
        ThirdPartyEmoteGroupView(label = label, items = listOf(ThirdPartyEmoteItem(img = "./mon_$label")))

    @Test
    fun `官方被隐藏分组被过滤 启用项保序保留`() {
        val all = listOf(official("0", "默认"), official("ac", "AC娘(v1)"), official("a2", "AC娘(v2)"))
        val hidden = setOf(officialEmojiGroupKey(all[1]))

        val visible = enabledSmileGroups(all, hidden)
        assertEquals(listOf("0", "a2"), visible.map { it.key })
    }

    @Test
    fun `第三方被隐藏分组被过滤 启用项保序保留`() {
        val all = listOf(thirdParty("AC娘·哭"), thirdParty("潘斯特·笑"), thirdParty("企鹅·呆"))
        val hidden = setOf(thirdPartyEmoteGroupKey(all[2]))

        val visible = enabledThirdPartyGroups(all, hidden)
        assertEquals(listOf("AC娘·哭", "潘斯特·笑"), visible.map { it.label })
    }

    @Test
    fun `空隐藏集合返回全部分组`() {
        val officialAll = listOf(official("0", "默认"), official("ng", "NG娘"))
        assertEquals(officialAll, enabledSmileGroups(officialAll, emptySet()))

        val thirdAll = listOf(thirdParty("A·x"), thirdParty("B·y"))
        assertEquals(thirdAll, enabledThirdPartyGroups(thirdAll, emptySet()))
    }

    @Test
    fun `全部被隐藏时返回空表`() {
        val all = listOf(official("0", "默认"), official("ac", "AC娘(v1)"))
        val hidden = all.map { officialEmojiGroupKey(it) }.toSet()
        assertTrue(enabledSmileGroups(all, hidden).isEmpty())
    }

    @Test
    fun `官方与第三方键口径互不串扰`() {
        // 隐藏集合里只放官方键，第三方同名标签不应被误杀，反之亦然。
        val officialGroup = official("ac", "AC娘(v1)")
        val thirdGroup = thirdParty("AC娘(v1)")
        val hiddenOfficial = setOf(officialEmojiGroupKey(officialGroup))

        assertTrue(enabledSmileGroups(listOf(officialGroup), hiddenOfficial).isEmpty())
        assertEquals(listOf(thirdGroup), enabledThirdPartyGroups(listOf(thirdGroup), hiddenOfficial))
    }
}
