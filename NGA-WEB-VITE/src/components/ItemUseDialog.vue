<script setup lang="ts">
/**
 * 道具使用弹窗（目标已知，从「我的道具」或「商店」里挑）
 *
 * 与「道具商店」页里那个弹窗方向相反：
 * - `ItemStoreView`：**道具已知**（商店/仓库的某一件），手动填写使用目标；
 * - 本弹窗：**目标已知**（主题页某楼层 / 用户中心某个 uid），由用户挑道具：
 *   - 「我的道具」→ `act=use`（消耗库存）；
 *   - 「商店」→ 官方 `_ITEM.storeBuyAndUse`（`userItem.js:926-946`）：
 *     `act=store&type=&useArg=&actDscp=buyanduse` 按目标列出**可当场使用**的商品，
 *     选中后 `act=buy_and_use` 直接扣费使用，不入库存（对人/对贴道具不能囤积）。
 *
 * 契约（`ItemApi.md` §2/§3/§5/§15）：
 * - 仓库 `func=item&act=list`，一页约 14 条，`morePage` 续拉；
 * - 使用 `func=item&act=use`，`arg` 按大类拼：对人 = `uid`；对贴 = `tid\tpid\trecommend`
 *   （`pid=0` 表示只对主题；`recommend` 1 支持 / 0 中立 / -1 反对）；
 * - 能否用于该目标由 `bit` 决定：`1` 可对用户、`16` 可对主题、`32` 可对回复；
 *   `64` 锁定、`256` 使用中 → 不可用；`128` 表示使用后消耗；
 * - 商店条目的 `bit` 不含 `if_buy`，故「可买」只看大类，不看这一位。
 */
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  ItemBit,
  ItemType,
  buildReplyUseArg,
  buildUserUseArg,
  buyAndUse,
  fetchInventoryPage,
  fetchItemStore,
  itemPriceText,
  itemTypeLabel,
  useItem,
  type InventoryItem,
  type StoreItem,
} from '@/api/item'
import { fetchCheckIn } from '@/api/checkin'
import { useAccountsStore } from '@/stores/accounts'

const props = defineProps<{
  modelValue: boolean
  /**
   * `user` = 对某个用户（用户中心）；
   * `reply` = 对主题 / 某条回复；
   * `floor` = 主题楼层：对人道具作用于该楼作者，对贴道具作用于该楼（两种都列出来）。
   */
  mode: 'user' | 'reply' | 'floor'
  /** 对人：目标 uid */
  uid?: number | string
  /** 对人：目标昵称（仅用于文案） */
  uname?: string
  /** 对贴：主题 id */
  tid?: number | string
  /** 对贴：回复 id，0/空表示只对主题使用 */
  pid?: number | string
  /** 对贴：楼层标识（如「3 楼」），仅用于文案 */
  floorLabel?: string
  /** `floor` 模式：楼作者 uid（对人道具的目标） */
  authorid?: number
  /** `floor` 模式：楼作者昵称（仅用于文案） */
  authorName?: string
}>()
const emit = defineEmits<{
  'update:modelValue': [boolean]
  /** 使用成功（调用方可刷新主题/仓库） */
  done: []
}>()

const accounts = useAccountsStore()

const visible = computed({
  get: () => props.modelValue,
  set: (v: boolean) => emit('update:modelValue', v),
})

/** 道具来源：自己的仓库 / 商店（购买并使用） */
const source = ref<'inv' | 'store'>('inv')
/** 列表行（仓库项与商店项归一，`from` 决定点确认后调 `use` 还是 `buy_and_use`） */
interface Row {
  key: string
  from: 'inv' | 'store'
  id: number
  type: number
  subType: number
  count: number
  bit: number
  name: string
  description: string
  url: string
  price?: number
  tradeBit?: number
}

