package com.nga.webapi.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockConfigCodecTest {

    @Test
    fun `parse 三行配置`() {
        val cfg = BlockConfigCodec.parse("1\n关键词A 关键词B\n12345/某用户 67890")
        assertEquals("1", cfg.marker)
        assertEquals("关键词A 关键词B", cfg.keywords)
        assertEquals("12345/某用户 67890", cfg.users)
    }

    @Test
    fun `首行不是 1 视为空配置`() {
        val cfg = BlockConfigCodec.parse("0\n关键词\n12345")
        assertTrue(cfg.isEmpty)
    }

    @Test
    fun `空响应视为空配置`() {
        assertTrue(BlockConfigCodec.parse("").isEmpty)
    }

    @Test
    fun `缺行不崩且按空处理`() {
        val cfg = BlockConfigCodec.parse("1")
        assertEquals("1", cfg.marker)
        assertEquals("", cfg.keywords)
        assertEquals("", cfg.users)
    }

    @Test
    fun `CRLF 行尾被去掉`() {
        val cfg = BlockConfigCodec.parse("1\r\n关键词\r\n12345\r\n")
        assertEquals("关键词", cfg.keywords)
        assertEquals("12345", cfg.users)
    }

    @Test
    fun `名单归一 有 UID 只留 UID 纯用户名保留`() {
        val out = BlockConfigCodec.normalizeUsers("12345/某用户 67890 测试用户乙 12345/别名")
        assertEquals("12345 67890 测试用户乙", out)
    }

    @Test
    fun `名单归一 多空白与制表符分隔`() {
        val out = BlockConfigCodec.normalizeUsers("  12345\t67890\n\n999  ")
        assertEquals("12345 67890 999", out)
    }

    @Test
    fun `写回保留未指定的行`() {
        val base = BlockConfigCodec.parse("1\n关键词A\n12345")
        val next = BlockConfigCodec.merge(base, users = "12345 67890")
        assertEquals("关键词A", next.keywords)
        assertEquals("12345 67890", next.users)
    }

    @Test
    fun `payload 形如三行且名单已归一`() {
        val cfg = BlockConfig(marker = "1", keywords = " 关键词A ", users = "12345/某用户")
        assertEquals("1\n关键词A\n12345", cfg.toPayload())
    }
}
