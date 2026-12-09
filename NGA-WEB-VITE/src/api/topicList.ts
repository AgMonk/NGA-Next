/**
 * TopicListApi — 版面主题列表（TopicListApi.md §1 forumList）
 *
 * 契约：thread.php?fid=<FID>&page=<PAGE>&order_by=<postdatedesc|lastpostdesc>&__output=11
 * 响应 data：__ROWS 总数 / __T 主题行 / __T__ROWS_PAGE 每页 35 / __F 版面信息。
 */
import { nukeRequest, threadRequest } from './http'
import { decodeHtmlEntities } from '@/utils/html'

export interface TopicRow {
  tid: number
  fid: number
  quote_from?: number
  topic_misc?: string | number
  /** 服务端解好的杂项变量：{1:bit(ForumStatus), 2:stid, 3:entranceId}（仅部分行返回） */
  topic_misc_var?: Record<string, number>
  /** 合集内主题的上级信息（仅合集子主题行返回）：[0]=fid [1]=合集tid [2]=合集名（Kotlin TopicParent） */
  parent?: { '0'?: number; '1'?: number; '2'?: string } | (number | string)[]
  author: string
  authorid: number
  subject: string
  type?: number | string
  /** 发帖时间（unix 秒） */
  postdate: number
  /** 最后回复时间（unix 秒） */
  lastpost: number
  lastposter?: string
  replies: number
  lastmodify?: number
  recommend?: number | string
  jdata?: unknown
  tpcurl?: string
}

export interface ForumListData {
  __ROWS?: number
  __T?: TopicRow[]
  __T__ROWS?: number
  __T__ROWS_PAGE?: number
  __F?: { name?: string; [k: string]: unknown }
  [k: string]: unknown
}

export type OrderBy = 'postdatedesc' | 'lastpostdesc'

/**
 * 服务端对文本字段（标题、作者、合集名等）做 HTML 实体转义后下发，
 * 客户端需反转义再展示，否则页面出现 `&amp;` `&#39;` 字面量。
 *
 * 实测（2026-12-09）：153 个版面扫描，`subject` 命中 59 处、`parent[2]`（合集名）命中 9 处，
 * 实体形态含 `&amp;` `&#39;` `&lt;` `&quot;` 与二次转义的 `&amp;#8203;`。
 *
 * 语义对齐：Kotlin `StrUtils.decode`（unescapeHtml4 + decodeUnicode）、
 * 前端 ts-nga-local `decode`（unEscape + decodeUnicode）。
 */

/** 主题行文本字段反转义（返回新行，不改写入参） */
export function decodeTopicRow(row: TopicRow): TopicRow {
  const out: TopicRow = { ...row }
  if (typeof out.subject === 'string') out.subject = decodeHtmlEntities(out.subject)
  if (typeof out.author === 'string') out.author = decodeHtmlEntities(out.author)
  if (typeof out.lastposter === 'string') out.lastposter = decodeHtmlEntities(out.lastposter)
  // 合集名：数组形态 [2] / 对象键形态 "2"
  if (Array.isArray(out.parent)) {
    const p = [...out.parent]
    if (typeof p[2] === 'string') p[2] = decodeHtmlEntities(p[2])
    out.parent = p
  } else if (out.parent && typeof out.parent['2'] === 'string') {
    out.parent = { ...out.parent, '2': decodeHtmlEntities(out.parent['2']) }
  }
  return out
}

/**
 * `__T` 归一为行数组：服务端形态为数组（`__output=11`）或对象键（`__output=8`），
 * 并对文本字段做实体反转义。
 */
export function normalizeTopicRows(raw: unknown): TopicRow[] {
  const rows: TopicRow[] = Array.isArray(raw)
    ? raw
    : (Object.values((raw ?? {}) as Record<string, unknown>) as TopicRow[])
  return rows.map(decodeTopicRow)
}

/**
 * 版面/合集定位参数。
 *
 * **合集必须用独立的 `stid=` 参数**（实测 2026-12-09）：
 * - `thread.php?fid=<fid>` → 普通版面 ✓
 * - `thread.php?stid=<stid>` → 合集 ✓（`__F.name` = 「游戏专版/合集」）
 * - `thread.php?fid=t<stid>` → ❌ 服务端报「2048:参数错误 (fid)」
 * - `thread.php?fid=<stid>` → ❌ 服务端报「56:版面ID<stid>不存在」
 *
 * 官方 JS 同款约定：`common.js:5835` `f.herf = (f[4]&16) ? "/thread.php?stid="+f[0] : ...+"/thread.php?fid="+f[0]`
 */
export interface ForumTarget {
  /** 普通版面 id（可负：个人版面 = -uid） */
  fid?: string | number
  /** 合集 id（stid） */
  stid?: string | number
}

export async function fetchForumList(
  target: string | number | ForumTarget,
  page = 1,
  orderBy?: OrderBy,
  recommend = false,
): Promise<ForumListData> {
  // 精华区：recommend=1（TopicListApi.md §2，Kotlin 形态实测有效，响应结构同 forumList）
  const t: ForumTarget =
    typeof target === 'object' && target !== null
      ? target
      : { fid: target }
  return threadRequest<ForumListData>({
    ...(t.stid !== undefined && t.stid !== null ? { stid: t.stid } : { fid: t.fid }),
    page,
    order_by: orderBy,
    ...(recommend ? { recommend: 1 } : {}),
  })
}

/**
 * 版面权限信息（TopicListApi.md §7，实测 2026-12-08）：
 * nuke.php?__lib=view_privilege&__act=view&fid=<FID>&__output=11
 * data 为 HTML 字符串数组（官方 h4.til 分段：版面层级/访问条件/回复条件等）。
 */
export async function fetchForumPrivilege(fid: string | number): Promise<string> {
  const data = await nukeRequest<unknown>('view_privilege', 'view', { fid, __output: 11 })
  const parts = Array.isArray(data) ? data : Object.values((data as Record<string, unknown>) ?? {})
  return parts.map(String).join('<br/>')
}
