/**
 * TopicListApi — 版面主题列表（TopicListApi.md §1 forumList）
 *
 * 契约：thread.php?fid=<FID>&page=<PAGE>&order_by=<postdatedesc|lastpostdesc>&__output=11
 * 响应 data：__ROWS 总数 / __T 主题行 / __T__ROWS_PAGE 每页 35 / __F 版面信息。
 */
import { threadRequest } from './http'

export interface TopicRow {
  tid: number
  fid: number
  quote_from?: number
  topic_misc?: string | number
  /** 服务端解好的杂项变量：{1:bit(ForumStatus), 2:stid, 3:entranceId}（仅部分行返回） */
  topic_misc_var?: Record<string, number>
  /** 合集内主题的上级信息（仅合集子主题行返回）：[0]=fid [1]=合集tid [2]=合集名（Kotlin TopicParent） */
  parent?: { '0'?: number; '1'?: number; '2'?: string } | number[]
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

export async function fetchForumList(
  fid: string | number,
  page = 1,
  orderBy?: OrderBy,
  recommend = false,
): Promise<ForumListData> {
  // 精华区：recommend=1（TopicListApi.md §2，Kotlin 形态实测有效，响应结构同 forumList）
  return threadRequest<ForumListData>({
    fid,
    page,
    order_by: orderBy,
    ...(recommend ? { recommend: 1 } : {}),
  })
}
