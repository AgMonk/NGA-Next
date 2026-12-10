/**
 * FollowApi — 关注（动态 / 关注列表 / 关注与取关）
 *
 * 契约来源：`NGA-WEB-API/documents/FollowApi.md`（对应官方 JS `ucp.js:958-1091`、
 * `common.js:3675-3694`）。
 *
 * | 用途 | 请求 | 来源 |
 * |---|---|---|
 * | 关注动态 | POST `nuke.php?__lib=follow_v2&__act=get_push_list&page=<页>` | #1 |
 * | 关注列表 | POST `nuke.php?__lib=follow_v2&__act=get_follow&page=<页>` | #5 |
 * | 关注用户 | POST `nuke.php?__lib=follow_v2&__act=follow`（`id` / `type=1`） | #3 |
 * | 取消关注用户 | POST 同上（`id` / `type=8`） | #4 |
 *
 * **`__output` 统一取 `8`**（`[实测]` 2026-12-10，经 `/api-1` 转发端点）：
 * - `get_push_list` 与 `get_follow` 的 `8` 形态均可用；`get_follow` 的 `11` 实测返回
 *   `["请求错误"]`（00-conventions §5 记的 K6 缺陷），故不能沿用内核默认的 `11`；
 * - `follow`（写）的 `8` 形态同样可用（`{"data":{"0":"操作成功"}}`），
 *   比官方 JS 的 `raw=3` 干净得多——`raw=3`/`__output=3` 会把 JSON 包进
 *   `<html><script>window.script_muti_get_var_store=…</script></body></html>`，
 *   客户端用 `8` 可省掉这层剥离。
 */
import { parseEnvelope, rawRequest } from './http'
import { decodeHtmlEntities } from '@/utils/html'

/* ==================== 通用归一 ==================== */

/** 数组 / `"0".."n"` 键对象双形态取值（`__output=8` 为数字键对象，`11` 为数组） */
function nth(data: unknown, idx: number): unknown {
  if (Array.isArray(data)) return data[idx]
  if (data && typeof data === 'object') return (data as Record<string, unknown>)[String(idx)]
  return undefined
}

/** 条目集合归一：数组或 `"0".."n"` 键对象 → 数组 */
function toEntries(raw: unknown): unknown[] {
  if (!raw) return []
  if (Array.isArray(raw)) return raw
  if (typeof raw === 'object') return Object.values(raw as Record<string, unknown>)
  return []
}

/** 数字安全取值（服务端空字段是 `""`，不能直接 `Number`） */
function toNum(v: unknown, fallback = 0): number {
  const n = Number(v)
  return Number.isFinite(n) ? n : fallback
}

/** 写操作回执：`data` 为 `{"0":"操作成功"}` / `["操作成功"]` 双形态 */
function replyText(data: unknown): string {
  if (Array.isArray(data)) return String(data[0] ?? '操作成功')
  if (data && typeof data === 'object') {
    const o = data as Record<string, unknown>
    return String(o['0'] ?? '操作成功')
  }
  return data ? String(data) : '操作成功'
}

/* ==================== 关注动态（FollowApi #1） ==================== */

/**
 * 动态类型（`common.js:3680-3683` 的 `_DATA_TYPE`，与 Kotlin `FollowStatusType` 一致）：
 * `1`=关注的用户发布了主题、`2`=发布了回复、`3`=收藏了主题或回复。
 */
export type FollowDynamicType = 1 | 2 | 3

