/**
 * HTML 实体反转义
 *
 * NGA 服务端对标题等文本字段做 HTML 实体转义后下发，客户端必须反转义再展示，
 * 否则页面上会出现 `&#39;` 这类字面量。
 *
 * 实测（2026-12-09）：`thread.php?fid=-61285727`（`__output=8`，GB18030 解码）
 * 某行 subject 为
 * `"[新瓜] 鸣潮入阵，TGA 2026&#39;玩家之声奖&#39;第三轮提名名单   "`，
 * 其中 `&#39;` 为单引号 `'` 的数字实体。
 *
 * 语义对齐（两处参考实现等价）：
 * - Kotlin `StrUtils.decode`（`utils/StrUtils.kt:50`）= `unescapeHtml4` + `decodeUnicode`
 * - 前端 ts-nga-local `decode`（`src/network/utils/StrUtils.ts:52`）= `decodeUnicode(unEscape(text))`
 *
 * **两遍解码**（与两处参考实现等价）：
 * 1. 第一遍：命名实体 + 数字实体（十进制/十六进制）
 * 2. 第二遍：仅数字实体（十进制/十六进制）
 *
 * 第二遍不是多余的：服务端对标题做 HTML 转义时，`&` 自身也会被转义，
 * 于是「零宽空格 U+200B」会下发为 `&amp;#8203;`（实测 2026-12-09，fid=463）。
 * 一遍解码只能得到字面量 `&#8203;`，两遍才能还原为真正的零宽空格
 * （Kotlin `unescapeHtml4` → `decodeUnicode`、ts-nga-local `unEscape` → `decodeUnicode`
 * 均为此两段式）。
 *
 * 差异说明：
 * - Kotlin `unescapeHtml4` 基于 HTML4 实体集（不含 `&apos;`，HTML4 无此实体）
 *   且不识别十六进制数字实体；ts-nga-local 走 DOM `innerHTML`（HTML5 实体集，
 *   识别十六进制）。本实现取两者并集：支持 `&apos;` 与 `&#x27;`。
 */

