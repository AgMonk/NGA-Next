/**
 * ForumApi — 收藏版面 + 版面搜索
 *
 * favorList（ForumApi.md §5，实测 9.1）：
 *   nuke.php?__lib=forum_favor2&__act=forum_favor&action=get&__output=11
 *   data 为 [[{id, fid, name, info}]]（收藏夹分组数组的数组）。
 *
 * search（ForumApi.md §1，实测 2026-12-08）：
 *   forum.php?key=<KEYWORD>&__output=11
 *   data 为数组（上限 100），每项：fid, stid, name, index, relevance,
 *   descrip, url, parent（嵌套 {fid, name, descrip}）。
 *   空 key 报 2048「关键字过短/长」。
 */

export interface FavorForum {
  /** 收藏项 id（版面=版面 id；合集=合集 id） */
  id: number | string
  /**
   * 版面 id（可负：个人版面 = -uid）。
   *
   * ⚠️ **合集收藏时服务端不返回该字段**（实测 2026-12-09：合集条目为
   * `{id, stid, name}`），故为可选。
   */
  fid?: number | string
  /** 版面名 */
  name: string
  /** 备注（普通版面收藏为空/null） */
  info?: string | null
  /** 合集 stid（仅合集收藏存在；收藏合集时 `fid` 缺失而本字段=合集 id） */
  stid?: number | string
}

export async function fetchFavorForums(): Promise<FavorForum[][]> {
  const data = await nukeRequest<unknown>('forum_favor2', 'forum_favor', { action: 'get' })
  // 服务端可能返回对象键形态（"0": {...}），统一归一为数组的数组
  const groups = Array.isArray(data) ? data : Object.values((data as Record<string, unknown>) ?? {})
  return groups.map((g) =>
    Array.isArray(g)
      ? (g as FavorForum[])
      : (Object.values((g as Record<string, unknown>) ?? {}) as FavorForum[]),
  )
}

export interface ForumSearchItem {
  /**
   * 版面 id。
   *
   * ⚠️ 合集条目的 `fid` 是**父版面 id**、`stid` 才是合集 id
   * （实测 2026-12-09）；部分合集条目也可能没有 `fid`。
   */
  fid?: number
  /** 合集 id（存在即表示该条目是合集，须走 stid 路由） */
  stid?: number
  name: string
  descrip?: string | null
  url?: string
  relevance?: number
  parent?: { fid?: number; name?: string; descrip?: string | null } | null
}

export async function searchForums(key: string): Promise<ForumSearchItem[]> {
  const data = await phpRequest<unknown>('forum.php', { key })
  const items = Array.isArray(data) ? data : Object.values((data as Record<string, unknown>) ?? {})
  return items as ForumSearchItem[]
}

/* ==================== 子版面（ForumApi.md §2/3/4） ====================
 * 列表：thread.php 响应 __F.sub_forums（key 前缀 t=合集），value 数组
 *   [id, name, ?, mirrorId, bit]；bit 位语义（Kotlin ForumStatus）：
 *   2=用户可选择(可配置) 4/128/512=合并显示中 256/1024=已屏蔽 16=合集 32=版面镜像
 * 读取已屏蔽列表：Kotlin blockSubForumList 形态实测 500 不可用（无有效读取契约），
 *   当前合并状态由 bit 推断。
 * 写操作（实测 9.4 有效）：POST nuke.php?__lib=user_option&__act=set&raw=3&add|del=<mirrorId>
 *   body: fid=<主版面>&type=1&info=add_to_block_tids
 */
import { nukeRequest, parseEnvelope, phpRequest, rawRequest } from './http'

export interface SubForumEntry {
  id: number
  name: string
  /** 镜像帖 id：add/del 操作的目标；无此值的子版面不可配置 */
  mirrorId?: number
  bit?: number
  /** key 前缀 t = 合集 */
  isSet: boolean
  /** 当前是否合并显示中（bit & 4|128|512） */
  merged: boolean
  /** 是否可配置（bit & 2 = 用户可选择） */
  selectable: boolean
}

const BIT_SELECTABLE = 2
/** 显示中（合并生效）：官方勾选框只看 bit 4（`common.js:5847`）；取消勾选后服务端置 256（已屏蔽，-4/+256） */
const BIT_MERGED = 4

