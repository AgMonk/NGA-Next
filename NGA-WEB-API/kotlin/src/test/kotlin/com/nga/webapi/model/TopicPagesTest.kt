package com.nga.webapi.model

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 主题总页数估算契约测试（需求 9）：楼层 = 主楼 1 + 回复数，每页 20 条兜底，至少 1 页。
 * 口径对齐正文页 `totalRows = __ROWS ?: replies + 1`、`rowsPage = __R__ROWS_PAGE ?: 20`。
 */
class TopicPagesTest {

    @Test
    fun `单页主题 回复数为 0 算 1 页`() {
        assertEquals(1, estimateTopicPages(0))
        assertEquals(1, estimateTopicPages(5))
        assertEquals(1, estimateTopicPages(19))
    }

    @Test
    fun `跨页按主楼加回复数向上取整`() {
        // 20 回复 + 主楼 = 21 层 → 2 页（首页只放主楼 + 19 回复的口径由服务端分页决定，这里按楼层/页估算）
        assertEquals(2, estimateTopicPages(20))
        assertEquals(2, estimateTopicPages(39))
        assertEquals(3, estimateTopicPages(40))
        assertEquals(3, estimateTopicPages(59))
    }

    @Test
    fun `负回复数兜底为 1 页`() {
        assertEquals(1, estimateTopicPages(-100))
    }

    @Test
    fun `TopicSummary estimatedPages 走同一口径`() {
        val topic = TopicSummary(tid = 1, replies = 40)
        assertEquals(3, topic.estimatedPages)
    }
}
