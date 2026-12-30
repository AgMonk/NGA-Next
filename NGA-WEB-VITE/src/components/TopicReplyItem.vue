<script setup lang="ts">
/**
 * 楼层条目（主题详情页）
 *
 * 布局为本项目自行设计（计划约定不参考参考项目版式），展示信息与**楼层操作
 * 按钮结构**对齐参考项目 ts-nga-local（ReplyTable + ReplyToolIcon）：
 * - 楼层头：楼层号（除主楼外附 pid）、状态徽章、赞踩 tag（分色）、
 *   推荐分、快速回复/用户/分享/更多四个下拉、回复目标、发布时间、最后编辑时间、
 *   来源客户端、附件数；
 * - 操作下拉对齐 ReplyToolIcon：快速回复（回复/引用/评论）、用户（只看/只看(匿名)/
 *   识破匿名/用户主题/用户回复/本版主题/本版精华/本版回复）、分享（官方地址/论坛代码）、
 *   更多（编辑/收藏/关闭提醒/举报/编辑历史/道具/源码）；
 * - 已接的写操作：赞踩、回复提醒开关（`set_post_tag`）、举报（`log_post report`）、
 *   编辑历史（本人楼层，只读）、附件删除（本人楼层，`del_attach`）、编辑与道具
 *   （编辑器 `/post?action=modify`、道具弹窗 `ItemUseDialog`）；
 * - 作者列：头像（按设置方形/完整）、用户名、账号状态徽章、用户组与声望等级（一行）、
 *   威望与发帖数（一行，发帖 <100 标红）、IP 属地（dark tag，无前缀）与注册时长
 *   （不足 3 个月才显示）、徽章、匿名名。
 */
import { computed, ref, watchEffect } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { AttachItem, AlterLog, ReplyItem, TopicDetail, TopicUser } from '@/api/topicRead'
import { isImageAttach, levelNameOf, rateReply, type CustomLevel } from '@/api/topicRead'
import { setPostNotice } from '@/api/notice'
import { deleteAttachment } from '@/api/post'
import EditHistoryDialog from '@/components/EditHistoryDialog.vue'
import ReportDialog from '@/components/ReportDialog.vue'
import ReputationDetailDialog from '@/components/ReputationDetailDialog.vue'
import { notImplemented } from '@/utils/placeholder'
import { fmtUnixTimeSec } from '@/utils/format'
import { decodeHtmlEntities } from '@/utils/html'
import { useSettingsStore } from '@/stores/settings'
import { useAccountsStore } from '@/stores/accounts'
import { lookupIpLoc } from '@/utils/ipLoc'
import { formatFromClient } from '@/utils/fromClient'
import { displaySrc, imageExhausted, reportImageError } from '@/utils/imageSource'
import BrokenImage from '@/components/BrokenImage.vue'
import { stripSubjectTags } from '@/utils/subjectTags'

const props = defineProps<{
  item: ReplyItem
  detail: TopicDetail
  /** IP 属地缓存（showIpLoc 开启时由父组件串行填充） */
  ipLocMap?: Record<string, string | null>
  /** 当前路由 hash 指向的楼层 pid（`#P<pid>`），用于高亮该楼层的 pid */
  activePid?: number
  /**
   * 当前的「只看」状态：`'author'` = 只看作者、`'anonymous'` = 只看(匿名)、null 无筛选。
   * 已处于任一「只看」时，用户菜单不再重复展示只看类入口（避免自套筛选），
   * 同时**整层不显示作者签名**（只看视图里签名是噪声，用户要求 2026-12-10）。
   */
  onlyView?: 'author' | 'anonymous' | null
}>()

const emit = defineEmits<{
  /** 回复目标跳转（to=1 定位由父组件统一处理） */
  (e: 'jump-pid', pid: number): void
  /** 「只看」筛选（作者 uid） */
  (e: 'filter-author', uid: number): void
  /** 「只看(匿名)」筛选（本楼 pid，走官方 `read.php?tid=&pid=&opt=512`） */
  (e: 'filter-anonymous', pid: number): void
  /** 「识破匿名」：以本楼为匿名目标，打开对比实名用户的识破弹窗 */
  (e: 'reveal-anonymous', payload: { pid: number; lou: number; name: string }): void
  /** IP 属地查询完成（父组件写入响应式缓存） */
  (e: 'ip-loc', uid: string, loc: string | null): void
  /** 「更多 → 收藏」：收藏本楼层（携带本楼 pid，区别于工具栏的整帖收藏） */
  (e: 'favor', pid: number): void
  /**
   * 「更多 → 道具」：对本楼层使用道具。
   * 对人道具作用于本楼作者（`authorid`），对贴道具作用于本楼（`tid` + `pid`，
   * 主楼 `pid=0` 表示只对主题）。
   */
  (e: 'item-use', payload: { tid: number; pid: number; authorid: number }): void
  /** 💬 回复：楼层 pid（主楼为 0，等价于「回复主题」） */
  (e: 'reply', pid: number): void
  /** 💬 引用：只能引用具体楼层（主楼 pid=0 时菜单项禁用） */
  (e: 'quote', pid: number): void
  /** 💬 评论（贴条）：目标楼层 pid；楼中楼/热评的「回复」也走这里 */
  (e: 'comment', pid: number): void
  /** 「更多 → 编辑」：跳完整模式编辑页 */
  (e: 'modify', pid: number): void
}>()

const router = useRouter()
const settings = useSettingsStore()

const user = computed<TopicUser | undefined>(() => props.detail.users[props.item.authorid])
const isAnonymous = computed(() => props.item.authorid < 0)
/** 设置「界面 → 头像显示」为「不显示」时，作者列整体不渲染头像（含匿名占位头像） */
const showAvatar = computed(() => settings.avatarDisplay !== 'none')
/** 用户下拉是否还有可选项：匿名楼只有「只看(匿名)」，已被筛掉时整块隐藏 */
const showUserMenu = computed(() => !(props.onlyView && isAnonymous.value))
const displayName = computed(() => {
  if (isAnonymous.value) return props.detail.anonymous[props.item.authorid] ?? '匿名'
  return user.value?.username ?? `UID ${props.item.authorid}`
})
const groupName = computed(() => {
  const u = user.value
  if (!u) return undefined
  const byMap = u.memberid !== undefined ? props.detail.groups[u.memberid] : undefined
  return byMap ?? u.groupName
})
const reputationValue = computed(() => {
  const u = user.value
  if (!u) return undefined
  // 对齐官方 read.js#level：只取 __REPUTATIONS 首个枚举键的 uid 表，不读用户 reputation 串；
  // 截断 ±21000，0/缺失按「无声望」处理（官方 if(cRv) 才显示声望项）。
  const raw = props.detail.reputationValues?.[u.uid]
  if (raw === undefined || !Number.isFinite(raw)) return undefined
  const clamped = Math.max(-21000, Math.min(21000, raw))
  return clamped === 0 ? undefined : clamped
})
/** 声望等级名（__F.custom_level，从高往低找 value >= rank） */
const reputationLevel = computed(() => {
  const v = reputationValue.value
  if (v === undefined) return undefined
  const levels: CustomLevel[] = props.detail.customLevels ?? []
  return levelNameOf(levels, v)
})
/** 本版声望数值为 0/缺失时，作者栏仍显示可点击「声望」入口（弹窗展示原始串明细或空态） */
const showReputationEntry = computed(() => !isAnonymous.value && !!user.value)
const reputationDialogVisible = ref(false)
const ipLoc = computed(() => {
  if (!settings.showIpLoc) return undefined
  return props.ipLocMap?.[String(props.item.authorid)] ?? undefined
})
/** 注册时长：仅不足 3 个月时显示（`regdate` 距今的粗粒度描述） */
const registerText = computed(() => {
  const ts = user.value?.regTimestamp
  if (!ts) return undefined
  const start = ts * 1000
  const days = Math.floor((Date.now() - start) / 86400000)
  if (days < 0 || days >= 90) return undefined
  if (days < 1) return '今天'
  if (days < 30) return `${days} 天`
  return `${Math.floor(days / 30)} 个月`
})
/** 发帖数偏低（<100）标红：区分「小号/新号」 */
const postCountLow = computed(() => (user.value?.postCount ?? 0) < 100)
const timeText = computed(() =>
  // 发布时间精确到秒（HTML 降级模式 postdate 为官方字符串，通常已含秒）
  props.item.postTimestamp ? fmtUnixTimeSec(props.item.postTimestamp) : props.item.postdate ?? '—',
)
/** 来源客户端可读化（Kotlin FromClient 映射；未映射 type 返回空串不显示） */
const clientText = computed(() => formatFromClient(props.item.fromClient))