/** 条目字段取值：数组形态按下标、对象键形态按 "0".."4"（__output=8 为对象键） */
function entryField(v: Record<string, unknown> | unknown[], idx: number): unknown {
  if (Array.isArray(v)) return v[idx]
  return (v as Record<string, unknown>)[String(idx)]
}

export function parseSubForums(raw: unknown): SubForumEntry[] {
  if (!raw || typeof raw !== 'object') return []
  const out: SubForumEntry[] = []
  for (const [key, value] of Object.entries(raw as Record<string, unknown>)) {
    if (!value || typeof value !== 'object') continue
    const v = value as Record<string, unknown> | unknown[]
    const bit = Number(entryField(v, 4) ?? 0)
    const id = Number(entryField(v, 0))
    const name = String(entryField(v, 1) ?? '')
    if (!Number.isFinite(id) || !name) continue
    const mirrorRaw = entryField(v, 3)
    out.push({
      id,
      name,
      mirrorId: mirrorRaw != null && mirrorRaw !== '' && Number(mirrorRaw) ? Number(mirrorRaw) : undefined,
      bit,
      isSet: key.startsWith('t'),
      merged: (bit & BIT_MERGED) !== 0,
      // 官方可配置判据（`common.js:5836`）：bit&2，或 256+512 / 256+1024 同时置位
      selectable: (bit & BIT_SELECTABLE) !== 0 || (bit & 768) === 768 || (bit & 1280) === 1280,
    })
  }
  return out
}

/** 添加子版面屏蔽（取消合并显示，勾选框取消勾选时调用） */
export async function blockSubForumAdd(fid: string | number, mirrorId: number): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'user_option', __act: 'set', raw: 3, add: mirrorId, __output: 11 },
    'POST',
    { fid, type: 1, info: 'add_to_block_tids' },
  )
  const data = parseEnvelope<{ 0?: string }>(payload)
  // `__output=11` 实测返回 {"data":["操作成功 请刷新页面"]}（数组形态）
  return String((data as unknown as unknown[])?.[0] ?? (data as { 0?: string })?.['0'] ?? '操作成功')
}

/** 移除子版面屏蔽（恢复合并显示，勾选框勾选时调用） */
export async function blockSubForumDel(fid: string | number, mirrorId: number): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'user_option', __act: 'set', raw: 3, del: mirrorId, __output: 11 },
    'POST',
    { fid, type: 1, info: 'add_to_block_tids' },
  )
  const data = parseEnvelope<{ 0?: string }>(payload)
  return String((data as unknown as unknown[])?.[0] ?? (data as { 0?: string })?.['0'] ?? '操作成功')
}

export { rawRequest }

/* ==================== 收藏版面（ForumApi.md §6/7，实测 2026-12-08） ====================
 * POST nuke.php?__lib=forum_favor2&__act=forum_favor&__output=3&action=add|del
 *   &fid=<FID>（普通版面）或 &stid=<STID>（合集，实测 stid= 与 fid=t<stid> 双形态均有效）
 * 响应 {"data":["操作成功"]}（script 数组形态）；重复收藏报 error[" 你已经收藏了这个版面"]。
 */

export async function favorAdd(
  target: { fid: string | number } | { stid: string | number },
): Promise<string> {
  const params = { __output: 11, action: 'add', ...target }
  const payload = await rawRequest('nuke.php', { __lib: 'forum_favor2', __act: 'forum_favor', ...params }, 'POST')
  const data = parseEnvelope<{ 0?: string }>(payload)
  return String((data as unknown[])[0] ?? (data as { 0?: string })?.['0'] ?? '操作成功')
}

export async function favorDel(
  target: { fid: string | number } | { stid: string | number },
): Promise<string> {
  const params = { __output: 11, action: 'del', ...target }
  const payload = await rawRequest('nuke.php', { __lib: 'forum_favor2', __act: 'forum_favor', ...params }, 'POST')
  const data = parseEnvelope<{ 0?: string }>(payload)
  return String((data as unknown[])[0] ?? (data as { 0?: string })?.['0'] ?? '操作成功')
}
