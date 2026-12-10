/**
 * 收藏夹列表缓存（按账号隔离，内存级）
 *
 * 收藏夹属于账号私有数据（`list_folder` 带 Cookie 鉴权），故缓存键为 uid：
 * 切账号读各自缓存，`fetch(force=true)` 强制刷新当前账号。
 *
 * 与 `stores/favorForums.ts`（收藏**版面**）同构，但两者数据源不同：
 * 本 store 管 `topic_favor_v2 list_folder`（主题收藏夹），互不影响。
 */
import { ref, watch } from 'vue'
import { defineStore } from 'pinia'
import { fetchFavorFolders, type FavorFolder } from '@/api/favor'
import { useAccountsStore } from '@/stores/accounts'

export const useFavorFoldersStore = defineStore('favorFolders', () => {
  /** uid → 收藏夹列表 */
  const byAccount = ref<Record<string, FavorFolder[]>>({})
  const loading = ref(false)
  const error = ref('')
  let inflight: Promise<void> | null = null

  function cached(uid?: string): FavorFolder[] | undefined {
    return uid ? byAccount.value[uid] : undefined
  }

  /**
   * 默认收藏夹：`type & 2` 的夹（`default:1`）优先，否则取列表首个。
   *
   * 服务端保证任一时刻只有一个默认夹（改默认会转移标记，见 FavorApi 9.9 节），
   * 但缓存未加载或默认标记缺失时仍需稳定回退，避免「收藏」弹窗无可选项。
   */
  function defaultFolder(uid?: string): FavorFolder | undefined {
    const list = cached(uid)
    if (!list?.length) return undefined
    return list.find((f) => (f.type & 2) === 2) ?? list[0]
  }

  /** 变更后使缓存失效（下次读取重新拉取） */
  function invalidate(uid?: string) {
    if (uid) delete byAccount.value[uid]
    else byAccount.value = {}
  }

  async function fetch(force = false): Promise<void> {
    const accounts = useAccountsStore()
    const uid = accounts.activeUid
    if (!uid) {
      error.value = '请先在右上角导入账号 Cookie'
      return
    }
    if (loading.value) return inflight ?? Promise.resolve()
    if (byAccount.value[uid] && !force) return
    loading.value = true
    error.value = ''
    inflight = fetchFavorFolders(1)
      .then((res) => {
        byAccount.value[uid] = res.folders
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

  // 账号消失（含其他标签页删除，凭据列表跨标签页共享）时其缓存不再有主，一并清理
  watch(
    () => useAccountsStore().accounts.map((a) => a.uid),
    (uids) => {
      const alive = new Set(uids)
      for (const uid of Object.keys(byAccount.value)) {
        if (!alive.has(uid)) drop(uid)
      }
    },
  )

  return { byAccount, loading, error, cached, defaultFolder, invalidate, fetch, drop }
})
