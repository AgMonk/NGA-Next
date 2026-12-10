/**
 * `[pid]` 回复速览弹窗的状态（全局单例）
 *
 * 背景：BBCode 正文里的 `[pid=<pid>]` 原本只负责「跳转到那一楼」（to=1 定位）。
 * 用户要求在该链接后面加一个 `+` 按钮，点开后用**非 to=1** 的 `read.php?pid=` 直接取
 * 单条回复内容弹窗显示；在弹窗内继续点某个块里的 `+`，就把新取的回复插到那块**上方**
 * （引用链一层层往上叠，符合「被引用的帖子在前」的阅读顺序）。
 *
 * 状态放在 store 而不是组件里：`BbsCodeRender` 是递归渲染函数组件，正文、引用、评论
 * 里到处是 `[pid]`，共用一个弹窗最省事（也避免每层实例各弹一个框）。
 */
import { defineStore } from 'pinia'
import { reactive, ref } from 'vue'
import { fetchReplyByPid, type ReplyItem, type TopicUser } from '@/api/topicRead'
import { explainInvisibleReply, type InvisibleReason } from '@/api/replyDiagnosis'
import { NgaApiError, NgaRateLimitError } from '@/api/http'
import { useAccountsStore } from '@/stores/accounts'

export interface PidPeekBlock {
  /** 列表内唯一键（同一 pid 重复点击不新增，故与 pid 一一对应） */
  key: number
  pid: number
  loading: boolean
  error: string
  /** 取不到回复时再问服务端「为什么」（只读 prepare 诊断，见 api/replyDiagnosis） */
  reason?: InvisibleReason
  tid?: number
  subject?: string
  reply?: ReplyItem
  users: Record<number, TopicUser>
  anonymous: Record<number, string>
}

let seq = 0

export const usePidPeekStore = defineStore('pidPeek', () => {
  const visible = ref(false)
  const blocks = ref<PidPeekBlock[]>([])
  /** 最近插入的块，供弹窗滚动到它（插在上方时视线要跟上） */
  const lastInsertedKey = ref(0)
  const accounts = useAccountsStore()

  function errorTextOf(e: unknown): string {
    if (e instanceof NgaRateLimitError) return e.message
    if (e instanceof NgaApiError) return e.message
    return e instanceof Error ? e.message : String(e)
  }

  /**
   * 取不到回复时再问服务端一次「为什么」。
   *
   * 弹窗里只有 pid（没有待查楼的 tid/fid），`explainInvisibleReply` 会先用
   * `read.php?pid=` 的 `__T` 补齐归属，再发只读 prepare；未登录时直接跳过
   * （prepare 没有身份只会回 2048）。每个块只诊断一次，不随渲染重复请求。
   */
  async function loadReason(block: PidPeekBlock) {
    if (!accounts.active || block.reason) return
    const reason = await explainInvisibleReply(block.pid, { tid: block.tid })
    if (reason) block.reason = reason
  }

  async function load(block: PidPeekBlock) {
    block.loading = true
    block.error = ''
    block.reason = undefined
    try {
      const res = await fetchReplyByPid(block.pid)
      block.tid = res.tid
      block.subject = res.subject
      block.reply = res.reply
      block.users = res.users
      block.anonymous = res.anonymous
    } catch (e) {
      block.error = errorTextOf(e)
      void loadReason(block)
    } finally {
      block.loading = false
    }
  }

  /**
   * 插入一条回复块并开始加载。
   *
   * @param aboveKey 插到该块**上方**；null 表示插到列表最前（弹窗首次打开）
   */
  function insert(aboveKey: number | null, pid: number) {
    if (!Number.isFinite(pid) || pid <= 0) return
    const existed = blocks.value.find((b) => b.pid === pid)
    if (existed) {
      // 同一楼已在列表里：不重复插，只把它滚进视野
      lastInsertedKey.value = existed.key
      return
    }
    // 必须是 reactive 代理：后续 load() 的写入要通过代理才能触发视图更新
    // （直接改原始对象，数据虽在但渲染停在「加载中…」）
    const block = reactive<PidPeekBlock>({
      key: ++seq,
      pid,
      loading: true,
      error: '',
      users: {},
      anonymous: {},
    })
    if (aboveKey == null) blocks.value.unshift(block)
    else {
      const idx = blocks.value.findIndex((b) => b.key === aboveKey)
      blocks.value.splice(idx < 0 ? 0 : idx, 0, block)
    }
    lastInsertedKey.value = block.key
    void load(block)
  }

  /** 从正文 `[pid]` 旁的 `+` 打开（重置为只含这一条的列表） */
  function open(pid: number) {
    blocks.value = []
    visible.value = true
    insert(null, pid)
  }

  /** 弹窗内继续展开：插到当前块上方 */
  function expandAbove(aboveKey: number, pid: number) {
    insert(aboveKey, pid)
  }

  function close() {
    visible.value = false
  }

  /** 重新拉取失败的块 */
  function retry(key: number) {
    const b = blocks.value.find((x) => x.key === key)
    if (b) void load(b)
  }

  return { visible, blocks, lastInsertedKey, open, expandAbove, close, retry }
})
