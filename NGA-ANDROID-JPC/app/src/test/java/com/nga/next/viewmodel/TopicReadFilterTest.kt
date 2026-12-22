package com.nga.next.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 5.6「只看匿名楼层」在**纯状态层**的口径。
 *
 * 不接网络：`TopicReadApi` 是具体类、没法在 JVM 里 fake，所以这里只锁「界面文案与筛选判定」——
 * 真正拼 `pid + opt=512` 由接口层用例覆盖（`TopicReadApiTest`）。
 */
class TopicReadFilterTest {

    @Test
    fun `只看匿名 的标签与提示用视图总数`() {
        // `__ROWS` 是「只看匿名」这个视图的总行数，不是全帖楼层数（§9.47 第 1 条）
        val state = TopicReadUiState(
            tid = 37938704,
            filter = TopicReadFilter.ANON,
            filterAnonPid = 890503131,
            pages = mapOf(1 to TopicReadPageState(page = 1, totalRows = 163)),
        )
        assertEquals("只看匿名", state.filterLabel)
        assertEquals("只看匿名楼层 · 共 163 层", state.filterHint)
        assertTrue(state.isFiltered)
        // 入口锚点翻页不丢
        assertEquals(890503131, state.filterAnonPid)
    }

    @Test
    fun `只看匿名为空是合法终态 总数可以为 0`() {
        val state = TopicReadUiState(
            filter = TopicReadFilter.ANON,
            pages = mapOf(1 to TopicReadPageState(page = 1, totalRows = 0)),
        )
        assertEquals("只看匿名楼层 · 共 0 层", state.filterHint)
    }

    @Test
    fun `全部楼层没有筛选提示`() {
        val state = TopicReadUiState(pages = mapOf(1 to TopicReadPageState(page = 1, totalRows = 4)))
        assertNull(state.filterHint)
        assertEquals("全部", state.filterLabel)
        assertFalse(state.isFiltered)
    }

    @Test
    fun `只看楼主仍然是 authorid 通道 提示不变`() {
        val state = TopicReadUiState(
            tid = 47523310,
            filter = TopicReadFilter.TOPIC_AUTHOR,
            filterAuthorId = 61051965,
            pages = mapOf(1 to TopicReadPageState(page = 1, totalRows = 3)),
        )
        assertEquals("只看楼主", state.filterLabel)
        assertEquals("只看楼主 · 共 3 层", state.filterHint)
        // 走 authorid 的视角不带匿名锚点
        assertEquals(0L, state.filterAnonPid)
    }
}