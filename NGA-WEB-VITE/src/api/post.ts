/**
 * 发帖 / 回复 / 引用 / 编辑 / 评论（贴条）接口
 *
 * 契约来源：NGA-WEB-API/documents/PostApi.md、00-conventions.md §9.42，以及官方
 * `post.js`（GBK）的 `commonui.newPost` / `genForm` 与 `common.js` 的
 * `commonui.comment` / `comment_sub`。
 *
 * 与读接口的差异（实测 2026-12-10）：
 * - `post.php?action=prepare` 走 `__output=8` 返回**纯 JSON**（GBK 字节直出，无 HTML 包裹）；
 * - `post.php` 提交（无 `__output`）返回 HTML 包裹的
 *   `<script>window.script_muti_get_var_store={...}</script>`，成功与否要看
 *   `data.__MESSAGE`：`__MESSAGE[0]` 为空串 = 成功（`[1]` 文案 / `[5]` tid / `[6]` 跳转地址），
 *   非空 = 失败（`[1]` 为官方错误文案）。**不能复用 `parseEnvelope`**——成功响应里
 *   `error.0` 也可能有值（例如「发贴完毕…你因使用贴条功能消耗了-1000铜币」）。
 */
import { NgaApiError, accountHeader, parseEnvelope, rawRequest } from '@/api/http'
import { parseJsLiteral } from '@/api/jsLiteral'
import { encodeNotGbk } from '@/utils/gbkSafe'
import { decodeHtmlEntities } from '@/utils/html'

/** 发帖动作（对应官方 `post.php?action=`） */
export type PostAction = 'new' | 'reply' | 'quote' | 'modify'

/** 官方 prepare 里的 warning 项：`{0: 状态码, 1: 文案}` */
export interface PostWarning {
  code?: number
  text: string
}

/**
 * 已挂在本帖上的附件（`prepare.data.attachs` 的一项）。
 *
 * `[实测]` 2026-12-10：`prepare` 的 `modify` 动作会下发 `attachs`（`read.php` 同名字段），
 * 形态 `{attachurl,size,type,subid,url_utf8_org_name,dscp,path,name,ext,thumb,hash}`。
 */
export interface ExistingAttachment {
  /** 落盘文件名（删除时作为 `aid` 传） */
  name: string
  /** 相对路径 `mon_202612/10/xxx.jpg`（预览拼 `_ATTACH_BASE_VIEW`） */
  url: string
  /** 原始文件名 */
  orgName: string
  ext: string
  size: number
  isImg: boolean
  thumb?: string
  subid?: number
}

/** prepare 结果（`post.php?action=prepare&__output=8` 的 `data`） */
export interface PrepareInfo {
  /** 服务端回显的动作（请求 `quote` 时服务端可能回 `reply`，以服务端为准只做参考） */
  action: string
  fid: number
  tid: number
  pid: number
  stid: number
  /** 主题标题（`new` 为空；`modify`/`quote` 为原标题） */
  subject: string
  /**
   * 预填正文。
   * - `new`/`reply` 通常为空串；
   * - `quote`/`comment=1` 时是服务端生成的引用脚手架
   *   （实测 `[b]Reply to [pid=…]Reply[/pid] Post by [uid=…]名字[/uid] (时间)[/b]`）。
   */
  content: string
  /** 发帖权限位（`auth`，非空表示不可发帖的原因提示） */
  auth: string
  /** 附件上传端点（如 `https://img8.nga.cn/attach.php`） */
  attachUrl?: string
  /**
   * 已挂在本帖上的附件（仅 `modify` 会下发；`[实测]` 2026-12-10）。
   *
   * 官方 modify 页把 `data.attachs` 逐条渲染成带「删除附件」按钮的列表
   * （`post.js:2440-2445` → `add1Attach(0,0,null,null,…)`），删除走 `del_attach`。
   */
  existingAttachments: ExistingAttachment[]
  /**
   * 编辑超时标记（仅 `modify` 可能非 0）。`[实测]` 2026-12-10（`pid=869127456`）：
   * 超过修改时限时 `prepare` 回 `modify_append=1`、**`content` 为空串**、另给 `content_org`（原文）。
   * 官方 `post.js:1949-1954` 据此在正文框上方显示「帖子超过修改时限，在此提交的内容将被增加至原帖」
   * + 末尾/开头选择 + 「，如需修改原帖请联系版主」；提交时把选择作为 `modify_append` 回传。
   * - `0`：正常可改；`1`：只能追加到末尾；`2`：只能追加到开头。
   */
  modifyAppend: number
  /** 原文（`modify_append` 时下发，只读展示用；正常编辑为空） */
  contentOrg?: string
  /** 是否版主（1/0） */
  ifModerator: number
  /**
   * 当前帖子是否处于「隐藏」状态（`[实测]` 2026-12-31 `pid=892203652`）：
   * 隐藏时回包 `if_hidden="1"` 且 `post_type & 2` 置位；未隐藏时 `if_hidden` 字段缺失。
   * 注意 `post_type` 还含其它状态位（实测编辑后为 512 = 审核中），不能按 `post_type == 0` 判未隐藏。
   */
  hidden: boolean
  /** 消耗提示固定串（匿名/贴条/投票等），需原样展示 */
  costInfo?: string
  /** 服务端警告（红字，逐条） */
  warnings: PostWarning[]
  forumName?: string
  /** 版面 bit（`__F.bit_data`，判断强制分类等） */
  forumBit: number
  /** 当前账号上下文 */
  currentUser?: { uid: number; groupBit: number; admincheck: number }
  /** 原始 data（排查用） */
  raw: Record<string, unknown>
}