export interface FollowDynamic {
  /** 动态 id（`field 0`，仅作列表 key） */
  id: number
  type: FollowDynamicType
  /** 发布者 uid（type=3 时为收藏者 uid） */
  userId: number
  topicId: number
  /** 回复 pid（发布/收藏的是主题时为 0） */
  replyId: number
  /** 被回复的 pid（type=2）或主题作者 uid（type=3） */
  targetId: number
  /** 动态时间（unix 秒） */
  time: number
  /** 服务端给的现成摘要（含 `[uid]` / `[tid]` BBCode；用户或主题缺失时作为兜底展示） */
  summary: string
  /** `data[1]` 用户表里的用户名（缺省时只看 summary） */
  username?: string
  /** 头像原始地址（多图用 `|` 分隔，取首个可用） */
  avatar?: string
  /** `data[4]` 主题表里的标题（已反转义） */
  subject?: string
  /** 主题作者（`data[4]`） */
  topicAuthor?: string
  /** 主题作者 uid */
  topicAuthorId?: number
  /** 主题回复数 */
  replies?: number
}

export interface FollowDynamicPage {
  items: FollowDynamic[]
  /** 当前页（服务端 `data[3]`） */
  page: number
  /** 总页数（服务端 `data[2]`），空数据时为 1 */
  totalPages: number
}

/**
 * 关注动态（`follow_v2&__act=get_push_list`）。
 *
 * `[实测]` 2026-12-10（`__output=8`，35 条/页）响应 `data` 结构：
 * - `data[0]`：动态条目（数字键对象），每条为 `{0:id,1:type,2:uid,3:tid,4:pid,5:target,6:time,…,summary}`；
 * - `data[1]`：用户表 `uid → {uid,username,avatar,groupid,bit_data,…}`；
 * - `data[2]`：总页数（115）；`data[3]`：当前页；
 * - `data[4]`：主题表 `tid → {tid,subject,author,authorid,replies,…}`。
 *
 * 无关注时服务端返回 `{"0":{},"1":"","2":"","3":"","4":""}`（各段为空字符串），
 * 故 `data[1]`/`data[4]` 必须按「可能不是对象」处理。
 */
export async function fetchFollowDynamics(page = 1): Promise<FollowDynamicPage> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'follow_v2', __act: 'get_push_list', __output: 8 },
    'POST',
    { page },
  )
  const data = parseEnvelope<unknown>(payload)

  const userMap = (nth(data, 1) ?? {}) as unknown
  const topicMap = (nth(data, 4) ?? {}) as unknown
  const users = userMap && typeof userMap === 'object' ? (userMap as Record<string, unknown>) : {}
  const topics = topicMap && typeof topicMap === 'object' ? (topicMap as Record<string, unknown>) : {}

  const items: FollowDynamic[] = []
  for (const raw of toEntries(nth(data, 0))) {
    if (!raw || typeof raw !== 'object') continue
    const r = raw as Record<string, unknown>
    const id = toNum(r['0'] ?? r.id, -1)
    const type = toNum(r['1'] ?? r.type)
    if (id < 0 || (type !== 1 && type !== 2 && type !== 3)) continue
    const userId = toNum(r['2'] ?? r.userId)
    const topicId = toNum(r['3'] ?? r.topicId)
    const user = users[String(userId)]
    const u = user && typeof user === 'object' ? (user as Record<string, unknown>) : undefined
    const topic = topics[String(topicId)]
    const t = topic && typeof topic === 'object' ? (topic as Record<string, unknown>) : undefined
    items.push({
      id,
      type: type as FollowDynamicType,
      userId,
      topicId,
      replyId: toNum(r['4'] ?? r.replyId),
      targetId: toNum(r['5'] ?? r.targetId),
      time: toNum(r['6'] ?? r.timestamp),
      summary: decodeHtmlEntities(String(r.summary ?? '')),
      username: u ? decodeHtmlEntities(String(u.username ?? '')) || undefined : undefined,
      avatar: typeof u?.avatar === 'string' && u.avatar ? u.avatar : undefined,
      subject: t ? decodeHtmlEntities(String(t.subject ?? '')) || undefined : undefined,
      topicAuthor: t ? decodeHtmlEntities(String(t.author ?? '')) || undefined : undefined,
      topicAuthorId: t ? toNum(t.authorid) || undefined : undefined,
      replies: t ? toNum(t.replies) : undefined,
    })
  }

  const totalPages = toNum(nth(data, 2))
  return {
    items,
    page: toNum(nth(data, 3), page) || page,
    totalPages: totalPages > 0 ? totalPages : 1,
  }
}

