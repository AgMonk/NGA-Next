package com.nga.next.ui.settings

import com.nga.next.data.remote.ThirdPartyEmoteCategory
import com.nga.next.data.remote.ThirdPartyEmoteGroup
import com.nga.next.data.remote.ThirdPartyEmoteItem
import com.nga.next.ui.bbcode.Smiles
import com.nga.next.ui.post.SMILE_GROUP_LABELS
import com.nga.next.ui.post.SmileGroup
import com.nga.next.ui.post.ThirdPartyEmoteGroupView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B7.5「增强 → 表情包」配置模型的纯 JVM 单测：官方 / 第三方分组归并、摘要计数、来源文案、
 * 分组唯一键与启用开关集合推演。
 *
 * 不依赖 Robolectric / Android 框架；第三方数据由既有仓库读到后传入，本测试只喂本地构造的分类，
 * 不触网、不伪造远端分组。
 */
class EmojiConfigModelTest {

    private fun cat(name: String, vararg groups: ThirdPartyEmoteGroup) =
        ThirdPartyEmoteCategory(name = name, groups = groups.toList())

    private fun grp(name: String, vararg imgs: String, author: String = "作者") =
        ThirdPartyEmoteGroup(
            author = author,
            name = name,
            data = imgs.map { ThirdPartyEmoteItem(img = it) },
        )

    // ---------- 官方分组（内置静态表） ----------

    @Test
    fun `官方分组非空且每条 code 都能在静态表情表查到`() {
        val official = officialEmojiGroups()
        assertTrue(official.isNotEmpty())
        official.forEach { group ->
            assertTrue(group.codes.isNotEmpty())
            group.codes.forEach { code ->
                assertTrue("官方表情码应存在于静态表: $code", code in Smiles.entries)
            }
        }
    }

    @Test
    fun `官方分组标签取自已知分组名`() {
        val labels = officialEmojiGroups().map { it.label }
        assertTrue(labels.isNotEmpty())
        assertTrue(labels.all { it in SMILE_GROUP_LABELS.values })
    }

    @Test
    fun `官方分组摘要条数与 codes 数量一致`() {
        val official = officialEmojiGroups()
        val summaries = summarizeEmojiPackages(official, emptyList())
        assertEquals(official.size, summaries.size)
        official.forEachIndexed { index, group ->
            assertEquals(EmojiSource.OFFICIAL, summaries[index].source)
            assertEquals(group.codes.size, summaries[index].itemCount)
            assertEquals(group.label, summaries[index].label)
        }
    }

    // ---------- 第三方分组归并 ----------

    @Test
    fun `第三方分组归并丢弃空白 img 与空组`() {
        val groups = thirdPartyEmoteGroups(
            listOf(
                cat(
                    "AC娘",
                    grp("哭", "./mon_a", "   "),
                    grp("空组"),
                    grp("正常", "./mon_b"),
                ),
            ),
        )
        assertEquals(2, groups.size)
        assertEquals("AC娘·哭", groups[0].label)
        assertEquals(1, groups[0].items.size)
        assertEquals("AC娘·正常", groups[1].label)
    }

    @Test
    fun `第三方分组名回退到作者名再到第三方`() {
        val groups = thirdPartyEmoteGroups(
            listOf(
                cat("", grp("", "./mon_x", author = "老王")),
                cat("", grp("", "./mon_y", author = "")),
            ),
        )
        assertEquals("老王", groups[0].label)
        assertEquals("第三方", groups[1].label)
    }

    @Test
    fun `第三方空分类表返回空分组`() {
        assertTrue(thirdPartyEmoteGroups(emptyList()).isEmpty())
    }

    // ---------- 摘要归并 / 计数 ----------

    @Test
    fun `摘要官方在前第三方在后且来源标记正确`() {
        val official = officialEmojiGroups().take(2)
        val thirdParty = thirdPartyEmoteGroups(
            listOf(cat("梗图", grp("打包", "./mon_1", "./mon_2"))),
        )
        val summaries = summarizeEmojiPackages(official, thirdParty)

        assertEquals(official.size + thirdParty.size, summaries.size)
        summaries.take(official.size).forEach {
            assertEquals(EmojiSource.OFFICIAL, it.source)
        }
        summaries.drop(official.size).forEach {
            assertEquals(EmojiSource.THIRD_PARTY, it.source)
        }
        val thirdPartySummary = summaries.last()
        assertEquals("梗图·打包", thirdPartySummary.label)
        assertEquals(2, thirdPartySummary.itemCount)
    }

    @Test
    fun `空输入摘要为空且总条数为 0`() {
        val summaries = summarizeEmojiPackages(emptyList(), emptyList())
        assertTrue(isEmojiPackageEmpty(summaries))
        assertEquals(0, totalEmoteCount(summaries))
    }