/** 提交参数（官方 `genForm` 字段名的前端视角） */
export interface SendPostParams {
  action: PostAction
  fid: number
  tid?: number
  pid?: number
  stid?: number
  /** 标题：`new` 必填；回复/引用/编辑可选，留空不下发 */
  subject?: string
  content: string
  /** 评论（贴条）：官方只在 `comment_sub` 里传 1 */
  comment?: boolean
  /** 匿名（主题 50 银币 / 回复 1 银币 / 贴条 1 银币，见 cost_info） */
  anony?: boolean
  /**
   * 隐藏内容（仅版主可见）：三态 `1` = 隐藏、`2` = 取消隐藏；未改动时不传。
   * 用 {@link hiddenParamOf} 由「初始是否隐藏 + 当前勾选」计算；new/reply/quote/modify 均适用。
   */
  hidden?: 1 | 2
  /** 回复时同时给楼主发送提醒 */
  selfReply?: boolean
  /** 回复仅一次（官方 `tpic_misc_bit1` 位 1073741824，仅 `new`） */
  replyOnce?: boolean
  /** 编辑时追加而非覆盖：`1`=追加到末尾，`2`=追加到开头（官方 `post.js:1950-1953`） */
  modifyAppend?: number
/** 附件：上传接口返回的 `attachments` 串（`~` 分隔键值对） */
  attachments?: string
  /** 附件校验串：上传接口返回的 `attachments_check` */
  attachmentsCheck?: string
  /** 新主题投票（官方 `post.js:2124-2225` / `common.js:436-442`；仅 `new`，或 `modify` 主楼且无既有投票） */
  vote?: VoteCreateParams
}

/**
 * 创建投票的参数（官方 `newvote*` 字段）。
 *
 * 官方字段顺序（`common.js:436-442`，POST 同名 form 字段）：
 * `newvote` / `newvote_type` / `newvote_max` / `newvote_end` /
 * `newvote_betmax` / `newvote_betmin` / `newvote_limit`。
 *
 * 类型（`post.js:2127-2134`）：
 * - `0` 投票：每行一项，多组在分组标题前加 `===`；`max` 每人每组最多可选；
 * - `1` 投注铜币：需版主/权限（`if_mod&14 && greater`，`post.js:2132`）；
 * - `2` 评分（版主）：选项为评分项，`betmin/betmax` 表示 1~10 分区间。
 *
 * 可见性（`post_opt`，官方 `postOptBit._OPT_VOTE_REPLY_VIEW=2048`、
 * `_OPT_VOTE_END_VIEW=4096`）：`1` 提交后可见 / `2` 结束后可见；两者都要求
 * `newvote_end`（官方 `post.js:3328` 前置校验）。
 */
export interface VoteCreateParams {
  /** 0 投票｜1 投注铜币｜2 评分 */
  type: 0 | 1 | 2
  /** 选项正文：每行一项（可含 `===` 分组标题） */
  content: string
  /** 每人最多可投（每组）；0/省略 = 不限 */
  max?: number
  /** 多少小时后结束（官方 `newvote_end`） */
  endHours?: number
  /** 投注/评分最大值 */
  betMax?: number
  /** 投注/评分最小值 */
  betMin?: number
  /** 参与投票的声望限制 */
  limit?: number
  /** 可见性：0 即时｜1 提交后可见｜2 结束后可见 */
  view?: 0 | 1 | 2
}

/** 提交结果 */
export interface SendPostResult {
  /** 官方提示文案（如「发贴完毕 …」） */
  message: string
  tid: number
  pid: number
  /** 服务端给的跳转地址（`__MESSAGE[6]`），如 `/read.php?tid=…&page=e#pid…Anchor` */
  url?: string
}

/**
 * 「被回复楼层」预览数据（完整模式展示在正文框上方）。
 *
 * 数据来自 `read.php?pid=<PID>`（**非 `to=1`**，见 `topicRead.fetchReplyByPid`），
 * 只取渲染摘要所需的字段；弹窗模式直接用主题详情里已有的楼层数据。
 */
