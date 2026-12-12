/**
 * 多账号 store
 *
 * 方案 A（已决策）：Cookie 三元组存 localStorage，请求时经 `X-Nga-Account`
 * header 传递，nginx 反代组装为上游 Cookie 并注入 UA=NGA_WP_JW。
 *
 * Cookie 字段语义（00-conventions.md §3.1）：
 * - ngaPassportUid             用户 ID
 * - ngaPassportUrlencodedUname URL 编码后的用户名（导入时保持 URL 编码形态）
 * - ngaPassportCid             登录令牌
 *
 * ── 账号作用域分层（2026-12-09）──────────────────────────────────────
 * 支持「不同浏览器标签页使用不同账号」，故按**作用域**把状态拆成三层：
 *
 * | 数据 | 存储 | 作用域 |
 * |---|---|---|
 * | 账号凭据列表 | `localStorage: nga-web-vite:accounts` | 跨标签页**共享** |
 * | 默认账号 uid | `localStorage: nga-web-vite:default-uid` | 跨标签页**共享** |
 * | 本标签页显式选择的账号 | `sessionStorage: nga-web-vite:active-uid` | **按标签页隔离** |
 *
 * `sessionStorage` 按「源 + 顶层浏览上下文（标签页）」分区，故同一浏览器的
 * 不同标签页可各自绑定不同账号，互不干扰；标签页内刷新后仍然保持。
 *
 * **生效账号解析顺序**：本标签页显式选择 → 默认账号 → 账号列表首个。
 * 即：未在本标签页手动切换过的标签页跟随「默认账号」，默认账号变更时
 * （含其他标签页改的）自动跟随。
 *
 * **首个账号自动设为默认**（2026-12-12）：本机第一次导入 Cookie 时（账号列表为空），
 * `upsert` 会把它同时设为默认账号，新开标签页一进来就是它；之后导入的账号不抢默认设置。
 *
 * ⚠️ **账号与路由解耦**：生效账号只由「本标签页显式切换 / 默认账号」决定，
 * **不参与路由解析**——访问 `/user/:uid`（他人主页）等路由跳转
 * **不得**改变生效账号。`src/router/index.ts` 的守卫会在跳转后校验并回滚
 * 由路由副作用造成的账号变更。
 */
import { computed, ref } from 'vue'
import { defineStore } from 'pinia'

export interface NgaAccount {
  /** ngaPassportUid */
  uid: string
  /** ngaPassportUrlencodedUname（URL 编码形态） */
  uname: string
  /** ngaPassportCid */
  cid: string
  /** 本地显示名（默认为解码后用户名或 uid） */
  label: string
  /**
   * 该账号是否自动签到（**按账号配置**，随凭据列表存 localStorage）。
   *
   * 打开页面时对所有开启该开关的账号各执行一次（见 `utils/autoTask.ts`），
   * 与「本标签页当前用哪个账号」无关。未设置（undefined）= 关闭。
   */
  autoCheckIn?: boolean
  /** 该账号是否自动完成签到任务（同上，按账号配置） */
  autoMission?: boolean
}

/** 账号凭据列表（localStorage，跨标签页共享） */
const LS_ACCOUNTS = 'nga-web-vite:accounts'
/** 默认账号 uid（localStorage，跨标签页共享） */
const LS_DEFAULT_UID = 'nga-web-vite:default-uid'
/**
 * 本标签页显式选择的账号 uid（sessionStorage，按标签页隔离）。
 *
 * 与旧版 localStorage 同名键 `nga-web-vite:active-uid` 构成一次迁移：
 * 旧键是「全局活跃账号」，新键是「本标签页活跃账号」（见 `initTabUid`）。
 */
const SS_ACTIVE_UID = 'nga-web-vite:active-uid'

/**
 * 账号变更来源。
 *
 * - `user`：用户手势触发（点击下拉项、导入、删除、设默认）——**必须保留**；
 * - `auto`：程序化调用（如组件在路由监听里调用 `switchTo`）——
 *   路由守卫会把它回滚，因为「路由跳转不得造成账号切换」。
 */
export type AccountChangeSource = 'user' | 'auto'

