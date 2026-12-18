/*
 * 回复历史任务租约单测：同一 taskId 同一时刻只允许一个 Worker 执行，
 * 这是「同参数同时执行两次」的入口防线（周期兜底与链式任务、REPLACE 与收尾中的上一轮）。
 * 纯 JVM，不触 WorkManager / Room。
 */

package com.nga.next.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class ReplyHistoryTaskLeaseTest {

    @Test
    fun `same task can only be acquired once`() {
        assertTrue(ReplyHistoryTaskLease.tryAcquire(7L))
        try {
            assertFalse(ReplyHistoryTaskLease.tryAcquire(7L))
        } finally {
            ReplyHistoryTaskLease.release(7L)
        }
        assertTrue(ReplyHistoryTaskLease.snapshot().isEmpty())
    }

    @Test
    fun `different tasks are independent`() {
        assertTrue(ReplyHistoryTaskLease.tryAcquire(1L))
        try {
            assertTrue(ReplyHistoryTaskLease.tryAcquire(2L))
            ReplyHistoryTaskLease.release(2L)
        } finally {
            ReplyHistoryTaskLease.release(1L)
        }
        assertTrue(ReplyHistoryTaskLease.snapshot().isEmpty())
    }

    @Test
    fun `release allows the next round to acquire`() {
        assertTrue(ReplyHistoryTaskLease.tryAcquire(9L))
        ReplyHistoryTaskLease.release(9L)
        assertTrue(ReplyHistoryTaskLease.tryAcquire(9L))
        ReplyHistoryTaskLease.release(9L)
    }

    @Test
    fun `release of unknown task is a no-op`() {
        ReplyHistoryTaskLease.release(404L)
        assertTrue(ReplyHistoryTaskLease.snapshot().isEmpty())
        assertTrue(ReplyHistoryTaskLease.tryAcquire(404L))
        ReplyHistoryTaskLease.release(404L)
    }

    @Test
    fun `concurrent acquisitions have exactly one winner`() {
        val threads = 16
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        val winners = AtomicInteger(0)
        repeat(threads) {
            Thread {
                start.await()
                if (ReplyHistoryTaskLease.tryAcquire(42L)) winners.incrementAndGet()
                done.countDown()
            }.start()
        }
        start.countDown()
        done.await()
        try {
            assertEquals(1, winners.get())
        } finally {
            ReplyHistoryTaskLease.release(42L)
        }
    }
}
