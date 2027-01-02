<script setup lang="ts">
/**
 * 发帖表单（新主题 / 回复 / 引用 / 编辑共用）
 *
 * 契约：`PostApi.md` §1 prepare、§2 sendPost；官方 `post.js` 的 `genForm`
 * （字段与校验文案）、`commonui.comment_sub`（评论弹窗，独立组件）。
 *
 * 两处入口共用本组件：
 * - **弹窗模式**（`QuickReplyDialog`）：`compact` = true，只保留正文、附件说明与常用开关；
 * - **完整模式**（`PostView`）：完整表单，回复/引用时把被回复楼层（`quoted`，
 *   由页面用 `read.php?pid=` **非 to=1** 请求取回）显示在正文框上方。
 *
 * 与官方一致的细节：
 * - 新主题/编辑：正文少于 3 字提示「内容过短」；回复/引用不再拦最短字数，
 *   不足 6 字时自动在末尾补 `[b][/b]`，满足服务端 6 byte 下限；
 *   评论（贴条）超过 420 字提示「内容过长」；
 * - `prepare.cost_info` 原样展示为消耗提示（匿名/贴条/投票价格），官方页面由
 *   `post.php` 服务端渲染，SPA 重建表单后需自己展示；
 * - `prepare.warning` 逐条红字（贴条消耗等）；
 * - 新主题：匿名 checkbox + 官方那句「匿名发布主题需要5000铜币 … 加重处罚」提示；
 * - 回复/引用：匿名改为**实名 / 一次 / 主题**三选项（2026-12-11）——
 *   一次=仅本条匿名（100 铜币）；主题=本主题内一律匿名，选择按账号记在
 *   localStorage `nga-web-vite:anon-topic:<uid>`（tid 数组），再次进入本主题自动带出，
 *   每条匿名回复仍按 100 铜币计费；选项下方写清三者差别与消耗，并按识破机制
 *   提示：两侧视图楼层号无交集且并集覆盖全帖 90% 以上即判定同一人，混用
 *   实名/匿名会凑出互补，「一次」风险最高、「主题」更难命中；
 * - 灰色分类（版主指定/强制分类）必须出现在标题前缀里，否则提交前拦下。
 * - 正文框粘贴图片（截图 / 复制的图片文件）→ 直接按附件上传（2026-12-13），
 *   与「选择附件」共用 `attach_url` + `auth` 链路，正文不插入任何文本。
 */
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  deleteAttachment,
  fetchRecentAttach,
  fetchTopicKeys,
  hiddenParamOf,
  preparePost,
  sendPost,
  uploadAttachment,
  type ExistingAttachment,
  type PostAction,
  type PrepareInfo,
  type QuotedPreview,
  type SendPostResult,
  type TopicKeyInfo,
  type UploadedAttachment,
} from '@/api/post'
import BbsCodeRender from '@/components/BbsCodeRender.vue'
import BbsCodeToolDialogs from '@/components/BbsCodeToolDialogs.vue'
import LongImageCropDialog from '@/components/LongImageCropDialog.vue'
import PostTextArea from '@/components/PostTextArea.vue'
import {
  LONG_IMAGE_MAX_HEIGHT,
  isCroppableImage,
  loadImageSize,
  sliceImageFile,
  type ImageSize,
  type LongImageCropDecision,
} from '@/utils/longImage'
import {
  officialSmileCompletion,
  thirdPartyEmoteCompletion,
  type CompletionOption,
} from '@/utils/postCompletion'
import { fetchThirdPartyEmoteCategories, type ThirdPartyEmoteCategory } from '@/api/thirdPartyEmote'
import { useAccountsStore } from '@/stores/accounts'
import { useSettingsStore } from '@/stores/settings'
import { SMILE_GROUPS } from '@/utils/smiles-data'
import { displaySrc, imageExhausted, reportImageError } from '@/utils/imageSource'
import BrokenImage from '@/components/BrokenImage.vue'
import { TOOLBAR_COLORS, inverseText } from '@/utils/colorContrast'
import { smartPostPrefill, smartPostSubmit } from '@/utils/smartPost'
import { applySelectedQuote } from '@/utils/selectionQuote'

const props = withDefaults(
  defineProps<{
    action: PostAction
    fid?: number
    tid?: number
    pid?: number
    /** 主题标题（回复/引用 prepare 不回标题时用于上下文） */
    subject?: string
    /** 紧凑模式（弹窗内） */
    compact?: boolean
    /** 被回复/引用的楼层（完整模式由页面取回后传入） */
    quoted?: QuotedPreview | null
    quotedLoading?: boolean
    quotedError?: string
    /** 正文选区引用：用选中文本替换官方引用正文（已转义）；普通引用为空串 */
    quoteSelection?: string
    submitText?: string
    autoFocus?: boolean
  }>(),
  {
    fid: 0,
    tid: 0,
    pid: 0,
    subject: '',
    compact: false,
    quoted: null,
    quotedLoading: false,
    quotedError: '',
    quoteSelection: '',
    submitText: '',
    autoFocus: true,
  },
)
const emit = defineEmits<{
  (e: 'success', result: SendPostResult): void
  (e: 'cancel'): void
}>()

const accounts = useAccountsStore()
const settings = useSettingsStore()

const prepare = ref<PrepareInfo>()
const preparing = ref(false)
const prepareError = ref('')
const submitting = ref(false)
const submitError = ref('')

const subject = ref('')
const content = ref('')
/** 匿名发帖（仅新主题；官方 `post.js` 的 checkbox 语义，5000 铜币） */
const anony = ref(false)
/**
 * 回复界面的匿名三选项（2026-12-11 用户需求）：
 * - `none`  实名：不匿名；
 * - `once`  一次：仅本条回复匿名（100 铜币），本主题其他回复仍实名；
 * - `topic` 主题：本主题内一律匿名，选择按「账号」记在 localStorage，
 *   再次进入同一主题时自动带出（每条匿名回复仍按 100 铜币计费）。
 */
type AnonyMode = 'none' | 'once' | 'topic'
const anonyMode = ref<AnonyMode>('none')
/**
 * 隐藏内容（仅版主可见）：当前勾选 + 初始隐藏态（来自 prepare，决定提交 1 / 2 / 不下发）。
 * 官方 genForm 对 new/reply/quote/modify 四种表单都渲染该勾选（post.js 表单行 o_hidden 无模式条件），
 * 普通账号也可见可勾选，不按 ifModerator 屏蔽。
 */
const hiddenChecked = ref(false)
const initialHidden = ref(false)
/**
 * 投票创建（12.8，官方 `post.js:2124-2225`、`common.js:436-442`）。
 *
 * 只在**发新主题**时出现（官方：`mode==__NEW || (__MODIFY && !pid && !topic_vote)`；
 * 本站不改既有投票，编辑主楼时不显示，避免误覆盖）。
 * - `voteType` 用字符串承接 select 的 `''`（无投票）/`'0'` 投票/`'1'` 投注/`'2'` 评分；
 * - `voteView` 走 `post_opt` 位（1 提交后可见 → 2048、2 结束后可见 → 4096），
 *   两种情况都要求填 `voteEnd`（官方前置校验）。
 */
const voteType = ref<'' | '0' | '1' | '2'>('')
const voteContent = ref('')
const voteMax = ref<number | undefined>(1)
const voteEnd = ref<number | undefined>()
const voteBetMin = ref<number | undefined>()
const voteBetMax = ref<number | undefined>()
const voteLimit = ref<number | undefined>()
const voteView = ref<0 | 1 | 2>(0)
const voteOn = computed(() => isNew.value && voteType.value !== '')
const voteNeedsBet = computed(() => voteType.value === '1' || voteType.value === '2')
const showPreview = ref(false)
const quotedOpen = ref(true)
/** 正文编辑器（PostTextArea 实例：bracket/insertAt/replaceRange/getSelection/focus） */
const taRef = ref<InstanceType<typeof PostTextArea>>()
/**
 * 自动补全规则：官方表情（@，带图预览）+ 第三方表情（#，异步加载成功后并入，
 * 失败仅少一组候选不影响发帖）；BBCode 与颜色（[）内置在 PostTextArea。
 * 第三方数据同时供「第三方表情」弹窗使用；设置页禁用的分组在此一并过滤。
 */
const thirdPartyCatsRaw = ref<ThirdPartyEmoteCategory[]>()
const thirdPartyLoading = ref(false)
const thirdPartyError = ref('')
const thirdPartyOptions = ref<CompletionOption[]>([])

/** 已禁用的官方表情组 id（设置项 `official:<组id>`） */
const disabledOfficialGroupIds = computed(
  () =>
    new Set(
      settings.settings.disabledEmoteGroups
        .filter((k) => k.startsWith('official:'))
        .map((k) => k.slice('official:'.length)),
    ),
)

/** 第三方分组 key，与设置页「表情包管理」保持一致 */
function thirdGroupKey(catName: string, groupName: string): string {
  return `third:${catName}/${groupName}`
}

