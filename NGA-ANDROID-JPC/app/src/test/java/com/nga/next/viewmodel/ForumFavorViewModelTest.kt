package com.nga.next.viewmodel

import com.nga.next.data.FavoriteForumOrderStore
import com.nga.next.data.favorForumKey
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.FavorForum
import com.nga.webapi.model.FavorGroup
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 社区页「收藏版面」tab（15.1）：分组铺平顺序、空收藏、未登录、失败文案。
 * 服务端的 `data` 是「数组的数组」，组内顺序是用户自己排的，只有组间按 index 排序。
 *
 * 14：铺平后再按本地自定义顺序重排；上移 / 下移 / 重置默认即时写回内存 fake 存储，不碰 MMKV。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ForumFavorViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private class FakeOrderStore(var keys: List<String> = emptyList()) : FavoriteForumOrderStore {
        override fun orderedKeys(): List<String> = keys
        override fun replaceAll(keys: List<String>) {
            this.keys = keys
        }
    }

    private fun favor(fid: Long, name: String) = FavorForum(id = fid, fid = fid, name = name)

    private fun vm(
        loader: suspend () -> List<FavorGroup>,
        store: FakeOrderStore = FakeOrderStore(),
        selfUid: Long? = 1000L,
    ) = ForumFavorViewModel(loader, store, selfUidProvider = { selfUid })

    @Test
    fun `按分组 index 排序后铺平`() = runTest(main.dispatcher) {
        val vm = vm(loader = {
            listOf(
                FavorGroup(2, listOf(favor(7, "网事杂谈"), favor(-1, "某合集"))),
                FavorGroup(0, listOf(favor(414, "魔兽世界"))),
            )
        })
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Ready
        assertEquals(listOf(414L, 7L, -1L), state.forums.map { it.fid })
        assertEquals(listOf("魔兽世界", "网事杂谈", "某合集"), state.forums.map { it.name })
    }

    @Test
    fun `一个版面都没收藏时给空列表`() = runTest(main.dispatcher) {
        val vm = vm(loader = { emptyList() })
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Ready
        assertTrue(state.forums.isEmpty())
    }

    @Test
    fun `未登录提示登录`() = runTest(main.dispatcher) {
        val vm = vm(loader = { throw NgaApiException.NotLoggedIn(null) })
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Error
        assertTrue(state.needLogin)
        assertEquals("收藏版面需要登录后查看", state.message)
    }

    @Test
    fun `未登录时直接提示登录 不发请求`() = runTest(main.dispatcher) {
        var calls = 0
        val vm = vm(
            loader = {
                calls += 1
                listOf(FavorGroup(0, listOf(favor(7, "网事杂谈"))))
            },
            selfUid = null,
        )
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Error
        assertTrue(state.needLogin)
        assertEquals("收藏版面需要登录后查看", state.message)
        assertEquals(0, calls)
    }

    @Test
    fun `uid 不大于 0 同样视为未登录且不发请求`() = runTest(main.dispatcher) {
        var calls = 0
        val vm = vm(loader = { calls += 1; emptyList() }, selfUid = 0L)
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Error
        assertTrue(state.needLogin)
        assertEquals(0, calls)

        // 未登录态点「重试」（load）也不能把请求放出去
        vm.load()
        advanceUntilIdle()
        assertEquals(0, calls)
        assertTrue((vm.uiState.value as ForumFavorUiState.Error).needLogin)
    }

    @Test
    fun `普通失败带可读文案`() = runTest(main.dispatcher) {
        val vm = vm(loader = { throw IllegalStateException("网络超时") })
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Error
        assertFalse(state.needLogin)
        assertEquals("网络超时", state.message)
    }

    @Test
    fun `重试会重新拉一次`() = runTest(main.dispatcher) {
        var calls = 0
        val vm = vm(loader = {
            calls += 1
            if (calls == 1) throw IllegalStateException("网络超时") else listOf(FavorGroup(0, listOf(favor(7, "网事杂谈"))))
        })
        advanceUntilIdle()
        assertTrue(vm.uiState.value is ForumFavorUiState.Error)

        vm.load()
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Ready
        assertEquals(1, state.forums.size)
        assertEquals(2, calls)
    }

    // ==================== 14 本地排序 ====================

    @Test
    fun `本地顺序排在铺平结果前面`() = runTest(main.dispatcher) {
        val store = FakeOrderStore(
            listOf(favor(7, "网事杂谈").let(::favorForumKey), favor(414, "魔兽世界").let(::favorForumKey)),
        )
        val vm = vm(
            { listOf(FavorGroup(0, listOf(favor(414, "魔兽世界"), favor(7, "网事杂谈"), favor(-1, "某合集")))) },
            store,
        )
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Ready
        assertEquals(listOf(7L, 414L, -1L), state.forums.map { it.fid })
    }

    @Test
    fun `本地无记录的新收藏补末尾 残留的已删项忽略`() = runTest(main.dispatcher) {
        val store = FakeOrderStore(listOf("999:999", favor(7, "网事杂谈").let(::favorForumKey)))
        val vm = vm(
            { listOf(FavorGroup(0, listOf(favor(414, "魔兽世界"), favor(7, "网事杂谈")))) },
            store,
        )
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Ready
        assertEquals(listOf(7L, 414L), state.forums.map { it.fid })
    }

    @Test
    fun `下移即时写回存储并更新列表`() = runTest(main.dispatcher) {
        val store = FakeOrderStore()
        val vm = vm(
            { listOf(FavorGroup(0, listOf(favor(1, "甲"), favor(2, "乙"), favor(3, "丙")))) },
            store,
        )
        advanceUntilIdle()

        vm.moveDown(favor(1, "甲").let(::favorForumKey))
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Ready
        assertEquals(listOf(2L, 1L, 3L), state.forums.map { it.fid })
        assertEquals(state.forums.map(::favorForumKey), store.keys)
    }

    @Test
    fun `上移即时写回存储并更新列表`() = runTest(main.dispatcher) {
        val store = FakeOrderStore()
        val vm = vm(
            { listOf(FavorGroup(0, listOf(favor(1, "甲"), favor(2, "乙"), favor(3, "丙")))) },
            store,
        )
        advanceUntilIdle()

        vm.moveUp(favor(3, "丙").let(::favorForumKey))
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Ready
        assertEquals(listOf(1L, 3L, 2L), state.forums.map { it.fid })
        assertEquals(state.forums.map(::favorForumKey), store.keys)
    }

    @Test
    fun `上移首项 下移末项 no-op 不写回`() = runTest(main.dispatcher) {
        val store = FakeOrderStore()
        val vm = vm(
            { listOf(FavorGroup(0, listOf(favor(1, "甲"), favor(2, "乙")))) },
            store,
        )
        advanceUntilIdle()

        vm.moveUp(favor(1, "甲").let(::favorForumKey))
        vm.moveDown(favor(2, "乙").let(::favorForumKey))
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Ready
        assertEquals(listOf(1L, 2L), state.forums.map { it.fid })
        assertTrue(store.keys.isEmpty())
    }

    @Test
    fun `重置默认清掉本地记录并回到服务端顺序 不重新发请求`() = runTest(main.dispatcher) {
        var loads = 0
        val store = FakeOrderStore(listOf(favor(2, "乙").let(::favorForumKey), favor(1, "甲").let(::favorForumKey)))
        val vm = vm(
            {
                loads += 1
                listOf(FavorGroup(0, listOf(favor(1, "甲"), favor(2, "乙"))))
            },
            store,
        )
        advanceUntilIdle()
        assertEquals(1, loads)

        vm.resetOrder()
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Ready
        assertEquals(listOf(1L, 2L), state.forums.map { it.fid })
        assertTrue(store.keys.isEmpty())
        assertEquals(1, loads)
    }

    // ==================== 14 拖拽排序 ====================

    @Test
    fun `拖拽按索引移动 即时写回存储并更新列表`() = runTest(main.dispatcher) {
        val store = FakeOrderStore()
        val vm = vm(
            { listOf(FavorGroup(0, listOf(favor(1, "甲"), favor(2, "乙"), favor(3, "丙")))) },
            store,
        )
        advanceUntilIdle()

        vm.moveForum(0, 2)
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Ready
        assertEquals(listOf(2L, 3L, 1L), state.forums.map { it.fid })
        assertEquals(state.forums.map(::favorForumKey), store.keys)
    }

    @Test
    fun `拖拽按 key 移动 即时写回存储并更新列表`() = runTest(main.dispatcher) {
        val store = FakeOrderStore()
        val vm = vm(
            { listOf(FavorGroup(0, listOf(favor(1, "甲"), favor(2, "乙"), favor(3, "丙")))) },
            store,
        )
        advanceUntilIdle()

        vm.moveForum(
            fromKey = favor(1, "甲").let(::favorForumKey),
            toKey = favor(3, "丙").let(::favorForumKey),
        )
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Ready
        assertEquals(listOf(2L, 3L, 1L), state.forums.map { it.fid })
        assertEquals(state.forums.map(::favorForumKey), store.keys)
    }

    @Test
    fun `拖拽越界索引 no-op 不写回存储`() = runTest(main.dispatcher) {
        val store = FakeOrderStore()
        val vm = vm(
            { listOf(FavorGroup(0, listOf(favor(1, "甲"), favor(2, "乙")))) },
            store,
        )
        advanceUntilIdle()

        vm.moveForum(-1, 0)
        vm.moveForum(0, 9)
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Ready
        assertEquals(listOf(1L, 2L), state.forums.map { it.fid })
        assertTrue(store.keys.isEmpty())
    }

    @Test
    fun `拖拽同槽位 no-op 不写回存储`() = runTest(main.dispatcher) {
        val store = FakeOrderStore()
        val vm = vm(
            { listOf(FavorGroup(0, listOf(favor(1, "甲"), favor(2, "乙")))) },
            store,
        )
        advanceUntilIdle()

        vm.moveForum(1, 1)
        advanceUntilIdle()

        assertTrue(store.keys.isEmpty())
    }

    @Test
    fun `拖拽 key 找不到 no-op 不写回存储`() = runTest(main.dispatcher) {
        val store = FakeOrderStore()
        val vm = vm(
            { listOf(FavorGroup(0, listOf(favor(1, "甲"), favor(2, "乙")))) },
            store,
        )
        advanceUntilIdle()

        vm.moveForum(fromKey = "999:999", toKey = favor(2, "乙").let(::favorForumKey))
        vm.moveForum(fromKey = favor(1, "甲").let(::favorForumKey), toKey = "888:888")
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Ready
        assertEquals(listOf(1L, 2L), state.forums.map { it.fid })
        assertTrue(store.keys.isEmpty())
    }

    @Test
    fun `拖拽保存后重新加载 新服务端项补末尾 已删旧项忽略`() = runTest(main.dispatcher) {
        var loads = 0
        val store = FakeOrderStore()
        val vm = vm(
            {
                loads += 1
                listOf(FavorGroup(0, listOf(favor(1, "甲"), favor(2, "乙"), favor(3, "丙"), favor(4, "丁"))))
            },
            store,
        )
        advanceUntilIdle()

        vm.moveForum(0, 2)
        advanceUntilIdle()
        assertEquals(listOf(2L, 3L, 1L, 4L), (vm.uiState.value as ForumFavorUiState.Ready).forums.map { it.fid })

        // 重新走一遍加载：本地已存顺序继续生效，第四项「丁」本地无记录，补在末尾。
        vm.load()
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Ready
        assertEquals(listOf(2L, 3L, 1L, 4L), state.forums.map { it.fid })
        assertEquals(2, loads)
    }
}
