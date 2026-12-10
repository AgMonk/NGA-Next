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
 *
 * 库存项的 `itemInfo` 偶尔没有 `icon`，此时按官方 `_getBg` 的兜底约定拼
 * `<type>_<subType>.png`（`userItem.js:129`），故需要 `subType`。
 */
export function itemIconUrl(type: number, icon: string, subType?: number): string {
  const dir = type === ItemType.MEDAL ? 'medal/' : 'nga_classic/items/'
  const file = icon || `${type}_${subType ?? 0}.png`
  return ICON_BASE + dir + file
}

/**
 * 道具状态位（`lib_item.php`，官方 `userItem.js:10-25` 的注释）。
 *
 * 决定卡片上能出现哪些操作：「对人」道具看 `USE_ON_USER`/`USE_ON_OTHER`，
 * 「对贴」看 `USE_ON_TOPIC`/`USE_ON_POST`，`CONSUME` 决定使用后是否消耗。
 */
export const ItemBit = {
  /** 是否能对用户使用 */
  USE_ON_USER: 1,
  /** 是否能堆叠 */
  STACK: 2,
  /** 是否能交易 */
  STORE: 4,
  /** 是否能购买 */
  BUY: 8,
  /** 是否能对主题使用 */
  USE_ON_TOPIC: 16,
  /** 是否能对回复使用 */
  USE_ON_POST: 32,
  /** 是否处于锁定状态 */
  LOCK: 64,
  /** 使用后是否消耗 */
  CONSUME: 128,
  /** 是否正在使用中 */
  IN_USE: 256,
  /** 使用时会变为使用状态 */
  CAN_IN_USE: 512,
  /** 是否在出售状态 */
  IN_SELL: 1024,
  /** 是否在生成兑换码状态 */
  IN_CODE: 2048,
  /** 是否可以用于其他用户 */
  USE_ON_OTHER: 4096,
  /** 只能购买同时使用（不能囤积） */
  BUY_AND_USE_ONLY: 8192,
} as const

/** 道具大类中文名（与官方 `_ITEM.list` 的分组一致） */
const TYPE_LABELS: Record<number, string> = {
  [ItemType.ACTIVATION_CODE]: '激活码',
  [ItemType.MEDAL]: '徽章',
  [ItemType.TO_USER]: '对人',
  [ItemType.UNKNOWN]: '其他',
  [ItemType.TO_REPLY]: '对贴',
}

export function itemTypeLabel(type: number): string {
  return TYPE_LABELS[type] ?? `类型${type}`
}

/**
 * 商店价格文案。
 *
 * `price` 的单位是 **1/1000 铜币**（官方 `_get_price` = `floor(price/1000)`，
 * `userItem.js:1085-1087`）；`trade_bit & 1` 表示该商品以 **N 币** 计价
 * （`trade_bit` 是位掩码，不只 0/1，故按位判断）。
 */
export function itemPriceText(price: number, tradeBit = 0): string {
  const unit = tradeBit & 1 ? 'N币' : '铜币'
  const v = price / 1000
  return `${Number.isInteger(v) ? v : v.toFixed(2)} ${unit}`
}

/** 道具元信息的服务端原始形态（`func=item&act=info` / `itemInfo` 内的条目） */
interface RawItemTypeInfo {
  name?: string
  dscp?: string
  icon?: string
  permission_buy_store?: string
}

/** `itemInfo` 条目（含 `{data:[…]}` 包裹形态）→ `ItemTypeInfo` */
function parseItemMeta(
  raw: RawItemTypeInfo | undefined,
  type: number,
  subType: number,
): ItemTypeInfo | undefined {
  if (!raw) return undefined
  const icon = String(raw.icon ?? '')
  return {
    type,
    subTypeId: subType,
    name: String(raw.name ?? ''),
    description: String(raw.dscp ?? '').replace(/^徽章注释[:：]\s*/, '').trim(),
    icon,
    permission: raw.permission_buy_store ? String(raw.permission_buy_store) : undefined,
    url: itemIconUrl(type, icon, subType),
  }
}

