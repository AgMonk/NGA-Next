<script setup lang="ts">
/**
 * 主题详情页（阅读 + 页面级写操作：回复 / 收藏 / 举报 / 投票 / 道具）
 *
 * 数据：`read.php?tid=&page=&authorid=&__output=8`（截断降级 HTML 解析，见 api/topicRead.ts）。
 * 路由：`/topic/:tid`；query `page`（数字或 `e`=末页）、`authorid`（只看作者）、
 * `anonym`（只看匿名：该楼 pid，走官方 `read.php?tid=&pid=&opt=512`）；
 * query `pid` 触发官方 `to=1` 定位（换算页码后站内跳转，nga-web.conf 302→JSON 已就绪）。
 * 锚点：`#P<pid>` 定位楼层、`#F<lou>` 定位楼层号。
 *
 * 键盘快捷键（焦点在任何输入框/弹层打开时不生效）：
 * `w`/`s` 上下滚动 1/3 屏，`Shift+w`/`Shift+s` 顶部/底部；
 * `a`/`d` 上一页/下一页，`Shift+a`/`Shift+d` 第一页/末页；
 * `R` 回复该主题，`Shift+R` 刷新；`Q` 退出到主题所属版面。
 */
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchReplyLocation, fetchTopic, type ReplyItem, type TopicDetail } from '@/api/topicRead'
import type { QuotedPreview, SendPostResult } from '@/api/post'
import { explainInvisibleReply, floorLocationFailureText } from '@/api/replyDiagnosis'
import TopicReplyItem from '@/components/TopicReplyItem.vue'
import QuickReplyDialog from '@/components/QuickReplyDialog.vue'
import CommentDialog from '@/components/CommentDialog.vue'
import FavorTopicDialog from '@/components/FavorTopicDialog.vue'
import ReportDialog from '@/components/ReportDialog.vue'
import ItemUseDialog from '@/components/ItemUseDialog.vue'
import AnonymousRevealDialog from '@/components/AnonymousRevealDialog.vue'
import VoteBlock from '@/components/VoteBlock.vue'
import BlockedPlaceholder from '@/components/BlockedPlaceholder.vue'
import SelectedTextMenu from '@/components/SelectedTextMenu.vue'
import { decodeBase64Strict, isBase64Decodable } from '@/utils/base64'
import {
  escapeSelectedForQuote,
  floorContentOfRange,
  restoreSelectionText,
} from '@/utils/selectionQuote'
import { useBlockFilterStore } from '@/stores/blockFilter'
import type { BlockHit } from '@/utils/blockMatch'
import { stripSubjectTags } from '@/utils/subjectTags'
import { useAccountsStore } from '@/stores/accounts'

const route = useRoute()
const router = useRouter()
const accounts = useAccountsStore()
/** 本地屏蔽（`ucp get_block_word` 两行规则）：命中楼层渲染占位，保留 lou 与分页 */
const blockFilter = useBlockFilterStore()
function exemptFloor(item: ReplyItem) {
  blockFilter.exemptOnce(`pid:${item.pid}`)
}
function openBlockRules() {
  void router.push({ name: 'settings', query: { tab: 'privacy' } })
}

const loading = ref(false)
const errorText = ref('')
const detail = ref<TopicDetail>()
/** 收藏（收藏夹选择）弹窗：`favorPid=0` 收藏整帖，非 0 收藏该楼层 */
const favorVisible = ref(false)
const favorPid = ref(0)
/** 被收藏楼层的展示标识（取楼层号，缺省用 pid） */
const favorFloorLabel = computed(() => {
  if (!favorPid.value) return ''
  const reply = detail.value?.items.find((r) => r.pid === favorPid.value)
  return reply && reply.lou > 0 ? `${reply.lou} 楼` : ''
})

function openFavor(pid = 0) {
  favorPid.value = pid
  favorVisible.value = true
}

/**
 * 举报主题：主楼 `pid=0`（`ReportDialog` 的契约就是「主楼传 0」）。
 *
 * 楼层举报入口在 `TopicReplyItem` 的「更多 → 举报」里，两者共用同一个弹窗组件；
 * 预置理由按 `fid` 取，故这里必须把当前主题的 `fid` 传下去。
 */
const reportVisible = ref(false)

function openReport() {
  if (!detail.value) return
  reportVisible.value = true
}

/** 楼层「道具」弹窗：目标来自被点击的那一楼（对人 = 楼作者，对贴 = tid/pid） */
const itemUseVisible = ref(false)
const itemUseFloor = ref<{ tid: number; pid: number; authorid: number } | null>(null)
/** 该楼作者昵称（仅用于弹窗文案；匿名/已注销时留空） */
const itemUseAuthorName = computed(() => {
  const a = itemUseFloor.value
  if (!a || a.authorid <= 0) return ''
  return detail.value?.users[a.authorid]?.username || ''
})
/** 楼层标识（如「3 楼」），主楼不算楼层号 */
const itemUseFloorLabel = computed(() => {
  const pid = itemUseFloor.value?.pid
  if (!pid) return ''
  const reply = detail.value?.items.find((r) => r.pid === pid)
  return reply && reply.lou > 0 ? `${reply.lou} 楼` : ''
})

function openItemUse(payload: { tid: number; pid: number; authorid: number }) {
  itemUseFloor.value = payload
  itemUseVisible.value = true
}

const PAGE_SIZE_FALLBACK = 20
const rowsPage = computed(() => detail.value?.rowsPage ?? PAGE_SIZE_FALLBACK)

/** query.page：数字或 'e'（末页） */
function pageParam(r = route): number | string | undefined {
  const raw = r.query.page
  if (typeof raw !== 'string' || raw === '') return undefined
  if (raw === 'e') return 'e'
  const n = Number(raw)
  return Number.isFinite(n) && n > 0 ? n : undefined
}

/* ── 锚点对齐（图片异步撑开高度，滚动容易偏）──────────────────────── */

/**
 * 页面滚动容器：`el-container` 布局下由 `el-main.app-main` 承担滚动，
 * 不是 window。锚点修正必须作用在这个元素上。
 */
function scrollBox(): HTMLElement | null {
  return document.querySelector<HTMLElement>('.app-main')
}

/** 把锚点元素拉到滚动容器顶部（1px 容差，避免与浏览器原生滚动打架） */
function alignAnchor(el: HTMLElement) {
  const box = scrollBox()
  if (box) {
    const delta = el.getBoundingClientRect().top - box.getBoundingClientRect().top
    if (Math.abs(delta) > 1) box.scrollTop += delta
    return
  }
  const delta = el.getBoundingClientRect().top
  if (Math.abs(delta) > 1) window.scrollBy(0, delta)
}

/** 当前锚点校正循环的 rAF 句柄与停止函数（新一次定位或卸载时清掉） */
let anchorRaf = 0
let stopAnchorWatch: (() => void) | undefined

function cancelAnchorWatch() {
  if (anchorRaf) cancelAnimationFrame(anchorRaf)
  anchorRaf = 0
  stopAnchorWatch?.()
  stopAnchorWatch = undefined
}

