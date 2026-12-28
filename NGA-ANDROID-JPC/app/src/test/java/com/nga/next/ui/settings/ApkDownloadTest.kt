package com.nga.next.ui.settings

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** APK 下载文件名生成规则（纯 JVM 单测）。 */
class ApkDownloadTest {

    @Test
    fun `保留资产名主体并追加时间戳`() {
        val name = apkDownloadFileName("NGA-Next-dev.apk", 1_700_000_000_000L)
        assertTrue(Regex("^NGA-Next-dev-\\d{8}-\\d{6}\\.apk$").matches(name))
    }

    @Test
    fun `大写扩展名与带空格资产名会被规范化`() {
        val name = apkDownloadFileName("NGA Next 1.2.3.APK", 1_700_000_000_000L)
        assertTrue(Regex("^NGA_Next_1\\.2\\.3-\\d{8}-\\d{6}\\.apk$").matches(name))
    }

    @Test
    fun `资产名缺失或全是非法字符时回退默认前缀`() {
        assertTrue(Regex("^NGA-Next-\\d{8}-\\d{6}\\.apk$").matches(apkDownloadFileName(null)))
        assertTrue(Regex("^NGA-Next-\\d{8}-\\d{6}\\.apk$").matches(apkDownloadFileName(" / ")))
    }

    @Test
    fun `不同时间戳生成不同文件名以避免下载冲突`() {
        val a = apkDownloadFileName("NGA-Next-dev.apk", 1_700_000_000_000L)
        val b = apkDownloadFileName("NGA-Next-dev.apk", 1_700_000_001_000L)
        assertNotEquals(a, b)
    }
}