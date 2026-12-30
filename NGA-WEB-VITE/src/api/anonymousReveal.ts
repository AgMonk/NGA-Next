/**
 * 匿名识破（只读）
 *
 * 契约：NGA-WEB-API/documents/TopicReadApi.md §17、00-conventions.md §9.47。
 *
 * 机制：对同一主题分别取「只看作者」(`authorid=<uid>`) 与「只看匿名」
 * (`pid=<pid>&opt=512`) 视图，抓完各自所有页后比较：
 * 1. 两侧 `__ROWS` 相等（它是**当前筛选视图**的总行数，不是全帖楼层数）；
 * 2. 两侧可见楼层号集合无交集（`lou` 是全帖绝对槽位，筛选视图不重排）；
 * 3. 并集数量 ≥ `__ROWS × 90%`。
 * 同时满足即判定该实名用户与匿名楼为同一人。
 *
 * `__ROWS` 在 JSON 响应被固定字节截断时无法直接读取（重试无效）；HTML 降级页
 * 也没有该字段，但 `__PAGE[1]`（总页数）/ `__PAGE[3]`（每页行数）是准确的，
 * 抓到末页后用 `(总页数-1)*每页行数 + 末页行数` 可精确还原，见 collectView。
 *
 * 全主题扫描：遇到并集覆盖率 100% 的候选即停（最可信，不必继续）；若没有任何
 * 100% 命中，才返回所有达标者（≥90%）。调用方可传 `signal` 中止抓取循环。
 *
 * 请求节流：相邻请求固定间隔 `REQUEST_INTERVAL_MS`（2s，与画像分析一致），命中 503
 * 按 `COOLDOWN_STEPS` 指数退避最多 6 次；等待期间同样响应 `signal`，可随时中止。
 */
import { fetchTopic, type TopicDetail } from './topicRead'
import { NgaRateLimitError } from './http'

/** 相邻两次请求的最小间隔（毫秒） */
export const REQUEST_INTERVAL_MS = 2000
/** 命中 503 后的退避阶梯（毫秒） */
const COOLDOWN_STEPS = [15000, 30000, 60000]
/** 同一页因限流重试的最大次数 */
const MAX_RATE_RETRY = 6

/** 上一次请求发起时间（模块级；识破任务由 UI 串行调度，不会并发） */
let lastRequestAt = 0

/** 识破被用户中止（UI 据此静默收尾，不当作错误展示） */
export class RevealAbortedError extends Error {
  constructor() {
    super('识破已中止')
    this.name = 'RevealAbortedError'
  }
}

/** 在每次网络请求前检查中止信号 */
function checkAborted(signal?: AbortSignal): void {
  if (signal?.aborted) throw new RevealAbortedError()
}

/** 可中止的等待：等待期间触发 abort 立即以 RevealAbortedError 退出 */
function sleep(ms: number, signal?: AbortSignal): Promise<void> {
  return new Promise<void>((resolve, reject) => {
    if (signal?.aborted) return reject(new RevealAbortedError())
    const timer = setTimeout(() => {
      signal?.removeEventListener('abort', onAbort)
      resolve()
    }, Math.max(0, ms))
    function onAbort() {
      clearTimeout(timer)
      reject(new RevealAbortedError())
    }
    signal?.addEventListener('abort', onAbort, { once: true })
  })
}

/**
 * 带节流的取页：先等到距上次请求至少 2s，再取页；命中 503 按 15/30/60s 退避重试。
 *
 * 退避期间也可中止。`onWait` 回调用于把等待状态回传 UI（退避秒数/重试次数）。
 */
async function fetchTopicPaced(
  opts: { tid: number; page: number; authorid?: number; anonymPid?: number; signal?: AbortSignal },
  onWait?: (text: string) => void,
): Promise<TopicDetail> {
  let retries = 0
  for (;;) {
    checkAborted(opts.signal)
    const gap = REQUEST_INTERVAL_MS - (Date.now() - lastRequestAt)
    if (gap > 0) {
      onWait?.(`限流保护，${(gap / 1000).toFixed(1)}s 后继续…`)
      await sleep(gap, opts.signal)
    }
    checkAborted(opts.signal)
    lastRequestAt = Date.now()
    try {
      const detail = await fetchTopic(opts.tid, opts.page, opts.authorid, opts.anonymPid)
      retries = 0
      return detail
    } catch (e) {
      if (!(e instanceof NgaRateLimitError)) throw e
      if (retries >= MAX_RATE_RETRY) throw new Error('接口持续限流（503），已重试 6 次仍失败')
      const backoff = COOLDOWN_STEPS[Math.min(retries, COOLDOWN_STEPS.length - 1)]
      retries++
      onWait?.(`命中限流，${(backoff / 1000).toFixed(0)}s 后重试（第 ${retries}/${MAX_RATE_RETRY} 次）…`)
      await sleep(backoff, opts.signal)
    }
  }
}

