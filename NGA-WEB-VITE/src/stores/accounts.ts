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
}

const LS_ACCOUNTS = 'nga-web-vite:accounts'
const LS_ACTIVE = 'nga-web-vite:active-uid'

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

function load(): NgaAccount[] {
  try {
    const raw = localStorage.getItem(LS_ACCOUNTS)
    return raw ? (JSON.parse(raw) as NgaAccount[]) : []
  } catch {
    return []
  }
}

export const useAccountsStore = defineStore('accounts', () => {
  const accounts = ref<NgaAccount[]>(load())
  const activeUid = ref<string>(localStorage.getItem(LS_ACTIVE) ?? '')

  const active = computed<NgaAccount | undefined>(() =>
    accounts.value.find((a) => a.uid === activeUid.value),
  )

  function persist() {
    localStorage.setItem(LS_ACCOUNTS, JSON.stringify(accounts.value))
    localStorage.setItem(LS_ACTIVE, activeUid.value)
  }

  function upsert(acc: Pick<NgaAccount, 'uid' | 'uname' | 'cid'>) {
    const label = decodeURIComponent(acc.uname || acc.uid)
    const existing = accounts.value.find((a) => a.uid === acc.uid)
    if (existing) {
      existing.uname = acc.uname
      existing.cid = acc.cid
      existing.label = label
    } else {
      accounts.value.push({ ...acc, label })
    }
    // 导入/更新即切换为活跃账号，页面数据随之刷新
    activeUid.value = acc.uid
    persist()
  }

  function remove(uid: string) {
    accounts.value = accounts.value.filter((a) => a.uid !== uid)
    if (activeUid.value === uid) activeUid.value = accounts.value[0]?.uid ?? ''
    persist()
  }

  function switchTo(uid: string) {
    if (accounts.value.some((a) => a.uid === uid)) {
      activeUid.value = uid
      persist()
    }
  }

  /** userinfo 自查后回填显示名（导入时用户名非必要字段） */
  function updateLabel(uid: string, label: string) {
    const acc = accounts.value.find((a) => a.uid === uid)
    if (acc && label) {
      acc.label = label
      persist()
    }
  }

  return { accounts, activeUid, active, upsert, remove, switchTo, updateLabel }
})
