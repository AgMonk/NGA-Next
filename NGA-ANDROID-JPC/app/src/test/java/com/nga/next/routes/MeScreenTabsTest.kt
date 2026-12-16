package com.nga.next.routes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 「我的」合并分页（签到与任务）后的 tab 顺序与数量 JVM 用例。
 *
 * 背景：2026-12-16 把原「签到」「任务」两个独立分页合并为「签到与任务」一页；其余分页
 * （关注动态 / 关注列表 / 屏蔽管理 / 道具商店 / 道具背包）顺序保持不变。
 * 这里只验纯枚举列表，不碰 Compose / VM。
 */
class MeScreenTabsTest {

    @Test
    fun `合并后共六个分页 签到与任务排在首位`() {
        assertEquals(6, meTabTitles().size)
        assertEquals("签到与任务", meTabTitles().first())
    }

    @Test
    fun `其余分页顺序保持不变`() {
        assertEquals(
            listOf(
                "签到与任务",
                "关注动态",
                "关注列表",
                "屏蔽管理",
                "道具商店",
                "道具背包",
            ),
            meTabTitles(),
        )
    }

    @Test
    fun `不再保留独立签到与任务分页`() {
        assertFalse(meTabTitles().contains("签到"))
        assertFalse(meTabTitles().contains("任务"))
    }
}
