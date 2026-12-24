<script setup lang="ts">
/**
 * 设置页
 *
 * 按**标签（分区）**组织设置项：
 * - 「行为」：**清空提醒消息的方式**、主题内 IP 属地、图片加载，以及「发帖与回复」分组下的
 *   发帖预填优化 / 超长正文自动加引用框。
 *   - 只清本地（默认）：记录当前已有消息的最大时间戳，之后拉取到的消息按该
 *     时间戳过滤（`<= 水位` 视为已清空）；服务端数据保留不动。
 *   - 清空远程：在「清本地」基础上，额外请求服务端清空提醒（`noti del`，
 *     不可逆）。
 * - 「隐私」：屏蔽关键词与屏蔽用户（`ucp get/set_block_word` 第二/三行）及私信黑名单
 *   （`message list/add/del_block`），均按生效账号读取，写操作二次确认。
 *
 * 行为设置项存于 `src/stores/settings.ts`（localStorage 持久化，跨标签页同步）；
 * 隐私名单是服务端数据，按账号实时拉取、不落本地缓存。
 */
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  useSettingsStore,
  normalizeAvatarDisplay,
  type AvatarDisplay,
  type ImageMode,
  type NoticeClearMode,
} from '@/stores/settings'
import { useAccountsStore } from '@/stores/accounts'
import { useThemeStore } from '@/stores/theme'
import { useBlockFilterStore } from '@/stores/blockFilter'
import { OFFICIAL_PALETTES } from '@/styles/themes'
import { resolveUidByUsername } from '@/api/user'
import {
  fetchBlockConfig,
  setBlockConfig,
  fetchPmBlacklist,
  pmBlacklistAdd,
  pmBlacklistDel,
  type BlockConfig,
  type PmBlockedUser,
} from '@/api/privacy'
import { fetchThirdPartyEmoteCategories, type ThirdPartyEmoteCategory } from '@/api/thirdPartyEmote'
import { SMILE_GROUPS } from '@/utils/smiles-data'
import { displaySrc, displaySrcList } from '@/utils/imageSource'
import { absorbBlockNames, getBlockName, rememberBlockName } from '@/utils/blockNames'

const settings = useSettingsStore()
const accounts = useAccountsStore()
const themeStore = useThemeStore()
const router = useRouter()
const route = useRoute()
/** 本地屏蔽（关键词/屏蔽用户）的展示层过滤开关 */
const blockFilter = useBlockFilterStore()

/** 界面主题：与右上角主题菜单共用 store，选择即生效并写入 localStorage */
function onThemeChange(v: string | number | boolean | undefined) {
  if (typeof v === 'string') themeStore.setTheme(v)
}

/** 当前标签（支持 `?tab=privacy` / `?tab=emote` 直达，列表页「规则」按钮据此跳转） */
const activeTab = ref(['behavior', 'appearance', 'emote', 'privacy'].includes(String(route.query.tab ?? ''))
  ? String(route.query.tab)
  : 'behavior')

/**
 * 清空提醒消息方式（与 store 双向绑定）。
 *
 * 写成 computed 而非 `v-model` 直连 store：单选组回传的是宽类型
 * （`string | number | boolean | undefined`），在此收窄为受控取值。
 */
const clearMode = computed<NoticeClearMode>({
  get: () => settings.settings.noticeClearMode,
  set: (v) => {
    const mode: NoticeClearMode = v === 'remote' ? 'remote' : 'local'
    settings.set('noticeClearMode', mode)
    ElMessage.success(mode === 'remote' ? '清空提醒消息时将同时清空服务器上的提醒' : '清空提醒消息时只清本地')
  },
})

/** 主题详情页是否显示作者 IP 属地（ucp get 查询，内存缓存 + 串行限流） */
const showIpLoc = computed<boolean>({
  get: () => settings.settings.showIpLoc,
  set: (v) => {
    settings.set('showIpLoc', v === true)
    ElMessage.success(v ? '主题内将显示作者 IP 属地（ucp get 串行查询，内存缓存）' : '主题内不再显示作者 IP 属地')
  },
})

/** 作者头像显示方式：方形裁切 / 完整图片 / 不显示 */
const avatarDisplay = computed<AvatarDisplay>({
  get: () => settings.settings.avatarDisplay,
  set: (v) => {
    settings.set('avatarDisplay', normalizeAvatarDisplay(v))
  },
})

/** 主题详情页是否显示作者签名（正文下方，虚线分隔） */
const showSignature = computed<boolean>({
  get: () => settings.settings.showSignature,
  set: (v) => {
    settings.set('showSignature', v === true)
  },
})

/**
 * 图片加载方式：直连图床 / 站内代理。
 *
 * 只是「首选」——任一方式加载失败会自动换另一种重试（`utils/imageSource.ts`），
 * 所以切换后无需刷新页面，已渲染的图片会按新方式重新取。
 */