/**
 * 滚动到锚点并**持续盯住它**。
 *
 * 楼层里的图片（尤其 `[r]` 浮动图、懒加载图）在滚动后才加载完成，页面高度
 * 变化会把锚点顶偏几十到几百像素——这正是"滚动有偏差"的根因。所以这里不用
 * `scrollIntoView({behavior:'smooth'})`（平滑动画期间高度一变就落空），改为：
 * 先瞬时对齐，再在短窗口内逐帧把锚点拉回顶部。
 *
 * 停止条件（2026-12-10 加固，用户反馈"从收藏夹跳楼层没滚到位"）：
 * - 布局连续 **1.5s** 没有任何位移（原 700ms：懒加载图片常在 700ms 之后才撑开高度，
 *   循环已经退出，楼层就被顶到屏幕外了）；
 * - 或超过 8s 兜底；
 * - 目标楼层的图片 `load/error` 时立即补一次对齐（不等下一帧判定）；
 * - 用户一旦自己滚动/按键就立刻放手。
 *
 * @returns 是否找到并开始盯住锚点（false = 该 pid 不在当前 DOM 里）
 */
async function scrollToAnchor(hash: string): Promise<boolean> {
  if (!hash) return false
  await nextTick()
  cancelAnchorWatch()

  const raw = hash.slice(1)
  // 官方链接是 `#pid<pid>Anchor`，本站锚点是 `#P<pid>` / `#F<lou>`；前者换算成后者
  let el = document.getElementById(raw)
  if (!el) {
    const m = /^(?:P|pid)(\d+)/i.exec(raw)
    if (m) el = document.getElementById(`P${m[1]}`)
  }
  if (!el) return false
  scrolledHash = hash

  const target = el
  alignAnchor(target)

  const deadline = Date.now() + 8000
  let stableSince = Date.now()
  let lastTop = target.getBoundingClientRect().top

  const tick = () => {
    const top = target.getBoundingClientRect().top
    if (Math.abs(top - lastTop) > 1) {
      lastTop = top
      stableSince = Date.now()
    }
    const box = scrollBox()
    const anchorTop = box ? top - box.getBoundingClientRect().top : top
    if (Math.abs(anchorTop) > 1) alignAnchor(target)

    const settled = Date.now() - stableSince > 1500
    if (settled || Date.now() > deadline) {
      cancelAnchorWatch()
      return
    }
    anchorRaf = requestAnimationFrame(tick)
  }
  anchorRaf = requestAnimationFrame(tick)

  // 目标楼层（及其上方）图片加载会改变高度：加载完立刻补一次对齐，不等 1.5s 判定
  const imgs = [...document.querySelectorAll<HTMLImageElement>(`.reply-item img`)]
  const onImg = () => {
    lastTop = -1e9 // 强制下一帧重算并顺延稳定计时
    alignAnchor(target)
  }
  for (const img of imgs) {
    if (img.complete) continue
    img.addEventListener('load', onImg, { once: true })
    img.addEventListener('error', onImg, { once: true })
  }

  // 用户主动滚动/按键即停止校正，避免"抢滚动条"
  const box = scrollBox()
  const events: Array<keyof HTMLElementEventMap> = ['wheel', 'touchstart', 'keydown']
  const stop = () => cancelAnchorWatch()
  for (const ev of events) (box ?? window).addEventListener(ev, stop, { passive: true, once: true })
  stopAnchorWatch = () => {
    for (const ev of events) (box ?? window).removeEventListener(ev, stop)
    for (const img of imgs) {
      img.removeEventListener('load', onImg)
      img.removeEventListener('error', onImg)
    }
  }
  return true
}

/**
 * 定位到 `hash` 并给出失败反馈。
 *
 * 之前锚点在当前页找不到时是静默返回，用户只看到"跳到主题却停在顶部"，
 * 分不清是没滚动还是楼层不在（已删/审核中/被屏蔽），故这里显式提示一次。
 *
 * 锚点是 `#P<pid>` 时还能再往前一步：用该 pid 发一次只读 prepare，让服务端说出
 * 具体原因（如 `58:此回复被锁定`），比"可能已删除、审核中或被屏蔽"这种猜测有用。
 * `tid`/`fid` 这里已从 `detail` 拿到，诊断只多一个请求。
 */
async function scrollAndReport(hash: string) {
  // 先收掉 v-loading 遮罩再滚：遮罩盖住页面时，滚动视觉上像没生效
  loading.value = false
  const ok = await scrollToAnchor(hash)
  if (ok || !hash) return
  const m = /^#(?:P|pid)(\d+)/i.exec(hash)
  const pid = m ? Number(m[1]) : 0
  if (!pid) {
    ElMessage.warning('找不到对应楼层')
    return
  }
  const reason = await explainInvisibleReply(pid, { tid: detail.value?.tid, fid: detail.value?.fid })
  ElMessage.warning(floorLocationFailureText(reason))
}

async function load() {
  const tid = Number(route.params.tid)
  if (!Number.isFinite(tid) || tid <= 0) {
    errorText.value = '无效的主题 ID'
    return
  }
  // 屏蔽规则随账号拉取（同一账号只请求一次）
  void blockFilter.ensure(accounts.activeUid)
  loading.value = true
  errorText.value = ''
  try {
    const requested = pageParam()
    // `page=e` 的末页换算已收敛到 fetchTopic（服务端未归一/降级丢总页数时会复核第 1 页），
    // 这里拿到的一定是真实页码，不会再出现"地址栏变 page=1"。
    detail.value = await fetchTopic(tid, requested, authoridParam(), anonymParam())
    // 展示页码以服务端归一结果为准（page=e 会换算为实际末页）
    const p = detail.value.page
    if (pageParam() !== p) {
      // ⚠️ 必须带回 `hash`：不带 hash 的 replace 会把 `#P<pid>` 抹掉，
      // 于是「路由 hash 高亮楼层 pid」失效（用户实测问题，2026-12-10）。
      void router.replace({
        query: { ...route.query, page: String(p) },
        hash: route.hash || undefined,
      })
    }
    document.title = `${detail.value.subject || '主题详情'} · NGA-Next Web`
    // 记录已加载的「tid|实际页|作者筛选|只看匿名」，供 syncLoad 识别"只是 URL 归一"的重复导航
    loadedKey = pageKey(tid, p, authoridParam(), anonymParam())
    await scrollAndReport(route.hash)
  } catch (e) {
    errorText.value = e instanceof Error ? e.message : String(e)
    detail.value = undefined
  } finally {
    loading.value = false
  }
}

/**
 * 投票 / 投注成功后的「原地刷新」：重拉同一页替换 `detail`。
 *
 * 不走 `load()`：它会开 v-loading 遮罩并重做锚点校正，投票块在页面顶部，
 * 遮罩一闪 + 跳回旧楼层对用户是多余动作；这里静默换数据，统计（票数/投注额）即刻更新。
 */
async function refreshQuiet() {
  const d = detail.value
  if (!d) return
  try {
    detail.value = await fetchTopic(d.tid, d.page, authoridParam(), anonymParam())
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  }
}

