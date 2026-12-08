/**
 * 版面/合集名称映射（含合集 stid → 名称）
 *
 * 数据源：indexForums（bbs_index_data.js）全部版面与合集条目。
 * 用途：主题列表行的 topic_misc._STID 查询所属合集名（替代"合集"占位）。
 */
import { flattenEntries, fetchIndexForums, type ForumEntry } from '@/api/resource'
import { defineStore } from 'pinia'

export const useForumNamesStore = defineStore('forumNames', () => {
  const nameMap = new Map<string, string>()
  let loaded: Promise<void> | null = null

  async function ensureLoaded(): Promise<void> {
    if (!loaded) {
      loaded = fetchIndexForums()
        .then((groups) => {
          const entries: ForumEntry[] = flattenEntries(groups)
          for (const e of entries) {
            // 合集条目（bit&16）：fid 即 stid，同时写入 s<stid> 键供合集名查询
            if (e.bit && e.bit & 16) nameMap.set(`s${e.stid ?? e.fid}`, e.name)
            else if (e.stid) nameMap.set(`s${e.stid}`, e.name)
            nameMap.set(`f${e.fid}`, e.name)
          }
        })
        .catch(() => {
          loaded = null // 失败允许重试
        })
    }
    return loaded
  }

  /** 合集名：按 stid 查；无数据返回 undefined */
  function stidName(stid?: number): string | undefined {
    return stid ? nameMap.get(`s${stid}`) : undefined
  }

  function forumName(fid?: number | string): string | undefined {
    return fid !== undefined ? nameMap.get(`f${Number(fid)}`) : undefined
  }

  return { ensureLoaded, stidName, forumName }
})
