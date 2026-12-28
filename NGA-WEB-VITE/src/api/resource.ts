/**
 * ResourceApi — 首页版面入口 indexForums（ResourceApi.md §1）
 *
 * 数据源（实测 2026-12-08）：
 * - 主：`nuke.php?__lib=nga_index&__act=get_all_forums&__output=1`（bbs 域，官方 JS
 *   commonSpec.js:357 注释行保留的服务端接口，转发端点可达，约 42KB）
 * - 降级：`/static/res/proxy/cache_attach/bbs_index_data.js`（img4 域静态文件）
 * 响应形态：`window.script_muti_get_var_store=` 包裹 JSON，data["0"].all 为分类分组
 * （对象/数组双形态）：{id, name, content} → 子组 {content}（实测无 name 键）→
 * 版面项 {fid, name, info, nameS, bit}；bit&16=合集（合集条目 fid 即 stid）。
 */
import { nukeRequest } from './http'

export interface ForumEntry {
  /** 版面 id（合集条目可能缺失，仅有 stid） */
  fid?: number
  /** 合集 id（存在即表示该条目是合集） */
  stid?: number
  name: string
  nameS?: string
  info?: string
  /**
   * 位标志（其余位见 common.js f[4] 语义）。
   *
   * ⚠️ 实测 2026-12-09：合集条目**不带 `bit` 字段**（162 条 bit 缺失、
   * 284 条合集全部无 bit），故不能用 `bit & 16` 判定合集——
   * 判据只能是 `stid` 是否存在。
   */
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

function toList(v: unknown): unknown[] {
  if (Array.isArray(v)) return v
  if (v && typeof v === 'object') return Object.values(v)
  return []
}

function parseEntry(raw: unknown): ForumEntry | null {
  if (!raw || typeof raw !== 'object') return null
  const o = raw as Record<string, unknown>
  const fidRaw = o.fid ?? o['0']
  const stidRaw = o.stid
  const fid = fidRaw === undefined || fidRaw === null ? undefined : Number(fidRaw)
  const stid = stidRaw === undefined || stidRaw === null ? undefined : Number(stidRaw)
  const name = String(o.name ?? o['1'] ?? '')
  // 合集条目可能只有 stid 没有 fid（实测 2026-12-09：`{stid, name}`），
  // 此时不能因 fid 缺失而丢弃该条目。
  const hasFid = fid !== undefined && Number.isFinite(fid)
  const hasStid = stid !== undefined && Number.isFinite(stid)
  if (!name || (!hasFid && !hasStid)) return null
  return {
    fid: hasFid ? fid : undefined,
    stid: hasStid ? stid : undefined,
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

function parseAll(raw: unknown): ForumGroup[] {
  return toList(raw)
    .map(parseGroup)
    .filter((g): g is ForumGroup => g !== null)
}

async function fetchViaNuke(): Promise<ForumGroup[]> {
  // parseEnvelope 剥一层 data 信封 → 返回 {"0": {all}}
  const parsed = await nukeRequest<Record<string, unknown>>(
    'nga_index',
    'get_all_forums',
    { __output: 1 },
  )
  const body = (parsed?.['0'] ?? {}) as Record<string, unknown>
  const groups = parseAll(body.all)
  if (!groups.length) throw new Error('版面数据为空')
  return groups
}

async function fetchViaStatic(): Promise<ForumGroup[]> {
  const resp = await fetch('/static/res/proxy/cache_attach/bbs_index_data.js')
  if (!resp.ok) throw new Error(`HTTP ${resp.status}`)
  const text = await resp.text()
  const json = text.replace(/^[\s\S]*?window\.script_muti_get_var_store\s*=\s*/, '').replace(/;?\s*$/, '')
  const parsed = JSON.parse(json) as Record<string, unknown>
  const data = (parsed.data ?? {}) as Record<string, unknown>
  const body = (data['0'] ?? {}) as Record<string, unknown>
  const groups = parseAll(body.all)
  if (!groups.length) throw new Error('版面数据为空')
  return groups
}

/** 拉取并解析全部版面入口数据（含合集条目）：nuke 接口优先，静态文件降级 */
export async function fetchIndexForums(): Promise<ForumGroup[]> {
  try {
    return await fetchViaNuke()
  } catch {
    return fetchViaStatic()
  }
}

/** 展平全部版面/合集条目（含 fid/stid → name 映射构建） */
export function flattenEntries(groups: ForumGroup[]): ForumEntry[] {
  return groups.flatMap((g) => g.subGroups.flatMap((s) => s.forums))
}
