package com.nga.next.ui.post

import com.nga.webapi.api.PostApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 发帖选项启用规则单测（纯函数 [optionRule] / [optionEnabled]）。
 *
 * 场景口径对齐旧 App `PostActivity.kt:233-263`：
 * - 新主题（NEW）：单贴可用、同步动态禁用；
 * - 回复 / 引用（REPLY/QUOTE）：单贴禁用、同步动态可用；
 * - 编辑（MODIFY）：匿名 / 单贴 / 同步动态均禁用。
 */
class PostOptionsTest {

    @Test
    fun `新主题：匿名与单贴可用 同步动态禁用`() {
        val isNewTopic = true
        val isEditing = false
        assertTrue(optionRule(PostOptionKey.Hidden, isNewTopic, isEditing).enabled)
        assertTrue(optionRule(PostOptionKey.Anonymous, isNewTopic, isEditing).enabled)
        assertTrue(optionRule(PostOptionKey.ReplyOnce, isNewTopic, isEditing).enabled)
        assertFalse(optionRule(PostOptionKey.FollowPush, isNewTopic, isEditing).enabled)
    }

    @Test
    fun `回复：单贴禁用 同步动态可用 匿名可用`() {
        val isNewTopic = false
        val isEditing = false
        assertFalse(optionRule(PostOptionKey.ReplyOnce, isNewTopic, isEditing).enabled)
        assertTrue(optionRule(PostOptionKey.FollowPush, isNewTopic, isEditing).enabled)
        assertTrue(optionRule(PostOptionKey.Anonymous, isNewTopic, isEditing).enabled)
    }

    @Test
    fun `编辑：匿名禁用 单贴禁用 同步动态禁用`() {
        val isNewTopic = false
        val isEditing = true
        assertFalse(optionRule(PostOptionKey.Anonymous, isNewTopic, isEditing).enabled)
        assertFalse(optionRule(PostOptionKey.ReplyOnce, isNewTopic, isEditing).enabled)
        assertFalse(optionRule(PostOptionKey.FollowPush, isNewTopic, isEditing).enabled)
        assertTrue(optionRule(PostOptionKey.Hidden, isNewTopic, isEditing).enabled)
    }

    @Test
    fun `被禁用的开关带原因文案`() {
        assertNotNull(optionRule(PostOptionKey.Anonymous, isNewTopic = false, isEditing = true).disabledReason)
        assertNotNull(optionRule(PostOptionKey.ReplyOnce, isNewTopic = false, isEditing = false).disabledReason)
        assertNotNull(optionRule(PostOptionKey.FollowPush, isNewTopic = true, isEditing = false).disabledReason)
    }

    @Test
    fun `optionEnabled 把编辑态被禁用的勾选归 false`() {
        val out = optionEnabled(
            PostOptions(anonymous = true, replyOnce = true, followPush = true),
            isNewTopic = false,
            isEditing = true,
        )
        assertFalse(out.anonymous)
        assertFalse(out.replyOnce)
        assertFalse(out.followPush)
    }

    @Test
    fun `新主题保留合法勾选 同步动态被归 false`() {
        val out = optionEnabled(
            PostOptions(hidden = true, anonymous = true, replyOnce = true, followPush = true),
            isNewTopic = true,
            isEditing = false,
        )
        assertTrue(out.hidden)
        assertTrue(out.anonymous)
        assertTrue(out.replyOnce)
        assertFalse(out.followPush)
    }

    @Test
    fun `hiddenParamOf 按初始隐藏态折算三态`() {
        // 原本未隐藏：不勾选 → 不改变；勾选 → 隐藏(1)
        assertEquals(PostApi.PostHidden.NOT_CHANGE, hiddenParamOf(initiallyHidden = false, checked = false))
        assertEquals(PostApi.PostHidden.HIDDEN, hiddenParamOf(initiallyHidden = false, checked = true))
        // 原本隐藏：保持勾选 → 不改变；取消勾选 → 取消隐藏(2)
        assertEquals(PostApi.PostHidden.NOT_CHANGE, hiddenParamOf(initiallyHidden = true, checked = true))
        assertEquals(PostApi.PostHidden.CANCEL, hiddenParamOf(initiallyHidden = true, checked = false))
    }
}
