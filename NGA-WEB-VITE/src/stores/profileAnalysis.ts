/**
 * 用户画像分析 —— 后台任务 store
 *
 * **为什么要做成后台任务**：作者发言检索（`thread.php?authorid=…`）是 NGA 的检索类接口，
 * 连发会返回 `2048:服务器忙,请稍后重试`（`api/topicList.ts` 注释已记录），而一次画像分析
 * 需要翻几十页（主题 35 行/页、回复 20 行/页）。因此：
 * - 每次请求之间**固定间隔**（`REQUEST_INTERVAL_MS`），命中限流则**指数退避**（15/30/60s）
 *   并重试同一页，重试用尽才暂停；
 * - 任务在 store 里以定时链推进，**离开页面不中断**（返回该页可继续看进度）；
 * - 查询结果**不持久化**：刷新页面即回到初始态（不会从旧页续跑）；
 * - 翻页时按主题 `tid` / 回复 `__P.pid` **去重**，避免服务端页间重叠导致重复计数；
 * - 时间窗过滤依赖接口的倒序语义（主题按 `postdate`、回复按 `__P.postdate` 倒序），
 *   一旦翻到早于时间起点的记录即可停止，避免把历史全量翻完。
 */
import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { fetchAuthorTopics, type AuthorTopicRow } from '@/api/topicList'
import { fmtTime, timeSpanOf, type ActivityRecord } from '@/utils/profileStats'

/** 相邻两次请求的最小间隔（检索接口限流较紧，宁慢勿撞） */
export const REQUEST_INTERVAL_MS = 2000
/** 命中限流后的退避阶梯（毫秒） */
const COOLDOWN_STEPS = [15000, 30000, 60000]
/** 同一页因限流重试的最大次数 */
const MAX_RETRY = 6
/** 单阶段的翻页上限（安全阀，超出标「未完整」） */
const MAX_PAGE_TOPICS = 200
const MAX_PAGE_REPLIES = 400
/** 查询日志保留条数上限（超出丢最旧的，避免长任务撑爆内存） */
const MAX_LOGS = 300

export type JobStatus = 'idle' | 'running' | 'paused' | 'done' | 'error'
export type JobPhase = 'topics' | 'replies' | 'done'

/** 查询日志行（时间戳 + 过程描述），供页面日志框展示 */
export interface ProfileLogLine {
  /** 事件时间（毫秒） */
  ts: number
  text: string
}

export interface ProfileJob {
  /** 目标用户 uid */
  uid: number
  /** 展示名（可选） */
  uname?: string
  /** 时间窗起点（unix 秒，含） */
  rangeStart: number
  /** 时间窗终点（unix 秒，含） */
  rangeEnd: number
  status: JobStatus
  phase: JobPhase
  /** 当前阶段要请求的页码 */
  page: number
  /** 已完成的请求页数（两个阶段合计） */
  fetchedPages: number
  /** 主题检索返回的总条数（`__ROWS`；回复检索没有） */
  topicsTotal: number | null
  records: ActivityRecord[]
  /** 页间重叠被去重的条数 */
  duplicates: number
  /** 查询操作起止时间（毫秒） */
  startedAt: number | null
  finishedAt: number | null
  /** 限流冷却结束时间（毫秒） */
  cooldownUntil: number | null
  error?: string
  /** 是否因翻页上限/限流中断而**未覆盖全部历史** */
  truncated?: boolean
  /** 状态补充说明（如「超过翻页上限」） */
  note?: string
}

function emptyJob(): ProfileJob {
  return {
    uid: 0,
    rangeStart: 0,
    rangeEnd: 0,
    status: 'idle',
    phase: 'topics',
    page: 1,
    fetchedPages: 0,
    topicsTotal: null,
    records: [],
    duplicates: 0,
    startedAt: null,
    finishedAt: null,
    cooldownUntil: null,
  }
}

/** 限流/繁忙类错误（检索接口 2048、ucp 503） */
function isBusyError(e: unknown): boolean {
  const msg = e instanceof Error ? e.message : String(e ?? '')
  const code = (e as { code?: string | number } | undefined)?.code
  return (
    String(code ?? '') === '2048' ||
    /2048|503|服务器忙|频率限制|rate limit|稍后重试/i.test(msg)
  )
}