/* ===== 操作记录（alterinfo L/U/A 段；E 段的编辑时间已单独展示） ===== */

/** 记录类型标题 */
function logLabel(log: AlterLog): string {
  if (log.type === 'punishment') return '处罚'
  if (log.type === 'canceled') return '取消处罚'
  if (log.type === 'reward') {
    if ((log.reputation ?? 0) > 0) return '加分'
    if ((log.reputation ?? 0) < 0) return '扣分'
    return '评分'
  }
  return '操作'
}

/** 记录类型图标：处罚/扣分为 ✗，加分/评分为 ✓，撤销为 ↺ */
function logIcon(log: AlterLog): string {
  if (log.type === 'punishment') return '✗'
  if (log.type === 'canceled') return '↺'
  if (log.type === 'reward') return (log.reputation ?? 0) < 0 ? '✗' : '✓'
  return '·'
}

/** 图标/文字配色类 */
function logTone(log: AlterLog): string {
  if (log.type === 'punishment') return 'negative'
  if (log.type === 'canceled') return 'neutral'
  if (log.type === 'reward') return (log.reputation ?? 0) < 0 ? 'negative' : 'positive'
  return 'neutral'
}

/** 带符号的数值片段（`scale` 用于铜币 → G 的换算），0/缺失返回 undefined */
function signedNum(value: number | undefined, unit: string, scale = 1): string | undefined {
  if (!value) return undefined
  const n = value / scale
  const abs = Math.abs(n)
  const text = Number.isInteger(abs) ? String(abs) : abs.toFixed(2)
  return `${n > 0 ? '+' : '-'}${text}${unit}`
}

/** 一行内的信息片段：处罚/评分数值 + 理由；数值缺失即跳过 */
function logSegments(log: AlterLog): string[] {
  if (log.type === 'other') return [log.raw ?? '']
  const seg: string[] = []
  if (log.type === 'punishment') {
    if (log.forumId) seg.push(`版面 ${log.forumId}`)
    if (log.days) seg.push(`禁言 ${log.days} 天`)
    if (log.reputation) seg.push(`扣除声望 ${Math.abs(log.reputation)}`)
    if (log.prestige) seg.push(`扣除威望 ${Math.abs(log.prestige)}`)
    if (log.money) seg.push(`扣除 ${Math.abs(log.money) / 10000}G`)
  } else if (log.type === 'reward') {
    const rep = signedNum(log.reputation, ' 声望')
    const pre = signedNum(log.prestige, ' 威望')
    const money = signedNum(log.money, 'G', 10000)
    if (rep) seg.push(rep)
    if (pre) seg.push(pre)
    if (money) seg.push(money)
  }
  if (log.reason) seg.push(`理由：${log.reason}`)
  if (log.remark) seg.push(log.remark)
  return seg
}
const imageAttachs = computed(() => props.item.attachments.filter(isImageAttach))

/**
 * 本楼被处罚的执行记录（处罚优先，其次负向扣分）：用于楼层高亮徽章的 tooltip。
 * 与 `item.punished`（主题级「有用户在此帖内被处罚」）不同，这是**这一楼**的记录。
 */
const penaltyLog = computed<AlterLog | undefined>(() => {
  const logs = props.item.alterLogs ?? []
  return (
    logs.find((l) => l.type === 'punishment') ??
    logs.find((l) => l.type === 'reward' && ((l.reputation ?? 0) < 0 || (l.prestige ?? 0) < 0))
  )
})
const penaltyHint = computed(() => (penaltyLog.value ? logSegments(penaltyLog.value).join(' · ') : ''))

/**
 * 头像/勋章/附件图的取图地址与失败回退。
 *
 * `source` 是原始（站内代理或直连）地址，实际渲染地址由「设置 - 行为 - 图片加载」
 * 决定；加载失败时记一次失败，重渲染即换另一种方式（`utils/imageSource.ts`）。
 */
function imgSrc(source?: string): string | undefined {
  return displaySrc(source)
}
function imgErr(source?: string): void {
  reportImageError(source)
}
/** 两条取图路径都失败 → 用「裂开的图片」占位（`BrokenImage.vue`） */
function imgBroken(source?: string): boolean {
  return imageExhausted(source)
}
/** 附件缩略图的预览列表（同样按当前方式解析，保证点击预览能取到图） */
const attachPreviewList = computed(() => imageAttachs.value.map((a) => displaySrc(a.url)).filter((u): u is string => !!u))
const fileAttachs = computed(() => props.item.attachments.filter((a) => !isImageAttach(a)))

/** 赞数 tag 分色（ts-nga-local ReplyAgree.agreeType 同款阈值） */
function agreeType(count: number): 'primary' | 'success' | 'info' | 'warning' | 'danger' {
  if (count > 30) return 'danger'
  if (count > 20) return 'warning'
  if (count > 10) return 'success'
  if (count > 5) return 'primary'
  return 'info'
}

/* ===== 赞 / 踩（TopicReadApi.md §9/§10，toggle 语义） ===== */

const accounts = useAccountsStore()
/** 单次赞踩请求在途：避免连点发出重复请求（服务端是 toggle，连点会抵消） */
const rateBusy = ref(false)
/** 是否为自己的帖子（官方禁止对自己赞踩，预判可省一次必然失败的请求） */
const isOwnPost = computed(
  () => !!accounts.activeUid && String(props.item.authorid) === accounts.activeUid,
)

/**
 * 赞 / 踩：`value=1` 赞、`-1` 踩。服务端 toggle，`delta` 表示本次是生效（+1）还是取消（-1）。
 *
 * 计数直接落在共享的回复对象上（父组件 `detail.items` 里的同一引用），
 * 赞数改 `score`、踩数改 `score2`（踩数对普通用户可能恒为 0，不可见也不报错）。
 */
