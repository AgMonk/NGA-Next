/**
 * 站点设置 store
 *
 * 设置按**标签（分区）**组织：「行为」「界面」两个分区。
 * 每个设置项是一个独立字段，便于后续标签继续追加而不改动既有结构。
 *
 * **持久化**：整体 JSON 存 localStorage（跨会话）；跨标签页通过 `storage` 事件同步
 * （与主题选择同款做法，见 `stores/theme.ts`）。
 *
 * **当前设置项**
 * - `noticeClearMode`（行为）：清空提醒消息时的行为
 *   - `local`（默认）：只清本地——记录当前已有消息的最大时间戳，
 *     之后拉取到的消息按该时间戳过滤（`<= 水位` 视为已清空）。
 *   - `remote`：在「清本地」基础上，额外请求服务端清空提醒（`noti del`）。
 * - `showIpLoc`（行为）：主题详情页是否显示作者 IP 属地
 *   （开启后调 `ucp get` 查询，内存缓存，见 `utils/ipLoc.ts`）。
 * - `avatarDisplay`（界面）：详情页作者头像显示方式
 *   - `square`（默认）：固定 72×72 方形裁切（object-fit: cover）。
 *   - `full`：显示完整图片（保留比例），限制最大宽高。
 *   - `none`：不显示头像（作者列只留用户名等信息）。
 * - `imageMode`（行为）：图片加载方式
 *   - `direct`（默认）：直连图床（`img.nga.cn` / `img4.nga.cn`）。
 *   - `proxy`：走站内同源代理（`/static/attach/`、`/static/res/`）。
 *   两种都只是首选方式，加载失败会自动换另一种重试，见 `utils/imageSource.ts`。
 * - `forumHeaderCollapsed`（界面）：主题列表页「版头主题」折叠框的初始状态
 *   （默认 `true` 折叠；展开后内容为主楼 BBCode）。
 * - `smartPostPrefillOptimize`（行为-发帖与回复）：发帖预填优化，打开回复 / 引用 / 编辑时
 *   自动处理预填正文（长引用折叠、截断折叠替换、回复模板改写），默认关闭。
 * - `smartPostSubmitOptimize`（行为-发帖与回复）：超长正文自动加引用框，去掉回复模板与
 *   引用框后正文仍 ≥250 字时，发送前整体包一层 `[quote]`，默认关闭。
 * - `disabledEmoteGroups`（表情包管理）：按分组禁用表情，key 形如
 *   `official:<组id>`（官方表情）或 `third:<分类>/<分组>`（第三方表情包）。
 *   被禁用的分组不出现在发帖表单的表情弹窗与 `@` / `#` 自动补全里。
 *
 * **不在本 store 的「设置」**：自动签到 / 自动完成任务是**按账号**的开关，存在
 * `stores/accounts.ts` 的账号条目里（`autoCheckIn` / `autoMission`），不使用这里的
 * 全局字段——同一浏览器多账号时每个号可以各自决定是否自动执行。旧版存这里的同名
 * 全局字段由 `accounts.ts` 的 `migrateLegacyAuto` 一次性迁移到账号上。
 */
import { computed, ref } from 'vue'
import { defineStore } from 'pinia'

/** 清空提醒消息的方式 */
export type NoticeClearMode = 'local' | 'remote'

/** 头像显示方式：方形裁切 / 完整图片 / 不显示 */
export type AvatarDisplay = 'square' | 'full' | 'none'

/**
 * 图片加载方式
 * - `direct`（默认）：直连图床（`img.nga.cn` / `img4.nga.cn`）
 * - `proxy`：走站内同源代理（`/static/attach/`、`/static/res/`）
 *
 * 两种方式都只是「首选」，加载失败会自动换另一种重试（见 `utils/imageSource.ts`）。
 */
export type ImageMode = 'direct' | 'proxy'

export interface Settings {
  /** 清空提醒消息：只清本地 / 同时清空服务器上的提醒 */
  noticeClearMode: NoticeClearMode
  /** 主题详情页显示作者 IP 属地（ucp get 查询 + 内存缓存） */
  showIpLoc: boolean
  /** 作者头像显示方式：方形裁切 / 完整图片 / 不显示 */
  avatarDisplay: AvatarDisplay
  /** 主题详情页正文下方显示作者签名（虚线分隔） */
  showSignature: boolean
  /** 图片加载方式：直连图床 / 站内代理 */
  imageMode: ImageMode
  /** 主题列表页版头主题折叠框默认折叠（true）/ 默认展开（false） */
  forumHeaderCollapsed: boolean
  /** 发帖预填优化：打开回复 / 引用 / 编辑时自动处理预填正文 */
  smartPostPrefillOptimize: boolean
  /** 超长正文自动加引用框：发送前把仍超 250 字的正文包一层 `[quote]` */
  smartPostSubmitOptimize: boolean
  /** 禁用的表情分组：`official:<组id>` / `third:<分类>/<分组>` */
  disabledEmoteGroups: string[]
}