export interface QuotedPreview {
  pid: number
  /** 被引用楼层作者 uid（选区引用的兜底引用块需要） */
  authorid?: number
  /** 楼层标识（如「3 楼」，未知时为空） */
  floorLabel?: string
  author?: string
  timeText?: string
  /** BBCode 原文 */
  content?: string
}

/* ==================== 内部工具 ==================== */

/** 官方 error 形态 → 文案（`error.0` / `error.__MESSAGE[1]` / 数组首项） */
function errorTextOf(error: unknown): string | undefined {
  if (!error) return undefined
  if (typeof error === 'string') return error
  if (Array.isArray(error)) return error[0] === undefined ? undefined : String(error[0])
  if (typeof error === 'object') {
    const e = error as Record<string, unknown>
    const first = e['0']
    if (first !== undefined && first !== '') return String(first)
    const m = e.__MESSAGE as unknown
    if (typeof m === 'string') return m
    if (Array.isArray(m) && m[1]) return String(m[1])
  }
  return undefined
}

/**
 * warning 归一：官方形态可能为
 * - `{ "0": { "0": 状态码, "1": "文案" } }`（多形态反序列化器，Kotlin 同源）；
 * - `[["文案"]]` / `["文案"]`；
 * - 纯字符串。
 */
function normalizeWarnings(raw: unknown): PostWarning[] {
  const out: PostWarning[] = []
  const pushText = (text: unknown, code?: number) => {
    if (typeof text === 'string' && text.trim()) out.push({ code, text: text.trim() })
  }
  const walk = (value: unknown) => {
    if (!value) return
    if (typeof value === 'string') return pushText(value)
    if (Array.isArray(value)) {
      const code = typeof value[0] === 'number' ? value[0] : undefined
      return pushText(value[1] ?? value[0], code)
    }
    if (typeof value === 'object') {
      const obj = value as Record<string, unknown>
      if (typeof obj['1'] === 'string') {
        pushText(obj['1'], typeof obj['0'] === 'number' ? obj['0'] : undefined)
        return
      }
      for (const v of Object.values(obj)) walk(v)
    }
  }
  walk(raw)
  return out
}

/** 从跳转地址里取 tid / pid（官方地址形如 `/read.php?tid=1&_ff=-99&page=e#pid300836091Anchor`） */
function parseRedirect(url?: string): { tid?: number; pid?: number } {
  if (!url) return {}
  const tid = /[?&]tid=(\d+)/.exec(url)?.[1]
  const pid = /#pid(\d+)Anchor/.exec(url)?.[1] ?? /[?&]pid=(\d+)/.exec(url)?.[1]
  return {
    tid: tid ? Number(tid) : undefined,
    pid: pid ? Number(pid) : undefined,
  }
}

/**
 * 读取 `post.php` 响应里的 `__MESSAGE`（成功/失败都走它）。
 *
 * 成功响应的 `data.__MESSAGE` = `["", "发贴完毕 …", "", 200, "", <tid>, "/read.php?tid=…"]`；
 * 失败时 `__MESSAGE[0]` 非空、`[1]` 是官方文案。若整包没有 `__MESSAGE`，
 * 再退到顶层 `error`（prepare 的失败形态）。
 */
function readMessage(payload: unknown): string[] | undefined {
  const p = payload as Record<string, unknown> | null
  const data = p?.data as Record<string, unknown> | undefined
  const msg = data?.__MESSAGE
  if (Array.isArray(msg)) return msg.map((x) => (x === undefined || x === null ? '' : String(x)))
  if (msg && typeof msg === 'object') {
    const obj = msg as Record<string, string>
    return Object.keys(obj)
      .sort((a, b) => Number(a) - Number(b))
      .map((k) => String(obj[k] ?? ''))
  }
  return undefined
}

/* ==================== prepare ==================== */

/**
 * 发帖前置准备（`post.php?action=prepare`）。
 *
 * @param p.action `new` / `reply` / `quote` / `modify`
 * @param p.fid    版面 id（`new` 必填；回复类可省略，服务端按 tid 反查）
 * @param p.tid    主题 id（回复类必填）
 * @param p.pid    目标楼层（`quote` / `modify` / 评论必填；纯回复可省略）
 * @param p.comment 评论（贴条）准备：服务端会在 `content` 里生成「Reply to …」脚手架
 */
/**
 * `prepare.data.attachs` → 已有附件数组。
 *
 * 服务端下发的是**以数字字符串为键的对象**（`{"0":{…},"1":{…}}`），不是数组；
 * 按 `Object.values` 取值并保持原顺序（`subid` 即登记顺序）。
 *
 * `[实测]` 2026-12-10：`del_attach` 删除后该条**不会从 `attachs` 消失**，而是把
 * `attachurl` **扩展名末字符改成 `_`** 当墓碑记录保留（`.jpg`→`.jp_`、`.png`→`.pn_`）；
 * 这类条目已无文件，必须过滤，否则编辑界面会列出点不开的"幽灵附件"。
 */
