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
import {
  htmlRequest,
  NgaApiError,
  parseEnvelope,
  phpRequest,
  rawRequest,
  readPageHtml,
  quoteBareKeys,
} from './http'
import { decodeNgaText, decodeUnicodeEscapes, stripUnsafeHtml } from '@/utils/html'
import { toProxyUrl } from '@/utils/imageUrl'
import { normalizeBuffs, resolvePortrait, type BuffMap } from '@/utils/buffAvatar'
import { accountStatusOf, type AccountStatus } from '@/utils/accountStatus'
import {
  titleStyleFromBit1,
  typeBadges,
  replyTypeBadges,
  unpackTopicMisc,
  type TitleStyle,
  type TypeBadge,
} from '@/utils/topicMisc'
import { anonymousNameOf } from '@/utils/anonymous'
import {
  parseReputationKindNames,
  parseReputationString,
  rememberReputationKindNames,
  type ReputationEntry,
  type ReputationKindNames,
} from '@/utils/reputation'
import { ItemType, itemIconUrl } from './item'
/* ==================== 类型 ==================== */

export interface AttachItem {
  /** 代理后的资源地址（/static/attach/...） */
  url: string
  /** 原始文件名（url_utf8_org_name 优先） */
  name?: string
  /** 落盘文件名（`name` 字段，如 `-laxlQ71-dpqgK3ToS6o-4g.jpg`）：删除附件要用它 */
  fileName?: string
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
  /** 原始 `__U[uid].reputation` 串（`种类id_值` 逗号列表；点击声望弹窗展示明细用） */
  reputationRaw: string
  /** 解析后的各声望种类（保持原顺序；`***` 保留为占位） */
  reputation: ReputationEntry[]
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
  /** 楼层号（0=主楼；`authorid` / `opt=512` 筛选视图仍为全帖绝对槽位，见 §9.47） */
  lou: number
  authorid: number
  subject?: string
  /** BBCode 原文（JSON 模式与 HTML 降级模式统一走 BBCode 解析渲染） */
  content?: string
  postdate?: string
  postTimestamp?: number
  /** 最后编辑时间（alterinfo E 段） */
  lastEditTime?: number
  /** 操作记录（alterinfo 的 L/U/A 段：处罚 / 取消处罚 / 评分；不含编辑时间） */
  alterLogs?: AlterLog[]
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
  /**
   * 本楼自身被处罚的程度（取 `alterinfo` 的执行处罚类记录）：
   * - `2` 处罚：`L` 段（禁言 / 扣除声望威望金钱）
   * - `1` 扣分：`A` 段数值为负（扣声望 / 扣威望）
   * - `0` 无
   * 与 `punished`（主题级「有用户在此帖内被处罚」）是两回事，渲染上要更醒目。
   */
  penaltyLevel: 0 | 1 | 2
  /** 楼中楼评论/贴条（comment，数字键对象或数组归一；子项不再嵌套） */
  comments?: ReplyItem[]
  /** 热评（hotreply，结构同 comment） */
  hotReplies?: ReplyItem[]
  /** 评论目标贴条 id（comment_to_id） */
  commentToId?: number
  /** 本楼收到的帖子礼物（JSON `14` / HTML `atItem`，解析见 `parseGifts`） */
  gifts?: GiftItem[]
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
  /**
   * `__REPUTATIONS[种类首键]` 的 `uid → 声望值` 表。
   * 对齐官方 `read.js#level` / `#r` 的取值口径：只看 `__U.__REPUTATIONS` 的首个枚举键，
   * 不从 `__U[uid].reputation` 串取值；HTML 形态下该表的值可能是字符串（如 `"1749"`），
   * 解析时统一转 number。
   */
  reputationValues: Record<number, number>
  /** 自定义声望等级（按 rank 降序；声望值取 `value >= rank` 的第一个为等级名） */
  customLevels: CustomLevel[]
  /** 主题投票 / 投注 / 评分（`__T.post_misc_var.vote`，解析见 `parseVote`） */
  vote?: VoteData
  items: ReplyItem[]
}

/* ==================== 礼物 / 投票 类型 ==================== */

/** 本楼收到的帖子道具（礼物） */
export interface GiftItem {
  /** 道具 sub_type（图标 `5_<id>.png`） */
  id: number
  count: number
  /** 道具名（官方 `atItems._INFO` 表） */
  name: string
  /** 图标地址（站内代理 `/static/res/...`） */
  url: string
}

/** 投票类型（官方 `read.js` `TYPE_*` / Kotlin `VoteType`） */
export type VoteKind = 'vote' | 'bet' | 'score' | 'score-reply'

/** 投票 / 投注选项 */
export interface VoteOption {
  /** 选项 id（`voteid` 入参） */
  id: number
  label: string
  /** 分组序号（选项文本为 `===` 时切组，仅新主题） */
  group: number
  /** 被选次数（票数） */
  count: number
  /** 投注额（铜币）；评分类为该项总分 */
  money: number
  /** 组内票数占比 0~1 */
  countPer: number
  /** 组内投注额占比 0~1 */
  moneyPer: number
  /** 已结算时该选项是否胜出 */
  winner: boolean
}

/** 主题投票 / 投注 / 评分数据（`vote` 字段解析结果） */
export interface VoteData {
  kind: VoteKind
  /** 原始 type：0 投票 / 1 投注 / 2 主题评分 / 3 回复评分 */
  type: number
  /** 最多可选 / 可投注项数 */
  maxSelect: number
  /** 结束时间（unix 秒；缺省=不限） */
  end?: number
  /** 是否已过结束时间 */
  ended: boolean
  /** 投注上下限（铜币） */
  min?: number
  max?: number
  /** 结果展示方式位：1=投票后可见 2=结束后可见 */
  opt: number
  /** 声望门槛原文（`priv`，形如 `r-21000_10`） */
  priv?: string
  /** 总参与人数（`_选项` 统计段的第 3 列） */
  totalPeople: number
  /** 总票数 */
  totalCount: number
  /** 总投注额（铜币） */
  totalMoney: number
  /** 已结算的胜出选项 id（`done`，可为多项） */
  winners: number[]
  /** 是否已结算 */
  done: boolean
  options: VoteOption[]
}

