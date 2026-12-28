package com.nga.next.routes

import com.nga.webapi.model.TopicSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 需求 9：长按主题行为（`resolveLongPressAction`）的 JVM 用例。
 *
 * - 合集 / 版面入口行、单页主题 → [LongPressAction.None]，不挂长按；
 * - 多页主题：`lastPage`（默认）→ [LongPressAction.LastPage]，`choosePage` → [LongPressAction.ChoosePage]；
 * - 页数上界取主题自身估算总页数（主楼 + 回复 / 每页 20），**不是**列表页数。
 *
 * 不碰 Compose / MMKV：模式字符串显式传入，避免读 SettingsStore。
 */
class TopicLongPressActionTest {

    private val lastMode = "lastPage"
    private val chooseMode = "choosePage"

    @Test
    fun `单页主题 不响应长按`() {
        val row = TopicSummary(tid = 1, fid = -7, subject = "单页", replies = 5)
        assertEquals(LongPressAction.None, resolveLongPressAction(row, lastMode, chooseMode))
    }

    @Test
    fun `多页主题 默认模式直达末页 页数取主题估算`() {
        // 40 回复 + 主楼 = 41 层 → 3 页（estimateTopicPages 口径）
        val row = TopicSummary(tid = 2, fid = -7, subject = "多页", replies = 40)
        val action = resolveLongPressAction(row, lastMode, chooseMode)
        assertTrue(action is LongPressAction.LastPage)
        assertEquals(3, (action as LongPressAction.LastPage).pages)
    }

    @Test
    fun `选页模式 弹选择器 上界同主题估算页数`() {
        val row = TopicSummary(tid = 3, fid = -7, subject = "多页", replies = 20)
        val action = resolveLongPressAction(row, chooseMode, chooseMode)
        assertTrue(action is LongPressAction.ChoosePage)
        assertEquals(2, (action as LongPressAction.ChoosePage).pages)
    }

    @Test
    fun `未知模式回落直达末页`() {
        val row = TopicSummary(tid = 4, fid = -7, subject = "多页", replies = 40)
        val action = resolveLongPressAction(row, "unknown", chooseMode)
        assertTrue(action is LongPressAction.LastPage)
    }

    @Test
    fun `合集入口行 不响应长按`() {
        val row = TopicSummary(
            tid = 47206901,
            fid = 510567,
            subject = "[股市]技术分析",
            type = 1 shl 15,
            replies = 100,
        )
        assertEquals(LongPressAction.None, resolveLongPressAction(row, lastMode, chooseMode))
    }

    @Test
    fun `版面镜像行 不响应长按`() {
        val row = TopicSummary(
            tid = 5,
            fid = -7,
            subject = "网事杂谈",
            type = 1 shl 21,
            replies = 100,
        )
        assertEquals(LongPressAction.None, resolveLongPressAction(row, chooseMode, chooseMode))
    }
}
