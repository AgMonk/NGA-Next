package com.nga.next.viewmodel

import com.nga.next.data.ItemRepository
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.InventoryItem
import com.nga.webapi.model.ItemListPage
import com.nga.webapi.model.ItemMeta
import com.nga.webapi.model.StoreItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 背包 VM 13.4 写操作（堆叠 / 拆分 / 出售 / 挂售 / 兑换码 / 解锁库存）用例。
 *
 * 钉住口径：
 * - 参数透传：stack(count=0)、split、sell、storeSell(useRepu)、codeUse(code,arg)、
 *   codeExchange(id,code,multi,count)、unlock(uid) 原样落到仓库；
 * - 成功后重拉背包并透出服务端文案；失败只挂错误文案，不刷新；
 * - 进行中防重复提交；游客写操作标记需要登录且不发请求；
 * - 入参本地校验：拆分数量 ≤ 0、兑换码空、codeExchange id/code 皆空时拦截，不打请求。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ItemInventoryOpsTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val repo = FakeItemOpsRepository()

    private fun meta(name: String) = ItemMeta(
        type = 3,
        subType = 1,
        name = name,
        description = "说明 $name",
        icon = "3_1.png",
        permission = null,
        iconPath = "/static/res/ngabbs/medal/3_1.png",
    )

    private fun item(id: Long, count: Int = 2) = InventoryItem(
        id = id,
        type = 3,
        subType = 1,
        count = count,
        bit = 12423,
        time = 1,
        meta = meta("变羊术#$id"),
    )

    private fun setupInventory(id: Long = 2501724L) {
        repo.onInventory = {
            ItemListPage(items = listOf(item(id)), currentPage = 1, morePage = false)
        }
    }

    @Test
    fun `stack 透传 id 与 count=0 成功后刷新背包`() = runTest(main.dispatcher) {
        setupInventory()
        val vm = ItemInventoryViewModel(repo, selfUid = { 993945 })
        advanceUntilIdle()
        assertEquals(1, repo.inventoryCalls.size)

        vm.stack(2501724L)
        advanceUntilIdle()

        assertEquals(listOf(2501724L to 0), repo.stackCalls)
        // 成功后重拉第 1 页
        assertEquals(2, repo.inventoryCalls.size)
        assertEquals("操作成功", vm.message.value)
        assertFalse(vm.uiState.value.busy)
        assertEquals(null, vm.uiState.value.busyId)
    }

    @Test
    fun `split 透传 id 与数量 数量不合法时拦截不发请求`() = runTest(main.dispatcher) {
        setupInventory()
        val vm = ItemInventoryViewModel(repo, selfUid = { 993945 })
        advanceUntilIdle()

        vm.split(2501724L, 3)
        advanceUntilIdle()
        assertEquals(listOf(2501724L to 3), repo.splitCalls)

        vm.split(2501724L, 0)
        advanceUntilIdle()
        assertEquals(1, repo.splitCalls.size)
        assertEquals("拆分数量至少为 1", vm.message.value)
    }

    @Test
    fun `sell 透传 id 与价格`() = runTest(main.dispatcher) {
        setupInventory()
        val vm = ItemInventoryViewModel(repo, selfUid = { 993945 })
        advanceUntilIdle()

        vm.sell(2501724L, 123)
        advanceUntilIdle()

        assertEquals(listOf(2501724L to 123), repo.sellCalls)
        assertEquals("操作成功", vm.message.value)
    }

    @Test
    fun `storeSell 透传 id 价格与 useRepu`() = runTest(main.dispatcher) {
        setupInventory()
        val vm = ItemInventoryViewModel(repo, selfUid = { 993945 })
        advanceUntilIdle()

        vm.storeSell(2501724L, 456, useRepu = true)
        advanceUntilIdle()

        assertEquals(listOf(Triple(2501724L, 456, true)), repo.storeSellCalls)
        assertEquals("操作成功", vm.message.value)
    }

    @Test
    fun `codeUse 透传 code 与 arg 空兑换码拦截`() = runTest(main.dispatcher) {
        setupInventory()
        val vm = ItemInventoryViewModel(repo, selfUid = { 993945 })
        advanceUntilIdle()

        vm.codeUse("ABC-123", "arg-one")
        advanceUntilIdle()
        assertEquals(listOf("ABC-123" to "arg-one"), repo.codeUseCalls)

        vm.codeUse("   ", null)
        advanceUntilIdle()
        assertEquals(1, repo.codeUseCalls.size)
        assertEquals("请输入兑换码", vm.message.value)
    }

    @Test
    fun `codeExchange 透传 id code multi count 二者皆空拦截`() = runTest(main.dispatcher) {
        setupInventory()
        val vm = ItemInventoryViewModel(repo, selfUid = { 993945 })
        advanceUntilIdle()

        vm.codeExchange(id = "123", code = null, multi = 1, count = 2)
        advanceUntilIdle()
        assertEquals(
            listOf(CodeExchangeCall(id = "123", code = null, multi = 1, count = 2)),
            repo.codeExchangeCalls,
        )

        vm.codeExchange(id = null, code = null, multi = null, count = null)
        advanceUntilIdle()
        assertEquals(1, repo.codeExchangeCalls.size)
        assertEquals("请输入兑换码或道具 ID", vm.message.value)
    }

    @Test
    fun `unlock 透传 uid null 时不传参数`() = runTest(main.dispatcher) {
        setupInventory()
        val vm = ItemInventoryViewModel(repo, selfUid = { 993945 })
        advanceUntilIdle()

        vm.unlock(777L)
        advanceUntilIdle()
        assertEquals(listOf(777L), repo.unlockCalls)

        vm.unlock(null)
        advanceUntilIdle()
        assertEquals(listOf(777L, null), repo.unlockCalls)
    }

    @Test
    fun `写操作失败 挂错误文案 不刷新背包`() = runTest(main.dispatcher) {
        setupInventory()
        repo.writeError = NgaApiException.ApiError(null, 2048, "2048:权限不够")
        val vm = ItemInventoryViewModel(repo, selfUid = { 993945 })
        advanceUntilIdle()
        assertEquals(1, repo.inventoryCalls.size)

        vm.sell(2501724L, 1)
        advanceUntilIdle()

        assertEquals(listOf(2501724L to 1), repo.sellCalls)
        assertEquals("权限不够", vm.message.value)
        // 失败不重拉背包
        assertEquals(1, repo.inventoryCalls.size)
        assertFalse(vm.uiState.value.busy)
    }

    @Test
    fun `busy 期间重复提交被忽略 只发第一次`() = runTest(main.dispatcher) {
        setupInventory()
        val vm = ItemInventoryViewModel(repo, selfUid = { 993945 })
        advanceUntilIdle()

        // 两次连点：第二次在 busy 期间进入，应被防重逻辑拦下
        vm.sell(2501724L, 1)
        vm.sell(2501724L, 2)
        advanceUntilIdle()

        assertEquals(listOf(2501724L to 1), repo.sellCalls)
    }

    @Test
    fun `游客写操作 标记需要登录 不发请求`() = runTest(main.dispatcher) {
        val vm = ItemInventoryViewModel(repo, selfUid = { null })
        advanceUntilIdle()

        vm.stack(2501724L)
        vm.split(2501724L, 1)
        vm.sell(2501724L, 0)
        vm.storeSell(2501724L, 0, false)
        vm.codeUse("X", null)
        vm.codeExchange(id = "1", null, null, null)
        vm.unlock(null)
        advanceUntilIdle()

        assertTrue(repo.stackCalls.isEmpty())
        assertTrue(repo.splitCalls.isEmpty())
        assertTrue(repo.sellCalls.isEmpty())
        assertTrue(repo.storeSellCalls.isEmpty())
        assertTrue(repo.codeUseCalls.isEmpty())
        assertTrue(repo.codeExchangeCalls.isEmpty())
        assertTrue(repo.unlockCalls.isEmpty())
        assertTrue(vm.uiState.value.needLogin)
    }
}