/* ==================== 匿名用户名 ==================== */

// 匿名名换算移入 utils/anonymous.ts（列表 thread.php 与详情 __U 共用一份实现），
// 语义不变，详见该文件注释。
export { anonymousNameOf } from '@/utils/anonymous'

/* ==================== alterinfo / 附件 ==================== */

/**
 * 操作记录（`alterinfo` 的 L/U/A 段）
 *
 * 段格式 `[<类型><数据，空格分隔>]`，段间用制表符分隔：
 * - `L` 处罚：`[L<禁言天数> <版面fid> <金钱G> <扣除声望> <扣除威望×10> <理由>]`
 *   实测样例 `[L6 0 0 300 20 不合适的内容]` → 禁言 6 天、扣 300 声望、扣 2 威望；
 * - `U` 取消处罚：`[U<声望> <威望×10> <金钱> <备注>]`；
 * - `A` 评分：`[A<声望±> <威望> <金钱G> <操作人uid> <理由>]`
 *   实测样例 `[A-300 0 0 45684785 要点脸吧]` → 扣 300 声望；
 * - `E` 最后编辑：`[E<时间戳> <uid> <用户名>]`——**不进操作记录**，仍按发布时间的
 *   「编辑于 …」单独展示（本轮需求）。
 *
 * 字段语义取 Kotlin `RewardLog/PunishmentLog/CanceledLog`（NGA-WEB-API 文档的语义事实源），
 * 官方 `commonui.loadAlterInfo`（`read.js:1370-1452`）的 A 段渲染已与服务端字段错位，
 * 不照搬。未识别的类型保留原文，避免静默丢信息。
 */
export interface AlterLog {
  type: 'punishment' | 'canceled' | 'reward' | 'other'
  /** 禁言天数（L） */
  days?: number
  /** 处罚版面 fid（L，0 表示不限版面） */
  forumId?: number
  /** 声望变化（L 为扣除量取负，A 为实际增减） */
  reputation?: number
  /** 威望变化（真实值，已由 ×10 换算；L 为扣除量取负） */
  prestige?: number
  /** 金钱变化（铜币；服务端以「G」为单位，×10000 换算） */
  money?: number
  /** 理由（L/A） */
  reason?: string
  /** 备注（U） */
  remark?: string
  /**
   * 该条处罚/扣分记录**是否已被撤销**（由后面的 `U` 段配对得出，见 `applyCancellations`）。
   * 撤销后不再参与楼层高亮；记录本身仍保留展示（`U` 段也照常列出）。
   */
  canceled?: boolean
  /** 未识别类型的原文（`[X…]` 整段） */
  raw?: string
}

export interface AlterInfo {
  /** 最后编辑（E 段） */
  lastEdit?: { timestamp: number; uid?: number; username?: string }
  /** 处罚 / 取消处罚 / 评分等操作记录（保持原始顺序） */
  logs: AlterLog[]
}

function toInt(v: string | undefined): number | undefined {
  if (v === undefined || v === '') return undefined
  const n = Number(v)
  return Number.isFinite(n) ? n : undefined
}

/**
 * `alterinfo` → 最后编辑 + 操作记录。
 *
 * 逐段解析成 `[类型, 数据…]`：类型是方括号内首字符（官方 `\[([A-Z])?…` 同构）。
 * 数字缺失或非法时该字段为 undefined，渲染层跳过对应片段。
 */
export function parseAlterInfo(alterinfo?: string | null): AlterInfo {
  const out: AlterInfo = { logs: [] }
  if (!alterinfo) return out
  for (const seg of alterinfo.split(/[\t\n]/)) {
    const text = seg.trim().replace(/^[\t\n ]+/, '')
    if (!text) continue
    const m = /^\[(.+)\]$/.exec(text)
    if (!m) {
      // 官方还会出现不带方括号的 `edit …` 段（旧编辑记录），不计入操作记录
      continue
    }
    const body = m[1]
    const type = body.slice(0, 1)
    const data = body.slice(1).split(' ')
    if (type === 'E') {
      const timestamp = toInt(data[0])
      if (timestamp) {
        out.lastEdit = {
          timestamp,
          uid: toInt(data[1]) || undefined,
          username: data[2] || undefined,
        }
      }
      continue
    }
    if (type === 'L') {
      const days = toInt(data[0]) ?? 0
      const forumId = toInt(data[1]) ?? 0
      const moneyG = toInt(data[2]) ?? 0
      const reputation = toInt(data[3]) ?? 0
      const prestigeRaw = toInt(data[4]) ?? 0
      out.logs.push({
        type: 'punishment',
        days,
        forumId: forumId > 0 ? forumId : undefined,
        money: moneyG ? -moneyG * 10000 : undefined,
        reputation: reputation ? -reputation : undefined,
        prestige: prestigeRaw ? -prestigeRaw / 10 : undefined,
        // 理由可能含空格（官方用 `( .+?)?` 兜住整段），故取剩余部分重新拼接
        reason: data.slice(5).join(' ').trim() || undefined,
      })
      continue
    }
    if (type === 'A') {
      const reputation = toInt(data[0]) ?? 0
      const prestige = toInt(data[1]) ?? 0
      const moneyG = toInt(data[2]) ?? 0
      out.logs.push({
        type: 'reward',
        reputation: reputation || undefined,
        prestige: prestige || undefined,
        money: moneyG ? moneyG * 10000 : undefined,
        // data[3] 为操作人 uid（参考资料均未展示，且 __U 里通常取不到该用户，忽略）
        reason: data.slice(4).join(' ').trim() || undefined,
      })
      continue
    }
    if (type === 'U') {
      out.logs.push({
        type: 'canceled',
        // 取消处罚的数值段语义在 Kotlin/ts-nga-local 中口径不一，只展示备注
        remark: data.slice(3).join(' ').trim() || undefined,
      })
      continue
    }
    out.logs.push({ type: 'other', raw: text })
  }
  applyCancellations(out.logs)
  return out
}