/** 过滤掉被禁用的第三方分组（空分类直接丢弃） */
const thirdPartyCats = computed(() =>
  (thirdPartyCatsRaw.value ?? [])
    .map((cat) => ({
      ...cat,
      groups: cat.groups.filter(
        (g) => !settings.settings.disabledEmoteGroups.includes(thirdGroupKey(cat.name, g.name)),
      ),
    }))
    .filter((cat) => cat.groups.length > 0),
)

function loadThirdParty() {
  if (thirdPartyLoading.value || thirdPartyCatsRaw.value) return
  thirdPartyLoading.value = true
  thirdPartyError.value = ''
  fetchThirdPartyEmoteCategories()
    .then((cats) => {
      thirdPartyCatsRaw.value = cats
    })
    .catch((e) => {
      thirdPartyError.value = errText(e)
      console.warn('[PostForm] 第三方表情加载失败', e)
    })
    .finally(() => {
      thirdPartyLoading.value = false
    })
}
void loadThirdParty()

watch(
  thirdPartyCats,
  (cats) => {
    thirdPartyOptions.value = thirdPartyCatsRaw.value ? [thirdPartyEmoteCompletion(cats)] : []
  },
  { immediate: true },
)
const autoCompletionOptions = computed(() => [
  officialSmileCompletion(disabledOfficialGroupIds.value),
  ...thirdPartyOptions.value,
])

/* ── 表情弹窗：官方 / 第三方各自独立按钮 + 弹窗 ── */

/** 第三方组扁平列表：name 用「分类/组名」防跨分类重名 */
const thirdPartyTabs = computed(() =>
  thirdPartyCats.value.flatMap((cat) =>
    cat.groups.map((g) => ({
      name: `${cat.name}/${g.name}`,
      label: g.name,
      category: cat.name,
      data: g.data,
    })),
  ),
)
const thirdPartyGroup = ref('')
/** 默认选中第一个第三方组；分组被禁用后自动退回第一个可用组 */
watch(
  thirdPartyTabs,
  (tabs) => {
    if (!tabs.length) {
      thirdPartyGroup.value = ''
      return
    }
    if (!tabs.some((t) => t.name === thirdPartyGroup.value)) thirdPartyGroup.value = tabs[0].name
  },
  { immediate: true },
)
const currentThirdParty = computed(() => thirdPartyTabs.value.find((t) => t.name === thirdPartyGroup.value))

const keys = ref<TopicKeyInfo[]>([])
const keyName = ref('')
const officialSmileVisible = ref(false)
const thirdSmileVisible = ref(false)
/** 弹窗内勾选后，选表情不关闭弹窗（默认关闭） */
const officialKeepOpen = ref(false)
const thirdKeepOpen = ref(false)
const smileGroup = ref(Object.keys(SMILE_GROUPS)[0] ?? '0')

const isNew = computed(() => props.action === 'new')
const isModify = computed(() => props.action === 'modify')
// 标题输入框：官方 `genForm` 对 new/reply/quote/modify 一致显示（回复/引用可留空）；
// 必填仅新主题（官方 `action == __NEW && subject.length < 1`），编辑主楼沿用原校验。
const showSubject = computed(() => true)
const requireSubject = computed(() => isNew.value || (isModify.value && props.pid <= 0))
const subjectPlaceholder = computed(() => (requireSubject.value ? '标题' : '标题（可选）'))
const isQuoteLike = computed(() => props.action === 'reply' || props.action === 'quote')
const needQuoted = computed(() => isQuoteLike.value && props.pid > 0)
/**
 * 「超过修改时限，只能续写」状态（官方 `post.js:1949-1954`）。
 *
 * 服务端 `prepare(action=modify)` 回 `modify_append`（1=追加到末尾 / 2=追加到开头），
 * 且此时 `content` 为空串、另给 `content_org` 原文；正文框里只填"要追加的内容"，
 * 提交时把用户选的 1/2 作为 `modify_append` 回传。
 * `[实测]` 2026-12-11 `pid=835170143`：两个位置都生效，服务端会自己插入
 * `===yyyy-MM-dd HH:mm===` 时间分隔线（开头插两条、末尾补一条），**客户端不要自带时间戳**。
 */
const appendMode = computed(() => isModify.value && (prepare.value?.modifyAppend ?? 0) > 0)
/** 追加位置：1 末尾（默认，官方 select 的第一项）/ 2 开头 */
const appendPos = ref(1)
const orgOpen = ref(false)
const actionTitle = computed(
  () =>
    ({ new: '发布新主题', reply: '回复主题', quote: '引用回复', modify: '编辑帖子' } as Record<string, string>)[
      props.action
    ],
)
const topicSubject = computed(() => prepare.value?.subject || props.subject)
const costInfo = computed(() => prepare.value?.costInfo ?? '')
const warnings = computed(() => prepare.value?.warnings ?? [])
const grayKeys = computed(() => keys.value.filter((k) => k.gray))
const textLength = computed(() => content.value.length)
const submitLabel = computed(() =>
  props.submitText || (appendMode.value ? '追加' : isModify.value ? '保存修改' : '发表'),
)
const anonyCost = computed(() => (isNew.value ? '5000铜币' : '100铜币'))
/** 提交时的匿名开关：新主题用 checkbox，回复/引用用三选项 */
const anonyForSubmit = computed(() => (isNew.value ? anony.value : anonyMode.value !== 'none'))

/* ── 主题内总是匿名：按账号记忆 ───────────────────────── */

/** `nga-web-vite:anon-topic:<uid>` → 选择「主题」匿名的 tid 数组 */
const LS_ANON_TOPIC = 'nga-web-vite:anon-topic'

function readAnonTopics(uid: string): number[] {
  try {
    const raw = localStorage.getItem(`${LS_ANON_TOPIC}:${uid}`)
    const arr: unknown = raw ? JSON.parse(raw) : []
    return Array.isArray(arr) ? arr.map(Number).filter((n) => Number.isFinite(n) && n > 0) : []
  } catch {
    return []
  }
}

function writeAnonTopics(uid: string, tids: number[]) {
  try {
    localStorage.setItem(`${LS_ANON_TOPIC}:${uid}`, JSON.stringify([...new Set(tids)]))
  } catch {
    /* 隐私模式等写入失败：不记忆即可，不影响本次选择 */
  }
}

/** 换账号 / 换主题时按记忆重算，避免把上个主题的选择带过来 */
function syncAnonMode() {
  if (isNew.value || isModify.value || !props.tid) return
  const uid = accounts.activeUid
  const remembered = !!uid && readAnonTopics(uid).includes(props.tid)
  anonyMode.value = remembered ? 'topic' : 'none'
}

/**
 * 切换选项：只有「主题」「实名」会改写记忆——
 * - 主题：记住本主题（下次进来直接带出）；
 * - 实名：取消本主题的记住（用户明确不要匿名了）；
 * - 一次：只作用于本条，「主题」的记忆保持不动（临时实名/匿名一次不该冲掉整帖设置）。
 */
function onAnonyModeChange(value: string | number | boolean | undefined) {
  const mode: AnonyMode = value === 'once' || value === 'topic' ? value : 'none'
  anonyMode.value = mode
  if (mode === 'once') return
  const uid = accounts.activeUid
  if (!uid || !props.tid) return
  const tids = readAnonTopics(uid).filter((t) => t !== props.tid)
  if (mode === 'topic') tids.push(props.tid)
  writeAnonTopics(uid, tids)
}

watch([() => props.tid, () => accounts.activeUid], syncAnonMode, { immediate: true })
/** 提示文案里的账号名 */
const anonyAccountLabel = computed(() => accounts.active?.label || accounts.activeUid || '当前账号')
const currentSmiles = computed(() => SMILE_GROUPS[smileGroup.value]?.smiles ?? [])
/** 官方表情分组：过滤掉设置页禁用的组 */
const smileTabs = computed(() =>
  Object.entries(SMILE_GROUPS)
    .filter(([id]) => !disabledOfficialGroupIds.value.has(id))
    .map(([id, g]) => ({ id, name: g.name })),
)
/** 分组被禁用或尚未加载时，自动落到第一个可用官方组 */
watch(
  smileTabs,
  (tabs) => {
    if (!tabs.length) return
    if (!tabs.some((t) => t.id === smileGroup.value)) smileGroup.value = tabs[0].id
  },
  { immediate: true },
)

function openOfficialSmiles() {
  officialSmileVisible.value = true
}

function openThirdSmiles() {
  thirdSmileVisible.value = true
  loadThirdParty()
}

/* ── prepare ───────────────────────────────────────────── */

function errText(e: unknown): string {
  return e instanceof Error ? e.message : String(e)
}

/** 标题里已有的分类前缀（只认服务端给的分类名，避免把普通方括号当分类） */
function keyOfSubject(title: string): string {
  const m = /^\s*\[([^\]]+)\]/.exec(title)
  if (!m) return ''
  return keys.value.some((k) => k.name === m[1]) ? m[1] : ''
}

