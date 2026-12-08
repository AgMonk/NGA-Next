/**
 * 全部版面缓存（indexForums，内存级全局缓存）
 *
 * 数据不随账号变化（版面树为站点级数据），一次拉取全应用共享；
 * fetch(force=true) 强制刷新。
 */
import { ref } from 'vue'
import { fetchIndexForums, type ForumGroup } from '@/api/resource'
import { defineStore } from 'pinia'

export const useForumsIndexStore = defineStore('forumsIndex', () => {
  const groups = ref<ForumGroup[]>([])
  const loaded = ref(false)
  const loading = ref(false)
  const error = ref('')
  let inflight: Promise<void> | null = null

  async function fetch(force = false): Promise<void> {
    if (loading.value) return inflight ?? Promise.resolve()
    if (loaded.value && !force) return
    loading.value = true
    error.value = ''
    inflight = fetchIndexForums()
      .then((g) => {
        groups.value = g
        loaded.value = true
      })
      .catch((e) => {
        error.value = e instanceof Error ? e.message : String(e)
        if (!loaded.value) loaded.value = false
      })
      .finally(() => {
        loading.value = false
        inflight = null
      })
    return inflight
  }

  return { groups, loaded, loading, error, fetch }
})
