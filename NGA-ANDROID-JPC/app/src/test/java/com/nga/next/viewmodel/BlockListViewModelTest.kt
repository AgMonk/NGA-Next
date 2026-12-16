package com.nga.next.viewmodel

import com.nga.next.data.BlockEntry
import com.nga.next.data.BlockMode
import com.nga.next.data.BlockStore
import com.nga.next.data.BlockTargetType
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
 * 屏蔽管理 VM（B2.7 / B3.5）状态机单测：初始化重读、增 / 删 / 清空、重复键忽略、
 * 非法输入回执、写回直通本地存储。不碰 MMKV，用内存 fake [BlockStore]。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BlockListViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private class FakeBlockStore(
        var entries: List<BlockEntry> = emptyList(),
        private var defaultMode: BlockMode = BlockMode.HIDE,
    ) : BlockStore {

        override fun rules(): List<BlockEntry> = entries

        override fun replaceAll(entries: List<BlockEntry>) {
            this.entries = entries
        }

        override fun defaultMode(): BlockMode = defaultMode

        override fun setDefaultMode(mode: BlockMode) {
            defaultMode = mode
        }
    }

    @Test
    fun `初始化从本地存储重读规则`() = runTest(main.dispatcher) {
        val seed = listOf(
            BlockEntry(BlockTargetType.TOPIC, targetId = 11L),
            BlockEntry(BlockTargetType.KEYWORD, targetName = "菠菜"),
        )
        val vm = BlockListViewModel(FakeBlockStore(seed))
        advanceUntilIdle()

        assertEquals(seed, vm.uiState.value.entries)
        assertFalse(vm.uiState.value.empty)
    }

    @Test
    fun `addTopic 合法 tid 加入 标题快照可空`() = runTest(main.dispatcher) {
        val store = FakeBlockStore()
        val vm = BlockListViewModel(store)
        advanceUntilIdle()

        vm.addTopic(12345L, title = " 某主题 ")
        advanceUntilIdle()

        val entry = vm.uiState.value.entries.single()
        assertEquals(BlockTargetType.TOPIC, entry.type)
        assertEquals(12345L, entry.targetId)
        assertEquals("某主题", entry.targetName)
        // 写回直通存储
        assertEquals(vm.uiState.value.entries, store.rules())
    }

    @Test
    fun `addTopic 重复 tid 忽略 不给新增`() = runTest(main.dispatcher) {
        val vm = BlockListViewModel(FakeBlockStore(listOf(BlockEntry(BlockTargetType.TOPIC, targetId = 12345L))))
        advanceUntilIdle()

        vm.addTopic(12345L)
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.entries.size)
        assertNotNull(vm.message.value)
    }

    @Test
    fun `addTopic 非法 tid 不入库 给回执`() = runTest(main.dispatcher) {
        val store = FakeBlockStore()
        val vm = BlockListViewModel(store)
        advanceUntilIdle()

        vm.addTopic(0L)
        vm.addTopic(-9L)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.entries.isEmpty())
        assertNotNull(vm.message.value)
    }

    @Test
    fun `addForum 只给 fid 或只给名称都接受`() = runTest(main.dispatcher) {
        val vm = BlockListViewModel(FakeBlockStore())
        advanceUntilIdle()

        vm.addForum(fid = -7L, stid = null, name = null)
        vm.addForum(fid = null, stid = null, name = " 网事杂谈 ")
        advanceUntilIdle()

        val entries = vm.uiState.value.entries
        assertEquals(2, entries.size)
        assertEquals(-7L, entries[0].targetId)
        assertEquals("网事杂谈", entries[1].targetName)
    }

    @Test
    fun `addForum 合集 stid 作为 targetId`() = runTest(main.dispatcher) {
        val vm = BlockListViewModel(FakeBlockStore())
        advanceUntilIdle()

        vm.addForum(fid = 510567L, stid = 47206901L, name = "[股市]技术分析")
        advanceUntilIdle()

        val entry = vm.uiState.value.entries.single()
        assertEquals(47206901L, entry.targetId)
        assertEquals("[股市]技术分析", entry.targetName)
    }

    @Test
    fun `addForum id 与名称都为空 拒绝`() = runTest(main.dispatcher) {
        val store = FakeBlockStore()
        val vm = BlockListViewModel(store)
        advanceUntilIdle()

        vm.addForum(fid = null, stid = null, name = "   ")
        advanceUntilIdle()

        assertTrue(store.rules().isEmpty())
        assertNotNull(vm.message.value)
    }

    @Test
    fun `addKeyword 合法关键词加入 去空白 重复忽略`() = runTest(main.dispatcher) {
        val store = FakeBlockStore()
        val vm = BlockListViewModel(store)
        advanceUntilIdle()

        vm.addKeyword(" 菠菜 ")
        vm.addKeyword("菠菜")
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.entries.size)
        assertEquals("菠菜", vm.uiState.value.entries.single().targetName)
    }

    @Test
    fun `addKeyword 空白拒绝 给回执`() = runTest(main.dispatcher) {
        val store = FakeBlockStore()
        val vm = BlockListViewModel(store)
        advanceUntilIdle()

        vm.addKeyword("   ")
        advanceUntilIdle()

        assertTrue(store.rules().isEmpty())
        assertNotNull(vm.message.value)
    }

    @Test
    fun `remove 按 key 定位解除 其余保留`() = runTest(main.dispatcher) {
        val seed = listOf(
            BlockEntry(BlockTargetType.TOPIC, targetId = 11L),
            BlockEntry(BlockTargetType.FORUM, targetId = -7L),
        )
        val store = FakeBlockStore(seed)
        val vm = BlockListViewModel(store)
        advanceUntilIdle()

        vm.remove(seed[0])
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.entries.size)
        assertEquals(-7L, vm.uiState.value.entries.single().targetId)
        assertEquals(vm.uiState.value.entries, store.rules())
    }

    @Test
    fun `clearAll 一键清空本地规则`() = runTest(main.dispatcher) {
        val store = FakeBlockStore(
            listOf(
                BlockEntry(BlockTargetType.TOPIC, targetId = 11L),
                BlockEntry(BlockTargetType.KEYWORD, targetName = "菠菜"),
            ),
        )
        val vm = BlockListViewModel(store)
        advanceUntilIdle()

        vm.clearAll()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.empty)
        assertTrue(store.rules().isEmpty())
        assertNotNull(vm.message.value)
    }

    @Test
    fun `默认方式 读取与写回存储`() = runTest(main.dispatcher) {
        val store = FakeBlockStore(defaultMode = BlockMode.COLLAPSE)
        val vm = BlockListViewModel(store)
        advanceUntilIdle()

        assertEquals(BlockMode.COLLAPSE, vm.defaultMode())
        store.setDefaultMode(BlockMode.BANNER)
        assertEquals(BlockMode.BANNER, store.defaultMode())
    }

    @Test
    fun `回执文案消费后置空`() = runTest(main.dispatcher) {
        val vm = BlockListViewModel(FakeBlockStore())
        advanceUntilIdle()

        vm.addTopic(0L)
        advanceUntilIdle()
        assertNotNull(vm.message.value)

        vm.consumeMessage()
        advanceUntilIdle()
        assertNull(vm.message.value)
    }
}
