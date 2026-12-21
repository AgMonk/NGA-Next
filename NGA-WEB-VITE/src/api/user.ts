/**
 * UserApi — 用户信息（UserApi.md userinfo 实测 2026-12-08）
 *
 * nuke.php?__lib=ucp&__act=get&__output=8&uid=<UID>（需显式 uid，响应 GBK 声明由 http 层解码）
 * data["0"] 字段实测：uid/username/group(id)/title/honor/newpm/verified/regdate/medal/
 *   avatar(| 分隔多头像)/sign/ipLoc/buffs{9:描述,4:start,5:end}/items/follow_num/follow_by_num/
 *   posts/money/fame/rvrc(威望×10)/reputation{名称,数值,描述}/more_info{8:总赞,9:年度礼物}
 *
 * **money 语义（实测 2026-12-09）**：单位为**铜币**。官方 `commonui.calc_money`
 * （commonSpec.js）换算：金币 = floor(c/10000)，银币 = floor(c/100) - 金币×100，
 * 铜币 = 余数。即 100 铜币 = 1 银币，100 银币 = 1 金币。
 *
 * **medal 语义（实测 2026-12-09）**：逗号分隔的徽章 sub_type 列表（如 `260` / `423,260`），
 * 需再用 `func=item&act=info&types=2,<subType>,...` 取名称与图标。
 */
import { htmlRequest, nukeRequest, parseEnvelope, rawRequest } from './http'
import { fetchMedalInfo, type ItemTypeInfo } from './item'
import { normalizeBuffs, resolvePortrait } from '@/utils/buffAvatar'

/** 货币换算：铜币 → 金/银/铜（官方 commonui.calc_money 规则） */
export interface MoneyBreakdown {
  /** 原始值（铜币） */
  raw: number
  /** 金币（1 金 = 10000 铜） */
  gold: number
  /** 银币（1 银 = 100 铜，0–99） */
  silver: number
  /** 铜币（0–99） */
  copper: number
}

export function splitMoney(money: number): MoneyBreakdown {
  const c = Number.isFinite(money) ? Math.max(0, Math.floor(money)) : 0
  const gold = Math.floor(c / 10000)
  const silver = Math.floor(c / 100) - gold * 100
  const copper = c - gold * 10000 - silver * 100
  return { raw: c, gold, silver, copper }
}

export interface UserBuff {
  id: number
  /** buff 类型（131 换脸 / 111 隐藏头像 / 107 客户端皮肤 …） */
  bid: number
  /** 主参数（131 为官方 `__AVATAR_LIST` 键） */
  v0: number
  /** 描述文本（服务端已拼好，如"客户端皮肤 (107) 持续至2029-10-11 16:26 (5)"） */
  description: string
  start?: number
  end?: number
}

export interface UserReputation {
  name: string
  value: number
  description?: string
}

export interface UserInfo {
  uid: number
  username: string
  groupName: string
  groupId: number
  /** 认证状态（原始数值） */
  verified: number
  /** 账号激活状态文案（由 bit / verified 映射，参考 ts-nga-local AccountStatus） */
  accountStatus: string
  /** 个人版面：{fid, name}，无则 undefined */
  userForum?: { fid: string; name: string }
  /** 头衔/荣誉 */
  title?: string
  honor?: string
  /** 注册时间（unix 秒） */
  regdate: number
  /** 徽章 sub_type ID 列表（原始逗号分隔字符串解析） */
  medalIds: number[]
  /** 徽章详情（名称/图标），需额外请求 item info */
  medals: ItemTypeInfo[]
  /** 头像（| 分隔多张） */
  avatars: string[]
  /** 主头像展示地址（已按 buff 改写：131 换脸 / 111 隐藏；空表示不显示） */
  avatarDisplay?: string
  /** 头像是否被 111 buff 隐藏（此时不展示任何头像图） */
  avatarHidden?: boolean
  sign?: string
  newpm: number
  ipLoc?: string
  buffs: UserBuff[]
  items: number
  followNum: number
  followByNum: number
  posts: number
  /** 货币（单位：铜币） */
  money: number
  /** 货币换算明细（金/银/铜） */
  moneyParts: MoneyBreakdown
  /** 威望（rvrc，×10 存储） */
  rvrc: number
  reputations: UserReputation[]
  /** 总赞数 */
  totalAgree?: number
  /** 本年度获赠礼物数 */
  totalGifts?: number
  /** 是否改过名（`usernameChanged` 非 0；官方据此显示「改名/曾用名」入口） */
  usernameChanged?: boolean
  /**
   * **当前登录者是否已关注该用户**（`follow`，`[实测]` 2026-12-10：关注=1、未关注=0、
   * 看自己时字段缺失）。
   *
   * 不要和 `followNum`（`follow_num`，该用户关注了多少人）混淆：`ucp get` 只对
   * 本人返回 `follow_num`，看别人时只有 `follow_by_num`（被关注数）。
   */
  followed: boolean
}