const imageMode = computed<ImageMode>({
  get: () => settings.settings.imageMode,
  set: (v) => {
    settings.set('imageMode', v === 'proxy' ? 'proxy' : 'direct')
    ElMessage.success(v === 'proxy' ? '图片将优先走站内代理加载' : '图片将优先直连图床加载')
  },
})

/** 主题列表页版头主题折叠框：默认折叠（true）/ 默认展开（false） */
const forumHeaderCollapsed = computed<boolean>({
  get: () => settings.settings.forumHeaderCollapsed !== false,
  set: (v) => {
    settings.set('forumHeaderCollapsed', v === true)
    ElMessage.success(v ? '版头主题默认折叠' : '版头主题默认展开')
  },
})

/** 发帖预填优化：打开回复 / 引用 / 编辑时自动处理预填正文 */
const smartPostPrefillOptimize = computed<boolean>({
  get: () => settings.settings.smartPostPrefillOptimize === true,
  set: (v) => {
    settings.set('smartPostPrefillOptimize', v === true)
    ElMessage.success(v ? '打开回复 / 引用 / 编辑时将自动处理预填正文' : '已关闭发帖预填优化')
  },
})

/** 超长正文自动加引用框：发送前自动用 `[quote]` 包住超长正文 */
const smartPostSubmitOptimize = computed<boolean>({
  get: () => settings.settings.smartPostSubmitOptimize === true,
  set: (v) => {
    settings.set('smartPostSubmitOptimize', v === true)
    ElMessage.success(v ? '超长正文发送前将自动加引用框' : '已关闭超长正文自动加引用框')
  },
})

/* ── 表情包管理（表情设置标签）────────────────────────────
 * 官方表情来自静态 SMILE_GROUPS，第三方表情来自 gitee nga-common-asset。
 * 禁用状态只写本地设置，key：`official:<组id>` / `third:<分类>/<分组>`，
 * 发帖表单的弹窗与 `@` / `#` 自动补全会同步过滤。
 */
interface ManageEmoteItem {
  img: string
  name?: string
}

interface ManageEmoteGroup {
  key: string
  kind: 'official' | 'third'
  category: string
  name: string
  author: string
  items: ManageEmoteItem[]
}

const emoteCats = ref<ThirdPartyEmoteCategory[]>()
const emoteLoading = ref(false)
const emoteError = ref('')
/** 已展开预览的分组 key（默认不渲染图片，避免一次挂上千张缩略图） */
const expandedEmoteGroups = ref<Set<string>>(new Set())

function loadEmotes(force = false) {
  if (emoteLoading.value || (emoteCats.value && !force)) return
  emoteLoading.value = true
  emoteError.value = ''
  fetchThirdPartyEmoteCategories()
    .then((cats) => {
      emoteCats.value = cats
    })
    .catch((e) => {
      emoteError.value = errText(e)
    })
    .finally(() => {
      emoteLoading.value = false
    })
}

const emoteGroups = computed<ManageEmoteGroup[]>(() => {
  const official: ManageEmoteGroup[] = Object.entries(SMILE_GROUPS).map(([id, g]) => ({
    key: `official:${id}`,
    kind: 'official',
    category: '官方表情',
    name: g.name,
    author: '',
    items: g.smiles.map((s) => ({ img: s.url, name: s.note || s.code })),
  }))
  const third: ManageEmoteGroup[] = (emoteCats.value ?? []).flatMap((cat) =>
    cat.groups.map((g) => ({
      key: `third:${cat.name}/${g.name}`,
      kind: 'third',
      category: cat.name,
      name: g.name,
      author: g.author,
      items: g.data.map((e) => ({ img: e.img, name: e.name })),
    })),
  )
  return [...official, ...third]
})

const enabledEmoteGroupCount = computed(
  () => emoteGroups.value.filter((g) => !settings.settings.disabledEmoteGroups.includes(g.key)).length,
)

/**
 * 分类 → 分组（每个分类一个内部标签页：官方表情 + 各第三方分类）。
 * 分类名来自数据本身，新增第三方分类无需改代码。
 */
const emoteCategories = computed(() => {
  const map = new Map<string, ManageEmoteGroup[]>()
  for (const g of emoteGroups.value) {
    const list = map.get(g.category)
    if (list) list.push(g)
    else map.set(g.category, [g])
  }
  return [...map.entries()].map(([name, groups]) => ({ name, groups }))
})

/** 表情包管理内部的分类标签（与设置页顶层 activeTab 区分） */
const activeEmoteCat = ref('')
watch(
  emoteCategories,
  (cats) => {
    if (!cats.length) return
    // 首次进入 / 刷新后分类变化：落到第一个分类
    if (!cats.some((c) => c.name === activeEmoteCat.value)) activeEmoteCat.value = cats[0].name
  },
  { immediate: true },
)

function isEmoteGroupEnabled(key: string): boolean {
  return !settings.settings.disabledEmoteGroups.includes(key)
}

/** 某个分类下已启用的分组数（标签页标题与分类工具条用） */
function enabledGroupCount(groups: ManageEmoteGroup[]): number {
  return groups.filter((g) => isEmoteGroupEnabled(g.key)).length
}