/** HTML 命名实体 → 码点（HTML4 全集 + HTML5 `&apos;`） */
const NAMED_ENTITIES: Record<string, number> = {
  // 基础
  quot: 34, amp: 38, apos: 39, lt: 60, gt: 62,
  // Latin-1
  nbsp: 160, iexcl: 161, cent: 162, pound: 163, curren: 164, yen: 165,
  brvbar: 166, sect: 167, uml: 168, copy: 169, ordf: 170, laquo: 171,
  not: 172, shy: 173, reg: 174, macr: 175, deg: 176, plusmn: 177,
  sup2: 178, sup3: 179, acute: 180, micro: 181, para: 182, middot: 183,
  cedil: 184, sup1: 185, ordm: 186, raquo: 187, frac14: 188, frac12: 189,
  frac34: 190, iquest: 191,
  Agrave: 192, Aacute: 193, Acirc: 194, Atilde: 195, Auml: 196, Aring: 197,
  AElig: 198, Ccedil: 199, Egrave: 200, Eacute: 201, Ecirc: 202, Euml: 203,
  Igrave: 204, Iacute: 205, Icirc: 206, Iuml: 207, ETH: 208, Ntilde: 209,
  Ograve: 210, Oacute: 211, Ocirc: 212, Otilde: 213, Ouml: 214, times: 215,
  Oslash: 216, Ugrave: 217, Uacute: 218, Ucirc: 219, Uuml: 220, Yacute: 221,
  THORN: 222, szlig: 223, agrave: 224, aacute: 225, acirc: 226, atilde: 227,
  auml: 228, aring: 229, aelig: 230, ccedil: 231, egrave: 232, eacute: 233,
  ecirc: 234, euml: 235, igrave: 236, iacute: 237, icirc: 238, iuml: 239,
  eth: 240, ntilde: 241, ograve: 242, oacute: 243, ocirc: 244, otilde: 245,
  ouml: 246, divide: 247, oslash: 248, ugrave: 249, uacute: 250, ucirc: 251,
  uuml: 252, yacute: 253, thorn: 254, yuml: 255,
  // Latin Extended-A / 符号
  OElig: 338, oelig: 339, Scaron: 352, scaron: 353, Yuml: 376, fnof: 402,
  circ: 710, tilde: 732,
  // 特殊空白与标点
  ensp: 8194, emsp: 8195, thinsp: 8201, zwnj: 8204, zwj: 8205, lrm: 8206,
  rlm: 8207, ndash: 8211, mdash: 8212, lsquo: 8216, rsquo: 8217, sbquo: 8218,
  ldquo: 8220, rdquo: 8221, bdquo: 8222, dagger: 8224, Dagger: 8225,
  bull: 8226, hellip: 8230, permil: 8240, prime: 8242, Prime: 8243,
  lsaquo: 8249, rsaquo: 8250, oline: 8254, frasl: 8260, euro: 8364,
  // 字母类符号
  weierp: 8472, image: 8465, real: 8476, trade: 8482, alefsym: 8501,
  // 箭头
  larr: 8592, uarr: 8593, rarr: 8594, darr: 8595, harr: 8596, crarr: 8629,
  lArr: 8656, uArr: 8657, rArr: 8658, dArr: 8659, hArr: 8660,
  // 数学运算符
  forall: 8704, part: 8706, exist: 8707, empty: 8709, nabla: 8711, isin: 8712,
  notin: 8713, ni: 8715, prod: 8719, sum: 8721, minus: 8722, lowast: 8727,
  radic: 8730, prop: 8733, infin: 8734, ang: 8736, and: 8743, or: 8744,
  cap: 8745, cup: 8746, int: 8747, there4: 8756, sim: 8764, cong: 8773,
  asymp: 8776, ne: 8800, equiv: 8801, le: 8804, ge: 8805, sub: 8834, sup: 8835,
  nsub: 8836, sube: 8838, supe: 8839, oplus: 8853, otimes: 8855, perp: 8869,
  sdot: 8901, lceil: 8968, rceil: 8969, lfloor: 8970, rfloor: 8971,
  lang: 9001, rang: 9002,
  // 几何图形
  loz: 9674, spades: 9824, clubs: 9827, hearts: 9829, diams: 9830,
  // 希腊字母
  Alpha: 913, Beta: 914, Gamma: 915, Delta: 916, Epsilon: 917, Zeta: 918,
  Eta: 919, Theta: 920, Iota: 921, Kappa: 922, Lambda: 923, Mu: 924, Nu: 925,
  Xi: 926, Omicron: 927, Pi: 928, Rho: 929, Sigma: 931, Tau: 932, Upsilon: 933,
  Phi: 934, Chi: 935, Psi: 936, Omega: 937,
  alpha: 945, beta: 946, gamma: 947, delta: 948, epsilon: 949, zeta: 950,
  eta: 951, theta: 952, iota: 953, kappa: 954, lambda: 955, mu: 956, nu: 957,
  xi: 958, omicron: 959, pi: 960, rho: 961, sigmaf: 962, sigma: 963, tau: 964,
  upsilon: 965, phi: 966, chi: 967, psi: 968, omega: 969,
  thetasym: 977, upsih: 978, piv: 982,
}