const loading = ref(false)
const submitting = ref(false)
const loadError = ref('')
const selectedKey = ref<string | null>(null)
/** 立场（对贴道具的可选参数）：1=支持 0=中立 -1=反对 */
const recommend = ref<0 | 1 | -1>(0)
/** 钱包（N 币是道具商店的计价单位，金币/铜币来自 `check_in get_stat`） */
const wallet = ref<{ money?: number; moneyN?: number } | null>(null)

const invItems = ref<InventoryItem[]>([])
const invPage = ref(1)
const invMore = ref(false)

const storeItems = ref<StoreItem[]>([])

/** 目标 pid（0 = 主楼/只对主题） */
const targetPid = computed(() => Number(props.pid ?? 0) || 0)
/** 是否可能出现「对贴」道具（`reply` 全部、`floor` 混合） */
const mayUseReplyItem = computed(() => props.mode !== 'user')
/** 「对人」道具的目标 uid：用户中心取路由 uid，楼层模式取楼作者 */
const targetUid = computed(() => (props.mode === 'floor' ? props.authorid : props.uid))

const title = computed(() => {
  if (props.mode === 'user') return '使用道具（对人）'
  if (props.mode === 'floor') return '使用道具（本楼层）'
  return '使用道具（对贴）'
})

/** 目标描述：放在弹窗顶部，避免用户用错对象 */
const targetText = computed(() => {
  if (props.mode === 'user') {
    const name = props.uname ? `${props.uname}（UID ${props.uid}）` : `UID ${props.uid}`
    return `目标用户：${name}`
  }
  const floor = props.floorLabel ? ` ${props.floorLabel}` : ''
  const where = targetPid.value
    ? `主题 ${props.tid} / 回复 ${targetPid.value}${floor}`
    : `主题 ${props.tid}（对整个主题使用）`
  if (props.mode === 'floor') {
    const who = props.authorName ? `${props.authorName}（UID ${props.authorid}）` : `UID ${props.authorid}`
    return `目标：${where} · 楼作者 ${who}`
  }
  return `目标：${where}`
})

/** 每件道具的落点：`user` = 楼作者/目标用户，`reply` = 主题或回复 */
function targetKindOf(row: { type: number }): 'user' | 'reply' {
  return row.type === ItemType.TO_USER ? 'user' : 'reply'
}

/**
 * 这件道具能否用于当前目标：
 * - 对人：`type=3` 且有 `USE_ON_USER`（`bit` 缺失时按大类放行）；
 * - 对贴：`type=5` 且有 `USE_ON_POST`（针对回复）或 `USE_ON_TOPIC`（针对主题）。
 */
function fitsTarget(row: { type: number; bit: number }): boolean {
  if (row.type === ItemType.TO_USER) {
    if (props.mode === 'reply') return false
    if (!targetUid.value) return false
    return !row.bit || (row.bit & ItemBit.USE_ON_USER) !== 0
  }
  if (row.type === ItemType.TO_REPLY) {
    if (!mayUseReplyItem.value) return false
    const need = targetPid.value ? ItemBit.USE_ON_POST : ItemBit.USE_ON_TOPIC
    return !row.bit || (row.bit & need) !== 0
  }
  return false
}

/** 不可用原因（锁定 / 使用中 / 售罄）；`null` 表示可用 */
function blockReason(row: Row): string | null {
  if (row.from === 'store') return row.count > 0 ? null : '已售罄'
  if (row.bit & ItemBit.LOCK) return '已锁定'
  if (row.bit & ItemBit.IN_USE) return '使用中'
  return null
}

function rowFromInv(it: InventoryItem): Row {
  return {
    key: `inv:${it.id}`,
    from: 'inv',
    id: it.id,
    type: it.type,
    subType: it.subType,
    count: it.count,
    bit: it.bit,
    name: it.info?.name || `${itemTypeLabel(it.type)} ${it.subType}`,
    description: it.info?.description ?? '',
    url: it.info?.url ?? '',
  }
}