async function loadPrepare() {
  preparing.value = true
  prepareError.value = ''
  submitError.value = ''
  try {
    const info = await preparePost({
      action: props.action,
      fid: props.fid || undefined,
      tid: props.tid || undefined,
      pid: props.pid || undefined,
    })
    prepare.value = info
    // 编辑已隐藏帖时回显勾选（new/reply/quote 恒为 false）
    initialHidden.value = info.hidden
    hiddenChecked.value = info.hidden
    subject.value = info.subject
    // 发帖预填优化只处理回复 / 引用 / 编辑的预填正文，新主题正文保持原样
    const prefill =
      props.action === 'new'
        ? info.content
        : smartPostPrefill(info.content, settings.settings.smartPostPrefillOptimize)
    // 正文选区「引用」：官方引用块保留模板头，正文替换成选中部分
    content.value =
      props.action === 'quote' && props.quoteSelection
        ? applySelectedQuote(
            prefill,
            props.quoteSelection,
            props.quoted,
            props.tid || info.tid || 0,
            props.pid || info.pid || 0,
          )
        : prefill
    // 编辑模式带出已有附件（服务端会保留，这里只用于展示与单条删除）。
    // 超时续写态**同样列出**：删除与否由服务端裁决，被拒时把原话透给用户，不做前端预判
    existingAttachList.value = isModify.value ? info.existingAttachments : []
    // 服务端给了初始追加位置（1/2）就跟随，否则默认末尾
    appendPos.value = info.modifyAppend === 2 ? 2 : 1
    attachList.value = []
    if (isNew.value && info.fid) void loadKeys(info.fid)
    // 最近附件（12.6）：回复 / 引用 / 编辑才有「主题内附件」，新主题跳过
    if (!isNew.value) void loadRecentAttach(info.tid || props.tid || 0)
    if (props.autoFocus) void nextTick(() => taRef.value?.focus())
  } catch (e) {
    prepareError.value = errText(e)
    prepare.value = undefined
    initialHidden.value = false
    hiddenChecked.value = false
  } finally {
    preparing.value = false
  }
}

async function loadKeys(fid: number) {
  keys.value = await fetchTopicKeys(fid)
  keyName.value = keyOfSubject(subject.value)
}

onMounted(() => void loadPrepare())
watch(
  () => [props.action, props.fid, props.tid, props.pid, props.quoteSelection],
  () => void loadPrepare(),
)

/* ── 标题 / 分类 ───────────────────────────────────────── */

/** 分类以 `[名称]` 前缀写在标题里（官方同款）；切换时替换已有前缀，保留正文标题 */
function onKeyChange(name: string) {
  const stripped = subject.value.trim().replace(/^\[[^\]]+\]\s*/, '')
  subject.value = name ? `[${name}]${stripped}` : stripped
}

/* ── BBCode 工具栏 ─────────────────────────────────────── */

function surround(before: string, after = before) {
  taRef.value?.bracket(before, after)
}

function insertText(text: string) {
  taRef.value?.insertAt(text)
}

/**
 * 颜色项：`hex` 是 `[color=…]` 取值对应的 CSS 颜色（渲染端直接把它当作 CSS 颜色，
 * 见 `BbsCodeRender` 的 `case 'color'`），用于下拉项的色块底色；色块文字取其反色，
 * 见 `utils/colorContrast.ts`。
 */
const COLORS = TOOLBAR_COLORS
const SIZES = ['50%', '80%', '110%', '130%', '150%', '200%']

function onColor(cmd: string) {
  surround(`[color=${cmd}]`, '[/color]')
}
function onSize(cmd: string) {
  surround(`[size=${cmd}]`, '[/size]')
}

/* ── 插入类弹窗（折叠 / 列表 / 表格 / 骰子，见 BbsCodeToolDialogs）─── */

type ToolKind = 'collapse' | 'list' | 'table' | 'dice'

const toolDialogs = ref<InstanceType<typeof BbsCodeToolDialogs>>()
/** 打开弹窗时的光标区间：弹窗里的输入框会夺走焦点，插入时按这里记录的区间替换 */
let pendingSel: { start: number; end: number } | null = null

/** 打开插入弹窗，并把当前选区带进去（折叠作正文、列表按行拆条目） */
function openTool(kind: ToolKind) {
  const sel = taRef.value?.getSelection() ?? { start: content.value.length, end: content.value.length }
  pendingSel = sel
  toolDialogs.value?.open(kind, content.value.slice(sel.start, sel.end))
}

/** 弹窗确认：按记录的区间替换文本（`cursor` 为插入后光标的相对偏移，缺省落在末尾） */
function insertFromDialog(text: string, cursor?: number) {
  const sel = pendingSel
  pendingSel = null
  if (!sel) {
    content.value += text
    return
  }
  taRef.value?.replaceRange(sel.start, sel.end, text, cursor)
}

async function addLink() {
  const sel = taRef.value?.getSelection() ?? { start: 0, end: 0 }
  const selected = content.value.slice(sel.start, sel.end)
  try {
    const { value } = await ElMessageBox.prompt('链接地址（选中文字时作为显示文本）', '插入链接', {
      inputPlaceholder: 'https://…',
      inputPattern: /^https?:\/\/.+/i,
      inputErrorMessage: '请输入 http(s) 地址',
    })
    const url = value.trim()
    insertText(`[url=${url}]${selected.trim() || url}[/url]`)
  } catch {
    /* 取消 */
  }
}

async function addImage() {
  try {
    const { value } = await ElMessageBox.prompt('图片地址（http/https）', '插入图片', {
      inputPlaceholder: 'https://…',
      inputPattern: /^https?:\/\/.+/i,
      inputErrorMessage: '请输入 http(s) 地址',
    })
    insertText(`[img]${value.trim()}[/img]`)
  } catch {
    /* 取消 */
  }
}

function addSmile(code: string, kind: 'official' | 'third') {
  insertText(code)
  if (kind === 'official') {
    if (!officialKeepOpen.value) officialSmileVisible.value = false
  } else if (!thirdKeepOpen.value) {
    thirdSmileVisible.value = false
  }
}

/* ── 附件（12.4 / 编辑界面）────────────────────────────────
 * 契约：`uploadAttachment`（PostApi.md §3）、`deleteAttachment`（§4）：
 * - 每次上传一个文件，响应给 `attachments`（`~` 分隔键值串）与 `attachments_check`；
 * - 多个附件按官方 `add1Attach` 的累积方式：**各自后面补 `\t`** 拼成一个串；
 * - 未随帖发布的附件是临时文件，服务端会自动清理，本地移除即可；
 * - **编辑（modify）同样可加附件**：`[实测]` 2026-12-10 在 `pid=890499861`（原带 1 张）
 *   上带新附件提交 modify，回读 `attachs` 变为 2 项——`attachments` 是**追加**语义，
 *   已有附件由服务端保留（不带该参数也不会被移除）；官方 modify 页把已有附件渲染成
 *   带「删除附件」按钮的列表（`post.js:2440-2445`），删除走 `del_attach`。
 */
interface AttachEntry {
  att: UploadedAttachment
  /** 服务端返回的单条 `attachments` 串 */
  raw: string
  /** 服务端返回的 `attachments_check` */
  check: string
  /** 原始 File，仅用于插入正文时读取图片尺寸 */
  file?: File
}

const attachList = ref<AttachEntry[]>([])
/** 已挂在本帖上的附件（仅编辑模式有值，删除即服务端删除） */
const existingAttachList = ref<ExistingAttachment[]>([])
const deletingAttach = ref('')
const uploading = ref(false)
/** 上传 / 裁剪进度文案（批量或长图时显示在附件区说明位置） */
const uploadProgress = ref('')
const attachInput = ref<HTMLInputElement>()

/* ── 长图裁剪弹窗请求（同一时刻只弹一张，Promise 等待用户决定）── */
interface CropPrompt {
  file: File
  size: ImageSize
  queueIndex: number
  queueTotal: number
  resolve: (d: LongImageCropDecision) => void
}
const cropPrompt = ref<CropPrompt | null>(null)

function askCropDecision(
  file: File,
  size: ImageSize,
  queueIndex: number,
  queueTotal: number,
): Promise<LongImageCropDecision> {
  return new Promise((resolve) => {
    cropPrompt.value = { file, size, queueIndex, queueTotal, resolve }
  })
}

function onCropDecided(d: LongImageCropDecision) {
  const p = cropPrompt.value
  cropPrompt.value = null
  p?.resolve(d)
}

const attachmentsRaw = computed(() =>
  attachList.value.length ? attachList.value.map((a) => a.raw).join('\t') : undefined,
)
const attachmentsCheck = computed(() =>
  attachList.value.length ? attachList.value.map((a) => a.check).join('\t') : undefined,
)
// 编辑模式也允许加附件：`attachments` 是追加语义（实测），不会覆盖已有附件。
// 超时续写态**同样允许**：`[实测]` 2026-12-11 `pid=719421529` 在超时楼新增附件可正常登记
// （`attachs` 出现新文件）；只有「删除已发布附件」会被服务端拒绝：
// `超过修改时限，如需删除请联系版主`（且该校验先于附件查找，传任何 aid 都一样）。
// 这类结果不在前端预判，交由服务端返回、由 ElMessage 透出原话。
const attachAllowed = computed(() => !!prepare.value?.attachUrl)

function pickAttach() {
  attachInput.value?.click()
}

