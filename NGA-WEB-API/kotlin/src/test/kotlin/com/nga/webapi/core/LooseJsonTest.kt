package com.nga.webapi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LooseJsonTest {

    @Test
    fun `裸键补引号`() {
        val raw = """{error: 0, data: {tid: 123, subject: "标题"}}"""
        assertEquals(
            """{"error": 0, "data": {"tid": 123, "subject": "标题"}}""",
            LooseJson.quoteBareKeys(raw),
        )
    }

    @Test
    fun `剥掉 window 赋值包裹`() {
        val raw = """window.script_muti_get_var_store({"error":0,"data":{"0":{"all":[]}}});"""
        assertEquals("""{"error":0,"data":{"0":{"all":[]}}}""", LooseJson.stripWrapper(raw))
    }

    @Test
    fun `剥掉 html 包裹的 script_muti_get_var_store`() {
        val raw = """<html><head><meta http-equiv='Content-Type' content='text/html; charset=GBK'></head><body><script>window.script_muti_get_var_store={"data":{"0":"x","1":"cs","2":"https://img8.nga.cn/attach.php?checksum=cs&opt="},"time":1}</script></body></html>"""
        assertEquals(
            """{"data":{"0":"x","1":"cs","2":"https://img8.nga.cn/attach.php?checksum=cs&opt="},"time":1}""",
            LooseJson.stripWrapper(raw),
        )
    }

    @Test
    fun `裸对象不被误剥`() {
        val raw = """{"error":0,"data":{}}"""
        assertEquals(raw, LooseJson.stripWrapper(raw))
    }

    @Test
    fun `信封解析成功`() {
        val env = Envelope.parse("""{"error":0,"data":{"1":"ok"}}""")
        assertTrue(env.isOk)
        assertEquals("ok", env.data!!["1"]!!.toString().trim('"'))
    }

    @Test
    fun `信封解析错误码`() {
        val env = Envelope.parse("""{"error":{"code":2048,"message":"没有符合条件的结果"}}""")
        assertFalse(env.isOk)
        assertEquals(2048, env.code)
        assertEquals("没有符合条件的结果", env.message)
    }

    @Test
    fun `信封解析裸字面量`() {
        val env = Envelope.parse("""{error: 0, data: {}}""")
        assertTrue(env.isOk)
    }

    /**
     * 字符串内部的裸键字面量不许被改（`tid=35183539` 的 `__F.custom_level` 就是这个形态）。
     * 早期整串正则会把 `,n:` 补成 `,"n":` 插进字符串里，把一个合法响应改坏。
     */
    @Test
    fun `字符串内的裸键字面量保持原样`() {
        val raw = """{"__F":{"custom_level":"[{r:100,n:\"临时盒饭\"}]","other":"x"}}"""
        val out = LooseJson.quoteBareKeys(raw)
        assertEquals("补引号不许动字符串内部", raw, out)
    }

    /** 值位的空串归一成 null；字符串内部的 `""` 不动。 */
    @Test
    fun `值位空串归一成 null 且不动正文里的引号`() {
        val raw = """{"a":"","b":"他说""就走了","c":["",1]}"""
        val out = LooseJson.emptyStringToNull(raw)
        assertEquals("""{"a":null,"b":"他说""就走了","c":[null,1]}""", out)
    }
}
