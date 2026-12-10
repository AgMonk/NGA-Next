<script setup lang="ts">
/**
 * 道具商店 / 我的道具
 *
 * 对齐官方 `userItem.js` 的 `_ITEM` 面板（`userItem.js:135-560`）与 nga-kot 的
 * `fragment/main/me/item/*`（`ItemStoreFragment` / `ItemInventoryFragment`）：
 * - 商店：`func=item&act=store`（按大类筛选，实测全量 51 条、分页）；
 * - 仓库：`func=item&act=list`（当前账号库存，一页约 14 条，`morePage` 续拉）；
 * - 使用：`func=item&act=use`，`arg` 按大类拼（对人 = uid，对贴 = `tid\tpid\trecommend`）；
 * - 购买并使用：`func=item&act=buy_and_use`（对人/对贴道具**不能囤积**，只能当场用，
 *   `[实测]` 对这类道具 `act=buy` 会直接报「只能购买时当场使用」）。
 *
 * 「手动输入使用目标」是本页的重点：道具仓库里点「使用」后，按道具大类给出不同输入框——
 * 对人/激活码填 uid（可一键填入当前账号），对贴填主题 ID + 回复 ID（可只填回复 ID，
 * 用 `read.php?pid=&to=1` 自动反查主题），并可选择支持/中立/反对。
 *
 * 契约见 `NGA-WEB-API/documents/ItemApi.md` §2/§3/§5/§15。
 */
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import {
  ItemBit,
  ItemType,
  buildReplyUseArg,
  buildUserUseArg,
  buyAndUse,
  buyItem,
  fetchInventoryPage,
  fetchItemStore,
  giveItem,
  itemPriceText,
  itemTypeLabel,
  useItem,
  type InventoryItem,
  type StoreItem,
} from '@/api/item'
import { fetchReplyLocation } from '@/api/topicRead'
import { useAccountsStore } from '@/stores/accounts'

const accounts = useAccountsStore()

/** 当前标签页：商店 / 我的道具 */
const tab = ref<'store' | 'inventory'>('store')

/** 卡片展示形态（商店项与库存项归一） */
interface ItemCard {
  id: number
  type: number
  subType: number
  count: number
  /** 状态位掩码（商店项也有，含义同 `ItemBit`） */
  bit: number
  price?: number
  tradeBit?: number
  name: string
  description: string
  permission?: string
  url: string
  time?: number
  from: 'store' | 'inventory'
}

function toCard(it: InventoryItem | StoreItem, from: 'store' | 'inventory'): ItemCard {
  const store = from === 'store' ? (it as StoreItem) : undefined
  return {
    id: it.id,
    type: it.type,
    subType: it.subType,
    count: it.count,
    bit: 'bit' in it ? it.bit : 0,
    price: store?.price,
    tradeBit: store?.tradeBit,
    name: it.info?.name || `${itemTypeLabel(it.type)} ${it.subType}`,
    description: it.info?.description ?? '',
    permission: it.info?.permission,
    url: it.info?.url ?? '',
    time: 'time' in it ? it.time : undefined,
    from,
  }
}

/* ---------------- 商店 ---------------- */

/** 商店大类筛选：0 = 全部（`el-radio-button` 的 `value` 不接受 null，用 0 当哨兵） */
const storeType = ref(0)
const storePage = ref(1)
const storeItems = ref<ItemCard[]>([])
const storeLoading = ref(false)
const storeError = ref('')
const storeMore = ref(false)

const storeTypeOptions = [
  { label: '全部', value: 0 },
  { label: '激活码', value: ItemType.ACTIVATION_CODE },
  { label: '徽章', value: ItemType.MEDAL },
  { label: '对人', value: ItemType.TO_USER },
  { label: '对贴', value: ItemType.TO_REPLY },
]

async function loadStore(page = 1) {
  storeLoading.value = true
  storeError.value = ''
  try {
    const res = await fetchItemStore(page, { type: storeType.value || undefined })
    storeItems.value = page === 1 ? res.items.map((i) => toCard(i, 'store')) : [...storeItems.value, ...res.items.map((i) => toCard(i, 'store'))]
    storePage.value = res.currentPage
    storeMore.value = res.morePage
  } catch (e) {
    storeError.value = e instanceof Error ? e.message : String(e)
    if (page === 1) storeItems.value = []
  } finally {
    storeLoading.value = false
  }
}