/** codeExchange 调用记录：保留四类可选入参原样。 */
data class CodeExchangeCall(
    val id: String?,
    val code: String?,
    val multi: Int?,
    val count: Int?,
)

/** 道具仓库测试替身：记录写操作入参，业务返回 / 异常由字段注入。 */
private class FakeItemOpsRepository(
    var onStore: suspend (Int, Int?) -> ItemListPage<StoreItem> = { _, _ ->
        ItemListPage(emptyList(), currentPage = 1, morePage = false)
    },
    var onInventory: suspend (Int) -> ItemListPage<InventoryItem> = {
        ItemListPage(emptyList(), currentPage = 1, morePage = false)
    },
) : ItemRepository {

    val storeCalls = mutableListOf<Pair<Int, Int?>>()
    val inventoryCalls = mutableListOf<Int>()

    val stackCalls = mutableListOf<Pair<Long, Int>>()
    val splitCalls = mutableListOf<Pair<Long, Int>>()
    val sellCalls = mutableListOf<Pair<Long, Int>>()
    val storeSellCalls = mutableListOf<Triple<Long, Int, Boolean>>()
    val codeUseCalls = mutableListOf<Pair<String, String?>>()
    val codeExchangeCalls = mutableListOf<CodeExchangeCall>()
    val unlockCalls = mutableListOf<Long?>()

    /** 写操作成功回执文案；[writeError] 非空时抛异常。 */
    var writeResult: String = "操作成功"
    var writeError: Throwable? = null

    override suspend fun store(page: Int, type: Int?): ItemListPage<StoreItem> {
        storeCalls += page to type
        return onStore(page, type)
    }

    override suspend fun inventory(page: Int): ItemListPage<InventoryItem> {
        inventoryCalls += page
        return onInventory(page)
    }

    private fun write(): String {
        writeError?.let { throw it }
        return writeResult
    }

    override suspend fun stack(id: Long, count: Int): String {
        stackCalls += id to count
        return write()
    }

    override suspend fun split(id: Long, count: Int): String {
        splitCalls += id to count
        return write()
    }

    override suspend fun sell(id: Long, price: Int): String {
        sellCalls += id to price
        return write()
    }

    override suspend fun storeSell(id: Long, price: Int, useRepu: Boolean): String {
        storeSellCalls += Triple(id, price, useRepu)
        return write()
    }

    override suspend fun codeUse(code: String, arg: String?): String {
        codeUseCalls += code to arg
        return write()
    }

    override suspend fun codeExchange(
        id: String?,
        code: String?,
        multi: Int?,
        count: Int?,
    ): String {
        codeExchangeCalls += CodeExchangeCall(id, code, multi, count)
        return write()
    }

    override suspend fun unlock(uid: Long?): String {
        unlockCalls += uid
        return write()
    }
}