export function parseExistingAttachments(raw: unknown): ExistingAttachment[] {
  if (!raw || typeof raw !== 'object') return []
  const list = Array.isArray(raw) ? raw : Object.values(raw as Record<string, unknown>)
  return list
    .filter((v): v is Record<string, unknown> => !!v && typeof v === 'object')
    .map((o) => ({
      name: String(o.name ?? ''),
      url: String(o.attachurl ?? ''),
      orgName: String(o.url_utf8_org_name ?? o.name ?? ''),
      ext: String(o.ext ?? ''),
      size: Number(o.size ?? 0) || 0,
      isImg: String(o.type ?? '') === 'img',
      thumb: o.thumb === undefined || o.thumb === '' ? undefined : String(o.thumb),
      subid: Number(o.subid ?? 0) || 0,
    }))
    // 已删除的墓碑行：attachurl 以 `_` 结尾（.jp_ / .pn_ / .mp_ …）
    .filter((a) => !!a.name && !!a.url && a.url.slice(-1) !== '_')
}

export async function preparePost(p: {
  action: PostAction
  fid?: number
  tid?: number
  pid?: number
  stid?: number
  comment?: boolean
}): Promise<PrepareInfo> {
  const payload = await rawRequest(
    'post.php',
    { __output: 8, __inchst: 'UTF8' },
    'POST',
    {
action: p.action,
      fid: p.fid,
      tid: p.tid,
      pid: p.pid,
      stid: p.stid,
      comment: p.comment ? 1 : undefined,
    },
    undefined,
  )
  const p0 = payload as Record<string, unknown> | null
  const msg = readMessage(payload)
  if (msg && msg[0]) throw new NgaApiError(msg[1] || '无法获取发帖信息')
  if (p0?.error !== undefined && !p0?.data) {
    throw new NgaApiError(errorTextOf(p0.error) ?? '无法获取发帖信息')
  }
  const data = parseEnvelope<Record<string, unknown>>(payload)
  if (!data || data.fid === undefined) throw new NgaApiError('无法获取发帖信息（响应缺少 fid）')

  const forum = data.__F as Record<string, unknown> | undefined
  const user = data.__CU as Record<string, unknown> | undefined
  return {
    action: String(data.action ?? p.action),
    fid: Number(data.fid ?? p.fid ?? 0),
    tid: Number(data.tid ?? p.tid ?? 0),
    pid: Number(data.pid ?? p.pid ?? 0),
    stid: Number(data.stid ?? p.stid ?? 0),
    subject: typeof data.subject === 'string' ? decodeHtmlEntities(data.subject) : '',
    content: typeof data.content === 'string' ? decodeHtmlEntities(data.content) : '',
    auth: typeof data.auth === 'string' ? data.auth : '',
    attachUrl: typeof data.attach_url === 'string' ? data.attach_url : undefined,
    existingAttachments: parseExistingAttachments(data.attachs),
    modifyAppend: Number(data.modify_append ?? 0) || 0,
    contentOrg:
      typeof data.content_org === 'string' ? decodeHtmlEntities(data.content_org) : undefined,
    ifModerator: Number(data.if_moderator ?? 0),
    // 隐藏态回显（[实测] 2026-12-31 pid=892203652）：隐藏时 if_hidden="1" 且 post_type & 2；
    // 未隐藏时 if_hidden 缺失；post_type 另含审核位等，不能按 post_type == 0 判未隐藏。
    hidden: String(data.if_hidden ?? '') === '1' || (Number(data.post_type ?? 0) & 2) !== 0,
    costInfo: typeof data.cost_info === 'string' ? data.cost_info : undefined,
    warnings: normalizeWarnings(data.warning),
    forumName: typeof forum?.name === 'string' ? forum.name : undefined,
    forumBit: Number(forum?.bit_data ?? 0),
    currentUser: user
      ? {
          uid: Number(user.uid ?? 0),
          groupBit: Number(user.group_bit ?? 0),
          admincheck: Number(user.admincheck ?? 0),
        }
      : undefined,
    raw: data,
  }
}

/* ==================== 提交 ==================== */

/**
 * 从正文提取 `mention` 字段（官方 `post.js:3564-3579`）：
 * 匹配 `[@用户名]`（2~30 字符，`.` 不匹配换行），trim、按首次出现顺序去重，
 * 最多 5 个，以 `\t` 拼接；无有效项返回 undefined（不下发该字段）。
 * 新主题 / 回复 / 引用 / 编辑 / 贴条统一携带（官方 `argmap.mention` 对所有动作生效）。
 */