    @Test
    fun `总条数按分组累加`() {
        val thirdParty = thirdPartyEmoteGroups(
            listOf(
                cat("一", grp("a", "./mon_1")),
                cat("二", grp("b", "./mon_2", "./mon_3")),
            ),
        )
        val summaries = summarizeEmojiPackages(emptyList(), thirdParty)
        assertEquals(3, totalEmoteCount(summaries))
        assertFalse(isEmojiPackageEmpty(summaries))
    }

    // ---------- 来源文案 ----------

    @Test
    fun `来源文案映射官方与第三方`() {
        assertEquals("官方", emojiSourceLabel(EmojiSource.OFFICIAL))
        assertEquals("第三方", emojiSourceLabel(EmojiSource.THIRD_PARTY))
    }

    // ---------- 分组唯一键 ----------

    @Test
    fun `官方分组键带官方前缀且取自分组 key`() {
        val official = officialEmojiGroups()
        assertTrue(official.isNotEmpty())
        official.forEach { group ->
            val key = officialEmojiGroupKey(group)
            assertEquals("official_${group.key}", key)
            assertTrue(key.startsWith("official_"))
        }
    }

    @Test
    fun `第三方分组键带第三方前缀且取自分组名`() {
        val thirdParty = thirdPartyEmoteGroups(
            listOf(cat("AC娘", grp("哭", "./mon_a"))),
        )
        assertEquals(1, thirdParty.size)
        val key = thirdPartyEmoteGroupKey(thirdParty.first())
        assertEquals("thirdParty_AC娘·哭", key)
    }

    // ---------- 启用 / 关闭开关集合 ----------

    @Test
    fun `分组不在隐藏集合即为启用`() {
        val official = officialEmojiGroups().take(1)
        val key = officialEmojiGroupKey(official.first())
        assertTrue(isEmojiGroupEnabled(key, emptySet()))
        assertFalse(isEmojiGroupEnabled(key, setOf(key)))
    }

    @Test
    fun `关闭分组加入隐藏集启用分组移出隐藏集`() {
        val official = officialEmojiGroups().take(2)
        val first = officialEmojiGroupKey(official[0])
        val second = officialEmojiGroupKey(official[1])

        // 关闭第一个：隐藏集加入 first
        var hidden = toggleEmojiGroupHidden(first, enabled = false, hiddenKeys = emptySet())
        assertEquals(setOf(first), hidden)
        assertFalse(isEmojiGroupEnabled(first, hidden))
        assertTrue(isEmojiGroupEnabled(second, hidden))

        // 同时关闭第二个
        hidden = toggleEmojiGroupHidden(second, enabled = false, hiddenKeys = hidden)
        assertEquals(setOf(first, second), hidden)

        // 重新启用第一个：从隐藏集移除，其余不动
        hidden = toggleEmojiGroupHidden(first, enabled = true, hiddenKeys = hidden)
        assertEquals(setOf(second), hidden)
        assertTrue(isEmojiGroupEnabled(first, hidden))
        assertFalse(isEmojiGroupEnabled(second, hidden))
    }

    @Test
    fun `启用未知分组不会往隐藏集加键`() {
        val hidden = toggleEmojiGroupHidden("official_0", enabled = true, hiddenKeys = emptySet())
        assertTrue(hidden.isEmpty())
    }

    @Test
    fun `一键全开移除全部已列出分组的隐藏键且保留未列出键`() {
        val keys = listOf("official_a", "official_b", "thirdParty_x")
        val hidden = setOf("official_a", "thirdParty_x", "legacy_other")
        val next = enableAllEmojiGroups(keys, hidden)
        // 已列出的全开；不在当前列表里的旧键不受影响
        assertEquals(setOf("legacy_other"), next)
        assertTrue(keys.all { isEmojiGroupEnabled(it, next) })
        assertEquals(keys.size, enabledEmojiGroupCount(keys, next))
    }

    @Test
    fun `一键全关把全部已列出分组加入隐藏集合并保留原有键`() {
        val keys = listOf("official_a", "official_b", "thirdParty_x")
        val hidden = setOf("official_a", "legacy_other")
        val next = disableAllEmojiGroups(keys, hidden)
        assertEquals(keys.toSet() + "legacy_other", next)
        assertTrue(keys.none { isEmojiGroupEnabled(it, next) })
        assertEquals(0, enabledEmojiGroupCount(keys, next))
    }

    @Test
    fun `启用计数按当前列表统计不受未列出键影响`() {
        val keys = listOf("official_a", "official_b", "thirdParty_x")
        assertEquals(3, enabledEmojiGroupCount(keys, setOf("legacy_other")))
        assertEquals(1, enabledEmojiGroupCount(keys, setOf("official_a", "thirdParty_x")))
        assertEquals(0, enabledEmojiGroupCount(emptyList(), setOf("official_a")))
    }

    // ---------- 包 → 分组归并 ----------