/** 并集覆盖率是否达到 100%（浮点容差，避免 1/3 类精确比较误判） */
function isPerfect(result: RevealResult): boolean {
  return result.matched && result.coverage >= 0.9999
}

export interface RevealViewData {
  /** `__ROWS`：当前视图的总行数（筛选视图下是筛选后总数，两视图应一致才判定） */
  rows: number
  /** `__R__ROWS_PAGE`：筛选视图每页行数 */
  rowsPage: number
  /** 抓到的可见楼层号（`lou`，升序去重） */
  lous: number[]
  /** 抓到的楼层 pid（仅用于结果展示/排查） */
  pids: number[]
  /** 实际请求页数 */
  pages: number
  /** 服务端给出的总页数（HTML 降级来自 `__PAGE[1]`） */
  totalPages: number
  /** rows 是否由末页公式还原（true 表示原 JSON `__ROWS` 被截断） */
  rowsRecovered: boolean
  /** 视图内出现过的实名用户（uid → 用户名），供全主题扫描作候选 */
  users: Record<number, string>
}

export interface RevealResult {
  matched: boolean
  /** 判定文案（可直接展示） */
  reason: string
  author: RevealViewData
  anonymous: RevealViewData
  /** 两侧都出现的楼层号（判定成立时为空） */
  intersection: number[]
  /** 并集楼层数 */
  unionCount: number
  /** 并集 / __ROWS，0~1 */
  coverage: number
}

export interface RevealCandidate {
  uid: number
  name: string
  result: RevealResult
}

interface CollectOptions {
  tid: number
  authorid?: number
  anonymPid?: number
  /** 中止信号：在每页请求前检查 */
  signal?: AbortSignal
  /** 节流/退避等待状态回传 UI */
  onWait?: (text: string) => void
  /** 查询日志回传 UI：请求前（正在查什么）与请求后（获得多少结果）各一行 */
  onLog?: (text: string) => void
}

const MAX_PAGES = 1000

/**
 * 抓完一个筛选视图的所有页。
 *
 * 筛选视图的分页是「过滤后行的偏移」，与全帖页不对应；以服务端给出的总页数
 * 为终止条件（不用 `rows / rowsPage` 估算，降级时后者会低估）。可见行按 `lou`
 * 去重，避免重复页虚增并集。
 *
 * `__ROWS` 还原分两种视图：
 * - **单页主题**（`totalPages===1`，HTML 页无 `__PAGE`）：JSON 页 `__ROWS` 本身就是筛选后总数；
 *   HTML 降级页由 `parseTopicHtml` 按筛选后「末槽 lou + 1」还原（2026-12-30 更正：早先以为单页
 *   `__ROWS`=全帖楼层数、用 `setDefault[11]+1` 还原，线上实测只看作者单页 tid=37938704&authorid=60871278
 *   的 JSON `__ROWS`=7，不是全帖 227111；旧口径会让分页器显示全帖页数）。直接用 `detail.rows`。
 *   注意：只看匿名（opt=512）的单页 JSON 实测 `__ROWS` 仍偏大（tid=47523310 为 12 而本页只有 1 行），
 *   与只看作者侧不相等时 `judgeReveal` 会按 `__ROWS 不一致` 拒判，属该视图自身口径异常。
 * - **多页视图**：JSON 页直接取 `detail.rows`；HTML 降级页用末页公式
 *   `(totalPages-1)*rowsPage + 末页实际行数` 还原筛选后总数。
 */
