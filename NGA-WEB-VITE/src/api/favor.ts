/**
 * FavorApi — 收藏夹（主题收藏）
 *
 * 契约来源：`NGA-WEB-API/documents/FavorApi.md`（对应官方 JS `common.js:5900-6163`）
 *
 * | 用途 | 请求 | 来源 |
 * |---|---|---|
 * | 收藏夹列表 | POST `nuke.php?__lib=topic_favor_v2&__act=list_folder&__output=11` | #6 |
 * | 夹内主题 | GET `thread.php?favor=<夹ID>&page=<页>` | #1 |
 * | 添加到夹 | POST `nuke.php?__lib=topic_favor_v2&__act=add`（`folder/tid/pid`） | #3 |
 * | 批量移出 | POST `nuke.php?__lib=topic_favor_v2&__act=del`（`tidarray/folder/page`） | #5 |
 * | 修改夹 | POST `nuke.php?__lib=topic_favor_v2&__act=modify_folder`（`name/opt/folder`） | #7 |
 * | 删除夹 | POST `nuke.php?__lib=topic_favor_v2&__act=del_folder`（`folder`） | #8 |
 *
 * `__output` 取 `11`（纯 JSON）而非官方 JS 的 `3`：
 * `[实测]` 2026-12-10 经 `/api-1` 转发，`list_folder&__output=3` 返回的是
 * `<html><script>window.script_muti_get_var_store=…</script></body></html>`（charset=GBK），
 * 不能直接 JSON 解析；同一请求改 `__output=11` 得到同构的 `{"data":…,"time":…}` 纯 JSON。
 * 故收藏夹全部接口统一 `__output=11`，与 `api/http.ts` 内核一致。
 */
import { parseEnvelope, rawRequest, threadRequest } from './http'
import { normalizeTopicRows, type ForumListData, type TopicRow } from './topicList'
import { decodeHtmlEntities } from '@/utils/html'

/* ==================== 收藏夹列表（FavorApi #6） ==================== */

export interface FavorFolder {
  id: number
  /**
   * 位掩码，与 `modify_folder` 的 `opt` 同义（`[实测]` 2026-12-07）：
   * `1`=公开、`2`=默认（`default:1` 随位出现）、`0`=非公开非默认。
   */
  type: number
  name: string
  /** 夹内收藏条数 */
  length: number
  /** 占用字节（服务端字段，仅展示参考） */
  bytes: number
  /** 默认夹标志（`type & 2` 时为 1） */
  default: number
}

export interface FavorFolderList {
  folders: FavorFolder[]
  /** `data[1]`：是否还有更多夹（分页标志，官方 JS 用「更多」按钮翻页） */
  hasMore: boolean
}

/** 数组/对象键双形态取值（`__output=11` 为数组，`__output=3/8` 为 `"0"` 数字键对象） */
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

function normalizeFolders(raw: unknown): FavorFolder[] {
  const out: FavorFolder[] = []
  for (const item of toEntries(raw)) {
    if (!item || typeof item !== 'object') continue
    const f = item as Record<string, unknown>
    const id = Number(f.id)
    if (!Number.isFinite(id) || id <= 0) continue
    out.push({
      id,
      type: Number(f.type ?? 0) || 0,
      name: decodeHtmlEntities(String(f.name ?? '')) || `收藏夹 ${id}`,
      length: Number(f.length ?? 0) || 0,
      bytes: Number(f.bytes ?? 0) || 0,
      default: Number(f.default ?? 0) || 0,
    })
  }
  return out
}

/**
 * 收藏夹列表。
 *
 * `[实测]` 2026-12-10（`__output=11`，body `page=1`）：`data` 为
 * `[[{id,type,name,bytes,length,default}], 0]` —— `data[0]` 是**数组**（`__output=3`
 * 时为数字键对象，故此处仍按双形态归一），`data[1]` 为「更多」标志。
 *
 * @param page 夹分页（官方 JS 固定 1，单页装不下时按 `data[1]` 翻页）
 * @param uid  查询指定用户的收藏夹（他人公开夹）；省略为自己
 */
export async function fetchFavorFolders(page = 1, uid?: string | number): Promise<FavorFolderList> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'topic_favor_v2', __act: 'list_folder', __output: 11 },
    'POST',
    { page, ...(uid !== undefined && uid !== '' ? { uid } : {}) },
  )
  const data = parseEnvelope<unknown>(payload)
  return {
    folders: normalizeFolders(nth(data, 0)),
    hasMore: Boolean(nth(data, 1)),
  }
}

/* ==================== 夹内主题（FavorApi #1） ==================== */

/** 收藏行：`__T` 行 + 权限不足标记 */
export interface FavorTopicRow extends TopicRow {
  /** 行被服务端标记为不可见（`denied:"1"`，此时 `subject`=错误文案） */
  denied?: string | number
  /** 不可见原因（如「帐号权限不足」） */
  error?: string
}

export interface FavorTopicData extends ForumListData {
  rows: FavorTopicRow[]
  /** 收藏总数（`__ROWS`） */
  total: number
  /** 本页条数上限（`__T__ROWS_PAGE`，实测 35） */
  pageSize: number
}

