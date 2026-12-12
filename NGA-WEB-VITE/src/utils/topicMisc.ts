/**
 * topic_misc 解码器
 *
 * 契约来源：NGA-OFFICIAL-JS common.js:3773-3812（topicMiscVar）+ md5.js:258-291（b642bin/bin2UInt）
 * 编码形态：标准 base64（A-Za-z0-9+/）解码为字节流，每 5 字节一组：
 *   字节 1 = 字段 id（1=_BIT1 位标志，2=_STID 合集 id，3=_SFID 子版面 id）
 *   字节 2-5 = 大端 uint32 值
 * _BIT1 位语义（common.js:7487-7498 标题渲染）：
 *   1=红 2=蓝 4=绿 8=橙 16=银 32=粗体 64=斜体 128=下划线
 *   颜色互斥按 red>blue>green>orange>silver 优先；B/I/U 任一存在即加粗
 */

export interface TopicMisc {
  bit1?: number
  stid?: number
  sfid?: number
}

const B64 = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/'

function b64ToBytes(s: string): Uint8Array {
  const out: number[] = []
  let b = 0
  let l = 0
  for (const ch of s) {
    const c = B64.indexOf(ch)
    if (c < 0) continue
    b = (b << 6) + c
    l += 6
    if (l >= 8) {
      l -= 8
      out.push((b >>> l) & 0xff)
    }
  }
  return new Uint8Array(out)
}

function be32(bytes: Uint8Array, i: number): number {
  return ((bytes[i] << 24) | (bytes[i + 1] << 16) | (bytes[i + 2] << 8) | bytes[i + 3]) >>> 0
}

/** 解码 topic_misc 字符串；形态非法（~/~1 结尾标记）返回空对象 */
export function unpackTopicMisc(x?: string | number | null): TopicMisc {
  const z: TopicMisc = {}
  if (!x) return z
  const s = String(x)
  if (/~1?$/.test(s)) return z
  try {
    const bytes = b64ToBytes(s)
    let i = 0
    while (i + 5 <= bytes.length) {
      const id = bytes[i]
      const v = be32(bytes, i + 1)
      if (id === 1) z.bit1 = v
      else if (id === 2) z.stid = v
      else if (id === 3) z.sfid = v
      i += 5
    }
  } catch {
    return z
  }
  return z
}

/** _BIT1 位常量（官方 _FONT_* 定义） */
export const FONT_RED = 1
export const FONT_BLUE = 2
export const FONT_GREEN = 4
export const FONT_ORANGE = 8
export const FONT_SILVER = 16
export const FONT_B = 32
export const FONT_I = 64
export const FONT_U = 128

export interface TitleStyle {
  color?: 'red' | 'blue' | 'green' | 'orange' | 'silver'
  bold?: boolean
}

/** 依官方渲染规则从 _BIT1 提取标题样式 */
export function titleStyleFromBit1(bit1?: number): TitleStyle {
  if (!bit1) return {}
  const st: TitleStyle = {}
  if (bit1 & FONT_RED) st.color = 'red'
  else if (bit1 & FONT_BLUE) st.color = 'blue'
  else if (bit1 & FONT_GREEN) st.color = 'green'
  else if (bit1 & FONT_ORANGE) st.color = 'orange'
  else if (bit1 & FONT_SILVER) st.color = 'silver'
  if (bit1 & (FONT_B | FONT_I | FONT_U)) st.bold = true
  return st
}

/* ==================== type 字段状态位 ====================
 * 来源：Kotlin enums/status/ReplyStatus.kt（"主题和回复的状态"，type 字段 position 位）
 * 仅展示用户关注的状态子集：
 *   1=隐藏 5=被举报 6=不再提示 7=编辑(时间不受限) 9/14=审核中
 *   10=锁定 15=合集入口 21=版面镜像
 */
export interface TypeBadge {
  key: string
  label: string
  kind: 'warn' | 'info' | 'mute'
}

const TYPE_BADGES: { pos: number; key: string; label: string; kind: TypeBadge['kind'] }[] = [
  { pos: 10, key: 'locked', label: '锁定', kind: 'warn' },
  { pos: 1, key: 'hidden', label: '隐藏', kind: 'warn' },
  { pos: 9, key: 'verifying', label: '审核', kind: 'warn' },
  { pos: 14, key: 'verifying2', label: '审核', kind: 'warn' },
  { pos: 7, key: 'freeedit', label: '编辑', kind: 'info' },
  { pos: 6, key: 'nohint', label: '不提示', kind: 'mute' },
  { pos: 5, key: 'reported', label: '举报', kind: 'warn' },
  { pos: 15, key: 'isset', label: '合集入口', kind: 'info' },
  { pos: 21, key: 'isforum', label: '版面入口', kind: 'info' },
]

/** 从 type 字段解析状态徽章（去重，保序） */
export function typeBadges(type?: number | string | null): TypeBadge[] {
  const t = Number(type)
  if (!Number.isFinite(t) || t <= 0) return []
  const out: TypeBadge[] = []
  for (const b of TYPE_BADGES) {
    if (t & (1 << b.pos) && !out.some((x) => x.label === b.label)) {
      out.push({ key: b.key, label: b.label, kind: b.kind })
    }
  }
  return out
}

/** 主题行是否为版面/合集入口行（非普通主题，type 位 15/21） */
export function isEntryRow(type?: number | string | null): boolean {
  const t = Number(type)
  if (!Number.isFinite(t) || t <= 0) return false
  return !!(t & (1 << 15)) || !!(t & (1 << 21))
}

/**
 * 是否为合集入口行（type 位 15）。
 *
 * 合集入口是「合集」在父版面里的占位主题：服务端常只返回 type 位 15，
 * 不带 `topic_misc_var['2']` / `topic_misc` 的 stid；此时 **行自身的 tid 就是合集 id**
 * （实测 2026-12-12 `/forum/-547859`：tid=39637406 → `/set/39637406`，
 * 与合集页 `__F.set_topic_tid` 一致）。
 */
export function isSetEntryRow(type?: number | string | null): boolean {
  const t = Number(type)
  if (!Number.isFinite(t) || t <= 0) return false
  return !!(t & (1 << 15))
}
