package com.nga.next.viewmodel

import com.nga.webapi.model.TopicPost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 需求 5：to=1 / 同帖 locatePid 目标楼层高亮的置位与清理纯逻辑。
 *
 * VM 依赖 API / 缓存仓不便在 JVM 构造，置位与保留判定抽成纯函数在此覆盖。
 */
class TopicReadHighlightTest {

    // ---- locatedHighlightPid：定位请求是否置位高亮 ----

    @Test
    fun `正 pid 置位高亮`() {
        assertEquals(890696567L, locatedHighlightPid(890696567L))
    }

    @Test
    fun `null 或非正 pid 不置位`() {
        assertNull(locatedHighlightPid(null))
        assertNull(locatedHighlightPid(0L))
        assertNull(locatedHighlightPid(-1L))
    }

    // ---- retainedHighlightPid：回包后是否保留高亮 ----

    @Test
    fun `当前页含目标楼时保留高亮`() {
        val posts = listOf(TopicPost(pid = 111L), TopicPost(pid = 222L), TopicPost(pid = 333L))
        assertEquals(222L, retainedHighlightPid(222L, posts))
    }

    @Test
    fun `当前页不含目标楼时清掉`() {
        val posts = listOf(TopicPost(pid = 111L), TopicPost(pid = 333L))
        assertNull(retainedHighlightPid(222L, posts))
    }

    @Test
    fun `没有高亮时保持 null`() {
        assertNull(retainedHighlightPid(null, listOf(TopicPost(pid = 111L))))
        assertNull(retainedHighlightPid(null, emptyList()))
    }

    @Test
    fun `空楼层列表清掉已有高亮`() {
        assertNull(retainedHighlightPid(222L, emptyList()))
    }
}
