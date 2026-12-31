/**
 * 版面「发布主题所需声望门槛」数据与缓存（契约见 `00-conventions.md` §9.69、`TopicListApi.md` §7）。
 *
 * - 基线：仓库 `NGA-WEB-API/data/forum-privilege.json`（每周 GitHub Actions 扫描全部版面
 *   `view_privilege` 同步），构建时随前端打包作为初始/兜底数据；
 * - 覆盖层：打开权限弹窗加载成功时解析「可以发布主题」段，增量写入 localStorage，
 *   与基线合并读取（同 fid 覆盖层优先，空数组也会覆盖基线）；
 * - 存储压缩：覆盖层 JSON 经 `CompressionStream('gzip')` 压缩后以 `gz:` + base64 保存，
 *   浏览器不支持压缩时退化为 `raw:` + 原文；
 * - 解析口径两端一致：只取标题包含「可以发布主题」的分段，条件语法
 *   ``声望`名称(kind)`不少于门槛``，支持 AND 多条件、负数门槛，「大于 / 超过」映射为门槛 + 1；
 *   `用户xxx(uid)的声望` 为 uid 派生个人声望名，不写入种类名缓存。
 */
import baselineJson from '../../../NGA-WEB-API/data/forum-privilege.json'
import { decodeHtmlEntities } from './html'

export interface ForumReputationRequirement {
  kind: number
  threshold: number
}

/** 声望种类关联的版面入口（反查自有效发布主题门槛，名称缺失时兜底 `版面 #fid`）。 */
export interface ForumReputationForumRef {
  fid: number
  name: string
}

export type ForumReputationKindNames = Record<number, string>

export interface ForumReputationObservation {
  requirements: ForumReputationRequirement[]
  kindNames: ForumReputationKindNames
}

interface CacheState {
  kinds: Map<number, string>
  forums: Map<number, ForumReputationRequirement[]>
}