async function rate(value: 1 | -1) {
  if (rateBusy.value) return
  if (!accounts.active) {
    ElMessage.warning('请先在右上角导入账号 Cookie')
    return
  }
  if (isOwnPost.value) {
    ElMessage.warning('不能支持或反对自己发布的帖子')
    return
  }
  rateBusy.value = true
  try {
    const res = await rateReply({ tid: props.item.tid, pid: props.item.pid, value })
    if (value === 1) props.item.score = Math.max(0, props.item.score + res.delta)
    else props.item.score2 = Math.max(0, props.item.score2 + res.delta)
    // +1=生效（success）、-1=取消（warning），文案用服务端原文
    if (res.delta > 0) ElMessage.success(res.message)
    else ElMessage.warning(res.message)
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    rateBusy.value = false
  }
}

/**
 * 楼层分享：
 * - 主楼没有独立 pid（服务端下发 0；「只看」视图下非主楼楼层也可能 lou=0，不能用 lou 判断），
 *   按主题分享 `read.php?tid=` 与 `[tid=]`；
 * - 普通楼层必有 pid，分享 `read.php?pid=` 与 `[pid=]`。
 */
const isMainFloor = computed(() => !props.item.pid)
const shareUrl = computed(() =>
  isMainFloor.value
    ? `https://bbs.nga.cn/read.php?tid=${props.item.tid}`
    : `https://bbs.nga.cn/read.php?pid=${props.item.pid}`,
)
const shareCode = computed(() => {
  const title = stripSubjectTags(props.item.subject || props.detail.subject) || '主题'
  if (isMainFloor.value) return `[tid=${props.item.tid}]${title}[/tid]`
  const user = stripSubjectTags(displayName.value)
  return `[pid=${props.item.pid}]${user} 在 ${title} 的回复 ${props.item.pid}[/pid]`
})

/* ===== 楼中楼评论 / 热评子项 ===== */

/** 子项展示名（匿名 / __U 用户） */
function subName(sub: ReplyItem): string {
  if (sub.authorid < 0) return props.detail.anonymous[sub.authorid] ?? '匿名'
  return props.detail.users[sub.authorid]?.username ?? `UID ${sub.authorid}`
}
function subTime(sub: ReplyItem): string {
  return sub.postTimestamp ? fmtUnixTimeSec(sub.postTimestamp) : sub.postdate ?? '—'
}
/** 子项作者是否可去主页（匿名/已注销都没有可用主页，模板据此选 router-link 或纯文本） */
function canSubUser(sub: ReplyItem): boolean {
  if (sub.authorid < 0 || !sub.authorid) return false
  return props.detail.users[sub.authorid]?.accountStatus?.code !== 'discard'
}

/** 源码：只读弹窗展示 BBCode 原文 */
const sourceVisible = ref(false)
const sourceText = ref('')
/** 附件弹窗（「附件(N)」字样触发，正文下方不再直接展示附件） */
const attachVisible = ref(false)

/**
 * 源码弹窗里的显示文本：服务端 `content` 用 **`<br/>` 当换行符**（不是 BBCode 语法），
 * 直接原样展示会看到一堆 `<br/>` 标签，这里统一还原成真正的换行。
 * 兼容 `<br>` / `<br/>` / `<br />` / 大小写混写；用户手打的 `[br]` 不属于此类，保持原样。
 */
function sourceForDisplay(raw: string): string {
  return decodeHtmlEntities(raw).replace(/<br\s*\/?>/gi, '\n')
}

function showSource() {
  sourceText.value = props.item.content
    ? sourceForDisplay(props.item.content)
    : '（HTML 降级模式无 BBCode 源码）'
  sourceVisible.value = true
}

function copyText(text: string, label: string) {
  // 分享只有「复制」这一个动作，复制成功就结束；不要再挂「目标功能未开放」的旧提示
  void navigator.clipboard
    .writeText(text)
    .then(() => ElMessage.success(`${label}已复制`))
    .catch(() => ElMessage.error('复制失败，请手动复制'))
}

/** 已注销账号没有可用主页（点进去只会报「用户不存在」），用户名/头像一律不可点 */
const isDiscarded = computed(() => user.value?.accountStatus?.code === 'discard')
/** 作者列可跳用户中心的唯一条件：非匿名、有 uid、未注销 */
const canGoUser = computed(() => !isAnonymous.value && !!props.item.authorid && !isDiscarded.value)

function goUser() {
  if (!canGoUser.value) return
  void router.push({ name: 'user-center', params: { uid: String(props.item.authorid) } })
}

/**
 * 用户下拉（对齐 ts-nga-local ReplyToolIcon 的 userMenu）：
 * - 只看：无筛选作者时按 `authorid` 筛选本主题（站内 query，见 TopicReadView）；
 * - 只看(匿名)：匿名楼专用，走官方 `read.php?tid=&pid=&opt=512`（父组件换算成 query）；
 * - 识破匿名：匿名楼专用，父组件打开识破弹窗，与「只看作者」视图做楼层互补比对；
 * - 用户主题/用户回复：`/user/:uid/topics|replies` → `thread.php?authorid=`；
 * - 本版主题/本版精华/本版回复：同两条路由 + `fid`/`recommend=1`
 *   （`thread.php?authorid=&fid=&recommend=1` / `&searchpost=1&fid=`，实测 2026-12-10）。
 *
 * 匿名楼没有用户主页，也没有「该用户在全站的发言」，故匿名楼只给「只看(匿名)」。
 */
function onUserCommand(cmd: string) {
  const uid = props.item.authorid
  // 匿名楼：官方同款——「只看作者」退化为只看该匿名回复
  if (cmd === '只看' && isAnonymous.value) {
    emit('filter-anonymous', props.item.pid)
    return
  }
  switch (cmd) {
    case '只看':
      if (!uid) return
      emit('filter-author', uid)
      return
    case '只看(匿名)':
      emit('filter-anonymous', props.item.pid)
      return
    case '识破匿名':
      if (!isAnonymous.value || !props.item.pid) return
      emit('reveal-anonymous', {
        pid: props.item.pid,
        lou: props.item.lou,
        name: displayName.value,
      })
      return
    case '用户主题':
    case '用户回复': {
      if (isAnonymous.value || !uid) return
      void router.push({
        name: cmd === '用户主题' ? 'user-topics' : 'user-replies',
        params: { uid: String(uid) },
      })
      return
    }
    case '本版主题':
    case '本版精华':
    case '本版回复': {
      if (isAnonymous.value || !uid) return
      const fidValue = props.detail.fid
      // 版面 id 缺失（HTML 降级未解出）时退化为全站发言，避免跳到 /forum/undefined
      if (!fidValue) {
        void router.push({
          name: cmd === '本版回复' ? 'user-replies' : 'user-topics',
          params: { uid: String(uid) },
        })
        return
      }
      void router.push({
        name: cmd === '本版回复' ? 'user-replies' : 'user-topics',
        params: { uid: String(uid) },
        query: {
          fid: String(fidValue),
          ...(cmd === '本版精华' ? { recommend: '1' } : {}),
        },
      })
      return
    }
    default:
      notImplemented(cmd)
  }
}

/** 分享下拉：本地复制 */
function onShareCommand(cmd: string) {
  if (cmd === 'url') copyText(shareUrl.value, '官方地址')
  else if (cmd === 'bbscode') copyText(shareCode.value, '论坛代码')
}

/**
 * 💬 快速回复下拉：回复 / 引用 / 评论。
 *
 * 主楼（`pid=0`）只能「回复主题」：引用与评论都需要具体楼层，菜单项直接禁用。
 */