function setEmoteGroupEnabled(key: string, enabled: boolean) {
  const current = settings.settings.disabledEmoteGroups
  const next = enabled ? current.filter((k) => k !== key) : [...new Set([...current, key])]
  settings.set('disabledEmoteGroups', next)
}

/**
 * 分类内批量启用/禁用：一次写入，避免逐组 set 触发多次 localStorage 写与重渲染。
 * 只动本分类的 key，其他分类的禁用状态原样保留。
 */
function setAllEmoteGroups(groups: ManageEmoteGroup[], enabled: boolean) {
  const keys = new Set(groups.map((g) => g.key))
  const current = settings.settings.disabledEmoteGroups
  const next = enabled
    ? current.filter((k) => !keys.has(k))
    : [...new Set([...current, ...keys])]
  if (next.length === current.length && enabled) {
    ElMessage.info('该分类已全部启用')
    return
  }
  settings.set('disabledEmoteGroups', next)
  ElMessage.success(enabled ? '已启用该分类下全部表情包' : '已禁用该分类下全部表情包')
}

function toggleEmotePreview(key: string) {
  const next = new Set(expandedEmoteGroups.value)
  if (next.has(key)) next.delete(key)
  else next.add(key)
  expandedEmoteGroups.value = next
}

function previewList(group: ManageEmoteGroup): string[] {
  return displaySrcList(group.items.map((it) => it.img))
}

function errText(e: unknown): string {
  return e instanceof Error ? e.message : String(e)
}

/* ==================== 隐私：屏蔽关键词 / 屏蔽用户 / 私信黑名单 ==================== */

interface BlockedPoster {
  key: string
  name: string
  uid?: string
  /** 配置中的原始 token，移除时按它精确匹配 */
  raw: string
}

const config = ref<BlockConfig>({ keywords: '', users: '' })

/** 配置第二行：空格分隔的屏蔽关键词（官方 _sf 按空白切分，故 token 内不含空格） */
const keywordTokens = computed(() => config.value.keywords.split(/\s+/).filter(Boolean))

/**
 * 配置第三行：空格分隔的「UID/用户名」「用户名」「UID」。
 *
 * 写回时只传 UID（见 `normalizeBlockUsers`），所以读回来多半只剩 `12345`；
 * 人名从本地对照表补（`utils/blockNames.ts`），没记录过的显示「UID 12345」。
 */
const blockedPosters = computed<BlockedPoster[]>(() => config.value.users
  .split(/\s+/)
  .filter(Boolean)
  .map((raw, i) => {
    const key = `${raw}-${i}`
    const slash = raw.indexOf('/')
    if (slash > 0) {
      const uid = raw.slice(0, slash)
      if (/^\d+$/.test(uid)) {
        return { key, uid, name: raw.slice(slash + 1) || getBlockName(uid) || `UID ${uid}`, raw }
      }
    }
    if (/^\d+$/.test(raw)) return { key, uid: raw, name: getBlockName(raw) || `UID ${raw}`, raw }
    return { key, name: raw, raw }
  }))

const pmList = ref<PmBlockedUser[]>([])
const blockLoading = ref(false)
const pmLoading = ref(false)
const busy = ref(false)

async function loadBlock() {
  if (!accounts.active) return
  blockLoading.value = true
  try {
    config.value = await fetchBlockConfig(accounts.activeUid)
    // 名单里若还带「UID/用户名」，顺手把名字记进本地对照表（之后只剩 UID 也能显示人名）
    absorbBlockNames(config.value.users)
  } catch (e) {
    ElMessage.error(`屏蔽配置加载失败：${errText(e)}`)
  } finally {
    blockLoading.value = false
  }
}

async function loadPm() {
  if (!accounts.active) return
  pmLoading.value = true
  try {
    pmList.value = await fetchPmBlacklist()
  } catch (e) {
    ElMessage.error(`私信黑名单加载失败：${errText(e)}`)
  } finally {
    pmLoading.value = false
  }
}

/** 进入隐私标签或切换账号时拉取（避免在默认「行为」标签产生额外请求） */
function loadPrivacy() {
  if (!accounts.active) return
  void loadBlock()
  void loadPm()
}

/** set_block_word 是整份覆盖：只改传入的一行，另一行原样保留 */
async function saveConfig(keywords: string, users: string) {
  busy.value = true
  try {
    const msg = await setBlockConfig({ keywords, users })
    ElMessage.success(msg)
    await loadBlock()
    // 规则变了：丢弃过滤层缓存，回到列表/详情时按新规则重新判定
    blockFilter.invalidate()
    void blockFilter.ensure(accounts.activeUid)
  } catch (e) {
    ElMessage.error(errText(e))
  } finally {
    busy.value = false
  }
}