function rowFromStore(it: StoreItem): Row {
  return {
    key: `store:${it.id}`,
    from: 'store',
    id: it.id,
    type: it.type,
    subType: it.subType,
    count: it.count,
    bit: it.bit,
    name: it.info?.name || `${itemTypeLabel(it.type)} ${it.subType}`,
    description: it.info?.description ?? '',
    url: it.info?.url ?? '',
    price: it.price,
    tradeBit: it.tradeBit,
  }
}

const rows = computed<Row[]>(() => {
  const list = source.value === 'inv' ? invItems.value.map(rowFromInv) : storeItems.value.map(rowFromStore)
  return list.filter(fitsTarget)
})
const selected = computed(() => rows.value.find((r) => r.key === selectedKey.value) ?? null)
/** 仓库项使用后是否会被消耗（`if_consume`） */
const willConsume = computed(
  () => selected.value?.from === 'inv' && Boolean(selected.value.bit & ItemBit.CONSUME),
)
/** 是否展示「立场」：对贴模式常显；楼层混合模式只在对贴道具被选中时显 */
const showStance = computed(
  () => props.mode === 'reply' || (!!selected.value && targetKindOf(selected.value) === 'reply'),
)
const footerText = computed(() => (source.value === 'store' ? '购买并使用' : '使用'))
/** 商店标签上的提示（N 币是商店计价单位，余额不足时服务端会报「你的资金不足」） */
const walletText = computed(() => {
  const w = wallet.value
  if (!w) return ''
  const parts: string[] = []
  if (w.moneyN !== undefined) parts.push(`N 币 ${w.moneyN}`)
  if (w.money !== undefined) parts.push(`金币 ${w.money}`)
  return parts.join(' · ')
})

async function loadInventory(p = 1) {
  loading.value = true
  loadError.value = ''
  try {
    const res = await fetchInventoryPage(p)
    invItems.value = p === 1 ? res.items : [...invItems.value, ...res.items]
    invPage.value = res.currentPage
    invMore.value = res.morePage
  } catch (e) {
    loadError.value = e instanceof Error ? e.message : String(e)
    if (p === 1) invItems.value = []
  } finally {
    loading.value = false
  }
}

/**
 * 商店列表：按目标拉「可当场使用」的商品。
 * 官方 `_ITEM.storeBuyAndUse(1, type, subTypes, useArg, title)` 一次一个大类，
 * 楼层混合模式要两类都拉（对人 = 楼作者，对贴 = 本楼）。
 * `recommend` 参与对贴的 `useArg`，故立场变化后要重拉。
 */
async function loadStore() {
  loading.value = true
  loadError.value = ''
  try {
    const jobs: Promise<StoreItem[]>[] = []
    if (props.mode !== 'reply' && targetUid.value) {
      jobs.push(
        fetchItemStore(1, {
          type: ItemType.TO_USER,
          useArg: buildUserUseArg(targetUid.value),
          actDscp: 'buyanduse',
        }).then((r) => r.items),
      )
    }
    if (mayUseReplyItem.value && Number(props.tid ?? 0)) {
      jobs.push(
        fetchItemStore(1, {
          type: ItemType.TO_REPLY,
          useArg: buildReplyUseArg(Number(props.tid), targetPid.value, recommend.value),
          actDscp: 'buyanduse',
        }).then((r) => r.items),
      )
    }
    const groups = await Promise.all(jobs)
    storeItems.value = groups.flat()
  } catch (e) {
    loadError.value = e instanceof Error ? e.message : String(e)
    storeItems.value = []
  } finally {
    loading.value = false
  }
}

function reloadCurrent() {
  return source.value === 'inv' ? loadInventory(1) : loadStore()
}

/** 余额用于商店页提示；失败不影响主流程（签到接口有频率限制） */
async function loadWallet() {
  try {
    const info = await fetchCheckIn()
    wallet.value = info.money ? { money: info.money.money, moneyN: info.money.moneyN } : null
  } catch {
    wallet.value = null
  }
}