function onReplyCommand(cmd: string) {
  if (cmd === '回复') emit('reply', props.item.pid)
  else if (cmd === '引用') emit('quote', props.item.pid)
  else if (cmd === '评论') emit('comment', props.item.pid)
  else notImplemented(cmd)
}

/** 楼中楼/热评的 💬：回复 = 评论该贴条，引用 = 以该贴条 pid 发引用回复 */
function onSubCommand(cmd: string, pid: number) {
  if (cmd === '回复评论' || cmd === '回复热评') emit('comment', pid)
  else if (cmd === '引用评论' || cmd === '引用热评') emit('quote', pid)
  else notImplemented(cmd)
}

/** 更多下拉：收藏本楼层 / 源码只读展示 / 编辑历史 / 举报 / 提醒开关 */
function onMoreCommand(cmd: string) {
  if (cmd === '收藏') {
    // 官方 `commonui.favor(e,o,tid,pid)`：楼层「收藏」传本楼 pid，标题变「收藏回复到」；
    // 主楼没有独立 pid（服务端下发 0），此时等价于收藏整帖。
    if (props.item.lou === 0) {
      emit('favor', 0)
      return
    }
    if (props.item.pid) emit('favor', props.item.pid)
    // 缺 pid 是数据问题（楼层数据不全），不是「功能没做」
    else ElMessage.warning('本楼缺少 pid，请刷新后重试')
    return
  }
  if (cmd === '道具') {
    // 官方 `_echoItemMenu`（`userItem.js:292-560`）：楼层道具按 `bit` 决定是作用于
    // 楼作者（`arg=uid`）还是本楼层（`arg=tid\tpid\trecommend`），两种都由父组件
    // 打开的 `ItemUseDialog` 里挑选，故这里只上报本楼的定位信息。
    emit('item-use', {
      tid: props.item.tid,
      pid: props.item.pid,
      authorid: props.item.authorid,
    })
    return
  }
  if (cmd === '源码') {
    showSource()
    return
  }
  if (cmd === '编辑') {
    emit('modify', props.item.pid)
    return
  }
  if (cmd === '编辑历史') {
    openEditHistory()
    return
  }
  if (cmd === '举报') {
    reportVisible.value = true
    return
  }
  if (cmd === '关闭提醒' || cmd === '开启提醒') {
    void toggleNotice(cmd === '关闭提醒')
    return
  }
  notImplemented(cmd)
}

/* ---------------- 编辑历史 / 举报 / 提醒开关 ---------------- */

/** 编辑历史：服务端只允许作者本人或版主查询（他人楼层返回空），故入口只给本人楼层 */
const editHistoryVisible = ref(false)
const reportVisible = ref(false)
const noticeBusy = ref(false)

/**
 * 打开编辑历史弹窗。
 *
 * 服务端只给作者本人（或版主）返回历史，他人楼层一律空对象，所以**他人楼层不提供入口**：
 * 「编辑于 …」文字对本人可点，对他人只是普通文本（点击也不提示「功能暂未开放」）。
 */
function openEditHistory() {
  if (!isOwnPost.value) return
  editHistoryVisible.value = true
}
/** 正在删除的附件下标（-1 = 空闲） */
const attachDeleting = ref(-1)

/**
 * 删除本楼附件（`del_attach`，PostApi.md §4）。
 *
 * 只有作者本人/版主能删；`aid` 要传**落盘文件名**（`AttachItem.fileName`），
 * 传上传串里的 `aid` 服务端会回「无指定附件」（实测 2026-12-10）。
 */