async function addKeyword() {
  let value: string | undefined
  try {
    const r = await ElMessageBox.prompt('输入关键词，空格分隔可批量添加', '添加屏蔽关键词', {
      confirmButtonText: '添加',
      cancelButtonText: '取消',
      inputValidator: (v) => (v && v.trim() ? true : '不能为空'),
    })
    value = r.value?.trim()
  } catch {
    return
  }
  if (!value) return
  const incoming = value.split(/\s+/).filter(Boolean)
  const current = keywordTokens.value
  const added = incoming.filter((k) => !current.includes(k))
  if (!added.length) {
    ElMessage.info('关键词已存在')
    return
  }
  await saveConfig([...current, ...added].join(' '), config.value.users)
}

async function removeKeyword(keyword: string) {
  try {
    await ElMessageBox.confirm(`确定删除屏蔽关键词「${keyword}」？`, '删除关键词', { type: 'warning' })
  } catch {
    return
  }
  await saveConfig(keywordTokens.value.filter((k) => k !== keyword).join(' '), config.value.users)
}

async function addPoster() {
  let value: string | undefined
  try {
    const r = await ElMessageBox.prompt('用户名、UID，或「UID/用户名」', '添加屏蔽用户', {
      confirmButtonText: '添加',
      cancelButtonText: '取消',
      inputValidator: (v) => (v && v.trim() ? true : '不能为空'),
    })
    value = r.value?.trim()
  } catch {
    return
  }
  if (!value) return
  // 名单只写 UID：输入是用户名（或「UID/用户名」里的用户名部分）时先反查 UID
  const slash = value.indexOf('/')
  const givenUid = slash > 0 ? value.slice(0, slash) : value
  const givenName = slash > 0 ? value.slice(slash + 1) : ''
  let token = givenUid
  if (!/^\d+$/.test(givenUid)) {
    try {
      token = await resolveUidByUsername(givenUid)
    } catch (e) {
      ElMessage.error(`按用户名查 UID 失败：${errText(e)}`)
      return
    }
    // 反查到 UID：把输入的用户名记进本地对照表，列表里仍显示人名
    rememberBlockName(token, givenUid)
  } else if (givenName) {
    rememberBlockName(token, givenName)
  }
  const tokens = config.value.users.split(/\s+/).filter(Boolean)
  if (tokens.some((t) => t === token || t.split('/')[0] === token)) {
    ElMessage.info('该用户已在屏蔽列表中')
    return
  }
  await saveConfig(config.value.keywords, [...tokens, token].join(' '))
}

async function removePoster(u: BlockedPoster) {
  try {
    await ElMessageBox.confirm(`确定取消屏蔽「${u.name}」？`, '取消屏蔽', { type: 'warning' })
  } catch {
    return
  }
  // 按 UID 判定要删的条目：名单里可能是「UID/用户名」，也可能只剩 UID
  const users = config.value.users
    .split(/\s+/)
    .filter((t) => t && t.split('/')[0] !== (u.uid ?? u.raw))
    .join(' ')
  await saveConfig(config.value.keywords, users)
}

/** 有 UID 直接进用户中心；仅用户名时按用户名反查（复用主题列表页同一能力） */
async function openPoster(u: BlockedPoster) {
  try {
    const uid = u.uid ?? await resolveUidByUsername(u.name)
    await router.push({ name: 'user-center', params: { uid } })
  } catch (e) {
    ElMessage.error(errText(e))
  }
}

async function addPmBlocked() {
  let value: string | undefined
  try {
    const r = await ElMessageBox.prompt('输入用户 UID 或用户名', '加入私信黑名单', {
      confirmButtonText: '添加',
      cancelButtonText: '取消',
      inputValidator: (v) => (v && v.trim() ? true : '不能为空'),
    })
    value = r.value?.trim()
  } catch {
    return
  }
  if (!value) return
  busy.value = true
  try {
    // 官方 add_block 只接受用户 ID；用户名先按 ucp get 反查
    const uid = /^\d+$/.test(value) ? value : await resolveUidByUsername(value)
    if (pmList.value.some((u) => String(u.uid) === uid)) {
      ElMessage.info('该用户已在私信黑名单中')
      return
    }
    ElMessage.success(await pmBlacklistAdd(uid))
    await loadPm()
  } catch (e) {
    ElMessage.error(errText(e))
  } finally {
    busy.value = false
  }
}

async function removePmBlocked(u: PmBlockedUser) {
  try {
    await ElMessageBox.confirm(`确定将「${u.username || `UID ${u.uid}`}」移出私信黑名单？`, '移出黑名单', { type: 'warning' })
  } catch {
    return
  }
  busy.value = true
  try {
    ElMessage.success(await pmBlacklistDel(u.uid))
    await loadPm()
  } catch (e) {
    ElMessage.error(errText(e))
  } finally {
    busy.value = false
  }
}

/** 切到隐私/表情包标签才拉数据（避免停在「行为」标签时产生额外请求） */
watch(
  activeTab,
  (tab) => {
    if (tab === 'privacy') loadPrivacy()
    if (tab === 'emote') loadEmotes()
  },
  { immediate: true },
)
/**
 * `?tab=privacy` 直达（列表/楼层「规则」按钮）：
 * - 首帧由上面的 `immediate` watcher 负责（切标签即拉取）；
 * - 已经停在设置页时再次跳转（`activeTab` 不变、watcher 不触发）也要重新读一次。
 */
