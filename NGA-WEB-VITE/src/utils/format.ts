/** 时间与显示工具 */

/** unix 秒 → 'YYYY-MM-DD HH:mm'；<0 或无效返回 '—' */
export function fmtUnixTime(sec?: number | string | null): string {
  const n = Number(sec)
  if (!Number.isFinite(n) || n <= 0) return '—'
  const d = new Date(n * 1000)
  const p = (x: number) => String(x).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

/** unix 秒 → 'YYYY-MM-DD HH:mm:ss'（楼层发布时间精确到秒）；<0 或无效返回 '—' */
export function fmtUnixTimeSec(sec?: number | string | null): string {
  const n = Number(sec)
  if (!Number.isFinite(n) || n <= 0) return '—'
  const d = new Date(n * 1000)
  const p = (x: number) => String(x).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

/** 相对时间（1 小时内 x 分钟前 / 24 小时内 x 小时前 / 30 天内 x 天前 / 其余 yy-mm-dd HH:mm 短日期） */
export function fmtRelative(sec?: number | string | null): string {
  const n = Number(sec)
  if (!Number.isFinite(n) || n <= 0) return '—'
  const diff = Date.now() / 1000 - n
  if (diff < 3600) return `${Math.max(1, Math.floor(diff / 60))} 分钟前`
  if (diff < 86400) return `${Math.floor(diff / 3600)} 小时前`
  if (diff < 86400 * 30) return `${Math.floor(diff / 86400)} 天前`
  const d = new Date(n * 1000)
  const p = (x: number) => String(x).padStart(2, '0')
  const yy = String(d.getFullYear()).slice(-2)
  return `${yy}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

/**
 * NGA 的「天数序号」→ 'YYYY-MM-DD'。
 *
 * 签到接口的 `now_day` / `last_day` 不是时间戳而是**天数序号**（Unix 纪元起的天数，
 * UTC 日界）：实测 `19932` ↔ `last_time=1722103006`（2024-07-28）、`20797` ↔ 2026-12-10。
 * 天数序号 <= 0 或缺失返回空串。
 */
export function fmtDayIndex(day?: number | null): string {
  const n = Number(day)
  if (!Number.isFinite(n) || n <= 0) return ''
  const d = new Date(n * 86400000)
  const p = (x: number) => String(x).padStart(2, '0')
  return `${d.getUTCFullYear()}-${p(d.getUTCMonth() + 1)}-${p(d.getUTCDate())}`
}

/** 日期是否久远（与当前相差超过 30 天，用于红色弱化提示） */
export function isStaleDate(sec?: number | string | null): boolean {
  const n = Number(sec)
  if (!Number.isFinite(n) || n <= 0) return false
  return Date.now() / 1000 - n >= 86400 * 30
}
