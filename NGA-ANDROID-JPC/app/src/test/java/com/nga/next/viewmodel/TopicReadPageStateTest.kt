package com.nga.next.viewmodel

import com.nga.webapi.model.TopicPost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 主题正文分页状态：当前页派生视图、页缓存窗口与单页刷新隔离。 */
class TopicReadPageStateTest {

    @Test
    fun `当前页字段从 page 对应快照派生`() {
        val p1 = TopicReadPageState(page = 1, posts = listOf(TopicPost(pid = 11, content = "一页")))
        val p2 = TopicReadPageState(page = 2, posts = listOf(TopicPost(pid = 22, content = "二页")))
        val state = TopicReadUiState(
            tid = 100,
            page = 2,
            totalPages = 2,
            pages = mapOf(1 to p1, 2 to p2),
        )

        assertEquals(listOf(22L), state.posts.map { it.pid })
        assertEquals(listOf(11L), state.pageOf(1).posts.map { it.pid })
        // 尚未加载的预组合邻居页给加载中占位，避免先闪空态
        assertTrue(state.pageOf(3).loading)
    }

    @Test
    fun `切换当前页并写入新页后只保留最近五页`() {
        var state = TopicReadUiState(tid = 1, page = 1, totalPages = 10)
        (1..10).forEach { page ->
            state = state.withPageState(
                TopicReadPageState(page = page, posts = listOf(TopicPost(pid = page.toLong()))),
            )
        }
        // 当前页仍是 1：保留 1 及距离最近的四页（2~5），更远的页淘汰
        assertEquals(setOf(1, 2, 3, 4, 5), state.pages.keys)
        assertFalse(state.pages.containsKey(10))

        val selected = state.withPageState(
            TopicReadPageState(page = 10, posts = listOf(TopicPost(pid = 100))),
            select = true,
        )
        assertEquals(10, selected.page)
        assertEquals(listOf(100L), selected.posts.map { it.pid })
        assertTrue(selected.pages.containsKey(10))

        // 继续补入尾页附近页面后，缓存窗口收敛到 6~10
        var nearTail = selected
        (6..9).forEach { page ->
            nearTail = nearTail.withPageState(TopicReadPageState(page = page, posts = listOf(TopicPost(pid = page.toLong()))))
        }
        assertEquals(setOf(6, 7, 8, 9, 10), nearTail.pages.keys)
    }

    @Test
    fun `select 时 totalPages 至少覆盖新页 避免尾页校正越界`() {
        val state = TopicReadUiState(tid = 1, page = 1, totalPages = 3)
        val next = state.withPageState(
            TopicReadPageState(page = 8, loaded = true),
            select = true,
            totalPages = 3,
        )
        assertEquals(8, next.page)
        assertEquals(8, next.totalPages)
    }

    @Test
    fun `手动刷新只改当前页状态 不影响预加载的相邻页`() {
        val neighbor = TopicReadPageState(page = 2, loading = true)
        val state = TopicReadUiState(
            tid = 1,
            page = 1,
            totalPages = 2,
            pages = mapOf(
                1 to TopicReadPageState(page = 1, loaded = true, error = "旧错误", highlightPid = 9L),
                2 to neighbor,
            ),
        )

        val next = state.beginManualRefresh()

        assertTrue(next.loading)
        assertTrue(next.refreshing)
        assertNull(next.error)
        assertNull(next.highlightPid)
        assertEquals(neighbor, next.pages[2])
        assertFalse(next.pages.getValue(2).refreshing)
    }
}