/**
 * 本地屏蔽匹配（关键词 / 屏蔽用户）
 *
 * NGA 服务端只保存 `ucp get_block_word` 的两行配置（第二行关键词、第三行屏蔽用户），
 * **不提供实质过滤**：网页端列表、楼层照常下发。因此过滤在前端展示层做：
 * 数据保持完整，只把命中项折叠成占位（楼层号、分页、只看模式都不受影响）。
 *
 * 规则的 token 形态与官方配置一致（空格分隔，见 `SettingsView` 的解析）：
 * - 关键词行：`菠菜 剧透`（单个 token 内不含空格）
 * - 用户行：`12345/某用户`、`某用户`、`12345`
 *
 * 匿名楼（`authorid < 0` / `#anony_…`）不参与用户屏蔽：昵称是 hex 派生的临时名，
 * 拿来当黑名单既不稳定也会误伤同名桶。
 */

export type BlockField = 'subject' | 'content' | 'author'

export interface BlockHit {
  kind: 'keyword' | 'user'
  /** 命中的规则原文（关键词或用户 token） */
  value: string
  field: BlockField
}

export interface CompiledRules {
  enabled: boolean
  keywords: string[]
  /** 屏蔽用户的 uid（字符串化，便于与各种来源比对） */
  uids: Set<string>
  /** 屏蔽用户的用户名（小写归一） */
  names: Set<string>
}

const ZERO_WIDTH = /[\u200b-\u200f\u2060\ufeff]/g
const BBCODE_TAG = /\[[^\[\]]{0,200}\]/g

/**
 * 归一化：NFKC（全角转半角）+ 去零宽字符 + 空白压缩 + 小写
 *
 * 入参按 unknown 兜底：服务端偶发把文本字段给成数字（实测 thread.php?__output=8
 * 的 `__T[].author` 出现纯数字），直接 `.normalize` 会抛错把整张列表渲染打断。
 */
export function normalizeText(input?: unknown): string {
  if (!input) return ''
  const text = typeof input === 'string' ? input : String(input)
  return text.normalize('NFKC').replace(ZERO_WIDTH, '').replace(/\s+/g, ' ').trim().toLowerCase()
}

/**
 * BBCode → 纯文本（只用于关键词二次匹配）
 *
 * 同时匹配原文与去标签文本是有意的：`[b]敏[/b]感` 这类插标签的写法在原文里没有连续
 * 的「敏感」，只看其一都会漏。
 */
export function stripBbcode(text?: unknown): string {
  if (!text) return ''
  return (typeof text === 'string' ? text : String(text)).replace(BBCODE_TAG, '')
}

export function compileRules(keywords: string, users: string, enabled = true): CompiledRules {
  const kws = keywords.split(/\s+/).filter(Boolean)
  const uids = new Set<string>()
  const names = new Set<string>()
  for (const raw of users.split(/\s+/).filter(Boolean)) {
    const slash = raw.indexOf('/')
    if (slash > 0 && /^\d+$/.test(raw.slice(0, slash))) {
      uids.add(raw.slice(0, slash))
      const name = raw.slice(slash + 1)
      if (name) names.add(normalizeText(name))
      continue
    }
    if (/^\d+$/.test(raw)) uids.add(raw)
    else names.add(normalizeText(raw))
  }
  return { enabled, keywords: kws, uids, names }
}

export const EMPTY_RULES: CompiledRules = compileRules('', '')

/** 关键词命中：先原文、再去标签文本（同一关键词只记一次） */
export function matchKeywords(text: string | undefined, rules: CompiledRules, field: BlockField): BlockHit[] {
  if (!rules.enabled || !rules.keywords.length) return []
  const raw = normalizeText(text)
  const plain = raw === '' ? '' : normalizeText(stripBbcode(text))
  const hits: BlockHit[] = []
  for (const kw of rules.keywords) {
    const needle = normalizeText(kw)
    if (!needle) continue
    if (raw.includes(needle) || (plain && plain.includes(needle))) hits.push({ kind: 'keyword', value: kw, field })
  }
  return hits
}

/** 作者命中：uid 精确；用户名按归一化精确。匿名作者直接放行 */
export function matchAuthor(
  authorid: number | undefined,
  author: string | undefined,
  rules: CompiledRules,
): BlockHit[] {
  if (!rules.enabled) return []
  if ((!rules.uids.size && !rules.names.size) || authorid == null) return []
  if (authorid < 0) return []
  // uid 先判：楼层数据通常只有 authorid、没有作者名，不能因为缺名字就跳过
  const uidKey = String(authorid)
  if (rules.uids.has(uidKey)) return [{ kind: 'user', value: uidKey, field: 'author' }]
  const name = normalizeText(author)
  if (!name || name.startsWith('#anony_')) return []
  for (const n of rules.names) {
    if (n === name) return [{ kind: 'user', value: n, field: 'author' }]
  }
  return []
}

/** 占位条文案：`标题含关键词「xx」` / `作者在屏蔽名单` / `等 N 条规则` */
export function describeHits(hits: BlockHit[]): string {
  const first = hits[0]
  if (!first) return '已屏蔽'
  const label =
    first.kind === 'user'
      ? '作者在屏蔽名单'
      : first.field === 'subject'
        ? `标题含关键词「${first.value}」`
        : first.field === 'content'
          ? `正文含关键词「${first.value}」`
          : `含关键词「${first.value}」`
  return hits.length > 1 ? `${label} 等 ${hits.length} 条规则` : label
}