export function extractMention(content: string): string | undefined {
  const names: string[] = []
  // 官方 post.js 用 `.{2,30}?`（`.` 会把中间的 `]` 吞进去，多个 [@甲]…[@乙] 会并成一段）；
  // 用 `[^\]\r\n]` 避免跨段，单条 [@xxx] 结果与官方一致。
  const re = /\[@([^\]\r\n]{2,30}?)\]/g
  let m: RegExpExecArray | null
  while ((m = re.exec(content)) !== null) {
    const name = m[1].trim()
    if (name && !names.includes(name)) names.push(name)
    if (names.length >= 5) break
  }
  return names.length ? names.join('\t') : undefined
}

/**
 * 投票参数 → 官方 `newvote*` 字段 + `post_opt` 位。
 *
 * 官方（`post.js:1665-1700`、`common.js:436-442`）：
 * - 字段名 `newvote / newvote_type / newvote_max / newvote_end / newvote_betmax /
 *   newvote_betmin / newvote_limit`；
 * - 可见性不走字段，而是 `post_opt` 位：`1` → `_OPT_VOTE_REPLY_VIEW(2048)`、
 *   `2` → `_OPT_VOTE_END_VIEW(4096)`；
 * - 两种可见性都要求 `newvote_end`（官方前置校验「投票后可见/结束后可见 必须有结束时间」）。
 *
 * 只在 `new`（新主题）或 `modify`（编辑，且服务端表明无既有投票）时下发；
 * 其它动作一律不发，避免把回复/引用误变成投票主题。
 */
function voteBodyOf(
  vote: VoteCreateParams | undefined,
  action: PostAction,
): Record<string, string | number | undefined> {
  if (!vote || (action !== 'new' && action !== 'modify')) return {}
  const content = vote.content.trim()
  if (!content) return {}
  const optBit = vote.view === 1 ? 2048 : vote.view === 2 ? 4096 : 0
  return {
    newvote: content,
    // 官方 select 的 value：'0' 投票 / '1' 投注 / '2' 评分（空值表示无投票，这里不发）
    newvote_type: vote.type,
    newvote_max: vote.max && vote.max > 0 ? vote.max : undefined,
    newvote_end: vote.endHours && vote.endHours > 0 ? vote.endHours : undefined,
    newvote_betmax: vote.betMax && vote.betMax > 0 ? vote.betMax : undefined,
    newvote_betmin: vote.betMin && vote.betMin > 0 ? vote.betMin : undefined,
    newvote_limit: vote.limit && vote.limit > 0 ? vote.limit : undefined,
    post_opt: optBit || undefined,
  }
}

/**
 * 「隐藏」三态参数（对齐官方 `genForm` 的 `_nochange / checked` 语义）：
 * - 勾选状态与初始状态相同 → `undefined`（不下发，等同 0 = 不改变）；
 * - 原本未隐藏 → 勾选 = `1`（隐藏）；原本隐藏 → 取消勾选 = `2`（取消隐藏）。
 */
export function hiddenParamOf(initiallyHidden: boolean, checked: boolean): 1 | 2 | undefined {
  if (checked === initiallyHidden) return undefined
  return checked ? 1 : 2
}

/**
 * 提交发帖（`post.php`，官方 `genForm` 字段）。
 *
 * 字段取舍（对齐官方 `genForm`，空串/0 官方会丢弃，这里同样不发送）：
 * `action/fid/stid/tid/pid/step=2/nojump=1/lite=htmljs/post_subject/post_content/
 *  hidden/self_reply/modify_append/anony/comment/__inchst`。
 */