/**
 * 把 `U` 段（取消处罚）与实际被撤销的处罚/扣分记录配对。
 *
 * `U` 段**不携带被撤销记录的标识**（实测 `[U0 0 0 UB105]`：声望/威望/金钱都是 0，第 4 项是
 * 撤销事由代号），因此只能按**出现顺序**配对：`U` 撤销它之前**最近一条尚未撤销**的
 * 处罚或扣分记录（LIFO）。一次 `U` 只抵消一条，多条处罚对应多条 `U` 时各撤各的。
 *
 * 判定顺序即 alterinfo 的书写顺序（服务端按发生时间追加），不排序、不跨段合并。
 */
function applyCancellations(logs: AlterLog[]): void {
  /** 仍生效、可被撤销的记录下标（处罚或负向扣分） */
  const pending: number[] = []
  for (let i = 0; i < logs.length; i++) {
    const log = logs[i]
    if (log.type === 'punishment' || (log.type === 'reward' && ((log.reputation ?? 0) < 0 || (log.prestige ?? 0) < 0))) {
      pending.push(i)
      continue
    }
    if (log.type !== 'canceled') continue
    const idx = pending.pop()
    if (idx !== undefined) logs[idx].canceled = true
  }
}

/** alterinfo 的 E 段 → 最后编辑时间（`[E1785690788 0 0]\t`） */
export function lastEditTimeOf(alterinfo?: string | null): number | undefined {
  return parseAlterInfo(alterinfo).lastEdit?.timestamp
}

/**
 * 操作记录 → 本楼被处罚的程度（只看**仍生效**的记录）。
 *
 * - `L` 段（处罚：禁言 / 扣除声望威望金钱）→ **2**
 * - `A` 段数值为负（扣分：扣声望 / 扣威望）→ **1**
 * - 其余（加分、取消处罚、未识别）→ 0
 *
 * 处罚与扣分等级都取「最高一次」，不累计。已被 `U` 段撤销的记录（`canceled`）不参与判定，
 * 因此「处罚后撤销」的楼层不再高亮；多次处罚 + 多次撤销时按 `applyCancellations` 的
 * 逐条配对结果算净效果。
 */
export function penaltyLevelOf(logs?: AlterLog[]): 0 | 1 | 2 {
  let level: 0 | 1 | 2 = 0
  for (const log of logs ?? []) {
    // 已撤销（U 段配对）的处罚/扣分不算数：撤销后楼层不再高亮
    if (log.canceled) continue
    if (log.type === 'punishment') level = 2
    else if (level < 1 && ((log.reputation ?? 0) < 0 || (log.prestige ?? 0) < 0)) level = 1
  }
  return level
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
      // 落盘文件名：`[实测]` del_attach 的 `aid` 传它才认（传上传串里的 `aid` 会回「无指定附件」）
      fileName: typeof a.name === 'string' ? a.name : undefined,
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
  reputationValues: Record<number, number>
}

/**
 * `__REPUTATIONS`：外层首个枚举键（JS `for...in` / `Object.keys` 顺序）= 官方采用的声望种类，
 * 其对象里 `"0"` 是种类名，其余数字键 = `uid → 声望值`。官方 `read.js#level` 的 `fid` 判断被注释，
 * 永远取首个枚举键，不按当前版面 fid 选；客户端按同一口径对齐。
 * 键顺序两种形态不同（JSON 是 `"0"` 在前，HTML 是各 uid 在前、`"0"` 在尾），只认键名不认位置。
 */
function parseReputationKind(data: unknown): {
  kind?: number
  name?: string
  values: Record<number, number>
  names: ReputationKindNames
} {
  const empty: Record<number, number> = {}
  const names = parseReputationKindNames(data)
  if (!data || typeof data !== 'object') return { values: empty, names }
  const first = Object.keys(data as Record<string, unknown>)[0]
  if (first === undefined) return { values: empty, names }
  const kind = Number(first)
  const entry = (data as Record<string, unknown>)[first]
  if (Array.isArray(entry) || !entry || typeof entry !== 'object') {
    return { kind: Number.isFinite(kind) ? kind : undefined, values: empty, names }
  }
  const rec = entry as Record<string, unknown>
  const name = rec['0']
  const values: Record<number, number> = {}
  for (const [k, v] of Object.entries(rec)) {
    const uid = Number(k)
    // 跳过 `"0"`（种类名）与非数字键；HTML 形态的值可能是字符串（"1749"），统一转 number
    if (!Number.isFinite(uid) || uid <= 0) continue
    const n = Number(v)
    if (Number.isFinite(n)) values[uid] = n
  }
  return {
    kind: Number.isFinite(kind) ? kind : undefined,
    name: typeof name === 'string' ? name : undefined,
    values,
    names,
  }
}

