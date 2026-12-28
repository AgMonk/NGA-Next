/**
 * BUFF 头像（变羊 / 变 POI 等「换脸」道具）解析
 *
 * 契约来源：官方 `commonui.selectUserPortrait`（`common.js:3842-3874`）与
 * `commonui.userInfo.setAll` 的 buff 归一（`common.js:4331-4379`）：
 *
 * 1. **buff 数据两种形态**（同一套字段，只是紧凑数组的下标含义不同）：
 *    - `read.php` 的 `__U[uid].buffs`：**按 bid 分组** —— `{"131":{"0":{…}},"129":{…}}`；
 *    - `ucp get` 的 `buffs`：**扁平记录表** —— `{"0":{…},"1":{…}}`。
 *    每条记录的两种紧凑形态（官方 `transbuff`，`common.js:4290-4313`）：
 *    - form B（存在下标 `6`）：`0=id, 1=bid, 2=from, 3=to, 4=start, 5=end, 6=v0, 7=v1, 8=name, 9=extra`
 *    - form A（无下标 `6`）：`0=from, 1=end, 2=bid, 3=v0, 4=v1, 5=id`
 * 2. **同 bid 多条只留一条**（多个头像 buff 并存的关键，00-conventions **9.10** 实测）：
 *    先丢弃 `end < now` 的过期记录，剩余记录里取 `id` **最大**者
 *    （官方 `common.js:4346` `if(!o.new || q.id>o.new.id) o.new = …`）。
 *    注意 **id 大小与施加顺序无关**：9.10 的 bot 样本中「变羊(id 769493) 后施加、
 *    变POI(id 1719416) 先施加」，页面显示的是 **变POI**——按服务端分配的记录 id 取最大，
 *    而不是「后用的覆盖先用的」。
 * 3. **bid=131（换脸）**：`v0` 是官方 `__AVATAR_LIST` 的键（`common.js:3905-3953`），
 *    命中则头像替换为 `__IMGPATH/face/<file>`，未收录的 `v0` 不替换；
 *    `__IMGPATH` = `http://img4.ngacn.cc/ngabbs`（`bbscode.js:2`），实测图床等价域
 *    `img4.nga.cn`（`/static/res/ngabbs/face/a_sheep_c.png` 200）。
 * 4. **bid=111**：头像整体隐藏（官方 `y=''`），优先级高于 131。
 * 5. **bid=120（头像特效）**：官方是 canvas/CSS 动效（火焰、雨、老电视…），本客户端
 *    不还原动效，只按 131 换图 + 111 隐藏处理；`v1 & 1` 的「仅 VIP 可见」分支同样忽略
 *    （官方遇此分支在非 VIP 场景直接原样返回，与本实现一致）。
 *
 * v0=42 的 `a_awak1.webp` 在官方带 `func:avatarAwaken` 觉醒动画，本实现按静态图处理。
 */
import { avatarUrlsOf, toProxyUrl } from './imageUrl'

/** 归一后的单条 buff */
export interface UserBuff {
  /** 记录 id（越大越新） */
  id: number
  /** buff 类型（131 换脸 / 111 隐藏头像 / 129 VIP 链接 / 120 头像特效 …） */
  bid: number
  /** 主参数（131 为 `__AVATAR_LIST` 键） */
  v0: number
  /** 次参数 */
  v1: number
  from?: number
  to?: number
  start?: number
  end?: number
  name?: string
  extra?: string
}

/** bid → 该 bid 下生效的那一条 */
export type BuffMap = Record<number, UserBuff>

/** 数字字段取值（容忍字符串） */
function toNum(v: unknown): number | undefined {
  if (v === undefined || v === null || v === '') return undefined
  const n = Number(v)
  return Number.isFinite(n) ? n : undefined
}

/** 单条紧凑记录 → `UserBuff`（两种形态自动判别） */
function parseBuffRecord(rec: Record<string, unknown>): UserBuff | undefined {
  const isFormB = rec['6'] !== undefined
  if (isFormB) {
    const bid = toNum(rec['1'])
    if (bid === undefined) return undefined
    return {
      id: toNum(rec['0']) ?? 0,
      bid,
      v0: toNum(rec['6']) ?? 0,
      v1: toNum(rec['7']) ?? 0,
      from: toNum(rec['2']),
      to: toNum(rec['3']),
      start: toNum(rec['4']),
      end: toNum(rec['5']),
      name: rec['8'] ? String(rec['8']) : undefined,
      extra: rec['9'] ? String(rec['9']) : undefined,
    }
  }
  const bid = toNum(rec['2'])
  if (bid === undefined) return undefined
  return {
    id: toNum(rec['5']) ?? 0,
    bid,
    v0: toNum(rec['3']) ?? 0,
    v1: toNum(rec['4']) ?? 0,
    from: toNum(rec['0']),
    end: toNum(rec['1']),
  }
}

/**
 * buff 原始数据 → `bid → 生效记录`。
 *
 * 同时接受 `__U` 的分组形态与 `ucp get` 的扁平行表；过期（`end < nowSec`）的记录丢弃，
 * 同 bid 取 `id` 最大者（与官方 `setAll` 的 `o.new` 规则一致）。
 */