/**
 * 收藏夹内主题列表：`thread.php?favor=<夹ID>&page=<页>`。
 *
 * `[实测]` 2026-12-10（`__output=8`）：与版面列表**同构** —— `__ROWS`=收藏总数、
 * `__T`=主题行（对象键形态，需归一）、`__T__ROWS_PAGE`=35、`__R__ROWS_PAGE`=20；
 * 行内 `tpcurl` 形如 `/read.php?tid=<tid>&fav=:F5B2AEF07`；访问受限的收藏行带
 * `denied:"1"` + `error:"帐号权限不足"`（`subject` 同文案，`authorid=0`）。
 *
 * 主题增删（add/del）后本列表**即时反映**（FavorApi #1 实测）。
 */
export async function fetchFavorTopics(favorId: number | string, page = 1): Promise<FavorTopicData> {
  const data = await threadRequest<ForumListData>({ favor: favorId, page })
  const rows = normalizeTopicRows(data.__T) as FavorTopicRow[]
  for (const row of rows) {
    if (row.error) row.error = decodeHtmlEntities(String(row.error))
  }
  const total = Number(data.__ROWS)
  const size = Number(data.__T__ROWS_PAGE)
  return {
    ...data,
    rows,
    total: Number.isFinite(total) && total >= 0 ? total : rows.length,
    pageSize: Number.isFinite(size) && size > 0 ? size : 35,
  }
}

/* ==================== 写操作（FavorApi #3/#5/#7/#8） ==================== */

/** 写操作回执：`{"data":{"0":"操作成功"}}` / `{"data":["操作成功"]}` 双形态 */
function replyText(data: unknown): string {
  if (Array.isArray(data)) return String(data[0] ?? '操作成功')
  if (data && typeof data === 'object') {
    const o = data as Record<string, unknown>
    return String(o['0'] ?? '操作成功')
  }
  return data ? String(data) : '操作成功'
}

/**
 * 把主题（或某条回复）收藏进指定收藏夹（FavorApi #3）。
 *
 * `folder=-1` = **新建收藏夹**：服务端自动命名「未命名的收藏夹#NNN」，新夹直接成为
 * 默认夹（原默认夹降级），见 FavorApi 9.9 节实测。收藏夹本身没有独立的「新建」接口，
 * 故客户端的新建入口只能跟随一次收藏动作。
 *
 * ⚠️ `folder` 服务端校验宽松（传 `null` 也报「操作成功」并落库到未知归属），
 * 调用方必须传真实夹 ID 或 `-1`。
 *
 * @param pid 收藏某条回复时传该回复 pid，主楼收藏传 0
 */
export async function addFavorTopic(
  folderId: number | string,
  tid: number | string,
  pid: number | string = 0,
): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'topic_favor_v2', __act: 'add', __output: 11 },
    'POST',
    { folder: folderId, tid, pid },
  )
  return replyText(parseEnvelope<unknown>(payload))
}

/**
 * 批量移出收藏夹（FavorApi #5）。
 *
 * @param tids 主题 tid 列表（收藏具体回复时为 `{tid}_{pid}`，本客户端只用 tid）
 * @param page 当前页（官方 JS 从 URL 读取后原样回传）
 */
export async function delFavorTopics(
  folderId: number | string,
  tids: Array<number | string>,
  page = 1,
): Promise<string> {
  if (!tids.length) throw new Error('未选择任何收藏')
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'topic_favor_v2', __act: 'del', __output: 11 },
    'POST',
    { tidarray: tids.join(','), folder: folderId, page },
  )
  return replyText(parseEnvelope<unknown>(payload))
}

export interface FavorFolderModify {
  /** 新名称；不修改时传 `''`（官方 JS 同款：服务端保持原名） */
  name?: string
  /** 位掩码：`1`=公开、`2`=默认，可组合（`0`=都取消） */
  opt: number
}

/**
 * 修改收藏夹（FavorApi #7）：改名 / 公开 / 默认一次提交。
 *
 * 语义（`[实测]` 2026-12-07）：`opt=2` 会把默认标记搬到本夹（原默认夹变 `type=0`）；
 * 对默认夹取消默认时服务端**自动转移**默认标记到另一个已有夹。
 */
export async function modifyFavorFolder(
  folderId: number | string,
  mod: FavorFolderModify,
): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'topic_favor_v2', __act: 'modify_folder', __output: 11 },
    'POST',
    { name: mod.name ?? '', opt: mod.opt, folder: folderId },
  )
  return replyText(parseEnvelope<unknown>(payload))
}

/**
 * 删除收藏夹（FavorApi #8）。
 *
 * ⚠️ **夹内收藏会一并消失且不可恢复**（官方 JS 确认文案「删除收藏夹将失去收藏夹内的所有
 * 内容」）；调用前必须由用户二次确认，并核对目标夹 ID（见 00-conventions 9.9 事故记录）。
 */
export async function delFavorFolder(folderId: number | string): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'topic_favor_v2', __act: 'del_folder', __output: 11 },
    'POST',
    { folder: folderId },
  )
  return replyText(parseEnvelope<unknown>(payload))
}