/**
 * 打开即拉库存。`immediate` 是必需的：主题页的 `<ItemUseDialog v-if="payload">` 会在
 * 「弹窗已为 true」时才挂载，没有 immediate 就等不到这次 `modelValue` 变化。
 */
watch(
  () => props.modelValue,
  (open) => {
    if (!open) return
    selectedKey.value = null
    recommend.value = 0
    source.value = 'inv'
    if (!accounts.active) {
      ElMessage.warning('请先在右上角导入账号 Cookie')
      return
    }
    void loadInventory(1)
    void loadWallet()
  },
  { immediate: true },
)

/** 切到商店时才拉商品（避免每次开弹窗都多打两个请求） */
watch(source, (s) => {
  if (!props.modelValue) return
  selectedKey.value = null
  if (s === 'store' && !storeItems.value.length) void loadStore()
})

/** 立场改变会改对贴的 `useArg`，商店列表要跟着重拉 */
watch(recommend, () => {
  if (source.value !== 'store' || !mayUseReplyItem.value) return
  selectedKey.value = null
  void loadStore()
})

function pick(row: Row) {
  if (blockReason(row)) return
  selectedKey.value = row.key
}

/** 拼 `arg`：对人道具落 uid，对贴道具落 `tid\tpid\trecommend` */
function buildArg(row: Row): string | null {
  if (targetKindOf(row) === 'user') {
    if (!targetUid.value) {
      ElMessage.warning('缺少目标用户 uid')
      return null
    }
    return buildUserUseArg(targetUid.value)
  }
  const tid = Number(props.tid ?? 0)
  if (!tid) {
    ElMessage.warning('缺少主题 ID')
    return null
  }
  return buildReplyUseArg(tid, targetPid.value, recommend.value)
}