interface RawBuff {
  '0'?: number
  '1'?: number
  '6'?: number
  '9'?: string
  '4'?: number
  '5'?: number
}

/**
 * 激活状态：按 bit 位判定（官方 activeInfo 的 bit 分支 / ts-nga-local AccountStatus）。
 * bit 缺失时退化为 verified 数值分支（1=激活码、4=手机、5=微信、0=未激活、负数=各类锁定）。
 */
function accountStatusOf(bit: number, verified: number): string {
  if (bit & (1 << 24)) return '已注销'
  const lock = bit & 0xe00000 // 位 21/22/23 组合
  if (lock) {
    if (lock === (1 << 22)) return 'NUKED'
    if (lock === ((1 << 22) | (1 << 23))) return '锁定(注)'
    if (lock === ((1 << 21) | (1 << 23))) return '锁定(广)'
    if (lock === (1 << 23)) return '锁定(安)'
    if (lock === ((1 << 21) | (1 << 22))) return '锁定(安)'
  }
  if (bit & (1 << 20)) return '已激活'
  if (bit & (1 << 29)) return '关联'
  if (verified === 0) return '未激活'
  if (verified === 1) return '已激活'
  if (verified === 4) return '已激活(手机)'
  if (verified === 5) return '已激活(微信)'
  if (verified < 0) return '锁定'
  return ''
}

