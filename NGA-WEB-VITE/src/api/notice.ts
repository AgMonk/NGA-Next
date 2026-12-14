/**
 * NoticeApi — 提醒消息（NoticeApi.md）
 *
 * 查询：`nuke.php?__lib=noti&__act=get_all&__output=8`
 * - 响应 `data["0"]` 为对象，按**位分组**（官方 JS `notification.js` 的 KEY 映射）：
 *   `"0"` = 回复/评论类（_BIT_REPLY）、`"1"` = 私信类（_BIT_MSG）、`"2"` = 系统类（_BIT_SYS）。
 *   每组为条目数组；另有 `unread`（未读数）与 `lasttime`（上次拉取时间）。
 * - 条目字段（官方 KEY 索引）：
 *   `0`=类型 `_TYPE`、`1`=触发者 uid `_FROM_UID`、`2`=触发者名 `_FROM_UNAME`、
 *   `3`=被提醒者 uid `_TO_UID`、`4`=被提醒者名 `_TO_UNAME`、`5`=主题标题 `_TEXT`、
 *   `6`=主题 tid `_ABOUT_ID`、`7`=楼层 pid `_ABOUT_ID_2`、`8`=pid `_ABOUT_ID_3`、
 *   `9`=时间戳 `_TIME`、`10`=分页/楼层号 `_ABOUT_ID_4`、`11`=文本2 `_TEXT_2`、`13`=文本3 `_TEXT_3`。
 *
 * **注意**：`get_all` 响应是**裸 JS 对象字面量**（键名无引号），http 层用 `parseLooseJson` 兼容。
 * 且 `get_all` 拉取后 `unread` 归零、`lasttime` 更新——即**读取即已读**。
 */
import { nukeRequest, parseEnvelope, rawRequest } from './http'
import { anonymousNameOf, isAnonymousPlaceholder } from '@/utils/anonymous'

/** 分组位（官方 KEY 的 _BIT_*） */
export const NoticeBit = {
  /** 回复 / 评论 / 提及 / 道具评价 */
  REPLY: 0,
  /** 私信（会话） */
  MSG: 1,
  /** 系统（关键词监视、IP 变化、点赞） */
  SYS: 2,
} as const

/** 条目类型（官方 KEY 的 _TYPE_*） */
export const NoticeType = {
  REPLY_TOPIC: 1,
  REPLY_REPLY: 2,
  COMMENT_TOPIC: 3,
  COMMENT_REPLY: 4,
  KEYWORD_WATCH_TOPIC: 5,
  KEYWORD_WATCH_REPLY: 6,
  MENTION_TOPIC: 7,
  MENTION_REPLY: 8,
  IP_CHANGE: 9,
  MESSAGE_NEW: 10,
  MESSAGE_REPLY: 11,
  MESSAGE_ADD: 12,
  REPORT_TOPIC: 13,
  REPORT_REPLY: 14,
  RECOMMEND_POST: 15,
  KEYWORD_WATCH: 16,
  UPVOTE: 17,
} as const

