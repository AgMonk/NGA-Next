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
 */
import { fetchTopic } from './topicRead'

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
}

const MAX_PAGES = 1000

/**
 * 抓完一个筛选视图的所有页。
 *
 * 筛选视图的分页是「过滤后行的偏移」，与全帖页不对应；以服务端给出的总页数
 * 为终止条件（不用 `rows / rowsPage` 估算，降级时后者会低估）。可见行按 `lou`
 * 去重，避免重复页虚增并集。
 *
 * `__ROWS` 还原：JSON 页直接取 `detail.rows`；若任页降级为 HTML（`__ROWS` 丢失），
 * 用末页公式重算——`(totalPages-1)*rowsPage + 末页实际行数`。该公式对 JSON 页
 * 同样成立（`totalPages = ceil(__ROWS/rowsPage)`），故可统一执行。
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
      const detail = await fetchTopic(opts.tid, page, opts.authorid, opts.anonymPid)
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
      if (page >= totalPages) break
    }
  } catch (e) {
    const message = e instanceof Error ? e.message : String(e)
    throw new Error(`${label}抓取失败：${message}`)
  }

  // 用服务端总页数 + 末页行数还原 __ROWS，避免 HTML 降级时低估
  const lastCount = pageCounts.get(totalPages) ?? 0
  const recovered = totalPages > 0 && pages >= totalPages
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
 * 顺序请求（不并发）：只读不受发言间隔限制，但同一账号连发多页仍应避免高频。
 */
export async function revealAnonymous(p: {
  tid: number
  /** 待比对的实名用户 uid（必须 > 0） */
  uid: number
  /** 匿名楼层 pid（`opt=512` 视图入口锚点） */
  anonymPid: number
}): Promise<RevealResult> {
  if (!Number.isFinite(p.tid) || p.tid <= 0) throw new Error('无效的主题 ID')
  if (!Number.isFinite(p.uid) || p.uid <= 0) throw new Error('请选择有效的实名用户 UID')
  if (!Number.isFinite(p.anonymPid) || p.anonymPid <= 0) throw new Error('缺少匿名楼层 pid')

  const author = await collectView('只看作者', { tid: p.tid, authorid: p.uid })
  const anonymous = await collectView('只看匿名', { tid: p.tid, anonymPid: p.anonymPid })
  return judgeReveal(author, anonymous)
}

/**
 * 不指定用户：扫描本主题中出现过的所有实名用户，列出判定成立者。
 *
 * 候选来自「只看匿名」视图各页用户上下文（uid > 0），并合并调用方传入的
 * `extraUsers`（当前页上下文，避免匿名视图首屏未覆盖的用户被漏掉）。
 * 请求量与候选数成正比，默认最多扫描 `maxUsers` 个；按用户名排序保证顺序稳定。
 */
export async function revealAnonymousAll(p: {
  tid: number
  anonymPid: number
  extraUsers?: Record<number, string>
  maxUsers?: number
  onProgress?: (done: number, total: number, name: string) => void
}): Promise<{
  anonymous: RevealViewData
  matched: RevealCandidate[]
  scanned: number
  candidates: number
}> {
  if (!Number.isFinite(p.tid) || p.tid <= 0) throw new Error('无效的主题 ID')
  if (!Number.isFinite(p.anonymPid) || p.anonymPid <= 0) throw new Error('缺少匿名楼层 pid')

  const anonymous = await collectView('只看匿名', { tid: p.tid, anonymPid: p.anonymPid })
  const pool: Record<number, string> = { ...anonymous.users, ...(p.extraUsers ?? {}) }
  const all = Object.entries(pool)
    .map(([uidRaw, name]) => ({ uid: Number(uidRaw), name }))
    .filter((c) => Number.isFinite(c.uid) && c.uid > 0)
    .sort((a, b) => a.name.localeCompare(b.name))
  const maxUsers = Math.max(1, p.maxUsers ?? 20)
  const targets = all.slice(0, maxUsers)

  const matched: RevealCandidate[] = []
  for (let i = 0; i < targets.length; i++) {
    const c = targets[i]
    p.onProgress?.(i, targets.length, c.name)
    const author = await collectView('只看作者', { tid: p.tid, authorid: c.uid })
    const result = judgeReveal(author, anonymous)
    if (result.matched) matched.push({ uid: c.uid, name: c.name, result })
  }
  p.onProgress?.(targets.length, targets.length, '')

  return { anonymous, matched, scanned: targets.length, candidates: all.length }
}
