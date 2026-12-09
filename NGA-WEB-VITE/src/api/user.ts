/**
 * UserApi — 用户信息（UserApi.md userinfo 实测 2026-12-08）
 *
 * nuke.php?__lib=ucp&__act=get&__output=8&uid=<UID>（需显式 uid，响应 GBK 声明由 http 层解码）
 * data["0"] 字段实测：uid/username/group(id)/title/honor/newpm/verified/regdate/medal/
 *   avatar(| 分隔多头像)/sign/ipLoc/buffs{9:描述,4:start,5:end}/items/follow_num/follow_by_num/
 *   posts/money/fame/rvrc(威望×10)/reputation{名称,数值,描述}/more_info{8:总赞,9:年度礼物}
 */
import { nukeRequest } from './http'

export interface UserBuff {
  id: number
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
  medal?: number
  /** 头像（| 分隔多张） */
  avatars: string[]
  sign?: string
  newpm: number
  ipLoc?: string
  buffs: UserBuff[]
  items: number
  followNum: number
  followByNum: number
  posts: number
  money: number
  /** 威望（rvrc，×10 存储） */
  rvrc: number
  reputations: UserReputation[]
  /** 总赞数 */
  totalAgree?: number
  /** 本年度获赠礼物数 */
  totalGifts?: number
}

interface RawBuff {
  '0'?: number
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
    medal: o.medal ? Number(o.medal) : undefined,
    avatars,
    sign: o.sign ? String(o.sign) : undefined,
    newpm: Number(o.newpm ?? 0),
    ipLoc: o.ipLoc ? String(o.ipLoc) : undefined,
    buffs,
    items: Number(o.items ?? 0),
    followNum: Number(o.follow_num ?? 0),
    followByNum: Number(o.follow_by_num ?? 0),
    posts: Number(o.posts ?? 0),
    money: Number(o.money ?? 0),
    rvrc: Number(o.rvrc ?? 0),
    reputations,
    totalAgree,
    totalGifts,
  }
}
