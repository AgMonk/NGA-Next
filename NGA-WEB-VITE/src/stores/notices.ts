/**
 * 提醒消息 store —— 本地未读管理 + 后台轮询
 *
 * **为什么未读要本地管**：`noti get_all` 服务端行为是「拉取即已读」——
 * 响应里的 `unread` 拉完就归零、`lasttime` 同步更新（实测 2026-12-09）。
 * 因此「未读」无法从服务端拿到，客户端必须**自己**记录哪些条目已读。
 *
 * **本地状态**：按账号（uid）隔离，存在 localStorage：
 * - `nga-web-vite:notices:<uid>` → 已读条目表 `{ key: 排序权重 }`
 *   - `key` = 条目唯一标识（见 `noticeKey`）
 *   - `排序权重` = 该条消息的时间戳（`item.time`），用于**按消息新旧**排序与裁剪
 * - 服务端条目无 id，故 key 用 `bit+type+time+tid+pid+fromUid` 组合。
 *
 * **上限裁剪**：已读记录上限 `MAX_READ_KEYS`（500）。超出时**丢弃权重最小（消息最旧）
 * 的记录**——旧消息早已滚出服务端返回窗口，其已读标记失去意义；而最新消息的标记
 * 必须保留，否则裁剪后会「假未读」。
 *
 * **轮询**：后台每 30 秒拉一次 `get_all`（`time_limit=1` 全量），与本地已读集合
 * 做差集得到未读数。轮询只在页面可见时进行（`document.hidden` 时暂停），
 * 避免无谓请求。
 */
import { computed, ref, watch } from 'vue'
import { defineStore } from 'pinia'
import { allNotices, fetchNotices, type NoticeData, type NoticeItem } from '@/api/notice'
import { useAccountsStore } from '@/stores/accounts'

/** 轮询间隔（毫秒） */
export const POLL_INTERVAL = 30_000

/** 已读记录上限（超出后丢弃消息最旧的记录） */
export const MAX_READ_KEYS = 500

const LS_PREFIX = 'nga-web-vite:notices:'

/**
 * 条目唯一 key。
 * 组合 bit（分组）+ type + time + tid + pid + fromUid，
 * 保证同一条通知在多次拉取中稳定识别（服务端条目字段无 id）。
 */
export function noticeKey(item: NoticeItem): string {
  return [item.bit, item.type, item.time ?? 0, item.tid ?? 0, item.pid ?? 0, item.fromUid ?? 0].join(':')
}

/**
 * 读取某账号的已读记录：`key → 排序权重（消息时间戳）`。
 *
 * 兼容旧格式（纯 key 数组）：按数组顺序赋递减权重，保持「写入顺序即最新在前」的语义。
 */
function loadReadMap(uid: string): Map<string, number> {
  const map = new Map<string, number>()
  try {
    const raw = localStorage.getItem(LS_PREFIX + uid)
    if (!raw) return map
    const parsed = JSON.parse(raw)
    if (Array.isArray(parsed)) {
      const n = parsed.length
      parsed.forEach((k, i) => map.set(String(k), n - i))
    } else if (parsed && typeof parsed === 'object') {
      for (const [k, v] of Object.entries(parsed)) map.set(k, Number(v) || 0)
    }
  } catch {
    // 解析失败：按空处理（所有条目视为未读）
  }
  return map
}

/**
 * 保存某账号的已读记录：按权重降序（消息最新在前）保留前 `MAX_READ_KEYS` 条。
 *
 * ⚠️ 必须**保留权重最大的**（即最新的）——早期实现用 `slice(-500)` 截断数组末尾，
 * 而写入顺序是「最新在前」，导致被丢弃的恰是最新消息的标记，裁剪后它们会假性变回未读。
 */
function saveReadMap(uid: string, map: Map<string, number>) {
  try {
    const kept = trimReadMap(map)
    localStorage.setItem(LS_PREFIX + uid, JSON.stringify(Object.fromEntries(kept)))
  } catch {
    // 存储失败（隐私模式等）时忽略：未读数退化为「本次会话内已读」
  }
}

/** 裁剪已读记录：按权重降序保留前 `MAX_READ_KEYS` 条（权重小 = 消息旧 = 先丢） */
function trimReadMap(map: Map<string, number>): Map<string, number> {
  if (map.size <= MAX_READ_KEYS) return map
  const entries = [...map.entries()].sort((a, b) => b[1] - a[1]).slice(0, MAX_READ_KEYS)
  return new Map(entries)
}

