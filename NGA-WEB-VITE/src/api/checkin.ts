/**
 * CheckInApi — 签到 / 任务
 *
 * 契约来源（四者互校）：
 * - Kotlin 后端 `com.gin.nga.api.AccountApi#checkInGet / checkInPost`：
 *   `nuke.php?__lib=check_in&__act=get_stat`（GET）、
 *   `nuke.php?__lib=check_in&__act=check_in`（POST）；
 * - Kotlin 后端 `com.gin.nga.api.MissionApi#list / check`：
 *   `nuke.php?__lib=mission&__act=get&available=1&event=<id>&type=<bit>`（GET）、
 *   `nuke.php?__lib=mission&__act=checkin_count_add&mid=<id>`（POST）；
 * - Android 端落地：`fragment/main/me/CheckInStatusFragment.kt`、`MissionFragment.kt`
 *   （签到任务固定 `event=1`（SIGN_IN）、`type=1`（COUNTER））；
 * - `[实测]` 2026-12-10 经 `/api-1` 转发端点、`__output=11`（原始响应记在
 *   `NGA-WEB-API/documents/CheckInApi.md`）。
 *
 * **响应形态**（`__output=11`，`data` 均为数组）：
 * - `get_stat`：`[status, money, ["一句骚话"]]`
 *   - `status`：`{uid, continued, sum, last_continued, last_continued_day, last_time,
 *     week, bak_continued, last_day, now_day}`；`continued`=连续签到天数、`sum`=总天数；
 *     `last_day`/`now_day` 是**天数序号**（Unix 纪元起的天数，UTC 日界），两者相等即今日已签；
 *   - `money`：`{uid, money, money_n, have_common_exam}`（`money`=金币、`money_n`=N币）；
 *   - 第三项是服务端随机文案（数组）。`__output=8` 时上述各项变成 `{"0":…,"1":…}` 数字键。
 * - `check_in`（POST）：`["签到成功 (任务进度更新)", status]`
 * - `mission get`：`[[mission, …]]`（外层是「任务组」二维数组，空即 `[]`），每个 mission：
 *   `{id, name, info, detail, stat, raw_detail, raw_stat}`——`detail`/`stat` 是服务端
 *   排好版的纯文本（含 `\n`），`raw_detail`/`raw_stat` 是**数字字符串键**的对象：
 *   - `raw_detail`：`1`=id、`4`=type、`5`=冷却天数、`6`=event、`9`=name、`10`=info、
 *     `11`=结束时间、`12`=版面 id、`13`=主题 id、`15`=计数器类型、`20`=计数分组、
 *     `21`=排序、`22`=开始时间；
 *   - `raw_stat`：`1`=连续完成次数、`2`=总计完成次数、`3`=完成时间、`4`=上次计数时间、
 *     `5`=自定义计数、`6`=本次是否已完成、`7`=本次计数周期起点。
 * - `mission checkin_count_add`（POST）：`[{<mid>: 0}, [{}, {<mid>: mission}, {<mid>: "奖励文案"}, {}], null]`
 *   ——首项的值实测为 `0`（Kotlin 反序列化器按 `"7"` 判完成，与实测不符），
 *   故完成与否一律以返回 mission 的 `raw_stat` 为准。
 */
import { nukeRequest } from './http'
import type { NgaAccount } from '@/stores/accounts'
import { fmtDayIndex } from '@/utils/format'

/* ==================== 通用归一 ==================== */

/** 数组 / `"0".."n"` 键对象双形态取值 */
function nth(data: unknown, idx: number): unknown {
  if (Array.isArray(data)) return data[idx]
  if (data && typeof data === 'object') return (data as Record<string, unknown>)[String(idx)]
  return undefined
}

/** 集合归一：数组或数字键对象 → 数组 */
function toEntries(raw: unknown): unknown[] {
  if (!raw) return []
  if (Array.isArray(raw)) return raw
  if (typeof raw === 'object') return Object.values(raw as Record<string, unknown>)
  return []
}

/** 数字安全取值（服务端空字段是 `""` / `null`） */
function toNum(v: unknown): number | undefined {
  if (v === null || v === undefined || v === '') return undefined
  const n = Number(v)
  return Number.isFinite(n) ? n : undefined
}

