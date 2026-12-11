/**
 * 匿名识破（只读）
 *
 * 契约：NGA-WEB-API/documents/TopicReadApi.md §17、00-conventions.md §9.47。
 *
 * 机制：对同一主题分别取「只看作者」(`authorid=<uid>`) 与「只看匿名」
 * (`pid=<pid>&opt=512`) 视图，抓完各自所有页后比较：
 * 1. 两侧 `__ROWS` 相等（它是全帖楼层总数，不是筛选行数）；
 * 2. 两侧可见楼层号集合无交集（`lou` 是全帖绝对槽位，筛选视图不重排）；
 * 3. 并集数量 ≥ `__ROWS × 90%`。
 * 同时满足即判定该实名用户与匿名楼为同一人。
 */
import { fetchTopic } from './topicRead'

export interface RevealViewData {
  /** `__ROWS`：全帖楼层总数（含主楼），两个视图都应相同 */
  rows: number
  /** `__R__ROWS_PAGE`：筛选视图每页行数 */
  rowsPage: number
  /** 抓到的可见楼层号（`lou`，升序去重） */
  lous: number[]
  /** 抓到的楼层 pid（仅用于结果展示/排查） */
  pids: number[]
  /** 实际请求页数 */
  pages: number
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

interface CollectOptions {
  tid: number
  authorid?: number
  anonymPid?: number
}

/**
 * 抓完一个筛选视图的所有页。
 *
 * 筛选视图的分页是「过滤后行的偏移」，与全帖页不对应；但 `__ROWS` 仍是全帖楼层数，
 * 故以它为页数上界（再留 1 页余量兜住刚好整页的情况），并在不满一页时提前结束。
 * 两侧可见行按 `lou` 去重，避免重复页导致并集被虚增。
 */
async function collectView(label: string, opts: CollectOptions): Promise<RevealViewData> {
  const louSet = new Set<number>()
  const pidSet = new Set<number>()
  let rows = 0
  let rowsPage = 20
  let pages = 0
  let maxPages = 200

  try {
    for (let page = 1; page <= maxPages; page++) {
      const detail = await fetchTopic(opts.tid, page, opts.authorid, opts.anonymPid)
      rows = detail.rows
      rowsPage = detail.rowsPage > 0 ? detail.rowsPage : 20
      maxPages = Math.min(200, Math.max(1, Math.ceil(rows / rowsPage) + 1))
      for (const item of detail.items) {
        if (Number.isFinite(item.lou) && item.lou >= 0) louSet.add(item.lou)
        if (item.pid > 0) pidSet.add(item.pid)
      }
      pages = page
      // 不满一页（含 0 条）即到末页；刚好整页时靠 maxPages 的余量再多取一页确认
      if (detail.items.length < rowsPage || page >= maxPages) break
    }
  } catch (e) {
    const message = e instanceof Error ? e.message : String(e)
    throw new Error(`${label}抓取失败：${message}`)
  }

  return {
    rows,
    rowsPage,
    lous: [...louSet].sort((a, b) => a - b),
    pids: [...pidSet],
    pages,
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
 *  sequential 请求（不并发）：只读不受发言间隔限制，但同一账号连发多页仍应避免高频。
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

  const author = await collectView('只看作者', {
    tid: p.tid,
    authorid: p.uid,
  })
  const anonymous = await collectView('只看匿名', {
    tid: p.tid,
    anonymPid: p.anonymPid,
  })
  return judgeReveal(author, anonymous)
}