/** 从粘贴的 cookie 字符串解析三元组（支持 document.cookie 形态） */
export function parseCookieText(text: string): Pick<NgaAccount, 'uid' | 'uname' | 'cid'> {
  const map = new Map<string, string>()
  for (const pair of text.split(/[\n;]+/)) {
    const idx = pair.indexOf('=')
    if (idx <= 0) continue
    const k = pair.slice(0, idx).trim()
    const v = pair.slice(idx + 1).trim()
    if (k && v) map.set(k, v)
  }
  const uid = map.get('ngaPassportUid') ?? ''
  let uname = map.get('ngaPassportUrlencodedUname') ?? ''
  // 浏览器复制出的 uname 常为双重 URL 编码形态（%25xx），decode 一次对齐
  // Kotlin NgaCookie 的单次 URL 编码语义；明文/单编码形态不受影响。
  if (uname.includes('%25')) {
    try {
      uname = decodeURIComponent(uname)
    } catch {
      // 解码失败保持原值
    }
  }
  const cid = map.get('ngaPassportCid') ?? ''
  if (!uid || !cid) throw new Error('缺少 ngaPassportUid 或 ngaPassportCid，无法导入')
  return { uid, uname, cid }
}

/**
 * Cookie 里的用户名（`ngaPassportUrlencodedUname`）百分号编码还原。
 *
 * NGA 是 GBK 站点，中文名的 Bar 编码形如 `%D7%F3%C7%A3…`（GBK 字节），
 * **`decodeURIComponent` 会直接抛 URIError**（不是合法 UTF-8）。此前 `upsert`
 * 用 `decodeURIComponent` 生成显示名，导致中文名账号导入失败（2026-12-12 实测修复）。
 *
 * 处理顺序：ASCII 直出 → 先按 UTF-8 严格解码（英文/UTF-8 编码站点）→ 失败再按
 * gb18030 解（NGA 实际形态）→ 仍失败保留原串。
 */
export function decodeCookieUname(raw: string): string {
  if (!raw) return ''
  if (!/%[0-9a-fA-F]{2}/.test(raw)) return raw
  const bytes: number[] = []
  for (let i = 0; i < raw.length; ) {
    const ch = raw[i]
    if (ch === '%' && /^[0-9a-fA-F]{2}$/.test(raw.slice(i + 1, i + 3))) {
      bytes.push(Number.parseInt(raw.slice(i + 1, i + 3), 16))
      i += 3
      continue
    }
    const cp = String.fromCodePoint(raw.codePointAt(i) ?? 0)
    bytes.push(...new TextEncoder().encode(cp))
    i += cp.length
  }
  try {
    return new TextDecoder('utf-8', { fatal: true }).decode(new Uint8Array(bytes))
  } catch {
    try {
      // `stream: true` 不冲刷尾部：末尾残缺字节（截断的 GBK 双字节）直接丢弃，
      // 不会变成 U+FFFD 乱码尾巴
      return new TextDecoder('gb18030').decode(new Uint8Array(bytes), { stream: true })
    } catch {
      return raw
    }
  }
}

/* ── 存储读写（隐私模式 / 存储被禁用时静默降级）────────────────────── */

function lsGet(key: string): string | null {
  try {
    return localStorage.getItem(key)
  } catch {
    return null
  }
}

function lsSet(key: string, value: string) {
  try {
    localStorage.setItem(key, value)
  } catch {
    // 存储失败（隐私模式等）：仅本次会话生效
  }
}

function lsDel(key: string) {
  try {
    localStorage.removeItem(key)
  } catch {
    // 忽略
  }
}

function ssGet(key: string): string | null {
  try {
    return sessionStorage.getItem(key)
  } catch {
    return null
  }
}

function ssSet(key: string, value: string) {
  try {
    sessionStorage.setItem(key, value)
  } catch {
    // 存储失败：仅本次页面生效
  }
}

function ssDel(key: string) {
  try {
    sessionStorage.removeItem(key)
  } catch {
    // 忽略
  }
}

function loadAccounts(): NgaAccount[] {
  try {
    const raw = lsGet(LS_ACCOUNTS)
    return raw ? (JSON.parse(raw) as NgaAccount[]) : []
  } catch {
    return []
  }
}

/** 旧版「全局自动签到 / 自动任务」开关的一次性迁移标记 */
const LS_AUTO_MIGRATED = 'nga-web-vite:auto-migrated'
/** 旧版设置键（开关曾在这里，现已改为按账号配置） */
const LS_LEGACY_SETTINGS = 'nga-web-vite:settings'

/**
 * 一次性迁移：旧版把「自动签到 / 自动完成任务」存成全局设置（`settings.ts`），
 * 现在改为**按账号**配置。升级前已开启全局开关的用户，把开关值搬到每个已登记
 * 账号上一次（只填未设置过的账号），避免升级后自动能力无故失效。
 *
 * 迁移只做一次（写标记键）：之后新导入的账号默认为关闭，用户关闭某账号时写入
 * 显式 false，也**不会**被重新打开。
 */