export async function sendPost(p: SendPostParams): Promise<SendPostResult> {
  const body: Record<string, string | number | undefined> = {
    action: p.action,
    fid: p.fid,
    step: 2,
    nojump: 1,
    lite: 'htmljs',
    tid: p.tid,
    pid: p.pid,
    stid: p.stid,
    // 官方 genForm 所有动作都带 post_subject（空串会被 argmap 丢弃），回复/引用可填可不填
    post_subject: p.subject?.trim() ? p.subject : undefined,
    // 非 GBK 字符转 `&#码点;` 实体：服务端 GBK 转码失败会误报 2048「内容过短或过长」
    //（见 utils/gbkSafe.ts 头注释；对齐 Kotlin PostParamBuilder 的 encodeNotGbk）
    post_content: encodeNotGbk(p.content),
    // @提及：从原始正文提取 [@用户名]，tab 分隔（官方 post.js:3564-3579,3638）
    mention: extractMention(p.content),
    // hidden：0 = 不改变、1 = 仅版主可见、2 = 取消隐藏（官方 genForm 的 _nochange 语义，
    // [实测] 2026-12-31 pid=892203652：不传/不改动保持原隐藏态，1 置位，2 清位）。
    // new/reply/quote/modify 均适用；未改动由 hiddenParamOf 返回 undefined 而不下发。
    hidden: p.hidden,
    self_reply: p.selfReply ? 1 : 0,
    // 回复仅一次：对齐官方 post.js / 旧 App，把 2^30 位或进 `tpic_misc_bit1`（仅新主题）
    tpic_misc_bit1: p.action === 'new' && p.replyOnce ? 1073741824 : undefined,
    modify_append: p.modifyAppend ? p.modifyAppend : undefined,
    comment: p.comment ? 1 : undefined,
    anony: p.anony ? 1 : undefined,
// 附件：官方 genForm 的 attachments / attachments_check 原样回传
    attachments: p.attachments || undefined,
    attachments_check: p.attachmentsCheck || undefined,
    ...voteBodyOf(p.vote, p.action),
    __inchst: 'UTF-8',
  }
  // 写请求同样走 `/api`：nginx 对所有请求注入 Cookie（见 nginx/nginx.conf.example），
  // 因此不需要再单独保留一个“必须带 Cookie”的前缀。
  const payload = await rawRequest('post.php', {}, 'POST', body)
  const p0 = payload as Record<string, unknown> | null

  // 形态一（回复/引用/编辑实测）：`data.__MESSAGE[0]` 空串 = 成功，[1] 文案、[5] tid、[6] 跳转地址
  const dataMsg = readMessage(payload)
  if (dataMsg && !dataMsg[0]) {
    const url = dataMsg[6] || undefined
    const fromUrl = parseRedirect(url)
    return {
      message: dataMsg[1] || '发贴完毕',
      tid: Number(dataMsg[5]) || fromUrl.tid || Number(p.tid) || 0,
      pid: fromUrl.pid ?? 0,
      url,
    }
  }
  if (dataMsg && dataMsg[0]) throw new NgaApiError(dataMsg[1] || dataMsg[0])

  // 形态二（发新主题实测）：没有 data，走 `error.__MESSAGE`
  //   {"0":":发贴完毕 …","1":"","2":<新 tid>}——`0` 以冒号开头表示成功，冒号后是提示文案
  const errMsg = readMessage({ data: (p0?.error as Record<string, unknown> | undefined)?.__MESSAGE })
  if (errMsg) {
    const head = errMsg[0]
    const okShape = head.startsWith(':') || (head === '' && Boolean(errMsg[1] || errMsg[2]))
    if (okShape) {
      return {
        message: head.replace(/^:/, '') || errMsg[1] || '发贴完毕',
        tid: Number(errMsg[2]) || Number(p.tid) || 0,
        pid: 0,
      }
    }
    throw new NgaApiError(errMsg[1] || head || '发帖失败')
  }

  const errText = errorTextOf(p0?.error)
  throw new NgaApiError(errText ?? '发帖失败：响应缺少 __MESSAGE')
}

/* ==================== 主题分类（topic_key） ==================== */

export interface TopicKeyInfo {
  /** 分类名（官方以 `[分类名]` 前缀写在标题里） */
  name: string
  /** 灰色分类 = 版主指定/强制分类（`bit[1]`） */
  gray: boolean
  /** 分类 bit（`bit[2]`） */
  bit?: number
}

/**
 * 取版面主题分类（`nuke.php?__lib=topic_key&__act=get&fid=<FID>`）。
 *
 * 官方 `post.js` 把分类做成标题前缀：选中的分类以 `[名称]` 拼在 `post_subject` 前面，
 * 服务端按前缀校验（灰色分类为强制分类，必须选一个）。接口无权限时回 `error`。
 */
export async function fetchTopicKeys(fid: number): Promise<TopicKeyInfo[]> {
  try {
    const data = await rawRequest(
      'nuke.php',
      {
        __lib: 'topic_key',
        __act: 'get',
        __output: 8,
        __inchst: 'UTF8',
        fid,
        time: Math.floor(Date.now() / 3600000),
      },
      'GET',
    )
    const rows = parseEnvelope<unknown>(data)
    const list = Array.isArray(rows) ? (Array.isArray(rows[0]) ? rows[0] : rows) : []
    return (list as unknown[])
      .map((row) => {
        const item = row as Record<string, unknown> | string
        if (typeof item === 'string') return { name: item, gray: false }
        const nameVal = item?.['0']
        if (typeof nameVal !== 'string' || !nameVal) return undefined
        return {
          name: nameVal,
          gray: Boolean(item['1']),
          bit: typeof item['2'] === 'number' ? item['2'] : undefined,
        }
      })
      .filter((x): x is TopicKeyInfo => Boolean(x))
  } catch {
    // 分类是可选增强：版面没开分类或接口报错时静默降级（不阻塞发帖）
    return []
  }
}

