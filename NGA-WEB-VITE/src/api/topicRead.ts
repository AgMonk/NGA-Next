/**
 * TopicReadApi — 主题详情（TopicReadApi.md §5 readTopic / §7 toReply；00-conventions §5/§9.18）
 *
 * 请求形态（实测 2026-12-09）：
 * - `read.php?tid=<TID>&page=<PAGE>&authorid=<UID>&__output=8` → JSON（`__R` 数字键对象，
 *   GBK 直出需 GB18030 解码 + 制表符转义，http.ts 已统一处理）。
 * - `read.php?pid=<PID>&to=1` → 上游 302 由中转转换为 JSON
 *   `{"redirect":true,"location":"/read.php?tid=<TID>&page=<N>#pid<PID>Anchor"}`
 *   （nga-web.conf `error_page 302 =200 /handle_302`，无需 nginx 配合改动）。
 * - 服务端偶发固定字节截断响应（00-conventions 9.5，与 __output 无关）→ 降级为
 *   无 `__output` HTML 形态，DOMParser 自行解析（用户要求，2026-12-09）。
 *
 * 字段语义（Kotlin ReplyListBody/ReplyInfo/TopicInfo + ts-nga-local TopicDetail/Reply 对齐）：
 * - `score`=赞数、`score_2`=踩数（疑似版主可见）、`recommend`=推荐分（非赞数）
 * - `lou`=楼层号（0=主楼）、`reply_to`=引用回复 pid
 * - `alterinfo`：`[E<unix> <uid> <n>]\t` 编辑记录（仅取 E 段；L/U/A 操作记录本期不做）
 * - `from_client`：来源客户端字符串（如 "101 /"），直接展示
 * - `attachs`：数字键对象（url/size/type/dscp/url_utf8_org_name/path/name/ext/thumb）
 * - `__U`：uid 条目 + `__GROUPS`（memberid→[名,bit,id]）+ `__MEDALS`（子类型id→[icon,名,描述,id]）
 *   + `__REPUTATIONS`（声望种类id→{0:种类名, uid:值}）；负数 uid 为匿名桶（`#anony_xxx`）
 */
import { NgaApiError, parseEnvelope, phpRequest, rawRequest, readPageHtml, quoteBareKeys } from './http'
import { decodeNgaText, decodeUnicodeEscapes, stripUnsafeHtml } from '@/utils/html'
import { toProxyUrl } from '@/utils/imageUrl'
import { normalizeBuffs, resolvePortrait, type BuffMap } from '@/utils/buffAvatar'
import { accountStatusOf, type AccountStatus } from '@/utils/accountStatus'
import { titleStyleFromBit1, typeBadges, unpackTopicMisc, type TitleStyle, type TypeBadge } from '@/utils/topicMisc'
import { anonymousNameOf } from '@/utils/anonymous'
/* ==================== 类型 ==================== */

export interface AttachItem {
  /** 代理后的资源地址（/static/attach/...） */
  url: string
  /** 原始文件名（url_utf8_org_name 优先） */
  name?: string
  sizeKb?: number
  /** NGA 附件 type（0=图片） */
  type?: string
  ext?: string
  description?: string
}

export interface MedalInfo {
  id: number
  name: string
  description: string
  /** 代理后的徽章图标地址（/static/res/...） */
  url: string
}

/** 版面自定义声望等级（`__F.custom_level`，参考 ts-nga-local TopicDetail/ReplyTable） */
export interface CustomLevel {
  /** 等级门槛声望值 */
  rank: number
  /** 等级名 */
  name: string
}

export interface TopicUser {
  uid: number
  username: string
  /** 匿名展示名（authorid<0 时有效） */
  anonymousName?: string
  /** 展示头像（已按 buff 改写：131 换脸 / 111 隐藏，见 utils/buffAvatar.ts） */
  avatarUrl?: string
  /** 头像是否被 131 换成了道具脸部图 */
  avatarFaceBuffed?: boolean
  /** 正文末尾的换脸小尾巴（官方 `append`，如「咩」「poi」，渲染为「……咩~」） */
  avatarBuffAppend?: string
  /** 该用户生效中的 buff（`__U[uid].buffs` 归一，bid → 生效记录） */
  buffs?: BuffMap
  memberid?: number
  groupName?: string
  /** 各声望种类的值（键=种类 id） */
  reputation: Record<number, number>
  /** 威望（rvrc / 10，官方口径） */
  prestige: number
  postCount?: number
  /** 注册时间（`__U[uid].regdate`，unix 秒；用于显示「注册时长」） */
  regTimestamp?: number
  medals: MedalInfo[]
  /** 用户签名（BBCode，设置开启「显示签名」时渲染） */
  signature?: string
  /** 账号状态（注销 / 锁定 / NUKED）；正常账号为 undefined（`__U[uid].bit|bit_data`） */
  accountStatus?: AccountStatus
}