/** 切换大类：`v-model` 已先写入 `storeType`，`change` 里只负责重新拉第 1 页 */
function pickStoreType() {
  void loadStore(1)
}

/* ---------------- 我的道具 ---------------- */

const invItems = ref<ItemCard[]>([])
const invLoading = ref(false)
const invError = ref('')
const invMore = ref(false)
const invPage = ref(1)

async function loadInventory(page = 1) {
  invLoading.value = true
  invError.value = ''
  try {
    const res = await fetchInventoryPage(page)
    const mapped = res.items.map((i) => toCard(i, 'inventory'))
    invItems.value = page === 1 ? mapped : [...invItems.value, ...mapped]
    invPage.value = page
    invMore.value = res.morePage
  } catch (e) {
    invError.value = e instanceof Error ? e.message : String(e)
    if (page === 1) invItems.value = []
  } finally {
    invLoading.value = false
  }
}

/** 当前标签页刷新 */
function refresh() {
  if (tab.value === 'store') void loadStore(1)
  else void loadInventory(1)
}

onMounted(() => {
  void loadStore(1)
  void loadInventory(1)
})

/* ---------------- 使用 / 购买并使用 ---------------- */

const useVisible = ref(false)
const useMode = ref<'use' | 'buyAndUse'>('use')
const useTarget = ref<ItemCard | null>(null)
const submitting = ref(false)
const resolvingTid = ref(false)

/** 目标用户 uid（对人/激活码） */
const targetUid = ref('')
/** 目标主题/回复（对贴） */
const targetTid = ref('')
const targetPid = ref('')
/** 立场（对贴的可选参数）：1=支持 0=中立 -1=反对 */
const recommend = ref<0 | 1 | -1>(0)

/** 该类道具是否需要目标用户 */
const needUid = computed(() => {
  const t = useTarget.value?.type
  return t === ItemType.TO_USER || t === ItemType.ACTIVATION_CODE
})
const needReply = computed(() => useTarget.value?.type === ItemType.TO_REPLY)
const useSelfOnly = computed(() => useTarget.value?.type === ItemType.MEDAL)
/** 使用后会消耗（`if_consume`） */
const willConsume = computed(() => Boolean((useTarget.value?.bit ?? 0) & ItemBit.CONSUME))

/** 能否使用：目前只覆盖 激活码/徽章/对人/对贴 四类（与 nga-kot 一致） */
function canUse(card: ItemCard): boolean {
  return [ItemType.ACTIVATION_CODE, ItemType.MEDAL, ItemType.TO_USER, ItemType.TO_REPLY].includes(
    card.type as 1 | 2 | 3 | 5,
  )
}

/* ---------------- 赠送道具（ItemApi §14 `give`） ---------------- */

/**
 * 赠送入口只按状态位展示：`BIT4 = 可交易/可赠送` 且库存 > 0。
 *
 * ⚠️ 服务端还会校验**目标用户**：bot 系统账号、Old God 组等会回
 * 「不可赠与用户」（`[实测]` 2026-12-08）。`[实测]` 2026-12-10 追加：普通用户（uid 25020670）
 * 同样被判「不可赠与用户」，徽章类回「不可使用状态」——**该接口目前对所有可用目标都拒绝**，
 * 因此这里不预先过滤目标，只把服务端文案原样提示，弹窗里也写明这一限制。
 */
function canGive(card: ItemCard): boolean {
  return Boolean(card.bit & ItemBit.STORE) && card.count > 0
}

const giveVisible = ref(false)
const giveTarget = ref<ItemCard | null>(null)
const giveUid = ref('')
const giveBusy = ref(false)

function openGive(card: ItemCard) {
  giveTarget.value = card
  giveUid.value = ''
  giveVisible.value = true
}

