/** 时间与显示工具 */

/** unix 秒 → 'YYYY-MM-DD HH:mm'；<0 或无效返回 '—' */
export function fmtUnixTime(sec?: number | string | null): string {
  const n = Number(sec)
  if (!Number.isFinite(n) || n <= 0) return '—'
  const d = new Date(n * 1000)
  const p = (x: number) => String(x).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

/** 相对时间（1 小时内 x 分钟前 / 24 小时内 x 小时前 / 其余标准格式） */
export function fmtRelative(sec?: number | string | null): string {
  const n = Number(sec)
  if (!Number.isFinite(n) || n <= 0) return '—'
  const diff = Date.now() / 1000 - n
  if (diff < 3600) return `${Math.max(1, Math.floor(diff / 60))} 分钟前`
  if (diff < 86400) return `${Math.floor(diff / 3600)} 小时前`
  return fmtUnixTime(sec)
}
