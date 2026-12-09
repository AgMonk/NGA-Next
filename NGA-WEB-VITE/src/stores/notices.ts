/**
 * 提醒消息 store —— 本地未读管理 + 后台轮询
 *
 * **为什么未读要本地管**：`noti get_all` 服务端行为是「拉取即已读」——
 * 响应里的 `unread` 拉完就归零、`lasttime` 同步更新（实测 2026-12-09）。
 * 因此「未读」无法从服务端拿到，客户端必须**自己**记录哪些条目已读。
 *
 * **本地状态**：按账号（uid）隔离，存在 localStorage：
 * - `nga-web-vite:notices:<uid>` → 已读条目的 key 集合（数组，存 key 字符串）
 * - 条目 key = `${bit}:${type}:${time}:${tid}:${pid}:${fromUid}`（去重+定位用）
 *
 * **轮询**：后台每 30 秒拉一次 `get_all`（`time_limit=1` 全量），与本地已读集合
 * 做差集得到未读数。轮询只在页面可见时进行（`document.hidden` 时暂停），
 * 避免无谓请求。
 */
import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { allNotices, fetchNotices, type NoticeData, type NoticeItem } from '@/api/notice'
import { useAccountsStore } from '@/stores/accounts'

/** 轮询间隔（毫秒） */
export const POLL_INTERVAL = 30_000

const LS_PREFIX = 'nga-web-vite:notices:'

/**
 * 条目唯一 key。
 * 组合 bit（分组）+ type + time + tid + pid + fromUid，
 * 保证同一条通知在多次拉取中稳定识别（服务端条目字段无 id）。
 */
export function noticeKey(item: NoticeItem): string {
  return [item.bit, item.type, item.time ?? 0, item.tid ?? 0, item.pid ?? 0, item.fromUid ?? 0].join(':')
}

/** 读取某账号的已读 key 集合 */
function loadReadKeys(uid: string): Set<string> {
  try {
    const raw = localStorage.getItem(LS_PREFIX + uid)
    if (!raw) return new Set()
    const arr = JSON.parse(raw)
    return Array.isArray(arr) ? new Set(arr.map(String)) : new Set()
  } catch {
    return new Set()
  }
}

/** 保存某账号的已读 key 集合 */
function saveReadKeys(uid: string, keys: Set<string>) {
  try {
    // 只保留最近 500 条，避免无限增长
    const arr = [...keys].slice(-500)
    localStorage.setItem(LS_PREFIX + uid, JSON.stringify(arr))
  } catch {
    // 存储失败（隐私模式等）时忽略：未读数退化为「本次会话内已读」
  }
}

export const useNoticesStore = defineStore('notices', () => {
  const accounts = useAccountsStore()

  /** 最近一次拉取的完整数据（按账号隔离） */
  const byAccount = ref<Record<string, NoticeData>>({})
  /** 已读 key 集合（按账号隔离） */
  const readKeys = ref<Record<string, Set<string>>>({})
  const loading = ref(false)
  const error = ref('')
  /** 上次拉取时间戳 */
  const lastFetchedAt = ref(0)

  let timer: ReturnType<typeof setInterval> | null = null

  function uid(): string {
    return accounts.activeUid
  }

  function keysOf(id: string): Set<string> {
    if (!readKeys.value[id]) readKeys.value[id] = loadReadKeys(id)
    return readKeys.value[id]
  }

  /** 当前账号的全部条目（时间倒序） */
  const items = computed<NoticeItem[]>(() => {
    const d = byAccount.value[uid()]
    return d ? allNotices(d) : []
  })

  /** 当前账号的未读条目 */
  const unreadItems = computed<NoticeItem[]>(() => {
    const keys = keysOf(uid())
    return items.value.filter((i) => !keys.has(noticeKey(i)))
  })

  /** 未读数（导航栏入口显隐依据） */
  const unreadCount = computed(() => unreadItems.value.length)

  /** 拉取提醒消息（全量） */
  async function fetch(force = false): Promise<void> {
    const id = uid()
    if (!id) return
    if (loading.value) return
    if (byAccount.value[id] && !force) return
    loading.value = true
    error.value = ''
    try {
      byAccount.value = { ...byAccount.value, [id]: await fetchNotices(1) }
      lastFetchedAt.value = Date.now()
    } catch (e) {
      error.value = e instanceof Error ? e.message : String(e)
    } finally {
      loading.value = false
    }
  }

  /** 强制刷新（忽略缓存） */
  async function refresh(): Promise<void> {
    await fetch(true)
  }

  /** 标记单条为已读 */
  function markRead(item: NoticeItem) {
    const id = uid()
    if (!id) return
    const keys = keysOf(id)
    keys.add(noticeKey(item))
    readKeys.value = { ...readKeys.value, [id]: new Set(keys) }
    saveReadKeys(id, keys)
  }

  /** 一键全部已读 */
  function markAllRead() {
    const id = uid()
    if (!id) return
    const keys = keysOf(id)
    for (const i of items.value) keys.add(noticeKey(i))
    readKeys.value = { ...readKeys.value, [id]: new Set(keys) }
    saveReadKeys(id, keys)
  }

  /** 账号切换时清空缓存（各账号数据独立） */
  function drop(uidToDrop: string) {
    const next = { ...byAccount.value }
    delete next[uidToDrop]
    byAccount.value = next
    const keys = { ...readKeys.value }
    delete keys[uidToDrop]
    readKeys.value = keys
  }

  /**
   * 启动后台轮询（每 30 秒一次）。
   * 页面隐藏（切到别的标签页）时跳过本次请求，可见时立即补一次。
   */
  function startPolling() {
    stopPolling()
    const tick = async () => {
      if (typeof document !== 'undefined' && document.hidden) return
      await fetch(true)
    }
    timer = setInterval(() => {
      void tick()
    }, POLL_INTERVAL)
    // 首次立即拉取一次
    void tick()
  }

  function stopPolling() {
    if (timer) {
      clearInterval(timer)
      timer = null
    }
  }

  return {
    byAccount,
    items,
    unreadItems,
    unreadCount,
    loading,
    error,
    lastFetchedAt,
    fetch,
    refresh,
    markRead,
    markAllRead,
    drop,
    startPolling,
    stopPolling,
  }
})
