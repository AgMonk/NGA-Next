package com.nga.next.viewmodel

import com.nga.next.data.ItemRepository
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.InventoryItem
import com.nga.webapi.model.ItemBit
import com.nga.webapi.model.ItemListPage
import com.nga.webapi.model.ItemType
import com.nga.webapi.model.StoreItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 道具写操作（13.2 购买 / 使用 / 购买并使用）：
 * - ItemUseLogic：actions / arg 拼装与本地校验；
 * - ItemStoreViewModel：buy / buyAndUse 参数透传、刷新、失败与防重复；
 * - ItemInventoryViewModel：use 参数透传与空 arg 拦截。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ItemWriteOpsTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val repo = FakeItemWriteRepository()

    // ------------------------------------------------------------ ItemUseLogic

    @Test
    fun `storeAction 区分购买与购买并使用`() {
        assertEquals(ItemUseLogic.StoreAction.BUY, ItemUseLogic.storeAction(ItemType.ACTIVATION_CODE))
        assertEquals(ItemUseLogic.StoreAction.BUY, ItemUseLogic.storeAction(ItemType.MEDAL))
        assertEquals(ItemUseLogic.StoreAction.BUY_AND_USE, ItemUseLogic.storeAction(ItemType.TO_USER))
        assertEquals(ItemUseLogic.StoreAction.BUY_AND_USE, ItemUseLogic.storeAction(ItemType.TO_REPLY))
        assertEquals("购买", ItemUseLogic.storeActionLabel(ItemType.MEDAL))
        assertEquals("购买并使用", ItemUseLogic.storeActionLabel(ItemType.TO_REPLY))
    }

    @Test
    fun `canUse 仅覆盖 1 2 3 5 四类且识别消耗位`() {
        assertTrue(ItemUseLogic.canUse(1))
        assertTrue(ItemUseLogic.canUse(2))
        assertTrue(ItemUseLogic.canUse(3))
        assertTrue(ItemUseLogic.canUse(5))
        assertFalse(ItemUseLogic.canUse(4))
        assertTrue(ItemUseLogic.willConsume(ItemBit.CONSUME))
        assertFalse(ItemUseLogic.willConsume(1))
    }

    @Test
    fun `resolveArg 对人要求数字 uid`() {
        assertNotNull(ItemUseLogic.resolveArg(ItemType.TO_USER, 10000004L, uidInput = "").error)
        assertNotNull(ItemUseLogic.resolveArg(ItemType.TO_USER, 10000004L, uidInput = "abc").error)
        val ok = ItemUseLogic.resolveArg(ItemType.TO_USER, 10000004L, uidInput = " 10000002 ")
        assertEquals("10000002", ok.arg)
        assertNull(ok.error)
    }

    @Test
    fun `resolveArg 徽章固定对自己`() {
        assertEquals("10000004", ItemUseLogic.resolveArg(ItemType.MEDAL, 10000004L).arg)
        assertNotNull(ItemUseLogic.resolveArg(ItemType.MEDAL, null).error)
    }

    @Test
    fun `resolveArg 对贴拼 tid pid recommend 且 pid 留空为 0`() {
        val ok = ItemUseLogic.resolveArg(
            ItemType.TO_REPLY,
            10000004L,
            tidInput = "47523310",
            pidInput = "890141583",
            recommend = -1,
        )
        assertEquals("47523310\t890141583\t-1", ok.arg)
        val topicOnly = ItemUseLogic.resolveArg(ItemType.TO_REPLY, null, tidInput = "47523310", pidInput = "", recommend = 1)
        assertEquals("47523310\t0\t1", topicOnly.arg)
        assertNotNull(ItemUseLogic.resolveArg(ItemType.TO_REPLY, null, tidInput = "", pidInput = "").error)
        assertNotNull(ItemUseLogic.resolveArg(ItemType.TO_REPLY, null, tidInput = "47523310", pidInput = "x").error)
    }

    @Test
    fun `resolveArg 未知类型返回暂无使用入口`() {
        assertEquals("该道具暂无使用入口", ItemUseLogic.resolveArg(ItemType.UNKNOWN, 1L).error)
    }

    // ------------------------------------------------------------ ItemStoreViewModel

    private fun storeItem(id: Long = 79506L, type: Int = ItemType.TO_REPLY) = StoreItem(
        id = id,
        type = type,
        subType = 10,
        count = 11,
        price = 10248,
        tradeBit = 1,
        bit = 9406,
        meta = null,
    )

    @Test
    fun `buy 透传 id 与数量 成功后刷新商店并回执`() = runTest(main.dispatcher) {
        repo.onStore = { _, _ -> ItemListPage(listOf(storeItem()), currentPage = 1, morePage = false) }
        val vm = ItemStoreViewModel(repo, selfUid = { 10000004L })
        advanceUntilIdle()

        vm.buy(79506L, 3)
        advanceUntilIdle()

        assertEquals(listOf(79506L to 3), repo.buyCalls)
        assertEquals("购买成功", vm.message.value)
        assertEquals(2, repo.storeCalls.size)
        assertFalse(vm.uiState.value.busy)
        assertNull(vm.uiState.value.busyId)
    }

    @Test
    fun `buy 数量不合法拦截不发请求`() = runTest(main.dispatcher) {
        val vm = ItemStoreViewModel(repo, selfUid = { 10000004L })
        advanceUntilIdle()

        vm.buy(79506L, 0)
        advanceUntilIdle()

        assertTrue(repo.buyCalls.isEmpty())
        assertEquals("购买数量至少为 1", vm.message.value)
    }

    @Test
    fun `buyAndUse 透传 id 与 arg 成功后刷新并回执`() = runTest(main.dispatcher) {
        val vm = ItemStoreViewModel(repo, selfUid = { 10000004L })
        advanceUntilIdle()

        vm.buyAndUse(79506L, "47523310\t0\t0")
        advanceUntilIdle()

        assertEquals(listOf(79506L to "47523310\t0\t0"), repo.buyAndUseCalls)
        assertEquals("操作成功", vm.message.value)
        assertEquals(2, repo.storeCalls.size)
        // 空 arg 本地拦截
        vm.buyAndUse(79506L, "  ")
        advanceUntilIdle()
        assertEquals(1, repo.buyAndUseCalls.size)
        assertEquals("请先填写使用目标", vm.message.value)
    }

    @Test
    fun `购买失败透出服务端文案且不刷新商店`() = runTest(main.dispatcher) {
        val vm = ItemStoreViewModel(repo, selfUid = { 10000004L })
        advanceUntilIdle()
        assertEquals(1, repo.storeCalls.size)

        repo.failMessage = "暂停销售 等待补货"
        vm.buy(79506L, 1)
        advanceUntilIdle()

        assertEquals("暂停销售 等待补货", vm.message.value)
        assertEquals(1, repo.storeCalls.size)
        assertFalse(vm.uiState.value.busy)
    }

    @Test
    fun `游客购买不发请求并标记需要登录`() = runTest(main.dispatcher) {
        val vm = ItemStoreViewModel(repo, selfUid = { null })
        advanceUntilIdle()

        vm.buy(79506L, 1)
        advanceUntilIdle()

        assertTrue(repo.buyCalls.isEmpty())
        assertTrue(vm.uiState.value.needLogin)
    }

    // ------------------------------------------------------------ ItemInventoryViewModel

    @Test
    fun `背包 use 透传 id 与 arg 成功后刷新背包并回执`() = runTest(main.dispatcher) {
        repo.onInventory = {
            ItemListPage(
                listOf(
                    InventoryItem(id = 2501724L, type = 3, subType = 1, count = 1, bit = 12423, time = 1, meta = null),
                ),
                currentPage = 1,
                morePage = false,
            )
        }
        val vm = ItemInventoryViewModel(repo, selfUid = { 10000004L })
        advanceUntilIdle()

        vm.use(2501724L, "10000002")
        advanceUntilIdle()

        assertEquals(listOf(2501724L to "10000002"), repo.useCalls)
        assertEquals("操作成功", vm.message.value)
        assertEquals(2, repo.inventoryCalls.size)
        assertFalse(vm.uiState.value.busy)
    }

    @Test
    fun `背包 use 空 arg 拦截不发请求`() = runTest(main.dispatcher) {
        val vm = ItemInventoryViewModel(repo, selfUid = { 10000004L })
        advanceUntilIdle()

        vm.use(2501724L, "")
        advanceUntilIdle()

        assertTrue(repo.useCalls.isEmpty())
        assertEquals("请先填写使用目标", vm.message.value)
    }
}