async function delAttach(a: AttachItem, index: number) {
  if (!a.fileName || attachDeleting.value >= 0) return
  try {
    await ElMessageBox.confirm(
      `确定删除附件「${a.name ?? a.fileName}」？删除后无法恢复。`,
      '删除附件',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return // 取消
  }
  attachDeleting.value = index
  try {
    const msg = await deleteAttachment({ fileName: a.fileName, tid: props.item.tid, pid: props.item.pid })
    props.item.attachments.splice(index, 1)
    ElMessage.success(msg || '附件已删除')
    if (!props.item.attachments.length) attachVisible.value = false
  } catch (e) {
    ElMessage.error((e as Error).message || '删除附件失败')
  } finally {
    attachDeleting.value = -1
  }
}

/**
 * 本楼是否处于「不再提示」状态。
 *
 * 依据回复自身的 `type` **位 6**（`ReplyStatus` nohint，见 `utils/topicMisc.ts`
 * 的状态位表；同一位置在楼层信息里也会渲染成「不提示」徽章）。因此菜单只显示
 * 与当前状态相反的那一项，不再同时给「关闭/开启」。
 *
 * 服务端没有可直接查询的 `get_post_tag`（返回静态关闭），所以设置成功后用本地
 * 覆盖值翻转，刷新页面后仍以 `type` 为准。
 */
const noticeOffOverride = ref<boolean>()
const noticeOff = computed(
  () => noticeOffOverride.value ?? !!(Number(props.item.type ?? 0) & (1 << 6)),
)
const noticeAction = computed(() => (noticeOff.value ? '开启提醒' : '关闭提醒'))

/** 关闭 / 开启本楼回复提醒（NoticeApi.md §4，`set_post_tag`）；成功后本地翻转状态 */
async function toggleNotice(off: boolean) {
  if (noticeBusy.value) return
  noticeBusy.value = true
  try {
    const msg = await setPostNotice({
      tid: props.item.tid,
      pid: props.item.pid,
      off,
    })
    noticeOffOverride.value = off
    ElMessage.success(msg || (off ? '已关闭提醒' : '已开启提醒'))
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    noticeBusy.value = false
  }
}

/** IP 属地：开启设置后按需订阅（缓存命中同步回调，未命中入队串行查询）
 *  用 watchEffect 响应设置/作者/缓存变化，兼容设置后开、组件复用与 null 重试。 */
watchEffect(() => {
  if (!settings.showIpLoc || isAnonymous.value || props.item.authorid <= 0) return
  const key = String(props.item.authorid)
  if (!props.ipLocMap) return
  const cur = props.ipLocMap[key]
  if (cur === undefined || cur === null) {
    lookupIpLoc(key, (loc) => emit('ip-loc', key, loc))
  }
})
</script>

<template>
  <div
    class="reply-item"
    :class="{
      punished: item.punished,
      'penalty-2': item.penaltyLevel === 2,
      'penalty-1': item.penaltyLevel === 1,
    }"
  >
    <div :id="`P${item.pid || '0'}`" class="anchor" />
    <!-- 左：作者列 -->
    <div class="author-col">
      <template v-if="!isAnonymous && user">
        <!-- 无头像的用户不补占位头像（只有匿名用户才用占位头像）；设置为「不显示」时整块跳过 -->
        <template v-if="showAvatar">
          <BrokenImage
            v-if="user.avatarUrl && imgBroken(user.avatarUrl)"
            class="avatar avatar-square"
            title="头像加载失败"
          />
          <img
            v-else-if="user.avatarUrl"
            :src="imgSrc(user.avatarUrl)"
            class="avatar"
            :class="[settings.avatarDisplay === 'full' ? 'avatar-full' : 'avatar-square', { 'avatar-static': !canGoUser }]"
            :alt="user.username"
            :title="user.avatarFaceBuffed ? '道具换脸头像（BUFF 131）' : undefined"
            loading="lazy"
            @click="goUser"
            @error="imgErr(user.avatarUrl)"
          />
        </template>
        <router-link
          v-if="canGoUser"
          class="author-name u-link"
          :to="{ name: 'user-center', params: { uid: String(item.authorid) } }"
        >{{ user.username }}</router-link>
        <span v-else class="author-name name-static">{{ user.username }}</span>
        <!-- 账号状态：已注销 / 锁定(注|广|安) / NUKED（__U.bit_data 的位判定） -->
        <el-tooltip v-if="user.accountStatus" :content="user.accountStatus.title" placement="top">
          <span class="acct-badge" :class="`acct-${user.accountStatus.code}`">{{ user.accountStatus.label }}</span>
        </el-tooltip>
        <!-- 用户组 + 声望等级；点击声望查看该用户全部声望明细 -->
        <div v-if="groupName || showReputationEntry" class="meta-row">
          <span v-if="groupName" class="muted">{{ groupName }}<template v-if="user.memberid">({{ user.memberid }})</template></span>
          <span
            v-if="reputationValue !== undefined"
            class="muted rep-entry"
            title="查看全部声望"
            @click="reputationDialogVisible = true"
          >
            {{ reputationLevel ? `${reputationLevel}(${reputationValue})` : reputationValue }}
          </span>
          <span
            v-else-if="showReputationEntry"
            class="muted rep-entry"
            title="查看全部声望"
            @click="reputationDialogVisible = true"
          >声望</span>
        </div>
        <!-- 威望 + 发帖数（发帖 <100 标红） -->
        <div class="meta-row">
          <span class="muted">威望 {{ user.prestige }}</span>
          <span v-if="user.postCount !== undefined" class="muted" :class="{ 'post-low': postCountLow }">发帖 {{ user.postCount }}</span>
        </div>
        <!-- IP 属地（去掉前缀，dark tag）+ 注册时长（不足 3 个月才显示） -->
        <div v-if="ipLoc || registerText" class="meta-row">
          <el-tag v-if="ipLoc" type="primary" effect="dark" size="small" class="ip-tag">{{ ipLoc }}</el-tag>
          <span v-if="registerText" class="muted">注册 {{ registerText }}</span>
        </div>
        <span v-if="user.medals.length" class="medals">
          <el-tooltip v-for="m in user.medals" :key="m.id" :content="`${m.name}：${m.description}`" placement="top">
            <BrokenImage v-if="imgBroken(m.url)" class="medal" :title="`${m.name}加载失败`" />
            <img v-else :src="imgSrc(m.url)" class="medal" :alt="m.name" loading="lazy" @error="imgErr(m.url)" />
          </el-tooltip>
        </span>
      </template>
      <template v-else>
        <!-- 匿名用户：spy 占位头像（不可点击，无用户主页可去）；设置为「不显示」时同样不渲染 -->
        <span v-if="isAnonymous && showAvatar" class="avatar avatar-square avatar-spy">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" aria-hidden="true">
            <!-- 礼帽 -->
            <path d="M7.2 8.6 8.6 4.9A1.6 1.6 0 0 1 10.1 3.8h3.8a1.6 1.6 0 0 1 1.5 1.1l1.4 3.7" fill="currentColor" stroke="none" />
            <rect x="3.4" y="8.2" width="17.2" height="2.4" rx="1.2" fill="currentColor" stroke="none" />
            <!-- 眼镜 -->
            <circle cx="8.4" cy="14.3" r="2.7" />
            <circle cx="15.6" cy="14.3" r="2.7" />
            <path d="M11.1 14.3h1.8" />
            <!-- 领口 -->
            <path d="M9.2 19.6c.9.6 1.9.9 2.8.9s1.9-.3 2.8-.9" stroke-linecap="round" />
          </svg>
        </span>
        <span class="author-name">{{ displayName }}</span>
        <span v-if="isAnonymous" class="muted">匿名</span>
        <span v-else class="muted">（用户信息缺失）</span>
      </template>
    </div>

    <!-- 右：内容列 -->
    <div class="body-col">
      <div class="reply-head">
        <span class="lou" :id="`F${item.lou}`">#{{ item.lou }}</span>
        <span
          v-if="item.pid > 0"
          class="lou lou-pid"
          :class="{ 'pid-active': activePid === item.pid }"
        >{{ item.pid }}</span>
        <!-- 本楼自身被处罚/扣分：实心红标 + 整层高亮，强于下面的主题级弱提示 -->
        <el-tooltip
          v-if="item.penaltyLevel > 0"
          :content="penaltyHint ? `${item.penaltyLevel === 2 ? '本楼被处罚' : '本楼被扣分'}：${penaltyHint}` : ''"
          placement="top"
        >
          <span class="st-badge penalty" :class="{ mild: item.penaltyLevel === 1 }">
            {{ item.penaltyLevel === 2 ? '本楼被处罚' : '本楼被扣分' }}
          </span>
        </el-tooltip>
        <span v-if="item.punished" class="st-badge topic-punish">主题内被处罚</span>
        <span v-for="b in item.statusBadges" :key="b.key" class="st-badge" :class="b.kind">{{ b.label }}</span>
        <span class="spacer" />
        <!-- 赞踩（参考 ReplyAgree：单 tag 分色；真实写请求，服务端 toggle 语义） -->
        <el-tag
          :type="agreeType(item.score)"
          class="agree-tag"
          :class="{ 'rate-busy': rateBusy }"
          size="small"
        >
          <span class="clickable" title="赞（再次点击取消）" @click.stop="rate(1)">赞</span>
          <span class="agree-count">{{ item.score }}</span>
          <span class="clickable" title="踩（再次点击取消）" @click.stop="rate(-1)">踩</span>
        </el-tag>
        <span v-if="item.recommend > 0" class="muted">推荐 {{ item.recommend }}</span>
        <!-- 快速回复：回复 / 引用 / 评论（主楼只能回复主题） -->
        <el-dropdown trigger="click" @command="onReplyCommand">
          <span class="op-icon clickable" title="快速回复">💬</span>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="回复">回复</el-dropdown-item>
              <el-dropdown-item command="引用" :disabled="!item.pid">引用</el-dropdown-item>
              <el-dropdown-item command="评论" :disabled="!item.pid">评论</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <!-- 用户：只看 / 只看(匿名) / 用户主题 / 用户回复 / 本版主题 / 本版精华 / 本版回复 -->
        <!-- 已处于任一「只看」状态时：只看类入口全部隐藏；匿名楼此时菜单为空，直接不渲染入口 -->
        <el-dropdown v-if="showUserMenu" trigger="click" @command="onUserCommand">
          <span class="op-icon clickable" title="只看与查询发言">👤</span>
          <template #dropdown>
            <el-dropdown-menu>
              <!-- 普通楼层只给「只看」，匿名楼层只给「只看(匿名)」——两者语义不同，不并列展示 -->
              <template v-if="!onlyView">
                <el-dropdown-item v-if="!isAnonymous" command="只看">只看</el-dropdown-item>
                <el-dropdown-item v-else command="只看(匿名)">只看(匿名)</el-dropdown-item>
              </template>
              <!-- 匿名楼：与「只看(匿名)」并列，打开实名用户比对弹窗 -->
              <el-dropdown-item v-if="isAnonymous" command="识破匿名" divided>识破匿名</el-dropdown-item>
              <!-- 匿名用户没有主页与全站发言，用户主题/回复类入口只对实名楼层开放 -->
              <template v-if="!isAnonymous">
                <el-dropdown-item :divided="!onlyView" command="用户主题">用户主题</el-dropdown-item>
                <el-dropdown-item command="用户回复">用户回复</el-dropdown-item>
                <el-dropdown-item command="本版主题">本版主题</el-dropdown-item>
                <el-dropdown-item command="本版精华">本版精华</el-dropdown-item>
                <el-dropdown-item command="本版回复">本版回复</el-dropdown-item>
              </template>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <!-- 分享：官方地址 / 论坛代码 -->
        <el-dropdown trigger="click" @command="onShareCommand">
          <span class="op-icon clickable" title="分享">🔗</span>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="url">官方地址</el-dropdown-item>
              <el-dropdown-item command="bbscode">论坛代码</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <!-- 更多：编辑 / 收藏 / 提醒 / 举报 / 道具 / 源码 -->
        <el-dropdown trigger="click" @command="onMoreCommand">
          <span class="op-icon clickable" title="更多操作">⋯</span>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="编辑">编辑</el-dropdown-item>
              <el-dropdown-item command="收藏">收藏</el-dropdown-item>
              <el-dropdown-item v-if="isOwnPost" command="编辑历史">编辑历史</el-dropdown-item>
              <!-- 提醒开关只给与当前状态相反的一项：type 位 6 = 已「不再提示」 -->
              <el-dropdown-item :command="noticeAction">{{ noticeAction }}</el-dropdown-item>
              <el-dropdown-item divided command="举报">举报</el-dropdown-item>
              <el-dropdown-item command="道具">道具</el-dropdown-item>
              <el-dropdown-item command="源码">源码</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>

      <div class="reply-meta">
        <span v-if="item.replyTo" class="muted reply-to u-link" @click="emit('jump-pid', item.replyTo)">
          回复 #{{ item.replyTo }}
        </span>
        <span class="muted">{{ timeText }}</span>
        <!-- 最后编辑时间：紧随发布时间直接显示；本人楼层可点开编辑历史，他人楼层仅文本 -->
        <span
          v-if="item.lastEditTime"
          class="muted"
          :class="{ clickable: isOwnPost }"
          :title="isOwnPost ? '查看编辑历史' : '仅本人楼层可查看编辑历史'"
          @click="openEditHistory"
        >
          编辑于 {{ fmtUnixTimeSec(item.lastEditTime) }}
        </span>
        <span v-if="item.attachments.length" class="muted clickable attach-toggle" @click="attachVisible = true">
          附件({{ item.attachments.length }})
        </span>
        <span v-if="clientText" class="muted client" :title="item.fromClient">{{ clientText }}</span>
      </div>

      <!-- 本楼收到的礼物（`14` / HTML `atItem`）：官方插在帖子信息下方，图标 + 数量 -->
      <div v-if="item.gifts?.length" class="gift-row">
        <el-tooltip
          v-for="g in item.gifts"
          :key="g.id"
          :content="g.count > 1 ? `${g.name} ×${g.count}` : g.name"
          placement="top"
        >
          <span class="gift" :title="g.name">
            <BrokenImage v-if="imgBroken(g.url)" class="gift-icon" :title="`${g.name}加载失败`" />
            <img
              v-else
              :src="imgSrc(g.url)"
              class="gift-icon"
              :alt="g.name"
              loading="lazy"
              @error="imgErr(g.url)"
            />
            <span v-if="g.count > 1" class="gift-count">×{{ g.count }}</span>
          </span>
        </el-tooltip>
      </div>

      <h3 v-if="item.subject" class="reply-subject">{{ item.subject }}</h3>

      <!-- 正文：统一 BBCode 渲染（HTML 降级模式的 postcontent 内容同为 BBCode 源码） -->
      <div
        v-if="item.content"
        class="reply-content"
        :data-reply-pid="item.pid"
        :data-reply-fid="detail.fid"
        :data-reply-tid="item.tid || detail.tid"
      >
        <BbsCodeRender
          :bbcode="item.content"
          :author-id="item.authorid"
          :topic-id="item.tid || detail.tid"
          :post-id="item.pid"
        /><span
          v-if="user?.avatarBuffAppend"
          class="buff-tail"
          :title="`道具换脸小尾巴（BUFF 131 v0=${user.buffs?.[131]?.v0}）`"
          >……{{ user.avatarBuffAppend }}~</span
        >
      </div>
      <div v-else class="reply-content muted">（无正文）</div>

      <!-- 作者签名（设置开启、且非「只看」视角时）：虚线分隔 + BBCode 渲染 -->
      <div v-if="settings.showSignature && !onlyView && !isAnonymous && user?.signature" class="signature">
        <div class="sig-sep" />
        <div class="sig-body">
          <BbsCodeRender :bbcode="user.signature" />
        </div>
      </div>

      <!-- 操作记录（alterinfo 的 L/U/A 段：处罚/取消处罚/评分；编辑时间仍在发布时间旁展示） -->
      <div v-if="item.alterLogs?.length" class="alter-logs">
        <div class="sub-title">操作记录</div>
        <div
          v-for="(log, i) in item.alterLogs"
          :key="i"
          class="alter-log"
          :class="[`tone-${logTone(log)}`, { canceled: log.canceled }]"
        >
          <span class="alter-icon">{{ logIcon(log) }}</span>
          <span class="alter-label">{{ logLabel(log) }}</span>
          <span v-for="(seg, j) in logSegments(log)" :key="j" class="alter-seg">{{ seg }}</span>
          <span v-if="log.canceled" class="alter-canceled">（已撤销）</span>
        </div>
      </div>

      <!-- 楼中楼评论/贴条（comment，数字键对象归一） -->
      <div v-if="item.comments?.length" class="sub-replies">
        <div class="sub-title">评论（{{ item.comments.length }}）</div>
        <div v-for="sub in item.comments" :key="sub.pid" class="sub-item" :id="`P${sub.pid}`">
          <div class="sub-head">
            <router-link
              v-if="canSubUser(sub)"
              class="sub-author u-link"
              :to="{ name: 'user-center', params: { uid: String(sub.authorid) } }"
            >{{ subName(sub) }}</router-link>
            <span v-else class="sub-author">{{ subName(sub) }}</span>
            <span v-for="b in sub.statusBadges" :key="b.key" class="st-badge" :class="b.kind">{{ b.label }}</span>
            <span v-if="sub.commentToId" class="muted">回复 {{ sub.commentToId }}</span>
            <span class="spacer" />
            <el-tag :type="agreeType(sub.score)" size="small" class="sub-agree">
              <span>{{ sub.score }}</span>
              <span v-if="sub.score2 > 0" class="sub-down">/ {{ sub.score2 }}</span>
            </el-tag>
            <span class="muted">{{ subTime(sub) }}</span>
            <el-dropdown trigger="click" @command="(c: string) => onSubCommand(c, sub.pid)">
              <span class="op-icon clickable" title="快速回复">💬</span>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="回复评论">回复</el-dropdown-item>
                  <el-dropdown-item command="引用评论">引用</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>
          <div class="sub-content">
            <BbsCodeRender :bbcode="sub.content ?? ''" strip-reply-to />
          </div>
        </div>
      </div>

      <!-- 热评（hotreply） -->
      <div v-if="item.hotReplies?.length" class="sub-replies hot">
        <div class="sub-title">热评（{{ item.hotReplies.length }}）</div>
        <div v-for="sub in item.hotReplies" :key="sub.pid" class="sub-item" :id="`P${sub.pid}`">
          <div class="sub-head">
            <router-link
              v-if="canSubUser(sub)"
              class="sub-author u-link"
              :to="{ name: 'user-center', params: { uid: String(sub.authorid) } }"
            >{{ subName(sub) }}</router-link>
            <span v-else class="sub-author">{{ subName(sub) }}</span>
            <span v-for="b in sub.statusBadges" :key="b.key" class="st-badge" :class="b.kind">{{ b.label }}</span>
            <span class="spacer" />
            <span class="muted u-link jump" @click="emit('jump-pid', sub.pid)">跳转</span>
            <el-tag :type="agreeType(sub.score)" size="small" class="sub-agree">
              <span>{{ sub.score }}</span>
              <span v-if="sub.score2 > 0" class="sub-down">/ {{ sub.score2 }}</span>
            </el-tag>
            <span class="muted">{{ subTime(sub) }}</span>
            <el-dropdown trigger="click" @command="(c: string) => onSubCommand(c, sub.pid)">
              <span class="op-icon clickable" title="快速回复">💬</span>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="回复热评">回复</el-dropdown-item>
                  <el-dropdown-item command="引用热评">引用</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>
          <div class="sub-content">
            <BbsCodeRender :bbcode="sub.content ?? ''" strip-reply-to />
          </div>
        </div>
      </div>
    </div>

    <!-- 源码弹窗（只读） -->
    <el-dialog v-model="sourceVisible" append-to-body title="BBCode 源码" width="640px">
      <div class="source-text">{{ sourceText }}</div>
    </el-dialog>

    <!-- 附件弹窗：图片（点击预览大图）+ 文件下载 -->
    <el-dialog v-model="attachVisible" append-to-body title="附件列表" width="640px">
      <div v-if="imageAttachs.length" class="attach-images">
        <template v-for="(a, i) in imageAttachs" :key="`${i}-${imgSrc(a.url)}`">
          <BrokenImage v-if="imgBroken(a.url)" class="attach-img" :title="`${a.name}加载失败`" />
          <el-image
            v-else
            :src="imgSrc(a.url)"
            :preview-src-list="attachPreviewList"
            :initial-index="i"
            fit="contain"
            class="attach-img"
            :alt="a.description ?? a.name"
            @error="imgErr(a.url)"
          />
        </template>
      </div>
      <div v-if="fileAttachs.length" class="attach-files">
        <a
          v-for="(a, i) in fileAttachs"
          :key="i"
          class="bb-link attach-file"
          :href="a.url"
          target="_blank"
          rel="noopener noreferrer"
        >
          📎 {{ a.name ?? a.url.split('/').pop() }}
          <span v-if="a.sizeKb" class="muted">（{{ a.sizeKb }} KB）</span>
          <span v-if="a.description" class="muted">　{{ a.description }}</span>
        </a>
      </div>
      <div v-if="!imageAttachs.length && !fileAttachs.length" class="muted">（无附件）</div>
      <!-- 本人楼层：逐条删除（`del_attach`，需落盘文件名） -->
      <div v-if="isOwnPost && item.attachments.length" class="attach-del">
        <div class="sub-title">管理</div>
        <div v-for="(a, i) in item.attachments" :key="`del-${i}`" class="attach-del-row">
          <span class="muted attach-del-name" :title="a.name ?? a.fileName">{{ a.name ?? a.fileName }}</span>
          <el-button
            size="small"
            text
            type="danger"
            :loading="attachDeleting === i"
            :disabled="!a.fileName"
            @click="delAttach(a, i)"
          >
            删除
          </el-button>
        </div>
      </div>
    </el-dialog>

    <!-- 编辑历史（仅本人楼层；服务端他人楼层返回空） -->
    <EditHistoryDialog
      v-if="isOwnPost"
      v-model="editHistoryVisible"
      :tid="item.tid"
      :pid="item.pid"
      :lou="item.lou"
    />
    <!-- 举报：预置理由取自服务端，失败回退安卓端词表 -->
    <ReportDialog
      v-model="reportVisible"
      :tid="item.tid"
      :pid="item.pid"
      :fid="detail.fid"
      :lou="item.lou"
    />
    <!-- 用户全部声望明细（解析 __U[uid].reputation 逗号串 + 本地种类名缓存） -->
    <ReputationDetailDialog
      v-if="user"
      v-model="reputationDialogVisible"
      :username="displayName"
      :reputation="user.reputationRaw"
    />
  </div>
