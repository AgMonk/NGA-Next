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
import { nukeRequest, phpRequest } from './http'

export interface FavorForum {
  /** 收藏项 id */
  id: number | string
  /** 版面 ID */
  fid: number | string
  /** 版面名 */
  name: string
  /** 备注（普通版面收藏为空/null） */
  info?: string | null
  /** 合集 stid（仅合集收藏预期存在） */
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
  fid: number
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
