/*
 * 面向用户的错误文案单测：
 * - 服务端业务码前缀要剥掉（`2048:你必须绑定手机…` → `你必须绑定手机…`）；
 * - 解析失败（ParseError）不能把诊断信封（`envelope(len=890, head=<html>…)`）直接摆到界面上，
 *   必须换成一句人话——2026-12-15 真机在签名编辑页看到过原始信封。
 */

package com.nga.next.viewmodel

import com.nga.webapi.core.NgaApiException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorTextTest {

    @Test
    fun `api error shows server detail without business code`() {
        val e = NgaApiException.ApiError(200, 2048, "2048:你必须绑定手机激活账号以进行此操作")
        assertEquals("你必须绑定手机激活账号以进行此操作", e.userMessage("加载失败"))
    }

    @Test
    fun `api error without detail falls back`() {
        val e = NgaApiException.ApiError(403, 1, null)
        assertEquals("加载失败", e.userMessage("加载失败"))
    }

    @Test
    fun `两位业务码也要剥掉 版面权限接口实测回 56 码`() {
        // `view_privilege` 实测：HTTP 404 + error[0]="56:版面ID541不存在"（3.6 版面权限弹窗）
        val e = NgaApiException.ApiError(404, 56, "56:版面ID541不存在")
        assertEquals("版面ID541不存在", e.userMessage("权限信息加载失败"))
    }

    @Test
    fun `short human parse error passes through`() {
        // 业务层自己给的短句是有意义的，不能被通用文案吞掉（UserFavorViewModel 依赖这条）；
        // ParseError 的构造器会给 stage 套上「解析失败（…）」
        val e = NgaApiException.ParseError("该用户设置了隐私")
        assertEquals("解析失败（该用户设置了隐私）", e.userMessage("加载失败"))
    }

    @Test
    fun `over long parse error is replaced by readable text`() {
        val e = NgaApiException.ParseError("x".repeat(200))
        assertEquals("读取签名失败：服务端返回了异常页面，请稍后重试", e.userMessage("读取签名失败"))
    }

    @Test
    fun `parse error is turned into readable text and hides envelope`() {
        val e = NgaApiException.ParseError(
            "envelope(len=890, head=<html><head><meta http-equiv='Content-Type' content='text/html; charset=GBK'></h)",
        )
        val text = e.userMessage("读取签名失败")
        assertEquals("读取签名失败：服务端返回了异常页面，请稍后重试", text)
        assertFalse("诊断信封不该出现在界面文案里", text.contains("envelope"))
        assertFalse(text.contains("<html>"))
    }

    @Test
    fun `unknown throwable keeps its own message`() {
        assertEquals("timeout", IllegalStateException("timeout").userMessage())
    }

    @Test
    fun `throwable without message says network`() {
        val text = RuntimeException().userMessage()
        assertTrue(text.isNotBlank())
    }
}