</template>

<style scoped>
.reply-item {
  display: flex;
  gap: 14px;
  padding: 14px 8px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.reply-item.punished {
  /* 主题级弱提示：官方 `sienna`「用户在主题中被处罚」，只留极淡底色 */
  background: rgba(160, 82, 45, 0.045);
}
/* 本楼被处罚 / 扣分：比主题级提示显著得多（左侧实心竖条 + 底色 + 实心徽章） */
.reply-item.penalty-2 {
  background: rgba(211, 47, 47, 0.07);
  box-shadow: inset 4px 0 0 var(--nga-color-danger, #d32f2f);
}
.reply-item.penalty-1 {
  background: rgba(224, 145, 47, 0.07);
  box-shadow: inset 4px 0 0 #e0912f;
}
.anchor {
  position: relative;
  top: -70px;
}
.author-col {
  flex: 0 0 150px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  text-align: center;
}
.avatar {
  border-radius: 6px;
  cursor: pointer;
}
.avatar-square {
  width: 72px;
  height: 72px;
  object-fit: cover;
}
.avatar-full {
  max-width: 160px;
  max-height: 200px;
}
.author-name {
  font-weight: 600;
  color: var(--nga-txt1, #f0edf2);
  word-break: break-all;
}
/* 不可点击（匿名 / 已注销）：去掉手型与悬浮反馈，保留普通文本观感 */
.avatar-static,
.name-static {
  cursor: default;
}
.name-static:hover {
  text-decoration: none;
  opacity: 1;
}
.u-link {
  cursor: pointer;
}
.u-link:hover {
  text-decoration: underline;
}
.muted {
  color: var(--nga-txt2, #8a93a6);
  font-size: 11px;
  line-height: 1.35;
}
.rep-entry {
  cursor: pointer;
}
.rep-entry:hover {
  color: var(--el-color-primary, #409eff);
  text-decoration: underline;
}
/* 作者列元信息按「组+声望」「威望+发帖」「属地+注册时长」三行组织 */
.meta-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
  gap: 2px 6px;
  max-width: 100%;
}
/* 发帖数偏低（<100）：标红提示小号/新号 */
.post-low {
  color: var(--el-color-danger, #f56c6c);
  font-weight: 600;
}
/* IP 属地 tag：dark 效果，压到作者列的字号 */
.ip-tag {
  --el-tag-font-size: 10px;
  height: 17px;
  line-height: 15px;
  padding: 0 5px;
  border-radius: 3px;
}
.medals {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  justify-content: center;
}
.medal {
  width: 20px;
  height: 20px;
}
.body-col {
  flex: 1;
  min-width: 0;
}
.reply-head {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.lou {
  font-weight: 700;
  color: var(--nga-color-primary, #3cb5e2);
}
/* 楼层号旁的 pid：无前缀，字体与楼层号一致 */
.lou-pid {
  font-size: 13px;
  opacity: 0.85;
  border-radius: 3px;
  padding: 0 3px;
  transition: background-color 0.2s, color 0.2s;
}
/* 路由 hash 指向本楼层（#P<pid>）时高亮 pid */
.lou-pid.pid-active {
  opacity: 1;
  color: #1f2430;
  background: var(--nga-color-highlight, #efb973);
  box-shadow: 0 0 0 1px var(--nga-color-highlight, #efb973);
}
/* 账号状态徽章（已注销 / 锁定 / NUKED） */
.acct-badge {
  font-size: 11px;
  line-height: 1.4;
  padding: 0 5px;
  border-radius: 3px;
  border: 1px solid currentColor;
  white-space: nowrap;
}
.acct-discard {
  color: var(--el-text-color-secondary, #909399);
}
.acct-lock {
  color: var(--el-color-warning, #e6a23c);
}
.acct-nuke {
  color: var(--el-color-danger, #f56c6c);
}
/* 匿名占位头像：spy 图标，不可点击 */
.avatar-spy {
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--el-fill-color-dark, #3a4457);
  color: var(--nga-txt2, #8a93a6);
  cursor: default;
}
.avatar-spy svg {
  width: 60%;
  height: 60%;
}
.spacer {
  flex: 1;
}
.clickable {
  cursor: pointer;
}
.op-icon {
  font-size: 14px;
  padding: 0 2px;
  user-select: none;
}
.agree-tag .agree-count {
  margin: 0 4px;
  font-weight: 600;
}
/* 赞踩请求在途：整块置灰并吃掉点击，避免连点来回 toggle */
.agree-tag.rate-busy {
  opacity: 0.55;
  pointer-events: none;
}
.reply-meta {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 4px;
  flex-wrap: wrap;
}
.reply-to {
  color: var(--nga-color-highlight, #efb973);
}
.client {
  max-width: 12em;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
/* 楼层礼物：官方把「对贴道具」图标插在帖子信息下方，尺寸 3em、垂直居中 */
.gift-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
}
.gift {
  display: inline-flex;
  align-items: center;
  gap: 2px;
}
.gift-icon {
  width: 32px;
  height: 32px;
  object-fit: contain;
}
.gift-count {
  font-size: 11px;
  color: var(--nga-txt2, #8a93a6);
}
.reply-subject {
  margin: 8px 0 4px;
  font-size: 15px;
  font-weight: 600;
}
.reply-content {
  margin-top: 6px;
}
/* 换脸道具小尾巴：官方 `[color=silver]……<append>~[/color]`，接在正文末尾行内显示 */
.buff-tail {
  color: #a8b0bd;
  white-space: nowrap;
}
.signature {
  margin-top: 10px;
}
.sig-sep {
  border-top: 1px dashed var(--el-border-color);
  opacity: 0.7;
}
.sig-body {
  margin-top: 6px;
  font-size: 12px;
  color: var(--nga-txt2, #8a93a6);
}
.sub-replies {
  margin-top: 10px;
  border-top: 1px dashed var(--el-border-color);
  padding-top: 8px;
}
/* 操作记录：轻量列表，压在楼中楼评论上方；✗ 红 / ✓ 绿 / ↺ 灰 */
.alter-logs {
  margin-top: 10px;
  border-top: 1px dashed var(--el-border-color);
  padding-top: 8px;
}
.alter-log {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 6px;
  padding: 3px 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--nga-txt2, #8a93a6);
}
.alter-icon {
  font-weight: 700;
}
.alter-label {
  font-weight: 600;
}
.tone-negative .alter-icon,
.tone-negative .alter-label {
  color: var(--el-color-danger, #f56c6c);
}
.tone-positive .alter-icon,
.tone-positive .alter-label {
  color: var(--el-color-success, #67c23a);
}
.tone-neutral .alter-icon,
.tone-neutral .alter-label {
  color: var(--el-color-warning, #e6a23c);
}
.alter-seg {
  color: var(--nga-txt2, #8a93a6);
}
.alter-seg + .alter-seg::before {
  content: '·';
  margin-right: 6px;
  opacity: 0.6;
}
/* 已被 U 段撤销的处罚/扣分：整行置灰划掉，与下面「取消处罚」行对应 */
.alter-log.canceled {
  opacity: 0.75;
}
.alter-log.canceled .alter-icon,
.alter-log.canceled .alter-label,
.alter-log.canceled .alter-seg {
  color: var(--nga-txt2, #8a93a6);
  text-decoration: line-through;
}
.alter-canceled {
  color: var(--el-color-success, #67c23a);
}.sub-replies.hot {
  border-top-color: var(--nga-color-highlight, #efb973);
}
.sub-title {
  font-size: 12px;
  font-weight: 600;
  color: var(--nga-txt2, #8a93a6);
  margin-bottom: 6px;
}
.sub-item {
  padding: 6px 0;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.sub-item:last-child {
  border-bottom: none;
}
.sub-head {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.sub-author {
  font-size: 12px;
  font-weight: 600;
  color: var(--nga-txt1, #f0edf2);
}
.sub-agree {
  font-size: 11px;
}
.sub-down {
  margin-left: 2px;
  color: var(--nga-color-success, #67c23a);
}
.sub-content {
  margin-top: 4px;
  font-size: 13px;
  color: var(--nga-txt1, #f0edf2);
}
.jump {
  color: var(--nga-color-primary, #3cb5e2);
}
/* 「附件(N)」触发字样：可点提示 */
.attach-toggle {
  text-decoration: underline dotted;
  text-underline-offset: 3px;
}
.attach-toggle:hover {
  color: var(--nga-color-link, #80c0c0);
}
.attach-images {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.attach-img {
  width: 180px;
  max-height: 180px;
  border-radius: 4px;
  cursor: pointer;
}
.attach-files {
  margin-top: 8px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.attach-file {
  font-size: 13px;
}
.attach-del {
  margin-top: 10px;
  border-top: 1px dashed #dcdfe6;
  padding-top: 6px;
}
.attach-del-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
}
.attach-del-name {
  max-width: 80%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.source-text {
  white-space: pre-wrap;
  word-break: break-word;
  font-size: 13px;
}
.st-badge {
  font-size: 11px;
  border-radius: 3px;
  padding: 0 4px;
  border: 1px solid;
  white-space: nowrap;
}
.st-badge.warn {
  color: var(--nga-color-danger);
  border-color: var(--nga-color-danger);
}
.st-badge.info {
  color: var(--nga-color-primary);
  border-color: var(--nga-color-primary);
}
/* 本楼被处罚（实心红）/ 被扣分（实心橙）：比主题级弱提示更抢眼 */
.st-badge.penalty {
  color: #fff;
  font-weight: 600;
  background: var(--nga-color-danger, #d32f2f);
  border-color: var(--nga-color-danger, #d32f2f);
}
.st-badge.penalty.mild {
  background: #d9822b;
  border-color: #d9822b;
}
/* 主题级提示：官方 `sienna`「用户在主题中被处罚」的弱化呈现 */
.st-badge.topic-punish {
  color: #a0522d;
  border-color: rgba(160, 82, 45, 0.6);
}
.st-badge.mute {
  color: var(--nga-txt2);
  border-color: var(--nga-txt2);
}
@media (max-width: 640px) {
  .reply-item {
    flex-direction: column;
    gap: 8px;
  }
  .author-col {
    flex: none;
    flex-direction: row;
    flex-wrap: wrap;
    text-align: left;
    justify-content: flex-start;
    align-items: center;
  }
}
</style>