export async function fetchUserInfo(uid: string | number): Promise<UserInfo> {
  const data = await nukeRequest<Record<string, unknown>>(
    'ucp',
    'get',
    { uid, __output: 8 },
  )
  // data["0"] 为用户对象（parseEnvelope 已剥 data 信封）
  const o = ((data as Record<string, unknown>)?.['0'] ?? data) as Record<string, unknown>
  if (!o || o.uid === undefined) throw new Error('用户不存在')

  const rawBuffs = (o.buffs ?? {}) as Record<string, RawBuff>
  const buffs: UserBuff[] = Object.values(rawBuffs)
    .filter((b) => b && typeof b === 'object')
    .map((b) => ({
      id: Number(b['0']),
      bid: Number(b['1'] ?? 0),
      v0: Number(b['6'] ?? 0),
      description: String(b['9'] ?? ''),
      start: b['4'] ? Number(b['4']) : undefined,
      end: b['5'] ? Number(b['5']) : undefined,
    }))

  const rawRep = (o.reputation ?? {}) as Record<string, Record<string, unknown>>
  const reputations: UserReputation[] = Object.values(rawRep)
    .filter((r) => r && typeof r === 'object')
    .map((r) => ({
      name: String(r['0'] ?? ''),
      value: Number(r['1'] ?? 0),
      description: r['2'] ? String(r['2']) : undefined,
    }))

  const moreInfo = (o.more_info ?? {}) as Record<string, { type?: number; data?: number }>
  let totalAgree: number | undefined
  let totalGifts: number | undefined
  for (const mi of Object.values(moreInfo)) {
    if (mi?.type === 8) totalAgree = mi.data
    if (mi?.type === 9) totalGifts = mi.data
  }

  // userForum：{0: fid, 1: 名称}，HTTP 层已按 GB18030 解码，无需再做百分号解码
  const rawForum = (o.userForum ?? {}) as Record<string, unknown>
  const userForum = typeof rawForum === 'object' && rawForum['1']
    ? { fid: String(rawForum['0'] ?? ''), name: String(rawForum['1']) }
    : undefined

  const verified = Number(o.verified ?? o.yz ?? 0)

  // medal：逗号分隔的徽章 sub_type 列表（如 "260" / "423,260"）
  const medalIds = String(o.medal ?? '')
    .split(',')
    .map((s) => Number(s.trim()))
    .filter((n) => Number.isFinite(n) && n > 0)

  const avatars: string[] = []
  if (o.avatar) {
    // avatar 字段：| 分隔多头像；首段为完整路径，后续段（如 ".a/xxx"）是同目录下的变体文件名
    const parts = String(o.avatar)
      .split('|')
      .map((s) => s.trim())
      .filter(Boolean)
    if (parts.length) {
      const firstRaw = parts[0].replace(/^https?:\/\/img\.nga\.cn\//, '')
      const dir = firstRaw.slice(0, firstRaw.lastIndexOf('/') + 1)
      for (const p of parts) {
        const rel = p.replace(/^https?:\/\/img\.nga\.cn\//, '')
        // ".a/" 等点前缀是服务端变体标记，实际文件在同目录：剥掉标记拼目录（实测 200）
        const path = rel.startsWith('.') ? `${dir}${rel.replace(/^\.[a-z]\//i, '')}` : rel
        avatars.push(`/static/attach/${path}`)
      }
    }
  }

  const money = Number(o.money ?? 0)

  // 主头像按 buff 改写（官方 `selectUserPortrait`）：131 换脸、111 隐藏；
  // 下方「头像相册」仍展示真实上传的多张原图，不受 buff 影响
  const portrait = resolvePortrait(
    typeof o.avatar === 'string' ? o.avatar : undefined,
    normalizeBuffs(o.buffs),
  )

  // 徽章详情：需额外请求 item info（失败不阻断主信息展示）
  let medals: ItemTypeInfo[] = []
  if (medalIds.length) {
    try {
      medals = await fetchMedalInfo(medalIds)
    } catch {
      medals = []
    }
  }

  return {
    uid: Number(o.uid),
    username: String(o.username ?? ''),
    groupName: String(o.group ?? ''),
    groupId: Number(o.groupid ?? 0),
    verified,
    accountStatus: accountStatusOf(Number(o.bit ?? 0), verified),
    userForum,
    title: o.title ? String(o.title) : undefined,
    honor: o.honor ? String(o.honor) : undefined,
    regdate: Number(o.regdate ?? 0),
    medalIds,
    medals,
    avatars,
    avatarDisplay: portrait.url || undefined,
    avatarHidden: portrait.hidden,
    sign: o.sign ? String(o.sign) : undefined,
    newpm: Number(o.newpm ?? 0),
    ipLoc: o.ipLoc ? String(o.ipLoc) : undefined,
    buffs,
    items: Number(o.items ?? 0),
    followNum: Number(o.follow_num ?? 0),
    followByNum: Number(o.follow_by_num ?? 0),
    posts: Number(o.posts ?? 0),
    money,
    moneyParts: splitMoney(money),
    rvrc: Number(o.rvrc ?? 0),
    reputations,
    totalAgree,
    totalGifts,
    usernameChanged: Number(o.usernameChanged ?? 0) !== 0,
    followed: Number(o.follow ?? 0) === 1,
  }
}

/**
 * 从 `nuke.php?func=ucp` 的 HTML 里抠出 `var __UCPUSER = {...}` 的 JSON 串。
 * 用花括号配平扫描而不是正则（签名等字段里会出现 `;` `}`）。
 */
function extractUcpUserJson(html: string): string | null {
  const key = 'var __UCPUSER'
  const at = html.indexOf(key)
  if (at < 0) return null
  const start = html.indexOf('{', at)
  if (start < 0) return null
  let depth = 0
  let inStr = false
  let esc = false
  for (let p = start; p < html.length; p++) {
    const c = html[p]
    if (inStr) {
      if (esc) esc = false
      else if (c === '\\') esc = true
      else if (c === '"') inStr = false
      continue
    }
    if (c === '"') inStr = true
    else if (c === '{') depth++
    else if (c === '}') {
      depth--
      if (depth === 0) return html.slice(start, p + 1)
    }
  }
  return null
}

/**
 * 轻量 IP 属地查询：只取 `ipLoc`，不走勋章等全量解析。
 *
 * 走 **HTML 形态** `nuke.php?uid=<UID>&func=ucp`（`[实测]` 2026-12-10）：
 * - 该形态**不受** `__lib=ucp&__act=get` 的频率限制——30 次无间隔连发全 200
 *   （单次约 210ms、约 12KB GBK）；同端点 JSON 形态（`__act=get&__output=8`）
 *   连发第 5 次即 503，且去掉 `__output` 同样是第 5 次起 503。
 * - 页面内 `var __UCPUSER = {...}` 带 `ipLoc`（省级），与 JSON 形态同值。
 * 代价是响应体大 12 倍（12KB vs 952B），逐楼 20 个约 240KB，可接受。
 * 失败（无 `__UCPUSER`）时回退 JSON 形态，多一层兜底。
 */
export async function fetchIpLoc(uid: string | number): Promise<string | null> {
  try {
    const html = await htmlRequest('nuke.php', { uid, func: 'ucp' })
    const json = extractUcpUserJson(html)
    if (json) {
      const o = JSON.parse(json) as Record<string, unknown>
      return o.ipLoc ? String(o.ipLoc) : null
    }
  } catch {
    // 落到下面的 JSON 形态兜底
  }
  const data = await nukeRequest<Record<string, unknown>>('ucp', 'get', { uid, __output: 8 })
  const o = ((data as Record<string, unknown>)?.['0'] ?? data) as Record<string, unknown>
  return o.ipLoc ? String(o.ipLoc) : null
}

/**
 * 用户中心「曾用名」条目。
 *
 * 服务端字段：`time`（该名字的截止时间，unix 秒，Kotlin `OldName.kt` 别名）、`username`。
 */
export interface OldName {
  username: string
  time?: number
}

/**
 * 曾用名 `ucp&__act=oldname`（官方 `ucp.js:160-170` 的「改名」入口）。
 *
 * `[实测]` 2026-12-10 uid=17601424 →
 * `[[{"time":1680179991,"username":"苗尚青"}]]`：**外层数组按 uid 分组**
 * （一次可查多个 uid，Kotlin 声明 `List<List<OldName>>`），内层是该用户的曾用名；
 * `time` 为该名字停用（改名）的时间点。未改过名的用户返回空数组。
 *
 * 入口可见性由 `ucp get` 的 `usernameChanged` 决定（官方同款判断），
 * 调用方按该标记决定是否发起请求——`ucp` 有 503 频率限制（见 `fetchIpLoc`）。
 */
export async function fetchOldNames(uid: string | number): Promise<OldName[]> {
  const data = await nukeRequest<unknown>('ucp', 'oldname', { uid })
  const groups = Array.isArray(data) ? data : [data]
  const list: OldName[] = []
  for (const group of groups) {
    if (!group || typeof group !== 'object') continue
    const rows = Array.isArray(group)
      ? group
      : Object.values(group as Record<string, unknown>)
    for (const row of rows as Array<Record<string, unknown>>) {
      const name = row?.username
      if (typeof name !== 'string' || !name) continue
      list.push({ username: name, time: row.time ? Number(row.time) : undefined })
    }
  }
  return list
}

/* ==================== 签名（查询 / 设置） ====================
 * 契约来源：`AccountApi.md` §签名、官方 `common.js:293-302`（getSign / setSign）。
 *
 * - 查询：`GET nuke.php?__lib=set_sign&__act=get&uid=&raw=3` → `data[0]` 为签名原文
 *   （BBCode，空串表示没有签名）；
 * - 设置：`POST nuke.php?__lib=set_sign&__act=set&uid=&sign=&disable=&raw=3`，
 *   `sign` 为 BBCode 原文，`disable` 是版主「禁止修改签名 N 天」，本客户端不传。
 *
 * **只能改自己的签名**：服务端按会话账号校验 uid，改他人一律报权限错误。
 * 官方 `__output=3` 返回 HTML 包裹的 `window.script_muti_get_var_store`，http 层已解包。
 */

/** 查自己的签名（`data[0]`，空串 = 未设置）
 *
 * 实测（2026-12-10）：带 `opt=1` 才能稳定读到 627 字符长签名；不带 `opt` 可能返回空串，
 * 容易误判成「签名被清空」。这里先带 `opt=1`，为空时再退回不带 `opt` 的形态复核一次。
 */
export async function fetchSignature(uid: string | number): Promise<string> {
  const read = async (extra: Record<string, unknown>) => {
    const data = await nukeRequest<Record<string, unknown>>('set_sign', 'get', {
      uid,
      raw: 3,
      __output: 3,
      ...extra,
    })
    const v = data?.['0'] ?? data
    return typeof v === 'string' ? v : String(v ?? '')
  }
  const withOpt = await read({ opt: 1 })
  if (withOpt) return withOpt
  return read({})
}

/** 设置自己的签名（传空串 = 清除签名）；返回服务端提示文案 */
export async function setSignature(
  uid: string | number,
  sign: string,
  disable?: number,
): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    {
      __lib: 'set_sign',
      __act: 'set',
      uid,
      disable: disable ?? '',
      raw: 3,
      __output: 3,
      __inchst: 'UTF8',
    },
    'POST',
    { sign },
  )
  // 成功形态：data[0] = 提示文案；失败形态由 parseEnvelope 抛 error[0]
  const d = parseEnvelope<Record<string, unknown> | unknown[]>(payload)
  const first = Array.isArray(d) ? d[0] : (d as Record<string, unknown> | null)?.['0']
  return String(first ?? '操作成功')
}

