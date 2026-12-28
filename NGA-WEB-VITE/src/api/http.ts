/**
 * NGA Web API 请求内核
 *
 * 约定来源：NGA-WEB-API/documents/00-conventions.md
 * - 请求路径统一走同源反代前缀 `/nga/`（nginx/nginx.conf.example 转发至 bbs.nga.cn）。
 * - 鉴权：活跃账号 Cookie 三元组（ngaPassportUid / ngaPassportUrlencodedUname /
 *   ngaPassportCid）以自定义 header `X-Nga-Account` 传递，由 nginx 组装为上游 Cookie；
 *   UA=NGA_WP_JW、Referer 均由 nginx 注入（`__lib=ucp&__act=get` 等 UA 敏感接口依赖此值）。
 * - 输出模式：`__output=11`（nuke.php 全支持，`data`+`time`）；
 *   `thread.php`/`read.php` 用 `8`（`data`+`encode`+`time`，read.php 需制表符转义）。
 * - 错误形态：顶层 `error`（含 `__MESSAGE`）；信封 `code`+`result`（12/14）。
 * - 503 空响应：`__lib=ucp` 频率限制（约 8 连发触发，冷却约 90s）。
 */
import { useAccountsStore, type NgaAccount } from '@/stores/accounts'

/**
* 部署路径形态（与部署用 nginx nga-web.conf 对齐）：
 * - API：`/api/...` → nginx 直连上游 bbs.nga.cn
 * - 静态资源：`/static/res/...` → img4.nga.cn（Referer=img4，UA 注入）
 * - 头像/附件：`/static/attach/...` → img.nga.cn
 */
const BASE = '/api'

export class NgaApiError extends Error {
  /** NGA 错误码（error.code 或信封 code） */
  code?: string | number
  constructor(message: string, code?: string | number) {
    super(message)
    this.name = 'NgaApiError'
    this.code = code
  }
}

export class NgaRateLimitError extends NgaApiError {
  constructor() {
    super('触发频率限制（503），__lib=ucp 连续请求约 8 次后冷却约 90 秒，请稍后重试')
    this.name = 'NgaRateLimitError'
  }
}

interface EnvelopeData {
  data?: unknown
  time?: string | number
  encode?: string
}

interface EnvelopeCode {
  code?: string | number
  result?: unknown
  error?: { __MESSAGE?: string; 0?: unknown; [k: string]: unknown }
  time?: string | number
}

/**
 * 账号 Cookie 三元组 → nginx 组装用 header 值。
 *
 * @param account 指定账号；省略时用「本标签页生效账号」。自动签到 / 自动任务需要
 *   对所有已登记账号（不只是当前账号）发请求，故支持显式指定。
 */
export function accountHeader(account?: NgaAccount): Record<string, string> {
  const acc = account ?? useAccountsStore().active
  if (!acc) return {}
  return {
    'X-Nga-Account': JSON.stringify({ uid: acc.uid, uname: acc.uname, cid: acc.cid }),
  }
}

/**
 * 非 2xx 响应体是否携带 NGA 业务错误。
 *
 * NGA 把「没有符合条件的结果」等业务错误放在 4xx 响应体里（如搜索无结果：
 * HTTP 410 + `error.0` = `2048:没有符合条件的结果`），必须先解析再由
 * parseEnvelope 提取官方文案，不能只看状态码。
 */
function hasErrorPayload(payload: unknown): boolean {
  if (!payload || typeof payload !== 'object') return false
  const p = payload as Record<string, unknown>
  if (p.error !== undefined) return true
  if (p.code !== undefined && p.code !== 0 && p.code !== '0') return true
  const data = p.data
  if (data && typeof data === 'object' && (data as Record<string, unknown>).__MESSAGE !== undefined) {
    return true
  }
  return false
}

/**
 * 发请求（内核）。
 *
 * @param account 指定账号（省略 = 本标签页生效账号），自动任务按账号逐个执行时使用。
 */
