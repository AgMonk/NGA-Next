package com.nga.webapi.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NgaCookieTest {

    @Test
    fun `从 WebView Cookie 串抽三元组`() {
        val header = "ngaPassportUid=39841854; ngaPassportUrlencodedUname=%D2%F8%D6%AE%CA%AF; " +
            "ngaPassportCid=abc123; other=1"
        val cookie = NgaCookieCodec.parse(header)!!
        assertEquals(39841854L, cookie.uid)
        assertEquals("%D2%F8%D6%AE%CA%AF", cookie.unameEncoded)
        assertEquals("abc123", cookie.cid)
        // 展示名按 GB18030 解出来应是「银之石」，按 UTF-8 解会是乱码
        assertEquals("银之石", cookie.unameHint)
    }

    @Test
    fun `缺任一项视为未登录`() {
        assertNull(NgaCookieCodec.parse("ngaPassportUid=1; ngaPassportCid=x"))
        assertNull(NgaCookieCodec.parse("ngaPassportUid=0; ngaPassportUrlencodedUname=a; ngaPassportCid=x"))
        assertNull(NgaCookieCodec.parse(""))
        assertNull(NgaCookieCodec.parse(null))
    }

    @Test
    fun `宽松解析允许缺 uname 但 uid 与 cid 仍必填`() {
        val cookie = NgaCookieCodec.parse("ngaPassportUid=39841854; ngaPassportCid=abc123; other=1", requireUname = false)!!
        assertEquals(39841854L, cookie.uid)
        assertEquals("", cookie.unameEncoded)
        assertEquals("abc123", cookie.cid)
        // 宽松模式仍要求 cid 与合法 uid
        assertNull(NgaCookieCodec.parse("ngaPassportUid=1", requireUname = false))
        assertNull(NgaCookieCodec.parse("ngaPassportCid=x", requireUname = false))
        assertNull(NgaCookieCodec.parse("ngaPassportUid=0; ngaPassportCid=x", requireUname = false))
        // 默认严格模式行为不变
        assertNull(NgaCookieCodec.parse("ngaPassportUid=39841854; ngaPassportCid=abc123"))
    }

    @Test
    fun `uname 为空时请求头不带空 uname 段`() {
        assertEquals(
            "ngaPassportUid=7; ngaPassportCid=c",
            NgaCookie(uid = 7, unameEncoded = "", cid = "c").toHeader(),
        )
    }

    @Test
    fun `cookie 头顺序固定，uname 原样回送`() {
        val cookie = NgaCookie(uid = 7, unameEncoded = "%D2%F8", cid = "c")
        assertEquals("ngaPassportUid=7; ngaPassportUrlencodedUname=%D2%F8; ngaPassportCid=c", cookie.toHeader())
    }

    @Test
    fun `手工录入的用户名按 GB18030 编码`() {
        val encoded = NgaCookieCodec.encodeUname("银之石")
        assertEquals("%D2%F8%D6%AE%CA%AF", encoded)
        assertEquals("银之石", percentDecode(encoded, NgaCookieCodec.GB18030))
    }

    @Test
    fun `ASCII 用户名不被编码`() {
        assertEquals("Alice-01", NgaCookieCodec.encodeUname("Alice-01"))
    }

    @Test
    fun `无用户名时展示占位`() {
        assertEquals("UID 9", NgaCookie(uid = 9, unameEncoded = "", cid = "c").displayName())
    }
}
