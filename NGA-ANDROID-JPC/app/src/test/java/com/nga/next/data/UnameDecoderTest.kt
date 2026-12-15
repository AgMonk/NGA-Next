package com.nga.next.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * [UnameDecoder] 自适应解码单测：覆盖 GBK / UTF-8 两种百分号编码、明文原样、
 * 非标准 `%uXXXX`、大小写 hex、空串、坏串与 ASCII + 中文混排。
 *
 * 真实 Cookie 里两种编码都出现过（见 UnameDecoder KDoc），所以不能只断言其中一种。
 */
class UnameDecoderTest {

    @Test
    fun `GBK 百分号编码解出中文`() {
        // %D6%D0%CE%C4 是「中文」的 GB18030 字节流
        assertEquals("中文", UnameDecoder.decode("%D6%D0%CE%C4"))
    }

    @Test
    fun `UTF-8 百分号编码解出中文`() {
        // %E4%B8%AD%E6%96%87 是「中文」的 UTF-8 字节流
        assertEquals("中文", UnameDecoder.decode("%E4%B8%AD%E6%96%87"))
    }

    @Test
    fun `明文中文原样返回 不二次解码`() {
        assertEquals("中文", UnameDecoder.decode("中文"))
    }

    @Test
    fun `明文 ASCII 用户名原样返回`() {
        assertEquals("NGA_User", UnameDecoder.decode("NGA_User"))
    }

    @Test
    fun `非标准 uXXXX 转义解出中文`() {
        assertEquals("中文", UnameDecoder.decode("%u4E2D%u6587"))
    }

    @Test
    fun `小写 hex 百分号编码可解`() {
        assertEquals("中", UnameDecoder.decode("%e4%b8%ad"))
    }

    @Test
    fun `空串与空白返回空串`() {
        assertEquals("", UnameDecoder.decode(""))
        assertEquals("", UnameDecoder.decode("   "))
        assertEquals("", UnameDecoder.decode(null))
    }

    @Test
    fun `坏百分号串不抛异常 原样保留`() {
        // %ZZ 不是合法 hex；解码失败兜底返回原串，绝不抛出
        val bad = "%ZZ"
        assertEquals(bad, UnameDecoder.decode(bad))
    }

    @Test
    fun `ASCII 与中文混排按段解码`() {
        assertEquals("abc中", UnameDecoder.decode("abc%E4%B8%AD"))
    }

    @Test
    fun `加号保持原样 不转空格`() {
        // NGA 用 %20 表示空格，用户名里真的可能出现 +，不能按表单编码转成空格
        assertEquals("a+b", UnameDecoder.decode("a+b"))
    }

    @Test
    fun `重复解码幂等 明文与已解码结果不被破坏`() {
        val encoded = "%E4%B8%AD%E6%96%87"
        val once = UnameDecoder.decode(encoded)
        assertEquals(once, UnameDecoder.decode(once))
        assertFalse("%" in once)
    }

    @Test
    fun `裸中文与百分号编码混排容忍不崩`() {
        // 已有一部分被解成明文、一部分仍是百分号编码：逐段保留裸中文，编码段正常解
        assertEquals("中文中", UnameDecoder.decode("中文%E4%B8%AD"))
    }
}