export async function rawRequest(
  path: string,
  params: Record<string, string | number | undefined>,
  method: 'GET' | 'POST' = 'GET',
  body?: Record<string, string | number | undefined>,
  account?: NgaAccount,
): Promise<unknown> {
  const query = new URLSearchParams()
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && String(v) !== '') query.set(k, String(v))
  }
  const qs = query.toString()
  const url = qs ? `${BASE}/${path}?${qs}` : `${BASE}/${path}`

  const headers: Record<string, string> = { ...accountHeader(account) }
  if (body) headers['Content-Type'] = 'application/x-www-form-urlencoded'

  const resp = await fetch(url, {
    method,
    headers,
    ...(body ? { body: toFormBody(body) } : {}),
  })

  if (resp.status === 503) throw new NgaRateLimitError()
  // 非 2xx 不再提前抛错：业务错误（如 410 + 2048「没有符合条件的结果」）在响应体里，
  // 需先解析交给 parseEnvelope 取官方文案；无错误体时才回退到 HTTP 状态码。
  const status = resp.status

  const buf = await resp.arrayBuffer()
  if (buf.byteLength === 0) throw new NgaApiError('空响应（可能为该端点不支持的输出模式）')

  // 解码策略（实测定论）：
  // - Content-Type 声明 UTF-8 → utf-8（如 thread.php __output=11、nuke 11 的 favorList）
  // - 声明 GB/GBK 或无声明（__output=8 无 Content-Type）→ gb18030（NGA 服务端字节直出）
  // 与 Kotlin okhttp body.string() 行为一致（无声明时 okhttp 默认 UTF-8，此处实测 8 必须按 GB18030）。
  // JSON.parse 前做制表符替换（Kotlin ResponseInterceptor 同款：真实 \t → 字面 \\t）。
  const ct = resp.headers.get('content-type') ?? ''
  const cs = /charset=([\w-]+)/i.exec(ct)?.[1]?.toLowerCase() ?? ''
  const enc = cs.includes('utf') ? 'utf-8' : 'gb18030'
  let text = decodeBuffer(buf, enc)
  let payload: unknown
  try {
    payload = parseLooseJson(stripJsVarStore(sanitizeForParse(text)))
  } catch {
    // charset 未声明或声明不可信时尝试另一编码
    const alt = enc === 'utf-8' ? 'gb18030' : 'utf-8'
    try {
      text = decodeBuffer(buf, alt)
      payload = parseLooseJson(stripJsVarStore(sanitizeForParse(text)))
    } catch {
      if (!resp.ok) throw new NgaApiError(`HTTP ${status}`)
      throw new NgaApiError(`非 JSON 响应（前 120 字符）：${text.slice(0, 120)}`)
    }
  }
  if (!resp.ok && !hasErrorPayload(payload)) throw new NgaApiError(`HTTP ${status}`)
  return payload
}

/**
 * 读取「可能 UTF-8、也可能 GBK 字节」的文本响应（不做 JSON 解析）。
 *
 * 用途：NGA 有些字段**提交什么字节就原样存、原样吐**，最典型是
 * `ucp get/set_block_word` 的三行配置串。旧客户端按 UTF-8 提交，服务端原样存；
 * 带 `__inchst=UTF8` 提交则是「收 UTF-8、内部转 GBK 存」，落盘为 GBK。
 * 两种历史数据会同时存在，所以这里**先按 UTF-8 严格解码**（非法序列才回退 GB18030）：
 * - UTF-8 存的数据 → 正确还原；
 * - GBK 存的数据 → UTF-8 严格解码必然失败 → 回退 GB18030 正确还原。
 *
 * `Content-Type` 里的 `charset=GBK` 不能作为判据（`nuke.php` 固定声明 GBK）。
 * 注意：不传 `__inchst` 写入会造出「关键词 UTF-8 + 用户名 GBK」的混编码串，
 * 那种串任何单一解码都救不回来，只能靠一次正确写入自愈（见 `privacy.ts`）。
 */
