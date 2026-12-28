package com.nga.next.viewmodel

import com.nga.next.data.ExtraBlockConfig
import com.nga.next.data.ExtraBlockKeyword
import com.nga.next.data.ExtraBlockStore
import com.nga.next.data.ExtraBlockUser
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 额外屏蔽 VM（A04）状态机单测：初始化重读、增 / 删 / 清空、重复忽略、导入合并计数、
 * 非法输入回执、写回直通本地存储。不碰 MMKV，用内存 fake [ExtraBlockStore]。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ExtraBlockViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private class FakeExtraBlockStore(
        var config: ExtraBlockConfig = ExtraBlockConfig(),
    ) : ExtraBlockStore {

        override fun config(): ExtraBlockConfig = config

        override fun replaceAll(config: ExtraBlockConfig) {
            this.config = config
        }
    }

    @Test
    fun `初始化从本地存储重读配置`() = runTest(main.dispatcher) {
        val seed = ExtraBlockConfig(
            users = listOf(ExtraBlockUser(uid = 11L, name = "甲")),
            keywords = listOf(ExtraBlockKeyword("菠菜")),
        )
        val vm = ExtraBlockViewModel(FakeExtraBlockStore(seed))
        advanceUntilIdle()

        assertEquals(seed.users, vm.uiState.value.users)
        assertEquals(seed.keywords, vm.uiState.value.keywords)
    }

    @Test
    fun `addUser 合法 uid加入 重复忽略 非法 uid 拒绝`() = runTest(main.dispatcher) {
        val store = FakeExtraBlockStore()
        val vm = ExtraBlockViewModel(store)
        advanceUntilIdle()

        vm.addUser(12345L, name = " 某人 ", remark = "备注")
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.users.size)
        assertEquals("某人", vm.uiState.value.users.single().name)
        assertEquals("备注", vm.uiState.value.users.single().remark)

        vm.addUser(12345L, name = "重复")
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.users.size)
        assertNotNull(vm.message.value)

        vm.addUser(0L)
        vm.addUser(-9L)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.users.size)
    }

    @Test
    fun `addKeyword 合法加入 归一化重复忽略 空白拒绝`() = runTest(main.dispatcher) {
        val store = FakeExtraBlockStore()
        val vm = ExtraBlockViewModel(store)
        advanceUntilIdle()

        vm.addKeyword(" 菠菜 ")
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.keywords.size)

        // 归一化后重复（全角空格 / 大小写）忽略
        vm.addKeyword("菠　菜")
        vm.addKeyword("菠菜")
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.keywords.size)
        assertNotNull(vm.message.value)

        vm.addKeyword("   ")
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.keywords.size)
    }

    @Test
    fun `removeUser 与 removeKeyword 按标识解除 其余保留`() = runTest(main.dispatcher) {
        val store = FakeExtraBlockStore(
            ExtraBlockConfig(
                users = listOf(ExtraBlockUser(uid = 1L, name = "甲"), ExtraBlockUser(uid = 2L, name = "乙")),
                keywords = listOf(ExtraBlockKeyword("菠菜")),
            ),
        )
        val vm = ExtraBlockViewModel(store)
        advanceUntilIdle()

        vm.removeUser(1L)
        vm.removeKeyword("菠菜")
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.users.size)
        assertEquals(2L, vm.uiState.value.users.single().uid)
        assertTrue(vm.uiState.value.keywords.isEmpty())
        assertEquals(vm.uiState.value.users, store.config().users)
        assertEquals(vm.uiState.value.keywords, store.config().keywords)
    }

    @Test
    fun `importFromText 解码合并 回执新增条数`() = runTest(main.dispatcher) {
        val store = FakeExtraBlockStore(
            ExtraBlockConfig(users = listOf(ExtraBlockUser(uid = 1L, name = "甲"))),
        )
        val vm = ExtraBlockViewModel(store)
        advanceUntilIdle()

        val raw = """
            {
              "keywords_list": ["菠菜", "剧透"],
              "ban_list": [{"uid": 1, "name": "重复", "desc": "x"}, {"uid": 2, "name": "乙", "desc": "y"}]
            }
        """.trimIndent()
        vm.importFromText(raw)
        advanceUntilIdle()

        assertEquals(2, vm.uiState.value.users.size)
        assertEquals(2, vm.uiState.value.keywords.size)
        assertNotNull(vm.message.value)
        assertTrue(vm.message.value!!.contains("1 个屏蔽用户"))
        assertTrue(vm.message.value!!.contains("2 个屏蔽词"))
    }

    @Test
    fun `importFromText 坏输入写 error 不落地`() = runTest(main.dispatcher) {
        val store = FakeExtraBlockStore(
            ExtraBlockConfig(users = listOf(ExtraBlockUser(uid = 1L, name = "甲"))),
        )
        val vm = ExtraBlockViewModel(store)
        advanceUntilIdle()

        vm.importFromText("not a config")
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.error)
        assertEquals(1, vm.uiState.value.users.size)
        assertEquals(1, store.config().users.size)

        vm.consumeError()
        advanceUntilIdle()
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `clearAll 一键清空本地配置`() = runTest(main.dispatcher) {
        val store = FakeExtraBlockStore(
            ExtraBlockConfig(
                users = listOf(ExtraBlockUser(uid = 1L, name = "甲")),
                keywords = listOf(ExtraBlockKeyword("菠菜")),
            ),
        )
        val vm = ExtraBlockViewModel(store)
        advanceUntilIdle()

        vm.clearAll()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.empty)
        assertTrue(store.config().users.isEmpty())
        assertTrue(store.config().keywords.isEmpty())
        assertNotNull(vm.message.value)
    }

    @Test
    fun `回执文案消费后置空`() = runTest(main.dispatcher) {
        val vm = ExtraBlockViewModel(FakeExtraBlockStore())
        advanceUntilIdle()

        vm.addUser(0L)
        advanceUntilIdle()
        assertNotNull(vm.message.value)

        vm.consumeMessage()
        advanceUntilIdle()
        assertNull(vm.message.value)
    }
}