const OVERLAY_KEY = 'nga-next:forum-reputation-cache'
const INT_RE = /^[+-]?\d+$/
const DERIVED_NAME_RE = /^用户.*\((\d+)\)的声望$/
const NAME_WITH_ID_RE = /^(.*)\((-?\d+)\)\s*$/
const REQUIREMENT_RE = /`([^`]*)`\s*(不少于|不低于|大于等于|大于|超过|≥|>=)\s*(-?\d+)/g
const GZIP_PREFIX = 'gz:'
const RAW_PREFIX = 'raw:'

/** 负 kind 对应的 uid（uid 派生个人声望名）；非负返回 undefined。 */
export function derivedReputationUid(kind: number): number | undefined {
  if (!Number.isSafeInteger(kind) || kind >= 0) return undefined
  const uid = -kind
  return uid > 0 ? uid : undefined
}

/** 判定 `kind -> name` 是否是 uid 派生个人声望名（kind<0 且名称里的 uid 等于 -kind）。 */
export function isUidDerivedReputationName(kind: number, name: string): boolean {
  const uid = derivedReputationUid(kind)
  if (uid === undefined) return false
  const match = DERIVED_NAME_RE.exec(name.trim())
  if (!match) return false
  return Number(match[1]) === uid
}

/** 按 uid 派生格式拼接个人声望名：`用户{username}({uid})的声望`。 */
export function uidDerivedReputationName(kind: number, username: string): string | undefined {
  const uid = derivedReputationUid(kind)
  const trimmed = username.trim()
  if (uid === undefined || !trimmed) return undefined
  return `用户${trimmed}(${uid})的声望`
}

// ---------- 基线数据（随包 JSON） ----------

const baselineKinds = new Map<number, string>()
const baselineForums = new Map<number, ForumReputationRequirement[]>()
const baselineForumNames = new Map<number, string>()

function normalizeRequirement(raw: unknown): ForumReputationRequirement | undefined {
  // 基线 / 覆盖层 JSON 用 `[kind, threshold]` 紧凑数组；内存里的观察结果用对象
  if (raw && typeof raw === 'object' && !Array.isArray(raw)) {
    const obj = raw as { kind?: unknown; threshold?: unknown }
    const kind = Number(obj.kind)
    const threshold = Number(obj.threshold)
    if (!Number.isSafeInteger(kind) || !Number.isSafeInteger(threshold)) return undefined
    return { kind, threshold }
  }
  if (!Array.isArray(raw) || raw.length < 2) return undefined
  const kind = Number(raw[0])
  const threshold = Number(raw[1])
  if (!Number.isSafeInteger(kind) || !Number.isSafeInteger(threshold)) return undefined
  return { kind, threshold }
}

function normalizeRequirements(raw: unknown): ForumReputationRequirement[] {
  if (!Array.isArray(raw)) return []
  const out: ForumReputationRequirement[] = []
  const seen = new Set<string>()
  for (const item of raw) {
    const req = normalizeRequirement(item)
    if (!req) continue
    const key = `${req.kind}:${req.threshold}`
    if (seen.has(key)) continue
    seen.add(key)
    out.push(req)
  }
  return out
}

function loadBaseline(data: unknown): void {
  if (!data || typeof data !== 'object' || Array.isArray(data)) return
  const root = data as Record<string, unknown>
  const kinds = root.kinds
  if (kinds && typeof kinds === 'object' && !Array.isArray(kinds)) {
    for (const [rawKind, rawName] of Object.entries(kinds as Record<string, unknown>)) {
      if (!INT_RE.test(rawKind.trim()) || typeof rawName !== 'string') continue
      const kind = Number(rawKind)
      const name = rawName.trim()
      if (!Number.isSafeInteger(kind) || !name) continue
      if (isUidDerivedReputationName(kind, name)) continue
      baselineKinds.set(kind, name)
    }
  }
  const forums = root.forums
  if (forums && typeof forums === 'object' && !Array.isArray(forums)) {
    for (const [rawFid, rawReqs] of Object.entries(forums as Record<string, unknown>)) {
      if (!INT_RE.test(rawFid.trim())) continue
      const fid = Number(rawFid)
      if (!Number.isSafeInteger(fid) || fid === 0) continue
      baselineForums.set(fid, normalizeRequirements(rawReqs))
    }
  }
  const forumNames = root.forumNames
  if (forumNames && typeof forumNames === 'object' && !Array.isArray(forumNames)) {
    for (const [rawFid, rawName] of Object.entries(forumNames as Record<string, unknown>)) {
      if (!INT_RE.test(rawFid.trim()) || typeof rawName !== 'string') continue
      const fid = Number(rawFid)
      const name = rawName.trim()
      if (!Number.isSafeInteger(fid) || fid === 0 || !name) continue
      baselineForumNames.set(fid, name)
    }
  }
}

loadBaseline(baselineJson)

/** 基线里的声望种类名（`forum-privilege.json` 的 `kinds`）。 */
export function baselineKindName(kind: number): string | undefined {
  return baselineKinds.get(kind)
}

/** 同步读取版面发布主题声望门槛（覆盖层需先 await ensureForumReputationCacheReady）。 */
export function getForumReputationRequirements(fid: number): ForumReputationRequirement[] | undefined {
  const observed = state?.forums.get(fid)
  if (observed) return observed
  return baselineForums.get(fid)
}

let reverseIndex: Map<number, ForumReputationForumRef[]> | null = null

function invalidateReverseIndex(): void {
  reverseIndex = null
}

function buildReverseIndex(): Map<number, ForumReputationForumRef[]> {
  const fids = new Set<number>(baselineForums.keys())
  if (state) {
    for (const fid of state.forums.keys()) fids.add(fid)
  }
  const kindToFids = new Map<number, Set<number>>()
  for (const fid of Array.from(fids).sort((a, b) => a - b)) {
    const reqs = state?.forums.get(fid) ?? baselineForums.get(fid) ?? []
    for (const req of reqs) {
      let set = kindToFids.get(req.kind)
      if (!set) {
        set = new Set<number>()
        kindToFids.set(req.kind, set)
      }
      set.add(fid)
    }
  }
  const index = new Map<number, ForumReputationForumRef[]>()
  for (const [kind, fidSet] of kindToFids) {
    index.set(
      kind,
      Array.from(fidSet)
        .sort((a, b) => a - b)
        .map((fid) => ({
          fid,
          name: baselineForumNames.get(fid) || `版面 #${fid}`,
        })),
    )
  }
  return index
}

/**
 * 按声望种类反查涉及的版面（覆盖层优先、基线兜底的有效门槛）。
 * 覆盖层需先 await ensureForumReputationCacheReady；无关联版面返回空数组。
 */
export function getForumsByReputationKind(kind: number): ForumReputationForumRef[] {
  if (!reverseIndex) reverseIndex = buildReverseIndex()
  return reverseIndex.get(kind) ?? []
}

// ---------- `view_privilege` 解析 ----------

function stripHtmlToText(raw: string): string {
  const withBreaks = raw.replace(/<br\s*\/?>/gi, '\n')
  const noTags = withBreaks.replace(/<[^>]*>/g, '')
  return decodeHtmlEntities(decodeHtmlEntities(noTags))
}