function normalizeUserContext(__U: unknown): UserContext {
  const ctx: UserContext = { users: {}, anonymous: {}, groups: {}, medals: {}, reputationValues: {} }
  if (!__U || typeof __U !== 'object') return ctx
  const repKind = parseReputationKind((__U as Record<string, unknown>)['__REPUTATIONS'])
  // 每次解析主题详情（JSON 与 HTML 降级同路径）都把 __REPUTATIONS 全部外层键写入种类名缓存
  rememberReputationKindNames(repKind.names)
  ctx.reputationKind = repKind.kind
  ctx.reputationName = repKind.name
  ctx.reputationValues = repKind.values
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
    const reputationRaw = typeof u.reputation === 'string' ? u.reputation : ''
    const rep = parseReputationString(reputationRaw)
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
      reputationRaw,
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
  const alter = parseAlterInfo(typeof r.alterinfo === 'string' ? r.alterinfo : undefined)
  const item: ReplyItem = {
    pid: Number(r.pid) || 0,
    tid: Number(r.tid) || tid,
    lou,
    authorid,
    subject: typeof r.subject === 'string' && r.subject ? decodeNgaText(r.subject) : undefined,
    content: typeof r.content === 'string' ? decodeNgaText(r.content) : undefined,
    postdate: typeof r.postdate === 'string' ? r.postdate : undefined,
    postTimestamp: ts,
    lastEditTime: alter.lastEdit?.timestamp,
    alterLogs: alter.logs.length ? alter.logs : undefined,
    score: Number(r.score) || 0,
    score2: Number(r.score_2) || 0,
    recommend: Number(r.recommend) || 0,
    fromClient: typeof r.from_client === 'string' && r.from_client ? r.from_client : undefined,
    replyTo: r.reply_to !== undefined && r.reply_to !== null && Number(r.reply_to) > 0 ? Number(r.reply_to) : undefined,
    type: Number(r.type) || undefined,
    statusBadges: replyTypeBadges(Number(r.type) || 0),
    attachments: normalizeAttachs(r.attachs),
    punished: punishedIds.includes(authorid),
    penaltyLevel: penaltyLevelOf(alter.logs),
    // 帖子礼物：`14` 在回复对象根部；主楼也可能只在 `post_misc_var["14"]` 上（Kotlin 两处都映射）
    gifts: parseGifts(r['14'] ?? (r.post_misc_var as Record<string, unknown> | undefined)?.['14']),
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
  // `post_misc_var["16"]` 两种形态都实测到：单个 uid（数字，本主题只有一人被处罚）
  // 与逗号分隔字符串（多人）；只判 string 会漏掉单人主题
  const punishedIds =
    typeof punishedRaw === 'number'
      ? punishedRaw > 0
        ? [punishedRaw]
        : []
      : typeof punishedRaw === 'string' && punishedRaw
        ? punishedRaw.split(',').map(Number).filter((n) => Number.isFinite(n) && n > 0)
        : []
  const ctx = normalizeUserContext(data.__U)
  const rows = Number(data.__ROWS) || Number(__T.replies) || 0
  const rowsPage = Number(data.__R__ROWS_PAGE) || 20
  const page = Number(data.__PAGE) || 1
  const author = ctx.users[Number(__T.authorid) || -1]
  // 投票/投注：主楼 `post_misc_var.vote` 优先（Kotlin `PostMiscVar`），
  // 兜底取 `__R` 里 lou=0 那条的 `vote` 字段（同一份数据，page 级都会下发）
  const miscVar = (__T.post_misc_var ?? {}) as Record<string, unknown>
  const items = normalizeItems(data.__R, tid, punishedIds)
  const mainVoteRaw =
    typeof miscVar.vote === 'string' && miscVar.vote
      ? miscVar.vote
      : numKeysToList(data.__R)
          .filter((r) => Number(r.lou) === 0)
          .map((r) => r.vote)
          .find((v): v is string => typeof v === 'string' && v.includes('~'))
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
    reputationValues: ctx.reputationValues,
    vote: parseVote(mainVoteRaw, tid),
    items,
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
 *
 * 与 `fetchTopic` 一样带**截断降级**：`read.php` 偶发返回固定字节截断（`00-conventions.md` 9.5，
 * 与 `__output` 无关），JSON 解析失败时改走 HTML 形态（`read.php?pid=<PID>`）自行解析，
 * 页面里按 pid 挑出对应楼层。业务错误（官方文案）不降级，原样抛出。
 */
export async function fetchReplyByPid(pid: number): Promise<SingleReplyResult> {
  try {
    const data = await phpRequest<Record<string, unknown>>('read.php', { pid })
    return pickSingleReply(normalizeTopicRead(data, 'json'), pid)
  } catch (e) {
    const retriable = e instanceof NgaApiError && /^(非 JSON|HTTP |空响应)/.test(e.message)
    if (!retriable) throw e
    return fetchReplyFromHtml(pid)
  }
}

/** 从已解析的主题结果里取出目标 pid 的那一条（JSON / HTML 共用） */
function pickSingleReply(
  detail: TopicDetail,
  pid: number,
  missingMsg = '该回复不存在或已被删除',
): SingleReplyResult {
  const reply =
    detail.items.find((i) => i.pid === pid) ?? (detail.items.length === 1 ? detail.items[0] : undefined)
  if (!reply) throw new NgaApiError(missingMsg)
  return {
    tid: detail.tid || reply.tid,
    subject: detail.subject,
    reply,
    users: detail.users,
    groups: detail.groups,
    anonymous: detail.anonymous,
  }
}

/**
 * 单条回复的 HTML 降级形态：`read.php?pid=<PID>`（不带 `__output`）。
 *
 * 服务端此时回 `text/html; charset=GBK` 的整页（该楼所在的一页，实测可能不止一条），
 * 用与主题详情相同的 `parseTopicHtml` 解析后按 pid 取楼层。
 * 降级页也可能同样被截断——解析不到该 pid 时按「响应被截断/内容不可用」报错，
 * 不再谎称「回复不存在」。
 */
export async function fetchReplyFromHtml(pid: number): Promise<SingleReplyResult> {
  const html = await readPageHtml({ pid, __inchst: 'UTF8' })
  return pickSingleReply(parseTopicHtml(html, 0, 1), pid, '解析回复失败：响应可能被截断，请重试')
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
 * 实测（2026-12-11，TopicReadApi.md §17 / 00-conventions.md §9.47）：`pid` 只是入口锚点，
 * 该视图返回**主题内全部匿名楼**（按 `__R__ROWS_PAGE` 分页）；`__ROWS` 是**当前筛选视图**
 * 的总数（`tid=37938704` 全帖 226224 / 只看匿名 163 / 只看作者 669，并非恒为全帖总数），
 * `__R__ROWS` 是本页可见行数；筛选视图的 `lou` 保留全帖绝对楼层号，不重新编号。
 * HTML 降级页无 `__ROWS`（JSON 固定字节截断且重试无效）：多页视图用 `__PAGE[1]`/`[3]`
 * 的总页数与每页行数配合末页行数还原；单页主题（无 `__PAGE`）用 `setDefault[11]+1`
 * （全帖楼层数）。见 `anonymousReveal.ts` 的 `collectView`。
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
  return parseTopicHtml(html, tid, page, authorid, anonymPid)
}

/**
 * 解析 `read.php` 的 HTML 页面为 `TopicDetail`（截断降级共用）。
 *
 * 与 JSON 形态（`normalizeTopicRead`）并列：正文取 `postcontent<lou>`、楼层参数取
 * `commonui.postArg.proc(...)` 相邻脚本。`tid`/`page` 只是兜底值——页面里的
 * `__CURRENT_TID` / `__PAGE` / `postArg.setDefault` 优先。
 *
 * `authorid` / `anonymPid` 是请求所用的筛选条件（HTML 里的 `setDefault[3]` 是主题作者 `__T.authorid`，
 * 不能当筛选标记）：筛选视图的 `rows` 是**筛选后**的总楼层数，不能回落到全帖回复数 `setDefault[11]+1`，
 * 否则 只看作者/只看匿名 的单页视图（无 `__PAGE`）会把分页器撑成全帖页数。
 */
export function parseTopicHtml(
  html: string,
  tid: number,
  page?: number | string,
  authorid?: number,
  anonymPid?: number,
): TopicDetail {
  const doc = new DOMParser().parseFromString(html, 'text/html')

  // 主题级：__CURRENT_TID / __PAGE / postArg.setDefault
  const currentTid = Number(/__CURRENT_TID=(\d+)/.exec(html)?.[1]) || tid
  const pageRaw = /__PAGE\s*=\s*(\{.+?\})\s*;/.exec(html)?.[1]
  let totalPages = 1
  let curPage = Number(page) || 1
  let rowsPage = 20
  if (pageRaw) {
    // ⚠️ 不能用 JSON.parse(quoteBareKeys(pageRaw))：`__PAGE` 是 JS 字面量，键 `0` 的值是
    // 单引号字符串（{0:'/read.php?tid=…',1:11306,2:11306,3:20}），quoteBareKeys 只补键引号、
    // 不动值的单引号，JSON.parse 必失败 → catch 静默 → totalPages=1（实测 bug：
    // /topic/37938704?page=e 时 JSON 又被固定字节截断 → 降级 HTML → 页码全丢 → 跳回 page=1）。
    // 故按「键 → 数字」直接提取，不依赖对象整体可解析。
    const numOf = (key: string): number | undefined => {
      const m = new RegExp(`(?:^|[,{\\s])['"]?${key}['"]?\\s*:\\s*(-?\\d+)`).exec(pageRaw)
      const n = m ? Number(m[1]) : NaN
      return Number.isFinite(n) ? n : undefined
    }
    totalPages = numOf('1') ?? 1
    curPage = numOf('2') ?? curPage
    rowsPage = numOf('3') ?? 20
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
  let ctx: UserContext = { users: {}, anonymous: {}, groups: {}, medals: {}, reputationValues: {} }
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
    const alterLogsHtml = parseAlterInfo(alterParams?.[0]).logs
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
      alterLogs: alterLogsHtml.length ? alterLogsHtml : undefined,
      penaltyLevel: penaltyLevelOf(alterLogsHtml),
      score: recScore[1] || 0,
      score2: recScore[2] || 0,
      recommend: recScore[0] || 0,
      fromClient: params[12] || undefined,
      statusBadges: replyTypeBadges(Number(params[4]) || 0),
      attachments: attachs,
      punished: punishedIds.includes(authorid),
      // 帖子礼物：proc 第 16 个字符串实参 `atItem`（`id,count,id,count…`）
      gifts: parseGifts(params[15]),
    })
  }
  items.sort((a, b) => a.lou - b.lou)

  const author = ctx.users[authoridHtml]
  const maxLou = items.length ? items[items.length - 1].lou : 0
  const minRows = (totalPages - 1) * rowsPage + 1
  // `__ROWS` 在 HTML 页无直接字段（实测 2026-12-30，TopicReadApi.md §17 更正）：
  // - 多页视图（有 `__PAGE`）：等于**筛选后**总数，由总页数 + 末页行数还原（见 anonymousReveal.ts collectView）；
  // - 单页视图（无 `__PAGE`）：也等于筛选后总数，末槽 lou 即筛选后末位（只取 0 起连续序列号），
  //   取 `maxLou+1`（兜底本页可见行数）。**不能**用 `setDefault[11]+1`（全帖回复数+1）：只看作者的
  //   单页筛选视图（如 tid=37938704&authorid=60871278，7 行 lou=0..6）会被算成全帖 227111 层 → 分页器
  //   显示全帖页数，正是本次修复的 bug。
  // - 无筛选的全帖单页视图：`setDefault[11]+1` 与 `maxLou+1` 一致（全帖楼层数）；仅在少见的
  //   「全帖单页但 HTML 行不全」时用 `setDefault[11]+1` 兜底。
  // 筛选标记只能靠请求参数（`setDefault[3]` 是主题作者，不能当筛选条件）
  const filtered = (authorid ?? 0) > 0 || (anonymPid ?? 0) > 0
  const allReplies = Number(setDefault[11])
  const allRows = Number.isFinite(allReplies) && allReplies > 0 ? allReplies + 1 : 0
  const rows = totalPages > 1
    ? Math.max(maxLou + 1, minRows)
    : filtered
      ? Math.max(maxLou + 1, items.length, 1)
      : Math.max(allRows, maxLou + 1, items.length, 1)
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
    replies: Math.max(0, allRows > 0 ? allRows - 1 : Math.max(maxLou, minRows) - 1),
    page: curPage,
    rows,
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
    reputationValues: ctx.reputationValues,
    // 投票/投注：`postArg.setDefault` 第 9 个参数（下标 8）= vote
    vote: parseVote(setDefault[8], setTid || currentTid),
    items,
  }
}

