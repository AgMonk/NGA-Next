<script setup lang="ts">
/**
 * 主题投票 / 投注块（`read.php` 主题 `vote` 字段，数据解析见 api/topicRead.ts 的 parseVote）
 *
 * 对齐官方 `read.js`：
 * - 展示（`commonui.voteDefault` / `voteBet` / `voteScore`）：选项、票数、组内百分比、
 *   进度条（组内最高项撑到 75% 以上——这里用「组内最大值 = 满格」等价实现）、
 *   顶部「共 N 人参与 · 共 M 票（· 投注 X 铜币）」，底部一行规则（最多选择 / 结束时间 /
 *   结果可见方式 / 声望门槛），已结算时给胜出项标红「胜出」；
 * - 提交（`commonui.vote.submit`）：`voteid` 逗号串——投票是选项 id，投注是
 *   `选项id,投注额` 成对；上限为 `max_select` 项、投注额须落在 `min~max` 铜币；
 * - 官方结算按钮只在「已截止 + admincheck」出现，Old God 账号实测也是「权限不够」，
 *   故本组件不做结算，只在已结算时展示胜出项。
 *
 * 交互约定：`ended`（超过 `end`）或 `done`（已结算）时只读；未登录给提示而不是隐藏，
 * 免得用户以为主题没有投票。
 */
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { submitVote, type VoteData, type VoteOption } from '@/api/topicRead'
import { fmtUnixTime } from '@/utils/format'
import { useAccountsStore } from '@/stores/accounts'

const props = defineProps<{
  /** 已解析的投票数据 */
  vote: VoteData
  /** 主题 id（`voteid` 提交用） */
  tid: number
}>()
const emit = defineEmits<{
  /** 提交成功（父组件重新拉一次主题，刷新统计） */
  (e: 'refresh'): void
}>()

const accounts = useAccountsStore()

/** 投票：已选选项 id（单选/多选）；投注不用它 */
const selected = ref<number[]>([])
/** 投注：选项 id → 投注额（铜币，未填为 undefined） */
const amounts = reactive<Record<number, number | undefined>>({})
const busy = ref(false)

const isBet = computed(() => props.vote.kind === 'bet')
const isScore = computed(() => props.vote.kind === 'score' || props.vote.kind === 'score-reply')
const title = computed(() => (isBet.value ? '投注' : isScore.value ? '评分' : '投票'))
const multiple = computed(() => props.vote.maxSelect > 1)
const hasOptions = computed(() => props.vote.options.length > 0)
/** 可操作：有选项、未截止、未结算、非评分类；登录状态另外判断 */
const canOperate = computed(
  () => hasOptions.value && !isScore.value && !props.vote.ended && !props.vote.done,
)
const needLogin = computed(() => canOperate.value && !accounts.active)

/** 分组（选项文本 `===` 切组，多数主题只有 1 组） */
interface VoteGroup {
  index: number
  options: VoteOption[]
  count: number
  money: number
}
const groups = computed<VoteGroup[]>(() => {
  const out: VoteGroup[] = []
  for (const o of props.vote.options) {
    let g = out.find((x) => x.index === o.group)
    if (!g) {
      g = { index: o.group, options: [], count: 0, money: 0 }
      out.push(g)
    }
    g.options.push(o)
    g.count += o.count
    g.money += o.money
  }
  return out
})
const grouped = computed(() => groups.value.length > 1)

/** 组内最大值（进度条相对宽度） */
function maxOf(g: VoteGroup, field: 'count' | 'money'): number {
  return g.options.reduce((m, o) => Math.max(m, o[field]), 0)
}

/** 进度条宽度：组内最大值撑满，其余按比例（官方用 0.75 下限的倍率，效果等价） */
function barWidth(o: VoteOption, g: VoteGroup, field: 'count' | 'money'): string {
  const max = maxOf(g, field)
  if (!max) return '0%'
  const ratio = Math.min(1, o[field] / max)
  return `${Math.max(ratio > 0 ? 2 : 0, Math.round(ratio * 1000) / 10)}%`
}

/** 百分比文案（一位小数） */
function percentText(value: number, total: number): string {
  if (!total) return '0%'
  return `${Math.round((value / total) * 1000) / 10}%`
}

/** 评分类：选项均分（`money` 存该项总分） */
function avgScore(o: VoteOption): string {
  if (!o.count) return '0 分'
  return `${Math.round((o.money / o.count) * 100) / 100} 分`
}

function isChosen(id: number): boolean {
  return selected.value.includes(id)
}

