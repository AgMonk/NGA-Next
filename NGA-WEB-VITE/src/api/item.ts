/**
 * ItemApi — 道具（ItemApi.md §1 info / §3 inventory / §14 give / §15 buy_and_use）
 *
 * 全部走 `nuke.php?func=item&act=<ACT>`（**非** `__lib`/`__act` 分发形态），
 * 参数放 POST 表单（官方 JS `userItem._get`：`/nuke.php?func=item&act='+act+'&raw=3`）。
 *
 * 输出形态实测（2026-12-09）：
 * - `__output=8` → 纯 JSON（`text/javascript; charset=GBK`），可直接 JSON.parse；
 *   `__output=11` → `data` 为数组且元素带 `/*$js$` 加 `*` 拼接的前缀（不可直接用）；
 *   `raw=3` → HTML 包裹 `window.script_muti_get_var_store=...`（http 层已可解包）。
 * - **必须带 Referer**（ItemApi.md 9.11），否则全「请求错误」。
 *
 * 道具类型（官方 JS `userItem.js:5-25` 的 bit 注释 + Kotlin `ItemType.kt`）：
 * 1=激活码 2=徽章 3=对人 4=未知 5=对贴（帖子礼物）
 */
import { nukeRequest, rawRequest, parseEnvelope } from './http'

/** 道具大类 ID */
export const ItemType = {
  ACTIVATION_CODE: 1,
  /** 徽章 */
  MEDAL: 2,
  /** 对人（头像/功能类道具） */
  TO_USER: 3,
  UNKNOWN: 4,
  /** 对贴（帖子礼物） */
  TO_REPLY: 5,
} as const

export interface ItemTypeInfo {
  /** 道具大类 */
  type: number
  /** 子类型 ID（与 medal 字段中的值对应） */
  subTypeId: number
  /** 名称（如「一周年」） */
  name: string
  /** 说明（已剥离「徽章注释:」前缀） */
  description: string
  /** 图标文件名（如 `260.gif`） */
  icon: string
  /** 购买权限说明 */
  permission?: string
  /** 图标同源 URL（徽章走 `ngabbs/medal/`，其余走 `ngabbs/nga_classic/items/`） */
  url: string
}

/**
 * 图标同源前缀：走 nginx 反代而非直连 CDN。
 *
 * 部署形态（nginx/nginx.conf.example）：
 * - `/static/res/` → img4.nga.cn（Referer=img4，UA 注入）——道具/勋章图标
 * - `/static/attach/` → img.nga.cn——头像/附件
 *
 * 直连 `https://img4.nga.cn/` 会被浏览器跨域/防盗链拦截，
 * 与 ForumIcon（`/static/res/ngabbs/...`）保持同一约定。
 */
const ICON_BASE = '/static/res/ngabbs/'

/**
 * 道具图标 URL：徽章（type=2）在 `medal/` 目录，其余在 `nga_classic/items/`。
 * 实测 `icon` 字段为文件名（`260.gif` / `5_20.png`）。
 */
export function itemIconUrl(type: number, icon: string): string {
  const dir = type === ItemType.MEDAL ? 'medal/' : 'nga_classic/items/'
  return ICON_BASE + dir + icon
}

/** 道具元信息的服务端原始形态（`func=item&act=info` / `itemInfo` 内的条目） */
interface RawItemTypeInfo {
  name?: string
  dscp?: string
  icon?: string
  permission_buy_store?: string
}

/**
 * 解析 `func=item&act=info` 的返回。
 *
 * 服务端返回 `data["0"]` 为 `{ "<type>_<subType>": {name, dscp, icon, permission_buy_store} }`。
 * `types` 参数格式为 **成对逗号分隔**：`<type>,<subType>[,<type>,<subType>...]`
 * （实测 `types=2,260,2,423` 合法；`types=2,260,423` 报「参数错误」）。
 */