export async function requestText(
  path: string,
  params: Record<string, string | number | undefined>,
  method: 'GET' | 'POST' = 'GET',
  body?: Record<string, string | number | undefined>,
): Promise<string> {
  const query = new URLSearchParams()
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && String(v) !== '') query.set(k, String(v))
  }
  const qs = query.toString()
  const url = qs ? `${BASE}/${path}?${qs}` : `${BASE}/${path}`

  const headers: Record<string, string> = { ...accountHeader() }
  if (body) headers['Content-Type'] = 'application/x-www-form-urlencoded'

  const resp = await fetch(url, {
    method,
    headers,
    ...(body ? { body: toFormBody(body) } : {}),
  })
  if (resp.status === 503) throw new NgaRateLimitError()
  const buf = await resp.arrayBuffer()
  if (buf.byteLength === 0) throw new NgaApiError('空响应（可能为该端点不支持的输出模式）')
  const text = decodeAutoUtf8(buf)
  if (!resp.ok) throw new NgaApiError(text.slice(0, 120) || `HTTP ${resp.status}`)
  return text
}

/** UTF-8 严格解码优先，失败回退 GB18030（见 `requestText` 说明） */
function decodeAutoUtf8(buf: ArrayBuffer): string {
  try {
    return new TextDecoder('utf-8', { fatal: true }).decode(buf)
  } catch {
    return decodeBuffer(buf, 'gb18030')
  }
}

/**
 * 宽松 JSON 解析：兼容服务端返回的**裸 JS 对象字面量**。
 *
 * 实测形态（`__lib=noti&__act=get_all&__output=8`，2026-12-09）：响应为
 * `{"data":{"0":{"0":[{ 9: 1796632090 ,0:1,1:10000004,...}]}}}`——
 * 外层是合法 JSON，但**数组元素的键名无引号**（JS 字面量），严格 `JSON.parse` 报
 * `Unexpected non-whitespace character` / `Expected property name`。
 *
 * 处理方式：先试严格 `JSON.parse`；失败则把「对象键位置上的裸标识符/数字」补引号后重试。
 * 补引号时跳过字符串字面量内部，避免破坏含冒号的中文文案（如 `"4":"UID:10000001"`）。
 */
export function parseLooseJson(text: string): unknown {
  try {
    return JSON.parse(text)
  } catch {
    // 降级：给裸键补引号
    return JSON.parse(quoteBareKeys(text))
  }
}

/**
 * 给 JS 对象字面量中的裸键补引号（导出：HTML 降级解析 `__PAGE = {0:..,1:..}` 用）。
 *
 * 仅在「键位置」补：键位置 = `{` 或 `,` 之后（可含空白）出现的标识符/数字，
 * 且其后（可含空白）为 `:`。字符串字面量内部原样保留。
 */
export function quoteBareKeys(text: string): string {
  let out = ''
  let i = 0
  const n = text.length
  while (i < n) {
    const ch = text[i]
    // 字符串字面量：原样拷贝（含转义）
    if (ch === '"' || ch === "'") {
      const quote = ch
      let j = i + 1
      while (j < n) {
        if (text[j] === '\\') {
          j += 2
          continue
        }
        if (text[j] === quote) {
          j++
          break
        }
        j++
      }
      out += text.slice(i, j)
      i = j
      continue
    }
    // 键位置判定：前一个有效字符是 `{` 或 `,`
    if (ch === '{' || ch === ',') {
      let j = i + 1
      while (j < n && /\s/.test(text[j])) j++
      const keyStart = j
      // 裸键：标识符或纯数字
      if (j < n && /[A-Za-z_$0-9]/.test(text[j])) {
        while (j < n && /[A-Za-z_$0-9]/.test(text[j])) j++
        const key = text.slice(keyStart, j)
        let k = j
        while (k < n && /\s/.test(text[k])) k++
        if (text[k] === ':') {
          out += ch + text.slice(i + 1, keyStart) + `"${key}"`
          i = j
          continue
        }
      }
    }
    out += ch
    i++
  }
  return out
}

