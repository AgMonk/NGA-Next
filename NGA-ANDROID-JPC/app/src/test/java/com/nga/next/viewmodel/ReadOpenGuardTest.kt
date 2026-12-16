package com.nga.next.viewmodel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 正文页重复进入守卫（[shouldSkipReadOpen]）：同一路由实例内从二级页返回时，open() 保持
 * 当前页/楼层与已加载列表，不按路由保留的初始参数重新定位；初始/历史恢复参数只在首次进入生效一次。
 */
class ReadOpenGuardTest {

    @Test
    fun `未进入过 即使同 tid 也不跳过`() {
        assertFalse(
            shouldSkipReadOpen(entered = false, currentTid = 1, tid = 1, postsNonEmpty = true),
        )
    }

    @Test
    fun `已进入 同 tid 有内容 跳过`() {
        assertTrue(
            shouldSkipReadOpen(entered = true, currentTid = 1, tid = 1, postsNonEmpty = true),
        )
    }

    @Test
    fun `tid 不同 不跳过`() {
        assertFalse(
            shouldSkipReadOpen(entered = true, currentTid = 1, tid = 2, postsNonEmpty = true),
        )
    }

    @Test
    fun `列表为空 不跳过`() {
        assertFalse(
            shouldSkipReadOpen(entered = true, currentTid = 1, tid = 1, postsNonEmpty = false),
        )
    }

    @Test
    fun `已进入过同 tid 有内容 即使带恢复参数也跳过`() {
        // 初始/历史恢复参数只在首次进入生效；同实例返回重挂不再被它覆盖当前页。
        assertTrue(
            shouldSkipReadOpen(entered = true, currentTid = 1, tid = 1, postsNonEmpty = true),
        )
    }

    @Test
    fun `同一次进入（入口序号相同）从二级页返回 跳过`() {
        assertTrue(
            shouldSkipReadOpen(
                entered = true, currentTid = 1, tid = 1, postsNonEmpty = true,
                lastEntryId = 7L, entryId = 7L,
            ),
        )
    }

    @Test
    fun `重新从列表点进同一主题（入口序号不同） 不跳过 按设置重新定位`() {
        assertFalse(
            shouldSkipReadOpen(
                entered = true, currentTid = 1, tid = 1, postsNonEmpty = true,
                lastEntryId = 7L, entryId = 8L,
            ),
        )
    }

    // ---- 5.3 末页（page=e）发不发请求 ----

    @Test
    fun `末页 正常视角 不在末页 要发`() {
        assertTrue(shouldGotoLast(loading = false, tid = 7, isFiltered = false, page = 2, totalPages = 5))
    }

    @Test
    fun `末页 正常视角 已在末页 不发`() {
        assertFalse(shouldGotoLast(loading = false, tid = 7, isFiltered = false, page = 5, totalPages = 5))
    }

    @Test
    fun `末页 筛选视角 即使本地已到末页 也要发 e 校正`() {
        assertTrue(shouldGotoLast(loading = false, tid = 7, isFiltered = true, page = 5, totalPages = 5))
    }

    @Test
    fun `末页 加载中或未进主题 不发`() {
        assertFalse(shouldGotoLast(loading = true, tid = 7, isFiltered = false, page = 1, totalPages = 5))
        assertFalse(shouldGotoLast(loading = false, tid = 0, isFiltered = false, page = 1, totalPages = 5))
    }
}