function toggle(id: number) {
  if (!canOperate.value || isBet.value) return
  if (!multiple.value) {
    selected.value = isChosen(id) ? [] : [id]
    return
  }
  const i = selected.value.indexOf(id)
  if (i >= 0) {
    selected.value.splice(i, 1)
    return
  }
  if (selected.value.length >= props.vote.maxSelect) {
    ElMessage.warning(`最多只能选择 ${props.vote.maxSelect} 项`)
    return
  }
  selected.value.push(id)
}

/** 投注额下限/上限（服务端 min/max；缺省时只要求正整数） */
const betMin = computed(() => (props.vote.min && props.vote.min > 0 ? props.vote.min : 1))
const betMax = computed(() => (props.vote.max && props.vote.max > 0 ? props.vote.max : 9999999))

/** 组装 `voteid`：投票 = 选项 id 列表；投注 = `id,金额` 成对 */
function buildVoteId(): string | null {
  if (isBet.value) {
    const pairs: string[] = []
    for (const o of props.vote.options) {
      const amount = Number(amounts[o.id] ?? 0)
      if (!amount) continue
      if (amount < betMin.value || amount > betMax.value) {
        ElMessage.warning(`投注额需在 ${betMin.value} ~ ${betMax.value} 铜币之间`)
        return null
      }
      pairs.push(String(o.id), String(Math.trunc(amount)))
    }
    if (!pairs.length) {
      ElMessage.warning('请至少给一个选项填写投注额')
      return null
    }
    if (pairs.length / 2 > props.vote.maxSelect) {
      ElMessage.warning(`最多只能投注 ${props.vote.maxSelect} 项`)
      return null
    }
    return pairs.join(',')
  }
  if (!selected.value.length) {
    ElMessage.warning('请先选择投票选项')
    return null
  }
  return selected.value.join(',')
}

async function submit() {
  if (busy.value) return
  if (!accounts.active) {
    ElMessage.warning('请先在右上角导入账号 Cookie')
    return
  }
  const voteid = buildVoteId()
  if (voteid === null) return
  busy.value = true
  try {
    const message = await submitVote(props.tid, voteid)
    ElMessage.success(message)
    selected.value = []
    for (const key of Object.keys(amounts)) delete amounts[Number(key)]
    // 统计（票数/投注额）只在重新读主题后才更新，交给父组件刷新
    emit('refresh')
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    busy.value = false
  }
}

/** 换主题（同组件实例复用）时清空上一帖的勾选与投注额 */
watch(
  () => props.tid,
  () => {
    selected.value = []
    for (const key of Object.keys(amounts)) delete amounts[Number(key)]
  },
)
</script>