/** 按 charset 解码；失败回退 utf-8（导出供 HTML 形态降级解析复用） */
export function decodeBuffer(buf: ArrayBuffer, enc: string): string {
  try {
    return new TextDecoder(enc).decode(buf)
  } catch {
    // 环境无该解码器时回退 utf-8
    return new TextDecoder('utf-8').decode(buf)
  }
}

/**
 * 剥离官方 JS 变量包裹形态：`window.script_muti_get_var_store=` 前缀与尾分号。
 *
 * 两种形态（实测 2026-12-10，post.php 写操作）：
 * - 裸形态：整包就是 `window.script_muti_get_var_store={...}`；
 * - HTML 包裹：`<html><head></head><body><script>window.script_muti_get_var_store={...}</script></body></html>`
 *   （发帖成功时的默认形态）。旧实现用尾锚定正则 `…;?\s*$` 会因 `</script></body></html>`
 *   而匹配失败，故改为「定位赋值号 → 花括号配平」提取，括号外内容一律丢弃。
 */
function stripJsVarStore(text: string): string {
  const marker = 'window.script_muti_get_var_store'
  const at = text.indexOf(marker)
  if (at < 0) return text.trim()
  const eq = text.indexOf('=', at + marker.length)
  if (eq < 0) return text.trim()
  let i = eq + 1
  while (i < text.length && /\s/.test(text[i])) i++
  const first = text[i]
  if (first !== '{' && first !== '[') return text.trim()
  const start = i
  let depth = 0
  let inStr = false
  let escaped = false
  for (; i < text.length; i++) {
    const ch = text[i]
    if (inStr) {
      if (escaped) escaped = false
      else if (ch === '\\') escaped = true
      else if (ch === '"') inStr = false
      continue
    }
    if (ch === '"') {
      inStr = true
      continue
    }
    if (ch === '{' || ch === '[') depth++
    else if (ch === '}' || ch === ']') {
      depth--
      if (depth === 0) return text.slice(start, i + 1)
    }
  }
  return text.slice(start)
}

/** JSON.parse 前处理：真实制表符 → 字面 \t（裸 tab 在严格 JSON 中非法；Kotlin ResponseInterceptor 同款） */
function sanitizeForParse(text: string): string {
  return text.replace(/\t/g, '\\t')
}

/**
 * 解析 nuke.php 系 JSON 响应（__output=11/8/12/14）。
 * 形态优先级：error → code/result 信封 → data 信封 → 原样。
 * error 形态：数组（["错误文本"]）、对象（`{"0":"错误文本",...}`，见 `__output=8`）
 * 或对象内的 `__MESSAGE`。`__output=8` 的对象形态没有 `__MESSAGE`，必须读 `error.0`
 * 才能拿到官方文案（如 `2048:没有符合条件的结果`），否则会把整个对象 JSON 化。
 */
export function parseEnvelope<T = unknown>(payload: unknown): T {
  const p = payload as EnvelopeCode & EnvelopeData

  if (p && typeof p === 'object' && p.error !== undefined) {
    const err = p.error as { __MESSAGE?: unknown; 0?: unknown } | string | unknown[]
    let msg: string
    if (typeof err === 'string') msg = err
    else if (Array.isArray(err)) msg = String(err[0] ?? JSON.stringify(err))
    else if (err && typeof err === 'object' && err['0'] !== undefined) {
      // __output=8：{"0":"2048:没有符合条件的结果","1":"","2":""}
      msg = String(err['0'])
    } else if (err && typeof err === 'object' && err.__MESSAGE !== undefined) {
      const m = err.__MESSAGE as { 1?: string } | string
      msg = typeof m === 'string' ? m : String(m?.['1'] ?? JSON.stringify(m))
    } else msg = JSON.stringify(err)
    throw new NgaApiError(msg)
  }

  if (p && typeof p === 'object' && p.code !== undefined && p.data === undefined) {
    const code = p.code
    if (code !== 0 && code !== '0') throw new NgaApiError(`错误码 ${code}`, code)
    return (p.result ?? p) as T
  }

  if (p && typeof p === 'object' && p.data !== undefined) {
    return p.data as T
  }

  return payload as T
}