/** 单条提醒 */
export interface NoticeItem {
  /** 类型（见 NoticeType） */
  type: number
  /** 分组位（见 NoticeBit） */
  bit: number
  /** 触发者 uid（`0` 或缺省表示系统或匿名，如 `#SYSTEM#` / `#ANONYMOUS#`） */
  fromUid?: number
  /** 触发者用户名（匿名为占位名时已换算成中文匿名名，取不到则缺省） */
  fromUname?: string
  /**
   * 触发者是否匿名。
   *
   * 实测（2026-12-14，type 2 匿名回复）：`1`=`0`、`2`=`#ANONYMOUS#`，与系统消息的
   * `1`=`0`、`2`=`#SYSTEM#` 完全同形，只有名字能区分；另有可能给 `#anony_<hex>`。
   */
  fromAnonymous?: boolean
  /** 被提醒者 uid */
  toUid?: number
  /** 被提醒者用户名 */
  toUname?: string
  /** 主题标题 */
  title?: string
  /**
   * 字段 6。**语义随分组而变**：
   * - 回复 / 系统类：主题 tid；
   * - 私信类（`bit=1`，type 10/11/12）：**会话 mid**。官方 `notification.js:90` 的私信
   *   模板是 `_M:'...func=message#mid={_ABOUT_ID}'`，而 `_ABOUT_ID` 即字段 6
   *   （同文件 `:32` `_ABOUT_ID:6`），故私信提醒里这一字段装的是 mid。
   */
  tid?: number
  /**
   * 楼层 pid。语义随类型而变（实测 2026-12-09）：
   * - type 1（回复主题）/2（回复楼层）/3/4/7/8（评论·提及）：**对方**的回复楼层
   * - type 15（道具评价·帖子礼物）：**我**被送礼的那个楼层
   * - type 17（点赞）：**被赞的那个楼层**；**缺失表示被赞的是主楼**
   *   （官方 `notification.js` 的 `_TYPE_UPVOTE` 模板即以 `field7` 是否存在
   *   区分「楼层」与「主楼」两套文案）
   */
  pid?: number
  /**
   * 另一 pid（仅 type 2/3/4 等「回复我的回复」类存在）：**我**的被回复楼层。
   * 实测 type 2：`7`=对方回复(作者 67285828)、`8`=我的被回复楼层(作者 39841854)。
   */
  pid2?: number
  /** 时间戳（unix 秒） */
  time?: number
  /**
   * 所在页码（官方 `_ABOUT_ID_4`）。type 17 用于把楼层定位回主题页：
   * 实测楼层场景为 11301 等实际页码，主楼场景为 0。
   */
  page?: number
  /** 文本2（举报原因等） */
  text2?: string
  /** 文本3（举报分类） */
  text3?: string
}

export interface NoticeData {
  /** 按分组位归类的条目 */
  groups: Record<number, NoticeItem[]>
  /** 未读数（读取即归零，仅作参考） */
  unread: number
  /** 上次拉取时间戳 */
  lasttime: number
}

function num(v: unknown): number | undefined {
  if (v === undefined || v === null || v === '') return undefined
  const n = Number(v)
  return Number.isFinite(n) ? n : undefined
}

function str(v: unknown): string | undefined {
  if (v === undefined || v === null) return undefined
  const s = String(v)
  return s === '' ? undefined : s
}

/**
 * 拉取提醒消息。
 *
 * `timeLimit` 语义（官方 `notification.js:158`）：
 * - `'lastgettime'`：仅返回上次拉取之后的新消息（自动弹窗场景）
 * - `1`：返回全部（主动打开场景）
 *
 * ⚠️ 实测（2026-12-09）：**两种取值返回的条目集合相同**（服务端并未按
 * `lastgettime` 过滤，`lasttime` 也始终刷新为当前时间）。因此客户端**不能**
 * 依赖 `time_limit=lastgettime` 做增量拉取，未读判定必须由本地状态承担。
 */