/** 13.2 写操作测试替身：记录 buy/use/buyAndUse 入参，可按需注入失败文案。 */
private class FakeItemWriteRepository : ItemRepository {
    var onStore: suspend (Int, Int?) -> ItemListPage<StoreItem> = { _, _ ->
        ItemListPage(emptyList(), currentPage = 1, morePage = false)
    }
    var onInventory: suspend (Int) -> ItemListPage<InventoryItem> = {
        ItemListPage(emptyList(), currentPage = 1, morePage = false)
    }
    var failMessage: String? = null

    val storeCalls = mutableListOf<Pair<Int, Int?>>()
    val inventoryCalls = mutableListOf<Int>()
    val buyCalls = mutableListOf<Pair<Long, Int>>()
    val useCalls = mutableListOf<Pair<Long, String>>()
    val buyAndUseCalls = mutableListOf<Pair<Long, String>>()

    private fun result(label: String): String {
        failMessage?.let { throw NgaApiException.ApiError(null, 2048, it) }
        return label
    }

    override suspend fun store(page: Int, type: Int?): ItemListPage<StoreItem> {
        storeCalls += page to type
        return onStore(page, type)
    }

    override suspend fun inventory(page: Int): ItemListPage<InventoryItem> {
        inventoryCalls += page
        return onInventory(page)
    }

    override suspend fun buy(id: Long, count: Int): String {
        buyCalls += id to count
        return result("购买成功")
    }

    override suspend fun use(id: Long, arg: String): String {
        useCalls += id to arg
        return result("操作成功")
    }

    override suspend fun buyAndUse(id: Long, arg: String): String {
        buyAndUseCalls += id to arg
        return result("操作成功")
    }
}