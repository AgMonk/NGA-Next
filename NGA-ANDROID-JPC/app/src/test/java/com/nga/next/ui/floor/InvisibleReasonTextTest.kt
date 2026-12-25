package com.nga.next.ui.floor

import com.nga.webapi.api.InvisibleReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 「这楼为什么看不到」文案单测（5.21）。
 * 覆盖标题两态、正文三种拼接/回退、提示语锁定/非作者/权限版面三态。
 */
class InvisibleReasonTextTest {

    @Test
    fun `标题 有原因与无原因`() {
        assertEquals("这楼为什么看不到", invisibleReasonTitle(InvisibleReason(58, "此回复被锁定")))
        assertEquals("这楼可能已不可见", invisibleReasonTitle(null))
    }

    @Test
    fun `正文 带码拼接码号与文案`() {
        val body = invisibleReasonBody(InvisibleReason(58, "此回复被锁定"), "这楼可能已不可见")
        assertEquals("服务端：58:此回复被锁定", body)
    }

    @Test
    fun `正文 带码但文案空 错误码兜底`() {
        val body = invisibleReasonBody(InvisibleReason(58, ""), "这楼可能已不可见")
        assertEquals("服务端错误码 58", body)
    }

    @Test
    fun `正文 无码有文案 原样返回`() {
        val body = invisibleReasonBody(InvisibleReason(null, "权限不够"), "这楼可能已不可见")
        assertEquals("权限不够", body)
    }

    @Test
    fun `正文 整体为空 回退兜底`() {
        val body = invisibleReasonBody(InvisibleReason(null, ""), "这楼可能已不可见")
        assertEquals("这楼可能已不可见", body)
    }

    @Test
    fun `定位失败 有服务端原因展示报错`() {
        assertEquals(
            "服务端：58:此回复被锁定",
            floorLocationFailureText(InvisibleReason(58, "此回复被锁定")),
        )
    }

    @Test
    fun `定位失败 问不出原因回退通用提示`() {
        assertEquals("找不到对应楼层", floorLocationFailureText(null))
        assertEquals("找不到对应楼层", floorLocationFailureText(InvisibleReason(null, "")))
    }

    @Test
    fun `提示语 锁定与非作者`() {
        assertEquals(
            "该楼已被锁定，需版主解锁后才能查看",
            invisibleReasonHint(InvisibleReason(58, "此回复被锁定")),
        )
        assertEquals(
            "只有作者或版主可以操作该楼",
            invisibleReasonHint(InvisibleReason(23, "只有作者或版主可以修改内容")),
        )
    }

    @Test
    fun `提示语 权限版面与其余为空`() {
        assertEquals(
            "查看所需权限：版面 123",
            invisibleReasonHint(InvisibleReason(null, "", privilegeFid = 123)),
        )
        assertNull(invisibleReasonHint(InvisibleReason(99, "")))
        assertNull(invisibleReasonHint(null))
    }
}