export const useNoticesStore = defineStore('notices', () => {
  const accounts = useAccountsStore()

  /** 最近一次拉取的完整数据（按账号隔离） */
  const byAccount = ref<Record<string, NoticeData>>({})
  /** 已读记录表（按账号隔离）：key → 排序权重 */
  const readKeys = ref<Record<string, Map<string, number>>>({})
  const loading = ref(false)
  const error = ref('')
  /** 上次拉取时间戳 */
  const lastFetchedAt = ref(0)

  let timer: ReturnType<typeof setInterval> | null = null

  function uid(): string {
    return accounts.activeUid
  }

  /** 确保某账号的已读记录已载入内存（幂等） */
  function ensureLoaded(id: string): Map<string, number> {
    if (!readKeys.value[id]) readKeys.value[id] = loadReadMap(id)
    return readKeys.value[id]
  }

  /** 当前账号的全部条目（时间倒序） */
  const items = computed<NoticeItem[]>(() => {
    const d = byAccount.value[uid()]
    return d ? allNotices(d) : []
  })

  /** 当前账号的未读条目 */
  const unreadItems = computed<NoticeItem[]>(() => {
    const keys = readKeys.value[uid()]
    if (!keys) return items.value
    return items.value.filter((i) => !keys.has(noticeKey(i)))
  })

  /** 未读数（导航栏入口显隐依据） */
  const unreadCount = computed(() => unreadItems.value.length)

  /** 某条是否已读 */
  function isRead(item: NoticeItem): boolean {
    const id = uid()
    if (!id) return false
    const keys = readKeys.value[id]
    return keys ? keys.has(noticeKey(item)) : false
  }

  /** 拉取提醒消息（全量） */
  async function fetch(force = false): Promise<void> {
    const id = uid()
    if (!id) return
    ensureLoaded(id)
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

  /** 标记单条为已读（点条目即调用） */
  function markRead(item: NoticeItem) {
    const id = uid()
    if (!id) return
    const keys = ensureLoaded(id)
    // 权重取消息时间戳：标记即写入，重复标记不改变权重
    keys.set(noticeKey(item), item.time ?? 0)
    const trimmed = trimReadMap(keys)
    readKeys.value = { ...readKeys.value, [id]: trimmed }
    saveReadMap(id, trimmed)
  }

  /** 一键全部已读 */
  function markAllRead() {
    const id = uid()
    if (!id) return
    const keys = ensureLoaded(id)
    for (const i of items.value) keys.set(noticeKey(i), i.time ?? 0)
    const trimmed = trimReadMap(keys)
    readKeys.value = { ...readKeys.value, [id]: trimmed }
    saveReadMap(id, trimmed)
  }

  /** 账号切换时清空缓存（各账号数据独立） */
  function drop(uidToDrop: string) {
    const next = { ...byAccount.value }
    delete next[uidToDrop]
    byAccount.value = next
    const keys = { ...readKeys.value }
    delete keys[uidToDrop]
    readKeys.value = keys
    // 同步清理持久化记录，避免该账号重新导入时旧已读标记被读回
    try {
      localStorage.removeItem(LS_PREFIX + uidToDrop)
    } catch {
      // 存储不可用时忽略
    }
  }

  /**
   * 跨标签页同步：其他标签页改动已读记录时，本页重新载入。
   *
   * `storage` 事件只在**其他**标签页写入时触发（当前页写入不触发），
   * 故需在事件里重新读取 localStorage 并替换内存状态。
   */
  function onStorage(e: StorageEvent) {
    if (e.key === null) {
      // localStorage.clear()：清空所有账号的已读记录
      readKeys.value = {}
      return
    }
    if (!e.key.startsWith(LS_PREFIX)) return
    const id = e.key.slice(LS_PREFIX.length)
    readKeys.value = { ...readKeys.value, [id]: loadReadMap(id) }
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

  // 跨标签页同步已读状态（其他标签页标记已读时，本页角标与按钮组数字立即更新）
  if (typeof window !== 'undefined') {
    window.addEventListener('storage', onStorage)
  }

  // 账号切换：载入该账号的已读记录（否则未读数会短暂按「全部未读」计算）
  watch(
    () => accounts.activeUid,
    (id) => {
      if (id) ensureLoaded(id)
    },
    { immediate: true },
  )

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
    isRead,
    markRead,
    markAllRead,
    drop,
    startPolling,
    stopPolling,
    /** 解除跨标签页同步监听（store 卸载时调用） */
    disposeStorageListener() {
      if (typeof window !== 'undefined') {
        window.removeEventListener('storage', onStorage)
      }
    },
  }
})