function authoridParam(): number | undefined {
  const raw = route.query.authorid
  if (typeof raw !== 'string' || raw === '') return undefined
  const n = Number(raw)
  return Number.isFinite(n) && n > 0 ? n : undefined
}

/**
 * `query.anonym`：楼层「只看(匿名)」的锚点回复 pid。
 *
 * 官方楼层菜单对匿名楼把「只看作者」换成 `read.php?tid=&pid=&opt=512`
 * （read.js 菜单 23 的 `type & 262144` 分支），故这里把 pid 作为请求参数下传。
 */
function anonymParam(): number | undefined {
  const raw = route.query.anonym
  if (typeof raw !== 'string' || raw === '') return undefined
  const n = Number(raw)
  return Number.isFinite(n) && n > 0 ? n : undefined
}

/** 「同一份数据」的标识：tid + 实际页码 + 作者筛选 + 只看匿名 */
const pageKey = (tid: number, page: number, authorid?: number, anonym?: number) =>
  `${tid}|${page}|${authorid ?? ''}|${anonym ?? ''}`

/**
 * 当前「只看」状态，传给楼层组件：已在只看中就不再展示只看类入口。
 * 两者互斥（filterAuthor / onFilterAnonymous 会清掉对方），故同时存在时以作者筛选为准。
 */
const onlyView = computed<'author' | 'anonymous' | null>(() => {
  if (authoridParam()) return 'author'
  if (anonymParam()) return 'anonymous'
  return null
})

/** 楼层槽位：有 item 为正常楼层，无 item 为「当前账号看不到的楼层」占位 */
interface FloorSlot {
  key: string
  lou: number
  item?: ReplyItem
  /** 本地屏蔽命中：有值时渲染占位条（楼层号保留，展开后可恢复） */
  hits?: BlockHit[]
}

/**
 * 按「总楼层数 + 当前页」补齐不可见楼层占位。
 *
 * 依据（实测 2026-12-10，tid=48045991 第 3 页）：本页 `__R` 只有 19 条，lou 从 40 到 59 中间缺 55，
 * 而 `__ROWS=1399` 恰为最大 lou（1398）+1 —— 即**楼层号是固定槽位**，看不见的楼层
 * （审核中 / 审核不通过 / 隐藏 / 已删）不返回行，但槽位仍在，服务端总分页也按槽位算。
 *
 * 于是：本页应覆盖 `[(page-1)*rowsPage, min(page*rowsPage-1, rows-1)]` 的连续 lou，
 * 缺哪一格补哪一格，正文给统一提示，避免楼层号"跳号"让人以为少加载了。
 *
 * 只在无筛选（全部楼层）时生效：只看作者/只看匿名的分页是**过滤后的偏移**，
 * 与 lou 槽位不对应，硬套会凭空造出占位。
 */
const floorSlots = computed<FloorSlot[]>(() => {
  const d = detail.value
  if (!d) return []
  const items = d.items ?? []
  /** 本地屏蔽：命中项标在槽位上（不删行，展开后按原 lou 恢复） */
  const applyBlock = (slots: FloorSlot[]): FloorSlot[] =>
    slots.map((s) => {
      if (!s.item) return s
      const hits = blockFilter.matchReply({
        ...s.item,
        // 楼层项本身没有作者名，补上 users 表里的用户名，名单里「只写用户名」的规则才能命中
        author: d.users?.[s.item.authorid]?.username,
      })
      return hits.length ? { ...s, hits } : s
    })
  if (onlyView.value) {
    return applyBlock(items.map((it) => ({ key: `${it.pid}-${it.lou}`, lou: it.lou, item: it })))
  }

  const size = d.rowsPage > 0 ? d.rowsPage : rowsPage.value
  const start = (d.page - 1) * size
  const end = Math.min(d.page * size - 1, d.rows - 1)
  if (!Number.isFinite(start) || start < 0 || end < start) {
    return applyBlock(items.map((it) => ({ key: `${it.pid}-${it.lou}`, lou: it.lou, item: it })))
  }
  const byLou = new Map<number, ReplyItem>()
  for (const it of items) byLou.set(it.lou, it)
  const slots: FloorSlot[] = []
  for (let lou = start; lou <= end; lou++) {
    const item = byLou.get(lou)
    slots.push({ key: item ? `${item.pid}-${lou}` : `hidden-${lou}`, lou, item })
    byLou.delete(lou)
  }
  // 理论上不该有越界行（服务端页与 lou 槽位一致）；真出现就按原样追加，不丢数据
  for (const [lou, item] of byLou) slots.push({ key: `${item.pid}-${lou}`, lou, item })
  return applyBlock(slots)
})
/** 最近一次成功加载的 pageKey（用于跳过 URL 归一引起的重复请求） */
let loadedKey = ''
/** 最近一次**已完成定位**的 hash（同一 hash 不重复滚动，换 pid 时才滚） */
let scrolledHash = ''

/**
 * query.pid 存在时先走官方 to=1 定位，换算页码后落到锚点（用户批准的新增要求）
 */
async function syncLoad() {
  const pidRaw = route.query.pid
  // 只要带 pid 就重新定位：不能因当前 hash 已有锚点就跳过，
  // 否则在页内点第二个 pid 时高亮会停在旧楼层（用户实测问题，2026-12-10）。
  if (typeof pidRaw === 'string' && pidRaw) {
    const pid = Number(pidRaw)
    if (Number.isFinite(pid) && pid > 0) {
      loading.value = true
      errorText.value = ''
      try {
        const loc = await fetchReplyLocation(pid)
        const targetTid = String(loc.tid || route.params.tid)
        const hash = loc.pid ? `#P${loc.pid}` : `#P${pid}`
        // 目标楼层就在**当前已加载的这一页**时不能走「replace → 等 watch 重新加载」：
        // watch 会命中下面的「已加载同一页」短路分支，既不再请求、也不滚动，
        // loading 就永远挂着（用户实测：页内点 to=1 链接卡 loading 且不滚动）。
        if (
          detail.value &&
          loadedKey === pageKey(Number(targetTid), loc.page, authoridParam(), anonymParam())
        ) {
          await router.replace({
            name: 'topic-read',
            params: { tid: targetTid },
            query: { ...route.query, page: String(loc.page), pid: undefined },
            hash,
          })
          // 先收掉遮罩再滚：v-loading 的 mask 会盖住页面，滚动视觉上像没生效
          loading.value = false
          await scrollAndReport(hash)
          return
        }
        await router.replace({
          name: 'topic-read',
          params: { tid: targetTid },
          query: { ...route.query, page: String(loc.page), pid: undefined },
          hash,
        })
        return // 换页：replace 触发 watch 走正常加载
      } catch {
        // to=1 定位失败也先发一次只读 reply prepare 问原因（审核中/锁定等），
        // 问不出结论再回退「找不到对应楼层」。
        const reason = await explainInvisibleReply(pid)
        errorText.value = floorLocationFailureText(reason)
        loading.value = false
        return
      }
    }
  }
  // URL 归一（`page=e` → 实际页码）会再触发一次 watch；数据已是同一页时直接跳过，
  // 否则每次末页跳转都要多发一次 read.php 请求（列表点回复数进末页时最明显）。
  const tid = Number(route.params.tid)
  const wanted = pageParam()
  const author = authoridParam()
  const anonym = anonymParam()
  if (detail.value && typeof wanted === 'number' && loadedKey === pageKey(tid, wanted, author, anonym)) {
    // 走到这里说明是「同页导航」（页内锚点、to=1 落到本页、或上一步 replace 的回声）：
    // 没有新数据要拉，但必须收掉 loading 并把锚点滚到位，否则遮罩会一直挂着。
    if (loading.value) loading.value = false
    if (route.hash && route.hash !== scrolledHash) await scrollAndReport(route.hash)
    return
  }
  await load()
}