/** 列表类响应（`act=list` / `act=store`）共有的分页字段 */
export interface ItemListPage<T> {
  items: T[]
  currentPage: number
  /** 服务端还有下一页（`morePage`，实测布尔或 1） */
  morePage: boolean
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
    const meta = parseItemMeta(bag[`${p.type}_${p.subType}`], p.type, p.subType)
    if (meta) out.push(meta)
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

/**
 * 库存道具分页（ItemApi.md §3）。
 *
 * 服务端一页约 14 条（实测），`morePage` 为真时前端可继续拉下一页，
 * 与官方 `_ITEM.list` 的 `morePage` 判断一致（`userItem.js:1052-1056`）。
 */
export async function fetchInventoryPage(page = 1): Promise<ItemListPage<InventoryItem>> {
  const payload = await rawRequest(
    'nuke.php',
    { func: 'item', act: 'list', raw: 3, __output: 8 },
    'POST',
    { page, actDscp: 'list' },
  )
  const data = parseEnvelope<Record<string, unknown>>(payload)
  const bag = (data?.['0'] ?? {}) as Record<string, unknown>
  const itemInfo = (bag.itemInfo ?? {}) as Record<string, RawItemTypeInfo>
  const items: InventoryItem[] = []
  for (const [k, v] of Object.entries(bag)) {
    if (!/^\d+$/.test(k) || !v || typeof v !== 'object') continue
    const it = v as Record<string, number>
    const type = Number(it.type ?? 0)
    const subType = Number(it.sub_type ?? 0)
    items.push({
      id: Number(it.id),
      type,
      subType,
      count: Number(it.count ?? 0),
      bit: Number(it.bit ?? 0),
      time: it.time ? Number(it.time) : undefined,
      info: parseItemMeta(itemInfo[`${type}_${subType}`], type, subType),
    })
  }
  return {
    items,
    currentPage: Number(bag.currentPage ?? page) || page,
    morePage: Boolean(bag.morePage),
  }
}

/** 首屏库存（只取第一页，兼容旧调用） */
export async function fetchInventory(page = 1): Promise<InventoryItem[]> {
  return (await fetchInventoryPage(page)).items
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
  /** 道具状态位（商店条目不保证含 `if_buy`，仅用于类型/锁定等判断） */
  bit: number
  info?: ItemTypeInfo
}

export async function fetchPostGiftStore(
  tid: string | number,
  pid: string | number,
  subTypes = '9,10,11,12,13,14,15,16,17,18,19,20',
): Promise<StoreItem[]> {
  const res = await fetchItemStore(1, {
    type: ItemType.TO_REPLY,
    subType: subTypes,
    useArg: `${tid}\t${pid}\t0`,
    actDscp: 'buyanduse',
  })
  return res.items
}

/**
 * 商店道具分页（ItemApi.md §2）。
 *
 * `act=store` 的响应与 `act=list` 同构（`data["0"]` 数字键对象 + `itemInfo` +
 * `currentPage`），差别在于多了 `price`/`trade_bit` 与「商店条目 id」。
 * `type`/`subType` 不传即全量（实测全量 51 条、`morePage` 为真）。
 *
 * 帖子礼物（type=5）场景要带 `useArg`，语义见 `buildReplyUseArg`。
 */
export async function fetchItemStore(
  page = 1,
  opts: { type?: number; subType?: number | string; useArg?: string; actDscp?: string } = {},
): Promise<ItemListPage<StoreItem>> {
  const payload = await rawRequest(
    'nuke.php',
    { func: 'item', act: 'store', raw: 3, __output: 8 },
    'POST',
    {
      page,
      type: opts.type,
      sub_type: opts.subType,
      useArg: opts.useArg,
      actDscp: opts.actDscp ?? 'buy',
    },
  )
  const data = parseEnvelope<Record<string, unknown>>(payload)
  const bag = (data?.['0'] ?? {}) as Record<string, unknown>
  const itemInfo = (bag.itemInfo ?? {}) as Record<string, RawItemTypeInfo>
  const items: StoreItem[] = []
  for (const [k, v] of Object.entries(bag)) {
    if (!/^\d+$/.test(k) || !v || typeof v !== 'object') continue
    const it = v as Record<string, number>
    const type = Number(it.type ?? 0)
    const subType = Number(it.sub_type ?? 0)
    const price = Number(it.price ?? 0)
    items.push({
      id: Number(it.id),
      type,
      subType,
      count: Number(it.count ?? 0),
      price,
      priceDisplay: Math.floor(price / 1000),
      tradeBit: Number(it.trade_bit ?? 0),
      bit: Number(it.bit ?? 0),
      info: parseItemMeta(itemInfo[`${type}_${subType}`], type, subType),
    })
  }
  return {
    items,
    currentPage: Number(bag.currentPage ?? page) || page,
    morePage: Boolean(bag.morePage),
  }
}

/**
 * 道具写操作的统一返回：`data[0]` 为一条中文文案（如 `操作成功 少前涩图bot 的头像被变成poi 持续三天`）。
 *
 * 服务端有时回数组、有时回 `{"0": "…"}`，两种都取第 0 项；都没有时按成功兜底
 * （官方 JS 对 `use` 也不读固定字段，`userItem.js:786-795`）。
 */
function firstMessage(payload: unknown): string {
  const data = parseEnvelope<Record<string, unknown> | unknown[]>(payload)
  const first = Array.isArray(data) ? data[0] : (data as Record<string, unknown> | undefined)?.['0']
  return String(first ?? '操作成功')
}

/**
 * 使用**库存中**的道具（ItemApi.md §5 `act=use`）。
 *
 * `arg` 由道具类型决定，见 `buildUserUseArg` / `buildReplyUseArg`。
 * `[实测]` 2026-12-07：对人道具（3_7 变poi术）`arg=<目标 uid>` 成功，使用后该道具
 * 从库存消失、双方各收到一条系统提醒。
 */
export async function useItem(id: number, arg: string): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { func: 'item', act: 'use', raw: 3, __output: 8 },
    'POST',
    { id, arg },
  )
  return firstMessage(payload)
}

