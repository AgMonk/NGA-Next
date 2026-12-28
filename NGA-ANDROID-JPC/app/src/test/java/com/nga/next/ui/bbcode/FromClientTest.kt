/*
 * 7.10 来源客户端可读化：`from_client` 原始串 → `安卓(小米)v9.9.64` 这类文案。
 * 规则对齐 web-vite `utils/fromClient.ts`（该文件又对齐 Kotlin 原实现）。
 */

package com.nga.next.ui.bbcode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FromClientTest {

    @Test
    fun `PC 与未知类型`() {
        assertEquals("PC", FromClient.format("0"))
        assertEquals("PC", FromClient.format("0 /"))
        // `101 /` 是 web 端编号，未映射 → 不显示（比原样打数字可读）
        assertNull(FromClient.format("101 /"))
        assertNull(FromClient.format(""))
        assertNull(FromClient.format(null))
        assertNull(FromClient.format("   "))
    }

    @Test
    fun `安卓 品牌与两位一段的版本`() {
        // 实测 "8 小米 90964" → 版本 90964 拆成 9.9.64；设备名单段不含空格 → 不带品牌（web-vite 同口径）
        assertEquals("安卓v9.9.64", FromClient.format("8 小米 90964"))
        // 设备名含空格：取首段当品牌；版本仍按两位一段切（"1309" → 13.9）
        assertEquals("安卓(Redmi)v13.9", FromClient.format("8 Redmi Note 13 1309"))
        // 版本串缺失 → 只报平台
        assertEquals("安卓", FromClient.format("8 小米"))
    }

    @Test
    fun `苹果 品牌取逗号前`() {
        assertEquals("苹果(iPhone)v15.3", FromClient.format("7 iPhone,13 15.3"))
        assertEquals("苹果v16.0", FromClient.format("7 iPad 16.0"))
        // 版本非数字 → 只报平台
        assertEquals("苹果", FromClient.format("7 iPhone x"))
    }

    @Test
    fun `鸿蒙与特殊端`() {
        assertEquals("鸿蒙v4.2.0", FromClient.format("31 4.2.0"))
        assertEquals("鸿蒙", FromClient.format("31"))
        // 特殊端只给品牌，不带版本（web-vite 同口径）
        assertEquals("特殊(某设备)", FromClient.format("100 某设备 其它 v1"))
        assertEquals("特殊", FromClient.format("100"))
    }

    @Test
    fun `版本数字串拆分`() {
        assertEquals("9.9.64", FromClient.versionOf("90964"))
        assertEquals("1.0", FromClient.versionOf("100"))
        assertNull(FromClient.versionOf("abc"))
        assertNull(FromClient.versionOf(""))
    }
}