watch(
  () => route.query.tab,
  (tab) => {
    if (tab !== 'privacy') return
    if (activeTab.value !== 'privacy') activeTab.value = 'privacy'
    else loadPrivacy()
  },
)
watch(() => accounts.activeUid, () => {
  if (activeTab.value === 'privacy') loadPrivacy()
})
</script>

<template>
  <div class="settings-view">
    <el-tabs v-model="activeTab" class="settings-tabs">
      <!-- 第一个标签：行为 -->
      <el-tab-pane label="行为" name="behavior">
        <div class="setting-item">
          <div class="setting-head">
            <span class="setting-label">清空提醒消息</span>
            <el-radio-group v-model="clearMode" size="small">
              <el-radio-button value="local">只清本地</el-radio-button>
              <el-radio-button value="remote">清空远程</el-radio-button>
            </el-radio-group>
          </div>
          <p class="setting-desc">
            <b>只清本地</b>：记录此时已有消息的最大时间戳，后续请求获得的消息按该时间戳过滤，
            服务端上的提醒保留不动（下次拉取仍会返回，但不再展示）。
          </p>
          <p class="setting-desc">
            <b>清空远程</b>：在「只清本地」的基础上，额外请求服务端清空提醒消息——该操作
            <b>不可撤销</b>，其他端（官方客户端等）的提醒也会一并消失。
          </p>
        </div>

        <div class="setting-item">
          <div class="setting-head">
            <span class="setting-label">主题内显示 IP 属地</span>
            <el-switch v-model="showIpLoc" />
          </div>
          <p class="setting-desc">
            开启后，主题详情页的作者信息中显示 IP 属地（省份）。
            属地来自 <code>ucp get</code> 接口，为避免触发频率限制（约 8 连发/90s 冷却），
            逐作者<strong>串行查询</strong>并<strong>缓存在内存中</strong>（同一作者全站只查一次，刷新页面后需重新查询）。
          </p>
        </div>

        <div class="setting-item">
          <div class="setting-head">
            <span class="setting-label">图片加载</span>
            <el-radio-group v-model="imageMode" size="small">
              <el-radio-button value="direct">直连</el-radio-button>
              <el-radio-button value="proxy">站内</el-radio-button>
            </el-radio-group>
          </div>
          <p class="setting-desc">
            <b>直连</b>：头像、正文图片、表情等直接从 <code>img.nga.cn</code> / <code>img4.nga.cn</code> 加载（默认）。
            <b>站内</b>：改走本站同源代理 <code>/static/attach/</code>、<code>/static/res/</code>（多一跳，但同源、无跨网限制）。
          </p>
          <p class="setting-desc">
            两种方式只是<strong>首选</strong>：某张图按所选方式加载失败时，会自动换另一种方式重试一次，
            因此无论选哪种都不会因为某条链路不通而整页图片空白。
          </p>
        </div>

        <div class="setting-group-title">发帖与回复</div>

        <div class="setting-item">
          <div class="setting-head">
            <span class="setting-label">发帖预填优化</span>
            <el-switch v-model="smartPostPrefillOptimize" />
          </div>
          <p class="setting-desc">
            打开回复 / 引用 / 编辑时自动处理预填正文：引用内容超 250 字折叠、被截断的折叠内容替换为删除线提示、改写回复模板；默认关闭。
          </p>
        </div>

        <div class="setting-item">
          <div class="setting-head">
            <span class="setting-label">超长正文自动加引用框</span>
            <el-switch v-model="smartPostSubmitOptimize" />
          </div>
          <p class="setting-desc">
            发帖或回复的正文超过 250 字（去掉回复模板与引用框后仍超）时，发送前自动用引用框包住正文；默认关闭。
          </p>
        </div>
      </el-tab-pane>

      <!-- 第二个标签：界面 -->
      <el-tab-pane label="界面" name="appearance">
        <div class="setting-item">
          <div class="setting-head">
            <span class="setting-label">界面主题</span>
            <el-radio-group :model-value="themeStore.current" size="small" @change="onThemeChange">
              <el-radio-button v-for="t in themeStore.themes" :key="t.key" :value="t.key">
                <span
                  class="theme-dot"
                  :style="{
                    background: OFFICIAL_PALETTES[t.key].bg0,
                    borderColor: OFFICIAL_PALETTES[t.key].border0,
                  }"
                />
                {{ t.label }}
              </el-radio-button>
            </el-radio-group>
          </div>
          <p class="setting-desc">
            四套均为 NGA 官方「界面色调」：绿色（官方「青」，默认）、经典黄（官方「默认」）、淡紫、暗黑。
            选择后立即生效并保存在本机，与右上角「界面主题」菜单同步。
          </p>
        </div>

        <div class="setting-item">
          <div class="setting-head">
            <span class="setting-label">版头折叠</span>
            <el-switch v-model="forumHeaderCollapsed" />
          </div>
          <p class="setting-desc">
            主题列表页在翻页器下方显示「版头主题」折叠框，标题为版头主题标题，展开后渲染主楼主文（BBCode）。
            开启时默认折叠（默认），关闭时默认展开；手动展开/折叠只在当前页面生效。
          </p>
        </div>

        <div class="setting-item">
          <div class="setting-head">
            <span class="setting-label">头像显示</span>
            <el-radio-group v-model="avatarDisplay" size="small">
              <el-radio-button value="square">方形</el-radio-button>
              <el-radio-button value="full">完整</el-radio-button>
              <el-radio-button value="none">不显示</el-radio-button>
            </el-radio-group>
          </div>
          <p class="setting-desc">
            <b>方形</b>：按 72×72 固定尺寸裁切显示（默认）。
            <b>完整</b>：显示完整头像图片（保留原始比例），限制最大宽 160px、最大高 200px。
            <b>不显示</b>：楼层作者列不显示头像，只保留用户名、用户组、声望等信息（匿名占位头像同样不显示）。
          </p>
        </div>

        <div class="setting-item">
          <div class="setting-head">
            <span class="setting-label">显示签名</span>
            <el-switch v-model="showSignature" />
          </div>
          <p class="setting-desc">
            开启后，主题详情页每层正文的下方显示该楼层作者的签名（以虚线与正文分隔）。
            签名来自 <code>read.php</code> 用户上下文的 <code>signature</code> 字段，按 BBCode 渲染。
            <b>「只看」视角下不显示签名</b>（只看作者 / 只看(匿名) 都不显示）。
          </p>
        </div>
      </el-tab-pane>

      <!-- 表情包管理：预览并按分组启用/禁用（官方 + 第三方） -->
      <el-tab-pane label="表情包管理" name="emote">
        <div class="setting-item">
          <div class="setting-head">
            <span class="setting-label">表情包分组</span>
            <div class="setting-actions">
              <span class="emote-count">
                已启用 {{ enabledEmoteGroupCount }} / {{ emoteGroups.length }} 组
              </span>
              <el-button size="small" :loading="emoteLoading" @click="loadEmotes(true)">刷新</el-button>
            </div>
          </div>
          <p class="setting-desc">
            这里可以预览所有表情包，并按<strong>分类标签</strong>管理：每个第三方分类独立一个标签，
            标签内可<strong>整类「全部启用 / 全部禁用」</strong>，也可单独开关某个分组。
            被禁用的分组不会出现在发帖表单的「官方表情」「第三方表情」弹窗里，也不会出现在
            <code>@</code> / <code>#</code> 自动补全候选中；已插入正文的历史表情不受影响。
          </p>
          <el-alert
            v-if="emoteError"
            type="error"
            :closable="false"
            show-icon
            class="emote-error"
          >
            <template #title>
              第三方表情包加载失败：{{ emoteError }}
              <el-button size="small" link type="primary" @click="loadEmotes(true)">重试</el-button>
            </template>
          </el-alert>
          <el-alert
            v-else-if="emoteLoading"
            type="info"
            :closable="false"
            show-icon
            title="正在加载第三方表情包…"
            class="emote-error"
          />
        </div>

        <!-- 按分类分标签：官方表情 + 各第三方分类，每个标签内可整类启用/禁用 -->
        <el-tabs v-if="emoteCategories.length" v-model="activeEmoteCat" class="emote-tabs">
          <el-tab-pane v-for="cat in emoteCategories" :key="cat.name" :name="cat.name">
            <template #label>
              <span class="emote-cat-label">{{ cat.name }}</span>
              <span class="emote-cat-num">{{ enabledGroupCount(cat.groups) }}/{{ cat.groups.length }}</span>
            </template>

            <div class="emote-cat-bar">
              <span class="emote-count">
                已启用 {{ enabledGroupCount(cat.groups) }} / {{ cat.groups.length }} 组
                · 共 {{ cat.groups.reduce((n, g) => n + g.items.length, 0) }} 张
              </span>
              <div class="emote-cat-actions">
                <el-button size="small" @click="setAllEmoteGroups(cat.groups, true)">全部启用</el-button>
                <el-button size="small" @click="setAllEmoteGroups(cat.groups, false)">全部禁用</el-button>
              </div>
            </div>

            <div v-for="g in cat.groups" :key="g.key" class="emote-group">
              <div class="emote-group-head">
                <div class="emote-group-title">
                  <span class="emote-group-name" :title="g.name">{{ g.name }}</span>
                  <span class="emote-group-meta">
                    {{ g.items.length }} 张<span v-if="g.author"> · {{ g.author }}</span>
                  </span>
                </div>
                <div class="emote-group-actions">
                  <el-button size="small" link @click="toggleEmotePreview(g.key)">
                    {{ expandedEmoteGroups.has(g.key) ? '收起' : '预览' }}
                  </el-button>
                  <span class="emote-switch-label">
                    {{ isEmoteGroupEnabled(g.key) ? '启用' : '已禁用' }}
                  </span>
                  <el-switch
                    size="small"
                    :model-value="isEmoteGroupEnabled(g.key)"
                    @change="(v) => setEmoteGroupEnabled(g.key, v === true)"
                  />
                </div>
              </div>
              <div v-if="expandedEmoteGroups.has(g.key)" class="emote-preview">
                <el-image
                  v-for="(it, i) in g.items"
                  :key="`${it.img}-${i}`"
                  :src="displaySrc(it.img)"
                  :preview-src-list="previewList(g)"
                  :initial-index="i"
                  preview-teleported
                  hide-on-click-modal
                  fit="contain"
                  loading="lazy"
                  class="emote-thumb"
                  :title="it.name || ''"
                >
                  <template #error>
                    <div class="emote-thumb-broken" :title="`${it.name || it.img}加载失败`">!</div>
                  </template>
                </el-image>
              </div>
            </div>
          </el-tab-pane>
        </el-tabs>
      </el-tab-pane>

      <!-- 第三个标签：隐私（服务端名单，随生效账号切换） -->
      <el-tab-pane label="隐私" name="privacy">
        <el-alert
          v-if="!accounts.active"
          type="info"
          title="请先在右上角导入账号 Cookie，再查看隐私名单"
          :closable="false"
          show-icon
        />

        <!-- 服务端只保存这两行配置、不做过滤：实际屏蔽由前端在列表/楼层展示时执行 -->
        <div class="setting-item">
          <div class="setting-head">
            <span class="setting-label">本地屏蔽生效</span>
            <el-switch :model-value="blockFilter.enabled" @change="(v: unknown) => blockFilter.setEnabled(Boolean(v))" />
          </div>
          <p class="setting-desc">
            NGA 只保存下面的关键词与用户名单，<b>不会替你过滤</b>；开关打开后，主题列表与帖子楼层在前端展示时折叠命中项
            （占位条可一键展开）。规则按账号拉取，仅当前浏览器生效，关掉即可看全部内容。
          </p>
        </div>

        <div class="setting-item">
          <div class="setting-head">
            <span class="setting-label">屏蔽关键词</span>
            <div class="setting-actions">
              <el-button size="small" :loading="blockLoading" :disabled="!accounts.active" @click="loadBlock">
                刷新
              </el-button>
              <el-button
                size="small"
                type="primary"
                :disabled="!accounts.active || busy"
                @click="addKeyword"
              >
                添加
              </el-button>
            </div>
          </div>
          <p class="setting-desc">
            命中关键词的帖子将被屏蔽；支持空格分隔批量添加。与屏蔽用户共用同一份账号配置，
            <b>两项分别写入、互不影响</b>；删除为服务端写操作，不可撤销。
          </p>
          <div v-loading="blockLoading" class="block-list">
            <div v-for="(k, i) in keywordTokens" :key="`${k}-${i}`" class="block-row">
              <span class="block-name keyword">{{ k }}</span>
              <el-button
                class="row-action"
                link
                size="small"
                type="danger"
                :disabled="busy"
                @click="removeKeyword(k)"
              >
                删除
              </el-button>
            </div>
            <el-empty
              v-if="!blockLoading && !keywordTokens.length"
              class="privacy-empty"
              description="暂无屏蔽关键词"
              :image-size="50"
            />
          </div>
        </div>

        <div class="setting-item">
          <div class="setting-head">
            <span class="setting-label">屏蔽用户</span>
            <div class="setting-actions">
              <el-button size="small" :loading="blockLoading" :disabled="!accounts.active" @click="loadBlock">
                刷新
              </el-button>
              <el-button
                size="small"
                type="primary"
                :disabled="!accounts.active || busy"
                @click="addPoster"
              >
                添加
              </el-button>
            </div>
          </div>
          <p class="setting-desc">
            来自账号的屏蔽发帖人配置；支持用户名、UID 或「UID/用户名」。
            <b>名单里只保存 UID</b>（输入用户名时先反查 UID 再写，改名不会失效）；
            写入时<b>屏蔽关键词原样保留</b>；取消屏蔽为服务端写操作，不可撤销。
          </p>
          <div v-loading="blockLoading" class="block-list">
            <div v-for="u in blockedPosters" :key="u.key" class="block-row">
              <router-link
                v-if="u.uid"
                class="block-name"
                :to="{ name: 'user-center', params: { uid: String(u.uid) } }"
              >{{ u.name }}</router-link>
              <span v-else class="block-name" @click="openPoster(u)">{{ u.name }}</span>
              <span v-if="u.uid" class="block-uid">UID {{ u.uid }}</span>
              <el-button
                class="row-action"
                link
                size="small"
                type="danger"
                :disabled="busy"
                @click="removePoster(u)"
              >
                取消屏蔽
              </el-button>
            </div>
            <el-empty
              v-if="!blockLoading && !blockedPosters.length"
              class="privacy-empty"
              description="暂无屏蔽用户"
              :image-size="50"
            />
          </div>
        </div>

        <div class="setting-item">
          <div class="setting-head">
            <span class="setting-label">私信黑名单</span>
            <div class="setting-actions">
              <el-button size="small" :loading="pmLoading" :disabled="!accounts.active" @click="loadPm">
                刷新
              </el-button>
              <el-button
                size="small"
                type="primary"
                :disabled="!accounts.active || busy"
                @click="addPmBlocked"
              >
                添加
              </el-button>
            </div>
          </div>
          <p class="setting-desc">
            屏蔽后对方无法向你发送私信；移出黑名单为服务端写操作，不可撤销。
          </p>
          <div v-loading="pmLoading" class="block-list">
            <div v-for="u in pmList" :key="u.uid" class="block-row">
              <router-link class="block-name" :to="{ name: 'user-center', params: { uid: String(u.uid) } }">
                {{ u.username || `UID ${u.uid}` }}
              </router-link>
              <span class="block-uid">UID {{ u.uid }}</span>
              <el-button
                class="row-action"
                link
                size="small"
                type="danger"
                :disabled="busy"
                @click="removePmBlocked(u)"
              >
                移出
              </el-button>
            </div>
            <el-empty
              v-if="!pmLoading && !pmList.length"
              class="privacy-empty"
              description="暂无私信黑名单用户"
              :image-size="50"
            />
          </div>
        </div>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<style scoped>
