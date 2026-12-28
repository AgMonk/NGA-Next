/**
 * 主题/回复搜索（TopicListApi.md §3 forumSearch）
 *
 * 契约（官方 JS `commonSpec.js:1204-1249`）：
 *   thread.php?key=<KEYWORD>&fid=<FID,FID,...>|stid=<STID>&content=<BITS>&recommend=1&page=<PAGE>
 *
 * content 位标志（非 Kotlin SearchContent 的全部枚举）：
 *   1 = 主楼正文检索；4 = 主题标题检索（官方 v2 分支）；8 = 回复检索；
 *   32 = 仅精华（同时必须传 recommend=1）。
 *   官方按钮：标题=4、标题+正文=1|4=5、回复=8；「精华主题」复选框再 |=32。
 *
 * 搜索范围（实测 2026-12-09，见 NGA-WEB-API/documents/TopicListApi.md §3.1）：
 *   - 多选版面：fid 逗号连接，官方截取前 5 个；
 *   - 单选合集：只能用独立的 stid= 参数，且**独占**——与 fid 同时出现时 stid 被静默忽略；
 *   - 合集 id 塞进 fid 列表：排首位报「56:版面ID...不存在」，排非首位被静默忽略。
 */
import { threadRequest } from './http'
import { decodeHtmlEntities } from '@/utils/html'
import { normalizeTopicRows, type ForumListData, type TopicRow } from './topicList'

/** 搜索类型（对齐官方三个搜索按钮） */
export type TopicSearchType = 'title' | 'content' | 'reply'

/** content 位标志映射：正文按官方口径为「标题+正文」= 1|4 */
export const SEARCH_CONTENT_BITS: Record<TopicSearchType, number> = {
  title: 4,
  content: 5,
  reply: 8,
}
const BIT_RECOMMEND = 32

/**
 * 搜索范围：版面多选与合集单选互斥，由表单层保证。
 * 服务端只接受一种：有 stid 时忽略 fid，故此类型不应同时填两项。
 */
export interface TopicSearchScope {
  fids: string[]
  stid?: string
}

/** 范围候选项：kind=set 表示合集（独占，不能与版面混选） */
export interface SearchScopeOption {
  id: string
  name: string
  kind: 'forum' | 'set'
  /**
   * 是否来自「当前账号收藏」。
   *
   * 顶部导航进入搜索页时会把这些收藏的版面/合集默认列为备选范围，
   * 表单上打「收藏」小标，便于和当前版面/子版面区分（不影响提交语义）。
   */
  fromFavor?: boolean
}

export interface TopicSearchParams {
  key: string
  type: TopicSearchType
  recommend: boolean
  scope: TopicSearchScope
  page?: number
}

/** 回复搜索命中项附带的上层回复摘要（`__P`，Kotlin ReplyInfoSimple） */
export interface SearchReplyExcerpt {
  tid?: number
  pid?: number
  authorid?: number | string
  subject?: string
  content?: string
  postdate?: number
  content_length?: number
}

export interface SearchTopicRow extends TopicRow {
  __P?: SearchReplyExcerpt
}

export interface TopicSearchResult extends ForumListData {
  /** 归一后的行（含实体反转义、__P 文本字段反转义） */
  rows: SearchTopicRow[]
  /** 回复搜索可能返回 __ROWS=null，此时为 null（前端隐藏总数） */
  total: number | null
}

export function contentBitsOf(type: TopicSearchType, recommend: boolean): number {
  const base = SEARCH_CONTENT_BITS[type] ?? SEARCH_CONTENT_BITS.title
  // 官方只在「搜索主题」分支提供精华复选框；回复模式即使传入也不叠加
  return recommend && type !== 'reply' ? base | BIT_RECOMMEND : base
}

/** 搜索范围是否有效：至少 1 个版面或 1 个合集 */
export function hasScope(scope: TopicSearchScope): boolean {
  return !!scope.stid || scope.fids.filter(Boolean).length > 0
}

/** 归一化搜索类型（路由 query 可能缺省或被手工改写） */
export function normalizeSearchType(v: unknown): TopicSearchType {
  return v === 'content' || v === 'reply' ? v : 'title'
}

/** 执行搜索请求 */
export async function searchTopics(params: TopicSearchParams): Promise<TopicSearchResult> {
  const stid = params.scope.stid?.trim()
  const fids = params.scope.fids.map((v) => String(v).trim()).filter(Boolean).slice(0, 5)
  if (!stid && !fids.length) throw new Error('请至少选择一个搜索版面或合集')

  const type = normalizeSearchType(params.type)
  const recommend = params.recommend && type !== 'reply'
  const data = await threadRequest<ForumListData>({
    key: params.key,
    ...(stid ? { stid } : { fid: fids.join(',') }),
    content: contentBitsOf(type, recommend),
    ...(recommend ? { recommend: 1 } : {}),
    page: params.page ?? 1,
  })

  const rows = normalizeTopicRows(data.__T).map((row) => {
    const out: SearchTopicRow = { ...row }
    if (out.__P) {
      out.__P = {
        ...out.__P,
        subject: decodeHtmlEntities(out.__P.subject),
        content: decodeHtmlEntities(out.__P.content),
      }
    }
    return out
  })
  const rawTotal = data.__ROWS
  return {
    ...data,
    rows,
    total: typeof rawTotal === 'number' && Number.isFinite(rawTotal) ? rawTotal : null,
  }
}

/** 路由 query 形态（搜索页承载表单与结果，query 即搜索条件快照） */
export interface TopicSearchRouteQuery {
  key?: string
  type?: string
  recommend?: string
  fid?: string
  stid?: string
  page?: string
  /** vue-router 的 LocationQueryRaw 只接受字符串类值，故索引签名不用 unknown */
  [k: string]: string | undefined
}

export function toSearchQuery(params: TopicSearchParams): TopicSearchRouteQuery {
  return {
    key: params.key.trim(),
    type: params.type,
    ...(params.recommend && params.type !== 'reply' ? { recommend: '1' } : {}),
    ...(params.scope.stid
      ? { stid: params.scope.stid }
      : { fid: params.scope.fids.map((v) => String(v).trim()).filter(Boolean).slice(0, 5).join(',') }),
    ...(params.page && params.page > 1 ? { page: String(params.page) } : {}),
  }
}

export function parseSearchQuery(q: TopicSearchRouteQuery): TopicSearchParams {
  const stid = typeof q.stid === 'string' ? q.stid.trim() : ''
  const fid = typeof q.fid === 'string' ? q.fid : ''
  return {
    key: typeof q.key === 'string' ? q.key.trim() : '',
    type: normalizeSearchType(q.type),
    recommend: q.recommend === '1',
    scope: stid ? { stid, fids: [] } : { fids: fid.split(',').map((v) => v.trim()).filter(Boolean).slice(0, 5) },
    page: Math.max(1, Number(q.page) || 1),
  }
}

/** query 是否构成一次完整搜索（关键字 + 至少一个范围）——搜索页据此决定是否自动请求 */
export function isExecutableQuery(q: TopicSearchRouteQuery): boolean {
  const p = parseSearchQuery(q)
  return !!p.key && hasScope(p.scope)
}
