package com.nga.next.ui.post

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 话题标签插入标题（对齐旧 App `ON_CLICK_TOPIC_KEY`）+ 附件 BBCode 面板口径单测。
 */
class TopicKeySnippetTest {

    @Test
    fun `空标题插入标签成为前缀`() {
        assertEquals("[同人创作]", applyTopicKeyToTitle("", "[同人创作]"))
    }

    @Test
    fun `已有标题时标签插在最前`() {
        assertEquals("[同人创作]我的标题", applyTopicKeyToTitle("我的标题", "[同人创作]"))
    }

    @Test
    fun `标题已以该标签开头时不重复叠加`() {
        assertEquals("[同人创作]我的标题", applyTopicKeyToTitle("[同人创作]我的标题", "[同人创作]"))
    }

    @Test
    fun `空白标签不改变标题`() {
        assertEquals("我的标题", applyTopicKeyToTitle("我的标题", "  "))
    }

    @Test
    fun `BBS 代码面板不再提供手输的附件条目`() {
        // 旧 App PostBbsCodeModel 无「附件」按钮：附件 BBCode 由附件面板点击条目自动插入
        assertFalse(ALL_BBS_CODE_PANEL_ENTRIES.any { it.label == "附件" })
    }

    @Test
    fun `强制分类标签展示带必选后缀`() {
        assertEquals("[同人创作]（必选）", topicKeyLabel(com.nga.webapi.api.PostApi.TopicKey(name = "[同人创作]", gray = true, bit = 1L)))
    }

    @Test
    fun `普通标签展示不带必选后缀`() {
        assertEquals("[公告]", topicKeyLabel(com.nga.webapi.api.PostApi.TopicKey(name = "[公告]", gray = false, bit = null)))
    }
}