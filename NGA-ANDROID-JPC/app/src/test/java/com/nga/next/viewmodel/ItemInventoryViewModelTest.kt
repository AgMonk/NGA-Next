package com.nga.next.viewmodel

import com.nga.next.data.ItemRepository
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.InventoryItem
import com.nga.webapi.model.ItemListPage
import com.nga.webapi.model.ItemMeta
import com.nga.webapi.model.StoreItem
import com.nga.webapi.model.itemTypeLabel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 道具背包 VM（B2.9，只读浏览）状态机用例。
 *
 * 钉住口径：未登录不发请求；条目按状态位拆「可用 / 不可用」两段；数量透出；
 * 空列表与错误态分流；加载更多追加下一页。本 VM 不提供使用 / 赠送等写操作入口。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ItemInventoryViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val repo = FakeInventoryItemRepository()

    private fun meta(type: Int, subType: Int, name: String, icon: String) = ItemMeta(
        type = type,
        subType = subType,
        name = name,
        description = "说明 $name",
        icon = icon,
        permission = null,
        iconPath = "/static/res/ngabbs/medal/$icon",
    )

    @Test
    fun `游客不请求接口 只提示登录`() = runTest(main.dispatcher) {
        val vm = ItemInventoryViewModel(repo, selfUid = { null })
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.needLogin)
        assertFalse(state.loading)
        assertTrue(repo.inventoryCalls.isEmpty())
    }

    @Test
    fun `成功 按可用与不可用分组并透出数量`() = runTest(main.dispatcher) {
        repo.onInventory = {
            ItemListPage(
                items = listOf(
                    InventoryItem(
                        id = 2501724,
                        type = 3,
                        subType = 2,
                        count = 3,
                        // 位掩码 12423 = USE_ON_USER|STACK|STORE|CONSUME(128)|USE_ON_OTHER(4096)|8192，
                        // 不含 LOCK/IN_USE/IN_SELL/IN_CODE 任何状态位 → 属「可用」段
                        // （原写 13447 多带了 IN_SELL(1024)，与断言「可用且无状态标记」自相矛盾，属样本笔误）
                        bit = 12423,
                        time = 1,
                        meta = meta(3, 2, "驱散/禁制", "3_2.png"),
                    ),
                    InventoryItem(
                        id = 2760830,
                        type = 2,
                        subType = 260,
                        count = 1,
                        bit = 64,
                        time = 1,
                        meta = meta(2, 260, "一周年", "260.gif"),
                    ),
                ),
                currentPage = 1,
                morePage = false,
            )
        }

        val vm = ItemInventoryViewModel(repo, selfUid = { 10000004 })
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.loading)
        assertFalse(state.needLogin)
        assertEquals(2, state.items.size)

        assertEquals(1, state.available.size)
        val usable = state.available[0]
        assertEquals(2501724L, usable.id)
        assertEquals(3, usable.count)
        assertEquals("对人", itemTypeLabel(usable.type))
        assertTrue(usable.stateFlags.isEmpty())

        assertEquals(1, state.unavailable.size)
        val locked = state.unavailable[0]
        assertEquals(2760830L, locked.id)
        assertEquals(listOf("锁定"), locked.stateFlags)
        assertFalse(locked.available)
    }

    @Test
    fun `空背包 不进入错误态`() = runTest(main.dispatcher) {
        repo.onInventory = { ItemListPage(emptyList(), currentPage = 1, morePage = false) }

        val vm = ItemInventoryViewModel(repo, selfUid = { 10000004 })
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.items.isEmpty())
        assertTrue(state.available.isEmpty())
        assertTrue(state.unavailable.isEmpty())
        assertFalse(state.loading)
        assertEquals(null, state.error)
    }

    @Test
    fun `未登录异常 标记需要登录`() = runTest(main.dispatcher) {
        repo.onInventory = { throw NgaApiException.NotLoggedIn("未登录") }

        val vm = ItemInventoryViewModel(repo, selfUid = { 10000004 })
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.loading)
        assertTrue(state.needLogin)
        assertEquals("未登录", state.error)
    }

    @Test
    fun `接口错误 展示文案并标记失败`() = runTest(main.dispatcher) {
        repo.onInventory = { throw NgaApiException.ApiError(null, 2048, "2048:权限不够") }

        val vm = ItemInventoryViewModel(repo, selfUid = { 10000004 })
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.loading)
        assertFalse(state.needLogin)
        assertEquals("权限不够", state.error)
    }

    @Test
    fun `加载更多 追加下一页条目`() = runTest(main.dispatcher) {
        repo.onInventory = { page ->
            ItemListPage(
                items = listOf(
                    InventoryItem(
                        id = 9000L + page,
                        type = 3,
                        subType = 1,
                        count = 2,
                        bit = 13447,
                        time = 1,
                        meta = meta(3, 1, "变羊术", "3_1.png"),
                    ),
                ),
                currentPage = page,
                morePage = page < 2,
            )
        }

        val vm = ItemInventoryViewModel(repo, selfUid = { 10000004 })
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.items.size)

        vm.loadMore()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(2, state.items.size)
        assertEquals(2, state.currentPage)
        assertFalse(state.morePage)
        assertEquals(listOf(1, 2), repo.inventoryCalls)
    }
}

/** 道具仓库测试替身：记录分页入参，业务返回由 lambda 注入。 */
private class FakeInventoryItemRepository(
    var onStore: suspend (Int, Int?) -> ItemListPage<StoreItem> = { _, _ ->
        ItemListPage(emptyList(), currentPage = 1, morePage = false)
    },
    var onInventory: suspend (Int) -> ItemListPage<InventoryItem> = {
        ItemListPage(emptyList(), currentPage = 1, morePage = false)
    },
) : ItemRepository {

    val storeCalls = mutableListOf<Pair<Int, Int?>>()
    val inventoryCalls = mutableListOf<Int>()

    override suspend fun store(page: Int, type: Int?): ItemListPage<StoreItem> {
        storeCalls += page to type
        return onStore(page, type)
    }

    override suspend fun inventory(page: Int): ItemListPage<InventoryItem> {
        inventoryCalls += page
        return onInventory(page)
    }
}