/**
 * 翻页：**先把滚动容器瞬时拉回顶部，再切路由发请求**。
 *
 * 否则新一页渲染时浏览器会沿用上一页的滚动位置（还可能撞上锚点校正），
 * 用户看到的是"翻到新页却停在半中间"。瞬时（非平滑）是为了让请求发出前
 * 页面已经回顶，不出现"先看到旧页中部、再滑上去"的闪动。
 */
function changePage(p: number | 'e') {
  cancelAnchorWatch()
  const box = scrollBox()
  if (box) box.scrollTop = 0
  else window.scrollTo(0, 0)
  // 翻页不再沿用 pid（否则到新页又会被 to=1 定位拉回旧楼层）
  void router.push({ query: { ...route.query, page: String(p), pid: undefined } })
}

function filterAuthor(uid: number | string) {
  // 只看作者与只看(匿名) 互斥：两者都是「只看」，同时存在会互相打架
  const q: Record<string, string | undefined> = { ...route.query, authorid: String(uid), page: 'e' }
  delete q.anonym
  void router.push({ query: q })
}

/**
 * 取消只看：回到无筛选的第 1 页。
 *
 * 只看视角下页码是「该作者的第 N 页」，与全量楼层对不上（第 4 页可能是全量第 1 页），
 * 沿用旧页码会让人以为筛选还在；同时清掉锚点、先回顶（与翻页同一套手感）。
 */
function clearAuthorFilter() {
  cancelAnchorWatch()
  const box = scrollBox()
  if (box) box.scrollTop = 0
  else window.scrollTo(0, 0)
  const q = { ...route.query }
  delete q.authorid
  void router.push({ query: { ...q, page: '1' }, hash: undefined })
}

/** 楼层跳转：楼层号 → 页码 + #F 锚点 */
function jumpToFloor() {
  const max = Math.max(1, (detail.value?.rows ?? 1) - 1)
  ElMessageBox.prompt(`请输入楼层号（1 ~ ${max}）`, '楼层跳转', {
    inputType: 'number',
    inputErrorMessage: '请输入范围内的数字',
    inputValidator: (v: string) => {
      const n = Number(v)
      return Number.isFinite(n) && n >= 1 && n <= max
    },
  })
    .then(({ value }) => {
      const lou = Number(value)
      const page = Math.floor(lou / rowsPage.value) + 1
      void router.push({ query: { ...route.query, page: String(page) }, hash: `#F${lou}` })
    })
    .catch(() => undefined)
}

function copyText(text: string, label: string) {
  void navigator.clipboard
    .writeText(text)
    .then(() => ElMessage.success(`${label}已复制`))
    .catch(() => ElMessage.error('复制失败，请手动复制'))
}

function shareOfficial() {
  if (!detail.value) return
  copyText(`https://bbs.nga.cn/read.php?tid=${detail.value.tid}`, '官方地址')
}

function shareBbscode() {
  if (!detail.value) return
  const subject = stripSubjectTags(detail.value.subject) || '主题'
  copyText(`[tid=${detail.value.tid}]${subject}[/tid]`, '论坛代码')
}

function jumpPid(pid: number) {
  void router.push({ query: { ...route.query, pid: String(pid) } })
}

/**
 * 当前路由 hash 指向的楼层 pid。
 *
 * 兼容两种写法：本站自己的 `#P<pid>`，以及官方链接的 `#pid<pid>Anchor`
 * （用户从官方站点复制地址时常见）。
 */
const activePid = computed(() => {
  const m = /^#(?:P|pid)(\d+)/i.exec(route.hash)
  return m ? Number(m[1]) : undefined
})

/** 楼层「只看」筛选（来自楼层用户下拉） */
function onFilterAuthor(uid: number) {
  filterAuthor(uid)
}

/**
 * 楼层「只看(匿名)」：带上该楼 pid，由 `fetchTopic` 以官方
 * `read.php?tid=&pid=&opt=512` 形态取「只看该匿名回复」的视图。
 *
 * 匿名筛选与作者筛选互斥（都是「只看」，同时存在会各自过滤），故进入时清掉 authorid；
 * `page` 回到 1（筛选视角的页码与全量楼层不对应）。
 */
function onFilterAnonymous(pid: number) {
  cancelAnchorWatch()
  const box = scrollBox()
  if (box) box.scrollTop = 0
  else window.scrollTo(0, 0)
  const q: Record<string, string | undefined> = { ...route.query, anonym: String(pid), page: '1', pid: undefined }
  delete q.authorid
  void router.push({ query: q })
}

/** 匿名识破：目标来自匿名楼层「👤 → 识破匿名」，弹窗内选择实名用户后做楼层互补比对 */
const revealVisible = ref(false)
const revealTarget = ref<{ pid: number; lou: number; name: string } | null>(null)
function onRevealAnonymous(payload: { pid: number; lou: number; name: string }) {
  revealTarget.value = payload
  revealVisible.value = true
}

/** 取消只看(匿名)：与取消只看作者同一套手感（回第 1 页 + 回顶 + 清 hash） */
function clearAnonymousFilter() {
  cancelAnchorWatch()
  const box = scrollBox()
  if (box) box.scrollTop = 0
  else window.scrollTo(0, 0)
  const q = { ...route.query }
  delete q.anonym
  void router.push({ query: { ...q, page: '1' }, hash: undefined })
}

/**
 * 作者 IP 属地缓存（showIpLoc 开启时）：`ip-loc` 事件由楼层组件经
 * `utils/ipLoc.ts` 的串行队列回调写入，响应式驱动各楼层展示。
 */
const ipLocMap = reactive<Record<string, string | null>>({})
function onIpLoc(uid: string, loc: string | null) {
  ipLocMap[uid] = loc
}

/* ── 发帖 / 回复 / 评论：弹窗模式（完整模式跳 /post）──────────── */

/** 快捷回复弹窗（回复/引用）；`quoted` 直接用本页已加载的楼层数据，不额外请求 */
const quickVisible = ref(false)
const quickAction = ref<'reply' | 'quote'>('reply')
const quickPid = ref(0)
const quickQuoted = ref<QuotedPreview | null>(null)
/** 正文选区引用时替换官方引用正文的选中文本（已按 `[quote]` 规则转义）；普通引用为空串 */
const quickQuoteSelection = ref('')

/** 评论（贴条）弹窗目标 pid */
const commentVisible = ref(false)
const commentPid = ref(0)