export async function fetchNotices(timeLimit: 1 | 'lastgettime' = 1): Promise<NoticeData> {
  const data = await nukeRequest<Record<string, unknown>>('noti', 'get_all', {
    __output: 8,
    time_limit: timeLimit,
  })

  // data["0"] 为分组对象；服务端有时返回空字符串（无提醒）
  const root = (data?.['0'] ?? {}) as Record<string, unknown>
  const groups: Record<number, NoticeItem[]> = {
    [NoticeBit.REPLY]: [],
    [NoticeBit.MSG]: [],
    [NoticeBit.SYS]: [],
  }

  for (const [bitKey, list] of Object.entries(root)) {
    const bit = Number(bitKey)
    if (!Number.isFinite(bit) || !Array.isArray(list)) continue
    const bucket: NoticeItem[] = []
    for (const raw of list) {
      if (!raw || typeof raw !== 'object') continue
      const o = raw as Record<string, unknown>
      const type = num(o['0'])
      if (type === undefined) continue
      // 触发者名：匿名者在服务端写成占位名（`#ANONYMOUS#` 或 `#anony_<hex>`），
      // 这类条目 `1`(uid) 同样是 `0`，与系统消息同形，故必须先认名字再判系统。
      const rawFromUname = str(o['2'])
      const fromAnonymous =
        isAnonymousPlaceholder(rawFromUname) ||
        (rawFromUname?.toLowerCase().startsWith('#anony_') ?? false)
      bucket.push({
        type,
        bit,
        fromUid: num(o['1']),
        // 占位名 `#ANONYMOUS#` 没有 hex，换不出中文名 → 留空，由展示层给「匿名用户」
        fromUname: fromAnonymous
          ? isAnonymousPlaceholder(rawFromUname)
            ? undefined
            : anonymousNameOf(rawFromUname)
          : rawFromUname,
        fromAnonymous,
        toUid: num(o['3']),
        toUname: str(o['4']),
        title: str(o['5']),
        tid: num(o['6']),
        pid: num(o['7']),
        pid2: num(o['8']),
        time: num(o['9']),
        page: num(o['10']),
        text2: str(o['11']),
        text3: str(o['13']),
      })
    }
    // 服务端按时间升序；前端按时间降序展示最新在前
    bucket.sort((a, b) => (b.time ?? 0) - (a.time ?? 0))
    groups[bit] = bucket
  }

  return {
    groups,
    unread: num(root.unread) ?? 0,
    lasttime: num(root.lasttime) ?? 0,
  }
}

/** 全部条目（按时间倒序合并三组） */
export function allNotices(data: NoticeData): NoticeItem[] {
  return [...data.groups[NoticeBit.REPLY], ...data.groups[NoticeBit.MSG], ...data.groups[NoticeBit.SYS]].sort(
    (a, b) => (b.time ?? 0) - (a.time ?? 0),
  )
}

/**
 * 清空提醒消息（NoticeApi.md §3）：`POST nuke.php?__lib=noti&__act=del`。
 */
export async function clearNotices(): Promise<string> {
  const data = await nukeRequest<{ 0?: string }>('noti', 'del', { __output: 8 }, 'POST')
  return String((data as unknown[])[0] ?? data?.['0'] ?? '操作成功')
}

/**
 * 单条回复的「提醒开关」（NoticeApi.md §4）：
 * `POST nuke.php?__lib=noti&__act=set_post_tag&__output=3`，body `no_hint/tid/pid`。
 *
 * `no_hint`：`1` = 关闭这条回复的提醒，`0` = 重新开启。
 * `[实测]` 2026-12-07 为 toggle 语义的写接口；**没有 `get_post_tag` 这个动作**
 * （调用返回 `ACTION NOT FOUND`）。当前状态从帖子自身的 `type` **位 6** 读：
 * `no_hint=1` 后 `type` 由 `8192` 变 `8256`（+64），`no_hint=0` 后回到 `8192`
 * （2026-12-10 实测，持久化且可读回）。所以调用方应按位 6 决定显示「关闭」还是「开启」。
 */
export async function setPostNotice(p: {
  tid: number
  /** 回复 pid；主楼传 0 */
  pid: number
  /** true = 关闭提醒（no_hint=1），false = 开启（no_hint=0） */
  off: boolean
}): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'noti', __act: 'set_post_tag', __output: 3, __inchst: 'UTF8' },
    'POST',
    { no_hint: p.off ? 1 : 0, tid: p.tid, pid: p.pid || 0 },
  )
  const data = parseEnvelope<Record<string, unknown> | unknown[]>(payload)
  const first = Array.isArray(data) ? data[0] : (data as Record<string, unknown> | null)?.['0']
  return String(first ?? (p.off ? '已关闭提醒' : '已开启提醒'))
}