/** 一轮上传中的单个文件（长图切出的多段共用一个 `autoInsertGroup`，上传完成后连排插入正文） */
interface UploadPlanItem {
  file: File
  autoInsertGroup: number | null
}

/**
 * 上传一批文件为附件（「选择附件」与「粘贴图片」共用同一条链路）。
 *
 * 长图裁剪（2027-01，与 Android 端同口径）：
 * 1. 静态位图高度 > 2000px 时，先逐个弹窗让用户决定：裁剪并上传（按切点切成多段，每段 ≤ 2000px）/
 *    原图上传 / 取消（这张不传）；
 * 2. 全部决定后按原选择顺序统一走既有 `uploadAttachment` 串行上传；
 * 3. 勾选「裁剪上传后自动插入正文」的段全部上传成功后，按顺序一次性连排插入 `[img]`（每段一行、不空行），
 *    并在外面套一层 `[quote][collapse=长图折叠]…[/collapse][/quote]` 折叠块（每张长图一组）；
 * 4. 中途某段上传失败：停止后续上传，已成功的保留在附件列表，残缺的长图组不自动插入正文。
 */
async function uploadFiles(files: File[]) {
  if (!files.length) return
  const info = prepare.value
  if (!info?.attachUrl || !info.auth) {
    ElMessage.warning('当前状态不能上传附件')
    return
  }
  uploading.value = true
  uploadProgress.value = ''
  try {
    /* 1. 识别长图（保持选择顺序；读尺寸失败按普通文件走原流程） */
    const tall: { file: File; size: ImageSize }[] = []
    for (const file of files) {
      if (!isCroppableImage(file)) continue
      let size: ImageSize | null = null
      try {
        size = await loadImageSize(file)
      } catch {
        size = null
      }
      if (size && size.height > LONG_IMAGE_MAX_HEIGHT) tall.push({ file, size })
    }

    /* 2. 长图逐个弹窗询问（`original` / `cancel` / `slices` 切点） */
    const decisions = new Map<File, LongImageCropDecision>()
    for (let i = 0; i < tall.length; i += 1) {
      const t = tall[i]
      decisions.set(t.file, await askCropDecision(t.file, t.size, i + 1, tall.length))
    }

    /* 3. 按原始顺序生成上传计划（长图在此时才真正切图） */
    const plan: UploadPlanItem[] = []
    let groupSeq = 0
    let cropFailures = 0
    for (const file of files) {
      const d = decisions.get(file)
      if (!d || d.kind === 'original') {
        plan.push({ file, autoInsertGroup: null })
        continue
      }
      if (d.kind === 'cancel') continue
      uploadProgress.value = `正在裁剪长图：${file.name}`
      let pieces: File[]
      try {
        pieces = await sliceImageFile(file, d.cuts)
      } catch (err) {
        cropFailures += 1
        ElMessage.error(`长图裁剪失败（${file.name}）：${err instanceof Error ? err.message : String(err)}`)
        continue
      }
      const group = d.autoInsert ? ++groupSeq : null
      for (const piece of pieces) plan.push({ file: piece, autoInsertGroup: group })
    }
    if (!plan.length) {
      if (cropFailures === 0) ElMessage.info('已取消上传')
      return
    }

    /* 4. 串行上传（中途失败停止后续，已成功的留在附件列表） */
    const uploaded: { entry: AttachEntry; group: number | null }[] = []
    let aborted = false
    try {
      for (let i = 0; i < plan.length; i += 1) {
        const item = plan[i]
        uploadProgress.value =
          plan.length > 1 ? `正在上传 ${i + 1}/${plan.length}…` : `正在上传：${item.file.name}`
        const r = await uploadAttachment({
          attachUrl: info.attachUrl,
          auth: info.auth,
          fid: info.fid || props.fid,
          file: item.file,
        })
        const entry: AttachEntry = {
          att: r.attachment,
          raw: r.attachments,
          check: r.attachmentsCheck,
          file: item.file,
        }
        attachList.value.push(entry)
        uploaded.push({ entry, group: item.autoInsertGroup })
      }
    } catch (err) {
      aborted = true
      const msg = err instanceof Error ? err.message : String(err)
      const done = uploaded.length
      if (plan.length > 1) {
        ElMessage.error(
          `第 ${done + 1}/${plan.length} 个附件上传失败：${msg}（已上传的 ${done} 个保留在附件列表）`,
        )
      } else {
        ElMessage.error(msg)
      }
    }

    /* 5. 完整的自动插入组：按组顺序一次性连排插入正文（外包 [quote][collapse=长图折叠]） */
    let insertedGroups = 0
    if (groupSeq > 0) {
      const groups = new Map<number, { total: number; entries: AttachEntry[] }>()
      for (const item of plan) {
        if (item.autoInsertGroup == null) continue
        const g = groups.get(item.autoInsertGroup) ?? { total: 0, entries: [] }
        g.total += 1
        groups.set(item.autoInsertGroup, g)
      }
      for (const u of uploaded) {
        if (u.group == null) continue
        groups.get(u.group)?.entries.push(u.entry)
      }
      const ordered = [...groups.entries()].sort((a, b) => a[0] - b[0])
      for (const [, g] of ordered) {
        if (!g.entries.length) continue
        // 中途失败导致残缺的长图组不自动插入，避免正文出现缺段的图
        if (aborted && g.entries.length < g.total) continue
        const lines = g.entries.map((entry) => `[img]${newAttachTarget(entry).url}[/img]`)
        const block = `[quote][collapse=长图折叠]\n${lines.join('\n')}\n[/collapse][/quote]`
        await insertBbCodeText(`\n${block}\n`)
        insertedGroups += 1
      }
    }

    if (!aborted) {
      if (insertedGroups > 0) {
        ElMessage.success(`附件已上传，长图已按顺序插入正文（发布后才会挂到帖子里）`)
      } else if (plan.length > 1) {
        ElMessage.success(`已上传 ${plan.length} 个附件（发布后才会挂到帖子里）`)
      } else {
        ElMessage.success('附件已上传（发布后才会挂到帖子里）')
      }
    }
  } finally {
    uploading.value = false
    uploadProgress.value = ''
  }
}

async function onAttachFiles(e: Event) {
  const input = e.target as HTMLInputElement
  const files = Array.from(input.files ?? [])
  input.value = ''
  await uploadFiles(files)
}

/* ── 粘贴图片 → 上传为附件（2026-12-13）──────────────────
 * 在正文框里 Ctrl+V 一张图片（截图 / 复制的图片文件）时，不往正文塞任何文本，
 * 直接按附件上传：与「选择附件」同一条 `attach_url` + `auth` 链路，
 * 上传成功后进入附件列表（发布时随帖带上，需要插图再从附件里点「插入正文」）。
 */
const IMAGE_EXT: Record<string, string> = {
  'image/png': 'png',
  'image/jpeg': 'jpg',
  'image/gif': 'gif',
  'image/webp': 'webp',
  'image/bmp': 'bmp',
  'image/avif': 'avif',
}

/** 剪贴板文件常没有可用后缀（Chrome 固定给 `image.png`），按 MIME 补一个再上传 */
function normalizePastedImage(f: File, i: number): File {
  if (/\.[a-z0-9]{2,5}$/i.test(f.name)) return f
  const ext = IMAGE_EXT[f.type.toLowerCase()] ?? 'png'
  const stamp = new Date().toISOString().replace(/[-:T]/g, '').slice(0, 14)
  return new File([f], `paste-${stamp}-${i + 1}.${ext}`, { type: f.type })
}

async function onPasteImage(files: File[]) {
  if (!files.length) return
  if (!attachAllowed.value) {
    ElMessage.warning(preparing.value ? '表单准备中，请稍候再粘贴图片' : '当前状态不能上传附件')
    return
  }
  await uploadFiles(files.map(normalizePastedImage))
}

/** 本地移除（未发布的附件无需调服务端删除，临时文件会过期清理） */
function removeAttach(i: number) {
  attachList.value.splice(i, 1)
}

/** 插入正文时统一使用的附件地址信息 */
interface InsertAttachTarget {
  /** BBCode 内使用的相对地址（`./mon_...`） */
  url: string
  isImg: boolean
  /** 服务端缩略图位（官方 `getDispThumb` 的 bitmask） */
  thumb?: string
}

interface AttachSizeOption {
  /** 追加在原图地址后的后缀（官方同款） */
  suffix: string
  /** 官方下拉文案 */
  label: string
}

/**
 * 官方 `post.js` 的 `add1Attach.getDispThumb`：
 * 按 `thumb` bitmask 生成可用缩略图后缀，插入时直接拼在**原图地址后面**。
 * 例：`./mon_x/file.jpg` + `.thumb.jpg` → `./mon_x/file.jpg.thumb.jpg`。
 */
function attachSizeOptions(thumb?: string): AttachSizeOption[] {
  const t = Number.parseInt(String(thumb ?? ''), 10) || 0
  const out: AttachSizeOption[] = []
  if (!t) return out
  if (t & 64) out.push({ suffix: '.medium.jpg', label: '640x?' })
  if (t & 32 || t === 1) out.push({ suffix: '.thumb.jpg', label: '320x240' })
  if (t & 16 || t === 2) out.push({ suffix: '.thumb_s.jpg', label: '130x97' })
  if (t & 8 || t === 3) out.push({ suffix: '.thumb_ss.jpg', label: '60x45' })
  return out
}

