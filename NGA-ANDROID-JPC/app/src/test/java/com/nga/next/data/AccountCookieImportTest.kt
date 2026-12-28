package com.nga.next.data

import com.nga.webapi.model.NgaCookie
import com.nga.webapi.model.NgaCookieCodec
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 粘贴导入 Cookie：`ngaPassportUrlencodedUname` 可省略，用户名用 uid + cid 查自己用户信息补齐。
 */
class AccountCookieImportTest {

    @Test
    fun `缺 uname 时用 uid 与 cid 查询补出用户名并按 GB18030 编码`() = runTest {
        var queried: NgaCookie? = null
        val (result, cookie) = resolveImportedCookie(
            "ngaPassportUid=10000001; ngaPassportCid=abc123; other=1",
        ) { c ->
            queried = c
            "测试用户乙"
        }
        assertEquals(CookieImportResult.Ok, result)
        assertEquals(10000001L, queried?.uid)
        assertEquals("abc123", queried?.cid)
        // 查询时只需要 uid + cid，不能带空的 uname 段
        assertEquals("ngaPassportUid=10000001; ngaPassportCid=abc123", queried?.toHeader())
        assertEquals(10000001L, cookie?.uid)
        assertEquals("abc123", cookie?.cid)
        assertEquals(NgaCookieCodec.encodeUname("测试用户乙"), cookie?.unameEncoded)
        // 写回编码串后解码应还原明文
        assertEquals("测试用户乙", cookie?.unameHint)
    }

    @Test
    fun `带完整 uname 时沿用原串且不发起查询`() = runTest {
        var called = false
        val (result, cookie) = resolveImportedCookie(
            "ngaPassportUid=7; ngaPassportUrlencodedUname=%D2%F8; ngaPassportCid=c",
        ) {
            called = true
            "不该被调用"
        }
        assertEquals(CookieImportResult.Ok, result)
        assertTrue(!called)
        assertEquals("%D2%F8", cookie?.unameEncoded)
    }

    @Test
    fun `缺 uid 或 cid 判不合法且不查询`() = runTest {
        var called = false
        val lookup: suspend (NgaCookie) -> String? = { called = true; "x" }
        assertEquals(CookieImportResult.Invalid, resolveImportedCookie("ngaPassportCid=c", lookup).first)
        assertEquals(CookieImportResult.Invalid, resolveImportedCookie("ngaPassportUid=1", lookup).first)
        assertEquals(CookieImportResult.Invalid, resolveImportedCookie("", lookup).first)
        assertNull(resolveImportedCookie("ngaPassportUid=1", lookup).second)
        assertTrue(!called)
    }

    @Test
    fun `查询失败 空白或匿名占位名都判失败`() = runTest {
        val raw = "ngaPassportUid=123; ngaPassportCid=c"
        assertEquals(CookieImportResult.LookupFailed, resolveImportedCookie(raw) { null }.first)
        assertEquals(CookieImportResult.LookupFailed, resolveImportedCookie(raw) { "  " }.first)
        assertEquals(CookieImportResult.LookupFailed, resolveImportedCookie(raw) { "UID123" }.first)
        assertEquals(CookieImportResult.LookupFailed, resolveImportedCookie(raw) { "UID:123" }.first)
        assertNull(resolveImportedCookie(raw) { "UID:123" }.second)
    }

    @Test
    fun `与 uid 无关的 UID 开头名字不算匿名占位`() = runTest {
        val (result, cookie) = resolveImportedCookie("ngaPassportUid=123; ngaPassportCid=c") { "UID12345" }
        assertEquals(CookieImportResult.Ok, result)
        assertEquals("UID12345", cookie?.unameEncoded)
    }
}