async function submitGive() {
  const card = giveTarget.value
  const uid = giveUid.value.trim()
  if (!card) return
  if (!/^\d+$/.test(uid)) {
    ElMessage.warning('请输入目标用户 uid（数字）')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确定把 1 个「${card.name}」赠送给 UID ${uid}？赠送后不可撤销。`,
      '赠送道具',
      { type: 'warning', confirmButtonText: '赠送' },
    )
  } catch {
    return
  }
  giveBusy.value = true
  try {
    const msg = await giveItem(card.id, uid)
    ElMessage.success(msg || '已赠送')
    giveVisible.value = false
    await loadInventory(1)
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    giveBusy.value = false
  }
}

/**
 * 商店卡片的操作（对齐官方 `_echoItemMenu`，`userItem.js:329-400`）：
 * - 激活码：填数量「购买」，再到仓库使用；
 * - 徽章：买 1 个「购买」（徽章只能对自己使用，买回来在仓库点「使用」）；
 * - 对人/对贴：只能「购买并使用」（`if_buy_and_use_only`，服务端也拒绝单独购买）。
 *
 * 注意**商店条目**的状态位不代表可购买性（徽章条目的 bit 里没有 `if_buy`，但商店确实
 * 在售），因此这里按大类判断，不再看 `if_buy`。
 */
function storeAction(card: ItemCard): 'buy' | 'buyAndUse' {
  if (card.type === ItemType.ACTIVATION_CODE || card.type === ItemType.MEDAL) return 'buy'
  if (card.type === ItemType.TO_USER || card.type === ItemType.TO_REPLY) return 'buyAndUse'
  return 'buy'
}

function openUse(card: ItemCard, mode: 'use' | 'buyAndUse') {
  if (!canUse(card)) {
    ElMessage.info('该道具暂无使用入口')
    return
  }
  useTarget.value = card
  useMode.value = mode
  targetUid.value = accounts.active?.uid ? String(accounts.active.uid) : ''
  targetTid.value = ''
  targetPid.value = ''
  recommend.value = 0
  useVisible.value = true
}

/** 只填了回复 ID 时，用 `read.php?pid=&to=1` 反查所属主题 */
async function resolveTid() {
  const pid = targetPid.value.trim()
  if (!pid || targetTid.value.trim()) return
  if (!/^\d+$/.test(pid)) return
  resolvingTid.value = true
  try {
    const loc = await fetchReplyLocation(Number(pid))
    if (loc.tid) {
      targetTid.value = String(loc.tid)
      ElMessage.success(`已按回复 ID 定位到主题 ${loc.tid}`)
    }
  } catch (e) {
    ElMessage.warning(e instanceof Error ? e.message : '未能定位到所属主题')
  } finally {
    resolvingTid.value = false
  }
}

function fillSelfUid() {
  if (accounts.active?.uid) targetUid.value = String(accounts.active.uid)
}

/** 提交前拼 `arg`；不合法时给出提示并返回 null */
async function buildArg(): Promise<string | null> {
  const card = useTarget.value
  if (!card) return null
  if (needUid.value) {
    const uid = targetUid.value.trim()
    if (!/^\d+$/.test(uid)) {
      ElMessage.warning('请填写目标用户的数字 uid')
      return null
    }
    return buildUserUseArg(uid)
  }
  if (useSelfOnly.value) {
    const uid = accounts.active?.uid
    if (!uid) {
      ElMessage.warning('请先导入账号 Cookie')
      return null
    }
    return buildUserUseArg(uid)
  }
  if (needReply.value) {
    if (!targetTid.value.trim() && targetPid.value.trim()) await resolveTid()
    const tid = targetTid.value.trim()
    const pid = targetPid.value.trim()
    if (!/^\d+$/.test(tid)) {
      ElMessage.warning('请填写主题 ID（只填回复 ID 时先点「反查主题」）')
      return null
    }
    if (pid && !/^\d+$/.test(pid)) {
      ElMessage.warning('回复 ID 需为数字（也可留空，表示只对主题使用）')
      return null
    }
    return buildReplyUseArg(tid, pid || 0, recommend.value)
  }
  ElMessage.info('该道具暂无使用入口')
  return null
}

async function submitUse() {
  const card = useTarget.value
  if (!card) return
  const arg = await buildArg()
  if (arg === null) return

  const verb = useMode.value === 'buyAndUse' ? '购买并使用' : '使用'
  const tail = willConsume.value ? '，使用后会消耗 1 个' : ''
  const argText = needReply.value ? `主题 ${targetTid.value}${targetPid.value ? ` / 回复 ${targetPid.value}` : ''}` : `目标 ${arg}`
  try {
    await ElMessageBox.confirm(
      `确定${verb}「${card.name}」？${argText}${tail}。`,
      `${verb}道具`,
      { type: 'warning', confirmButtonText: verb },
    )
  } catch {
    return
  }

  submitting.value = true
  try {
    const msg =
      useMode.value === 'buyAndUse'
        ? await buyAndUse(card.id, arg)
        : await useItem(card.id, arg)
    ElMessage.success(msg || '操作成功')
    useVisible.value = false
    if (useMode.value === 'buyAndUse') await loadStore(1)
    else await loadInventory(1)
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    submitting.value = false
  }
}

/** 单独购买（可囤积的道具）：激活码可填数量，徽章固定 1 个（官方同款） */
async function buyOne(card: ItemCard) {
  const needCount = card.type === ItemType.ACTIVATION_CODE
  let count = 1
  const priceText = card.price !== undefined ? itemPriceText(card.price, card.tradeBit ?? 0) : '未知'
  if (needCount) {
    try {
      const r = await ElMessageBox.prompt(
        `「${card.name}」单价 ${priceText}，购买数量：`,
        '购买道具',
        {
          inputValue: '1',
          inputPattern: /^\d+$/,
          inputErrorMessage: '请填写正整数',
          confirmButtonText: '购买',
        },
      )
      count = Math.max(1, Number(r.value) || 1)
    } catch {
      return
    }
  } else {
    try {
      await ElMessageBox.confirm(`以 ${priceText} 购买 1 个「${card.name}」？`, '购买道具', {
        type: 'warning',
        confirmButtonText: '购买',
      })
    } catch {
      return
    }
  }
  submitting.value = true
  try {
    const msg = await buyItem(card.id, count)
    ElMessage.success(msg || '购买成功')
    await loadStore(1)
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    submitting.value = false
  }
}

/* ---------------- 展示辅助 ---------------- */

/** 状态标记（与官方卡片边框色/标题提示一致，`userItem.js:226-250`） */
const STATE_FLAGS: Array<{ bit: number; label: string }> = [
  { bit: ItemBit.IN_USE, label: '使用中' },
  { bit: ItemBit.IN_SELL, label: '出售中' },
  { bit: ItemBit.IN_CODE, label: '等待兑换' },
  { bit: ItemBit.LOCK, label: '锁定' },
]

function stateFlags(card: ItemCard): string[] {
  return STATE_FLAGS.filter((f) => card.bit & f.bit).map((f) => f.label)
}

const useCountText = computed(() => {
  const t = useTarget.value
  if (!t) return ''
  return useMode.value === 'buyAndUse' ? '购买 1 个并当场使用' : `库存 ${t.count} 个，用掉 1 个`
})
</script>

<template>
  <div class="item-page">
    <div class="toolbar">
      <span class="page-title">道具商店</span>
      <span class="hint">商店道具与自己的道具仓库；使用时可手动填写目标用户 / 主题与回复</span>
      <div class="spacer" />
      <el-button size="small" :icon="Refresh" :loading="storeLoading || invLoading" @click="refresh">
        刷新
      </el-button>
    </div>

    <el-tabs v-model="tab" class="item-tabs">
      <el-tab-pane label="商店" name="store">
        <div class="filters">
          <el-radio-group v-model="storeType" @change="pickStoreType">
            <el-radio-button v-for="o in storeTypeOptions" :key="o.value" :value="o.value">
              {{ o.label }}
            </el-radio-button>
          </el-radio-group>
        </div>

        <div v-loading="storeLoading" class="grid">
          <div v-for="card in storeItems" :key="`s${card.id}`" class="card">
            <div class="card-main">
              <el-image v-if="card.url" :src="card.url" class="icon" fit="contain" lazy />
              <div v-else class="icon icon-fallback">{{ card.name.slice(0, 2) }}</div>
              <div class="meta">
                <div class="name" :title="card.name">{{ card.name }}</div>
                <div class="sub">
                  <span class="tag">{{ itemTypeLabel(card.type) }}</span>
                  <span class="count">库存 {{ card.count }}</span>
                </div>
                <div class="price">
                  {{ card.price !== undefined ? itemPriceText(card.price, card.tradeBit ?? 0) : '—' }}
                </div>
                <div v-if="card.description" class="dscp">{{ card.description }}</div>
              </div>
            </div>
            <div class="actions">
              <el-button
                v-if="storeAction(card) === 'buy'"
                size="small"
                @click="buyOne(card)"
              >
                购买
              </el-button>
              <el-button
                v-if="storeAction(card) === 'buyAndUse'"
                size="small"
                type="primary"
                plain
                @click="openUse(card, 'buyAndUse')"
              >
                购买并使用
              </el-button>
            </div>
          </div>
          <div v-if="!storeLoading && !storeItems.length" class="empty">
            {{ storeError || '商店暂无道具' }}
          </div>
        </div>

        <div class="pager">
          <el-button v-if="storeMore" size="small" :loading="storeLoading" @click="loadStore(storePage + 1)">
            加载更多
          </el-button>
          <span v-if="storeItems.length" class="muted">已显示 {{ storeItems.length }} 项</span>
        </div>
      </el-tab-pane>

      <el-tab-pane label="我的道具" name="inventory">
        <div class="filters">
          <span class="hint">当前账号的道具仓库（使用后立即扣减，可在提醒消息里看到结果）</span>
        </div>

        <div v-loading="invLoading" class="grid">
          <div v-for="card in invItems" :key="`i${card.id}`" class="card">
            <div class="card-main">
              <el-image v-if="card.url" :src="card.url" class="icon" fit="contain" lazy />
              <div v-else class="icon icon-fallback">{{ card.name.slice(0, 2) }}</div>
              <div class="meta">
                <div class="name" :title="card.name">{{ card.name }} <span class="x">×{{ card.count }}</span></div>
                <div class="sub">
                  <span class="tag">{{ itemTypeLabel(card.type) }}</span>
                  <span class="id">ID {{ card.id }}</span>
                </div>
                <div v-if="stateFlags(card).length" class="states">
                  <span v-for="f in stateFlags(card)" :key="f" class="state">{{ f }}</span>
                </div>
                <div v-if="card.description" class="dscp">{{ card.description }}</div>
                <div v-if="card.permission" class="dscp">从商店购买需要：{{ card.permission }}</div>
              </div>
            </div>
            <div class="actions">
              <el-button v-if="canUse(card)" size="small" type="primary" plain @click="openUse(card, 'use')">
                使用
              </el-button>
              <el-button v-if="canGive(card)" size="small" @click="openGive(card)">赠送</el-button>
              <span v-if="!canUse(card) && !canGive(card)" class="muted">暂不支持</span>
            </div>
          </div>
          <div v-if="!invLoading && !invItems.length" class="empty">
            {{ invError || '仓库是空的' }}
          </div>
        </div>

        <div class="pager">
          <el-button v-if="invMore" size="small" :loading="invLoading" @click="loadInventory(invPage + 1)">
            加载更多
          </el-button>
          <span v-if="invItems.length" class="muted">已显示 {{ invItems.length }} 项</span>
        </div>
      </el-tab-pane>
    </el-tabs>

    <!-- 使用 / 购买并使用 -->
    <el-dialog
      v-model="useVisible"
      :title="useMode === 'buyAndUse' ? '购买并使用道具' : '使用道具'"
      width="460px"
      :close-on-click-modal="false"
    >
      <div v-if="useTarget" class="use-body">
        <div class="use-head">
          <el-image v-if="useTarget.url" :src="useTarget.url" class="icon" fit="contain" />
          <div>
            <div class="name">{{ useTarget.name }}</div>
            <div class="sub">
              <span class="tag">{{ itemTypeLabel(useTarget.type) }}</span>
              <span class="count">{{ useCountText }}</span>
            </div>
          </div>
        </div>

        <p v-if="useTarget.description" class="dscp">{{ useTarget.description }}</p>

        <!-- 对人 / 激活码：目标 uid -->
        <el-form v-if="needUid" label-width="88px" class="use-form">
          <el-form-item label="目标 uid">
            <el-input v-model="targetUid" placeholder="例如 63137267" clearable style="width: 200px" />
            <el-button link type="primary" class="ml8" @click="fillSelfUid">填自己</el-button>
          </el-form-item>
        </el-form>

        <!-- 徽章：对自己使用 -->
        <p v-else-if="useSelfOnly" class="tip">徽章类道具只能对自己使用（uid {{ accounts.active?.uid ?? '未登录' }}）。</p>

        <!-- 对贴：主题 + 回复 + 立场 -->
        <el-form v-else-if="needReply" label-width="88px" class="use-form">
          <el-form-item label="主题 ID">
            <el-input v-model="targetTid" placeholder="例如 47523310" clearable style="width: 200px" />
          </el-form-item>
          <el-form-item label="回复 ID">
            <el-input v-model="targetPid" placeholder="可留空（仅对主题使用）" clearable style="width: 200px" />
            <el-button link type="primary" class="ml8" :loading="resolvingTid" @click="resolveTid">
              按回复反查主题
            </el-button>
          </el-form-item>
          <el-form-item label="立场">
            <el-radio-group v-model="recommend">
              <el-radio :value="1">支持</el-radio>
              <el-radio :value="0">中立</el-radio>
              <el-radio :value="-1">反对</el-radio>
            </el-radio-group>
          </el-form-item>
          <div class="tip">请求参数：主题 ID、回复 ID、立场，用制表符拼接（官方 _ITEM.use 的对贴形态）。</div>
        </el-form>

        <p v-if="willConsume" class="warn">该道具使用后会消耗 1 个，操作不可撤销。</p>
      </div>
      <template #footer>
        <el-button @click="useVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitUse">
          {{ useMode === 'buyAndUse' ? '购买并使用' : '使用' }}
        </el-button>
      </template>
    </el-dialog>

    <!-- 赠送道具（`func=item&act=give`）：目标用户 uid 手动填写 -->
    <el-dialog v-model="giveVisible" title="赠送道具" width="420px" :close-on-click-modal="false">
      <div v-if="giveTarget">
        <div class="use-head">
          <el-image v-if="giveTarget.url" :src="giveTarget.url" class="icon" fit="contain" />
          <div>
            <div class="name">{{ giveTarget.name }}</div>
            <div class="sub">
              <span class="tag">{{ itemTypeLabel(giveTarget.type) }}</span>
              <span class="count">库存 {{ giveTarget.count }} 个</span>
            </div>
          </div>
        </div>
        <el-form label-width="88px" class="use-form">
          <el-form-item label="目标 uid">
            <el-input v-model="giveUid" placeholder="接收者的 uid（数字）" clearable style="width: 200px" />
          </el-form-item>
        </el-form>
        <p class="tip">
          赠送 1 个且不可撤销。实测该接口限制很严：普通用户、bot、Old God 目标多回
          「不可赠与用户」，徽章类道具回「不可使用状态」——失败时直接展示服务端提示。
        </p>
      </div>
      <template #footer>
        <el-button @click="giveVisible = false">取消</el-button>
        <el-button type="primary" :loading="giveBusy" @click="submitGive">赠送</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.item-page {
  padding: 16px 20px 32px;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
}
.page-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--nga-txt0);
}
.toolbar .hint,
.hint {
  font-size: 12px;
  color: var(--nga-txt2);
}
.spacer {
  flex: 1;
}
.filters {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
}
.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(300px, 1fr));
  gap: 10px;
  min-height: 80px;
}
.card {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px 12px;
  border: 1px solid var(--nga-border1);
  border-radius: 4px;
  background: var(--nga-bg1);
}
.card-main {
  display: flex;
  gap: 10px;
}
.icon {
  width: 44px;
  height: 44px;
  flex: none;
  border: 1px solid var(--nga-border1);
  border-radius: 3px;
  background: var(--nga-bg2);
}
.icon-fallback {
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  color: var(--nga-txt2);
}
.meta {
  min-width: 0;
  flex: 1;
}
.name {
  font-size: 14px;
  color: var(--nga-txt0);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.name .x {
  font-size: 12px;
  color: var(--nga-txt2);
}
.sub {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 2px;
  font-size: 12px;
  color: var(--nga-txt2);
}
.tag {
  padding: 0 4px;
  border: 1px solid var(--nga-border1);
  border-radius: 2px;
}
.price {
  margin-top: 2px;
  font-size: 13px;
  color: var(--nga-color-primary);
}
.dscp {
  margin-top: 2px;
  font-size: 12px;
  color: var(--nga-txt2);
  line-height: 1.5;
}
.states {
  display: flex;
  gap: 6px;
  margin-top: 2px;
}
.state {
  font-size: 11px;
  color: var(--nga-color-danger);
}
.actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.muted {
  font-size: 12px;
  color: var(--nga-txt2);
}
.empty {
  grid-column: 1 / -1;
  padding: 24px;
  text-align: center;
  font-size: 13px;
  color: var(--nga-txt2);
}
.pager {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 12px;
}
.use-body .use-head {
  display: flex;
  gap: 10px;
  align-items: center;
}
.use-body .name {
  font-size: 15px;
  font-weight: 600;
}
.use-form {
  margin-top: 12px;
}
.ml8 {
  margin-left: 8px;
}
.tip {
  margin-top: 8px;
  font-size: 12px;
  color: var(--nga-txt2);
}
.warn {
  margin-top: 10px;
  font-size: 12px;
  color: var(--nga-color-danger);
}
.item-tabs :deep(.el-tabs__header) {
  margin-bottom: 12px;
}
</style>
