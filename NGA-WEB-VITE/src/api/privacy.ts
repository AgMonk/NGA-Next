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
import { nukeRequest, parseEnvelope, rawRequest } from './http'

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

export async function fetchBlockConfig(uid: string): Promise<BlockConfig> {
  // 官方 JS 用 POST 表单体传 uid（common.js:7298 + lib.js:1235-1251）
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'ucp', __act: 'get_block_word', __output: 8 },
    'POST',
    { uid },
  )
  const text = firstText(parseEnvelope<unknown>(payload))
  const lines = text.split('\n')
  // 官方同款判据：首行非 '1' 视为空配置（common.js:7334-7340）
  if (lines[0]?.charAt(0) !== '1') return { keywords: '', users: '' }
  return { keywords: lines[1] ?? '', users: lines[2] ?? '' }
}

/** 写回三行配置，返回服务端提示文案 */
export async function setBlockConfig(config: BlockConfig): Promise<string> {
  const data = `1\n${config.keywords.trim()}\n${config.users.trim()}`
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'ucp', __act: 'set_block_word', __output: 8 },
    'POST',
    { data },
  )
  return firstText(parseEnvelope<unknown>(payload)) || '操作成功'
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
