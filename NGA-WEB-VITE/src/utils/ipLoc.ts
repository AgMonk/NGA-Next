/**
 * 主题详情页作者 IP 属地查询（设置项 `showIpLoc` 开启时使用）
 *
 * 数据源：`fetchIpLoc(uid)`（`nuke.php?func=ucp` 的 HTML 形态，`api/user.ts`）。
 * **限流背景（实测 2026-12-10）**：
 * - `__lib=ucp&__act=get`（JSON 形态）连发第 5 次即 503，去掉 `__output` 也一样；
 * - `nuke.php?uid=<UID>&func=ucp`（HTML 形态）**不受该限流**——30 次无间隔连发全 200，
 *   单次约 210ms / 约 12KB。
 * 因此不再按 1s 串行，改为**小并发**（3 路）尽快填满 20 楼：
 * - 内存缓存（模块级 Map，session 内共享，跨主题页复用）、重复 uid 去重；
 * - 若仍撞上 503（保守兜底）：该 uid 放回队首、最多重试 3 次，整队冷却 5s 再续。
 */
import { fetchIpLoc } from '@/api/user'
import { NgaRateLimitError } from '@/api/http'

const cache = new Map<string, string | null>()
/** 在途订阅合并：同一 uid 的多个楼层共享同一次请求结果 */
const pending = new Map<string, ((loc: string | null) => void)[]>()
const queue: string[] = []
/** 同时在途的请求数（HTML 形态实测无频率限制，3 路足够快也不过分压服务器） */
const CONCURRENCY = 3
/** 命中 503 后的整体冷却时间 */
const COOLDOWN_MS = 5000
/** 单个 uid 因 503 重试的次数上限 */
const MAX_RETRY = 3

let active = 0
/** 各 uid 已因 503 重试的次数 */
const attempts = new Map<string, number>()
/** 冷却定时器（整队共用一个） */
let cooldownTimer: ReturnType<typeof setTimeout> | undefined

/** 是否为限流错误（503） */
function isRateLimited(e: unknown): boolean {
  if (e instanceof NgaRateLimitError) return true
  const msg = e instanceof Error ? e.message : String(e ?? '')
  return /503|频率限制|rate limit/i.test(msg)
}

function pump() {
  if (cooldownTimer) return
  while (active < CONCURRENCY && queue.length) {
    const uid = queue.shift()
    if (uid === undefined) break
    active++
    void run(uid)
  }
}

async function run(uid: string) {
  let loc: string | null = null
  let failed = false
  let limited = false
  try {
    loc = (await fetchIpLoc(uid)) ?? null
  } catch (e) {
    failed = true
    limited = isRateLimited(e)
  }
  active--

  // 失败（含 503）：结果不可信，不写缓存、入队重试；重试用尽也不写 null 缓存，
  // 只向当前订阅者回 null（下次重新挂载/刷新页面仍会再试）。
  if (failed) {
    const tries = (attempts.get(uid) ?? 0) + 1
    attempts.set(uid, tries)
    if (tries <= MAX_RETRY) {
      queue.unshift(uid)
      cooldownTimer = setTimeout(() => {
        cooldownTimer = undefined
        pump()
      }, limited ? COOLDOWN_MS : 1500)
      return
    }
    attempts.delete(uid)
  } else {
    cache.set(uid, loc)
    attempts.delete(uid)
  }
  for (const cb of pending.get(uid) ?? []) cb(failed ? null : loc)
  pending.delete(uid)
  pump()
}

/** 查询单个 uid 的 IP 属地（缓存命中同步回调；否则入队查询，同 uid 结果合并回调） */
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
  pump()
}