/** `raw_detail` / `raw_stat` 这类「数字字符串键」对象的取值 */
function rawNum(obj: unknown, key: string): number | undefined {
  if (!obj || typeof obj !== 'object') return undefined
  return toNum((obj as Record<string, unknown>)[key])
}

/** 文本安全取值（服务端缺字段时给空串） */
function str(v: unknown): string {
  return typeof v === 'string' ? v : v === null || v === undefined ? '' : String(v)
}

/* ==================== 签到状态（check_in get_stat） ==================== */

/** 签到状态（`status` 段） */
export interface CheckInStatus {
  uid?: number
  /** 当前连续签到天数（全局） */
  continued?: number
  /** 签到总天数 */
  sum?: number
  /** 上次连续签到天数 */
  lastContinued?: number
  /** 上次连续签到到第几天（天数序号） */
  lastContinuedDay?: number
  /** 上次签到时间（unix 秒） */
  lastTime?: number
  week?: number
  /** 上次签到是第几天（天数序号） */
  lastDay?: number
  /** 今天是第几天（天数序号） */
  nowDay?: number
}

/** 签到页的钱包段（`money`） */
export interface CheckInMoney {
  uid?: number
  /** 金币 */
  money?: number
  /** N币 */
  moneyN?: number
}

export interface CheckInInfo {
  status: CheckInStatus | null
  money: CheckInMoney | null
  /** 服务端「一句骚话」（可能为空串） */
  message: string
  /** 今日是否已签到（`now_day === last_day`） */
  signedToday: boolean
  /** 上次签到日期（`last_day` 天数序号 → `YYYY-MM-DD`，UTC 日界） */
  lastDate: string
  /** 今天日期（`now_day` → `YYYY-MM-DD`） */
  today: string
}

function mapStatus(raw: unknown): CheckInStatus | null {
  if (!raw || typeof raw !== 'object') return null
  const o = raw as Record<string, unknown>
  return {
    uid: toNum(o.uid),
    continued: toNum(o.continued),
    sum: toNum(o.sum),
    lastContinued: toNum(o.last_continued),
    lastContinuedDay: toNum(o.last_continued_day),
    lastTime: toNum(o.last_time),
    week: toNum(o.week),
    lastDay: toNum(o.last_day),
    nowDay: toNum(o.now_day),
  }
}

function mapMoney(raw: unknown): CheckInMoney | null {
  if (!raw || typeof raw !== 'object') return null
  const o = raw as Record<string, unknown>
  return { uid: toNum(o.uid), money: toNum(o.money), moneyN: toNum(o.money_n) }
}

/** 由状态段补齐「是否已签 / 日期」等派生字段 */
function infoOf(status: CheckInStatus | null, money: CheckInMoney | null, message: string): CheckInInfo {
  const signedToday = status?.nowDay !== undefined && status.nowDay === status.lastDay
  return {
    status,
    money,
    message,
    signedToday,
    lastDate: fmtDayIndex(status?.lastDay),
    today: fmtDayIndex(status?.nowDay),
  }
}

/**
 * 查询签到状态（不产生副作用）。
 *
 * @param account 指定账号；省略 = 本标签页生效账号（自动任务按账号逐个执行时显式传入）。
 */
export async function fetchCheckIn(account?: NgaAccount): Promise<CheckInInfo> {
  const data = await nukeRequest<unknown>('check_in', 'get_stat', {}, 'GET', account)
  const status = mapStatus(nth(data, 0))
  const money = mapMoney(nth(data, 1))
  const message = toEntries(nth(data, 2)).map(str).filter(Boolean).join(' / ')
  return infoOf(status, money, message)
}

/**
 * 执行签到（写操作，不可撤销；已签到时应由调用方拦截，避免无谓请求）。
 *
 * @returns 服务端回执文案 + 签到后的状态
 */
export async function postCheckIn(account?: NgaAccount): Promise<{ message: string; info: CheckInInfo }> {
  const data = await nukeRequest<unknown>('check_in', 'check_in', {}, 'POST', account)
  const message = str(nth(data, 0)) || '签到成功'
  const info = infoOf(mapStatus(nth(data, 1)), null, '')
  return { message, info }
}

