/**
 * 回复模板 / 引用模板头识别（对齐 Android JPC `ui/bbcode/QuoteTemplateHeader.kt`）。
 *
 * 识别 quote 开头的模板头，供渲染层把模板改画成「回复按钮 + 加号 + 被回复人 + 时间」
 * 的特殊头部行，而不是把 `Post by …` 当普通正文渲染。
 *
 * 支持的模板形态（均来自线上真实回复）：
 * 1. 引用：`[quote][pid=pid,tid,1]Reply[/pid] [b]Post by [uid=…]名字[/uid] (时间):[/b]<br/><br/>正文[/quote]`
 * 2. 回复归一后：`[quote][b]Reply to [pid=…]Reply[/pid] Post by [uid=…]名字[/uid] (时间)[/b][/quote]`
 * 3. 没有 `[pid]` 的降级形态：`[quote][b]Post by [uid=…]名字[/uid] 时间:[/b]正文[/quote]`
 *
 * 判定必须同时满足：开头（可选一个 pid/tid）是 bold 节点、含 `Post by`、含合法时间，
 * 避免把引用正文里普通的加粗句子误判成模板。
 */

import { anonymousNameOf } from '@/utils/anonymous'
import type { BbscodeNode, TagNode } from './types'

export type QuoteTemplateKind = 'reply' | 'quote'

/** 模板头里的链接目标：`[pid]`（楼层）或 `[tid]`（主题）。 */
export type QuoteTemplateAction =
  | { kind: 'floor'; pid: number; tid: number | null }
  | { kind: 'topic'; tid: number }

/** 楼层目标；仅 `pid` 形态存在，有它才显示 `+` 按钮。 */
export interface QuoteTemplateFloor {
  pid: number
  tid: number | null
}

export interface QuoteTemplateHeader {
  kind: QuoteTemplateKind
  action: QuoteTemplateAction | null
  floor: QuoteTemplateFloor | null
  /** 被回复人的数字 uid（匿名/无效 uid 为 null，此时名字不可点）。 */
  uid: number | null
  /** 被回复人显示名（已去掉 `[uid]` 标签、匿名串已归一）。 */
  userName: string
  /** 从模板头里按 `yyyy-MM-dd HH:mm` 匹配出的时间（不含前后括号）。 */
  time: string
  /** 模板头之后、已去掉开头空白/换行的正文节点。 */
  body: BbscodeNode[]
}

/**
 * 时间格式固定 `yyyy-MM-dd HH:mm`（两位月日时分）；前后有没有 `()` / `（）` 都不影响匹配，
 * 渲染时只取匹配到的这一段，括号不会带进界面。
 */
const TEMPLATE_TIME = /\d{4}-\d{2}-\d{2} \d{2}:\d{2}/

const NEGATIVE_UID = /^-\d+$/
const ANONYMOUS_PREFIX = '#anony_'

function isTag(node: BbscodeNode | undefined, name?: string): node is TagNode {
  return !!node && node.type === 'tag' && (name === undefined || node.name === name)
}

function isIgnorableGap(node: BbscodeNode): boolean {
  if (node.type === 'newline') return true
  if (node.type === 'text') return node.content.trim() === ''
  return false
}

function flattenNodesText(nodes: BbscodeNode[]): string {
  let out = ''
  for (const node of nodes) {
    if (node.type === 'text') out += node.content
    else if (node.type === 'newline') out += '\n'
    else out += flattenNodesText(node.children)
  }
  return out
}

function tagValue(tag: TagNode): string {
  return (tag.params.value ?? '').trim()
}

function tagInnerText(tag: TagNode): string {
  return flattenNodesText(tag.children)
}

/** `[pid=pid]` / `[pid=pid,tid]` / `[pid=pid,tid,page]`：第一段是 pid，第二段是 tid。 */
function floorOf(tag: TagNode): QuoteTemplateFloor | null {
  const raw = (tagValue(tag) || tagInnerText(tag)).trim()
  if (!raw) return null
  const parts = raw.split(',').map((s) => Number(s.trim()))
  const pid = parts[0]
  if (!Number.isFinite(pid) || pid <= 0) return null
  const tid = parts[1]
  return { pid, tid: Number.isFinite(tid) && tid > 0 ? tid : null }
}

function topicOf(tag: TagNode): { kind: 'topic'; tid: number } | null {
  const raw = (tagValue(tag) || tagInnerText(tag)).trim()
  const tid = Number(raw)
  if (!Number.isFinite(tid) || tid <= 0) return null
  return { kind: 'topic', tid }
}

function isAnonymousUidValue(raw: string): boolean {
  return raw.startsWith(ANONYMOUS_PREFIX) || NEGATIVE_UID.test(raw)
}

function uidOfTag(tag: TagNode | undefined): number | null {
  if (!tag) return null
  const raw = tagValue(tag) || tagInnerText(tag).trim()
  if (!raw || isAnonymousUidValue(raw)) return null
  const uid = Number(raw)
  return Number.isFinite(uid) && uid > 0 ? uid : null
}

/** 匿名 `[uid]` 的展示名；不是匿名 uid 返回 null。 */
function anonymousDisplayOf(tag: TagNode): string | null {
  if (tag.name !== 'uid') return null
  const raw = tagValue(tag) || tagInnerText(tag).trim()
  if (!raw || !isAnonymousUidValue(raw)) return null
  return anonymousNameOf(raw) ?? (tagInnerText(tag).trim() || raw)
}