/* ==================== 礼物（帖子道具） ====================
 *
 * 契约来源：Kotlin `ReplyInfo` / `PostMiscVar` 的 `@JsonAlias("14")` + `GiftDeserializer`
 * （`nga-web-api`，本项目约定的语义事实源）——帖子对象（`__R[*]`）与主楼
 * `__T.post_misc_var` 都可能带 `"14"`，值是 **道具 sub_type → 数量** 的对象
 * （也兼容 `[{id,count}]` 数组，反序列化器两种形态都吃）。
 *
 * HTML 降级形态（无 `__output`）里同一份数据是 `commonui.postArg.proc(...)` 的
 * 第 16 个字符串实参 `atItem`（官方 `arg` 表：`i,pC,subjectC,contentC,signC,
 * uInfoC,pInfoC,postBtnC,fid,tid,pid,type,tAid,pAid,postTime,recommend,cLength,ip,
 * orgForum,fromClient,orgFid,stid,atItem,opt`，去掉 `$()` DOM 实参后的下标即 15），
 * 形如 `10,3,17,1`（`id,count` 成对，官方 `atItems._CREATE` 的字符串分支）。
 *
 * 名称与图标取官方 `read.js` 的 `commonui.atItems._INFO`（`5_<id>.png|gif`），
 * 与 Kotlin `Gift.getUrl()` 的 `ngabbs/nga_classic/items/5_<id>.png` 同目录。
 * 表外的 id 仍按 `5_<id>.png` 兜底（服务端可能新增道具）。
 */