/**
 * uid → 用户名：与 IP 属地**同一个请求**（`nuke.php?uid=<UID>&func=ucp` 的 HTML 形态），
 * 从 `var __UCPUSER` 里取 `username`（同一页面里就有 `ipLoc`，两个需求共用一条链路）。
 *
 * 用于「用户发布的主题 / 回复过的话题」页的面包屑：路由里只有 uid，用户名得回查。
 * 该形态无频率限制（见 `fetchIpLoc` 注释），仍按 uid 做进程内缓存 + 在途复用，
 * 避免同一页面反复请求；取不到（游客匿名化 / 无 `__UCPUSER`）返回 null，由调用方回退显示 UID。
 */
const usernameByUid = new Map<string, string>()
const pendingUsernameByUid = new Map<string, Promise<string | null>>()

export async function fetchUcpUsername(uid: string | number): Promise<string | null> {
  const key = String(uid)
  const cached = usernameByUid.get(key)
  if (cached) return cached
  const inflight = pendingUsernameByUid.get(key)
  if (inflight) return inflight
  const task = (async (): Promise<string | null> => {
    try {
      const html = await htmlRequest('nuke.php', { uid: key, func: 'ucp' })
      const json = extractUcpUserJson(html)
      if (!json) return null
      const o = JSON.parse(json) as Record<string, unknown>
      const name = o.username ? String(o.username) : ''
      // 未登录时服务端把用户名匿名为 `UID<uid>` / `UID:<uid>`，这类占位串不算取到
      if (!name || name === `UID${key}` || name.startsWith('UID:')) return null
      usernameByUid.set(key, name)
      return name
    } catch {
      return null
    }
  })()
  pendingUsernameByUid.set(key, task)
  try {
    return await task
  } finally {
    pendingUsernameByUid.delete(key)
  }
}

