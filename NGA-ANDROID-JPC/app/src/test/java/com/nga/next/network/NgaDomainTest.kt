package com.nga.next.network

import com.nga.next.mmkv.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [NgaDomain] 纯逻辑单测：2 个等效候选映射 / 默认域 / 非法或非等效域归一 / 切换与恢复默认 /
 * SNI 大写 / 资源域不动。不初始化 MMKV：读写均走注入 lambda，不碰 [SettingsStore] 实例。
 */
class NgaDomainTest {

    @Test
    fun `candidates list has two equivalent hosts in order`() {
        assertEquals(
            listOf("bbs.nga.cn", "ngabbs.com"),
            NgaDomain.CANDIDATES,
        )
        assertEquals(SettingsStore.DEFAULT_WEB_DOMAIN, NgaDomain.DEFAULT)
    }

    @Test
    fun `normalize keeps valid candidate and trims lowercases`() {
        assertEquals("ngabbs.com", NgaDomain.normalize("  NGABBS.COM  "))
        assertEquals("bbs.nga.cn", NgaDomain.normalize("BBS.NGA.CN"))
    }

    @Test
    fun `normalize falls back to default for blank unknown non-equivalent null`() {
        val default = NgaDomain.DEFAULT
        assertEquals(default, NgaDomain.normalize(null))
        assertEquals(default, NgaDomain.normalize(""))
        assertEquals(default, NgaDomain.normalize("   "))
        assertEquals(default, NgaDomain.normalize("nga.178.com"))
        assertEquals(default, NgaDomain.normalize("evil.example"))
        // g.nga.cn 只 302 跳转、app.nga.cn 是落地页（接口 404），不是等效站点域
        assertEquals(default, NgaDomain.normalize("g.nga.cn"))
        assertEquals(default, NgaDomain.normalize("app.nga.cn"))
    }

    @Test
    fun `isSiteHost matches candidates only`() {
        assertTrue(NgaDomain.isSiteHost("bbs.nga.cn"))
        assertTrue(NgaDomain.isSiteHost("NGABBS.COM"))
        assertFalse(NgaDomain.isSiteHost("g.nga.cn"))
        assertFalse(NgaDomain.isSiteHost("app.nga.cn"))
        assertFalse(NgaDomain.isSiteHost("img.nga.cn"))
        assertFalse(NgaDomain.isSiteHost("img4.nga.cn"))
        assertFalse(NgaDomain.isSiteHost("img8.nga.cn"))
        assertFalse(NgaDomain.isSiteHost("user-file.nga.cn"))
        assertFalse(NgaDomain.isSiteHost(null))
        assertFalse(NgaDomain.isSiteHost(""))
    }

    @Test
    fun `isAssetHost matches resource domains only`() {
        assertTrue(NgaDomain.isAssetHost("img.nga.cn"))
        assertTrue(NgaDomain.isAssetHost("img4.nga.cn"))
        assertTrue(NgaDomain.isAssetHost("img8.nga.cn"))
        assertTrue(NgaDomain.isAssetHost("user-file.nga.cn"))
        assertFalse(NgaDomain.isAssetHost("bbs.nga.cn"))
        assertFalse(NgaDomain.isAssetHost("ngabbs.com"))
    }

    @Test
    fun `baseUrl builds https root and normalizes input`() {
        assertEquals("https://bbs.nga.cn/", NgaDomain.baseUrl("bbs.nga.cn"))
        assertEquals("https://ngabbs.com/", NgaDomain.baseUrl("NGABBS.COM"))
        assertEquals("https://bbs.nga.cn/", NgaDomain.baseUrl("app.nga.cn"))
        assertEquals("https://bbs.nga.cn/", NgaDomain.baseUrl("not-a-host"))
    }

    @Test
    fun `sniFor returns uppercase for candidates and null for unknown`() {
        assertEquals("BBS.NGA.CN", NgaDomain.sniFor("bbs.nga.cn"))
        assertEquals("NGABBS.COM", NgaDomain.sniFor("ngabbs.com"))
        assertNull(NgaDomain.sniFor("g.nga.cn"))
        assertNull(NgaDomain.sniFor("app.nga.cn"))
        assertNull(NgaDomain.sniFor("unknown.example"))
    }

    @Test
    fun `poolFor maps candidates to web pool and keeps asset pools separate`() {
        assertEquals(NgaHosts.WEB_POOL, NgaDomain.poolFor("bbs.nga.cn"))
        assertEquals(NgaHosts.WEB_POOL, NgaDomain.poolFor("ngabbs.com"))
        assertTrue(NgaDomain.poolFor("g.nga.cn").isEmpty())
        assertTrue(NgaDomain.poolFor("app.nga.cn").isEmpty())
        assertEquals(NgaHosts.ATTACH_POOL, NgaDomain.poolFor("img.nga.cn"))
        assertEquals(NgaHosts.RES_POOL, NgaDomain.poolFor("img4.nga.cn"))
        assertEquals(NgaHosts.WEB_POOL, NgaDomain.poolFor("img8.nga.cn"))
        assertTrue(NgaDomain.poolFor("unknown.example").isEmpty())
    }

    @Test
    fun `select writes normalized candidate and returns effective host`() {
        val writes = mutableListOf<String>()
        val result = NgaDomain.select("  NGABBS.COM  ") { writes += it }
        assertEquals("ngabbs.com", result)
        assertEquals(listOf("ngabbs.com"), writes)
    }

    @Test
    fun `select writes default when input invalid`() {
        val writes = mutableListOf<String>()
        val result = NgaDomain.select("nope") { writes += it }
        assertEquals(NgaDomain.DEFAULT, result)
        assertEquals(listOf(NgaDomain.DEFAULT), writes)
    }

    @Test
    fun `select writes default for non-equivalent domains`() {
        val writes = mutableListOf<String>()
        assertEquals(NgaDomain.DEFAULT, NgaDomain.select("app.nga.cn") { writes += it })
        assertEquals(listOf(NgaDomain.DEFAULT), writes)
    }

    @Test
    fun `resetDefault writes default host`() {
        val writes = mutableListOf<String>()
        val result = NgaDomain.resetDefault { writes += it }
        assertEquals(NgaDomain.DEFAULT, result)
        assertEquals(listOf(NgaDomain.DEFAULT), writes)
    }

    @Test
    fun `current reads injected source and normalizes`() {
        assertEquals("ngabbs.com", NgaDomain.current { "  NGABBS.COM  " })
        assertEquals(NgaDomain.DEFAULT, NgaDomain.current { "app.nga.cn" })
        assertEquals(NgaDomain.DEFAULT, NgaDomain.current { "junk" })
    }
}