export interface ReplyItem {
  pid: number
  tid: number
  /** 楼层号（0=主楼） */
  lou: number
  authorid: number
  subject?: string
  /** BBCode 原文（JSON 模式与 HTML 降级模式统一走 BBCode 解析渲染） */
  content?: string
  postdate?: string
  postTimestamp?: number
  /** 最后编辑时间（alterinfo E 段） */
  lastEditTime?: number
  /** 赞数 */
  score: number
  /** 踩数（疑似版主可见） */
  score2: number
  /** 推荐分（非赞数） */
  recommend: number
  fromClient?: string
  /** 引用的回复 pid */
  replyTo?: number
  type?: number
  statusBadges: TypeBadge[]
  attachments: AttachItem[]
  /** 作者在本主题中被处罚（post_misc_var["16"]） */
  punished: boolean
  /** 楼中楼评论/贴条（comment，数字键对象或数组归一；子项不再嵌套） */
  comments?: ReplyItem[]
  /** 热评（hotreply，结构同 comment） */
  hotReplies?: ReplyItem[]
  /** 评论目标贴条 id（comment_to_id） */
  commentToId?: number
}

export interface TopicDetail {
  /** 数据来源：json=__output=8；html=截断降级 */
  source: 'json' | 'html'
  tid: number
  fid: number
  /** 合集 id（topic_misc 解包） */
  stid?: number
  subject: string
  subjectStyle: TitleStyle
  typeBadges: TypeBadge[]
  authorid: number
  authorName?: string
  postdate?: number
  /** 回复数（__T.replies） */
  replies: number
  recommend?: number | string
  page: number
  /** 楼层总数（含主楼） */
  rows: number
  rowsPage: number
  totalPages: number
  forumName?: string
  punishedUserIds: number[]
  users: Record<number, TopicUser>
  anonymous: Record<number, string>
  groups: Record<number, string>
  medals: Record<number, MedalInfo>
  /** 版面声望种类 id（__REPUTATIONS 首键） */
  reputationKind?: number
  /** 版面声望种类名 */
  reputationName?: string
  /** 自定义声望等级（按 rank 降序；声望值取 `value >= rank` 的第一个为等级名） */
  customLevels: CustomLevel[]
  items: ReplyItem[]
}

/* ==================== 匿名用户名 ==================== */

// 匿名名换算移入 utils/anonymous.ts（列表 thread.php 与详情 __U 共用一份实现），
// 语义不变，详见该文件注释。
export { anonymousNameOf } from '@/utils/anonymous'

/* ==================== alterinfo / 附件 ==================== */

