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
 * 道具商店 VM（B2.8，只读浏览）状态机用例。
 *
 * 钉住口径：未登录不发请求；成功态透出价格 / 库存 / 大类；空列表与错误态分流；
 * 切换大类重拉第 1 页；加载更多追加下一页。本 VM 不提供任何写操作入口。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ItemStoreViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val repo = FakeItemRepository()

    private fun meta(type: Int, subType: Int, name: String, icon: String) = ItemMeta(
        type = type,
        subType = subType,
        name = name,
        description = "说明 $name",
        icon = icon,
        permission = null,
        iconPath = "/static/res/ngabbs/nga_classic/items/$icon",
    )

    @Test
    fun `游客不请求接口 只提示登录`() = runTest(main.dispatcher) {
        val vm = ItemStoreViewModel(repo, selfUid = { null })
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.needLogin)
        assertFalse(state.loading)
        assertTrue(repo.storeCalls.isEmpty())
    }

    @Test
    fun `加载成功 透出价格 库存与大类`() = runTest(main.dispatcher) {
        repo.onStore = { _, _ ->
            ItemListPage(
                items = listOf(
                    StoreItem(
                        id = 79506,
                        type = 5,
                        subType = 10,
                        count = 11,
                        price = 10248,
                        tradeBit = 1,
                        bit = 9406,
                        meta = meta(5, 10, "便当", "5_10.png"),
                    ),
                ),
                currentPage = 1,
                morePage = true,
            )
        }

        val vm = ItemStoreViewModel(repo, selfUid = { 10000004 })
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.loading)
        assertFalse(state.needLogin)
        assertEquals(1, state.items.size)
        val item = state.items[0]
        assertEquals(79506L, item.id)
        assertEquals(11, item.count)
        assertEquals("10.25 N币", item.priceText)
        assertEquals("对贴", itemTypeLabel(item.type))
        assertEquals("便当", item.meta?.name)
        assertTrue(state.morePage)
        assertEquals(1, state.currentPage)
    }

    @Test
    fun `空列表 不进入错误态`() = runTest(main.dispatcher) {
        repo.onStore = { _, _ -> ItemListPage(emptyList(), currentPage = 1, morePage = false) }

        val vm = ItemStoreViewModel(repo, selfUid = { 10000004 })
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.items.isEmpty())
        assertFalse(state.morePage)
        assertFalse(state.loading)
        assertEquals(null, state.error)
    }

    @Test
    fun `接口错误 展示文案并标记失败`() = runTest(main.dispatcher) {
        repo.onStore = { _, _ -> throw NgaApiException.ApiError(null, 2048, "2048:权限不够") }

        val vm = ItemStoreViewModel(repo, selfUid = { 10000004 })
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.loading)
        assertFalse(state.needLogin)
        assertEquals("权限不够", state.error)
    }

    @Test
    fun `切换大类 重拉第一页并带上类型`() = runTest(main.dispatcher) {
        repo.onStore = { _, type -> ItemListPage(emptyList(), currentPage = 1, morePage = false) }

        val vm = ItemStoreViewModel(repo, selfUid = { 10000004 })
        advanceUntilIdle()

        vm.selectType(2)
        advanceUntilIdle()

        assertEquals(listOf(1 to null, 1 to 2), repo.storeCalls)
        assertEquals(2, vm.uiState.value.selectedType)
    }

    @Test
    fun `加载更多 追加下一页条目`() = runTest(main.dispatcher) {
        repo.onStore = { page, _ ->
            ItemListPage(
                items = listOf(
                    StoreItem(
                        id = 8000L + page,
                        type = 1,
                        subType = 1,
                        count = 5,
                        price = 2000,
                        tradeBit = 0,
                        bit = 9,
                        meta = meta(1, 1, "激活码/推荐码", "1_1.gif"),
                    ),
                ),
                currentPage = page,
                morePage = page < 2,
            )
        }

        val vm = ItemStoreViewModel(repo, selfUid = { 10000004 })
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.items.size)

        vm.loadMore()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(2, state.items.size)
        assertEquals(2, state.currentPage)
        assertFalse(state.morePage)
        assertEquals(listOf(1 to null, 2 to null), repo.storeCalls)
    }

    @Test
    fun `不可用锁定道具在背包侧被归类 商店不做状态归类`() = runTest(main.dispatcher) {
        // 商店条目只展示价格 / 库存；锁定 / 使用中状态归类归背包 VM 负责。
        val locked = InventoryItem(
            id = 2760830,
            type = 2,
            subType = 260,
            count = 1,
            bit = 64,
            time = 1,
            meta = meta(2, 260, "一周年", "260.gif"),
        )
        assertEquals(listOf("锁定"), locked.stateFlags)
        assertFalse(locked.available)
    }
}

/** 道具仓库测试替身：记录分页入参，业务返回由 lambda 注入。 */
private class FakeItemRepository(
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