const LS_KEY = 'nga-web-vite:settings'

/** 默认设置（「清空提醒消息」默认只清本地，不动服务端数据） */
export const DEFAULT_SETTINGS: Settings = {
  noticeClearMode: 'local',
  showIpLoc: false,
  avatarDisplay: 'square',
  showSignature: false,
  imageMode: 'direct',
  forumHeaderCollapsed: true,
  smartPostPrefillOptimize: false,
  smartPostSubmitOptimize: false,
  disabledEmoteGroups: [],
}

/** 头像显示方式的取值收敛（非法值回退默认 `square`） */
export function normalizeAvatarDisplay(v: unknown): AvatarDisplay {
  return v === 'full' || v === 'none' ? v : 'square'
}

/** 读取已保存的设置（非法值回退默认） */
function load(): Settings {
  try {
    const raw = localStorage.getItem(LS_KEY)
    if (!raw) return { ...DEFAULT_SETTINGS }
    const parsed = JSON.parse(raw) as Partial<Settings>
    return {
      noticeClearMode: parsed?.noticeClearMode === 'remote' ? 'remote' : 'local',
      showIpLoc: parsed?.showIpLoc === true,
      avatarDisplay: normalizeAvatarDisplay(parsed?.avatarDisplay),
      showSignature: parsed?.showSignature === true,
      imageMode: parsed?.imageMode === 'proxy' ? 'proxy' : 'direct',
      forumHeaderCollapsed: parsed?.forumHeaderCollapsed !== false,
      smartPostPrefillOptimize: parsed?.smartPostPrefillOptimize === true,
      smartPostSubmitOptimize: parsed?.smartPostSubmitOptimize === true,
      disabledEmoteGroups: Array.isArray(parsed?.disabledEmoteGroups)
        ? parsed.disabledEmoteGroups.filter((k): k is string => typeof k === 'string' && !!k)
        : [],
    }
  } catch {
    return { ...DEFAULT_SETTINGS }
  }
}

export const useSettingsStore = defineStore('settings', () => {
  const settings = ref<Settings>(load())

  /** 清空提醒消息时是否同时清空服务端（`remote`） */
  const clearRemoteNotices = computed(() => settings.value.noticeClearMode === 'remote')

  /** 详情页是否显示作者 IP 属地 */
  const showIpLoc = computed(() => settings.value.showIpLoc === true)

  /** 详情页作者头像：方形（默认）/ 完整 / 不显示 */
  const avatarDisplay = computed(() => settings.value.avatarDisplay)

  /** 详情页是否显示作者签名 */
  const showSignature = computed(() => settings.value.showSignature === true)

  /** 图片加载方式（直连 / 站内） */
  const imageMode = computed<ImageMode>(() => (settings.value.imageMode === 'proxy' ? 'proxy' : 'direct'))

  /** 主题列表页版头主题折叠框是否默认折叠 */
  const forumHeaderCollapsed = computed(() => settings.value.forumHeaderCollapsed !== false)

  /** 发帖预填优化：打开回复 / 引用 / 编辑时是否自动处理预填正文 */
  const smartPostPrefillOptimize = computed(() => settings.value.smartPostPrefillOptimize === true)

  /** 超长正文自动加引用框：发送前是否自动用 `[quote]` 包住超长正文 */
  const smartPostSubmitOptimize = computed(() => settings.value.smartPostSubmitOptimize === true)

  /** 已禁用的表情分组 key 集合 */
  const disabledEmoteGroups = computed(() => new Set(settings.value.disabledEmoteGroups))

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

  return {
    settings,
    clearRemoteNotices,
    showIpLoc,
    avatarDisplay,
    showSignature,
    imageMode,
    forumHeaderCollapsed,
    smartPostPrefillOptimize,
    smartPostSubmitOptimize,
    disabledEmoteGroups,
    set,
    reset,
  }
})