.settings-view {
  min-height: 200px;
}
.settings-tabs {
  max-width: 760px;
}
.setting-item {
  padding: 16px 4px 8px;
  border-bottom: 1px solid var(--nga-border2);
}
.setting-group-title {
  margin: 22px 4px 0;
  font-size: 13px;
  font-weight: 600;
  color: var(--nga-txt1);
}
.setting-head {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}
.setting-label {
  font-size: 14px;
  color: var(--nga-txt0);
  font-weight: 600;
}
/* 主题选项前的色板小方块（底色/描边取对应官方色板） */
.theme-dot {
  display: inline-block;
  width: 12px;
  height: 12px;
  margin-right: 5px;
  border: 1px solid;
  border-radius: 3px;
  vertical-align: -1px;
}
.setting-desc {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.8;
  color: var(--nga-txt2);
}
.setting-desc b {
  color: var(--nga-txt1);
}
.setting-actions {
  display: flex;
  gap: 8px;
  margin-left: auto;
}
.block-list {
  min-height: 48px;
  margin-top: 10px;
}
.block-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  margin-bottom: 6px;
  background: var(--nga-bg1);
  border: 1px solid var(--nga-border1);
  border-radius: 4px;
}
.block-name {
  font-size: 13px;
  color: var(--nga-txt0);
  cursor: pointer;
  text-decoration: none;
}
.block-name:hover {
  color: var(--nga-color-link);
  text-decoration: underline;
}
.block-name.keyword {
  cursor: default;
}
.block-name.keyword:hover {
  color: var(--nga-txt0);
  text-decoration: none;
}
.block-uid {
  margin-left: auto;
  font-size: 12px;
  color: var(--nga-txt2);
}
.row-action {
  flex-shrink: 0;
}
.privacy-empty {
  padding: 4px 0;
}
/* 表情包管理 */
.emote-count {
  font-size: 12px;
  color: var(--nga-txt2);
}
.emote-error {
  margin-top: 10px;
}
.emote-group {
  margin-top: 10px;
  padding: 10px 12px;
  background: var(--nga-bg1);
  border: 1px solid var(--nga-border1);
  border-radius: 4px;
}
/* 分类标签页：标题带「已启用/总数」，标签内容顶部一条整类开关栏 */
.emote-tabs {
  margin-top: 12px;
}
.emote-cat-label {
  margin-right: 6px;
}
.emote-cat-num {
  font-size: 12px;
  color: var(--nga-txt2);
  font-variant-numeric: tabular-nums;
}
.emote-cat-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  padding: 2px 0 4px;
}
.emote-cat-actions {
  display: flex;
  gap: 8px;
  margin-left: auto;
}
.emote-group-head {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.emote-group-title {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  flex: 1;
}
.emote-group-name {
  max-width: 260px;
  overflow: hidden;
  font-size: 13px;
  font-weight: 600;
  color: var(--nga-txt0);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.emote-group-cat {
  flex-shrink: 0;
}.emote-group-meta {
  font-size: 12px;
  color: var(--nga-txt2);
}
.emote-group-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-left: auto;
}
.emote-switch-label {
  font-size: 12px;
  color: var(--nga-txt2);
}
.emote-preview {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  max-height: 320px;
  margin-top: 10px;
  padding-top: 10px;
  overflow: auto;
  border-top: 1px dashed var(--nga-border2);
}
.emote-thumb {
  width: 64px;
  height: 64px;
  flex-shrink: 0;
  cursor: zoom-in;
  background: var(--nga-bg0);
  border: 1px solid var(--nga-border1);
  border-radius: 4px;
}
.emote-thumb :deep(img) {
  object-fit: contain;
}
.emote-thumb-broken {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  font-size: 18px;
  color: var(--nga-txt2);
}
</style>
