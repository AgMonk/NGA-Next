/**
 * 站点设置 store
 *
 * 设置按**标签（分区）**组织，当前只有「行为」分区。
 * 每个设置项是一个独立字段，便于后续标签继续追加而不改动既有结构。
 *
 * **持久化**：整体 JSON 存 localStorage（跨会话）；跨标签页通过 `storage` 事件同步
 * （与主题选择同款做法，见 `stores/theme.ts`）。
 *
 * **当前设置项**
 * - `noticeClearMode`：清空提醒消息时的行为
 *   - `local`（默认）：只清本地——记录当前已有消息的最大时间戳，
 *     之后拉取到的消息按该时间戳过滤（`<= 水位` 视为已清空）。
 *   - `remote`：在「清本地」基础上，额外请求服务端清空提醒（`noti del`）。
 */
import { computed, ref } from 'vue'
import { defineStore } from 'pinia'

/** 清空提醒消息的方式 */
export type NoticeClearMode = 'local' | 'remote'

export interface Settings {
  /** 清空提醒消息：只清本地 / 同时清空服务器上的提醒 */
  noticeClearMode: NoticeClearMode
}

const LS_KEY = 'nga-web-vite:settings'

/** 默认设置（「清空提醒消息」默认只清本地，不动服务端数据） */
export const DEFAULT_SETTINGS: Settings = {
  noticeClearMode: 'local',
}

/** 读取已保存的设置（非法值回退默认） */
function load(): Settings {
  try {
    const raw = localStorage.getItem(LS_KEY)
    if (!raw) return { ...DEFAULT_SETTINGS }
    const parsed = JSON.parse(raw) as Partial<Settings>
    return {
      noticeClearMode: parsed?.noticeClearMode === 'remote' ? 'remote' : 'local',
    }
  } catch {
    return { ...DEFAULT_SETTINGS }
  }
}

export const useSettingsStore = defineStore('settings', () => {
  const settings = ref<Settings>(load())

  /** 清空提醒消息时是否同时清空服务端（`remote`） */
  const clearRemoteNotices = computed(() => settings.value.noticeClearMode === 'remote')

  function persist() {
    try {
      localStorage.setItem(LS_KEY, JSON.stringify(settings.value))
    } catch {
      // 存储失败（隐私模式等）时仅本次会话生效
    }
  }

  /** 修改单个设置项 */
  function set<K extends keyof Settings>(key: K, value: Settings[K]) {
    settings.value = { ...settings.value, [key]: value }
    persist()
  }

  /** 恢复默认设置 */
  function reset() {
    settings.value = { ...DEFAULT_SETTINGS }
    persist()
  }

  // 跨标签页同步设置变更
  if (typeof window !== 'undefined') {
    window.addEventListener('storage', (e) => {
      if (e.key !== LS_KEY || !e.newValue) return
      settings.value = load()
    })
  }

  return { settings, clearRemoteNotices, set, reset }
})
