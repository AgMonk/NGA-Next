/**
 * PrivacyApi — 屏蔽用户与私信黑名单
 *
 * 两套独立数据：
 * 1. 屏蔽用户（发帖人）：`ucp get_block_word` / `set_block_word`（AccountApi.md §6/7）。
 *    配置为三行文本 `1\n<屏蔽关键词>\n<屏蔽用户>`；写入为整份覆盖，
 *    调用方（`SettingsView`）只修改其中一行、另一行原样带回。
 *    ⚠️ 用 `__output=8`：官方 JS 的 3 返回整页 HTML 包装（客户端 HTTP 层无法解析），
 *    实测 8 返回纯 JSON（`data["0"]` 为配置串；写入时 `data["1"]` 为版本号）。
 * 2. 私信黑名单：`message list_block` / `add_block` / `del_block`（MessageApi.md §7/8/9）。
 *    读取用 `__output=8`（数字键对象；`__output=11` 实测为数组套数组，见文档 9.15）。
 */
import { nukeRequest, parseEnvelope, parseLooseJson, rawRequest, requestText } from './http'

export interface BlockConfig {
  /** 第二行：屏蔽内容关键词（只读保留，不在本页编辑） */
  keywords: string
  /** 第三行：屏蔽用户，空格分隔（用户名 / UID / UID与用户名） */
  users: string
}

/** 从 parseEnvelope 结果取字符串（data 可能是数组或数字键对象） */
function firstText(data: unknown): string {
  if (!data) return ''
  if (Array.isArray(data)) return String(data[0] ?? '')
  const o = data as Record<string, unknown>
  return String(o['0'] ?? '')
}

/**
 * 屏蔽配置的读写必须走 `requestText`，且写入要带 `__inchst=UTF8`。实测依据（2026-12-14）：
 *
 * 1. **写入不带 `__inchst`** → 服务端把关键词按「原样字节」存下（我们的 UTF-8 字节），
 *    但第三行里服务端自己把纯 UID 补成 `UID/用户名` 时用的是 **GBK**。
 *    于是一份配置串里混了两种编码（关键词 UTF-8 + 用户名 GBK），
 *    整包无论按哪种解码都会让另一半变乱码（「铻嶅悎婕斾範」/「鐐嶅悎婕斾範」）。
 * 2. **写入带 `__inchst=UTF8`** → 服务端按 UTF-8 收、内部转 GBK 存，整包统一 GBK，
 *    与响应头声明的 `charset=GBK` 一致，`__inchst` 也是本站其余所有写接口的老约定。
 * 3. 表单体本身保持 UTF-8 百分号编码：服务端会校验入参必须是合法 UTF-8，
 *    真发 GBK 字节会被拒（实测返回「数据格式错误」）。
 *
 * 读取侧用 `requestText` 的「UTF-8 严格优先、失败回退 GB18030」：
 * 历史上被旧客户端写成 UTF-8 的配置仍能读对，写成 GBK 的也读对；
 * 只有上面第 1 条造成的「混编码」配置需要先做一次正确写入来自愈
 * （读对关键词后整份写回即统一为 GBK）。
 */
function parseBlockPayload(text: string): unknown {
  // 真实制表符在严格 JSON 中非法（与 `http.ts` 的 sanitizeForParse 一致）
  return parseLooseJson(text.replace(/\t/g, '\\t'))
}

export async function fetchBlockConfig(uid: string): Promise<BlockConfig> {
  // 官方 JS 用 POST 表单体传 uid（common.js:7298 + lib.js:1235-1251）
  const text = await requestText(
    'nuke.php',
    { __lib: 'ucp', __act: 'get_block_word', __output: 8 },
    'POST',
    { uid },
  )
  const data = firstText(parseEnvelope<unknown>(parseBlockPayload(text)))
  const lines = data.split('\n')
  // 官方同款判据：首行非 '1' 视为空配置（common.js:7334-7340）
  if (lines[0]?.charAt(0) !== '1') return { keywords: '', users: '' }
  return { keywords: lines[1] ?? '', users: lines[2] ?? '' }
}

/** 写回三行配置，返回服务端提示文案 */
export async function setBlockConfig(config: BlockConfig): Promise<string> {
  const data = `1\n${config.keywords.trim()}\n${normalizeBlockUsers(config.users)}`
  const text = await requestText(
    'nuke.php',
    // __inchst=UTF8 必带：否则服务端把关键词原样存 UTF-8、把补出来的用户名叫 GBK，
    // 拼成一条混编码配置串（见上方注释）
    { __lib: 'ucp', __act: 'set_block_word', __output: 8, __inchst: 'UTF8' },
    'POST',
    { data },
  )
  return firstText(parseEnvelope<unknown>(parseBlockPayload(text))) || '操作成功'
}

/**
 * 名单归一：**有 UID 的只传 UID**，没有 UID 的才保留用户名。
 *
 * token 三种形态（见 `blockMatch.compileRules`）：`12345/某用户`、`12345`、`某用户`。
 * 前两种写回时统一成 `12345`：
 * - 改名不会让条目失效；
 * - 中文用户名不必再走一遍服务端「UTF-8 → GBK」转码链路，少一个出错面。
 * 纯用户名条目（无法反查 UID 时）保持原样，否则等于删规则。
 */
export function normalizeBlockUsers(users: string): string {
  const out: string[] = []
  for (const raw of users.split(/\s+/).filter(Boolean)) {
    const slash = raw.indexOf('/')
    const token = slash > 0 && /^\d+$/.test(raw.slice(0, slash)) ? raw.slice(0, slash) : raw
    if (!out.includes(token)) out.push(token)
  }
  return out.join(' ')
}

export interface PmBlockedUser {
  uid: number
  username: string
  avatar?: string
}

/** 私信黑名单：`__output=8` 下 data 为 { "0": { "0": {uid,username,avatar}, ... } } */
export async function fetchPmBlacklist(): Promise<PmBlockedUser[]> {
  const data = await nukeRequest<unknown>('message', 'message', {
    act: 'list_block',
    raw: 1,
    __output: 8,
  })
  const holder = (data as Record<string, unknown> | undefined)?.['0']
  const rows = Array.isArray(holder)
    ? holder
    : Object.values((holder ?? {}) as Record<string, unknown>)
  return rows
    .filter((r): r is Record<string, unknown> => !!r && typeof r === 'object')
    .map((r) => ({
      uid: Number(r.uid ?? 0),
      username: String(r.username ?? ''),
      avatar: r.avatar ? String(r.avatar) : undefined,
    }))
    .filter((u) => Number.isFinite(u.uid) && u.uid > 0)
}

async function changePmBlacklist(act: 'add_block' | 'del_block', uid: string | number): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'message', __act: 'message', act, raw: 3, __output: 11 },
    'POST',
    { buids: String(uid) },
  )
  const data = parseEnvelope<unknown>(payload)
  return firstText(data) || '操作成功'
}

/** 加入私信黑名单（buids 为用户 ID） */
export function pmBlacklistAdd(uid: string | number): Promise<string> {
  return changePmBlacklist('add_block', uid)
}

/** 移出私信黑名单 */
export function pmBlacklistDel(uid: string | number): Promise<string> {
  return changePmBlacklist('del_block', uid)
}
