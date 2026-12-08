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
import { useAccountsStore } from '@/stores/accounts'

/**
 * 部署路径形态（与部署用 nginx nga-web.conf 对齐）：
 * - API：`/api-1/...` → nginx 二级转发至远程转发端点（上游 bbs.nga.cn）
 * - 静态资源：`/static/res/...` → img4.nga.cn（Referer=img4，UA 注入）
 * - 头像/附件：`/static/attach/...` → img.nga.cn
 */
const BASE = '/api-1'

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

/** 活跃账号 Cookie 三元组 → nginx 组装用 header 值 */
function accountHeader(): Record<string, string> {
  const store = useAccountsStore()
  const acc = store.active
  if (!acc) return {}
  return {
    'X-Nga-Account': JSON.stringify({ uid: acc.uid, uname: acc.uname, cid: acc.cid }),
  }
}

export async function rawRequest(
  path: string,
  params: Record<string, string | number | undefined>,
  method: 'GET' | 'POST' = 'GET',
  body?: Record<string, string | number | undefined>,
): Promise<unknown> {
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
  if (!resp.ok) throw new NgaApiError(`HTTP ${resp.status}`)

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
    payload = JSON.parse(stripJsVarStore(sanitizeForParse(text)))
  } catch {
    // charset 未声明或声明不可信时尝试另一编码
    const alt = enc === 'utf-8' ? 'gb18030' : 'utf-8'
    try {
      text = decodeBuffer(buf, alt)
      payload = JSON.parse(stripJsVarStore(sanitizeForParse(text)))
    } catch {
      throw new NgaApiError(`非 JSON 响应（前 120 字符）：${text.slice(0, 120)}`)
    }
  }
  return payload
}

/** 按 charset 解码；失败回退 utf-8 */
function decodeBuffer(buf: ArrayBuffer, enc: string): string {
  try {
    return new TextDecoder(enc).decode(buf)
  } catch {
    // 环境无该解码器时回退 utf-8
    return new TextDecoder('utf-8').decode(buf)
  }
}

/** 剥离官方 JS 变量包裹形态：window.script_muti_get_var_store= 前缀与尾分号 */
function stripJsVarStore(text: string): string {
  const m = text.match(/window\.script_muti_get_var_store\s*=\s*([\s\S]*?);?\s*$/)
  return m ? m[1] : text.trim()
}

/** JSON.parse 前处理：真实制表符 → 字面 \t（裸 tab 在严格 JSON 中非法；Kotlin ResponseInterceptor 同款） */
function sanitizeForParse(text: string): string {
  return text.replace(/\t/g, '\\t')
}

/**
 * 解析 nuke.php 系 JSON 响应（__output=11/8/12/14）。
 * 形态优先级：error → code/result 信封 → data 信封 → 原样。
 * error 形态：对象（含 __MESSAGE）或数组（["错误文本"]）。
 */
export function parseEnvelope<T = unknown>(payload: unknown): T {
  const p = payload as EnvelopeCode & EnvelopeData

  if (p && typeof p === 'object' && p.error !== undefined) {
    const err = p.error as { __MESSAGE?: unknown; 0?: unknown } | string | unknown[]
    let msg: string
    if (typeof err === 'string') msg = err
    else if (Array.isArray(err)) msg = String(err[0] ?? JSON.stringify(err))
    else if (err && typeof err === 'object' && err.__MESSAGE !== undefined) {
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
): Promise<T> {
  const payload = await rawRequest('nuke.php', { __lib: lib, __act: act, __output: 11, __inchst: 'UTF8', ...params }, method)
  return parseEnvelope<T>(payload)
}

/** thread.php/forum.php 系请求：__output=8（GBK 字节直出，配合 GB18030 解码修正乱码；forum.php 保持 11） */
export async function phpRequest<T = unknown>(
  path: 'thread.php' | 'forum.php',
  params: Record<string, string | number | undefined>,
): Promise<T> {
  // 实测（.tmp/probe-gb18030.mjs）：thread.php __output=11 服务端把 GBK 字节错转 UTF-8（mojibake），
  // 1/3/8/9 均为 GBK 字节直出；__output=8 + GB18030 解码可还原正确中文（对齐 Kotlin ResponseInterceptor
  // 的制表符替换 + okhttp 按 Content-Type/GBK 解码行为）。forum.php 11 转义正常，保持不变。
  const output = path === 'thread.php' ? 8 : 11
  const payload = await rawRequest(path, { __output: output, __inchst: 'UTF8', ...params })
  return parseEnvelope<T>(payload)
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