/** nuke.php 系请求：默认 __output=11 */
export async function nukeRequest<T = unknown>(
  lib: string,
  act: string,
  params: Record<string, string | number | undefined> = {},
  method: 'GET' | 'POST' = 'GET',
  account?: NgaAccount,
): Promise<T> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: lib, __act: act, __output: 11, __inchst: 'UTF8', ...params },
    method,
    undefined,
    account,
  )
  return parseEnvelope<T>(payload)
}

/** thread.php/forum.php/read.php 系请求（thread/read 用 __output=8，forum.php 保持 11） */
export async function phpRequest<T = unknown>(
  path: 'thread.php' | 'forum.php' | 'read.php',
  params: Record<string, string | number | undefined>,
): Promise<T> {
  // 实测（.tmp/probe-gb18030.mjs）：thread.php __output=11 服务端把 GBK 字节错转 UTF-8（mojibake），
  // 1/3/8/9 均为 GBK 字节直出；__output=8 + GB18030 解码可还原正确中文（对齐 Kotlin ResponseInterceptor
  // 的制表符替换 + okhttp 按 Content-Type/GBK 解码行为）。forum.php 11 转义正常，保持不变。
  // read.php 与 thread.php 同为 8（TopicReadApi.md §5 实测；GBK 直出 + 顶层 encode:"GBK"）。
  const output = path === 'forum.php' ? 11 : 8
  const payload = await rawRequest(path, { __output: output, __inchst: 'UTF8', ...params })
  return parseEnvelope<T>(payload)
}

/**
 * 请求任意 PHP 页的 HTML 形态（不带 `__output`，服务端返回 `text/html; charset=GBK`）。
 *
 * 用途：
 * - `read.php` 偶发固定字节截断响应（`00-conventions.md` 9.5，与 `__output` 无关），
 *   JSON 形态解析失败时降级为 HTML 自行解析（用户要求，2026-12-09）；
 * - `nuke.php?func=ucp&uid=<UID>` 用户页 HTML 形态：`[实测]` 2026-12-10
 *   **不受 `__lib=ucp&__act=get` 的频率限制**（30 次连发全 200，单次约 210ms、
 *   约 12KB GBK），逐楼取 IP 属地走它比 JSON 形态稳。
 */
export async function htmlRequest(
  path: string,
  params: Record<string, string | number | undefined>,
): Promise<string> {
  const query = new URLSearchParams()
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && String(v) !== '') query.set(k, String(v))
  }
  const qs = query.toString()
  const url = qs ? `${BASE}/${path}?${qs}` : `${BASE}/${path}`
  const resp = await fetch(url, { headers: { ...accountHeader() } })
  if (resp.status === 503) throw new NgaRateLimitError()
  if (!resp.ok) throw new NgaApiError(`HTTP ${resp.status}`)
  const buf = await resp.arrayBuffer()
  if (buf.byteLength === 0) throw new NgaApiError('空响应')
  // HTML 无 __output 时 Content-Type 为 text/html; charset=GBK → gb18030（无声明同样按 gb18030）
  const ct = resp.headers.get('content-type') ?? ''
  const cs = /charset=([\w-]+)/i.exec(ct)?.[1]?.toLowerCase() ?? ''
  const enc = cs.includes('utf') ? 'utf-8' : 'gb18030'
  return decodeBuffer(buf, enc)
}

/** read.php 的 HTML 形态（降级解析用） */
export async function readPageHtml(
  params: Record<string, string | number | undefined>,
): Promise<string> {
  return htmlRequest('read.php', params)
}

/** thread.php 请求 */
export async function threadRequest<T = unknown>(
  params: Record<string, string | number | undefined>,
): Promise<T> {
  return phpRequest<T>('thread.php', params)
}

/** 表单字段编码：NGA POST 参数作为 form 字段提交 */
export function toFormBody(params: Record<string, string | number | undefined>): string {
  const sp = new URLSearchParams()
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && String(v) !== '') sp.set(k, String(v))
  }
  return sp.toString()
}