/* ==================== 附件上传 / 删除 ====================
 * 契约来源：`PostApi.md` §3 `attachUpload`、§4 `attachDel`（官方 `post.js:819-1000`、
 * `bbscode.js:4852-4854`）。
 *
 * - 上传：`POST <attach_url>`（prepare 响应给 `https://img8.nga.cn/attach.php`），
 *   `multipart/form-data`，字段 `func=upload / v2=1 / origin_domain=bbs.nga.cn /
 *   auth=<prepare.auth> / fid=<fid> / __output=1 / attachment_file1=<文件> /
 *   attachment_file1_url_utf8_name=<文件名>`；
 * - 响应 `__output=1` 是**单引号 JS 对象字面量**（不是 JSON），形如
 *   `{data:{attachments:'fid~..~name~..',attachments_check:'..',url:'..'}}`；
 * - `attachments` 是 `~` 分隔的键值串（`fid/aid/ext/name/size/url_utf8_org_name/isimg/thumb/...`），
 *   提交时原样回传 `attachments` + `attachments_check` 才会挂到帖子里；
 * - 服务端会把图片重压缩/转格式（实测 PNG→JPG），**不能假设扩展名不变**；
 * - **未随帖发布的附件是临时文件**，会被系统清理（几分钟后 `attach_del` 返回「无附件」）。
 *
 * 上传端点与页面不同源，统一经 `/upload` 反代（与头像上传同一入口）。
 */

/** 上传后的单个附件（`attachments` 串解析结果，键名照抄服务端） */
export interface UploadedAttachment {
  /** 服务端附件标识（删除时用 `aid`，官方也接受 `name`） */
  aid: string
  /** 落盘文件名（如 `-laxlQ59-8rifKwT1kShi-b9.jpg`） */
  name: string
  /** 扩展名（服务端转换后的真实值） */
  ext: string
  /** 原始文件名（URL 编码前） */
  orgName: string
  /** 字节数 */
  size: number
  /** 是否图片（1/0） */
  isImg: boolean
  /**
   * 附件目录（如 `mon_202612/12`）。
   * 完整相对路径 = `path` + `/` + `name`，不是 `./mon_...` 全路径。
   */
  path: string
  /** 服务端下发的水印/压缩位（原样保留） */
  watermark?: string
  /** 服务端下发的缩略图标记（原样保留） */
  thumb?: string
}

/** `~` 分隔键值串 → 普通对象 */
export function parseAttachmentPairs(raw: string): Record<string, string> {
  const parts = raw.split('~')
  const out: Record<string, string> = {}
  for (let i = 0; i + 1 < parts.length; i += 2) out[parts[i]] = parts[i + 1]
  return out
}

/**
 * 单条 `attachments` 串 → 附件对象。
 *
 * `[实测]`：`url_utf8_org_name` 是**未编码的原文件名**（如 `attach-test.png`），
 * 不能再 `decodeURIComponent`（原文件名含 `%` 时会抛 URIError）；这里只做容错尝试。
 */
export function parseAttachment(raw: string): UploadedAttachment {
  const o = parseAttachmentPairs(raw)
  const orgRaw = o.url_utf8_org_name ?? o.name ?? ''
  let orgName = orgRaw
  try {
    if (/%[0-9a-f]{2}/i.test(orgRaw)) orgName = decodeURIComponent(orgRaw)
  } catch {
    orgName = orgRaw
  }
  return {
    aid: o.aid ?? '',
    name: o.name ?? '',
    ext: o.ext ?? '',
    orgName,
    size: Number(o.size ?? 0) || 0,
    isImg: String(o.isimg ?? '0') === '1',
    path: o.path ?? '',
    watermark: o.watermark,
    thumb: o.thumb,
  }
}

/**
 * 上传响应 → 宽松解析。
 *
 * `__output=1` 是裸 JS 对象字面量（键无引号、值单引号），还可能带
 * `window.script_muti_get_var_store=` 前缀（`[实测]` 2026-12-10），交给 `parseJsLiteral`。
 */
function parseUploadPayload(text: string): Record<string, unknown> | null {
  try {
    return parseJsLiteral<Record<string, unknown>>(text)
  } catch {
    return null
  }
}

/**
 * 读取上传响应体，但**一旦拿到完整 JS 字面量就立即返回**。
 *
 * `[实测]` 2026-12-12：上传接口偶发已经返回完整 `{data:{attachments:…}}`，
 * 但连接迟迟不结束（无 content-length），`resp.text()` 会一直等 EOF，界面卡在
 * “上传中”。按块读取并在能解析出完整对象时主动取消读取，可避开该问题。
 */
async function readUploadResponse(resp: Response): Promise<string> {
  if (!resp.body) return resp.text()
  const reader = resp.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buf = ''
  try {
    for (;;) {
      const { done, value } = await reader.read()
      if (value) {
        buf += decoder.decode(value, { stream: true })
        const body = buf.trim().replace(/;$/, '')
        // 解析成功，或已经拿到 attachments_check 且对象闭合，就视为响应完整
        const complete =
          parseUploadPayload(body) ||
          (/attachments_check\s*:/.test(body) && /}\s*$/.test(body))
        if (complete) {
          void reader.cancel().catch(() => undefined)
          return buf
        }
      }
      if (done) {
        buf += decoder.decode()
        return buf
      }
    }
  } finally {
    try {
      reader.releaseLock()
    } catch {
      /* 已取消或已释放 */
    }
  }
}