export async function fetchItemTypeInfo(pairs: Array<{ type: number; subType: number }>): Promise<ItemTypeInfo[]> {
  if (!pairs.length) return []
  const types = pairs.map((p) => `${p.type},${p.subType}`).join(',')
  const payload = await rawRequest('nuke.php', { func: 'item', act: 'info', types, __output: 8 }, 'GET')
  const data = parseEnvelope<Record<string, unknown>>(payload)
  const bag = (data?.['0'] ?? {}) as Record<string, RawItemTypeInfo>
  const out: ItemTypeInfo[] = []
  for (const p of pairs) {
    const raw2 = bag[`${p.type}_${p.subType}`]
    if (!raw2) continue
    out.push({
      type: p.type,
      subTypeId: p.subType,
      name: String(raw2.name ?? ''),
      description: String(raw2.dscp ?? '').replace(/^徽章注释[:：]\s*/, '').trim(),
      icon: String(raw2.icon ?? ''),
      permission: raw2.permission_buy_store ? String(raw2.permission_buy_store) : undefined,
      url: itemIconUrl(p.type, String(raw2.icon ?? '')),
    })
  }
  return out
}

/** 徽章信息（type=2）快捷入口 */
export async function fetchMedalInfo(subTypes: number[]): Promise<ItemTypeInfo[]> {
  return fetchItemTypeInfo(subTypes.map((s) => ({ type: ItemType.MEDAL, subType: s })))
}

/**
 * 库存道具（ItemApi.md §3）。
 * 响应 `data["0"]` 为数字键对象，每项：`id/type/sub_type/bit/count/uid/time/data`，
 * 另含 `itemInfo`（`<type>_<subType>` → 道具元信息）与 `currentPage`。
 */
export interface InventoryItem {
  id: number
  type: number
  subType: number
  count: number
  /** 原始 bit 位掩码 */
  bit: number
  time?: number
  info?: ItemTypeInfo
}

export async function fetchInventory(page = 1): Promise<InventoryItem[]> {
  const payload = await rawRequest(
    'nuke.php',
    { func: 'item', act: 'list', raw: 3, __output: 8 },
    'POST',
    { page, actDscp: 'list' },
  )
  const data = parseEnvelope<Record<string, unknown>>(payload)
  const bag = (data?.['0'] ?? {}) as Record<string, unknown>
  const itemInfo = (bag.itemInfo ?? {}) as Record<string, RawItemTypeInfo>
  const out: InventoryItem[] = []
  for (const [k, v] of Object.entries(bag)) {
    if (!/^\d+$/.test(k) || !v || typeof v !== 'object') continue
    const it = v as Record<string, number>
    const type = Number(it.type ?? 0)
    const subType = Number(it.sub_type ?? 0)
    const meta = itemInfo[`${type}_${subType}`]
    out.push({
      id: Number(it.id),
      type,
      subType,
      count: Number(it.count ?? 0),
      bit: Number(it.bit ?? 0),
      time: it.time ? Number(it.time) : undefined,
      info: meta
        ? {
            type,
            subTypeId: subType,
            name: String(meta.name ?? ''),
            description: String(meta.dscp ?? '').replace(/^徽章注释[:：]\s*/, '').trim(),
            icon: String(meta.icon ?? ''),
            permission: meta.permission_buy_store ? String(meta.permission_buy_store) : undefined,
            url: itemIconUrl(type, String(meta.icon ?? '')),
          }
        : undefined,
    })
  }
  return out
}

/**
 * 商店中的对贴道具（帖子礼物，type=5）列表（ItemApi.md §2）。
 *
 * 官方 JS `read.js` 的「送礼物」按钮走 `commonui.atItemBuyUse` →
 * `_ITEM.storeBuyAndUse(1, 5, subTypes, useArg, title)` → `_list('store', {...})`，
 * 即 `func=item&act=store` 且带 `useArg=<tid>\t<pid>\t0`。
 *
 * 返回项 `id` 为**商店条目 ID**（供 `buy_and_use` 使用），`price` 单位为 1/1000 铜币
 * （官方 `_get_price` = `floor(price/1000)`；`trade_bit&1` 表示以 N 币计价）。
 */
