/**
 * Base64 工具（UTF-8 文本 ↔ Base64）。
 *
 * 两个「解码」口径分开：
 * - `decodeBase64Strict`：正文选区「解码」菜单的判定，要求足够长、标准字符集、
 *   合法 UTF-8 且不含控制字符，避免把普通英文/数字误判为 Base64；
 * - `decodeBase64Loose`：Base64 转换器页的手动解码，只要符合标准 Base64 语法就解码
 *   （UTF-8 解码失败时用替换字符兜底，与旧的解码器一致）。
 */

/** 严格判定门槛：过短的内容不可能是“有意义的 Base64 文本” */
const STRICT_MIN_LENGTH = 8

function toBase64Bytes(text: string): string {
  const bytes = new TextEncoder().encode(text)
  let binary = ''
  for (const b of bytes) binary += String.fromCharCode(b)
  return btoa(binary)
}

/** 文本 → Base64（UTF-8 字节，支持中文/emoji） */
export function encodeBase64(text: string): string {
  return toBase64Bytes(text)
}

function compactBase64Input(input: string): string {
  return input.replace(/\s+/g, '')
}

const BASE64_RE = /^[A-Za-z0-9+/]*={0,2}$/

/** 去除空白后是否是标准 Base64 语法（允许省略尾部 padding） */
function normalizeBase64(input: string): string | null {
  const compact = compactBase64Input(input)
  if (!compact || compact.length % 4 === 1) return null
  if (!BASE64_RE.test(compact)) return null
  return compact.length % 4 === 0 ? compact : compact + '='.repeat(4 - (compact.length % 4))
}

/**
 * 严格解码：去空白后要求长度 ≥8、4 的倍数、标准字符集、严格 UTF-8
 * 且结果不含控制字符（换行/制表除外）；否则返回 null。
 */
export function decodeBase64Strict(input: string): string | null {
  const compact = compactBase64Input(input)
  if (compact.length < STRICT_MIN_LENGTH || compact.length % 4 !== 0) return null
  if (!BASE64_RE.test(compact)) return null
  let bytes: Uint8Array
  try {
    const binary = atob(compact)
    bytes = new Uint8Array(binary.length)
    for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i)
  } catch {
    return null
  }
  let decoded: string
  try {
    decoded = new TextDecoder('utf-8', { fatal: true }).decode(bytes)
  } catch {
    return null
  }
  if (!decoded) return null
  for (const ch of decoded) {
    const cp = ch.codePointAt(0) ?? 0
    if (cp < 0x20 && cp !== 0x0a && cp !== 0x0d && cp !== 0x09) return null
    if (cp === 0x7f) return null
  }
  return decoded
}

export function isBase64Decodable(input: string): boolean {
  return decodeBase64Strict(input) !== null
}

/** 宽松解码（Base64 转换器用）：语法合法即可，文本解码失败用替换字符兜底 */
export function decodeBase64Loose(input: string): string | null {
  const normalized = normalizeBase64(input)
  if (!normalized) return null
  try {
    const binary = atob(normalized)
    const bytes = new Uint8Array(binary.length)
    for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i)
    return new TextDecoder('utf-8', { fatal: false }).decode(bytes)
  } catch {
    return null
  }
}

/** 编码并套用 NGA BBCode 模板：`[quote][collapse=Base64]密文[/collapse][/quote]` */
export function base64Bbcode(cipher: string): string {
  return `[quote][collapse=Base64]${cipher}[/collapse][/quote]`
}