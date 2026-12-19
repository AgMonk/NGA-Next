package com.nga.webapi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GbkSafeTest {

    @Test
    fun `gbk characters and ascii stay unchanged`() {
        val text = "蓝球 abc 123，标点！"
        assertTrue(GbkSafe.isGbkEncodable('蓝'.code))
        assertTrue(GbkSafe.isGbkEncodable('，'.code))
        assertTrue(GbkSafe.isGbkEncodable(0x7f))
        assertSame(text, GbkSafe.encodeNotGbk(text))
    }

    @Test
    fun `snowflake with variation selector becomes numeric entities`() {
        // 复现「蓝❄️球」：U+2744、U+FE0F 均不在 GBK 字符集内
        val text = "蓝\u2744\uFE0F球"
        assertFalse(GbkSafe.isGbkEncodable(0x2744))
        assertFalse(GbkSafe.isGbkEncodable(0xFE0F))
        assertEquals("蓝&#10052;&#65039;球", GbkSafe.encodeNotGbk(text))
    }

    @Test
    fun `supplementary emoji is escaped as whole code point not surrogate pair`() {
        val text = "标题😨结束"
        assertEquals("标题&#128552;结束", GbkSafe.encodeNotGbk(text))
        assertFalse(GbkSafe.isGbkEncodable(0x1F628))
    }

    @Test
    fun `submit byte length follows encoded entity length`() {
        // 「蓝」「球」各 2 字节 + U+2744 实体 &#10052; 8 字节 + U+FE0F 实体 &#65039; 8 字节
        val text = "蓝\u2744\uFE0F球"
        assertEquals(20, GbkSafe.gbkSubmitBytes(text))
        assertEquals(18, GbkSafe.encodeNotGbk(text).length)
    }
}