/** 官方 `atItems._INFO`：id → 名称 / 图标文件名 */
const GIFT_INFO: Record<number, { name: string; icon: string }> = {
  1: { name: '坚硬法杖', icon: '5_1.gif' },
  2: { name: '锥形巨剑', icon: '5_2.gif' },
  10: { name: '便当', icon: '5_10.png' },
  11: { name: '查水表', icon: '5_11.png' },
  12: { name: '肥皂', icon: '5_12.png' },
  13: { name: '给跪', icon: '5_13.png' },
  14: { name: '求交往', icon: '5_14.png' },
  15: { name: '张嘴吃药', icon: '5_15.png' },
  16: { name: '祝福', icon: '5_16.png' },
  17: { name: '祖传DNA', icon: '5_17.png' },
  18: { name: 'RIOT', icon: '5_18.png' },
  19: { name: '西山居', icon: '5_19.png' },
  20: { name: '红包', icon: '5_20.png' },
  21: { name: '高亮主题', icon: '5_21.png' },
  23: { name: '浪', icon: '5_23.png' },
  24: { name: '联盟', icon: '5_24.png' },
  25: { name: '部落', icon: '5_25.png' },
  26: { name: '播放视频/JS沙盒', icon: '5_26.png' },
  28: { name: '嵌入JS', icon: '5_28.png' },
}

export function giftInfoOf(id: number): { name: string; icon: string } {
  return GIFT_INFO[id] ?? { name: `道具 ${id}`, icon: `5_${id}.png` }
}

/**
 * 帖子礼物归一（三种原始形态统一成 `GiftItem[]`）。
 *
 * 空值 / 全非法时返回 undefined（模板用 `v-if="item.gifts?.length"` 判断）。
 */
export function parseGifts(raw: unknown): GiftItem[] | undefined {
  if (raw === undefined || raw === null || raw === '') return undefined
  const pairs: Array<[number, number]> = []
  const push = (id: number, count: unknown) => {
    if (!Number.isFinite(id) || id <= 0) return
    pairs.push([id, Math.max(1, Math.trunc(Number(count)) || 1)])
  }

  if (typeof raw === 'string') {
    // HTML 降级：`id,count,id,count…`
    const nums = raw.split(',').map((s) => Number(s.trim()))
    for (let i = 0; i + 1 < nums.length; i += 2) push(nums[i], nums[i + 1])
  } else if (Array.isArray(raw)) {
    for (const it of raw) {
      const o = it as Record<string, unknown> | null
      push(Number(o?.id), o?.count)
    }
  } else if (typeof raw === 'object') {
    for (const [k, v] of Object.entries(raw as Record<string, unknown>)) push(Number(k), v)
  }

  if (!pairs.length) return undefined
  return pairs
    .sort((a, b) => b[1] - a[1])
    .map(([id, count]) => {
      const info = giftInfoOf(id)
      return { id, count, name: info.name, url: itemIconUrl(ItemType.TO_REPLY, info.icon) }
    })
}

/* ==================== 投票 / 投注 / 评分（`vote` 字段） ====================
 *
 * 契约来源：官方 `read.js` `commonui.vote`（`2340-2748`，`__NUKE.scDe` 把 `vote`
 * 按 `~` 拆成键值对）+ Kotlin `VoteData`（解析实现的事实源）。
 *
 * `vote` 形态（实测样本，见 `TopicReadApi.md` §11）：
 *   `215170~选项甲~215171~选项乙~max_select~1~end~1796783906~_215170~0,0,0~_215171~0,0,0`
 *   投注样本：`…~type~1~min~500~max~10000~done~214988~_214988~50,140999,147~…`
 *
 * 键语义：
 * - 纯数字键 = 选项 id → 选项文本（文本 `===` 表示**分组边界**，官方仅对
 *   `tid > 38056407` 的新主题生效）；
 * - `_<选项id>` = 统计段 `票数,投注铜币,总人数`（总人数只有第一条有效，官方取最大值）；
 * - `max_select` 可选上限、`end` 结束时间、`type` 0 投票 / 1 投注 / 2 主题评分 /
 *   3 回复评分、`min`/`max` 投注上下限、`done` 胜出选项 id（可多个，逗号分隔）、
 *   `opt` 结果可见方式位、`priv` 声望门槛。
 */