async function collectView(label: string, opts: CollectOptions): Promise<RevealViewData> {
  const louSet = new Set<number>()
  const pidSet = new Set<number>()
  const users: Record<number, string> = {}
  const pageCounts = new Map<number, number>()
  let rows = 0
  let rowsPage = 20
  let pages = 0
  let totalPages = 1
  let hasHtml = false

  try {
    for (let page = 1; page <= MAX_PAGES; page++) {
      opts.onLog?.(`正在查询：${label} · 第 ${page} 页`)
      const detail = await fetchTopicPaced({
        tid: opts.tid,
        page,
        authorid: opts.authorid,
        anonymPid: opts.anonymPid,
        signal: opts.signal,
      }, opts.onWait)
      rows = detail.rows
      rowsPage = detail.rowsPage > 0 ? detail.rowsPage : 20
      totalPages = Math.max(totalPages, detail.totalPages)
      if (detail.source === 'html') hasHtml = true
      for (const item of detail.items) {
        if (Number.isFinite(item.lou) && item.lou >= 0) louSet.add(item.lou)
        if (item.pid > 0) pidSet.add(item.pid)
      }
      for (const [uidRaw, u] of Object.entries(detail.users ?? {})) {
        const uid = Number(uidRaw)
        if (uid > 0 && u?.username) users[uid] = u.username
      }
      pageCounts.set(page, detail.items.length)
      pages = page
      opts.onLog?.(`${label} 第 ${page} 页 → ${detail.items.length} 层（累计 ${louSet.size} 层 / 共 ${totalPages} 页）`)
      if (page >= totalPages) break
    }
  } catch (e) {
    // 中止错误原样透传，UI 才能静默收尾
    if (e instanceof RevealAbortedError) throw e
    const message = e instanceof Error ? e.message : String(e)
    throw new Error(`${label}抓取失败：${message}`)
  }

  // 单页主题直接用 detail.rows（HTML 降级已由 parseTopicHtml 按筛选后层数还原，见上）；
  // 多页视图用服务端总页数 + 末页行数还原筛选后总数。
  const lastCount = pageCounts.get(totalPages) ?? 0
  const recovered = totalPages > 1 && pages >= totalPages
    ? Math.max(1, (totalPages - 1) * rowsPage + lastCount)
    : rows

  return {
    rows: recovered,
    rowsPage,
    lous: [...louSet].sort((a, b) => a - b),
    pids: [...pidSet],
    pages,
    totalPages,
    rowsRecovered: hasHtml && recovered !== rows,
    users,
  }
}

/** 按用户口径比对两侧数据；纯函数，便于单独验证判定边界。 */
export function judgeReveal(author: RevealViewData, anonymous: RevealViewData): RevealResult {
  const authorSet = new Set(author.lous)
  const anonSet = new Set(anonymous.lous)
  const intersection = [...authorSet].filter((lou) => anonSet.has(lou)).sort((a, b) => a - b)
  const union = new Set([...authorSet, ...anonSet])
  const rows = author.rows
  const coverage = rows > 0 ? union.size / rows : 0
  const rowsEqual = rows > 0 && author.rows === anonymous.rows
  const disjoint = intersection.length === 0
  const coverageOk = coverage >= 0.9
  const matched = rowsEqual && disjoint && coverageOk

  let reason: string
  if (!rowsEqual) {
    reason = `__ROWS 不一致（实名 ${author.rows} / 匿名 ${anonymous.rows}），无法判定`
  } else if (!disjoint) {
    reason = `两侧可见楼层有 ${intersection.length} 个交集，楼层号不互补`
  } else if (!coverageOk) {
    reason = `并集覆盖不足：${union.size}/${rows}（${(coverage * 100).toFixed(1)}% < 90%）`
  } else {
    reason = `判定为同一人：__ROWS 一致、楼层无交集、并集覆盖 ${(coverage * 100).toFixed(1)}%`
  }

  return {
    matched,
    reason,
    author,
    anonymous,
    intersection,
    unionCount: union.size,
    coverage,
  }
}

/**
 * 执行匿名识破：抓两个视图 → 比对 → 返回结构化结果。
 *
 * 顺序请求（不并发），相邻请求固定间隔 2s，命中 503 指数退避；等待可被 signal 中止。
 */