/**
 * 用户名 → uid 反查（用于只有用户名、没有 uid 的用户链接，如主题行 `lastposter`）。
 *
 * 契约：`ucp get&username=<URL编码用户名>` 可反查用户对象且 uid 正确
 * （`UserApi.md` §3 / `00-conventions.md` 9.25.1，实测 2026-12-09）。
 * ⚠️ 该形态返回的 `username` 被服务端匿名化为 `UID<uid>`，只能取 uid、不能回显用户名，
 * 故这里只解析 uid，不复用 `fetchUserInfo` 的全量解析与勋章请求。
 *
 * `ucp get` 连发过密会 503（冷却约 90 秒；`[实测]` 2026-12-10 600ms 间隔仍会触发，
 * 客户端逐楼查询改为 1s 一次，见 `utils/ipLoc.ts`），故按用户名做进程内缓存，
 * 并对同一用户名的并发点击复用同一个在途请求。
 */
const uidByUsername = new Map<string, string>()
const pendingUidByUsername = new Map<string, Promise<string>>()

export async function resolveUidByUsername(username: string): Promise<string> {
  const name = username.trim()
  if (!name) throw new Error('用户名为空')
  const cached = uidByUsername.get(name)
  if (cached) return cached
  const pending = pendingUidByUsername.get(name)
  if (pending) return pending
  const task = (async () => {
    const data = await nukeRequest<Record<string, unknown>>('ucp', 'get', {
      username: name,
      __output: 8,
    })
    const o = ((data as Record<string, unknown>)?.['0'] ?? data) as Record<string, unknown> | undefined
    const raw = o?.uid
    if (raw === undefined || raw === null || !/^\d+$/.test(String(raw))) {
      throw new Error(`未找到用户「${name}」`)
    }
    const uid = String(raw)
    uidByUsername.set(name, uid)
    return uid
  })()
  pendingUidByUsername.set(name, task)
  try {
    return await task
  } finally {
    pendingUidByUsername.delete(name)
  }
}

/**
 * 正文 `[@xxx]` 提及的跳转目标（2026-12-21 用户要求）：先按用户名反查（纯数字也优先当用户名），
 * 用户名不存在且为纯数字时再按 uid 处理；都失败则抛错（调用方提示「找不到用户」）。
 */
export async function resolveUserByNameOrUid(raw: string): Promise<string> {
  const name = raw.trim()
  if (!name) throw new Error('用户名为空')
  try {
    return await resolveUidByUsername(name)
  } catch (e) {
    if (/^\d+$/.test(name) && /[1-9]/.test(name)) return name
    throw e
  }
}