/** `vote` 字符串 → `VoteData`；无 `~`（无投票）返回 undefined */
export function parseVote(raw?: string | null, tid = 0): VoteData | undefined {
  if (typeof raw !== 'string') return undefined
  const text = decodeNgaText(raw)
  if (!text.includes('~')) return undefined

  const parts = text.split('~')
  const map = new Map<string, string>()
  for (let i = 0; i + 1 < parts.length; i += 2) map.set(parts[i], parts[i + 1])
  const numOf = (key: string): number | undefined => {
    const n = Number(map.get(key))
    return Number.isFinite(n) ? n : undefined
  }

  const type = numOf('type') ?? 0
  const kind: VoteKind = type === 1 ? 'bet' : type === 2 ? 'score' : type === 3 ? 'score-reply' : 'vote'
  const end = numOf('end') || undefined
  const winners = (map.get('done') ?? '')
    .split(',')
    .map(Number)
    .filter((n) => Number.isFinite(n) && n > 0)

  // 选项（保持原始顺序；`===` 切组）
  const options: VoteOption[] = []
  let group = 0
  for (const [key, value] of map) {
    if (!/^\d+$/.test(key)) continue
    if (value === '===') {
      if (tid > 38056407) group++
      continue
    }
    options.push({
      id: Number(key),
      label: value.trim(),
      group,
      count: 0,
      money: 0,
      countPer: 0,
      moneyPer: 0,
      winner: winners.includes(Number(key)),
    })
  }

  // 统计段
  let totalPeople = 0
  for (const [key, value] of map) {
    const m = /^_(\d+)$/.exec(key)
    if (!m) continue
    const opt = options.find((o) => o.id === Number(m[1]))
    if (!opt) continue
    const [count, money, people] = value.split(',')
    opt.count = Number(count) || 0
    opt.money = Number(money) || 0
    totalPeople = Math.max(totalPeople, Number(people) || 0)
  }

  // 组内占比（官方 `voteFormatGroup`：进度条按组归一）
  const groups = new Map<number, VoteOption[]>()
  for (const o of options) {
    const list = groups.get(o.group)
    if (list) list.push(o)
    else groups.set(o.group, [o])
  }
  for (const list of groups.values()) {
    const countSum = list.reduce((s, o) => s + o.count, 0)
    const moneySum = list.reduce((s, o) => s + o.money, 0)
    for (const o of list) {
      o.countPer = countSum > 0 ? o.count / countSum : 0
      o.moneyPer = moneySum > 0 ? o.money / moneySum : 0
    }
  }

  return {
    kind,
    type,
    maxSelect: Math.max(1, numOf('max_select') ?? 1),
    end,
    ended: !!end && Date.now() / 1000 >= end,
    min: numOf('min'),
    max: numOf('max'),
    opt: numOf('opt') ?? 0,
    priv: map.get('priv') || undefined,
    totalPeople,
    totalCount: options.reduce((s, o) => s + o.count, 0),
    totalMoney: options.reduce((s, o) => s + o.money, 0),
    winners,
    done: winners.length > 0,
    options,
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

/* ==================== 编辑历史 / 举报 ====================
 * 契约来源：`TopicReadApi.md` §12 `editHistory`、§8 `report`、§14 `get_report_predef`。
 *
 * 编辑历史：
 * - `POST nuke.php?__lib=edit_history&__act=edit_history&tid=&pid=&page=`（官方 `read.js:3135`，
 *   `__output=3`；Kotlin 为 GET + `__output=8`，两者数据一致，仅信封不同）；
 * - `data["0"]` 下数字键条目：`[0]=备份 ID`、`[1]=时间戳`、`[2]=版本页 URL`
 *   （`./read.php?tid=&pid=&view_edit_bakup=<id>`）；
 * - **权限**：仅作者本人 / 版主可查，他人一律 `error.0 = "权限不够"`——普通账号只能查自己的，
 *   因此入口只在「本人楼层」出现，避免给用户一个必然失败的按钮。
 *
 * 举报：
 * - `POST nuke.php?__lib=log_post&__act=report`，body `tid/pid/info`；
 * - 成功 `data[0] = "操作成功"`；hidden 帖也可举报（`[实测]` 2026-12-08）；
 * - 预置理由 `POST nuke.php?__lib=log_post&__act=get_report_predef&fid=&stid=`，
 *   `data[0]` 为「分类名 → 制表符分隔理由串」的对象；安卓端另有本地兜底词表。
 */

/** 一条编辑历史（旧版本快照） */
export interface EditHistoryEntry {
  /** 备份 ID（`view_edit_bakup=` 的值） */
  backupId: number
  /** 备份时间（unix 秒） */
  time: number
  /** 版本页相对 URL（`./read.php?...`，原样保留便于排查） */
  url: string
}

function numKeyedValues(data: unknown): unknown[] {
  if (Array.isArray(data)) return data
  if (!data || typeof data !== 'object') return []
  return Object.keys(data as Record<string, unknown>)
    .filter((k) => /^\d+$/.test(k))
    .sort((a, b) => Number(a) - Number(b))
    .map((k) => (data as Record<string, unknown>)[k])
}

/** 查某条回复（主楼 pid=0）的编辑历史；仅本人或版主有权限 */
export async function fetchEditHistory(p: {
  tid: number
  /** 回复 pid；主楼传 0 */
  pid?: number
  page?: number
}): Promise<EditHistoryEntry[]> {
  const payload = await rawRequest(
    'nuke.php',
    {
      __lib: 'edit_history',
      __act: 'edit_history',
      tid: p.tid,
      pid: p.pid ?? 0,
      page: p.page ?? 1,
      __output: 3,
      __inchst: 'UTF8',
    },
    'POST',
  )
  const data = parseEnvelope<unknown>(payload)
  // 形态：data["0"] = { "0": [id,time,url], "1": [...] }；少数情况 data 本身即条目容器
  const box = data && typeof data === 'object' ? (data as Record<string, unknown>)['0'] : undefined
  const entries = numKeyedValues(box ?? data)
  const list: EditHistoryEntry[] = []
  for (const item of entries) {
    const row = Array.isArray(item) ? item : numKeyedValues(item)
    if (row.length < 3) continue
    const backupId = Number(row[0])
    const time = Number(row[1])
    if (!Number.isFinite(backupId) || !Number.isFinite(time)) continue
    list.push({ backupId, time, url: String(row[2] ?? '') })
  }
  return list
}

/** 举报主题 / 回复；返回服务端提示文案 */
export async function reportPost(p: {
  tid: number
  /** 回复 pid；主楼传 0 */
  pid?: number
  /** 举报理由（空串则服务端按默认处理） */
  info?: string
}): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'log_post', __act: 'report', __output: 11, __inchst: 'UTF8' },
    'POST',
    { tid: p.tid, pid: p.pid ?? 0, info: p.info ?? '', raw: 3 },
  )
  const data = parseEnvelope<unknown>(payload)
  const first = numKeyedValues(data)[0]
  return String(first ?? '操作成功')
}