    @Test
    fun `包归并官方在前第三方在后且条目字段一致`() {
        val official = officialEmojiGroups().take(2)
        val thirdParty = thirdPartyEmoteGroups(
            listOf(cat("梗图", grp("打包", "./mon_1", "./mon_2"))),
        )
        val packages = emojiPackageEntries(official, thirdParty)

        assertEquals(2, packages.size)
        assertEquals("官方表情包", packages[0].label)
        assertEquals("第三方表情包", packages[1].label)

        val officialEntries = packages[0].groups
        assertEquals(official.size, officialEntries.size)
        official.forEachIndexed { index, group ->
            val entry = officialEntries[index]
            assertEquals(officialEmojiGroupKey(group), entry.key)
            assertEquals(group.label, entry.label)
            assertEquals(group.codes.size, entry.itemCount)
            assertEquals(EmojiSource.OFFICIAL, entry.source)
        }

        val thirdPartyEntry = packages[1].groups.single()
        assertEquals(thirdPartyEmoteGroupKey(thirdParty.single()), thirdPartyEntry.key)
        assertEquals("梗图·打包", thirdPartyEntry.label)
        assertEquals(2, thirdPartyEntry.itemCount)
        assertEquals(EmojiSource.THIRD_PARTY, thirdPartyEntry.source)
    }

    @Test
    fun `空分组一侧不出包`() {
        val official = officialEmojiGroups().take(1)
        val onlyOfficial = emojiPackageEntries(official, emptyList())
        assertEquals(1, onlyOfficial.size)
        assertEquals("官方表情包", onlyOfficial[0].label)

        val onlyThirdParty = emojiPackageEntries(emptyList(), thirdPartyEmoteGroups(emptyList()))
        assertTrue(onlyThirdParty.isEmpty())
    }

    // ---------- 预览弹窗条目（整码查表 / 附件路径归一） ----------

    @Test
    fun `官方预览条目整码查表全部命中且 alt 为整码`() {
        officialEmojiGroups().forEach { group ->
            val items = officialPreviewItems(group)
            assertEquals(group.codes.size, items.size)
            group.codes.forEachIndexed { index, code ->
                assertEquals(code, items[index].alt)
                assertNotNull("官方表情应能查到图: $code", items[index].url)
                assertEquals(Smiles.entries[code], items[index].url)
            }
        }
    }

    @Test
    fun `官方预览条目未收录整码给 null 占位`() {
        val group = SmileGroup(
            key = "0",
            label = "默认",
            codes = listOf("[s::1]", "[s:xx:不存在]"),
        )
        val items = officialPreviewItems(group)
        assertEquals(2, items.size)
        assertNotNull(items[0].url)
        assertNull(items[1].url)
        assertEquals("[s:xx:不存在]", items[1].alt)
    }

    @Test
    fun `第三方预览条目归一附件相对路径`() {
        val groups = thirdPartyEmoteGroups(
            listOf(cat("梗图", grp("打包", "./mon_202612/10/x.png"))),
        )
        val items = thirdPartyPreviewItems(groups.single())
        assertEquals(1, items.size)
        assertEquals(
            "https://img.nga.cn/attachments/mon_202612/10/x.png",
            items.single().url,
        )
        assertEquals("./mon_202612/10/x.png", items.single().alt)
    }

    @Test
    fun `第三方预览条目 http 绝对地址升 https`() {
        val group = ThirdPartyEmoteGroupView(
            label = "站外",
            items = listOf(
                ThirdPartyEmoteItem(img = "http://i.example.com/a.png", name = "站外图"),
                ThirdPartyEmoteItem(img = "https://raw.giteeusercontent.com/a/b.png"),
            ),
        )
        val items = thirdPartyPreviewItems(group)
        assertEquals("https://i.example.com/a.png", items[0].url)
        assertEquals("站外图", items[0].alt)
        assertEquals("https://raw.giteeusercontent.com/a/b.png", items[1].url)
        assertEquals("https://raw.giteeusercontent.com/a/b.png", items[1].alt)
    }

    @Test
    fun `第三方预览条目空 img 归一为 null 且 alt 退回原始串`() {
        val group = ThirdPartyEmoteGroupView(
            label = "缺图",
            items = listOf(
                ThirdPartyEmoteItem(img = "   ", name = "缺名缺图"),
                ThirdPartyEmoteItem(img = "", name = "有名字"),
            ),
        )
        val items = thirdPartyPreviewItems(group)
        assertEquals(2, items.size)
        assertNull(items[0].url)
        assertEquals("缺名缺图", items[0].alt)
        assertNull(items[1].url)
        assertEquals("有名字", items[1].alt)
    }

    @Test
    fun `第三方预览条目不产生空组`() {
        val groups = thirdPartyEmoteGroups(
            listOf(
                cat("一", grp("a", "./mon_1")),
                cat("二", grp("空组")),
            ),
        )
        assertEquals(1, groups.size)
        val items = thirdPartyPreviewItems(groups.single())
        assertTrue(items.isNotEmpty())
        items.forEach { assertNotNull(it.url) }
    }
}