<template>
  <div v-if="hasOptions" class="vote-block" :class="{ bet: isBet, score: isScore }">
    <div class="vote-head">
      <span class="vote-title">{{ title }}</span>
      <el-tag v-if="vote.ended" size="small" type="info">已结束</el-tag>
      <el-tag v-if="vote.done" size="small" type="danger">已结算</el-tag>
      <span class="spacer" />
      <span class="vote-summary">
        {{ vote.totalPeople }} 人{{ title }}
        <template v-if="!isScore"> · 共 {{ vote.totalCount }} 票</template>
        <template v-if="isBet && vote.totalMoney"> · 投注 {{ vote.totalMoney }} 铜币</template>
      </span>
    </div>

    <div v-for="g in groups" :key="g.index" class="vote-group">
      <div v-if="grouped" class="group-head">
        第 {{ g.index + 1 }} 组 · 共 {{ g.count }} 票<template v-if="isBet"> · 投注 {{ g.money }} 铜币</template>
      </div>

      <div
        v-for="o in g.options"
        :key="o.id"
        class="vote-row"
        :class="{ winner: o.winner, chosen: isChosen(o.id) }"
      >
        <label class="opt-label">
          <input
            v-if="canOperate && !isBet"
            :type="multiple ? 'checkbox' : 'radio'"
            :checked="isChosen(o.id)"
            :disabled="!accounts.active"
            @change="toggle(o.id)"
          />
          <span class="opt-text">{{ o.label }}</span>
          <span v-if="o.winner" class="win">胜出</span>
        </label>

        <!-- 投注：每个选项填一个金额 -->
        <div v-if="isBet && canOperate && accounts.active" class="bet-input" @click.stop>
          <el-input-number
            v-model="amounts[o.id]"
            :min="betMin"
            :max="betMax"
            :step="100"
            :controls="false"
            size="small"
            placeholder="铜币"
            class="bet-number"
          />
        </div>

        <!-- 统计：评分类只有均分 -->
        <template v-if="isScore">
          <div class="stat">
            <span class="num">{{ avgScore(o) }}</span>
            <div class="bar"><i :style="{ width: barWidth(o, g, 'money') }" /></div>
          </div>
        </template>
        <template v-else>
          <div class="stat">
            <span class="num">{{ o.count }} 票</span>
            <span class="pct">{{ percentText(o.count, g.count) }}</span>
            <div class="bar"><i :style="{ width: barWidth(o, g, 'count') }" /></div>
          </div>
          <div v-if="isBet" class="stat bet-stat">
            <span class="num">投注 {{ o.money }} 铜币</span>
            <span class="pct">{{ percentText(o.money, g.money) }}</span>
            <div class="bar money"><i :style="{ width: barWidth(o, g, 'money') }" /></div>
          </div>
        </template>
      </div>
    </div>

    <div class="vote-info">
      <template v-if="isBet">
        投注最少 {{ betMin }} 最多 {{ betMax }} 铜币（10000 铜币 = 100 银币 = 1 金币）
      </template>
      <template v-else-if="!isScore">最多选择 {{ vote.maxSelect }} 项</template>
      <template v-if="vote.end"> · 结束时间 {{ fmtUnixTime(vote.end) }}</template>
      <template v-if="vote.opt & 1"> · 提交后可查看结果</template>
      <template v-if="vote.opt & 2"> · 结束后可查看结果</template>
      <template v-if="vote.priv"> · 需要达到 {{ vote.priv.replace(/r-?\d+_/, '') }} 版面声望以上</template>
      <template v-if="vote.done"> · 已结算</template>
    </div>

    <div v-if="canOperate" class="vote-actions">
      <el-button v-if="needLogin" size="small" disabled>登录后可{{ title }}</el-button>
      <el-button v-else size="small" type="primary" :loading="busy" @click="submit">{{ title }}</el-button>
    </div>
  </div>
</template>

<style scoped>
.vote-block {
  margin: 0 0 12px;
  padding: 10px 12px 8px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  background: var(--el-fill-color-blank);
}
.vote-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}
.vote-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.spacer {
  flex: 1;
}
.vote-summary {
  font-size: 12px;
  color: var(--nga-txt2, #8a93a6);
}
.vote-group + .vote-group {
  margin-top: 6px;
}
.group-head {
  margin: 6px 0 4px;
  font-size: 12px;
  color: var(--nga-txt2, #8a93a6);
}
.vote-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 5px 6px;
  border-radius: 6px;
}
.vote-row:nth-child(odd) {
  background: var(--el-fill-color-lighter);
}
.vote-row.chosen {
  background: var(--el-color-primary-light-9);
}
.vote-row.winner .opt-text {
  color: var(--el-color-danger);
  font-weight: 600;
}
.opt-label {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: 1 1 40%;
  min-width: 0;
  cursor: pointer;
  font-size: 13px;
  line-height: 1.5;
}
.opt-label input {
  flex: 0 0 auto;
  accent-color: var(--el-color-primary);
}
.opt-text {
  word-break: break-word;
}
.win {
  flex: 0 0 auto;
  padding: 0 5px;
  border-radius: 3px;
  border: 1px solid var(--el-color-danger);
  color: var(--el-color-danger);
  font-size: 11px;
  line-height: 16px;
}
.bet-input {
  flex: 0 0 96px;
}
.bet-number {
  width: 96px;
}
.stat {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: 1 1 40%;
  min-width: 0;
}
.stat.bet-stat {
  flex-basis: 45%;
}
.num {
  flex: 0 0 auto;
  font-size: 12px;
  color: var(--el-text-color-regular);
  white-space: nowrap;
}
.pct {
  flex: 0 0 48px;
  font-size: 12px;
  color: var(--nga-txt2, #8a93a6);
  text-align: right;
}
.bar {
  flex: 1 1 auto;
  min-width: 40px;
  height: 8px;
  border-radius: 4px;
  background: var(--el-fill-color-dark);
  overflow: hidden;
}
.bar i {
  display: block;
  height: 100%;
  border-radius: 4px;
  background: var(--el-color-primary-light-3);
  transition: width 0.2s ease;
}
.bar.money i {
  background: var(--el-color-warning-light-3);
}
.vote-info {
  margin-top: 8px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--nga-txt2, #8a93a6);
}
.vote-actions {
  margin-top: 6px;
}
</style>