function collectSection(
  text: string,
  isTopicSection: boolean,
  kindNames: ForumReputationKindNames,
  requirements: ForumReputationRequirement[],
  seen: Set<string>,
): void {
  REQUIREMENT_RE.lastIndex = 0
  let match: RegExpExecArray | null
  while ((match = REQUIREMENT_RE.exec(text))) {
    const rawName = match[1].trim()
    const operator = match[2]
    const idMatch = NAME_WITH_ID_RE.exec(rawName)
    if (!idMatch) continue
    const name = idMatch[1].trim()
    const kind = Number(idMatch[2])
    const rawThreshold = Number(match[3])
    if (!Number.isSafeInteger(kind) || !Number.isSafeInteger(rawThreshold)) continue
    if (name && !isUidDerivedReputationName(kind, name) && !(kind in kindNames)) {
      kindNames[kind] = name
    }
    if (!isTopicSection) continue
    const threshold = operator === '大于' || operator === '超过' ? rawThreshold + 1 : rawThreshold
    if (!Number.isSafeInteger(threshold)) continue
    const key = `${kind}:${threshold}`
    if (seen.has(key)) continue
    seen.add(key)
    requirements.push({ kind, threshold })
  }
}

/** 从 `view_privilege` HTML 中提取发布主题声望门槛与观察到的种类名。 */
export function parseForumReputationFromHtml(html: string): ForumReputationObservation {
  const kindNames: ForumReputationKindNames = {}
  const requirements: ForumReputationRequirement[] = []
  const seen = new Set<string>()
  if (typeof html !== 'string' || !html) return { requirements, kindNames }

  const h4Re = /<h4\b[^>]*>([\s\S]*?)<\/h4>/gi
  const matches = Array.from(html.matchAll(h4Re))
  if (!matches.length) {
    collectSection(stripHtmlToText(html), false, kindNames, requirements, seen)
    return { requirements, kindNames }
  }
  matches.forEach((match, index) => {
    const title = stripHtmlToText(match[1]).trim()
    const bodyStart = (match.index ?? 0) + match[0].length
    const bodyEnd = index + 1 < matches.length ? (matches[index + 1].index ?? html.length) : html.length
    const body = stripHtmlToText(html.slice(bodyStart, bodyEnd))
    collectSection(body, title.includes('可以发布主题'), kindNames, requirements, seen)
  })
  return { requirements, kindNames }
}

// ---------- 覆盖层存储（gzip + base64） ----------

let state: CacheState | null = null
let loadingPromise: Promise<CacheState> | null = null
let writeChain: Promise<void> = Promise.resolve()

function bytesToBase64(bytes: Uint8Array): string {
  let binary = ''
  const chunk = 0x8000
  for (let i = 0; i < bytes.length; i += chunk) {
    binary += String.fromCharCode(...bytes.subarray(i, i + chunk))
  }
  return btoa(binary)
}

function base64ToBytes(text: string): Uint8Array {
  const binary = atob(text)
  const bytes = new Uint8Array(binary.length)
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i)
  return bytes
}

async function encodeStored(text: string): Promise<string> {
  const CompressionStreamCtor = (globalThis as unknown as { CompressionStream?: new (format: string) => unknown })
    .CompressionStream
  if (typeof CompressionStreamCtor !== 'function') return RAW_PREFIX + text
  try {
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    const stream: any = new CompressionStreamCtor('gzip')
    // 先开始读取输出流，避免写入超过内部缓冲时 write 与读取互相等待
    const outputPromise = new Response(stream.readable).arrayBuffer()
    const writer = stream.writable.getWriter()
    await writer.write(new TextEncoder().encode(text))
    await writer.close()
    const buffer = await outputPromise
    return GZIP_PREFIX + bytesToBase64(new Uint8Array(buffer))
  } catch {
    return RAW_PREFIX + text
  }
}

async function decodeStored(raw: string): Promise<string | null> {
  if (raw.startsWith(RAW_PREFIX)) return raw.slice(RAW_PREFIX.length)
  if (!raw.startsWith(GZIP_PREFIX)) return null
  const DecompressionStreamCtor = (
    globalThis as unknown as { DecompressionStream?: new (format: string) => unknown }
  ).DecompressionStream
  if (typeof DecompressionStreamCtor !== 'function') return null
  try {
    const bytes = base64ToBytes(raw.slice(GZIP_PREFIX.length))
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    const stream: any = new DecompressionStreamCtor('gzip')
    const outputPromise = new Response(stream.readable).arrayBuffer()
    const writer = stream.writable.getWriter()
    await writer.write(bytes)
    await writer.close()
    const buffer = await outputPromise
    return new TextDecoder().decode(buffer)
  } catch {
    return null
  }
}

