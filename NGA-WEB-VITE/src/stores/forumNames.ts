/**
 * 版面/合集名称映射（含合集 stid → 名称）
 *
 * 数据源：
 * 1. indexForums（nga_index 接口）版面条目 → fid→name
 * 2. 合集名无批量接口（thread.php?stid=X 的 __F.set_topic_subject 单查），
 *    按需查询并缓存（fetchStidName），见 TopicListView 行级调用
 */
import { ref } from 'vue'
import { flattenEntries, type ForumEntry } from '@/api/resource'
import { threadRequest } from '@/api/http'
import { useForumsIndexStore } from '@/stores/forumsIndex'
import { decodeHtmlEntities } from '@/utils/html'
import { defineStore } from 'pinia'

export const useForumNamesStore = defineStore('forumNames', () => {
  const stidNames = ref<Record<number, string>>({})
  const fidNames = ref<Record<string, string>>({})
  const pending = new Set<number>()

  /** 复用全部版面缓存（forumsIndex store）构建 fid→name 映射 */
  async function ensureLoaded(): Promise<void> {
    const index = useForumsIndexStore()
    await index.fetch()
    if (!fidNames.value || Object.keys(fidNames.value).length === 0) {
      const entries: ForumEntry[] = flattenEntries(index.groups)
      for (const e of entries) {
        fidNames.value[`f${e.fid}`] = e.name
      }
    }
  }

  /** 合集名：缓存命中直接返回；未命中由调用方触发 fetchStidName */
  function stidName(stid?: number): string | undefined {
    return stid ? stidNames.value[stid] : undefined
  }

  function forumName(fid?: number | string): string | undefined {
    return fid !== undefined ? fidNames.value[`f${Number(fid)}`] : undefined
  }

  function setStidName(stid: number, name: string) {
    stidNames.value[stid] = name
  }

  /** 按需查询单个合集名（thread.php?stid=X → __F.set_topic_subject），去重并发 */
  async function fetchStidName(stid: number): Promise<string | undefined> {
    if (stidNames.value[stid]) return stidNames.value[stid]
    if (pending.has(stid)) return undefined
    pending.add(stid)
    try {
      const data = await threadRequest<{ __F?: { name?: string; set_topic_subject?: string } }>({ stid })
      const name = decodeHtmlEntities(data.__F?.set_topic_subject || data.__F?.name)
      if (name) stidNames.value[stid] = name
      return name
    } catch {
      return undefined
    } finally {
      pending.delete(stid)
    }
  }

  return { stidNames, ensureLoaded, stidName, forumName, setStidName, fetchStidName }
})