/** alterinfo 的 E 段 → 最后编辑时间（`[E1785690788 0 0]\t`）；L/U/A 段本期不解析 */
export function lastEditTimeOf(alterinfo?: string | null): number | undefined {
  if (!alterinfo) return undefined
  const m = /\[E(\d{9,})/.exec(alterinfo)
  if (!m) return undefined
  const n = Number(m[1])
  return Number.isFinite(n) && n > 0 ? n : undefined
}

/** 附件原名字段解码：url_utf8_org_name 为混合编码（%XX 十六进制字节直拼），逐字节还原 */
function decodeAttachOrgName(raw?: string | null): string | undefined {
  if (!raw) return undefined
  try {
    const bytes: number[] = []
    const re = /%([0-9a-fA-F]{2})/g
    let last = 0
    let m: RegExpExecArray | null
    while ((m = re.exec(raw)) !== null) {
      bytes.push(...Array.from(raw.slice(last, m.index), (c) => c.charCodeAt(0)))
      bytes.push(Number.parseInt(m[1], 16))
      last = m.index + m[0].length
    }
    bytes.push(...Array.from(raw.slice(last), (c) => c.charCodeAt(0)))
    const text = new TextDecoder('utf-8', { fatal: false }).decode(new Uint8Array(bytes))
    return text || undefined
  } catch {
    return raw || undefined
  }
}

function normalizeAttachs(attachs: unknown): AttachItem[] {
  if (!attachs || typeof attachs !== 'object') return []
  const list: AttachItem[] = []
  for (const item of Object.values(attachs as Record<string, unknown>)) {
    const a = item as Record<string, unknown>
    const url = typeof a.url === 'string' ? a.url : typeof a.attachurl === 'string' ? a.attachurl : ''
    if (!url) continue
    list.push({
      url: toProxyUrl(url) ?? url,
      name: decodeAttachOrgName(typeof a.url_utf8_org_name === 'string' ? a.url_utf8_org_name : undefined)
        ?? (typeof a.name === 'string' ? a.name : undefined),
      sizeKb: Number(a.size) || undefined,
      type: a.type !== undefined ? String(a.type) : undefined,
      ext: typeof a.ext === 'string' ? a.ext : undefined,
      description: typeof a.dscp === 'string' && a.dscp ? a.dscp : undefined,
    })
  }
  return list
}

/* ==================== 自定义声望等级 ==================== */

/**
 * 解析 `__F.custom_level`：`[{r:-21000,n:"妹妹酱"},...]`（裸键 JSON，升序存储）。
 * 返回按 rank **降序** 的等级表（声望值从高往低找第一个 `value >= rank` 即等级名，
 * ts-nga-local `buildTopicDetailData` 同款）。
 */
export function parseCustomLevels(raw: unknown): CustomLevel[] {
  if (typeof raw !== 'string' || !raw) return []
  try {
    // 裸键 JSON：{r:..,n:..} → 补引号后 parse（quoteBareKeys 对数字键/标识符键均适用）
    const parsed = JSON.parse(quoteBareKeys(raw)) as { r?: number | string; n?: string }[]
    if (!Array.isArray(parsed)) return []
    return parsed
      .map((it) => ({ rank: Number(it?.r) || 0, name: String(it?.n ?? '') }))
      .filter((it) => it.name)
      .sort((a, b) => b.rank - a.rank)
  } catch {
    return []
  }
}

/** 声望值 → 等级名（从高往低找第一个 `value >= rank`） */
export function levelNameOf(levels: CustomLevel[], value: number): string | undefined {
  return levels.find((l) => value >= l.rank)?.name
}

/* ==================== __U 用户上下文 ==================== */

interface UserContext {
  users: Record<number, TopicUser>
  anonymous: Record<number, string>
  groups: Record<number, string>
  medals: Record<number, MedalInfo>
  reputationKind?: number
  reputationName?: string
}

function parseReputationKind(data: unknown): { kind?: number; name?: string } {
  if (!data || typeof data !== 'object') return {}
  const first = Object.keys(data as Record<string, unknown>)[0]
  if (first === undefined) return {}
  const kind = Number(first)
  const entry = (data as Record<string, unknown>)[first]
  const name = Array.isArray(entry) ? undefined : (entry as Record<string, unknown> | undefined)?.['0']
  return { kind: Number.isFinite(kind) ? kind : undefined, name: typeof name === 'string' ? name : undefined }
}

function normalizeUserContext(__U: unknown): UserContext {
  const ctx: UserContext = { users: {}, anonymous: {}, groups: {}, medals: {} }
  if (!__U || typeof __U !== 'object') return ctx
  const repKind = parseReputationKind((__U as Record<string, unknown>)['__REPUTATIONS'])
  ctx.reputationKind = repKind.kind
  ctx.reputationName = repKind.name
  for (const [key, value] of Object.entries(__U as Record<string, unknown>)) {
    if (key === '__REPUTATIONS') continue
    if (key === '__GROUPS') {
      for (const g of Object.values(value as Record<string, unknown>)) {
        const arr = g as Record<string, unknown>
        const id = Number(arr?.['2'])
        if (Number.isFinite(id)) ctx.groups[id] = String(arr?.['0'] ?? '')
      }
      continue
    }
    if (key === '__MEDALS') {
      for (const m of Object.values(value as Record<string, unknown>)) {
        const arr = m as Record<string, unknown>
        const id = Number(arr?.['3'])
        if (!Number.isFinite(id)) continue
        const icon = String(arr?.['0'] ?? '')
        ctx.medals[id] = {
          id,
          name: String(arr?.['1'] ?? ''),
          description: String(arr?.['2'] ?? ''),
          url: toProxyUrl(`https://img4.nga.178.com/ngabbs/medal/${icon}`) ?? icon,
        }
      }
      continue
    }
    const uid = Number(key)
    if (!Number.isFinite(uid)) continue
    const u = value as Record<string, unknown>
    if (uid < 0) {
      // 匿名桶：username 形如 #anony_<hex>，转换为中文匿名名
      const name = anonymousNameOf(typeof u?.username === 'string' ? u.username : undefined)
      if (name) ctx.anonymous[uid] = name
      continue
    }
    const rep: Record<number, number> = {}
    if (typeof u.reputation === 'string' && u.reputation) {
      for (const pair of u.reputation.split(',')) {
        const [k, v] = pair.split('_')
        const rk = Number(k)
        if (Number.isFinite(rk)) rep[rk] = Number(v) || 0
      }
    }
    const memberid = Number(u.memberid) || undefined
    const medalIds =
      typeof u.medal === 'string' && u.medal && u.medal !== '0'
        ? u.medal.split(',').map(Number).filter((n) => Number.isFinite(n) && n > 0)
        : []
    // buff 头像：131 换脸（变羊/变POI…）、111 隐藏（`commonui.selectUserPortrait` 同序）
    const buffs = normalizeBuffs(u.buffs)
    const portrait = resolvePortrait(typeof u.avatar === 'string' ? u.avatar : undefined, buffs)
    ctx.users[uid] = {
      uid,
      username: decodeNgaText(typeof u.username === 'string' ? u.username : '') || String(uid),
      avatarUrl: portrait.url || undefined,
      avatarFaceBuffed: portrait.faceBuffed,
      avatarBuffAppend: portrait.append,
      buffs,
      memberid,
      groupName: memberid !== undefined ? ctx.groups[memberid] : undefined,
      reputation: rep,
      prestige: (Number(u.rvrc) || 0) / 10,
      postCount: Number(u.postnum) || undefined,
      regTimestamp: Number(u.regdate) || undefined,
      medals: medalIds.map((id) => ctx.medals[id]).filter(Boolean),
      signature: typeof u.signature === 'string' && u.signature ? decodeNgaText(u.signature) : undefined,
      // 账号状态位：官方 `bit` 与 `bit_data` 两处同值，取先有的一个（用户要求标出注销/锁定/NUKED，2026-12-09）
      accountStatus: accountStatusOf(
        (u.bit as number | string | undefined) ?? (u.bit_data as number | string | undefined),
      ),
    }
  }
  return ctx
}

/* ==================== JSON 模式归一 ==================== */

function numKeysToList(raw: unknown): Record<string, unknown>[] {
  if (Array.isArray(raw)) return raw as Record<string, unknown>[]
  if (!raw || typeof raw !== 'object') return []
  return Object.values(raw as Record<string, unknown>).filter(
    (v): v is Record<string, unknown> => v !== null && typeof v === 'object',
  )
}

/** 单条回复归一（__R 条目 / hotreply / comment 子项同构）。
 * shallow=true 时不解析子项嵌套（comment/hotreply 子项一般不再带嵌套） */
function buildReplyItem(r: Record<string, unknown>, tid: number, punishedIds: number[], shallow = false): ReplyItem {
  const lou = Number(r.lou) || 0
  const authorid = Number(r.authorid) || 0
  const ts = Number(r.postdatetimestamp) || undefined
  const item: ReplyItem = {
    pid: Number(r.pid) || 0,
    tid: Number(r.tid) || tid,
    lou,
    authorid,
    subject: typeof r.subject === 'string' && r.subject ? decodeNgaText(r.subject) : undefined,
    content: typeof r.content === 'string' ? decodeNgaText(r.content) : undefined,
    postdate: typeof r.postdate === 'string' ? r.postdate : undefined,
    postTimestamp: ts,
    lastEditTime: lastEditTimeOf(typeof r.alterinfo === 'string' ? r.alterinfo : undefined),
    score: Number(r.score) || 0,
    score2: Number(r.score_2) || 0,
    recommend: Number(r.recommend) || 0,
    fromClient: typeof r.from_client === 'string' && r.from_client ? r.from_client : undefined,
    replyTo: r.reply_to !== undefined && r.reply_to !== null && Number(r.reply_to) > 0 ? Number(r.reply_to) : undefined,
    type: Number(r.type) || undefined,
    statusBadges: typeBadges(Number(r.type) || 0),
    attachments: normalizeAttachs(r.attachs),
    punished: punishedIds.includes(authorid),
  }
  if (!shallow) {
    // 楼中楼评论 / 热评：数字键对象或数组（实测 comment 为数字键对象，2026-12-09）
    const comments = numKeysToList(r.comment)
    if (comments.length) item.comments = comments.map((c) => buildReplyItem(c, tid, punishedIds, true))
    const hots = numKeysToList(r.hotreply)
    if (hots.length) item.hotReplies = hots.map((c) => buildReplyItem(c, tid, punishedIds, true))
    const toId = Number(r.comment_to_id) || 0
    if (toId > 0) item.commentToId = toId
  }
  return item
}

function normalizeItems(__R: unknown, tid: number, punishedIds: number[]): ReplyItem[] {
  const items = numKeysToList(__R).map((r) => buildReplyItem(r, tid, punishedIds))
  items.sort((a, b) => a.lou - b.lou)
  return items
}

function normalizeTopicRead(data: Record<string, unknown>, source: 'json' | 'html'): TopicDetail {
  const __T = (data.__T ?? {}) as Record<string, unknown>
  const __F = (typeof data.__F === 'object' && data.__F !== null ? data.__F : {}) as Record<string, unknown>
  const tid = Number(__T.tid) || 0
  const misc = unpackTopicMisc(typeof __T.topic_misc === 'string' ? __T.topic_misc : undefined)
  const punishedRaw = ((__T.post_misc_var ?? {}) as Record<string, unknown>)['16']
  const punishedIds =
    typeof punishedRaw === 'string' && punishedRaw
      ? punishedRaw.split(',').map(Number).filter((n) => Number.isFinite(n) && n > 0)
      : []
  const ctx = normalizeUserContext(data.__U)
  const rows = Number(data.__ROWS) || Number(__T.replies) || 0
  const rowsPage = Number(data.__R__ROWS_PAGE) || 20
  const page = Number(data.__PAGE) || 1
  const author = ctx.users[Number(__T.authorid) || -1]
  return {
    source,
    tid,
    fid: Number(__T.fid) || 0,
    stid: misc.stid,
    subject: decodeNgaText(typeof __T.subject === 'string' ? __T.subject : '') || '',
    subjectStyle: titleStyleFromBit1(misc.bit1),
    typeBadges: typeBadges(Number(__T.type) || 0),
    authorid: Number(__T.authorid) || 0,
    authorName: author?.username ?? (typeof __T.author === 'string' ? decodeNgaText(__T.author) : undefined),
    postdate: Number(__T.postdate) || undefined,
    replies: Number(__T.replies) || 0,
    recommend: __T.recommend !== undefined ? (__T.recommend as number | string) : undefined,
    page,
    rows,
    rowsPage,
    totalPages: Math.max(1, Math.ceil(rows / rowsPage)),
    forumName: decodeNgaText(String(__F.name ?? '')) || undefined,
    customLevels: parseCustomLevels(__F.custom_level),
    punishedUserIds: punishedIds,
    users: ctx.users,
    anonymous: ctx.anonymous,
    groups: ctx.groups,
    medals: ctx.medals,
    reputationKind: ctx.reputationKind,
    reputationName: ctx.reputationName,
    items: normalizeItems(data.__R, tid, punishedIds),
  }
}

/* ==================== to=1 定位 ==================== */

export interface ReplyLocation {
  tid: number
  page: number
  pid: number
}

/** 解析 to=1 的 location：`/read.php?tid=X&page=N#pid<PID>Anchor` */
export function parseReplyLocation(location: string): ReplyLocation {
  const u = new URL(location, 'https://bbs.nga.cn')
  const tid = Number(u.searchParams.get('tid')) || 0
  const page = Number(u.searchParams.get('page')) || 1
  const m = /#pid(\d+)Anchor/i.exec(u.hash)
  return { tid, page, pid: m ? Number(m[1]) : 0 }
}

/**
 * to=1：由回复 pid 定位主题内位置。
 *
 * 依赖中转链路的 302→JSON 转换（nga-web.conf `error_page 302 =200 /handle_302`，
 * dev 直连 9081 同样转换），返回 `{redirect:true, location:"/read.php?tid=..&page=..#pid..Anchor"}`。
 */
export async function fetchReplyLocation(pid: number): Promise<ReplyLocation> {
  const payload = await rawRequest('read.php', { pid, to: 1, __inchst: 'UTF8' })
  const loc = (payload as Record<string, unknown> | null)?.location
  if (typeof loc === 'string' && loc) return parseReplyLocation(loc)
  throw new NgaApiError('定位回复失败：响应缺少 location 字段')
}

/** 单条回复（`read.php?pid=<PID>` 非 to=1 形态）的解析结果 */
export interface SingleReplyResult {
  tid: number
  /** 主题标题（`__T.subject`） */
  subject: string
  reply: ReplyItem
  /** 作者等用户上下文（取证：作者名、匿名名、会员组） */
  users: TopicDetail['users']
  groups: TopicDetail['groups']
  anonymous: TopicDetail['anonymous']
}

/**
 * 按 pid 取单条回复内容（**非 to=1**）。
 *
 * 与 `fetchReplyLocation` 的区别：`to=1` 只回 302→location（拿页码用，见 TopicReadApi.md §7），
 * 不带 `to` 时 `read.php?pid=<PID>&__output=8` 直接回单帖视图——`__R` 只有一条
 * （`__R__ROWS=1`），`__T`/`__F`/`__U` 信封齐全，可解析出正文与作者
 * （TopicReadApi.md §1）。
 *
 * ⚠️ 该形态下 `lou` 是相对值（恒为 0），**不能当楼层号**（00-conventions 实测备注），
 * 调用方只用 `content`/`subject`/`postdate`/作者。
 */
export async function fetchReplyByPid(pid: number): Promise<SingleReplyResult> {
  const data = await phpRequest<Record<string, unknown>>('read.php', { pid })
  const detail = normalizeTopicRead(data, 'json')
  const reply = detail.items.find((i) => i.pid === pid) ?? detail.items[0]
  if (!reply) throw new NgaApiError('该回复不存在或已被删除')
  return {
    tid: detail.tid || reply.tid,
    subject: detail.subject,
    reply,
    users: detail.users,
    groups: detail.groups,
    anonymous: detail.anonymous,
  }
}

/* ==================== 请求入口（含截断降级） ==================== */

/**
 * 获取主题详情。
 *
 * `__output=8` 解析失败（服务端偶发截断、非 JSON）时降级为无 `__output` 的
 * HTML 形态并自行解析；官方业务错误（如「权限不够」）不降级、原样抛出。
 *
 * `page=e`（末页）在此统一换算成真实页码，**保证不会停在 page=1**：
 * 1. 直接请求 `e`，服务端通常已把 `__PAGE` 归一成末页；
 * 2. 若拿到的 `totalPages <= 1`（服务端未归一 / 降级解析丢了 `__ROWS`），
 *    再取一次第 1 页复核 `__ROWS`：确实多页就跳到末页，确认单页才保留第 1 页。
 */
export async function fetchTopic(
  tid: number,
  page?: number | string,
  authorid?: number,
  anonymPid?: number,
): Promise<TopicDetail> {
  const detail = await requestTopic(tid, page, authorid, anonymPid)
  if (page !== 'e') return detail
  if (detail.totalPages > 1) {
    // 服务端已归一：页对不上时补一次真实末页
    return detail.page === detail.totalPages ? detail : requestTopic(tid, detail.totalPages, authorid, anonymPid)
  }
  // totalPages<=1：要么确实单页，要么这次响应没带出总页数（截断/降级），用第 1 页复核
  const probe = await requestTopic(tid, 1, authorid, anonymPid)
  if (probe.totalPages > 1) return requestTopic(tid, probe.totalPages, authorid, anonymPid)
  return probe
}

/**
 * 单次取页：JSON 优先，形态类失败降级 HTML
 *
 * `anonymPid`：楼层「只看(匿名)」——官方楼层菜单对匿名楼把「只看作者」换成
 * `read.php?tid=&pid=&opt=512`（read.js 菜单 23 的 `type & 262144` 分支）。
 * 实测（2026-12-10）：该形态返回**该匿名回复本身**（`__ROWS=1`，正文与楼层号正常），
 * 非匿名 pid 同样只回一条，故只在匿名楼层提供此入口。
 */
async function requestTopic(
  tid: number,
  page?: number | string,
  authorid?: number,
  anonymPid?: number,
): Promise<TopicDetail> {
  const params: Record<string, string | number | undefined> = {
    tid,
    page,
    authorid,
    ...(anonymPid ? { pid: anonymPid, opt: 512 } : {}),
  }
  try {
    const data = await phpRequest<Record<string, unknown>>('read.php', params)
    return normalizeTopicRead(data, 'json')
  } catch (e) {
    // 仅传输/形态类失败才降级：非 JSON、空响应、HTTP 状态码；业务 error（官方文案）不降级
    const retriable = e instanceof NgaApiError && /^(非 JSON|HTTP |空响应)/.test(e.message)
    if (!retriable) throw e
    return fetchTopicFromHtml(tid, page, authorid, anonymPid)
  }
}

/* ==================== HTML 降级解析 ==================== */

/** 引号内逗号保护的参数切分（ts-nga-local `parseParameters` 同源） */
function parseParams(text: string | undefined): string[] | undefined {
  if (!text) return undefined
  const t1 = text.replace(/["'](.*?)["']/g, (m) => m.replace(/,/g, '\u0001'))
  return t1
    .split(',')
    .map((s) => s.replace(/['"]/g, '').trim())
    .map((s) => s.replace(/\u0001/g, ','))
    .map((s) => (s === 'null' ? '' : s))
}

/** 提取指定 id 的相邻 <script> 内容（ts-nga-local `scriptMatcher` 同源） */
function scriptMatcher(root: Element, id: string, re: RegExp): string | undefined {
  const tag = root.querySelector(`#${CSS.escape(id)}`)?.nextElementSibling
  if (tag && tag.tagName === 'SCRIPT') {
    const script = tag.innerHTML.replace(/[\n\r]/g, '')
    return re.exec(script)?.[1]
  }
  return undefined
}

/**
 * 平衡括号提取 `marker(参数)` 的参数串（引号感知）。
 *
 * HTML 模式 `userInfo.setAll(JSON)` 的 JSON 内含 `);` 序列（签名/正文），朴素
 * 非贪婪正则 `\)\s*;` 会越过 JSON 边界吸进后续脚本（实测截到 51966 字符）导致
 * JSON.parse 失败、用户上下文全空（表现为「全部显示匿名」）。按括号深度 +
 * 字符串状态扫描才能正确截断（实测 14222 字符 parse 成功）。
 */
function extractBalancedArgs(html: string, marker: string): string | undefined {
  const start = html.indexOf(marker)
  if (start < 0) return undefined
  let i = start + marker.length
  // 跳过到首个 '('
  while (i < html.length && html[i] !== '(') i++
  if (i >= html.length) return undefined
  i++ // 进括号
  const begin = i
  let depth = 1
  let inStr = false
  let quote = ''
  for (; i < html.length; i++) {
    const ch = html[i]
    if (inStr) {
      if (ch === '\\') { i++; continue }
      if (ch === quote) inStr = false
    } else if (ch === '"' || ch === "'") {
      inStr = true
      quote = ch
    } else if (ch === '(' || ch === '[' || ch === '{') {
      depth++
    } else if (ch === ')' || ch === ']' || ch === '}') {
      depth--
      if (depth === 0) return html.slice(begin, i)
    }
  }
  return undefined
}

/** 降级 HTML 楼层正文提取：`postcontent<lou>` 内容为 **BBCode 源码 + `<br/>` 换行**（实测 2026-12-09），
 * 夹杂少量官方已渲染标签（a/table 等）。去脚本后 `<br>` 归一为 `\n`、实体两遍解码，交 BBCode 解析器渲染。 */
function extractHtmlContent(el: Element | null): string | undefined {
  if (!el) return undefined
  const raw = stripUnsafeHtml(el.innerHTML).replace(/<br\s*\/?>/gi, '\n')
  const text = decodeNgaText(raw)
  return text || undefined
}

const ATTACH_EXT_IMAGE = new Set(['jpg', 'jpeg', 'png', 'gif', 'webp', 'bmp'])

/** 附件是否可直接内嵌展示 */
export function isImageAttach(a: AttachItem): boolean {
  if (a.type === '0') return true
  return ATTACH_EXT_IMAGE.has((a.ext ?? a.url.split('.').pop() ?? '').toLowerCase())
}

export async function fetchTopicFromHtml(
  tid: number,
  page?: number | string,
  authorid?: number,
  anonymPid?: number,
): Promise<TopicDetail> {
  const html = await readPageHtml({
    tid,
    page,
    authorid,
    ...(anonymPid ? { pid: anonymPid, opt: 512 } : {}),
    __inchst: 'UTF8',
  })
  const doc = new DOMParser().parseFromString(html, 'text/html')

  // 主题级：__CURRENT_TID / __PAGE / postArg.setDefault
  const currentTid = Number(/__CURRENT_TID=(\d+)/.exec(html)?.[1]) || tid
  const pageRaw = /__PAGE\s*=\s*(\{.+?\})\s*;/.exec(html)?.[1]
  let totalPages = 1
  let curPage = Number(page) || 1
  let rowsPage = 20
  if (pageRaw) {
    try {
      const pageData = JSON.parse(quoteBareKeys(pageRaw)) as Record<string, number | string>
      totalPages = Number(pageData['1']) || 1
      curPage = Number(pageData['2']) || curPage
      rowsPage = Number(pageData['3']) || 20
    } catch {
      // 页码数据异常：保持默认
    }
  }
  // `page=e`（末页）在 HTML 形态下没有 `__PAGE`（截断降级）时会退化成第 1 页，
  // 导致视图把 URL replace 回 page=1（用户实测问题）。能拿到总页数时以总页数为准。
  if (page === 'e' && totalPages > 1) curPage = totalPages
  const setDefault = parseParams(/commonui\.postArg\.setDefault\((.+)\)/.exec(html)?.[1]) ?? []
  const fid = Number(setDefault[0]) || 0
  const stid = Number(setDefault[1]) > 0 ? Number(setDefault[1]) : undefined
  const setTid = Number(setDefault[2]) || currentTid
  const authoridHtml = Number(setDefault[3]) || 0
  const punishedIds = (setDefault[5] ?? '')
    .split(',')
    .map(Number)
    .filter((n) => Number.isFinite(n) && n > 0)

  // 用户上下文：userInfo.setAll(JSON)——平衡括号提取（朴素正则会被 JSON 内 ");" 截断/越界）
  let ctx: UserContext = { users: {}, anonymous: {}, groups: {}, medals: {} }
  const setAllJson = extractBalancedArgs(html, 'commonui.userInfo.setAll')
  if (setAllJson) {
    try {
      ctx = normalizeUserContext(JSON.parse(setAllJson.replace(/\t/g, '\\t')))
    } catch {
      // 用户数据异常：不阻塞主体渲染
    }
  }

  // 逐楼：.forumbox.postbox 相邻 script 的 postArg.proc 参数 + DOM 正文
  const items: ReplyItem[] = []
  const boxes = Array.from(doc.getElementsByClassName('forumbox postbox')) as HTMLElement[]
  for (const box of boxes) {
    const script = box.nextElementSibling
    if (!script || script.tagName !== 'SCRIPT') continue
    const inner = script.innerHTML.replace(/[\n\r]/g, '')
    const raw = /commonui\.postArg\.proc\((.+?)\)if/.exec(inner)?.[1]
    const params = parseParams(raw)?.filter((s) => !s.startsWith('$'))
    if (!params?.length) continue
    const lou = Number(params[0])
    if (!Number.isFinite(lou)) continue
    const recScore = (params[8] ?? '').split(',').map(Number)
    const alterinfo = scriptMatcher(box, `alertc${lou}`, /commonui\.loadAlertInfo\((.+?)\)/)
    const alterParams = parseParams(alterinfo)
    const attachRaw = scriptMatcher(box, `postattach${lou}`, /attach\.load.+?(\[.+?\])/)
    let attachs: AttachItem[] = []
    if (attachRaw) {
      try {
        const fixed = attachRaw.replace(/([{,])(\w+?):/g, '$1"$2":').replace(/'/g, '"')
        attachs = normalizeAttachs(JSON.parse(fixed))
      } catch {
        // 附件参数异常：跳过
      }
    }
    const authorid = Number(params[6]) || 0
    const ts = Number(params[7]) || undefined
    const content = extractHtmlContent(doc.getElementById(`postcontent${lou}`))
    items.push({
      pid: Number(params[3]) || 0,
      tid: setTid,
      lou,
      authorid,
      subject: doc.getElementById(`postsubject${lou}`)?.innerText?.trim() || undefined,
      content,
      postdate: doc.getElementById(`postdate${lou}`)?.innerText?.trim() || undefined,
      postTimestamp: ts,
      lastEditTime: lastEditTimeOf(alterParams?.[0]),
      score: recScore[1] || 0,
      score2: recScore[2] || 0,
      recommend: recScore[0] || 0,
      fromClient: params[12] || undefined,
      statusBadges: typeBadges(Number(params[4]) || 0),
      attachments: attachs,
      punished: punishedIds.includes(authorid),
    })
  }
  items.sort((a, b) => a.lou - b.lou)

  const author = ctx.users[authoridHtml]
  const maxLou = items.length ? items[items.length - 1].lou : 0
  const minRows = (totalPages - 1) * rowsPage + 1
  // DOM innerText 已由浏览器解码 HTML 实体，仅残留 \uXXXX 需还原
  const subjectText = decodeUnicodeEscapes(doc.getElementById('currentTopicName')?.innerText?.trim() || '')
  return {
    source: 'html',
    tid: setTid || currentTid,
    fid,
    stid,
    subject: subjectText,
    subjectStyle: titleStyleFromBit1(Number(setDefault[4]) || undefined),
    typeBadges: typeBadges(Number(setDefault[10]) || 0),
    authorid: authoridHtml,
    authorName: author?.username,
    postdate: items[0]?.postTimestamp,
    replies: Math.max(0, Math.max(maxLou, minRows) - 1),
    page: curPage,
    rows: Math.max(maxLou + 1, minRows),
    rowsPage,
    totalPages,
    forumName: doc.getElementById('currentForumName')?.innerText?.trim() || undefined,
    customLevels: parseCustomLevels(/__CUSTOM_LEVEL=(.+?);?\s*$/m.exec(html)?.[1]?.trim()),
    punishedUserIds: punishedIds,
    users: ctx.users,
    anonymous: ctx.anonymous,
    groups: ctx.groups,
    medals: ctx.medals,
    reputationKind: ctx.reputationKind,
    reputationName: ctx.reputationName,
    items,
  }
}

/* ==================== 赞 / 踩 ====================
 * 契约来源：TopicReadApi.md §9 `agree` / §10 `disagree`（官方 `read.js:1081-1084`，实测 2026-12-07）。
 *
 * `POST nuke.php?__lib=topic_recommend&__act=add&value=1|-1&tid=&pid=&raw=3`
 * - `value=1` 赞、`value=-1` 踩；`pid` 为回复 id，主楼传 0；
 * - 必须带 `raw=3`：纯 query 不带 raw 会返回 HTML 框架页（toggle 生效但响应不可解析）；
 * - **toggle 语义**：同一个 value 再执行一次即取消，`data[1]` 为本次变化量 +1/-1；
 * - `data[0]` 是服务端提示文案（「你对这个帖子表示支持」/「你取消了对这个帖子的支持」），
 *   直接展示给用户；`data[2]` 语义未确认（观察值 4/17/8/18），不使用；
 * - 不能对自己的帖子赞踩：`error.0` =「不能支持或反对自己发布的帖子」，
 *   由 parseEnvelope 抛 NgaApiError，调用方原样提示；
 * - 计数落点：赞数 = `read.php` 的 `score`，踩数 = `score_2`（普通用户可能看不到），
 *   `recommend`（推荐分）不随赞踩变化。
 */

export interface RateResult {
  /** 服务端提示文案（可直接展示） */
  message: string
  /** 本次变化量：+1 生效、-1 取消 */
  delta: number
}

/** 赞 / 踩单条回复（toggle：同一 value 再调用即取消） */
export async function rateReply(p: {
  tid: number
  /** 回复 pid；主楼传 0 */
  pid: number
  /** 1=赞，-1=踩 */
  value: 1 | -1
}): Promise<RateResult> {
  const payload = await rawRequest(
    'nuke.php',
    {
      __lib: 'topic_recommend',
      __act: 'add',
      value: p.value,
      tid: p.tid,
      pid: p.pid,
      raw: 3,
      // 必须显式给 __output=11：缺省时服务端返回 HTML 包裹的
      // `<script>window.script_muti_get_var_store={...}</script>`（实测 2026-12-10），
      // 走 stripJsVarStore 无法剥离 → 无法解析；带 11 时为纯 JSON（error 数组 / data 对象）。
      __output: 11,
      __inchst: 'UTF8',
    },
    'POST',
  )
  const data = parseEnvelope<Record<string, unknown> | unknown[]>(payload)
  // data 形如 {"0":"提示","1":1,"2":4}；宽松解析后键为字符串，数组形态兜底
  const pick = (k: string): unknown =>
    Array.isArray(data) ? data[Number(k)] : (data as Record<string, unknown> | null)?.[k]
  return { message: String(pick('0') ?? '操作成功'), delta: Number(pick('1') ?? 0) }
}
