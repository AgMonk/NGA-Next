/**
 * 收藏版面缓存（按账号隔离，内存级）
 *
 * favorList 数据随账号不同（收藏是账号维度），缓存键为 uid；
 * 切换账号读取各自缓存，fetch(force=true) 强制刷新当前账号数据。
 */
import { ref, watch } from 'vue'
import { fetchFavorForums as apiFetch, type FavorForum } from '@/api/forum'
import { useAccountsStore } from '@/stores/accounts'
import { defineStore } from 'pinia'

export const useFavorForumsStore = defineStore('favorForums', () => {
  /** uid → 收藏分组 */
  const byAccount = ref<Record<string, FavorForum[][]>>({})
  const loading = ref(false)
  const error = ref('')
  let inflight: Promise<void> | null = null

  function cached(uid?: string): FavorForum[][] | undefined {
    return uid ? byAccount.value[uid] : undefined
  }

  /**
   * 当前账号是否已收藏某版面/合集（基于缓存判定；缓存未加载返回 undefined）。
   *
   * 收藏接口的条目形态（实测 2026-12-09）：
   * - 版面：`fid`=版面 id、`stid` 缺失
   * - 合集：`fid` **缺失**、`stid`=合集 id
   * 故判定须分别比对，合集条目的 `String(f.fid)` 会得到 "undefined"，
   * 不能直接参与等值比较。
   */
  function isFavored(uid: string | undefined, fid: number | string): boolean | undefined {
    const groups = cached(uid)
    if (!groups) return undefined
    const key = String(fid)
    if (!key || key === 'undefined') return undefined
    return groups.some((g) =>
      g.some(
        (f) =>
          (f.fid !== undefined && f.fid !== null && String(f.fid) === key) ||
          (f.stid !== undefined && f.stid !== null && String(f.stid) === key),
      ),
    )
  }

  /** 变更后使缓存失效（下次进入页面重新拉取） */
  function invalidate(uid?: string) {
    if (uid) delete byAccount.value[uid]
    else byAccount.value = {}
  }

  async function fetch(force = false): Promise<void> {
    const accounts = useAccountsStore()
    const uid = accounts.activeUid
    console.log('[favor] fetch uid=', uid, 'force=', force, 'hasCache=', !!byAccount.value[uid])
    if (!uid) {
      error.value = '请先在右上角导入账号 Cookie'
      return
    }
    if (loading.value) return inflight ?? Promise.resolve()
    if (byAccount.value[uid] && !force) return
    loading.value = true
    error.value = ''
    inflight = apiFetch()
      .then((groups) => {
        byAccount.value[uid] = groups
      })
      .catch((e) => {
        error.value = e instanceof Error ? e.message : String(e)
      })
      .finally(() => {
        loading.value = false
        inflight = null
      })
    return inflight
  }

  /** 账号删除时清理其缓存 */
  function drop(uid: string) {
    delete byAccount.value[uid]
  }

  /**
   * 账号被删除（含**其他标签页**删除，凭据列表跨标签页共享）时清理其缓存。
   *
   * 缓存是内存级、按 uid 隔离的；账号消失后其缓存不再有主，
   * 故按「账号列表中已消失的 uid」清理，避免残留占用内存。
   */
  watch(
    () => useAccountsStore().accounts.map((a) => a.uid),
    (uids) => {
      const alive = new Set(uids)
      for (const uid of Object.keys(byAccount.value)) {
        if (!alive.has(uid)) drop(uid)
      }
    },
  )

  return { byAccount, loading, error, cached, isFavored, invalidate, fetch, drop }
})