function migrateLegacyAuto(accounts: NgaAccount[]): NgaAccount[] {
  if (lsGet(LS_AUTO_MIGRATED)) return accounts
  let legacyAutoCheckIn = false
  let legacyAutoMission = false
  try {
    const legacy = JSON.parse(lsGet(LS_LEGACY_SETTINGS) ?? 'null') as {
      autoCheckIn?: boolean
      autoMission?: boolean
    } | null
    legacyAutoCheckIn = legacy?.autoCheckIn === true
    legacyAutoMission = legacy?.autoMission === true
  } catch {
    // 旧设置不可解析：按「未开启」处理
  }
  if ((legacyAutoCheckIn || legacyAutoMission) && accounts.length) {
    for (const a of accounts) {
      if (legacyAutoCheckIn && a.autoCheckIn === undefined) a.autoCheckIn = true
      if (legacyAutoMission && a.autoMission === undefined) a.autoMission = true
    }
    lsSet(LS_ACCOUNTS, JSON.stringify(accounts))
  }
  lsSet(LS_AUTO_MIGRATED, '1')
  return accounts
}

/**
 * 初始化本标签页的账号绑定。
 *
 * **旧版迁移**：旧实现把「全局活跃账号」存 localStorage 的同名键
 * `nga-web-vite:active-uid`。升级后该语义变为「本标签页活跃账号」，
 * 故首次加载时把旧键的值搬进 sessionStorage，并删除旧键——
 * 否则新开的标签页会误用旧账号，绕过「默认账号」。
 *
 * @returns 本标签页显式选择的账号 uid（空串 = 跟随默认账号）
 */
function initTabUid(): string {
  const existing = ssGet(SS_ACTIVE_UID) ?? ''
  const legacy = lsGet(SS_ACTIVE_UID)
  // 旧键只迁移一次：任何标签页先到先迁，避免新标签页再捡起旧账号
  if (legacy) lsDel(SS_ACTIVE_UID)
  if (existing) return existing
  if (legacy) {
    ssSet(SS_ACTIVE_UID, legacy)
    return legacy
  }
  return ''
}

