package com.nga.next.routes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 路由保活 key（SaveableStateHolder 的 key）：同一入口序号必须稳定，不同入口序号必须不同。
 *
 * 回归背景：版面列表的 entryId 由宿主递增分配。若两种「重新进入」分到同一个序号，SaveableStateHolder
 * 会把上一次进入保存的 LazyListState 恢复给新页面——从收藏版面页进入版面时直接停在第一页底部。
 */
class RouteKeyTest {

    @Test
    fun `版面列表不同入口序号生成不同 key`() {
        val first = Screen.TopicList(fid = 7, entryId = 1).routeKey()
        val second = Screen.TopicList(fid = 7, entryId = 2).routeKey()
        assertNotEquals(first, second)
    }

    @Test
    fun `同一入口序号返回重挂 key 不变`() {
        val fromHome = Screen.TopicList(fid = 7, from = Screen.Home, entryId = 3).routeKey()
        val fromNested = Screen.TopicList(
            fid = 7,
            from = Screen.TopicList(fid = 99, stid = 123, entryId = 2),
            entryId = 3,
        ).routeKey()
        assertEquals(fromHome, fromNested)
    }

    @Test
    fun `精华区与普通列表以及不同版面 key 互不串`() {
        val normal = Screen.TopicList(fid = 7, entryId = 1).routeKey()
        val digest = Screen.TopicList(fid = 7, digest = true, entryId = 1).routeKey()
        val otherFid = Screen.TopicList(fid = 8, entryId = 1).routeKey()
        assertNotEquals(normal, digest)
        assertNotEquals(normal, otherFid)
    }

    @Test
    fun `私信提醒每次直达生成不同 key`() {
        val first = Screen.Messages(
            from = Screen.Notices(Screen.Home),
            mid = 1231981L,
            entryId = 1,
        ).routeKey()
        val second = Screen.Messages(
            from = Screen.Notices(Screen.Home),
            mid = 1231981L,
            entryId = 2,
        ).routeKey()
        assertNotEquals(first, second)
    }

    @Test
    fun `私信提醒直达与普通私信列表 key 互不串`() {
        val direct = Screen.Messages(mid = 1231981L, entryId = 1).routeKey()
        val list = Screen.Messages(mid = 0L).routeKey()
        assertNotEquals(direct, list)
        assertEquals(list, Screen.Messages(from = Screen.Me, mid = 0L).routeKey())
    }

    @Test
    fun `私信提醒直达会话的返回上级是提醒页`() {
        val notices = Screen.Notices(from = Screen.Home)
        val direct = Screen.Messages(from = notices, mid = 1231981L, entryId = 1)
        assertEquals(notices, direct.parent())
    }
}