function parseOverlay(text: string): CacheState {
  const next: CacheState = { kinds: new Map(), forums: new Map() }
  let parsed: unknown
  try {
    parsed = JSON.parse(text)
  } catch {
    return next
  }
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return next
  const root = parsed as Record<string, unknown>
  const kinds = root.k
  if (kinds && typeof kinds === 'object' && !Array.isArray(kinds)) {
    for (const [rawKind, rawName] of Object.entries(kinds as Record<string, unknown>)) {
      if (!INT_RE.test(rawKind.trim()) || typeof rawName !== 'string') continue
      const kind = Number(rawKind)
      const name = rawName.trim()
      if (!Number.isSafeInteger(kind) || !name) continue
      if (isUidDerivedReputationName(kind, name)) continue
      next.kinds.set(kind, name)
    }
  }
  const forums = root.f
  if (forums && typeof forums === 'object' && !Array.isArray(forums)) {
    for (const [rawFid, rawReqs] of Object.entries(forums as Record<string, unknown>)) {
      if (!INT_RE.test(rawFid.trim())) continue
      const fid = Number(rawFid)
      if (!Number.isSafeInteger(fid) || fid === 0) continue
      next.forums.set(fid, normalizeRequirements(rawReqs))
    }
  }
  return next
}

function serializeOverlay(current: CacheState): string {
  const kinds: Record<string, string> = {}
  for (const [kind, name] of current.kinds) kinds[String(kind)] = name
  const forums: Record<string, [number, number][]> = {}
  for (const [fid, reqs] of current.forums) {
    forums[String(fid)] = reqs.map((req) => [req.kind, req.threshold])
  }
  return JSON.stringify({ v: 1, k: kinds, f: forums })
}

async function loadState(): Promise<CacheState> {
  if (state) return state
  if (loadingPromise) return loadingPromise
  loadingPromise = (async () => {
    let next: CacheState = { kinds: new Map(), forums: new Map() }
    try {
      const raw = localStorage.getItem(OVERLAY_KEY)
      if (raw) {
        const text = await decodeStored(raw)
        if (text) next = parseOverlay(text)
      }
    } catch {
      // 隐私模式 / 配额不足 / 旧格式：退化到仅基线
    }
    state = next
    invalidateReverseIndex()
    return next
  })()
  return loadingPromise
}

/** 预热读取本地覆盖层缓存（启动时调用；失败忽略）。 */
export async function ensureForumReputationCacheReady(): Promise<void> {
  try {
    await loadState()
  } catch {
    // 忽略：缓存不可用时仍可使用基线
  }
}

/**
 * 记录一次权限页观察结果：同 fid 的发布主题门槛覆盖旧值（空数组也会覆盖基线），
 * 非 uid 派生的种类名并入覆盖层；写入压缩后的 localStorage。
 */
export async function rememberForumReputation(fid: number, observation: ForumReputationObservation): Promise<void> {
  if (!Number.isSafeInteger(fid) || fid === 0) return
  const current = await loadState()
  current.forums.set(fid, normalizeRequirements(observation.requirements))
  for (const [rawKind, rawName] of Object.entries(observation.kindNames)) {
    const kind = Number(rawKind)
    const name = rawName.trim()
    if (!Number.isSafeInteger(kind) || !name) continue
    if (isUidDerivedReputationName(kind, name)) continue
    current.kinds.set(kind, name)
  }
  invalidateReverseIndex()
  const payload = serializeOverlay(current)
  writeChain = writeChain.then(async () => {
    try {
      localStorage.setItem(OVERLAY_KEY, await encodeStored(payload))
    } catch {
      // 隐私模式 / 配额不足：只影响兜底数据持久化，忽略
    }
  })
  await writeChain
}

/** 读取版面发布主题声望门槛（覆盖层优先、基线兜底；无数据返回空数组）。 */
export async function loadForumReputationRequirements(fid: number): Promise<ForumReputationRequirement[]> {
  await loadState()
  return getForumReputationRequirements(fid) ?? []
}

/** 当前本地覆盖层中已观察到的种类名（供「声望」明细展示兜底）。 */
export async function loadObservedReputationKindNames(): Promise<Record<number, string>> {
  const current = await loadState()
  const out: Record<number, string> = {}
  for (const [kind, name] of current.kinds) out[kind] = name
  return out
}