/* ==================== 任务（mission get / checkin_count_add） ==================== */

/** 任务条目（`raw_detail` / `raw_stat` 已摊平为可读字段） */
export interface MissionItem {
  id: number
  name: string
  /** 简易信息（多为空串） */
  info: string
  /** 服务端排好版的任务条件 / 奖励说明（含换行） */
  detail: string
  /** 服务端排好版的完成进度说明（含换行） */
  stat: string
  /** 任务类型位（`raw_detail[4]`，见 Kotlin `MissionType`） */
  type?: number
  /** 有效期起 / 止（unix 秒；缺失或 0 视为不限） */
  startTime?: number
  endTime?: number
  /** 连续完成次数 */
  count?: number
  /** 总计完成次数 */
  total?: number
  /** 完成时间（unix 秒） */
  completedTime?: number
  /** 上次计数时间（unix 秒） */
  lastCountTime?: number
  /** 本次计数周期起点（unix 秒） */
  thisCountTime?: number
  /** 本周期是否已完成（`raw_stat[6]`，缺失时按「上次计数早于本周期起点」推断） */
  completed: boolean
  /** 现在能否点「完成任务」 */
  checkable: boolean
}

function mapMission(raw: Record<string, unknown>): MissionItem {
  const detailRaw = raw.raw_detail
  const statRaw = raw.raw_stat
  const startTime = rawNum(detailRaw, '22')
  const endTime = rawNum(detailRaw, '11')
  const thisCountTime = rawNum(statRaw, '7')
  const lastCountTime = rawNum(statRaw, '4')
  const completedFlag = rawNum(statRaw, '6')
  const checkable = thisCountTime !== undefined ? (lastCountTime ?? 0) < thisCountTime : true
  return {
    id: toNum(raw.id) ?? 0,
    name: str(raw.name),
    info: str(raw.info),
    detail: str(raw.detail),
    stat: str(raw.stat),
    type: rawNum(detailRaw, '4'),
    startTime: startTime && startTime > 0 ? startTime : undefined,
    endTime: endTime && endTime > 0 ? endTime : undefined,
    count: rawNum(statRaw, '1'),
    total: rawNum(statRaw, '2'),
    completedTime: rawNum(statRaw, '3'),
    lastCountTime,
    thisCountTime,
    // raw_stat[6] 实测：未完成 0 / 已完成 1；缺失时退回「本周期是否还能做」
    completed: completedFlag !== undefined ? completedFlag === 1 : !checkable,
    checkable,
  }
}

/** 取任务列表（`available=1`：服务端只返回当前**可做**的任务；今日做完则为空） */
export async function fetchMissions(event = 1, type = 1, account?: NgaAccount): Promise<MissionItem[]> {
  const data = await nukeRequest<unknown>('mission', 'get', { available: 1, event, type }, 'GET', account)
  const out: MissionItem[] = []
  for (const group of toEntries(data)) {
    for (const m of toEntries(group)) {
      if (m && typeof m === 'object' && toNum((m as Record<string, unknown>).id) !== undefined) {
        out.push(mapMission(m as Record<string, unknown>))
      }
    }
  }
  return out
}

/**
 * 检查并尝试完成一个任务（写操作）。
 *
 * @returns 奖励 / 提示文案（服务端原文，如「获得声望 N币(61) 1, 」）+ 更新后的任务
 */
export async function checkMission(
  mid: number,
  account?: NgaAccount,
): Promise<{ message: string; item: MissionItem | null }> {
  const data = await nukeRequest<unknown>('mission', 'checkin_count_add', { mid }, 'POST', account)
  const holder = nth(data, 1)
  const infoMap = nth(holder, 1)
  const msgMap = nth(holder, 2)
  const key = String(mid)
  const pick = (m: unknown): unknown => {
    if (!m || typeof m !== 'object') return undefined
    const o = m as Record<string, unknown>
    return o[key] ?? Object.values(o)[0]
  }
  const rawItem = pick(infoMap)
  const item = rawItem && typeof rawItem === 'object' ? mapMission(rawItem as Record<string, unknown>) : null
  const message = str(pick(msgMap)) || '任务已完成'
  return { message, item }
}
