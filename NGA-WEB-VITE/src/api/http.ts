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

const BASE = '/nga'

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

async function rawRequest(
  path: string,
  params: Record<string, string | number | undefined>,
  method: 'GET' | 'POST' = 'GET',
): Promise<unknown> {
  const query = new URLSearchParams()
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && String(v) !== '') query.set(k, String(v))
  }
  const qs = query.toString()
  const url = qs ? `${BASE}/${path}?${qs}` : `${BASE}/${path}`

  const resp = await fetch(url, {
    method,
    headers: { ...accountHeader() },
  })

  if (resp.status === 503) throw new NgaRateLimitError()
  if (!resp.ok) throw new NgaApiError(`HTTP ${resp.status}`)

  const text = await resp.text()
  if (!text.trim()) throw new NgaApiError('空响应（可能为该端点不支持的输出模式）')

  try {
    return JSON.parse(text) as unknown
  } catch {
    throw new NgaApiError(`非 JSON 响应（前 120 字符）：${text.slice(0, 120)}`)
  }
}

/**
 * 解析 nuke.php 系 JSON 响应（__output=11/8/12/14）。
 * 形态优先级：error → code/result 信封 → data 信封 → 原样。
 */
export function parseEnvelope<T = unknown>(payload: unknown): T {
  const p = payload as EnvelopeCode & EnvelopeData

  if (p && typeof p === 'object' && p.error !== undefined) {
    const msg =
      (p.error && typeof p.error === 'object' && p.error.__MESSAGE) ||
      String(JSON.stringify(p.error))
    throw new NgaApiError(String(msg))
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

/** thread.php/forum.php 系请求：__output=11（实测有效，data+time；不传则返回完整 HTML 页面） */
export async function phpRequest<T = unknown>(
  path: 'thread.php' | 'forum.php',
  params: Record<string, string | number | undefined>,
): Promise<T> {
  const payload = await rawRequest(path, { __output: 11, __inchst: 'UTF8', ...params })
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