async function submit() {
  const row = selected.value
  if (!row) {
    ElMessage.warning('请先选择一件道具')
    return
  }
  const block = blockReason(row)
  if (block) {
    ElMessage.warning(`该道具${block}，暂不能使用`)
    return
  }
  const arg = buildArg(row)
  if (arg === null) return

  const verb = row.from === 'store' ? '购买并使用' : '使用'
  const price = row.price !== undefined ? itemPriceText(row.price, row.tradeBit ?? 0) : ''
  const priceText = row.from === 'store' && price ? `，花费 ${price}` : ''
  const tail = willConsume.value ? '，使用后会消耗 1 个' : ''
  try {
    await ElMessageBox.confirm(
      `确定${verb}「${row.name}」？${targetText.value}${priceText}${tail}。`,
      `${verb}道具`,
      { type: 'warning', confirmButtonText: verb },
    )
  } catch {
    return
  }

  submitting.value = true
  try {
    const msg =
      row.from === 'store' ? await buyAndUse(row.id, arg) : await useItem(row.id, arg)
    ElMessage.success(msg || '操作成功')
    visible.value = false
    emit('done')
    void reloadCurrent()
    void loadWallet()
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="title" width="560px" append-to-body>
    <div class="target">{{ targetText }}</div>

    <div class="source-bar">
      <el-radio-group v-model="source" size="small">
        <el-radio-button value="inv">我的道具</el-radio-button>
        <el-radio-button value="store">商店（购买并使用）</el-radio-button>
      </el-radio-group>
      <span v-if="source === 'store' && walletText" class="wallet">{{ walletText }}</span>
    </div>

    <div v-if="showStance" class="stance">
      <span class="stance-label">立场（对贴道具）</span>
      <el-radio-group v-model="recommend" size="small">
        <el-radio-button :value="1">支持</el-radio-button>
        <el-radio-button :value="0">中立</el-radio-button>
        <el-radio-button :value="-1">反对</el-radio-button>
      </el-radio-group>
    </div>

    <div v-loading="loading" class="list">
      <div
        v-for="row in rows"
        :key="row.key"
        class="row"
        :class="{ active: row.key === selectedKey, disabled: !!blockReason(row) }"
        @click="pick(row)"
      >
        <el-image v-if="row.url" :src="row.url" class="icon" fit="contain" lazy />
        <div v-else class="icon icon-fallback">{{ row.name.slice(0, 2) }}</div>
        <div class="meta">
          <div class="name">
            {{ row.name }}
            <span v-if="row.from === 'inv'" class="x">×{{ row.count }}</span>
            <span v-if="mode === 'floor'" class="kind">{{ itemTypeLabel(row.type) }}</span>
          </div>
          <div class="dscp">
            <template v-if="row.from === 'store' && row.price !== undefined">
              <b class="price">{{ itemPriceText(row.price, row.tradeBit ?? 0) }}</b>
            </template>
            {{ row.description }}
            <span v-if="mode === 'floor' && targetKindOf(row) === 'user'" class="scope">→ 对楼作者使用</span>
            <span v-else-if="mode === 'floor'" class="scope">→ 对本楼层使用</span>
          </div>
          <div v-if="blockReason(row)" class="warn">{{ blockReason(row) }}</div>
        </div>
        <div class="radio" :class="{ on: row.key === selectedKey }" />
      </div>

      <div v-if="!loading && !rows.length" class="empty">
        <template v-if="loadError">{{ loadError }}</template>
        <template v-else-if="source === 'store'">商店里没有可用于该目标的道具，可能已停售或权限不足</template>
        <template v-else>
          {{ mode === 'user' ? '仓库里没有可用于其他用户的道具' : '仓库里没有可用于该楼层/主题的道具' }}
          <router-link class="link" to="/items" @click="visible = false">去道具商店</router-link>
        </template>
      </div>
    </div>

    <div v-if="source === 'inv' && invMore" class="more">
      <el-button size="small" :loading="loading" @click="loadInventory(invPage + 1)">加载更多</el-button>
    </div>

    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" :disabled="!selected" @click="submit">
        {{ footerText }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.target {
  margin-bottom: 10px;
  padding: 8px 10px;
  border-radius: 6px;
  background: var(--el-fill-color-light);
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.source-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}
.wallet {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.stance {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}
.stance-label {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.list {
  max-height: 400px;
  overflow-y: auto;
}
.row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  margin-bottom: 8px;
  cursor: pointer;
}
.row:hover {
  border-color: var(--el-color-primary-light-5);
}
.row.active {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.row.disabled {
  opacity: 0.55;
  cursor: not-allowed;
}
.icon {
  width: 40px;
  height: 40px;
  flex: 0 0 40px;
}
.icon-fallback {
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 6px;
  background: var(--el-fill-color);
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.meta {
  flex: 1;
  min-width: 0;
}
.name {
  font-size: 14px;
  font-weight: 600;
}
.x {
  font-weight: 400;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.kind {
  margin-left: 6px;
  padding: 0 5px;
  border-radius: 3px;
  background: var(--el-fill-color);
  font-size: 11px;
  font-weight: 400;
  color: var(--el-text-color-secondary);
}
.dscp {
  margin-top: 2px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.price {
  margin-right: 6px;
  color: var(--el-color-danger);
}
.scope {
  margin-left: 4px;
  color: var(--el-color-primary);
}
.warn {
  margin-top: 2px;
  font-size: 12px;
  color: var(--el-color-warning);
}
.radio {
  width: 14px;
  height: 14px;
  flex: 0 0 14px;
  border-radius: 50%;
  border: 1px solid var(--el-border-color);
}
.radio.on {
  border-color: var(--el-color-primary);
  box-shadow: inset 0 0 0 4px var(--el-color-primary);
}
.empty {
  padding: 24px 0;
  text-align: center;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.link {
  margin-left: 6px;
  color: var(--el-color-primary);
  text-decoration: none;
}
.more {
  margin-top: 8px;
  text-align: center;
}
</style>