export const useAccountsStore = defineStore('accounts', () => {
  const accounts = ref<NgaAccount[]>(migrateLegacyAuto(loadAccounts()))
  /** 默认账号（跨标签页共享）：新开标签页的初始账号 */
  const defaultUid = ref<string>(lsGet(LS_DEFAULT_UID) ?? '')
  /** 本标签页显式选择的账号（sessionStorage，按标签页隔离） */
  const tabUid = ref<string>(initTabUid())

  /**
   * 跨标签页变更计数。
   *
   * 供路由守卫区分「账号变化来自跨标签页同步」与「账号变化疑似由路由跳转
   * 引起」：守卫比对跳转前后的计数，计数未变而生效账号变了即为异常。
   */
  const crossTabRev = ref(0)

  /**
   * 显式账号操作计数。
   *
   * 每次账号绑定变更自增，供路由守卫判断「跳转期间是否发生过账号变更」。
   */
  const changeSeq = ref(0)

  /**
   * 用户手势引发的账号变更计数（`switchTo(uid, 'user')` 等）。
   *
   * 与 `changeSeq` 的差值即「非用户手势」的变更数——路由守卫据此判断
   * 跳转期间的账号变更是否为副作用。
   */
  const userChangeSeq = ref(0)

  /**
   * 路由跳转进行中的标记（由路由守卫维护）。
   *
   * true 表示「正处于路由跳转过程中」。此期间**拒绝**程序化的账号切换
   * （`switchTo` 且 source 为 `auto`），从源头保证「路由跳转不造成账号切换」，
   * 而非事后回滚——后者可能已经用错账号发了请求。
   *
   * 用**布尔**而非深度计数：vue-router 在重定向时 `beforeEach` 可能触发多次
   * 而 `afterEach` 只触发一次，计数会错位（导致程序化切换被永久拒绝）。
   */
  let navPending = false
  /** 进入跳转时的用户手势计数（用于判定「跳转期间是否发生过用户主动切换」） */
  let navStartUserSeq = 0

  /**
   * 最近一次账号变更的来源（见 `AccountChangeSource`）。
   *
   * 路由守卫据此决定是否回滚：`user` 保留，`auto` 回滚。
   */
  const lastChangeSource = ref<AccountChangeSource | 'none'>('none')

  /**
   * 生效账号：本标签页显式选择 → 默认账号 → 账号列表首个。
   *
   * 只读派生值——**任何路由跳转都不会改写它**（路由不参与账号解析）。
   */
  const activeUid = computed<string>(() => {
    const list = accounts.value
    if (tabUid.value && list.some((a) => a.uid === tabUid.value)) return tabUid.value
    if (defaultUid.value && list.some((a) => a.uid === defaultUid.value)) return defaultUid.value
    return list[0]?.uid ?? ''
  })

  const active = computed<NgaAccount | undefined>(() =>
    accounts.value.find((a) => a.uid === activeUid.value),
  )

  /** 某账号是否为默认账号 */
  function isDefault(uid: string): boolean {
    return defaultUid.value === uid
  }

  /** 本标签页是否显式选过账号（未选则跟随默认账号） */
  const hasTabChoice = computed(() => !!tabUid.value)

  function persistAccounts() {
    lsSet(LS_ACCOUNTS, JSON.stringify(accounts.value))
  }

  /** 清理指向「已不存在的账号」的绑定（默认账号 / 本标签页选择） */
  function pruneMissing() {
    if (tabUid.value && !accounts.value.some((a) => a.uid === tabUid.value)) {
      tabUid.value = ''
      ssDel(SS_ACTIVE_UID)
    }
    if (defaultUid.value && !accounts.value.some((a) => a.uid === defaultUid.value)) {
      defaultUid.value = ''
      lsDel(LS_DEFAULT_UID)
    }
  }

  function upsert(acc: Pick<NgaAccount, 'uid' | 'uname' | 'cid'>) {
    // 显示名：uname 是 GBK 百分号编码，按字节还原（见 decodeCookieUname），无 uname 时用 uid
    const label = decodeCookieUname(acc.uname) || acc.uid
    const existing = accounts.value.find((a) => a.uid === acc.uid)
    /** 是否为本机导入的**第一个**账号（列表为空） */
    const isFirst = accounts.value.length === 0
    if (existing) {
      existing.uname = acc.uname
      existing.cid = acc.cid
      existing.label = label
    } else {
      accounts.value.push({ ...acc, label })
    }
    persistAccounts()
    // 第一个导入的账号直接设为默认账号：新开标签页/其他标签页一打开就是它，
    // 不必再手动点星标（用户要求 2026-12-12）。之后导入的账号不抢默认设置。
    if (isFirst) setDefault(acc.uid)
    // 导入/更新即在本标签页切换为该账号，页面数据随之刷新（用户手势）
    switchTo(acc.uid, 'user')
  }

  function remove(uid: string) {
    accounts.value = accounts.value.filter((a) => a.uid !== uid)
    persistAccounts()
    // 删除的若是默认账号 / 本标签页选择，一并解除绑定
    if (defaultUid.value === uid) {
      defaultUid.value = ''
      lsDel(LS_DEFAULT_UID)
    }
    if (tabUid.value === uid) {
      tabUid.value = ''
      ssDel(SS_ACTIVE_UID)
    }
    markChange('user')
  }

  /**
   * 切换本标签页的账号。
   *
   * 只写 sessionStorage——**不影响其他标签页**（这正是多标签多账号的基础）。
   *
   * @param source 变更来源。默认 `auto`（程序化）——**路由跳转期间会被拒绝**，
   *   因为「路由跳转不得造成账号切换」；用户手势请显式传 `'user'`。
   */
  function switchTo(uid: string, source: AccountChangeSource = 'auto') {
    // 路由跳转期间的程序化切换一律拒绝（防止「点个链接就换号」）
    if (source === 'auto' && navPending) {
      console.warn('[accounts] 路由跳转期间拒绝程序化账号切换：', uid)
      return
    }
    if (accounts.value.some((a) => a.uid === uid)) {
      tabUid.value = uid
      ssSet(SS_ACTIVE_UID, uid)
      markChange(source)
    }
  }

  /** 设为默认账号（新开标签页的初始账号；本标签页不受影响，除非它也在跟随默认） */
  function setDefault(uid: string) {
    if (!accounts.value.some((a) => a.uid === uid)) return
    defaultUid.value = uid
    lsSet(LS_DEFAULT_UID, uid)
    markChange('user')
  }

  /** 取消默认账号（各标签页回落到账号列表首个） */
  function clearDefault() {
    defaultUid.value = ''
    lsDel(LS_DEFAULT_UID)
    markChange('user')
  }

  /** 本标签页放弃显式选择，重新跟随默认账号 */
  function followDefault() {
    tabUid.value = ''
    ssDel(SS_ACTIVE_UID)
    markChange('user')
  }

  /**
   * 强制回写本标签页的账号绑定。
   *
   * **仅供路由守卫使用**：路由跳转后若检测到账号绑定被**非用户手势**改动
   * （如组件在路由监听里误调 `switchTo`），据此回滚到跳转前的账号，
   * 保证「路由跳转不造成账号切换」。
   */
  function restoreTabUid(uid: string) {
    tabUid.value = uid
    if (uid) ssSet(SS_ACTIVE_UID, uid)
    else ssDel(SS_ACTIVE_UID)
    markChange('auto')
  }

  /** userinfo 自查后回填显示名（导入时用户名非必要字段） */
  function updateLabel(uid: string, label: string) {
    const acc = accounts.value.find((a) => a.uid === uid)
    if (acc && label) {
      acc.label = label
      persistAccounts()
    }
  }

  /**
   * 设置某账号的自动签到 / 自动完成任务开关（按账号配置，跨标签页共享）。
   *
   * 写显式布尔值（关闭也写 false），迁移逻辑不会再把旧全局开关套到它身上。
   */
  function setAuto(uid: string, patch: Pick<Partial<NgaAccount>, 'autoCheckIn' | 'autoMission'>) {
    const acc = accounts.value.find((a) => a.uid === uid)
    if (!acc) return
    if (patch.autoCheckIn !== undefined) acc.autoCheckIn = patch.autoCheckIn === true
    if (patch.autoMission !== undefined) acc.autoMission = patch.autoMission === true
    persistAccounts()
  }

  /** 记录一次账号变更（计数 + 来源） */
  function markChange(source: AccountChangeSource) {
    changeSeq.value++
    if (source === 'user') userChangeSeq.value++
    lastChangeSource.value = source
  }

  /**
   * 标记「进入路由跳转」（由路由守卫调用）。
   *
   * 跳转期间的程序化账号切换会被 `switchTo` 拒绝——这是「路由跳转不造成
   * 账号切换」的第一道防线（预防，而非事后回滚）。
   *
   * 幂等：重定向时可能连续调用多次，只记录**首次**进入时的变更计数。
   */
  function beginNavigation() {
    if (navPending) return
    navPending = true
    navStartUserSeq = userChangeSeq.value
  }

  /**
   * 标记「路由跳转结束」（由路由守卫调用）。
   *
   * 关闭跳转窗口，并做兜底检查：若跳转期间账号绑定被**非用户手势**地改动
   * （绕过 `switchTo` 的直接写入等），回滚到跳转前的绑定。
   *
   * @param snapshotTabUid 跳转前的本标签页绑定
   */
  function endNavigation(snapshotTabUid?: string) {
    if (!navPending) return
    navPending = false
    if (snapshotTabUid === undefined) return
    // 跳转期间绑定被改动，且期间**没有**用户手势 → 判定为路由副作用，回滚。
    // （直接比对绑定值，故绕过 switchTo 的直接写入也能被捕获）
    const hasUserChange = userChangeSeq.value !== navStartUserSeq
    if (!hasUserChange && tabUid.value !== snapshotTabUid) {
      restoreTabUid(snapshotTabUid)
    }
  }

  // 跨标签页同步共享部分（凭据列表 / 默认账号）。
  // `storage` 事件只在**其他**标签页写入时触发，当前页写入需自行更新（已做）。
  if (typeof window !== 'undefined') {
    window.addEventListener('storage', (e) => {
      if (e.key === null) {
        // localStorage.clear()：账号与默认账号一并清空
        accounts.value = []
        defaultUid.value = ''
        tabUid.value = ''
        ssDel(SS_ACTIVE_UID)
        crossTabRev.value++
        return
      }
      if (e.key === LS_ACCOUNTS) {
        accounts.value = loadAccounts()
        pruneMissing()
        crossTabRev.value++
        return
      }
      if (e.key === LS_DEFAULT_UID) {
        defaultUid.value = e.newValue ?? ''
        pruneMissing()
        crossTabRev.value++
      }
    })
  }

  return {
    accounts,
    defaultUid,
    tabUid,
    activeUid,
    active,
    crossTabRev,
    changeSeq,
    userChangeSeq,
    lastChangeSource,
    hasTabChoice,
    isDefault,
    upsert,
    remove,
    switchTo,
    setDefault,
    clearDefault,
    followDefault,
    restoreTabUid,
    beginNavigation,
    endNavigation,
    updateLabel,
    setAuto,
  }
})
