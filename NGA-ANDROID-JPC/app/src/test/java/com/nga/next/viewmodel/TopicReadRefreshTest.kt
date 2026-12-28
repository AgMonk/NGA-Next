package com.nga.next.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 主题详情页下拉刷新 / 刷新按钮共用的状态口径：
 * - 只有手动刷新入口才会置 [TopicReadUiState.refreshing]（驱动 PullToRefreshBox 指示器动画）；
 * - 翻页 / 切筛选只置 `loading`，不会误触发刷新指示器；
 * - 加载中再次触发刷新原样返回，避免连点重置。
 */
class TopicReadRefreshTest {

    @Test
    fun `默认不是刷新态`() {
        assertFalse(TopicReadUiState().refreshing)
    }

    @Test
    fun `手动刷新 置 loading 与 refreshing 并清错误和定位高亮`() {
        val state = TopicReadUiState(
            tid = 42,
            page = 3,
            pages = mapOf(
                3 to TopicReadPageState(
                    page = 3,
                    loading = false,
                    refreshing = false,
                    error = "网络错误",
                    highlightPid = 123456L,
                ),
            ),
        )

        val next = state.beginManualRefresh()

        assertTrue(next.loading)
        assertTrue(next.refreshing)
        assertNull(next.error)
        assertNull(next.highlightPid)
        // 其它业务字段原样保留（刷新当前页，不重置页码 / 主题）
        assertEquals(42L, next.tid)
        assertEquals(3, next.page)
    }

    @Test
    fun `翻页加载中 不改变刷新态也不触发指示器`() {
        val paging = TopicReadUiState(
            tid = 42,
            page = 1,
            pages = mapOf(1 to TopicReadPageState(page = 1, loading = true, refreshing = false)),
        )

        val next = paging.beginManualRefresh()

        assertSame(paging, next)
        assertFalse(next.refreshing)
    }
}