/* ==================== 关注列表（FollowApi #5） ==================== */

export interface FollowedUser {
  uid: number
  username: string
  /** 用户组 id（`groupid`，-1 = 普通用户） */
  groupId: number
  /** 账号状态位（`bit_data`，判注销/锁定用） */
  bitData: number
  /** 头像原始地址（多图 `|` 分隔） */
  avatar?: string
}

/**
 * 关注列表（`follow_v2&__act=get_follow`）。
 *
 * `[实测]` 2026-12-10（`__output=8`）：`data[0]` 为数字键对象，条目字段
 * `uid` / `username` / `groupid` / `bit_data` / `avatar`（与 9.7 节一致）。
 *
 * ⚠️ **服务端不返回总数、也不返回页码上限**：超出末页时 `data[0]` 是空对象
 * （`{"0":{}}`）。故翻页只能「请求下一页 → 空则回退」，见视图里的处理。
 */
export async function fetchFollowList(page = 1): Promise<FollowedUser[]> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'follow_v2', __act: 'get_follow', __output: 8 },
    'POST',
    { page },
  )
  const data = parseEnvelope<unknown>(payload)
  const out: FollowedUser[] = []
  for (const raw of toEntries(nth(data, 0))) {
    if (!raw || typeof raw !== 'object') continue
    const r = raw as Record<string, unknown>
    const uid = toNum(r.uid)
    if (uid <= 0) continue
    out.push({
      uid,
      username: decodeHtmlEntities(String(r.username ?? '')) || `UID ${uid}`,
      groupId: toNum(r.groupid ?? r.gid, -1),
      bitData: toNum(r.bit_data ?? r.bit, 0),
      avatar: typeof r.avatar === 'string' && r.avatar ? r.avatar : undefined,
    })
  }
  return out
}

/* ==================== 关注 / 取关（FollowApi #2/#3/#4） ==================== */

/**
 * 关注动作的 `type` 位掩码（`common.js:3675-3683`，与 Kotlin `FollowType` 一致）：
 *
 * | 值 | 含义 |
 * |---|---|
 * | `1` / `8` | 关注 / 取消关注**用户** |
 * | `2` / `16` | 关注 / 取消关注**主题** |
 * | `4` / `32` | 关注 / 取消关注**回复** |
 * | `64` / `128` | 关注 / 取消关注**用户的回复** |
 *
 * 本客户端目前只接入「用户」维度（`1` / `8`），其余类型留给「主题/回复关注」入口。
 */
export type FollowType = 1 | 2 | 4 | 8 | 16 | 32 | 64 | 128

/**
 * 通用关注操作（FollowApi #2）。
 *
 * `[实测]` 2026-12-10（`__output=8`）：`id` 与 `type` 放 POST 表单即可
 * （官方 JS 把 `type` 拼在 query、`id` 放表单，两种位置服务端都接受），
 * 响应 `data` 为 `{"0":"操作成功"}`；重复关注/重复取关同样是 `操作成功`。
 */
export async function followTarget(id: number | string, type: FollowType): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'follow_v2', __act: 'follow', __output: 8 },
    'POST',
    { id, type },
  )
  return replyText(parseEnvelope<unknown>(payload))
}

/** 关注用户（FollowApi #3，`type=1`） */
export function followUser(uid: number | string): Promise<string> {
  return followTarget(uid, 1)
}

/**
 * 取消关注用户（FollowApi #4，`type=8`）。
 *
 * ⚠️ 官方 JS 里 `commonui.myfollow.unfollow`（`ucp.js:1094-1096`）是空实现，
 * 真正的取关入口是 `commonui.follow(8, uid)`；服务端对「本来就没关注」的 uid
 * 也回 `操作成功`，所以写操作本身是幂等的。
 */
export function unfollowUser(uid: number | string): Promise<string> {
  return followTarget(uid, 8)
}
