package com.nga.webapi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 图床单引号 JS 字面量解析（`ResourceApi.md` §12 实测响应形态）。 */
class JsLiteralTest {

    @Test
    fun `单引号对象 剥壳后解析出 url`() {
        val raw = "window.script_muti_get_var_store={data:{url:'|.a/63137267_0.jpg?n', isImg:'jpg'}}"
        val obj = JsLiteral.parseObject(raw)
        val data = obj!!["data"].toString()
        assertTrue(data, data.contains("|.a/63137267_0.jpg?n"))
        assertTrue(data, data.contains("jpg"))
    }

    @Test
    fun `双引号 json 里的撇号不被当成单引号字符串`() {
        val raw = """{"data":{"msg":"it's ok","base":"https://user-file.nga.cn"}}"""
        val obj = JsLiteral.parseObject(raw)!!
        assertTrue(obj.toString(), obj.toString().contains("it's ok"))
    }

    @Test
    fun `uget 空列表 thumbs 空串 归一为 null 仍可解析`() {
        val raw = "window.script_muti_get_var_store={data:{base:'https://user-file.nga.cn',thumbs:''}}"
        val obj = JsLiteral.parseObject(raw)!!
        assertTrue(obj.toString().contains("user-file.nga.cn"))
    }

    @Test
    fun `错误响应 error_code 与 error 文本`() {
        val raw = "window.script_muti_get_var_store={error_code:6,error:'文件类型错误'}"
        val obj = JsLiteral.parseObject(raw)!!
        assertEquals("6", obj["error_code"].toString())
        assertTrue(obj.toString().contains("文件类型错误"))
    }

    @Test
    fun `非字面量 返回 null`() {
        assertNull(JsLiteral.parseObject("<html>502 Bad Gateway</html>"))
    }
}