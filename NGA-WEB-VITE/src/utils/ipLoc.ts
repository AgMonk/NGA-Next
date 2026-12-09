/**
 * 主题详情页作者 IP 属地查询（设置项 `showIpLoc` 开启时使用）
 *
 * 数据源：`fetchIpLoc(uid)`（`ucp get` 单请求轻量解析，`api/user.ts`）。
 * **限流约束**：`__lib=ucp` 连发过密会返回 503（冷却约 90s）。实测 600ms 与 1s
 * 间隔都可能打出 503（用户实测 2026-12-10），因此策略是「慢速 + 撞上就退避」：
 * - **内存缓存**（模块级 Map，session 内共享，跨主题页复用）；
 * - **串行队列**：请求间隔 1000ms 逐个发出，重复 uid 去重，缓存命中不占队列；
 * - **503 退避**：命中限流后不写缓存、把该 uid 放回队首，整条队列冷却 **5s** 再续，
 *   单 uid 最多重试 3 次（仍失败才按 null 落缓存，避免无限重试）；
 * - 查询完成/失败均写缓存（失败 null，不再重试同一 uid）。
 */
import { fetchIpLoc } from '@/api/user'
import { NgaRateLimitError } from '@/api/http'

const cache = new Map<string, string | null>()
/** 在途订阅合并：同一 uid 的多个楼层共享同一次请求结果 */
const pending = new Map<string, ((loc: string | null) => void)[]>()
const queue: string[] = []
let running = false
/** 相邻两次 `ucp` 请求的最小间隔 */
const INTERVAL_MS = 1000
/** 命中 503 后的整体冷却时间 */
const COOLDOWN_MS = 5000
/** 单个 uid 因 503 重试的次数上限 */
const MAX_RETRY = 3

/** 各 uid 已因 503 重试的次数 */
const attempts = new Map<string, number>()
/** 冷却结束时间戳（全局：一次 503 让整条队列都慢下来） */
let cooldownUntil = 0
/** 唯一的排队定时器（避免多次调用叠出多个 timer） */
let timer: ReturnType<typeof setTimeout> | undefined

function scheduleNext(delay: number) {
  if (timer) clearTimeout(timer)
  timer = setTimeout(() => {
    timer = undefined
    dequeueNext()
  }, Math.max(0, delay))
}

/** 是否为限流错误（503） */
function isRateLimited(e: unknown): boolean {
  if (e instanceof NgaRateLimitError) return true
  const msg = e instanceof Error ? e.message : String(e ?? '')
  return /503|频率限制|rate limit/i.test(msg)
}

function dequeueNext() {
  if (running) return
  const wait = cooldownUntil - Date.now()
  if (wait > 0) {
    scheduleNext(wait)
    return
  }
  const uid = queue.shift()
  if (!uid) return
  running = true
  void (async () => {
    let loc: string | null = null
    let limited = false
    try {
      loc = (await fetchIpLoc(uid)) ?? null
    } catch (e) {
      limited = isRateLimited(e)
    }

    // 503：本次结果不可信，放回队首等冷却；不写缓存、不回调订阅者
    if (limited) {
      const tries = (attempts.get(uid) ?? 0) + 1
      attempts.set(uid, tries)
      if (tries <= MAX_RETRY) {
        queue.unshift(uid)
        cooldownUntil = Date.now() + COOLDOWN_MS
        running = false
        scheduleNext(COOLDOWN_MS)
        return
      }
      // 重试用尽：按失败落缓存，避免同一 uid 反复撞限流
    }

    cache.set(uid, loc)
    attempts.delete(uid)
    for (const cb of pending.get(uid) ?? []) cb(loc)
    pending.delete(uid)
    running = false
    // 队列剩余任务按固定间隔继续
    if (queue.length) scheduleNext(INTERVAL_MS)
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