/** 楼层标识（主楼为空，其余「N 楼」） */
function floorLabelOf(reply: ReplyItem | undefined): string | undefined {
  return reply && reply.lou > 0 ? `${reply.lou} 楼` : undefined
}

/** 在已加载的主题数据里找楼层（含楼中楼与热评），用于弹窗上下文 */
function findReply(pid: number): ReplyItem | undefined {
  const d = detail.value
  if (!d || !pid) return undefined
  for (const item of d.items) {
    if (item.pid === pid) return item
    for (const sub of [...(item.comments ?? []), ...(item.hotReplies ?? [])]) {
      if (sub.pid === pid) return sub
    }
  }
  return undefined
}

function previewOf(pid: number): QuotedPreview | null {
  const d = detail.value
  const reply = findReply(pid)
  if (!d || !reply) return null
  const author =
    reply.authorid < 0
      ? (d.anonymous[reply.authorid] ?? '匿名')
      : (d.users[reply.authorid]?.username ?? '')
  return {
    pid,
    authorid: reply.authorid,
    floorLabel: floorLabelOf(reply),
    author,
    timeText: reply.postdate,
    content: reply.content,
  }
}

function openReply(pid = 0) {
  quickAction.value = 'reply'
  quickPid.value = pid
  quickQuoted.value = pid ? previewOf(pid) : null
  quickQuoteSelection.value = ''
  quickVisible.value = true
}

/**
 * 打开引用弹窗：
 * - 普通引用（楼层按钮）不传 `selectedText`，走官方引用预填；
 * - 正文选区「引用」传入选中文本，替换官方引用块正文（`quoteSelection`）。
 */
function openQuote(pid: number, selectedText?: string) {
  if (!pid) return
  quickAction.value = 'quote'
  quickPid.value = pid
  quickQuoted.value = previewOf(pid)
  quickQuoteSelection.value = selectedText ? escapeSelectedForQuote(selectedText) : ''
  quickVisible.value = true
}

function openComment(pid: number) {
  if (!pid) return
  commentPid.value = pid
  commentVisible.value = true
}

/** 编辑只走完整模式（表单要回填原文，弹窗不合适） */
function openModify(pid: number) {
  if (!detail.value) return
  void router.push({
    name: 'post',
    query: {
      action: 'modify',
      tid: String(detail.value.tid),
      fid: String(detail.value.fid),
      ...(pid ? { pid: String(pid) } : {}),
      subject: detail.value.subject,
    },
  })
}

/** 第三方表情包上传：把当前主题作为附件图床，正文写入表情分类 JSON */
function openEmoteUpload() {
  const d = detail.value
  if (!d) return
  void router.push({
    name: 'third-party-emote-upload',
    query: {
      tid: String(d.tid),
      fid: String(d.fid),
      subject: d.subject,
    },
  })
}

/**
 * 发帖/评论成功：定位到新楼层。
 *
 * 不能只调 `jumpPid`：目标楼层就在**当前已加载页**时，`syncLoad` 的同页短路分支
 * 只滚动、不重新请求，新楼层不会出现在列表里（实测 2026-12-10 评论提交后页面无变化）。
 * 做法：先 `to=1` 换算页码 → 清掉 loadedKey 强制下一页导航走真实加载 →
 * replace 到目标页并带 `#P<pid>`。
 *
 * ⚠️ **必须退出「只看」状态**：`authorid`（只看作者）/ `anonym`（只看匿名）下，
 * 页码是**过滤后的偏移**（第 4 页可能是全量第 1 页），拿它去跳全量页码会错位；
 * 更关键的是刚发的楼层未必属于筛选对象，会被过滤掉从而"跳不到"（用户实测问题）。
 * 所以这里显式把两个筛选参数置空，回到全量楼层再定位。
 */
async function onPosted(result: SendPostResult) {
  ElMessage.success(result.message)
  if (!result.pid) {
    void load()
    return
  }
  try {
    const loc = await fetchReplyLocation(result.pid)
    loadedKey = ''
    await router.replace({
      name: 'topic-read',
      params: { tid: String(loc.tid || route.params.tid) },
      query: {
        ...route.query,
        page: String(loc.page),
        pid: undefined,
        // 只看作者 / 只看匿名的分页语义与全量不一致，且新楼层可能不在筛选集内
        authorid: undefined,
        anonym: undefined,
      },
      hash: `#P${result.pid}`,
    })
  } catch {
    // 定位失败（新楼层审核中等）也要刷新，至少能看到列表变化
    void load()
  }
}

const commentTarget = computed(() => {
  const reply = findReply(commentPid.value)
  const d = detail.value
  const author =
    reply && d
      ? reply.authorid < 0
        ? (d.anonymous[reply.authorid] ?? '匿名')
        : (d.users[reply.authorid]?.username ?? '')
      : ''
  return { floorLabel: floorLabelOf(reply), author }
})

/**
 * 自定义声望等级弹窗（__F.custom_level，参考 ts-nga-local showLevels）。
 *
 * 服务端给的等级表是「门槛声望值 → 等级名」（按 rank 降序）；单条文案读不出
 * 区间关系，故以表格展示每个等级对应的**声望区间**：
 * 最高档为 `rank 及以上`，其余档为 `rank ~ 上一档 rank-1`。
 */
const levelsVisible = ref(false)
const levelRows = computed(() => {
  const levels = detail.value?.customLevels ?? []
  return levels.map((l, i) => ({
    name: l.name,
    rank: l.rank,
    range: i === 0 ? `${l.rank} 及以上` : `${l.rank} ~ ${levels[i - 1].rank - 1}`,
  }))
})

function showLevels() {
  const levels = detail.value?.customLevels ?? []
  if (!levels.length) {
    ElMessage.warning('当前版面无自定义声望等级')
    return
  }
  levelsVisible.value = true
}

/* ── 键盘快捷键（w/s 滚动、a/d 翻页、Shift 组合、Shift+R 刷新）──────── */

/**
 * 目标是否可编辑元素：快捷键不能在任何输入框中生效。
 * 覆盖 `input`/`textarea`/`select` 与 contentEditable——分页 jumper、楼层跳转
 * prompt、快捷回复/评论等弹窗里的输入框都在此列。
 */
function isEditableTarget(t: EventTarget | null): boolean {
  const el = t instanceof HTMLElement ? t : null
  if (!el) return false
  const tag = el.tagName
  return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || el.isContentEditable
}

/**
 * 有弹层打开时快捷键不生效：Element Plus 的 dialog/drawer/messagebox 默认锁滚动，
 * 锁定期间会给 body 挂 `el-popup-parent--hidden` 标记，用它当「弹层开关」判断，
 * 避免弹窗开着时按键滚动被遮罩盖住的背景页。
 */
function hasOpenOverlay(): boolean {
  return document.body.classList.contains('el-popup-parent--hidden')
}

