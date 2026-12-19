package com.nga.next.worker

import java.util.concurrent.ConcurrentHashMap

/**
 * 回复历史任务的「单飞」租约：同一个 taskId 在同一时刻只允许一个 Worker 真正执行。
 *
 * WorkManager 的唯一名字只保证**同一条工作**不重复排队，不保证**同一条任务**不被两条工作同时处理：
 * - 15 分钟周期兜底任务与 15 秒链式任务本是两条独立工作（周期任务不共享链），周期一到会各自
 *   `listTasks()` 抓到同一条 IN_PROCESS 任务、读同一个 currentPage，按同一参数各发一次请求、
 *   各写一条同参数日志；
 * - 新增 / 编辑任务触发的 `triggerNow` 用 REPLACE 取消旧链时，取消是异步的，旧 Worker 可能正卡在
 *   网络请求里，新 Worker 同时起步又会抓到同一条任务。
 *
 * App 只有主进程（Manifest 没有 `android:process`，WorkManager 也跑在主进程），所以进程内一张
 * 租约表就足够把这两类并发挡在业务入口：拿不到租约的一轮直接跳过，交给持有者把页码推进完。
 */
internal object ReplyHistoryTaskLease {

    private val held: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    /** 拿到租约返回 true；已被别的 Worker 持有时返回 false（调用方应跳过本轮）。 */
    fun tryAcquire(taskId: Long): Boolean = held.add(taskId)

    /** 释放租约；重复释放无副作用。 */
    fun release(taskId: Long) {
        held.remove(taskId)
    }

    /** 当前被持有的任务 id 快照（供单测断言，不要用于业务判断）。 */
    internal fun snapshot(): Set<Long> = held.toSet()
}