export function normalizeBuffs(raw: unknown, nowSec = Math.floor(Date.now() / 1000)): BuffMap {
  const out: BuffMap = {}
  if (!raw || typeof raw !== 'object') return out

  const put = (rec: Record<string, unknown>) => {
    const buff = parseBuffRecord(rec)
    if (!buff) return
    if (buff.end !== undefined && buff.end < nowSec) return
    const prev = out[buff.bid]
    if (!prev || buff.id > prev.id) out[buff.bid] = buff
  }

  for (const value of Object.values(raw as Record<string, unknown>)) {
    if (!value || typeof value !== 'object') continue
    const v = value as Record<string, unknown>
    // 分组形态：组内还是「下标 → 记录」的对象；扁平形态本身就是一条记录
    if (v['0'] !== null && typeof v['0'] === 'object') {
      for (const [key, gv] of Object.entries(v)) {
        if (key === 'length' || !gv || typeof gv !== 'object') continue
        put(gv as Record<string, unknown>)
      }
    } else {
      put(v)
    }
  }
  return out
}

/**
 * bid=131 的 `v0` → 官方 `__AVATAR_LIST` 的面部头像文件名（`common.js:3905-3953`）。
 * 未收录的 `v0` 表示「换脸道具没有对应图」，此时不替换头像。
 */
export const FACE_AVATARS: Record<number, string> = {
  1: 'a_sheep.png',
  4: 'a_sheep_b.png',
  7: 'a_sheep_c.png',
  11: 'a_sheep_d.png',
  12: 'bronya1.png',
  15: 'a_sheep_e.png',
  17: 'a_doc.png',
  19: 'croco.png',
  20: 'a_paimon.png',
  21: 'a_uncle.png',
  22: 'a_bro.png',
  23: 'a_uu.png',
  24: 'a_vo.png',
  25: 'a_2226.png',
  26: 'a_mlz.png',
  27: 'a_rosa.png',
  28: 'a_qv.png',
  29: 'a_millet.png',
  30: 'a_lzy.png',
  31: 'a_sherry.png',
  32: 'a_kaka.png',
  33: 'a_pen1.png',
  34: 'a_pen2.png',
  35: 'a_w.png',
  36: 'a_luu.png',
  37: 'a_seer.png',
  38: 'a_pepe.png',
  39: 'a_lap.png',
  40: 'a_aobot.png',
  41: 'a_tsunami.png',
  42: 'a_awak1.webp',
  43: 'a_yuu.png',
  44: 'a_neng.png',
  45: 'a_hosgm.png',
  46: 'a_silv.png',
  47: 'a_perlica.webp',
  48: 'a_pens.webp',
  49: 'a_king.webp',
  50: 'a_wang.webp',
  51: 'a_zhuang.webp',
  52: 'a_kalsit.webp',
  53: 'a_hiu.webp',
  54: 'a_arcane.webp',
  55: 'a_liino.webp',
  56: 'a_ang.webp',
  57: 'a_si.webp',
  58: 'a_talu.webp',
}

/** 面部头像图床根（官方 `__IMGPATH` 的等价域，`/static/res/` 代理同源） */
const FACE_BASE = 'https://img4.nga.cn/ngabbs/face/'

/**
 * 换脸道具的「小尾巴」文案（官方 `__AVATAR_LIST[*].append`，仅 4 项带 append）。
 *
 * 官方在正文末尾追加 `[color=silver]……<append>~[/color]`（`read.js:668-675`，
 * 由 `commonui.getAvatarMagicInfo` 取 `append`），渲染出来是银灰色「……咩~」「……poi~」。
 */
export const FACE_APPENDS: Record<number, string> = {
  /** 变羊术（3_1） */
  1: '咩',
  4: '咕',
  /** 变POI（3_7） */
  7: 'poi',
  12: '待机中',
}

/** 头像展示结果 */
export interface Portrait {
  /** 展示地址（站内代理形态）；空串表示「该用户此刻不显示头像」 */
  url: string
  /** 是否被 131 换成了道具脸部图 */
  faceBuffed: boolean
  /** 是否被 111 隐藏 */
  hidden: boolean
  /**
   * 正文末尾的小尾巴文案（131 命中的换脸道具带的 `append`，如「咩」「poi」）。
   * 官方与头像无关地追加（即使 111 隐藏头像，尾巴照样出现），故此处也不受 `hidden` 影响。
   */
  append?: string
}

/**
 * 原始头像 + buff → 实际展示头像。
 *
 * 与官方 `selectUserPortrait` 同序：先取原头像 → 131 换脸 → 111 隐藏（隐藏优先）。
 */
export function resolvePortrait(
  rawAvatar: string | undefined | null,
  buffs?: BuffMap,
): Portrait {
  const original = toProxyUrl(avatarUrlsOf(rawAvatar)[0]) ?? ''
  const faceBuff = buffs?.[131]
  const faceFile = faceBuff ? FACE_AVATARS[faceBuff.v0] : undefined
  const face = faceFile ? toProxyUrl(`${FACE_BASE}${faceFile}`) ?? '' : ''
  const append = buffs?.[131] ? FACE_APPENDS[buffs[131].v0] : undefined
  const hidden = Boolean(buffs?.[111])
  if (hidden) return { url: '', faceBuffed: false, hidden: true, append }
  return { url: face || original, faceBuffed: Boolean(face), hidden: false, append }
}