export async function revealAnonymous(p: {
  tid: number
  /** 待比对的实名用户 uid（必须 > 0） */
  uid: number
  /** 匿名楼层 pid（`opt=512` 视图入口锚点） */
  anonymPid: number
  /** 中止信号（可选） */
  signal?: AbortSignal
  /** 节流/退避等待状态回传 UI */
  onWait?: (text: string) => void
  /** 查询日志回传 UI（时间戳由调用方补充） */
  onLog?: (text: string) => void
}): Promise<RevealResult> {
  if (!Number.isFinite(p.tid) || p.tid <= 0) throw new Error('无效的主题 ID')
  if (!Number.isFinite(p.uid) || p.uid <= 0) throw new Error('请选择有效的实名用户 UID')
  if (!Number.isFinite(p.anonymPid) || p.anonymPid <= 0) throw new Error('缺少匿名楼层 pid')

  const author = await collectView('只看作者', { tid: p.tid, authorid: p.uid, signal: p.signal, onWait: p.onWait, onLog: p.onLog })
  const anonymous = await collectView('只看匿名', { tid: p.tid, anonymPid: p.anonymPid, signal: p.signal, onWait: p.onWait, onLog: p.onLog })
  checkAborted(p.signal)
  return judgeReveal(author, anonymous)
}

/**
 * 不指定用户：扫描本主题中出现过的实名用户。
 *
 * 候选来自「只看匿名」视图各页用户上下文（uid > 0），并合并调用方传入的
 * `extraUsers`（当前页上下文，避免匿名视图首屏未覆盖的用户被漏掉）。
 * 请求量与候选数成正比，默认最多扫描 `maxUsers` 个；按用户名排序保证顺序稳定。
 *
 * **命中即停**：一旦某候选覆盖率达 100%（最强证据），立即停止后续扫描，
 * 只返回该候选；若全程无 100% 命中，才返回所有达标者（≥90%）。
 */
export async function revealAnonymousAll(p: {
  tid: number
  anonymPid: number
  extraUsers?: Record<number, string>
  maxUsers?: number
  onProgress?: (done: number, total: number, name: string) => void
  /** 中止信号（可选）：在每次请求前检查，中止时抛 RevealAbortedError */
  signal?: AbortSignal
  /** 节流/退避等待状态回传 UI */
  onWait?: (text: string) => void
  /** 查询日志回传 UI（时间戳由调用方补充） */
  onLog?: (text: string) => void
}): Promise<{
  anonymous: RevealViewData
  matched: RevealCandidate[]
  scanned: number
  candidates: number
  /** 是否因命中 100% 而提前停止 */
  stoppedOnPerfect: boolean
}> {
  if (!Number.isFinite(p.tid) || p.tid <= 0) throw new Error('无效的主题 ID')
  if (!Number.isFinite(p.anonymPid) || p.anonymPid <= 0) throw new Error('缺少匿名楼层 pid')

  const anonymous = await collectView('只看匿名', { tid: p.tid, anonymPid: p.anonymPid, signal: p.signal, onWait: p.onWait, onLog: p.onLog })
  const pool: Record<number, string> = { ...anonymous.users, ...(p.extraUsers ?? {}) }
  const all = Object.entries(pool)
    .map(([uidRaw, name]) => ({ uid: Number(uidRaw), name }))
    .filter((c) => Number.isFinite(c.uid) && c.uid > 0)
    .sort((a, b) => a.name.localeCompare(b.name))
  const maxUsers = Math.max(1, p.maxUsers ?? 20)
  const targets = all.slice(0, maxUsers)

  const matched: RevealCandidate[] = []
  let scanned = 0
  let stoppedOnPerfect = false
  for (let i = 0; i < targets.length; i++) {
    checkAborted(p.signal)
    const c = targets[i]
    scanned = i + 1
    p.onProgress?.(i, targets.length, c.name)
    const author = await collectView('只看作者', { tid: p.tid, authorid: c.uid, signal: p.signal, onWait: p.onWait, onLog: p.onLog })
    checkAborted(p.signal)
    const result = judgeReveal(author, anonymous)
    if (result.matched) {
      matched.push({ uid: c.uid, name: c.name, result })
      // 100% 命中即停：只保留最强证据，丢弃此前 90%~100% 的弱命中
      if (isPerfect(result)) {
        matched.length = 1
        matched[0] = { uid: c.uid, name: c.name, result }
        stoppedOnPerfect = true
        break
      }
    }
  }
  p.onProgress?.(scanned, targets.length, '')

  return { anonymous, matched, scanned, candidates: all.length, stoppedOnPerfect }
}
