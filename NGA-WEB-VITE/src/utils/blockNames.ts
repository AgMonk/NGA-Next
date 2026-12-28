/**
 * 屏蔽用户的「UID → 用户名」本地对照表（**只用于展示**）
 *
 * 写回屏蔽名单时只传 UID（有 UID 的条目不再带用户名：改名不失效，也避免中文用户名
 * 走服务端转码链路时出问题），因此 `ucp get_block_word` 读回来的名单往往只剩 `12345`。
 * 设置页靠这份缓存仍能显示人名；没见过的 UID 回落为「UID 12345」。
 *
 * 与屏蔽规则无关：规则匹配只用 `utils/blockMatch.ts`，这里是纯 UI 辅助。
 */
const STORAGE_KEY = 'nga-next:block-names'

type NameMap = Record<string, string>

function readMap(): NameMap {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return {}
    const parsed: unknown = JSON.parse(raw)
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return {}
    const out: NameMap = {}
    for (const [k, v] of Object.entries(parsed as Record<string, unknown>)) {
      if (/^\d+$/.test(k) && typeof v === 'string' && v) out[k] = v
    }
    return out
  } catch {
    return {}
  }
}

let cache: NameMap | null = null

function ensure(): NameMap {
  if (!cache) cache = readMap()
  return cache
}

/** 记录一个 UID 对应的用户名（同名覆盖） */
export function rememberBlockName(uid: string, name: string): void {
  const key = uid.trim()
  const value = name.trim()
  if (!/^\d+$/.test(key) || !value) return
  const map = ensure()
  if (map[key] === value) return
  map[key] = value
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(map))
  } catch {
    // 隐私模式下 localStorage 可能不可写：只影响展示，忽略
  }
}

/**
 * 从名单字符串里吸收 `UID/用户名` 形态的名字（`UID` 形态没有名字可用）。
 * 设置页每次读到服务端配置后调用一次，缓存自愈。
 */
export function absorbBlockNames(users: string): void {
  for (const raw of users.split(/\s+/).filter(Boolean)) {
    const slash = raw.indexOf('/')
    if (slash <= 0) continue
    const uid = raw.slice(0, slash)
    if (/^\d+$/.test(uid)) rememberBlockName(uid, raw.slice(slash + 1))
  }
}

/** 已缓存的用户名（没有则 undefined） */
export function getBlockName(uid: string): string | undefined {
  return ensure()[uid]
}