function existingAttachTarget(a: ExistingAttachment): InsertAttachTarget {
  return { url: `./${a.url.replace(/^\.?\//, '')}`, isImg: a.isImg, thumb: a.thumb }
}

function newAttachTarget(a: AttachEntry): InsertAttachTarget {
  const path = `${a.att.path}/${a.att.name}`.replace(/^\.?\//, '')
  return { url: `./${path}`, isImg: a.att.isImg, thumb: a.att.thumb }
}

/**
 * 把一段原始 BBCode 插到正文光标处（图片插入与长图切片连排插入共用）。
 * 预览态先切回编辑器，再在下一帧插入。
 */
async function insertBbCodeText(snippet: string) {
  if (showPreview.value) showPreview.value = false
  await nextTick()
  if (taRef.value) {
    taRef.value.insertAt(snippet)
    taRef.value.focus()
  } else {
    content.value += snippet
  }
}

/**
 * 把附件插入正文光标处。
 *
 * - 图片：`[img]原图地址+尺寸后缀[/img]`；`suffix` 为空表示完整大小；
 * - 非图片：`[attach]原图地址[/attach]`。
 */
async function insertAttachment(target: InsertAttachTarget, suffix = '') {
  if (suffix === 'full') suffix = ''
  const bb = target.isImg
    ? `[img]${target.url}${suffix}[/img]`
    : `[attach]${target.url}[/attach]`
  await insertBbCodeText(bb)
}

/* ── 最近附件（12.6）──────────────────────────────────────
 * 官方 `post.js:2221-2269`：回复 / 编辑表单里多一行「使用本主题内的附件」，
 * 懒加载 `get_recent_attach`，最多先显示 3 张缩略图 + 「更多…」，
 * 点击缩略图选尺寸后把 `[img]` 插入正文（`postfunc.attachSelector`）。
 * 新主题没有「主题内附件」可言，不显示。
 */
const recentAttach = ref<ExistingAttachment[]>([])
const recentLoading = ref(false)
/** 当前已展开的条数（默认 3，点「更多…」全展开） */
const recentShown = ref(3)
/** 已加载的 `tid:uid` 键，避免 prepare 重跑时重复请求 */
let recentKey = ''

/** 缩略图地址：优先 130x97，其次 60x45，无缩略图位则用原图（官方只认 bit 8 = 60x45） */
function recentThumbPath(a: ExistingAttachment): string {
  const base = `./${a.url.replace(/^\.?\//, '')}`
  const t = Number.parseInt(String(a.thumb ?? ''), 10) || 0
  if (t & 16 || t === 2) return `${base}.thumb_s.jpg`
  if (t & 8 || t === 3) return `${base}.thumb_ss.jpg`
  return base
}

async function loadRecentAttach(tid: number) {
  if (!tid) return
  const key = `${tid}:${accounts.activeUid ?? ''}`
  if (recentKey === key) return
  recentKey = key
  recentLoading.value = true
  try {
    recentAttach.value = await fetchRecentAttach(tid)
    recentShown.value = 3
  } catch {
    // 辅助信息：失败静默（官方同样只 `console.log('no recent attach')`）
    recentAttach.value = []
  } finally {
    recentLoading.value = false
  }
}

/** 删除已挂在本帖上的附件（服务端立即删除，官方同款不可撤销） */async function removeExistingAttach(i: number) {
  const a = existingAttachList.value[i]
  if (!a) return
  try {
    await ElMessageBox.confirm(
      `删除附件「${a.orgName || a.name}」？删除后无法恢复，帖子里的引用也会失效。`,
      '删除附件',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  deletingAttach.value = a.name
  try {
    const msg = await deleteAttachment({
      fileName: a.name,
      tid: prepare.value?.tid || props.tid || undefined,
      pid: props.pid || prepare.value?.pid || undefined,
    })
    existingAttachList.value.splice(i, 1)
    ElMessage.success(msg || '附件已删除')
  } catch (e) {
    ElMessage.error(errText(e))
  } finally {
    deletingAttach.value = ''
  }
}

function fmtSize(bytes: number): string {
  if (!bytes) return ''
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(2)} MB`
}

/* ── 提交 ──────────────────────────────────────────────── */

async function submit() {
  if (submitting.value || preparing.value) return
  submitError.value = ''
  if (!accounts.active) {
    ElMessage.warning('请先在右上角导入账号 Cookie')
    return
  }
  if (requireSubject.value && !subject.value.trim()) {
    submitError.value = '标题过短'
    return
  }
  // 新主题/编辑：官方 content.length < 3 → 「内容过短」（先 trim 再判，避免三连空格过审）
  // 回复/引用：不再拦最短字数；服务端下限 6 byte，不足 6 字时末尾补空 BBCode
  if (!isQuoteLike.value && content.value.trim().length < 3) {
    submitError.value = '内容过短'
    return
  }
  const body =
    isQuoteLike.value && content.value.trim().length < 6
      ? `${content.value}[b][/b]`
      : content.value
  const sendContent = smartPostSubmit(body, settings.settings.smartPostSubmitOptimize)
if (grayKeys.value.length && isNew.value) {
    const titled = grayKeys.value.some((k) => subject.value.includes(`[${k.name}]`))
    if (!titled) {
      submitError.value = '你必须从版主指定的主题分类(灰色)中选择一个或多个'
      return
    }
  }
  // 投票（12.8）：官方前置校验同款 —— 选项不能为空；
  // 「提交后可见/结束后可见」必须填结束时间（`post.js:3328`）。
  if (voteOn.value) {
    if (!voteContent.value.trim()) {
      submitError.value = '投票选项不能为空（每行一项）'
      return
    }
    if (voteView.value !== 0 && !(voteEnd.value && voteEnd.value > 0)) {
      submitError.value = '投票后可见/结束后可见 必须有结束时间'
      return
    }
  }
  submitting.value = true
  try {
    const info = prepare.value
    const result = await sendPost({
      action: props.action,
      fid: info?.fid || props.fid,
      tid: info?.tid || props.tid || undefined,
      pid: props.pid || info?.pid || undefined,
      stid: info?.stid || undefined,
      subject: subject.value.trim() || undefined,
      content: sendContent,
      anony: isModify.value ? undefined : anonyForSubmit.value,
      hidden: hiddenParamOf(initialHidden.value, hiddenChecked.value),
      modifyAppend: appendMode.value ? appendPos.value : undefined,
attachments: attachmentsRaw.value,
      attachmentsCheck: attachmentsCheck.value,
      vote: voteOn.value
        ? {
            type: Number(voteType.value) as 0 | 1 | 2,
            content: voteContent.value,
            max: voteMax.value,
            endHours: voteEnd.value,
            betMin: voteBetMin.value,
            betMax: voteBetMax.value,
            limit: voteLimit.value,
            view: voteView.value,
          }
        : undefined,
    })
    emit('success', result)
  } catch (e) {
    submitError.value = errText(e)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div v-loading="preparing" class="post-form" :class="{ compact }">
    <el-alert
      v-if="prepareError"
      type="error"
      :title="`无法打开表单：${prepareError}`"
      show-icon
      :closable="false"
    />
    <template v-else>
      <!-- 上下文：版面 / 主题 -->
      <div v-if="!compact" class="pf-head">
        <span class="pf-head-title">{{ actionTitle }}</span>
        <span v-if="prepare?.forumName" class="muted">{{ prepare.forumName }}</span>
        <span v-if="topicSubject" class="pf-head-subject">{{ topicSubject }}</span>
      </div>

      <!-- 被回复楼层（完整模式，正文框上方） -->
      <div v-if="needQuoted" class="pf-quoted">
        <div class="pf-quoted-head">
          <span class="pf-quoted-title">
            被{{ action === 'quote' ? '引用' : '回复' }}的楼层
            <span v-if="quoted?.floorLabel" class="pf-quoted-floor">{{ quoted.floorLabel }}</span>
          </span>
          <span v-if="quoted?.author" class="muted">@{{ quoted.author }}</span>
          <span v-if="quoted?.timeText" class="muted">{{ quoted.timeText }}</span>
          <span class="spacer" />
          <el-button v-if="quoted?.content" link size="small" @click="quotedOpen = !quotedOpen">
            {{ quotedOpen ? '收起' : '展开' }}
          </el-button>
        </div>
        <div v-if="quotedLoading" class="pf-quoted-body muted">正在加载被回复楼层…</div>
        <el-alert
          v-else-if="quotedError"
          type="warning"
          :title="`被回复楼层加载失败：${quotedError}`"
          :closable="false"
          show-icon
        />
        <div v-else-if="quoted" class="pf-quoted-body" :class="{ folded: !quotedOpen }">
          <BbsCodeRender :bbcode="quoted.content || ''" strip-reply-to />
        </div>
        <div v-else class="pf-quoted-body muted">（该楼层无正文）</div>
      </div>

      <!-- 官方 warning（红字）：贴条消耗等 -->
      <div v-if="warnings.length" class="pf-warnings">
        <div v-for="(w, i) in warnings" :key="i" class="pf-warning">{{ w.text }}</div>
      </div>
      <div v-if="costInfo" class="pf-cost">消耗提示：{{ costInfo }}</div>

      <!-- 标题（新主题 / 编辑） -->
      <div v-if="showSubject" class="pf-row">
        <el-select
          v-if="isNew && keys.length"
          :model-value="keyName"
          class="pf-key"
          placeholder="主题分类"
          clearable
          size="default"
          @change="onKeyChange"
        >
          <el-option
            v-for="k in keys"
            :key="k.name"
            :label="k.gray ? `${k.name}（版主指定）` : k.name"
            :value="k.name"
          />
        </el-select>
        <el-input v-model="subject" class="pf-subject" maxlength="80" show-word-limit :placeholder="subjectPlaceholder" />
      </div>

      <!-- 工具栏 -->
      <div class="pf-toolbar">
        <el-button size="small" text title="加粗" @click="surround('[b]', '[/b]')">B</el-button>
        <el-button size="small" text title="斜体" @click="surround('[i]', '[/i]')"><em>I</em></el-button>
        <el-button size="small" text title="下划线" @click="surround('[u]', '[/u]')"><u>U</u></el-button>
<el-button size="small" text title="删除线" @click="surround('[del]', '[/del]')"><s>S</s></el-button>
        <el-button size="small" text title="标题" @click="surround('[h]', '[/h]')"><b>H</b></el-button>
        <el-dropdown trigger="click" popper-class="pf-color-popper" @command="onColor">
          <el-button size="small" text title="文字颜色">颜色</el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item
                v-for="c in COLORS"
                :key="c.value"
                :command="c.value"
                :style="{ background: c.hex, color: inverseText(c.hex) }"
              >{{ c.label }}</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <el-dropdown trigger="click" @command="onSize">
          <el-button size="small" text title="字号">字号</el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item v-for="s in SIZES" :key="s" :command="s">{{ s }}</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <el-button size="small" text title="引用" @click="surround('[quote]', '[/quote]')">引用</el-button>
        <el-button size="small" text title="代码" @click="surround('[code]', '[/code]')">代码</el-button>
<el-button size="small" text title="折叠" @click="openTool('collapse')">折叠</el-button>
        <el-button size="small" text title="列表" @click="openTool('list')">列表</el-button>
        <el-button size="small" text title="表格" @click="openTool('table')">表格</el-button>
        <el-button size="small" text title="链接" @click="addLink">链接</el-button>
        <el-button size="small" text title="图片" @click="addImage">图片</el-button>
        <el-button size="small" text title="骰子" @click="openTool('dice')">骰子</el-button>
        <el-button size="small" text title="官方表情" @click="openOfficialSmiles">官方表情</el-button>
        <el-button size="small" text title="第三方表情" @click="openThirdSmiles">第三方表情</el-button>
        <!-- 官方表情：独立按钮 + 弹窗；默认选中一个即关闭，可勾选「选择后不关闭」 -->
        <el-dialog
          v-model="officialSmileVisible"
          title="官方表情"
          :width="compact ? 360 : 560"
          append-to-body
          class="pf-smile-dialog"
        >
          <el-tabs v-if="smileTabs.length" v-model="smileGroup" class="pf-smile-tabs">
            <el-tab-pane v-for="t in smileTabs" :key="t.id" :label="t.name" :name="t.id" />
          </el-tabs>
          <!-- 取图方式按「设置 - 行为 - 图片加载」：displaySrc 直连/代理二选一 -->
          <div v-if="currentSmiles.length" class="pf-smile-grid">
            <el-tooltip
              v-for="s in currentSmiles"
              :key="s.code"
              placement="top"
              :show-after="250"
              :show-arrow="false"
              :disabled="imageExhausted(s.url)"
              popper-class="pf-smile-tip"
            >
              <template #content>
                <!-- 用表情自身地址（仍带 .thumb/.medium 等后缀）按原始尺寸展示，不换成去后缀原图 -->
                <img
                  :src="displaySrc(s.url)"
                  :alt="s.note || s.code"
                  class="pf-smile-tip-img"
                  @error="reportImageError(s.url)"
                />
              </template>
              <div
                class="pf-smile-tile"
                :title="s.note || s.code"
                @click="addSmile(s.code, 'official')"
              >
                <BrokenImage
                  v-if="imageExhausted(s.url)"
                  class="pf-smile-broken"
                  :title="`${s.note || s.code}加载失败`"
                />
                <img
                  v-else
                  :src="displaySrc(s.url)"
                  :alt="s.code"
                  loading="lazy"
                  class="pf-smile-img"
                  @error="reportImageError(s.url)"
                />
              </div>
            </el-tooltip>
          </div>
          <el-empty v-else description="没有可用的官方表情分组" :image-size="48" />
          <template #footer>
            <el-checkbox v-model="officialKeepOpen">选择后不关闭</el-checkbox>
          </template>
        </el-dialog>
        <!-- 第三方表情：独立按钮 + 弹窗（数据来自 gitee nga-common-asset） -->
        <el-dialog
          v-model="thirdSmileVisible"
          title="第三方表情"
          :width="compact ? 360 : 560"
          append-to-body
          class="pf-smile-dialog"
        >
          <el-alert
            v-if="thirdPartyError"
            type="error"
            :closable="false"
            show-icon
            class="pf-emote-error"
          >
            <template #title>
              第三方表情加载失败：{{ thirdPartyError }}
              <el-button size="small" link type="primary" @click="loadThirdParty">重试</el-button>
            </template>
          </el-alert>
          <div v-loading="thirdPartyLoading">
            <el-tabs
              v-if="thirdPartyTabs.length"
              v-model="thirdPartyGroup"
              class="pf-smile-tabs"
            >
              <el-tab-pane v-for="t in thirdPartyTabs" :key="t.name" :label="t.label" :name="t.name" />
            </el-tabs>
            <div v-if="currentThirdParty?.data?.length" class="pf-smile-grid">
              <el-tooltip
                v-for="(e, i) in currentThirdParty.data"
                :key="`${e.img}-${i}`"
                placement="top"
                :show-after="250"
                :show-arrow="false"
                :disabled="imageExhausted(e.img)"
                popper-class="pf-smile-tip"
              >
                <template #content>
                  <!-- 同表情地址原尺寸展示（.thumb / .medium 后缀保留），不换成去后缀原图 -->
                  <img
                    :src="displaySrc(e.img)"
                    :alt="e.name || e.img"
                    class="pf-smile-tip-img"
                    @error="reportImageError(e.img)"
                  />
                </template>
                <div
                  class="pf-smile-tile"
                  :title="e.name || e.img"
                  @click="addSmile(`[img]${e.img}[/img]`, 'third')"
                >
                  <BrokenImage
                    v-if="imageExhausted(e.img)"
                    class="pf-smile-broken"
                    :title="`${e.name || e.img}加载失败`"
                  />
                  <img
                    v-else
                    :src="displaySrc(e.img)"
                    :alt="e.name || e.img"
                    loading="lazy"
                    class="pf-smile-img"
                    @error="reportImageError(e.img)"
                  />
                </div>
              </el-tooltip>
            </div>
            <el-empty
              v-else-if="!thirdPartyLoading && !thirdPartyError"
              :description="thirdPartyTabs.length ? '该分组没有表情' : '没有可用的第三方表情分组'"
              :image-size="48"
            />
          </div>
          <template #footer>
            <el-checkbox v-model="thirdKeepOpen">选择后不关闭</el-checkbox>
          </template>
        </el-dialog>
        <span class="spacer" />
        <el-button size="small" text @click="showPreview = !showPreview">
          {{ showPreview ? '继续编辑' : '预览' }}
        </el-button>
      </div>

      <!-- 超过修改时限：只能续写（官方 post.js:1949-1954 同款提示与末尾/开头选择） -->
      <div v-if="appendMode" class="pf-append-tip">
        <el-alert type="warning" :closable="false" show-icon>
          <template #title>
            帖子超过修改时限，在此提交的内容将被增加至原帖
            <el-radio-group v-model="appendPos" size="small" class="pf-append-pos">
              <el-radio-button :value="1">末尾</el-radio-button>
              <el-radio-button :value="2">开头</el-radio-button>
            </el-radio-group>
            ，如需修改原帖请联系版主
          </template>
        </el-alert>
        <div v-if="prepare?.contentOrg" class="pf-append-org">
          <el-button size="small" text type="primary" @click="orgOpen = !orgOpen">
            {{ orgOpen ? '收起原文' : '查看原文（只读）' }}
          </el-button>
          <BbsCodeRender v-if="orgOpen" :bbcode="prepare.contentOrg" class="pf-append-org-body" />
        </div>
        <div class="muted pf-append-note">
          新附件仍可添加，会随本次追加登记到本帖；删除已发布附件由服务端判定，被拒绝时会提示原因。
        </div>
      </div>

      <!-- 正文（PostTextArea：CodeMirror + 自动补全，[ BBCode / @ 官方表情） -->
      <BbsCodeRender v-if="showPreview" :bbcode="content || '（空）'" class="pf-preview" />
      <PostTextArea
        v-else
        ref="taRef"
        v-model="content"
        class="pf-editor"
        :rows="compact ? 6 : 12"
        :auto-completion="autoCompletionOptions"
        :placeholder="
          appendMode ? '要追加到原帖的内容（支持 BBCode，至少 3 个字）' : '正文（支持 BBCode，至少 3 个字）'
        "
        @ctrl-enter="submit"
        @paste-image="onPasteImage"
      />
      <div class="pf-count muted">{{ textLength }} 字</div>

      <!-- 附件：上传 / 列表 / 移除（编辑模式同样可加，已有附件单独列出可删；
           超时续写态不隐藏也不禁用——删除被拒是服务端的契约，让用户看到原话） -->
      <div class="pf-attach">
        <div class="pf-attach-head">
          <el-button size="small" :loading="uploading" :disabled="!attachAllowed" @click="pickAttach">
            上传附件
          </el-button>
          <span class="muted">
            <template v-if="uploading && uploadProgress">{{ uploadProgress }}</template>
            <template v-else>
              {{
                isModify
                  ? '新附件会追加到本帖，已有附件在下方单独管理（不影响原附件）。'
                  : '图片会被服务端重新压缩（可能转成 jpg）；未发布的附件不会保留。高度超过 2000px 的长图可选择裁剪后分段上传。'
              }}
            </template>
          </span>
        </div>
        <input ref="attachInput" type="file" multiple hidden @change="onAttachFiles" />

        <!-- 已有附件（编辑模式） -->
        <div v-if="existingAttachList.length" class="pf-attach-list">
          <div v-for="(a, i) in existingAttachList" :key="a.name" class="pf-attach-item">
            <span class="pf-attach-name" :title="a.orgName">
              {{ a.isImg ? '🖼' : '📎' }} {{ a.orgName || a.name }}
            </span>
            <span class="muted">{{ fmtSize(a.size) }} · 已随帖发布</span>
            <div class="pf-attach-actions">
              <el-dropdown
                v-if="a.isImg"
                trigger="click"
                @command="(s: string) => insertAttachment(existingAttachTarget(a), s)"
              >
                <el-button size="small" text type="primary">插入正文</el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item
                      v-for="opt in attachSizeOptions(a.thumb)"
                      :key="opt.suffix"
                      :command="opt.suffix"
                    >
                      {{ opt.label }}
                    </el-dropdown-item>
                    <el-dropdown-item command="full">完整大小</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
              <el-button
                v-else
                size="small"
                text
                type="primary"
                @click="insertAttachment(existingAttachTarget(a))"
              >
                插入正文
              </el-button>
              <el-button
                size="small"
                text
                type="danger"
                :loading="deletingAttach === a.name"
                @click="removeExistingAttach(i)"
              >
                删除
              </el-button>
            </div>
          </div>
        </div>

        <!-- 本次新上传 -->
        <div v-if="attachList.length" class="pf-attach-list">
          <div v-for="(a, i) in attachList" :key="`${a.att.aid}-${i}`" class="pf-attach-item">
            <span class="pf-attach-name" :title="a.att.orgName">
              {{ a.att.isImg ? '🖼' : '📎' }} {{ a.att.orgName || a.att.name }}
            </span>
            <span class="muted">{{ fmtSize(a.att.size) }}</span>
            <div class="pf-attach-actions">
              <el-dropdown
                v-if="a.att.isImg"
                trigger="click"
                @command="(s: string) => insertAttachment(newAttachTarget(a), s)"
              >
                <el-button size="small" text type="primary">插入正文</el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item
                      v-for="opt in attachSizeOptions(a.att.thumb)"
                      :key="opt.suffix"
                      :command="opt.suffix"
                    >
                      {{ opt.label }}
                    </el-dropdown-item>
                    <el-dropdown-item command="full">完整大小</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
              <el-button
                v-else
                size="small"
                text
                type="primary"
                @click="insertAttachment(newAttachTarget(a))"
              >
                插入正文
              </el-button>
              <el-button size="small" text type="danger" @click="removeAttach(i)">移除</el-button>
            </div>
          </div>
        </div>
      </div>

      <!-- 最近附件（12.6）：本主题内当前账号最近上传的图片，点缩略图选尺寸插入正文
           （官方 post.js:2221-2269 的「使用本主题内的附件」行） -->
      <div v-if="!isNew" class="pf-recent">
        <div class="pf-recent-head">
          <span class="pf-recent-label">最近附件</span>
          <span class="muted">
            {{ recentLoading ? '加载中…' : recentAttach.length ? '本主题内你上传过的图片，点击按尺寸插入正文' : '本主题内暂无你上传的图片' }}
          </span>
        </div>
        <div v-if="recentAttach.length" class="pf-recent-list">
          <el-dropdown
            v-for="(a, i) in recentAttach.slice(0, recentShown)"
            :key="`${a.url}-${i}`"
            trigger="click"
            max-height="320"
            @command="(s: string) => insertAttachment(existingAttachTarget(a), s)"
          >
            <button type="button" class="pf-recent-thumb" :title="a.orgName || a.name">
              <img
                v-if="!imageExhausted(recentThumbPath(a))"
                :src="displaySrc(recentThumbPath(a))"
                :alt="a.orgName || a.name"
                loading="lazy"
                @error="reportImageError(recentThumbPath(a))"
              />
              <span v-else class="pf-recent-broken">裂图</span>
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item
                  v-for="opt in attachSizeOptions(a.thumb)"
                  :key="opt.suffix"
                  :command="opt.suffix"
                >
                  {{ opt.label }}
                </el-dropdown-item>
                <el-dropdown-item command="full">完整大小</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <el-button
            v-if="recentAttach.length > recentShown"
            size="small"
            text
            type="primary"
            @click="recentShown = recentAttach.length"
          >
            更多…（还有 {{ recentAttach.length - recentShown }} 张）
          </el-button>
        </div>
      </div>

<!-- 投票创建（12.8）：官方发新主题时的「投票」行（`post.js:2124-2225`） -->
      <div v-if="isNew" class="pf-vote">
        <div class="pf-vote-head">
          <span class="pf-vote-label">投票</span>
          <el-select v-model="voteType" size="small" style="width: 180px">
            <el-option label="无投票" value="" />
            <el-option label="投票" value="0" />
            <el-option label="投注铜币" value="1" />
            <el-option label="评分（版主）" value="2" />
          </el-select>
          <span class="muted">（提交后不能修改）</span>
        </div>
        <template v-if="voteOn">
          <el-input
            v-model="voteContent"
            type="textarea"
            :rows="4"
            placeholder="每行一项；多组投票在分组标题前加 ===（例如 ===第一组）"
          />
          <div class="pf-vote-row">
            <span>每人最多可投</span>
            <el-input-number v-model="voteMax" :min="0" :max="99" size="small" controls-position="right" />
            <span>项（每组）</span>
            <span class="muted">0 = 不限</span>
          </div>
          <div class="pf-vote-row">
            <span>可见性</span>
            <el-select v-model="voteView" size="small" style="width: 140px">
              <el-option label="即时公开结果" :value="0" />
              <el-option label="投票后可见" :value="1" />
              <el-option label="结束后可见" :value="2" />
            </el-select>
            <span>于</span>
            <el-input-number v-model="voteEnd" :min="0" :max="720" size="small" controls-position="right" />
            <span>小时后结束</span>
            <span v-if="voteView !== 0" class="muted">（必填）</span>
          </div>
          <div v-if="voteNeedsBet" class="pf-vote-row">
            <span>{{ voteType === '1' ? '投注' : '评分' }}最小值</span>
            <el-input-number v-model="voteBetMin" :min="1" :max="99999" size="small" controls-position="right" />
            <span>最大值</span>
            <el-input-number v-model="voteBetMax" :min="1" :max="99999" size="small" controls-position="right" />
          </div>
          <div class="pf-vote-row">
            <span>参与投票的声望限制</span>
            <el-input-number v-model="voteLimit" :min="0" :max="99999" size="small" controls-position="right" />
            <span class="muted">0 = 无限制</span>
          </div>
        </template>
      </div>

      <!-- 开关：官方编辑表单没有匿名勾选（`post.js` 的 `mode!=__MODIFY` 分支） -->
      <div class="pf-opts">
        <el-checkbox v-if="isNew" v-model="anony">匿名发帖（{{ anonyCost }}）</el-checkbox>
        <el-checkbox v-model="hiddenChecked">隐藏内容，仅版主可见</el-checkbox>
        <span v-if="isNew && anony" class="pf-anony-warn">
          匿名发布主题需要5000铜币；匿名发布回复需要100铜币；匿名内容违规将加重处罚。
        </span>
      </div>

      <!-- 回复 / 引用的匿名三选项：实名 / 一次 / 主题 -->
      <div v-if="isQuoteLike && !isModify" class="pf-anony">
        <div class="pf-anony-row">
          <span class="pf-anony-title">匿名</span>
          <el-radio-group :model-value="anonyMode" size="small" @update:model-value="onAnonyModeChange">
            <el-radio value="none">实名</el-radio>
            <el-radio value="once">一次</el-radio>
            <el-radio value="topic">主题</el-radio>
          </el-radio-group>
          <span v-if="anonyMode === 'topic'" class="pf-anony-saved">本主题内已记住</span>
        </div>
        <ul class="pf-anony-desc">
          <li><b>实名</b>：以当前账号（{{ anonyAccountLabel }}）发言，不消耗铜币。</li>
          <li><b>一次</b>：只有这一条回复匿名，消耗 100 铜币；本主题内的其他回复仍是实名。</li>
          <li>
            <b>主题</b>：本主题内每条回复都匿名，选择按账号记住（下次进本主题自动沿用），每条匿名回复消耗
            100 铜币。
          </li>
        </ul>
        <p v-if="anonyMode !== 'none'" class="pf-anony-tip">
          站内「识破匿名」按楼层集合比对：只看某用户与只看匿名两个视图若楼层号互不重叠、且并集覆盖全帖 90% 以上，就判定匿名与该用户是同一人。同主题混用实名/匿名会让两侧楼层互补；「一次」只匿名一条、其余仍实名，当其他人的实名发言不足全帖一成时几乎必然命中；「主题」不留实名楼层，两侧并集通常达不到 90%，除非全帖几乎全是匿名楼，否则不会被该判定命中。
        </p>
      </div>

      <el-alert v-if="submitError" type="error" :title="submitError" show-icon :closable="false" class="pf-err" />

      <div class="pf-actions">
        <el-button size="small" @click="emit('cancel')">取消</el-button>
        <el-button
          size="small"
          type="primary"
          :loading="submitting"
          :disabled="preparing"
          title="编辑框内 Ctrl+Enter 提交"
          @click="submit"
        >
          {{ submitLabel }} (Ctrl+Enter)
        </el-button>
      </div>
    </template>

    <!-- 长图裁剪弹窗：选择 / 粘贴高度 > 2000px 的静态图片时逐个弹出 -->
    <LongImageCropDialog
      v-if="cropPrompt"
      :key="`${cropPrompt.queueIndex}-${cropPrompt.file.name}`"
      :file="cropPrompt.file"
      :size="cropPrompt.size"
      :queue-index="cropPrompt.queueIndex"
      :queue-total="cropPrompt.queueTotal"
      @decide="onCropDecided"
    />

    <!-- 工具栏插入类弹窗（折叠 / 列表 / 表格 / 骰子） -->
    <BbsCodeToolDialogs ref="toolDialogs" @insert="insertFromDialog" />
  </div>
</template>

<style scoped>
.post-form {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.pf-attach {
  border: 1px dashed #dcdfe6;
  border-radius: 4px;
  padding: 8px 10px;
}
/* 超过修改时限：只能续写 */
.pf-append-tip {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.pf-append-tip :deep(.el-alert__title) {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px;
  line-height: 1.8;
}
.pf-append-pos {
  margin: 0 2px;
}
.pf-append-org-body {
  margin-top: 4px;
  padding: 8px 10px;
  border: 1px dashed #e4e7ed;
  border-radius: 4px;
  max-height: 240px;
  overflow: auto;
  opacity: 0.85;
}
.pf-append-note {
  font-size: 12px;
}
.pf-attach-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.pf-attach-list {
  margin-top: 6px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.pf-attach-item {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
}
.pf-attach-name {
  max-width: 60%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pf-attach-actions {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 2px;
  flex-shrink: 0;
}
/* 最近附件（12.6）：附件区下方一行缩略图 */
.pf-recent {
  border: 1px dashed #dcdfe6;
  border-radius: 4px;
  padding: 8px 10px;
}
.pf-recent-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.pf-recent-label {
  font-weight: 600;
}
.pf-recent-list {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-top: 8px;
}
.pf-recent-thumb {
  display: block;
  width: 72px;
  height: 56px;
  padding: 0;
  border: 1px solid #dcdfe6;
  border-radius: 4px;
  background: var(--nga-bg2, #f5f7fa);
  overflow: hidden;
  cursor: pointer;
  transition: border-color 0.15s;
}
.pf-recent-thumb:hover {
  border-color: var(--nga-color-primary, #409eff);
}
.pf-recent-thumb img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.pf-recent-broken {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  font-size: 12px;
  color: var(--nga-txt2, #909399);
}
.pf-head {
  display: flex;
  align-items: baseline;
  gap: 10px;
  flex-wrap: wrap;
}
.pf-head-title {
  font-weight: 600;
}
.pf-head-subject {
  color: #333;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 70%;
}
.compact .pf-head {
  display: none;
}
.pf-quoted {
  border: 1px solid #e4e7ed;
  border-left: 3px solid #409eff;
  border-radius: 4px;
  background: #fafcff;
  padding: 6px 10px;
}
.pf-quoted-head {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
}
.pf-quoted-title {
  font-weight: 600;
  font-size: 12px;
}
.pf-quoted-floor {
  color: #409eff;
}
.pf-quoted-body {
  margin-top: 4px;
  max-height: 260px;
  overflow: auto;
  font-size: 13px;
}
.pf-quoted-body.folded {
  max-height: 72px;
  overflow: hidden;
}
.pf-warnings {
  color: #f56c6c;
  font-weight: 700;
  font-size: 13px;
  line-height: 1.6;
}
.pf-cost {
  color: #909399;
  font-size: 12px;
}
.pf-row {
  display: flex;
  gap: 8px;
}
.pf-key {
  width: 180px;
  flex: none;
}
.pf-subject {
  flex: 1;
}
.pf-toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 2px;
  border: 1px solid #e4e7ed;
  border-bottom: none;
  border-radius: 4px 4px 0 0;
  padding: 2px 4px;
  background: #fafafa;
}
.pf-toolbar :deep(.el-button) {
  padding: 2px 6px;
  height: 24px;
}
/* 正文编辑器（PostTextArea）：与上方工具栏连体，压平上圆角 */
.pf-editor {
  border-radius: 0 0 4px 4px;
}
.pf-preview {
  border: 1px solid #e4e7ed;
  border-radius: 4px;
  padding: 8px;
  min-height: 120px;
}
.pf-count {
  text-align: right;
  font-size: 12px;
}
.pf-opts {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  font-size: 13px;
}
.pf-anony-warn {
  color: #f56c6c;
  font-size: 12px;
}
/* 回复匿名三选项 */
.pf-anony {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.pf-anony-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  font-size: 13px;
}
.pf-anony-title {
  color: var(--el-text-color-regular);
}
.pf-anony-saved {
  color: var(--el-color-success);
  font-size: 12px;
}
.pf-anony-desc {
  margin: 0;
  padding-left: 18px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
}
.pf-anony-desc li + li {
  margin-top: 2px;
}
.pf-anony-desc b {
  color: var(--el-text-color-regular);
  font-weight: 600;
}
.pf-anony-tip {
  margin: 0;
  padding: 6px 10px;
  border-left: 3px solid #e6a23c;
  border-radius: 2px;
  background: #fdf6ec;
  color: #b88230;
  font-size: 12px;
  line-height: 1.6;
}
.pf-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
.pf-smile-tabs {
  margin-top: -8px;
}
.pf-smile-tabs :deep(.el-tabs__item) {
  height: 28px;
  line-height: 28px;
  font-size: 12px;
  padding: 0 8px;
}
/* 表情统一正方块：48×48 方块内 contain，官方小表情与第三方大图视觉一致 */
.pf-smile-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, 48px);
  gap: 6px;
  max-height: 300px;
  overflow: auto;
  padding: 4px 2px;
}
.pf-smile-tile {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 48px;
  height: 48px;
  overflow: hidden;
  cursor: pointer;
  background: var(--nga-bg1);
  border: 1px solid var(--el-border-color-lighter, #e4e7ed);
  border-radius: 4px;
}
.pf-smile-tile:hover {
  background: #ecf5ff;
  border-color: var(--el-color-primary, #409eff);
}
.pf-smile-img {
  max-width: 100%;
  max-height: 100%;
  object-fit: contain;
}
.pf-smile-broken {
  width: 100%;
  height: 100%;
}
.pf-emote-error {
  margin-bottom: 10px;
}
/* 悬浮预览：按表情自身图片的原始尺寸展示（不缩放、不换原图） */
:global(.pf-smile-tip.el-popper) {
  max-width: none;
  padding: 4px;
  background: var(--nga-bg0, #fff);
  border: 1px solid var(--nga-border2, #dcdfe6);
}
:global(.pf-smile-tip .pf-smile-tip-img) {
  display: block;
  max-width: none;
  max-height: none;
}
:global(.pf-smile-dialog .el-dialog__body) {
  padding-top: 8px;
}
.pf-err {
  margin: 0;
}
/* 投票创建区（12.8） */
.pf-vote {
  border: 1px dashed #dcdfe6;
  border-radius: 4px;
  padding: 8px 10px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.pf-vote-head,
.pf-vote-row {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
}
.pf-vote-label {
  font-weight: 600;
}
</style>