/**
 * 购买道具（ItemApi.md §4 `act=buy`）。
 *
 * `[实测]` 2026-12-07：对 type=3（对人）道具会报 `只能购买时当场使用`——这类必须走
 * `buyAndUse`；能囤积的（徽章/激活码）才用本接口。
 */
export async function buyItem(id: number, count = 1): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { func: 'item', act: 'buy', raw: 3, __output: 8 },
    'POST',
    { id, count },
  )
  return firstMessage(payload)
}

/**
 * 「对人」道具的使用参数：直接是目标用户 uid（官方 `_ITEM.use(id, uid)`，`userItem.js:879-882`）。
 *
 * 注意客户端**不传**第三个 `uid` 形参——官方 JS 里它没被放进请求，目标用户只走 `arg`。
 */
export function buildUserUseArg(uid: string | number): string {
  return String(uid)
}

/**
 * 「对贴」道具的使用参数：`<tid>\t<pid>\t<recommend>`（tab 分隔）。
 *
 * - 官方 `typeUseInput[5]`（`userItem.js:40-59`）拼 `tid+'\\\\t'+pid+'\\\\t'+recommend`，
 *   `recommend` 取 `1`=支持 / `-1`=反对 / `0`=中立（单选，默认中立）。
 * - 帖子礼物的商店查询用 `useArg=<tid>\t<pid>\t0`（ItemApi.md §2 实测）。
 * - 只对主题使用（`if_use_on_topic` 而无 `if_use_on_post`）时 `pid` 传 0。
 */
export function buildReplyUseArg(
  tid: string | number,
  pid: string | number | undefined,
  recommend: -1 | 0 | 1 = 0,
): string {
  return `${tid}\t${pid ?? 0}\t${recommend}`
}

/** 购买并使用道具（ItemApi.md §15 `buy_and_use`）。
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
  return firstMessage(payload)
}

/** 赠送道具给用户（ItemApi.md §14 `give`，`id`=库存道具 ID、`uid`=目标用户） */
export async function giveItem(id: number, uid: string | number): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { func: 'item', act: 'give', raw: 3, __output: 8 },
    'POST',
    { id, uid },
  )
  return firstMessage(payload)
}

/** 预留：nukeRequest 形态的道具接口（当前无使用方，保留以便后续扩展） */
export { nukeRequest }
