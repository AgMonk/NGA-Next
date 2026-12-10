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
import { NgaApiError, parseEnvelope, rawRequest } from '@/api/http'

/** 发帖动作（对应官方 `post.php?action=`） */
export type PostAction = 'new' | 'reply' | 'quote' | 'modify'

/** 官方 prepare 里的 warning 项：`{0: 状态码, 1: 文案}` */
export interface PostWarning {
  code?: number
  text: string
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
  /** 是否版主（1/0） */
  ifModerator: number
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
  /** 标题：`new` 必填，回复类不使用 */
  subject?: string
  content: string
  /** 评论（贴条）：官方只在 `comment_sub` 里传 1 */
  comment?: boolean
  /** 匿名（主题 50 银币 / 回复 1 银币 / 贴条 1 银币，见 cost_info） */
  anony?: boolean
  /** 仅版主可见（仅 `new`/`modify` 有意义；其它动作固定「不改变」） */
  hidden?: boolean
  /** 回复时同时给楼主发送提醒 */
  selfReply?: boolean
  /** 回复后不再提醒（仅 `new`） */
  replyOnce?: boolean
  /** 编辑时追加而非覆盖（保留原文可见） */
  modifyAppend?: boolean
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
    subject: typeof data.subject === 'string' ? data.subject : '',
    content: typeof data.content === 'string' ? data.content : '',
    auth: typeof data.auth === 'string' ? data.auth : '',
    attachUrl: typeof data.attach_url === 'string' ? data.attach_url : undefined,
    ifModerator: Number(data.if_moderator ?? 0),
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
    post_subject: p.action === 'new' || p.action === 'modify' ? p.subject : undefined,
    post_content: p.content,
    // hidden：0 = 不改变、1 = 仅版主可见、2 = 不隐藏（官方 genForm 的 _nochange 语义）。
    // 只有新主题/编辑表单有这个开关，其余动作固定 0，避免误改可见性。
    hidden: p.action === 'new' || p.action === 'modify' ? (p.hidden ? 1 : 2) : 0,
    self_reply: p.selfReply ? 1 : 0,
    reply_once: p.replyOnce ? 1 : undefined,
    modify_append: p.modifyAppend ? 1 : undefined,
    comment: p.comment ? 1 : undefined,
    anony: p.anony ? 1 : undefined,
    __inchst: 'UTF-8',
  }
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