export const useProfileAnalysisStore = defineStore('profileAnalysis', () => {
  const job = ref<ProfileJob>(emptyJob())

  /** 查询日志（限高保留最近 MAX_LOGS 条），供页面限高日志框展示 */
  const logs = ref<ProfileLogLine[]>([])
  function log(text: string) {
    logs.value.push({ ts: Date.now(), text })
    if (logs.value.length > MAX_LOGS) logs.value.splice(0, logs.value.length - MAX_LOGS)
  }

  /** 任务代号：`pause`/`reset` 时自增，用于作废在途循环 */
  let gen = 0
  /** 同一页限流重试次数 */
  let retries = 0
  /** 已收录记录的主键集合（主题 tid / 回复 pid），仅本轮任务有效，不持久化 */
  let seenKeys = new Set<string>()

  const topics = computed(() => job.value.records.filter((r) => r.kind === 'topic'))
  const replies = computed(() => job.value.records.filter((r) => r.kind === 'reply'))
  const span = computed(() => timeSpanOf(job.value.records))

  /** 主题阶段的进度（0-1）；总数未知时为 null（界面显示不确定态） */
  const progress = computed(() => {
    const j = job.value
    if (j.phase !== 'topics' || !j.topicsTotal) return null
    // 每页 35 行；已请求页数 × 页大小 / 总数
    return Math.min(1, ((j.page - 1) * 35) / j.topicsTotal)
  })

  const isActive = computed(() => job.value.status === 'running')
  const isFinished = computed(() => job.value.status === 'done')

  /** 去重主键：回复优先用楼层 pid（同一主题可多次回复），主题用 tid；缺失时退回内容指纹 */
  function dedupKey(kind: ActivityRecord['kind'], row: AuthorTopicRow, time: number): string {
    if (kind === 'topic') {
      const tid = Number(row.tid)
      if (Number.isFinite(tid) && tid > 0) return `t:${tid}`
    } else {
      const pid = Number(row.__P?.pid)
      if (Number.isFinite(pid) && pid > 0) return `r:${pid}`
    }
    return `${kind === 'topic' ? 't' : 'r'}:${row.fid ?? 0}:${time}:${row.subject ?? ''}`
  }

  /** 开新任务（会清空上一轮结果） */
  function start(p: { uid: number; uname?: string; rangeStart: number; rangeEnd: number }) {
    gen++
    retries = 0
    seenKeys = new Set<string>()
    logs.value = []
    job.value = {
      ...emptyJob(),
      uid: p.uid,
      uname: p.uname,
      rangeStart: p.rangeStart,
      rangeEnd: p.rangeEnd,
      status: 'running',
      startedAt: Date.now(),
    }
    log(`开始查询：${p.uname || `uid ${p.uid}`} · ${fmtTime(p.rangeStart)} ~ ${fmtTime(p.rangeEnd)}`)
    kick()
  }

  function kick() {
    const myGen = ++gen
    void loop(myGen)
  }

  function pause(note?: string) {
    if (job.value.status === 'running') {
      job.value.status = 'paused'
      if (note) job.value.note = note
      log(`已暂停${note ? `（${note}）` : ''}`)
      gen++
    }
  }

  /** 继续（仅本会话内的暂停态/限流失败态；刷新后无任务可续） */
  function resume() {
    if (job.value.status === 'paused' || job.value.status === 'error') {
      job.value.status = 'running'
      job.value.error = undefined
      job.value.note = undefined
      job.value.cooldownUntil = null
      retries = 0
      log('继续查询')
      kick()
    }
  }

  /** 清空任务与结果 */
  function reset() {
    gen++
    seenKeys = new Set<string>()
    logs.value = []
    job.value = emptyJob()
  }

  function fail(message: string) {
    job.value.status = 'error'
    job.value.error = message
    job.value.cooldownUntil = null
    log(`查询失败：${message}`)
  }

  function sleep(ms: number) {
    return new Promise<void>((resolve) => setTimeout(resolve, Math.max(0, ms)))
  }

  /** 任务主循环：一次一页，页间间隔/冷却由这里控制 */
  async function loop(myGen: number) {
    while (myGen === gen && job.value.status === 'running') {
      const keepGoing = await fetchPage()
      if (myGen !== gen) return
      if (!keepGoing) return
      const wait = (job.value.cooldownUntil ?? 0) - Date.now()
      await sleep(wait > 0 ? wait : REQUEST_INTERVAL_MS)
      if (myGen !== gen) return
    }
  }

  /**
   * 抓一页。
   * @returns 是否应继续下一轮（false = 已完成/已暂停/已出错，循环结束）
   */
  async function fetchPage(): Promise<boolean> {
    const j = job.value
    const phase = j.phase
    if (phase === 'done') return false
    log(`正在查询${phase === 'topics' ? '主题' : '回复'} · 第 ${j.page} 页`)
    try {
      const res = await fetchAuthorTopics(
        phase === 'topics'
          ? { uid: j.uid, page: j.page, orderBy: 'postdatedesc' }
          : { uid: j.uid, replies: true, page: j.page },
      )
      retries = 0
      j.cooldownUntil = null
      j.fetchedPages++

      if (phase === 'topics') {
        if (res.total !== null) j.topicsTotal = res.total
        const addedBefore = j.records.length
        collectTopics(res.rows)
        log(
          `主题第 ${j.page} 页 → 返回 ${res.rows.length} 条，新增 ${j.records.length - addedBefore} 条` +
            (res.total !== null ? `（接口共 ${res.total} 条）` : ''),
        )
        const times = res.rows.map((r) => Number(r.postdate)).filter((n) => Number.isFinite(n) && n > 0)
        const oldest = times.length ? Math.min(...times) : 0
        const exhausted =
          res.rows.length === 0 ||
          (j.topicsTotal !== null && j.page * res.pageSize >= j.topicsTotal)
        // 倒序：本页最早一条已早于时间窗起点 → 后面的只会更早
        const reachedOld = oldest > 0 && oldest < j.rangeStart
        if (exhausted || reachedOld) {
          j.phase = 'replies'
          j.page = 1
          return true
        }
        if (j.page >= MAX_PAGE_TOPICS) {
          j.truncated = true
          j.note = `主题超过 ${MAX_PAGE_TOPICS} 页，已停止翻页（结果可能不完整）`
          j.phase = 'replies'
          j.page = 1
          return true
        }
        j.page++
        return true
      }

      // —— 回复阶段：每行是「被回复的主题」，`__P` 是该用户的回复 ——
      const addedBefore = j.records.length
      collectReplies(res.rows)
      log(`回复第 ${j.page} 页 → 返回 ${res.rows.length} 条，新增 ${j.records.length - addedBefore} 条`)
      const times = res.rows
        .map((r) => Number(r.__P?.postdate))
        .filter((n) => Number.isFinite(n) && n > 0)
      const oldest = times.length ? Math.min(...times) : 0
      const reachedOld = oldest > 0 && oldest < j.rangeStart
      if (res.rows.length === 0 || reachedOld) {
        finish()
        return false
      }
      if (j.page >= MAX_PAGE_REPLIES) {
        j.truncated = true
        j.note = `回复超过 ${MAX_PAGE_REPLIES} 页，已停止翻页（结果可能不完整）`
        finish()
        return false
      }
      j.page++
      return true
    } catch (e) {
      if (isBusyError(e)) {
        retries++
        if (retries > MAX_RETRY) {
          fail('接口持续限流（2048/503），任务已暂停；稍后点「继续」可重试当前页')
          return false
        }
        const backoff = COOLDOWN_STEPS[Math.min(retries - 1, COOLDOWN_STEPS.length - 1)]
        job.value.cooldownUntil = Date.now() + backoff
        log(`命中限流（2048/503），${backoff / 1000}s 后重试第 ${j.page} 页（第 ${retries}/${MAX_RETRY} 次）`)
        return true
      }
      fail(e instanceof Error ? e.message : String(e))
      return false
    }
  }

  function collectTopics(rows: AuthorTopicRow[]) {
    const j = job.value
    for (const r of rows) {
      const time = Number(r.postdate)
      if (!Number.isFinite(time) || time < j.rangeStart || time > j.rangeEnd) continue
      const key = dedupKey('topic', r, time)
      if (seenKeys.has(key)) {
        j.duplicates++
        continue
      }
      seenKeys.add(key)
      j.records.push({
        kind: 'topic',
        tid: Number(r.tid) || 0,
        fid: Number(r.fid) || 0,
        subject: r.subject ?? '',
        time,
      })
    }
  }

  function collectReplies(rows: AuthorTopicRow[]) {
    const j = job.value
    for (const r of rows) {
      const time = Number(r.__P?.postdate)
      if (!Number.isFinite(time) || time < j.rangeStart || time > j.rangeEnd) continue
      const key = dedupKey('reply', r, time)
      if (seenKeys.has(key)) {
        j.duplicates++
        continue
      }
      seenKeys.add(key)
      j.records.push({
        kind: 'reply',
        tid: Number(r.tid) || 0,
        fid: Number(r.fid) || 0,
        subject: r.subject ?? '',
        time,
      })
    }
  }

  function finish() {
    const j = job.value
    j.phase = 'done'
    j.status = 'done'
    j.finishedAt = Date.now()
    j.cooldownUntil = null
    log(`查询完成：主题 ${j.records.filter((r) => r.kind === 'topic').length} 条 / 回复 ${j.records.filter((r) => r.kind === 'reply').length} 条`)
  }

  return {
    job,
    logs,
    topics,
    replies,
    span,
    progress,
    isActive,
    isFinished,
    start,
    pause,
    resume,
    reset,
  }
})