function onKeydown(e: KeyboardEvent) {
  if (e.defaultPrevented) return
  // Ctrl/Meta/Alt 组合是浏览器/系统快捷键位，不拦截
  if (e.ctrlKey || e.metaKey || e.altKey) return
  if (isEditableTarget(e.target) || hasOpenOverlay()) return
  if (!detail.value) return

  const shift = e.shiftKey
  const code = e.code

  // 翻页组：a/d ←/→ 翻一页，Shift+a/d 第一页/末页。
  // 边界（第一页按 a、末页按 d）静默不动；加载中不重复触发。
  if (code === 'KeyA' || code === 'KeyD') {
    if (loading.value) return
    e.preventDefault()
    if (code === 'KeyA') {
      if (detail.value.page > 1) changePage(shift ? 1 : detail.value.page - 1)
    } else if (detail.value.page < detail.value.totalPages) {
      changePage(shift ? 'e' : detail.value.page + 1)
    }
    return
  }
  // 刷新 / 回复：Shift+R 等同工具条「刷新」按钮；裸 R 回复该主题（等同「回复」按钮）
  if (code === 'KeyR') {
    if (loading.value) return
    e.preventDefault()
    if (shift) void load()
    else openReply(0)
    return
  }
  // Q：退出到主题所属版面（面包屑「版面」链接的站内跳转，非浏览器后退）
  if (code === 'KeyQ') {
    e.preventDefault()
    if (detail.value.fid) {
      void router.push({ name: 'topic-list', params: { fid: String(detail.value.fid) } })
    }
    return
  }
  // 滚动组：w/s ↑/↓ 1/3 屏，Shift+w/s 顶部/底部，smooth 平滑滚动
  // （连续按键时浏览器会从当前位置中断上一次动画继续滚，不叠跳）。
  // 滚动容器与锚点定位一致（.app-main）；按下的 keydown 会先触发 scrollToAnchor
  // 的「用户接管」监听，锚点校正循环自动放手，不会抢滚动条。
  if (code !== 'KeyW' && code !== 'KeyS') return
  e.preventDefault()
  const box = scrollBox()
  const third = Math.round((box?.clientHeight ?? window.innerHeight) / 3)
  if (code === 'KeyW') {
    if (shift) {
      if (box) box.scrollTo({ top: 0, behavior: 'smooth' })
      else window.scrollTo({ top: 0, behavior: 'smooth' })
    } else if (box) box.scrollBy({ top: -third, behavior: 'smooth' })
    else window.scrollBy({ top: -third, behavior: 'smooth' })
  } else {
    if (shift) {
      if (box) box.scrollTo({ top: box.scrollHeight, behavior: 'smooth' })
      else window.scrollTo({ top: document.documentElement.scrollHeight, behavior: 'smooth' })
    } else if (box) box.scrollBy({ top: third, behavior: 'smooth' })
    else window.scrollBy({ top: third, behavior: 'smooth' })
  }
}

/* ── 正文选区菜单（复制 / 引用 / 条件解码）──────────────────── */

interface SelectionMenuState {
  x: number
  y: number
  /** 还原后的选中文本（表情 `[s:...]`、非表情图片 `[图片]`） */
  text: string
  pid: number
  canDecode: boolean
}

const selectionMenu = ref<SelectionMenuState | null>(null)
let selectionMenuTimer: number | undefined

function clearSelection() {
  window.getSelection()?.removeAllRanges()
  selectionMenu.value = null
}

function hideSelectionMenu() {
  selectionMenu.value = null
}

function scheduleSelectionMenuUpdate(delay = 10) {
  if (selectionMenuTimer !== undefined) window.clearTimeout(selectionMenuTimer)
  selectionMenuTimer = window.setTimeout(() => {
    selectionMenuTimer = undefined
    updateSelectionMenu()
  }, delay)
}

function updateSelectionMenu() {
  const sel = window.getSelection()
  if (!sel || sel.isCollapsed || sel.rangeCount === 0) {
    selectionMenu.value = null
    return
  }
  const range = sel.getRangeAt(0)
  // 只允许单楼层正文内的选区（跨楼层/跨区域不弹菜单）
  const floor = floorContentOfRange(range)
  if (!floor) {
    selectionMenu.value = null
    return
  }
  const pid = Number(floor.dataset.replyPid || 0)
  if (!pid) {
    selectionMenu.value = null
    return
  }
  const text = restoreSelectionText(range)
  if (!text) {
    selectionMenu.value = null
    return
  }
  const rects = range.getClientRects()
  const rect = rects.length ? rects[rects.length - 1] : range.getBoundingClientRect()
  const menuHalfWidth = 110
  const x = Math.min(Math.max(rect.left + rect.width / 2, menuHalfWidth), window.innerWidth - menuHalfWidth)
  let y = rect.bottom + 8
  if (y > window.innerHeight - 56) y = Math.max(8, rect.top - 46)
  selectionMenu.value = { x, y, text, pid, canDecode: isBase64Decodable(text) }
}

function onSelectionPointerUp(e: Event) {
  const target = e.target as Element | null
  if (target?.closest?.('.selected-text-menu')) return
  scheduleSelectionMenuUpdate(0)
}

function onSelectionKeyUp() {
  scheduleSelectionMenuUpdate(0)
}

function onDocumentSelectionChange() {
  const sel = window.getSelection()
  if (!sel || sel.isCollapsed || sel.rangeCount === 0) {
    selectionMenu.value = null
    return
  }
  // 已有菜单时，拖动选择手柄/调整选区后跟着更新位置与内容
  if (selectionMenu.value) scheduleSelectionMenuUpdate(100)
}

function onDocumentPointerDown(e: PointerEvent) {
  const target = e.target as Element | null
  if (target?.closest?.('.selected-text-menu')) return
  hideSelectionMenu()
}

async function copySelectedText() {
  const menu = selectionMenu.value
  if (!menu) return
  try {
    await navigator.clipboard.writeText(menu.text)
    ElMessage.success('已复制')
  } catch {
    ElMessage.error('复制失败，请手动复制')
  }
  clearSelection()
}

function quoteSelectedText() {
  const menu = selectionMenu.value
  if (!menu) return
  const { pid, text } = menu
  clearSelection()
  openQuote(pid, text)
}

async function decodeSelectedText() {
  const menu = selectionMenu.value
  if (!menu) return
  const decoded = decodeBase64Strict(menu.text)
  if (decoded === null) {
    ElMessage.error('不是合法的 Base64 文本')
    return
  }
  try {
    await navigator.clipboard.writeText(decoded)
    ElMessage.success('已解码并复制')
  } catch {
    ElMessage.error('解码成功，但复制失败')
  }
  clearSelection()
}

onMounted(() => {
  window.addEventListener('keydown', onKeydown)
  document.addEventListener('pointerup', onSelectionPointerUp)
  document.addEventListener('touchend', onSelectionPointerUp)
  document.addEventListener('keyup', onSelectionKeyUp)
  document.addEventListener('selectionchange', onDocumentSelectionChange)
  document.addEventListener('pointerdown', onDocumentPointerDown)
  document.addEventListener('scroll', hideSelectionMenu, true)
})

