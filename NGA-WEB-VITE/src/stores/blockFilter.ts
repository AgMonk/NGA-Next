/**
 * 屏蔽规则仓库（本地过滤层）
 *
 * 规则仍以 `ucp get_block_word` 的两行配置为唯一来源（与官方 App 互通），
 * store 只负责「按账号拉一次、编译成匹配器、提供命中查询」。
 *
 * 过滤在展示层发生：调用方拿 `matchTopic` / `matchReply` 的结果决定是否渲染占位，
 * **不要删原始数组**，否则楼层号、分页、只看模式会错位。
 *
 * 一次性豁免（`exemptOnce`）只在当前浏览器会话里生效：用户点「展开」后该项重新出现，
 * 刷新即恢复屏蔽。key 形如 `tid:<tid>` / `pid:<pid>`。
 */
import { computed, reactive, ref } from 'vue'
import { defineStore } from 'pinia'
import { fetchBlockConfig } from '@/api/privacy'
import {
  compileRules,
  EMPTY_RULES,
  matchAuthor,
  matchKeywords,
  type BlockHit,
  type CompiledRules,
} from '@/utils/blockMatch'

export type { BlockHit }

export interface BlockableTopic {
  tid: number
  subject?: string
  author?: string
  authorid?: number
}

export interface BlockableReply {
  pid: number
  lou: number
  subject?: string
  content?: string
  authorid?: number
  /** 作者名（楼层数据里可能没有，调用方可从 users 表补上） */
  author?: string
}

const ENABLED_KEY = 'nga-next:block-filter:enabled'

export const useBlockFilterStore = defineStore('blockFilter', () => {
  /** 总开关（本地），关掉后所有查询都返回空命中，便于排查误伤 */
  const enabled = ref(localStorage.getItem(ENABLED_KEY) !== '0')
  const rules = ref<CompiledRules>({ ...EMPTY_RULES })
  /** 当前规则对应的账号；切号后重新拉取 */
  const rulesUid = ref('')
  const loading = ref(false)
  const failed = ref(false)
  /** 会话内一次性豁免 */
  const exempt = reactive(new Set<string>())

  const active = computed(() => enabled.value && rules.value.enabled && (rules.value.keywords.length > 0 || rules.value.uids.size > 0 || rules.value.names.size > 0))

  function setEnabled(v: boolean) {
    enabled.value = v
    localStorage.setItem(ENABLED_KEY, v ? '1' : '0')
  }

  /** 按账号加载规则（同一账号只请求一次；失败不阻塞页面，下次进入再试） */
  async function ensure(uid?: string) {
    if (!uid) return
    if (rulesUid.value === uid || loading.value) return
    loading.value = true
    failed.value = false
    try {
      const cfg = await fetchBlockConfig(uid)
      rules.value = compileRules(cfg.keywords, cfg.users, enabled.value)
      rulesUid.value = uid
      exempt.clear()
    } catch {
      failed.value = true
    } finally {
      loading.value = false
    }
  }

  /** 设置页保存后调用：丢弃缓存，下次调用 ensure 重新拉取 */
  function invalidate() {
    rulesUid.value = ''
    rules.value = { ...EMPTY_RULES }
  }

  function isExempt(key: string) {
    return exempt.has(key)
  }
  function exemptOnce(key: string) {
    exempt.add(key)
  }

  function matchTopic(row: BlockableTopic): BlockHit[] {
    if (!active.value || isExempt(`tid:${row.tid}`)) return []
    const hits = [
      ...matchKeywords(row.subject, rules.value, 'subject'),
      ...matchAuthor(row.authorid, row.author, rules.value),
    ]
    return hits
  }

  function matchReply(item: BlockableReply): BlockHit[] {
    if (!active.value || isExempt(`pid:${item.pid}`)) return []
    return [
      ...matchKeywords(item.subject, rules.value, 'subject'),
      ...matchKeywords(item.content, rules.value, 'content'),
      ...matchAuthor(item.authorid, item.author, rules.value),
    ]
  }

  /** 规则概要：设置页/占位条提示用 */
  const summary = computed(() => ({
    keywords: rules.value.keywords.length,
    users: rules.value.uids.size + rules.value.names.size,
  }))

  return {
    enabled,
    active,
    loading,
    failed,
    summary,
    setEnabled,
    ensure,
    invalidate,
    isExempt,
    exemptOnce,
    matchTopic,
    matchReply,
  }
})
