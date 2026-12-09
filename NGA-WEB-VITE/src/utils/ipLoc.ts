/**
 * 主题详情页作者 IP 属地查询（设置项 `showIpLoc` 开启时使用）
 *
 * 数据源：`fetchIpLoc(uid)`（`ucp get` 单请求轻量解析，`api/user.ts`）。
 * **限流约束**：`__lib=ucp` 连发过密会触发 503（冷却约 90s）；600ms 间隔仍偏密
 * （用户实测 2026-12-10 出现 503），因此间隔定为 **1s**。详情页一页 20 楼逐楼
 * 并发查询必触发限流，故：
 * - **内存缓存**（模块级 Map，session 内共享，跨主题页复用）；
 * - **串行队列**：请求间隔 1000ms 逐个发出，重复 uid 去重，缓存命中不占队列；
 * - 查询完成/失败均写缓存（失败 null，不再重试同一 uid）。
 */
import { fetchIpLoc } from '@/api/user'

const cache = new Map<string, string | null>()
/** 在途订阅合并：同一 uid 的多个楼层共享同一次请求结果 */
const pending = new Map<string, ((loc: string | null) => void)[]>()
const queue: string[] = []
let running = false
/** 相邻两次 `ucp` 请求的最小间隔：1s（更密会 503） */
const INTERVAL_MS = 1000

function dequeueNext() {
  if (running) return
  const uid = queue.shift()
  if (!uid) return
  running = true
  void (async () => {
    let loc: string | null = null
    try {
      loc = (await fetchIpLoc(uid)) ?? null
    } catch {
      loc = null
    }
    cache.set(uid, loc)
    for (const cb of pending.get(uid) ?? []) cb(loc)
    pending.delete(uid)
    running = false
    // 队列剩余任务按固定间隔继续，避免 ucp 限流
    if (queue.length) {
      setTimeout(() => dequeueNext(), INTERVAL_MS)
    }
  })()
}

/** 查询单个 uid 的 IP 属地（缓存命中同步回调；否则入队串行查询，结果合并回调） */
export function lookupIpLoc(uid: string | number, onResolved: (loc: string | null) => void): void {
  const key = String(uid)
  if (!key || key.startsWith('-')) return // 匿名作者无属地
  if (cache.has(key)) {
    onResolved(cache.get(key) ?? null)
    return
  }
  const subs = pending.get(key)
  if (subs) {
    subs.push(onResolved)
    return
  }
  pending.set(key, [onResolved])
  queue.push(key)
  dequeueNext()
}