/** 快捷键说明弹窗：行数据与 `onKeydown` 的实际行为一一对应（改行为须同步这里） */
const shortcutsVisible = ref(false)
const shortcutRows = [
  { keys: ['W', 'S'], desc: '向上 / 向下滚动 1/3 屏' },
  { keys: ['Shift+W', 'Shift+S'], desc: '滚动到顶部 / 底部' },
  { keys: ['A', 'D'], desc: '上一页 / 下一页（边界静默不动）' },
  { keys: ['Shift+A', 'Shift+D'], desc: '跳转到第一页 / 末页' },
  { keys: ['R'], desc: '回复该主题' },
  { keys: ['Shift+R'], desc: '刷新（等同工具条「刷新」按钮）' },
  { keys: ['Q'], desc: '退出到主题所属版面' },
]

watch(route, () => void syncLoad(), { immediate: true })

// 离开页面时停掉锚点校正循环（否则会继续对已卸载的节点做 rAF），并移除快捷键监听
onUnmounted(() => {
  window.removeEventListener('keydown', onKeydown)
  document.removeEventListener('pointerup', onSelectionPointerUp)
  document.removeEventListener('touchend', onSelectionPointerUp)
  document.removeEventListener('keyup', onSelectionKeyUp)
  document.removeEventListener('selectionchange', onDocumentSelectionChange)
  document.removeEventListener('pointerdown', onDocumentPointerDown)
  document.removeEventListener('scroll', hideSelectionMenu, true)
  if (selectionMenuTimer !== undefined) window.clearTimeout(selectionMenuTimer)
  cancelAnchorWatch()
})
</script>

<template>
  <div v-loading="loading" class="topic-read">
    <!-- 面包屑：版面（→ 合集）→ 主题 -->
    <div class="crumb-bar">
      <el-breadcrumb v-if="detail" separator="/">
        <el-breadcrumb-item>
          <router-link class="crumb-link" :to="{ name: 'topic-list', params: { fid: String(detail.fid) } }">
            {{ detail.forumName || `版面 ${detail.fid}` }}
          </router-link>
        </el-breadcrumb-item>
        <el-breadcrumb-item v-if="detail.stid">
          <router-link class="crumb-link" :to="{ name: 'topic-list-set', params: { stid: String(detail.stid) } }">
            合集 {{ detail.stid }}
          </router-link>
        </el-breadcrumb-item>
        <el-breadcrumb-item>{{ detail.subject || `主题 ${detail.tid}` }}</el-breadcrumb-item>
      </el-breadcrumb>
    </div>

    <el-alert v-if="errorText" :title="errorText" type="error" show-icon :closable="false" class="err" />

    <template v-if="detail">
      <!-- 工具条（主题信息由面包屑与楼层承载，不再单列主题头） -->
      <div class="toolbar">
        <div class="toolbar-actions">
          <el-button size="small" :disabled="loading" @click="load">刷新</el-button>
          <el-button size="small" @click="filterAuthor(detail.authorid)">只看作者</el-button>
          <el-button v-if="accounts.active?.uid" size="small" @click="filterAuthor(accounts.active.uid)">只看我</el-button>
          <el-button v-if="authoridParam()" size="small" type="warning" plain @click="clearAuthorFilter">
            取消只看（{{ authoridParam() }}）
          </el-button>
          <el-button v-if="anonymParam()" size="small" type="warning" plain @click="clearAnonymousFilter">
            取消只看（匿名）
          </el-button>
          <el-button size="small" @click="jumpToFloor">楼层跳转</el-button>
          <el-button size="small" @click="shortcutsVisible = true">快捷键</el-button>
          <el-button size="small" @click="showLevels">声望</el-button>
          <el-button size="small" @click="openEmoteUpload">上传表情包</el-button>
          <el-dropdown trigger="click" @command="(c: string) => (c === 'bbscode' ? shareBbscode() : shareOfficial())">
            <el-button size="small">分享</el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="url">复制官方地址</el-dropdown-item>
                <el-dropdown-item command="bbscode">复制论坛代码</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <el-button size="small" type="primary" @click="openReply(0)">回复</el-button>
          <el-button size="small" @click="openFavor(0)">收藏</el-button>
          <el-button size="small" type="danger" plain @click="openReport">举报</el-button>
        </div>
      </div>

      <!-- 分页（顶部）：total 展示总楼层数 -->
      <div v-if="detail.rows > 0" class="pager top-pager">
        <el-pagination
          :current-page="detail.page"
          :page-size="detail.rowsPage"
          :total="detail.rows"
          layout="prev, pager, next, jumper, total"
          size="small"
          background
          @current-change="(p: number) => changePage(p)"
        />
        <el-button v-if="detail.totalPages > 1" size="small" link type="primary" @click="changePage('e')">末页</el-button>
      </div>

      <!-- 主题投票 / 投注（`__T.post_misc_var.vote`）：官方放在主题信息区，本页放在楼层列表上方 -->
      <VoteBlock v-if="detail.vote" :vote="detail.vote" :tid="detail.tid" @refresh="refreshQuiet" />

      <!-- 楼层列表 -->
      <div class="reply-list">
        <template v-for="slot in floorSlots" :key="slot.key">
          <!-- 本地屏蔽：命中关键词/屏蔽用户的楼层折叠成占位，楼层号与槽位保持不变 -->
          <BlockedPlaceholder
            v-if="slot.item && slot.hits"
            :lou="slot.lou"
            :hits="slot.hits"
            :subject="detail.subject"
            @expand="exemptFloor(slot.item)"
            @edit-rules="openBlockRules"
          />
          <TopicReplyItem
            v-else-if="slot.item"
            :item="slot.item"
            :detail="detail"
            :ip-loc-map="ipLocMap"
            :active-pid="activePid"
            :only-view="onlyView"
            @jump-pid="jumpPid"
            @filter-author="onFilterAuthor"
            @filter-anonymous="onFilterAnonymous"
            @reveal-anonymous="onRevealAnonymous"
            @ip-loc="onIpLoc"
            @favor="openFavor"
            @item-use="openItemUse"
            @reply="openReply"
            @quote="openQuote"
            @comment="openComment"
            @modify="openModify"
          />
          <!-- 当前账号看不到的楼层：占位并提示可能原因（楼层号来自本页槽位推算） -->
          <div v-else class="floor-hidden">
            <div class="floor-hidden-head">
              <span class="lou-pid">#{{ slot.lou }}</span>
              <span class="floor-hidden-title">该楼层当前不可见</span>
            </div>
            <div class="floor-hidden-body">
              该楼层当前不可见，可能状态为： 审核中、审核不通过、隐藏
            </div>
          </div>
        </template>
        <div v-if="!floorSlots.length && !loading" class="muted empty">本页无可见楼层</div>
      </div>

      <!-- 分页（底部） -->
      <div v-if="detail.rows > 0" class="pager">
        <el-pagination
          :current-page="detail.page"
          :page-size="detail.rowsPage"
          :total="detail.rows"
          layout="prev, pager, next, jumper, total"
          size="small"
          background
          @current-change="(p: number) => changePage(p)"
        />
        <el-button v-if="detail.totalPages > 1" size="small" link type="primary" @click="changePage('e')">末页</el-button>
      </div>

      <!-- 自定义声望等级：表格展示「区间 → 等级名」 -->
      <el-dialog
        v-model="levelsVisible"
        append-to-body
        :title="detail.reputationName ? `自定义声望等级（${detail.reputationName}）` : '自定义声望等级'"
        width="480px"
      >
        <div class="levels-hint muted">
          声望值落在哪个区间就显示对应等级（从高往低取第一个满足「声望 ≥ 区间下限」的档位）。
        </div>
        <el-table :data="levelRows" size="small" border max-height="52vh">
          <el-table-column prop="name" label="等级名称" min-width="150" />
          <el-table-column prop="range" label="声望区间" min-width="160" />
        </el-table>
      </el-dialog>

      <!-- 快捷键说明：行数据与 onKeydown 行为一一对应，见 script 快捷键段 -->
      <el-dialog v-model="shortcutsVisible" append-to-body title="快捷键说明" width="480px">
        <el-table :data="shortcutRows" size="small" border>
          <el-table-column label="按键" width="190">
            <template #default="{ row }">
              <span class="kbd-row">
                <kbd v-for="k in row.keys" :key="k" class="kbd">{{ k }}</kbd>
              </span>
            </template>
          </el-table-column>
          <el-table-column prop="desc" label="功能" min-width="220" />
        </el-table>
        <div class="shortcuts-hint muted">
          焦点在输入框（回复、楼层跳转、分页跳页等）或弹窗打开时不生效。
        </div>
      </el-dialog>
    </template>

    <!-- 道具：本楼层（对人 = 楼作者，对贴 = 本楼层） -->
    <ItemUseDialog
      v-if="itemUseFloor"
      v-model="itemUseVisible"
      mode="floor"
      :tid="itemUseFloor.tid"
      :pid="itemUseFloor.pid"
      :authorid="itemUseFloor.authorid"
      :author-name="itemUseAuthorName"
      :floor-label="itemUseFloorLabel"
    />

    <!-- 快捷回复弹窗（回复/引用）：完整模式在弹窗底部跳 /post -->
    <QuickReplyDialog
      v-if="detail"
      v-model="quickVisible"
      :action="quickAction"
      :tid="detail.tid"
      :fid="detail.fid"
      :pid="quickPid"
      :subject="detail.subject"
      :quoted="quickQuoted"
      :quote-selection="quickQuoteSelection"
      @success="onPosted"
    />

    <!-- 正文选区浮动菜单：复制 / 引用 / 条件解码 -->
    <SelectedTextMenu
      v-if="selectionMenu"
      :x="selectionMenu.x"
      :y="selectionMenu.y"
      :can-decode="selectionMenu.canDecode"
      @copy="copySelectedText"
      @quote="quoteSelectedText"
      @decode="decodeSelectedText"
    />

    <!-- 评论（贴条）弹窗 -->
    <CommentDialog
      v-if="detail"
      v-model="commentVisible"
      :tid="detail.tid"
      :pid="commentPid"
      :fid="detail.fid"
      :floor-label="commentTarget.floorLabel"
      :author="commentTarget.author"
      @success="onPosted"
    />

    <!-- 收藏：选择收藏夹（含「新建收藏夹」）。`favorPid=0` 整帖、非 0 单楼层 -->
    <FavorTopicDialog
      v-if="detail"
      v-model="favorVisible"
      :tid="detail.tid"
      :pid="favorPid"
      :floor-label="favorFloorLabel"
    />

    <!-- 举报主题（主楼 pid=0）：与楼层「更多 → 举报」共用 ReportDialog -->
    <ReportDialog
      v-if="detail"
      v-model="reportVisible"
      :tid="detail.tid"
      :pid="0"
      :fid="detail.fid"
    />

    <!-- 匿名识破：与匿名楼层「只看(匿名)」并列的入口 -->
    <AnonymousRevealDialog
      v-if="detail && revealTarget"
      v-model="revealVisible"
      :tid="detail.tid"
      :anonym-pid="revealTarget.pid"
      :anonym-name="revealTarget.name"
      :lou="revealTarget.lou"
      :users="Object.values(detail.users)"
      :default-uid="detail.authorid"
    />
  </div>