export interface StoreItem {
  /** 商店条目 ID（buy_and_use 的入参） */
  id: number
  type: number
  subType: number
  /** 库存数量 */
  count: number
  /** 标价（1/1000 铜币） */
  price: number
  /** 标价显示值（floor(price/1000)） */
  priceDisplay: number
  /** 交易位：bit0=1 表示以 N 币计价 */
  tradeBit: number
  info?: ItemTypeInfo
}

export async function fetchPostGiftStore(
  tid: string | number,
  pid: string | number,
  subTypes = '9,10,11,12,13,14,15,16,17,18,19,20',
): Promise<StoreItem[]> {
  const useArg = `${tid}\t${pid}\t0`
  const payload = await rawRequest(
    'nuke.php',
    { func: 'item', act: 'store', raw: 3, __output: 8 },
    'POST',
    { page: 1, type: ItemType.TO_REPLY, sub_type: subTypes, useArg, actDscp: 'buyanduse' },
  )
  const data = parseEnvelope<Record<string, unknown>>(payload)
  const bag = (data?.['0'] ?? {}) as Record<string, unknown>
  const itemInfo = (bag.itemInfo ?? {}) as Record<string, RawItemTypeInfo>
  const out: StoreItem[] = []
  for (const [k, v] of Object.entries(bag)) {
    if (!/^\d+$/.test(k) || !v || typeof v !== 'object') continue
    const it = v as Record<string, number>
    const type = Number(it.type ?? 0)
    const subType = Number(it.sub_type ?? 0)
    const meta = itemInfo[`${type}_${subType}`]
    const price = Number(it.price ?? 0)
    out.push({
      id: Number(it.id),
      type,
      subType,
      count: Number(it.count ?? 0),
      price,
      priceDisplay: Math.floor(price / 1000),
      tradeBit: Number(it.trade_bit ?? 0),
      info: meta
        ? {
            type,
            subTypeId: subType,
            name: String(meta.name ?? ''),
            description: String(meta.dscp ?? '').replace(/^徽章注释[:：]\s*/, '').trim(),
            icon: String(meta.icon ?? ''),
            permission: meta.permission_buy_store ? String(meta.permission_buy_store) : undefined,
            url: itemIconUrl(type, String(meta.icon ?? '')),
          }
        : undefined,
    })
  }
  return out
}

/**
 * 购买并使用道具（ItemApi.md §15 `buy_and_use`）。
 *
 * `arg` 形态（官方 JS `read.js` `atItemBuyUse` / Kotlin `ItemUseArg`）：
 * - 对贴（帖子礼物）：`<tid>\t<pid>\t<recommend>`
 * - 对人：`<uid>`
 */
export async function buyAndUse(id: number, arg: string): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { func: 'item', act: 'buy_and_use', raw: 3, __output: 8 },
    'POST',
    { id, arg },
  )
  const data = parseEnvelope<{ 0?: string }>(payload)
  const first = (data as unknown[])[0]
  return String(first ?? data?.['0'] ?? '操作成功')
}

/** 赠送道具给用户（ItemApi.md §14 `give`，`id`=库存道具 ID、`uid`=目标用户） */
export async function giveItem(id: number, uid: string | number): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { func: 'item', act: 'give', raw: 3, __output: 8 },
    'POST',
    { id, uid },
  )
  const data = parseEnvelope<{ 0?: string }>(payload)
  const first = (data as unknown[])[0]
  return String(first ?? data?.['0'] ?? '操作成功')
}

/** 预留：nukeRequest 形态的道具接口（当前无使用方，保留以便后续扩展） */
export { nukeRequest }