/** 实体匹配：`&#39;` / `&#x27;` / `&amp;` */
const ENTITY_RE = /&(#[xX][0-9a-fA-F]+|#\d+|[a-zA-Z][a-zA-Z0-9]{1,31});/g

/** 仅数字实体的匹配（第二遍用） */
const NUMERIC_ENTITY_RE = /&(#[xX][0-9a-fA-F]+|#\d+);/g

/** 数字实体（十进制 / 十六进制）→ 字符；非法码点返回 null */
function decodeNumericEntity(body: string): string | null {
  const hex = body[0] === 'x' || body[0] === 'X'
  const digits = hex ? body.slice(1) : body
  const code = Number.parseInt(digits, hex ? 16 : 10)
  if (!Number.isFinite(code) || code <= 0 || code > 0x10ffff) return null
  // 代理区码点非法
  if (code >= 0xd800 && code <= 0xdfff) return null
  return String.fromCodePoint(code)
}

/** 解数字实体（非法码点原样保留） */
function decodeNumericOnly(text: string): string {
  return text.replace(NUMERIC_ENTITY_RE, (match, body: string) => {
    const decoded = decodeNumericEntity(body.slice(1))
    return decoded ?? match
  })
}

/**
 * 反转义 HTML 实体（两遍：命名+数字 → 数字）。
 *
 * - 命名实体（`&amp;` `&quot;` `&nbsp;` …）与数字实体（`&#39;` `&#x27;`）均支持
 * - 未知实体原样保留（不吞、不报错）
 * - 非字符串入参原样返回
 */
export function decodeHtmlEntities(text?: string | null): string {
  if (typeof text !== 'string' || text.indexOf('&') < 0) return text ?? ''
  const once = text.replace(ENTITY_RE, (match, body: string) => {
    if (body[0] === '#') {
      const decoded = decodeNumericEntity(body.slice(1))
      return decoded ?? match
    }
    const cp = NAMED_ENTITIES[body]
    return cp === undefined ? match : String.fromCodePoint(cp)
  })
  // 第二遍：仅数字实体（还原服务端二次转义，如 `&amp;#8203;` → 零宽空格）
  return once.indexOf('&#') >= 0 ? decodeNumericOnly(once) : once
}

/**
 * 解码 `\uXXXX` JS Unicode 转义（只处理合法十六进制四位，含大小写）。
 *
 * 语义对齐：Kotlin `StrUtils.decode` 与 ts-nga-local `decode` 均在 HTML 实体
 * 反转义之后执行 `decodeUnicode`；NGA 下发文本中偶见 `\uXXXX` 形态（如表情 alt、
 * 用户名），BBCode 正文渲染前需一并还原。未匹配的 `\u` 原样保留。
 */
export function decodeUnicodeEscapes(text?: string | null): string {
  if (typeof text !== 'string' || !text.includes('\\u')) return text ?? ''
  return text.replace(/\\u([0-9a-fA-F]{4})/g, (match, hex: string) => {
    const code = Number.parseInt(hex, 16)
    if (!Number.isFinite(code) || code <= 0 || code > 0x10ffff) return match
    if (code >= 0xd800 && code <= 0xdfff) return match
    return String.fromCodePoint(code)
  })
}

/**
 * 两段式文本解码（与 Kotlin/ts-nga-local 的 `decode` 等价）：
 * 先 HTML 实体反转义，再 `\uXXXX` 还原。用于正文/标题/用户名等文本字段。
 */
export function decodeNgaText(text?: string | null): string {
  return decodeUnicodeEscapes(decodeHtmlEntities(text))
}

/**
 * 净化 HTML 片段（无 `__output` 降级解析用）。
 *
 * 来源是官方渲染后的楼层正文（`postcontent<lou>` 的 innerHTML）。浏览器
 * `DOMParser` 解析时 `<script>` 不执行，但回填 `v-html` 前仍需显式移除：
 * - `<script>` 标签及其内容
 * - `on*` 事件属性
 * - `javascript:` 伪协议链接
 * 其余标签/属性保留（官方正文为白名单内 HTML）。
 */
export function stripUnsafeHtml(html: string): string {
  if (!html) return ''
  return html
    .replace(/<script\b[^>]*>[\s\S]*?<\/script\s*>/gi, '')
    .replace(/\son\w+\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)/gi, '')
    .replace(/javascript\s*:/gi, '')
    .replace(/<script\b[^>]*\/?>/gi, '')
}
