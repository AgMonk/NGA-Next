/**
 * ForumApi — 收藏版面（ForumApi.md §5 favorList）
 *
 * 契约：nuke.php?__lib=forum_favor2&__act=forum_favor&action=get&__output=11
 * 响应 data 为 [[{id, fid, name, info}]]（收藏夹分组数组的数组）；
 * 收藏普通版面时 info 为空/null；合集收藏项预期含 stid（本版本未观察到）。
 */
import { nukeRequest } from './http'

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