function trimTemplateName(s: string): string {
  return s.replace(/^[()（）:： \u3000]+|[()（）:： \u3000]+$/g, '').trim()
}

/** 在扁平文本坐标 `timeStart` 之前查找第一个指定标签（只扫描模板头前缀，不越过时间）。 */
function firstTagNamedBefore(
  nodes: BbscodeNode[],
  name: string,
  timeStart: number,
): TagNode | null {
  let pos = 0
  function walk(list: BbscodeNode[]): TagNode | null {
    for (const node of list) {
      if (pos > timeStart) return null
      if (node.type === 'text') {
        pos += node.content.length
      } else if (node.type === 'newline') {
        pos += 1
      } else {
        if (node.name === name) return node
        const found = walk(node.children)
        if (found) return found
      }
    }
    return null
  }
  return walk(nodes)
}

/** 模板头里取链接：`pid` 优先（Floor），没有再看 `tid`（Topic）。 */
function firstLinkBefore(nodes: BbscodeNode[], timeStart: number): QuoteTemplateAction | null {
  const pidTag = firstTagNamedBefore(nodes, 'pid', timeStart)
  if (pidTag && pidTag.name === 'pid') {
    const floor = floorOf(pidTag)
    if (floor) return { kind: 'floor', pid: floor.pid, tid: floor.tid }
  }
  const tidTag = firstTagNamedBefore(nodes, 'tid', timeStart)
  if (tidTag && tidTag.name === 'tid') {
    const topic = topicOf(tidTag)
    if (topic) return topic
  }
  return null
}

/** `[uid]` 标签内只取到标签结束为止；即便标签内误包了时间，也在时间前截断。 */
function uidDisplayName(uidTag: TagNode, time: string): string {
  const anon = anonymousDisplayOf(uidTag)
  if (anon != null) return anon
  const inner = trimTemplateName(tagInnerText(uidTag).split(time)[0] ?? '')
  if (inner) return inner
  return trimTemplateName((tagInnerText(uidTag) || tagValue(uidTag)).split(time)[0] ?? '')
}

/** 没有 `[uid]` 标签（例如匿名模板已被归一成纯文本）时，从 `Post by … 时间` 里截名字。 */
function nameBeforeTime(headerText: string, postByIdx: number, time: string): string {
  const afterPostBy = headerText.substring(postByIdx + 'post by'.length)
  const beforeTime = afterPostBy.includes(time) ? afterPostBy.split(time)[0] : afterPostBy
  return trimTemplateName(beforeTime)
}

/**
 * 识别 quote 开头的回复/引用模板头；不是模板返回 null（走普通引用块渲染）。
 */
export function extractQuoteTemplateHeader(nodes: BbscodeNode[]): QuoteTemplateHeader | null {
  let idx = 0
  while (idx < nodes.length && isIgnorableGap(nodes[idx])) idx++

  // 引用模板的 pid 在 bold 外面的同级：`[pid=…]Reply[/pid] [b]Post by …[/b]`
  let action: QuoteTemplateAction | null = null
  const first = nodes[idx]
  if (isTag(first) && (first.name === 'pid' || first.name === 'tid')) {
    const leading =
      first.name === 'pid'
        ? (() => {
            const floor = floorOf(first)
            return floor ? ({ kind: 'floor', pid: floor.pid, tid: floor.tid } as const) : null
          })()
        : topicOf(first)
    if (leading) {
      action = leading
      idx++
      while (idx < nodes.length && isIgnorableGap(nodes[idx])) idx++
    }
  }

  const bold = nodes[idx]
  if (!isTag(bold, 'bold')) return null
  const headerText = flattenNodesText(bold.children)
  const lower = headerText.toLowerCase()
  const postByIdx = lower.indexOf('post by')
  if (postByIdx < 0) return null
  const timeMatch = TEMPLATE_TIME.exec(headerText)
  if (!timeMatch) return null
  const time = timeMatch[0]
  const timeStart = timeMatch.index

  // 回复模板：pid/tid 嵌在 bold 里；引用模板通常已经在上面取到。
  // 只在时间之前找模板头内的链接，避免把后面正文（或未闭合 bold）里的链接误认成模板头。
  if (action == null) action = firstLinkBefore(bold.children, timeStart)

  // 用户链接只认到 [uid] 标签为止：只取时间之前、模板头内的第一个 uid 标签，
  // 不把时间或 [uid] 之后的正文卷进用户链接。
  const uidTag = firstTagNamedBefore(bold.children, 'uid', timeStart) ?? undefined
  const uid = uidOfTag(uidTag)
  let userName = uidTag ? uidDisplayName(uidTag, time) : ''
  if (!userName) userName = nameBeforeTime(headerText, postByIdx, time)
  if (!userName) return null

  const isReply = lower.includes('reply to')
  let bodyStart = idx + 1
  while (bodyStart < nodes.length && isIgnorableGap(nodes[bodyStart])) bodyStart++
  const body = nodes.slice(bodyStart)

  const floor = action && action.kind === 'floor' ? { pid: action.pid, tid: action.tid } : null
  return {
    kind: isReply ? 'reply' : 'quote',
    action,
    floor,
    uid,
    userName,
    time,
    body,
  }
}