</template>

<style scoped>
.topic-read {
  min-height: 240px;
}
.crumb-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}
.crumb-link {
  color: var(--nga-color-link, #80c0c0);
  text-decoration: none;
}
.crumb-link:hover {
  text-decoration: underline;
}
.err {
  margin-bottom: 10px;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}
/* 顶部功能按钮统一归入右侧按钮组 */
.toolbar-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-left: auto;
}
.toolbar-actions > .el-button,
.toolbar-actions > .el-dropdown {
  margin-left: 0;
}
.pager {
  display: flex;
  justify-content: center;
  align-items: center;
  margin: 14px 0;
}
.top-pager {
  justify-content: flex-end;
  margin-top: 0;
}
.reply-list {
  border-top: 1px solid var(--el-border-color-lighter);
}
/* 不可见楼层占位：与楼层同宽同分隔线，弱化配色 + 虚线边，避免被误认为空楼层 */
.floor-hidden {
  padding: 12px 14px;
  border-bottom: 1px solid var(--el-border-color-lighter);
  border-left: 3px solid var(--el-color-warning-light-5, #b88230);
  background: repeating-linear-gradient(
    45deg,
    var(--el-fill-color-lighter) 0 8px,
    transparent 8px 16px
  );
  color: var(--nga-txt2, #8a93a6);
}
.floor-hidden-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;
}
.floor-hidden .lou-pid {
  color: var(--nga-txt2, #8a93a6);
  font-size: 12px;
}
.floor-hidden-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--el-color-warning, #e6a23c);
}
.floor-hidden-body {
  font-size: 12px;
  line-height: 1.6;
}
.empty {
  padding: 24px 0;
  text-align: center;
}
.muted {
  color: var(--nga-txt2, #8a93a6);
  font-size: 12px;
}
.st-badge {
  font-size: 11px;
  border-radius: 3px;
  padding: 0 4px;
  border: 1px solid;
  white-space: nowrap;
}
.st-badge.warn {
  color: var(--nga-color-danger);
  border-color: var(--nga-color-danger);
}
.st-badge.info {
  color: var(--nga-color-primary);
  border-color: var(--nga-color-primary);
}
.st-badge.mute {
  color: var(--nga-txt2);
  border-color: var(--nga-txt2);
}
.levels-hint {
  margin-bottom: 8px;
  line-height: 1.6;
}
/* 快捷键弹窗：键帽样式（teleport 到 body，slot 内容仍带 scoped 属性可命中） */
.kbd-row {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 4px;
}
.kbd {
  display: inline-block;
  padding: 0 6px;
  border: 1px solid var(--el-border-color);
  border-bottom-width: 2px;
  border-radius: 4px;
  background: var(--el-fill-color-light);
  font-family: Consolas, Menlo, monospace;
  font-size: 12px;
  line-height: 20px;
  color: var(--nga-txt1, inherit);
  white-space: nowrap;
}
.shortcuts-hint {
  margin-top: 8px;
  line-height: 1.6;
}
</style>