/** 上传一个附件；返回附件对象与需要回传的两个串 */
export async function uploadAttachment(p: {
  /** prepare 响应的 `attach_url` */
  attachUrl: string
  /** prepare 响应的 `auth` */
  auth: string
  fid: number
  file: File
}): Promise<{ attachment: UploadedAttachment; attachments: string; attachmentsCheck: string }> {
  const form = new FormData()
  form.append('func', 'upload')
  form.append('v2', '1')
  form.append('origin_domain', 'bbs.nga.cn')
  form.append('auth', p.auth)
  form.append('fid', String(p.fid))
  form.append('__output', '1')
  form.append('attachment_file1', p.file, p.file.name)
  form.append('attachment_file1_url_utf8_name', encodeURIComponent(p.file.name))

  // 上传端点不同源，走同源 `/upload` 反代；多账号切换必须带上账号头（nginx/dev 据此拼 Cookie）
  // 实测偶发响应体迟迟不结束（界面会永远停在“上传中”），90s 超时后交给 UI 提示重试。
  const resp = await fetch('/upload', {
    method: 'POST',
    body: form,
    headers: accountHeader(),
    signal: AbortSignal.timeout(90_000),
  })
  const text = await readUploadResponse(resp)
  if (!resp.ok) throw new NgaApiError(`附件上传失败：HTTP ${resp.status}`)
  const payload = parseUploadPayload(text)
  if (!payload) throw new NgaApiError(`附件上传失败：响应无法解析（${text.slice(0, 120)}）`)
  if (payload.error_code !== undefined) {
    throw new NgaApiError(`附件上传失败（错误码 ${String(payload.error_code)}）`)
  }
  const data = (payload.data ?? {}) as Record<string, unknown>
  const attachments = String(data.attachments ?? '')
  const attachmentsCheck = String(data.attachments_check ?? '')
  if (!attachments) throw new NgaApiError('附件上传失败：服务端未返回附件信息')
  return {
    attachment: parseAttachment(attachments),
    attachments,
    attachmentsCheck,
  }
}

/**
 * 删除已挂到帖子上的附件。
 *
 * `[实测]` 2026-12-10：`aid` 必须传**落盘文件名**（`attachments` 串 / `attachs` 里的 `name`，
 * 形如 `-laxlQ71-dpqgK3ToS6o-4g.jpg`）。传上传串里的 `aid`（`-laxlQ71-dpqg`）或带路径的
 * `attachurl` 都会回 `无指定附件`；成功文案「操作成功 图片附件将从服务器删除」。
 * 未发布的临时附件传 `tid=0&pid=0` 回「无附件」（服务端本就会清理）。
 */
export async function deleteAttachment(p: {
  /** 落盘文件名（`name`），不是上传串里的 `aid` */
  fileName: string
  tid?: number
  pid?: number
}): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    {
      __lib: 'del_attach',
      __act: 'del_attach',
      __output: 3,
      __inchst: 'UTF8',
    },
    'POST',
    { aid: p.fileName, tid: p.tid ?? 0, pid: p.pid ?? 0, raw: 3 },
  )
  const data = parseEnvelope<unknown>(payload)
  const first = Array.isArray(data) ? data[0] : (data as Record<string, unknown> | null)?.['0']
  return String(first ?? '操作成功')
}

/**
 * 最近附件（12.6，`get_recent_attach`）——本主题内当前账号最近上传的图片。
 *
 * 官方 `post.js:2221-2269` 在「回复 / 编辑」表单里懒加载这一行（最多 3 张 + 「更多…」），
 * 点击缩略图按尺寸插入正文。
 *
 * `[实测]` 2026-12-12（tid=48092128，只读）：
 * - 请求 `POST nuke.php?__lib=attachment&__act=get_recent_attach&__output=3`，`tid` 放 body；
 * - 响应是 HTML 包裹的 `window.script_muti_get_var_store={"data":{"0":{...}},"time":…}`
 *   （`http` 层已解包），`data["0"]` 再套一层以数字字符串为键的对象；
 * - 无附件时 `data["0"]` 为 `{}`（不是数组）；
 * - 单项字段与 `attachs` 同形：`{attachurl,size,type,subid,url_utf8_org_name,path,name,ext,thumb,hash}`。
 */
export async function fetchRecentAttach(tid: number): Promise<ExistingAttachment[]> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'attachment', __act: 'get_recent_attach', __output: 3, __inchst: 'UTF8' },
    'POST',
    { tid },
  )
  const data = parseEnvelope<unknown>(payload)
  // 两层「数字键对象」：data → {"0": {"0": 附件, "1": 附件}}
  const map = (data as Record<string, unknown> | null)?.['0'] ?? data
  return parseExistingAttachments(map)
}
