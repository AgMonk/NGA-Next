/**
 * 用户声望明细（`__U[uid].reputation` 逗号串）解析 + 声望种类 id → 名称本地缓存。
 *
 * - 用户串的每一项是 `种类id_值`（如 `61_284,102_240,191_45`），按第一个 `_` 切分；
 *   值是整数或 `***`（未公开）；保留原始顺序，非法片段跳过，同种类重复取最后一项。
 * - 种类名来自主题详情 `__U.__REPUTATIONS` 的全部外层键（外层键为种类 id，对象内 `"0"` 为名称）；
 *   楼层上的官方展示仍只取首个枚举键，这里缓存的是全量映射，用于点击用户「声望」后的明细弹窗。
 * - 缓存写在 localStorage（JSON 对象），写入前先读旧缓存合并，避免多标签页互相覆盖。
 */

export type ReputationValue = number | '***'

export interface ReputationEntry {
  kind: number
  value: ReputationValue
}

export type ReputationKindNames = Record<number, string>

const STORAGE_KEY = 'nga-next:reputation-kind-names'
const INT_RE = /^[+-]?\d+$/

/** 解析 `种类id_值` 逗号串：保留顺序、同种类取最后一项、非法片段跳过。 */
export function parseReputationString(raw?: string | null): ReputationEntry[] {
  if (typeof raw !== 'string' || !raw) return []
  const byKind = new Map<number, ReputationValue>()
  for (const piece of raw.split(',')) {
    const text = piece.trim()
    if (!text) continue
    const sep = text.indexOf('_')
    if (sep <= 0) continue
    const kindText = text.slice(0, sep).trim()
    const valueText = text.slice(sep + 1).trim()
    if (!INT_RE.test(kindText)) continue
    const kind = Number(kindText)
    if (!Number.isSafeInteger(kind)) continue
    if (valueText === '***') {
      byKind.set(kind, '***')
      continue
    }
    if (!INT_RE.test(valueText)) continue
    const value = Number(valueText)
    if (!Number.isSafeInteger(value)) continue
    byKind.set(kind, value)
  }
  return Array.from(byKind.entries(), ([kind, value]) => ({ kind, value }))
}

/** 从 `__REPUTATIONS` 提取全部外层键 → `"0"` 名称（忽略空名与非法键）。 */
export function parseReputationKindNames(data: unknown): ReputationKindNames {
  const out: ReputationKindNames = {}
  if (!data || typeof data !== 'object' || Array.isArray(data)) return out
  for (const [rawKind, entry] of Object.entries(data as Record<string, unknown>)) {
    if (!INT_RE.test(rawKind.trim())) continue
    const kind = Number(rawKind)
    if (!Number.isSafeInteger(kind)) continue
    if (!entry || typeof entry !== 'object' || Array.isArray(entry)) continue
    const name = (entry as Record<string, unknown>)['0']
    if (typeof name !== 'string') continue
    const trimmed = name.trim()
    if (trimmed) out[kind] = trimmed
  }
  return out
}

/** 读取缓存的种类名映射（损坏/不可用返回空表）。 */
export function loadReputationKindNames(): ReputationKindNames {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return {}
    const parsed: unknown = JSON.parse(raw)
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return {}
    const out: ReputationKindNames = {}
    for (const [rawKind, value] of Object.entries(parsed as Record<string, unknown>)) {
      if (!INT_RE.test(rawKind.trim()) || typeof value !== 'string') continue
      const kind = Number(rawKind)
      const name = value.trim()
      if (Number.isSafeInteger(kind) && name) out[kind] = name
    }
    return out
  } catch {
    return {}
  }
}

/** 合并写入新观察到的种类名：先读旧缓存，新值覆盖旧值并 trim，空名称忽略。 */
export function rememberReputationKindNames(observed: ReputationKindNames): void {
  const incoming = Object.entries(observed)
    .map(([rawKind, value]) => [Number(rawKind), value.trim()] as const)
    .filter(([kind, name]) => Number.isSafeInteger(kind) && !!name)
  if (!incoming.length) return
  const merged = loadReputationKindNames()
  for (const [kind, name] of incoming) merged[kind] = name
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(merged))
  } catch {
    // 隐私模式 / 配额不足：只影响展示，忽略
  }
}

/** 查询单个种类的缓存名称。 */
export function reputationKindName(kind: number): string | undefined {
  return loadReputationKindNames()[kind]
}

/** 弹窗行文案：缓存缺失用「声望种类 #ID」，`***` 显示「未公开」。 */
export function reputationKindLabel(kind: number, name?: string): string {
  return name ? `${name}（${kind}）` : `声望种类 #${kind}`
}

export function reputationValueText(value: ReputationValue): string {
  return value === '***' ? '未公开' : String(value)
}
