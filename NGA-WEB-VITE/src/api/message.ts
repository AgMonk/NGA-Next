/**
 * MessageApi — 私信（会话列表 / 阅读 / 新建 / 回复 / 参与者 / 删除）
 *
 * 契约来源：`MessageApi.md`（官方 `message.js:234-740`、`common.js:186-259`）。
 * 统一 `__lib=message&__act=message`，以 `act` 区分子动作：
 *
 * | 动作 | 方法 | 参数 | 备注 |
 * |---|---|---|---|
 * | `list` | GET | `page` | `data["0"]` 为页对象（数字键会话 + currentPage/rowsPerPage） |
 * | `read` | GET | `mid`、`page` | `data["0"]` = { allmsgs, length, nextPage, subjectBit, userInfo } |
 * | `new` | POST | `subject`、`content`、`to` | 普通账号**每天 1 个新对话**配额 |
 * | `reply` | POST | `mid`、`subject`(可空)、`content` | 成功 `data[0]="操作成功"` |
 * | `add` | POST | `mid`、`to` | 对被添加者等同新对话，受同一配额限制 |
 * | `leave_topic` | POST | `mid`、`luid` | 宽松语义：未参与也返回成功 |
 * | `del_topic` | POST | `mid`（可逗号串） | **普通账号一律「权限不够」**（实测），做 UI 但提示限制 |
 *
 * 字段实测（2026-12-10，bot 63137267）：
 * - 会话项：`mid/last_modify/bit/subject/from/time/last_from/posts/sbit/from_username/`
 *   `last_from_username/from_user_bit/all_user`；`all_user` 为 `uid\t用户名\tuid\t用户名` 的
 *   **真实制表符**串（http 层已在 JSON 解析前转义）；
 * - 消息项：`subject/content/from/time/data/bit/id`，`data["2"]` 为参与者串；
 * - 阅读页 `userInfo` 是以 uid 为键的用户卡片对象。
 */
import { nukeRequest, parseEnvelope, rawRequest } from './http'

/** 会话 / 消息里的用户简项 */
export interface PrivateUser {
  uid: number
  username: string
}

/** 会话列表项 */
export interface PrivateConversation {
  mid: number
  subject: string
  /** 置顶/系统等业务位（原样保留） */
  bit: number
  /** 楼层数 */
  posts: number
  /** 创建时间（unix 秒） */
  time: number
  /** 最后变更时间（unix 秒） */
  lastModify: number
  /** 发起人 uid（0 = 系统） */
  from: number
  fromUsername: string
  lastFrom: number
  lastFromUsername: string
  /** 参与者（含自己） */
  users: PrivateUser[]
}

/** 单条私信 */
export interface PrivateMessage {
  /** 消息 ID（楼层 ID） */
  id: number
  /** 发送者 uid */
  from: number
  /** 时间（unix 秒） */
  time: number
  subject: string
  content: string
  bit: number
  /** 本条消息附带的参与者（`data["2"]`） */
  users: PrivateUser[]
}

/** `userInfo` 里的用户卡片（阅读页按 uid 为键） */
export interface PrivateUserCard {
  uid: number
  username: string
  avatar?: string
  /** 所属用户组（系统账号为 `-1`） */
  groupid?: number
  /** 组内成员号（系统账号固定 `39`） */
  memberid?: number
  /** 头衔文案（系统账号为「系统账号」） */
  honor?: string
}

/** 一个会话的阅读结果 */
export interface PrivateConversationDetail {
  messages: PrivateMessage[]
  /** 下页页码（空串 = 没有更多） */
  nextPage: string
  subjectBit: number
  /** uid → 用户卡片（用于取头像/用户名；系统会话含 `"0"` 这一项） */
  users: Record<string, PrivateUserCard>
}

/**
 * 系统账号判定 —— 只认 `userInfo` 卡片上的三个特征。
 *
 * 实测（2026-12-10，mid=1231981「你完成了任务 每日签到得N币」）：系统会话的
 * `userInfo["0"]` = `{uid:0, username:'#SYSTEM#', groupid:-1, memberid:39, honor:'系统账号'}`。
 *
 * ⚠️ `groupid:-1` / `memberid:39` **不能**当作系统标记——普通用户（如 bot 63137267）
 * 的 `userInfo` 里同样是 `groupid:-1, memberid:39`（那是所属用户组的元数据），
 * 只有 `uid<=0`、`username='#SYSTEM#'`、`honor='系统账号'` 才是系统账号。
 *
 * 另外 `read` 响应里的 `starterUid` 字段实测**恒为空串**，不能用来判断发起人。
 */
export function isSystemAccount(u?: PrivateUserCard | null): boolean {
  if (!u) return false
  return (
    Number(u.uid ?? 0) <= 0 ||
    (u.username ?? '').trim() === '#SYSTEM#' ||
    (u.honor ?? '').trim() === '系统账号'
  )
}

/** `data` 容器归一：`__output=8` 是数字键对象，`11` 是数组 */
function firstData<T>(data: unknown): T | undefined {
  if (Array.isArray(data)) return data[0] as T
  if (data && typeof data === 'object') return (data as Record<string, unknown>)['0'] as T
  return undefined
}

/** `uid\t用户名\tuid\t用户名` → 用户数组 */
export function parseUserTabs(raw: unknown): PrivateUser[] {
  if (typeof raw !== 'string' || !raw) return []
  const parts = raw.split('\t').map((s) => s.trim())
  const out: PrivateUser[] = []
  for (let i = 0; i + 1 < parts.length; i += 2) {
    const uid = Number(parts[i])
    if (!Number.isFinite(uid) || uid <= 0) continue
    out.push({ uid, username: parts[i + 1] ?? '' })
  }
  return out
}

