/**
 * 用户声望明细（`__U[uid].reputation` 逗号串）解析 + 声望种类 id → 名称本地缓存。
 *
 * - 用户串的每一项是 `种类id_值`（如 `61_284,102_240,191_45`），按第一个 `_` 切分；
 *   值是整数或 `***`（未公开）；保留原始顺序，非法片段跳过，同种类重复取最后一项。
 * - 种类名来源：主题详情 `__U.__REPUTATIONS` 的全部外层键（外层键为种类 id，对象内 `"0"` 为名称）、
 *   权限页「可以发布主题」条件、随包基线 `forum-privilege.json`、内置已知名称（`61 = N币`）。
 *   楼层上的官方展示仍只取首个枚举键，这里缓存的是全量映射，用于点击用户「声望」后的明细弹窗。
 * - 「用户xxx(uid)的声望」属于按 uid 派生的个人版面声望名：不写入缓存，展示时按 uid 查用户名拼回。
 * - 缓存写在 localStorage（JSON 对象），写入前先读旧缓存合并，避免多标签页互相覆盖。
 */
import {
  baselineKindName,
  derivedReputationUid,
  isUidDerivedReputationName,
  uidDerivedReputationName,
} from './forumPrivilege'

export type ReputationValue = number | '***'

export interface ReputationEntry {
  kind: number
  value: ReputationValue
}

export type ReputationKindNames = Record<number, string>

const STORAGE_KEY = 'nga-next:reputation-kind-names'
const INT_RE = /^[+-]?\d+$/

/** 人工确认的已知声望种类名称（缓存兜底，两端一致）。 */
export const KNOWN_REPUTATION_KIND_NAMES: Record<number, string> = {
  61: 'N币',
}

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

/** 从 `__REPUTATIONS` 提取全部外层键 → `"0"` 名称（忽略空名、非法键与 uid 派生名）。 */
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
    if (trimmed && !isUidDerivedReputationName(kind, trimmed)) out[kind] = trimmed
  }
  return out
}

/** 读取缓存的种类名映射（损坏/不可用返回空表；过滤旧缓存里的 uid 派生名）。 */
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
      if (Number.isSafeInteger(kind) && name && !isUidDerivedReputationName(kind, name)) out[kind] = name
    }
    return out
  } catch {
    return {}
  }
}

/** 合并写入新观察到的种类名：先读旧缓存，新值覆盖旧值并 trim，空名称/uid 派生名忽略。 */
export function rememberReputationKindNames(observed: ReputationKindNames): void {
  const incoming = Object.entries(observed)
    .map(([rawKind, value]) => [Number(rawKind), value.trim()] as const)
    .filter(
      ([kind, name]) =>
        Number.isSafeInteger(kind) && !!name && !isUidDerivedReputationName(kind, name),
    )
  if (!incoming.length) return
  const merged = loadReputationKindNames()
  for (const [kind, name] of incoming) merged[kind] = name
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(merged))
  } catch {
    // 隐私模式 / 配额不足：只影响展示，忽略
  }
}

/** 查询单个种类的名称：本地缓存 → 内置已知 → 随包基线。 */
export function reputationKindName(kind: number): string | undefined {
  const cached = loadReputationKindNames()[kind]
  if (cached) return cached
  const known = KNOWN_REPUTATION_KIND_NAMES[kind]
  if (known) return known
  return baselineKindName(kind)
}

/**
 * 弹窗行文案：已缓存名称显示 `名称（ID）`；负 kind 的 uid 派生个人声望名用查到的用户名拼成
 * `用户{username}({uid})的声望（ID）`；都缺失回退 `声望种类 #ID`。
 */
export function reputationKindLabel(kind: number, name?: string, derivedUsername?: string): string {
  if (name) return `${name}（${kind}）`
  const uid = derivedReputationUid(kind)
  if (uid !== undefined && derivedUsername) {
    const derived = uidDerivedReputationName(kind, derivedUsername)
    if (derived) return `${derived}（${kind}）`
  }
  return `声望种类 #${kind}`
}

export function reputationValueText(value: ReputationValue): string {
  return value === '***' ? '未公开' : String(value)
}