/**
 * 取某个备份版本的正文（HTML 形态的版本页）。
 *
 * 版本页 `read.php?tid=&pid=&view_edit_bakup=<id>` 里，旧正文位于
 * `<p id='postcontent0' class='postcontent ubbcode'>…</p>`（`[实测]` 2026-12-10），
 * 内容为 BBCode 原文，开头带 `[beforeeditby]<uid>[/beforeeditby]` 前缀（编辑器回填用，
 * 展示时剥掉）。取不到时抛错，由调用方提示。
 */
export async function fetchEditVersion(p: {
  tid: number
  pid: number
  backupId: number
}): Promise<{ content: string }> {
  const html = await htmlRequest('read.php', {
    tid: p.tid,
    pid: p.pid,
    view_edit_bakup: p.backupId,
  })
  const m = /<p[^>]*id=['"]postcontent\d*['"][^>]*>([\s\S]*?)<\/p>/i.exec(html)
  if (!m) throw new NgaApiError('版本页缺少正文（可能备份已过期）')
  const content = decodeHtmlEntities(m[1])
    .replace(/^\s*\[beforeeditby\][\s\S]*?\[\/beforeeditby\]/i, '')
    .trim()
  return { content }
}

/** 版本页正文里的 HTML 实体回退（正文是 BBCode，实体只来自页面转义） */
function decodeHtmlEntities(text: string): string {
  return text
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&#0?39;/g, "'")
    .replace(/&nbsp;/g, ' ')
    .replace(/&amp;/g, '&')
}

/** 安卓端 `ReplyPopupMenuListener` 的本地兜底举报理由（服务端预置拉取失败时用） */export const REPORT_REASONS_FALLBACK = ['挖坟', '海豹', '造谣', '引战', '人身攻击', '广告']

/**
 * 举报预置理由：服务端按版面下发（`fid`/`stid`），`data["0"]` 形如
 * `{ common: "不友善的发言\t政治敏感内容\t…" }`，值按**字面制表符**分隔。
 * 取不到时回退安卓端词表。
 */
export async function fetchReportReasons(p: {
  fid?: number
  stid?: number
}): Promise<string[]> {
  try {
    const payload = await rawRequest(
      'nuke.php',
      {
        __lib: 'log_post',
        __act: 'get_report_predef',
        fid: p.fid ?? 0,
        stid: p.stid ?? 0,
        __output: 3,
        __inchst: 'UTF8',
      },
      'POST',
    )
    const data = parseEnvelope<unknown>(payload)
    const box = data && typeof data === 'object' ? (data as Record<string, unknown>)['0'] : data
    const out: string[] = []
    if (box && typeof box === 'object') {
      for (const v of Object.values(box as Record<string, unknown>)) {
        if (typeof v === 'string') out.push(...v.split('\t'))
      }
    }
    const cleaned = out.map((s) => s.trim()).filter(Boolean)
    return cleaned.length ? cleaned : REPORT_REASONS_FALLBACK
  } catch {
    return REPORT_REASONS_FALLBACK
  }
}

/* ==================== 投票 / 投注（提交） ====================
 * 契约来源：TopicReadApi.md §11 `vote`（官方 `read.js:2738`、`common.js:260-263`）。
 *
 * `POST nuke.php?__lib=vote&__act=vote&tid=&voteid=&raw=3`
 * - `voteid` 是**逗号串**，语义随类型不同：
 *   - 投票：选项 id 列表（如 `215170` / `215170,215171`，受 `max_select` 限制）；
 *   - 投注：`选项id,投注额` 成对（官方 `submit` 对 type=1 push `name` 再 push `value`，
 *     如 `214988,500` / `214988,500,214989,800`）；
 *   - 结算另走 `voteSettle`（`__act=voteSettle`），官方仅在「已截止 + admincheck」时
 *     出按钮，Old God 组实测「权限不够」，客户端暂不提供。
 * - 成功形态：`{"data":["操作成功 用力刷新查看结果"]}`——统计要重新读主题才更新；
 * - 错误形态：`error.0` 原文提示（「你已经投过了」/「操作过快 请稍后重试」/
 *   「必须在xx到xx之间投注」等），由 parseEnvelope 抛出，调用方原样展示；
 * - 带 `raw=3` 但**不带 `__output`** 时会回 HTML 框架页（与 agree 同款），故显式给
 *   `__output=11` 取纯 JSON（2026-12-10 的 agree 实测规律，vote 同一分发内核）。
 */

/** 提交投票 / 投注；返回服务端提示文案 */
export async function submitVote(tid: number, voteid: string | number[]): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    {
      __lib: 'vote',
      __act: 'vote',
      tid,
      voteid: Array.isArray(voteid) ? voteid.join(',') : voteid,
      raw: 3,
      __output: 11,
      __inchst: 'UTF8',
    },
    'POST',
  )
  const data = parseEnvelope<Record<string, unknown> | unknown[]>(payload)
  const first = Array.isArray(data) ? data[0] : (data as Record<string, unknown> | null)?.['0']
  return String(first ?? '操作成功')
}