/** 会话列表（`act=list`） */
export async function fetchConversations(page = 1): Promise<{
  list: PrivateConversation[]
  currentPage: number
  rowsPerPage: number
}> {
  const data = await nukeRequest<unknown>('message', 'message', {
    act: 'list',
    page,
    __output: 8,
  })
  const p = firstData<Record<string, unknown>>(data) ?? {}
  const list: PrivateConversation[] = []
  for (const value of Object.values(p)) {
    if (!value || typeof value !== 'object' || Array.isArray(value)) continue
    const o = value as Record<string, unknown>
    if (o.mid === undefined) continue
    list.push({
      mid: Number(o.mid),
      subject: String(o.subject ?? ''),
      bit: Number(o.bit ?? 0),
      posts: Number(o.posts ?? 0),
      time: Number(o.time ?? 0),
      lastModify: Number(o.last_modify ?? 0),
      from: Number(o.from ?? 0),
      fromUsername: String(o.from_username ?? ''),
      lastFrom: Number(o.last_from ?? 0),
      lastFromUsername: String(o.last_from_username ?? ''),
      users: parseUserTabs(o.all_user),
    })
  }
  list.sort((a, b) => b.lastModify - a.lastModify)
  return {
    list,
    currentPage: Number(p.currentPage ?? page),
    rowsPerPage: Number(p.rowsPerPage ?? 0),
  }
}

/** 读一个会话（`act=read`） */
export async function fetchConversation(
  mid: number,
  page = 1,
): Promise<PrivateConversationDetail> {
  const data = await nukeRequest<unknown>('message', 'message', {
    act: 'read',
    mid,
    page,
    __output: 8,
  })
  const box = firstData<Record<string, unknown>>(data) ?? {}
  const msgs = box.allmsgs
  const messages: PrivateMessage[] = []
  if (msgs && typeof msgs === 'object') {
    for (const value of Object.values(msgs as Record<string, unknown>)) {
      if (!value || typeof value !== 'object') continue
      const o = value as Record<string, unknown>
      const extra = o.data as Record<string, unknown> | undefined
      messages.push({
        id: Number(o.id ?? 0),
        from: Number(o.from ?? 0),
        time: Number(o.time ?? 0),
        subject: String(o.subject ?? ''),
        content: String(o.content ?? ''),
        bit: Number(o.bit ?? 0),
        users: parseUserTabs(extra?.['2']),
      })
    }
  }
  // 服务端按 key 顺序返回，但保险起见按时间正序
  messages.sort((a, b) => a.time - b.time || a.id - b.id)

  const users: PrivateConversationDetail['users'] = {}
  const info = box.userInfo
  if (info && typeof info === 'object') {
    for (const [k, v] of Object.entries(info as Record<string, unknown>)) {
      // `userInfo` 里混着 `__GROUPS` 这类元数据键，只收数字 uid
      if (!/^\d+$/.test(k)) continue
      if (!v || typeof v !== 'object') continue
      const o = v as Record<string, unknown>
      const num = (x: unknown) => (x === undefined || x === null || x === '' ? undefined : Number(x))
      users[k] = {
        uid: Number(o.uid ?? k),
        username: String(o.username ?? ''),
        avatar: typeof o.avatar === 'string' ? o.avatar : undefined,
        groupid: num(o.groupid),
        memberid: num(o.memberid),
        honor: typeof o.honor === 'string' ? o.honor : undefined,
      }
    }
  }
  return {
    messages,
    nextPage: String(box.nextPage ?? ''),
    subjectBit: Number(box.subjectBit ?? 0),
    users,
  }
}

/** 写操作统一的提示文案提取 */
function firstText(data: unknown): string {
  if (Array.isArray(data)) return String(data[0] ?? '操作成功')
  if (data && typeof data === 'object') {
    const o = data as Record<string, unknown>
    return String(o['0'] ?? o.__MESSAGE ?? '操作成功')
  }
  return String(data ?? '操作成功')
}

/** 新建会话（普通账号每天 1 个；`to` 为逗号分隔 UID / 用户名） */
export async function newConversation(p: {
  subject: string
  content: string
  to: string
}): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'message', __act: 'message', act: 'new', raw: 3, __output: 11, __inchst: 'UTF8' },
    'POST',
    { subject: p.subject, content: p.content, to: p.to },
  )
  return firstText(parseEnvelope<unknown>(payload))
}

/** 回复会话 */
export async function replyConversation(p: {
  mid: number
  subject?: string
  content: string
}): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'message', __act: 'message', act: 'reply', raw: 3, __output: 11, __inchst: 'UTF8' },
    'POST',
    { mid: p.mid, subject: p.subject ?? '', content: p.content },
  )
  return firstText(parseEnvelope<unknown>(payload))
}

/** 添加参与者 */
export async function addParticipants(mid: number, to: string): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'message', __act: 'message', act: 'add', raw: 3, __output: 11, __inchst: 'UTF8' },
    'POST',
    { mid, to },
  )
  return firstText(parseEnvelope<unknown>(payload))
}

/** 移除参与者 */
export async function removeParticipant(mid: number, luid: number): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    {
      __lib: 'message',
      __act: 'message',
      act: 'leave_topic',
      raw: 3,
      __output: 11,
      __inchst: 'UTF8',
    },
    'POST',
    { mid, luid },
  )
  return firstText(parseEnvelope<unknown>(payload))
}

/** 删除会话（普通账号服务端返回「权限不够」，调用方原样提示） */
export async function deleteConversations(mids: number[]): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'message', __act: 'message', act: 'del_topic', raw: 3, __output: 11, __inchst: 'UTF8' },
    'POST',
    { mid: mids.join(',') },
  )
  return firstText(parseEnvelope<unknown>(payload))
}
