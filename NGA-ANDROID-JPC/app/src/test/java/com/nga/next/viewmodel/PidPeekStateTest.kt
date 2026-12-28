package com.nga.next.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `[pid]` 链式速览纯逻辑：插入到当前块上方 / 同 pid 去重 / 局部更新。 */
class PidPeekStateTest {

    private fun block(key: Long, pid: Long) = ReplyPeekBlock(key = key, pid = pid)

    @Test
    fun `初始插入到空列表顶部`() {
        val result = insertPidPeekBlock(emptyList(), aboveKey = null, pid = 100, newKey = 1)
        assertTrue(result.inserted)
        assertEquals(1L, result.targetKey)
        assertEquals(listOf(100L), result.blocks.map { it.pid })
        assertTrue(result.blocks.single().loading)
    }

    @Test
    fun `expandAbove 把新块插到当前块上方`() {
        val blocks = listOf(block(1, 100))
        val result = insertPidPeekBlock(blocks, aboveKey = 1, pid = 200, newKey = 2)
        assertTrue(result.inserted)
        assertEquals(listOf(200L, 100L), result.blocks.map { it.pid })
        assertEquals(2L, result.targetKey)
    }

    @Test
    fun `连续向上展开形成新块在上的链式顺序`() {
        var blocks = insertPidPeekBlock(emptyList(), null, 100, 1).blocks
        blocks = insertPidPeekBlock(blocks, 1, 200, 2).blocks
        blocks = insertPidPeekBlock(blocks, 2, 300, 3).blocks
        assertEquals(listOf(300L, 200L, 100L), blocks.map { it.pid })
    }

    @Test
    fun `同 pid 去重不插入并返回已存在块 key`() {
        val blocks = listOf(block(1, 100), block(2, 200))
        val result = insertPidPeekBlock(blocks, aboveKey = 2, pid = 100, newKey = 3)
        assertFalse(result.inserted)
        assertEquals(1L, result.targetKey)
        assertEquals(blocks, result.blocks)
    }

    @Test
    fun `aboveKey 找不到时插到顶部`() {
        val blocks = listOf(block(1, 100))
        val result = insertPidPeekBlock(blocks, aboveKey = 99, pid = 200, newKey = 2)
        assertTrue(result.inserted)
        assertEquals(listOf(200L, 100L), result.blocks.map { it.pid })
    }

    @Test
    fun `无效 pid 或 key 不修改列表`() {
        val blocks = listOf(block(1, 100))
        val result = insertPidPeekBlock(blocks, aboveKey = 1, pid = 0, newKey = 2)
        assertFalse(result.inserted)
        assertEquals(blocks, result.blocks)
        val badKey = insertPidPeekBlock(blocks, aboveKey = 1, pid = 200, newKey = 0)
        assertFalse(badKey.inserted)
        assertEquals(blocks, badKey.blocks)
    }

    @Test
    fun `updatePidPeekBlock 只更新目标 key`() {
        val blocks = listOf(block(1, 100), block(2, 200))
        val updated = updatePidPeekBlock(blocks, key = 2) { it.copy(loading = false, error = "失败") }
        assertEquals(blocks[0], updated[0])
        assertFalse(updated[1].loading)
        assertEquals("失败", updated[1].error)
    }
}