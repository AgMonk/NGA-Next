/**
 * ResourceApi — 首页版面入口 indexForums（ResourceApi.md §1）
 *
 * 契约（Kotlin ResourceApi.kt:21-22 + 实测 2026-12-07）：
 * - 数据源：`/static/res/proxy/cache_attach/bbs_index_data.js`（img4 域 proxy 路径，
 *   经部署 nginx 的 /static/res/ 代理；官方 JS 带 `?7<2小时桶>` 缓存戳，可省略）
 * - 响应形态：`window.script_muti_get_var_store=` 包裹的 JSON，data["0"].all 为
 *   分类分组（对象/数组双形态）：{id, name, content} → 子组 {name, content} →
 *   版面项 {fid, name, nameS, info, bit, ...}
 * - bit 位：16=合集（common.js f[4]&16）
 */

export interface ForumEntry {
  fid: number
  stid?: number
  name: string
  nameS?: string
  info?: string
  /** 位标志：16=合集（0x10），其余位见 common.js f[4] 语义 */
  bit?: number
  [k: string]: unknown
}

export interface ForumSubGroup {
  name: string
  forums: ForumEntry[]
}

export interface ForumGroup {
  id: string
  name: string
  subGroups: ForumSubGroup[]
}

const RES_BASE = '/static/res'

function toList(v: unknown): unknown[] {
  if (Array.isArray(v)) return v
  if (v && typeof v === 'object') return Object.values(v)
  return []
}

function parseEntry(raw: unknown): ForumEntry | null {
  if (!raw || typeof raw !== 'object') return null
  const o = raw as Record<string, unknown>
  const fid = Number(o.fid ?? o['0'])
  const name = String(o.name ?? o['1'] ?? '')
  if (!Number.isFinite(fid) || !name) return null
  return {
    fid,
    stid: o.stid !== undefined && o.stid !== null ? Number(o.stid) : undefined,
    name,
    nameS: o.nameS ? String(o.nameS) : undefined,
    info: o.info ? String(o.info) : undefined,
    bit: o.bit !== undefined && o.bit !== null ? Number(o.bit) : undefined,
  }
}

function parseSubGroup(raw: unknown): ForumSubGroup | null {
  if (!raw || typeof raw !== 'object') return null
  const o = raw as Record<string, unknown>
  const name = String(o.name ?? '')
  const forums = toList(o.content)
    .map(parseEntry)
    .filter((e): e is ForumEntry => e !== null)
  if (!forums.length) return null
  return { name, forums }
}

function parseGroup(raw: unknown): ForumGroup | null {
  if (!raw || typeof raw !== 'object') return null
  const o = raw as Record<string, unknown>
  const id = String(o.id ?? '')
  const name = String(o.name ?? '')
  const subGroups = toList(o.content)
    .map(parseSubGroup)
    .filter((s): s is ForumSubGroup => s !== null)
  if (!subGroups.length) return null
  return { id, name, subGroups }
}

/** 拉取并解析全部版面入口数据（含合集条目） */
export async function fetchIndexForums(): Promise<ForumGroup[]> {
  const resp = await fetch(`${RES_BASE}/proxy/cache_attach/bbs_index_data.js`, {
    headers: accountSafeHeader(),
  })
  if (!resp.ok) throw new Error(`HTTP ${resp.status}`)
  const text = await resp.text()
  const json = text.replace(/^[\s\S]*?window\.script_muti_get_var_store\s*=\s*/, '').replace(/;?\s*$/, '')
  const parsed = JSON.parse(json) as Record<string, unknown>
  const data = (parsed.data ?? {}) as Record<string, unknown>
  const body = (data['0'] ?? {}) as Record<string, unknown>
  const groups = toList(body.all)
    .map(parseGroup)
    .filter((g): g is ForumGroup => g !== null)
  if (!groups.length) throw new Error('版面数据为空')
  return groups
}

function accountSafeHeader(): Record<string, string> {
  // 动态导入避免循环依赖：accounts store → http → accounts
  // bbs_index_data.js 为静态资源，通常无需账号 Cookie
  return {}
}

/** 展平全部版面/合集条目（含 fid/stid → name 映射构建） */
export function flattenEntries(groups: ForumGroup[]): ForumEntry[] {
  return groups.flatMap((g) => g.subGroups.flatMap((s) => s.forums))
}
