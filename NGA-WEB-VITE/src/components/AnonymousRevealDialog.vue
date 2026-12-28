<script setup lang="ts">
/**
 * 匿名识破弹窗（只读）
 *
 * 从匿名楼层的「👤 → 识破匿名」进入。两种用法：
 * 1. 选择/输入一个实名用户，单独比对该用户与匿名楼；
 * 2. 留空并点「扫描全主题」，自动遍历主题中出现过的实名用户，覆盖率 100% 命中即停，
 *    无 100% 命中时列出全部达标者。
 *
 * 请求期间锁定弹窗（X / 遮罩 / ESC / 关闭按钮均禁用），只能通过「中止识破」结束并关闭。
 * 判定实现与契约见 `src/api/anonymousReveal.ts` / `TopicReadApi.md` §17。
 */
import { computed, nextTick, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { TopicUser } from '@/api/topicRead'
import { fmtClock } from '@/utils/profileStats'
import {
  revealAnonymous,
  revealAnonymousAll,
  RevealAbortedError,
  type RevealCandidate,
  type RevealResult,
} from '@/api/anonymousReveal'

const props = defineProps<{
  modelValue: boolean
  tid: number
  /** 匿名楼 pid（`opt=512` 视图入口锚点） */
  anonymPid: number
  anonymName?: string
  lou?: number
  /** 当前页用户上下文里的实名用户（作为候选） */
  users: TopicUser[]
  /** 主题作者 uid：打开时预填，方便先验证最常见的情形 */
  defaultUid?: number
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
}>()

const selectedUid = ref<number | string | undefined>()
const busy = ref(false)
const busyText = ref('')
const abortController = ref<AbortController>()
const result = ref<RevealResult>()
const matches = ref<RevealCandidate[]>()
const scanInfo = ref('')
const errorText = ref('')
const abortedHint = ref('')

/* ── 查询日志框 ────────────────────────────────────────── */

/** 查询日志保留条数上限（超出丢最旧的） */
const MAX_LOGS = 300
interface LogLine {
  /** 事件时间（毫秒） */
  ts: number
  text: string
}
const logs = ref<LogLine[]>([])
const logBox = ref<HTMLElement>()
function pushLog(text: string) {
  logs.value.push({ ts: Date.now(), text })
  if (logs.value.length > MAX_LOGS) logs.value.splice(0, logs.value.length - MAX_LOGS)
}
/** 新日志到达时滚到底部 */
watch(
  () => logs.value.length,
  () => {
    void nextTick(() => logBox.value?.scrollTo({ top: logBox.value.scrollHeight }))
  },
)

const candidates = computed(() =>
  props.users
    .filter((u) => u.uid > 0)
    .map((u) => ({ value: u.uid, label: `${u.username} (${u.uid})` }))
    .sort((a, b) => a.label.localeCompare(b.label)),
)

const extraUsers = computed<Record<number, string>>(() => {
  const out: Record<number, string> = {}
  for (const u of props.users) if (u.uid > 0 && u.username) out[u.uid] = u.username
  return out
})

const targetLabel = computed(() => {
  const parts: string[] = []
  if (props.lou !== undefined && props.lou > 0) parts.push(`${props.lou} 楼`)
  if (props.anonymName) parts.push(props.anonymName)
  parts.push(`pid ${props.anonymPid}`)
  return parts.join(' · ')
})

watch(
  () => props.modelValue,
  (open) => {
    if (!open) {
      // 兜底：任何外部关闭都中止在途请求，避免后台继续抓取
      abortController.value?.abort()
      return
    }
    selectedUid.value = props.defaultUid && props.defaultUid > 0 ? props.defaultUid : undefined
    reset()
  },
)

function reset() {
  result.value = undefined
  matches.value = undefined
  scanInfo.value = ''
  errorText.value = ''
  busyText.value = ''
  abortedHint.value = ''
  logs.value = []
  abortController.value = undefined
}

/** 关闭只在非请求中生效；请求期间由模板拦截所有关闭入口 */
function close() {
  if (busy.value) return
  emit('update:modelValue', false)
}

/** el-dialog 的 update:modelValue：请求中忽略外部关闭请求 */
function onDialogUpdate(value: boolean) {
  if (!value && busy.value) return
  emit('update:modelValue', value)
}

/** 中止识破：触发 AbortSignal，等待当前请求在检查点退出后解锁弹窗 */
function abort() {
  abortController.value?.abort()
  busyText.value = '正在中止…'
}

/** 楼层号列表过长时截断展示，避免一个高匿名帖把弹窗撑到几屏 */
function joinLous(lous: number[]): string {
  const head = lous.slice(0, 120).join(', ')
  return lous.length > 120 ? `${head} …（共 ${lous.length} 个）` : head || '（无可见楼层）'
}

/** 表格插槽 row 为 DefaultRow，集中收窄为 RevealCandidate，避免在模板上标注插槽类型 */
function asCandidate(row: unknown): RevealCandidate {
  return row as RevealCandidate
}
const candidateName = (row: unknown) => asCandidate(row).name
const candidateUid = (row: unknown) => asCandidate(row).uid
const candidateRows = (row: unknown) => asCandidate(row).result.author.rows
const candidateAuthorLous = (row: unknown) => asCandidate(row).result.author.lous.length
const candidateAnonLous = (row: unknown) => asCandidate(row).result.anonymous.lous.length
const candidateCoverage = (row: unknown) => {
  const r = asCandidate(row).result
  return `${r.unionCount} / ${r.author.rows}（${(r.coverage * 100).toFixed(1)}%）`
}

/** 指定用户比对 */
async function run() {
  if (busy.value) return
  const uid = Number(selectedUid.value)
  if (!Number.isFinite(uid) || uid <= 0) {
    ElMessage.warning('请选择或输入有效的实名用户 UID；留空可改为扫描全主题用户')
    return
  }
  reset()
  const controller = new AbortController()
  abortController.value = controller
  busy.value = true
  busyText.value = '抓取两个筛选视图…'
  try {
    result.value = await revealAnonymous({
      tid: props.tid,
      uid,
      anonymPid: props.anonymPid,
      signal: controller.signal,
      onLog: pushLog,
      onWait: (text) => { busyText.value = text; pushLog(text) },
    })
  } catch (e) {
    if (e instanceof RevealAbortedError) abortedHint.value = '识破已中止，可关闭或重新执行'
    else errorText.value = e instanceof Error ? e.message : String(e)
  } finally {
    busy.value = false
    busyText.value = ''
    abortController.value = undefined
  }
}

/** 不指定用户：扫描全主题候选，100% 命中即停；否则列出所有判定成立者 */
async function runAll() {
  if (busy.value) return
  reset()
  const controller = new AbortController()
  abortController.value = controller
  busy.value = true
  busyText.value = '抓取匿名视图…'
  try {
    const out = await revealAnonymousAll({
      tid: props.tid,
      anonymPid: props.anonymPid,
      extraUsers: extraUsers.value,
      maxUsers: 30,
      signal: controller.signal,
      onLog: pushLog,
      onWait: (text) => { busyText.value = text; pushLog(text) },
      onProgress: (done, total, name) => {
        busyText.value = total > 0 ? `比对用户 ${done}/${total}${name ? `：${name}` : ''}` : ''
        if (name) pushLog(`比对用户 ${done}/${total}：${name}`)
      },
    })
    matches.value = out.matched
    const tail = out.stoppedOnPerfect
      ? '（已达 100% 覆盖，命中即停）'
      : out.scanned < out.candidates
        ? `（仅扫描前 ${out.scanned} 位）`
        : ''
    scanInfo.value = `扫描 ${out.scanned} 位用户（候选共 ${out.candidates} 位），判定成立 ${out.matched.length} 位${tail}`
  } catch (e) {
    if (e instanceof RevealAbortedError) abortedHint.value = '识破已中止，可关闭或重新执行'
    else errorText.value = e instanceof Error ? e.message : String(e)
  } finally {
    busy.value = false
    busyText.value = ''
    abortController.value = undefined
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    append-to-body
    title="匿名识破"
    width="820px"
    top="6vh"
    :close-on-click-modal="!busy"
    :close-on-press-escape="!busy"
    :show-close="!busy"
    @update:model-value="onDialogUpdate"
  >
    <div class="rv-target">目标匿名楼层：{{ targetLabel }}</div>

    <el-alert
      class="rv-hint"
      type="info"
      :closable="false"
      show-icon
      title="判定口径：两侧 __ROWS 一致、可见楼层号无交集、并集数量 ≥ __ROWS 的 90%。结果是基于筛选视图的推断，不等同于服务端实名信息。"
    />

    <div class="rv-form">
      <span class="rv-label">对比用户</span>
      <el-select
        v-model="selectedUid"
        filterable
        allow-create
        default-first-option
        clearable
        placeholder="选择当前页用户，或直接输入 UID；留空可扫描全主题"
        class="rv-select"
      >
        <el-option v-for="u in candidates" :key="u.value" :label="u.label" :value="u.value" />
      </el-select>
      <el-button type="primary" :loading="busy" :disabled="!selectedUid || busy" @click="run">比对所选用户</el-button>
      <el-button :loading="busy" :disabled="busy" @click="runAll">扫描全主题用户</el-button>
      <span v-if="busyText" class="rv-progress">{{ busyText }}</span>
    </div>

    <!-- 查询日志：限高滚动，逐行显示时间戳 + 正在查询什么 / 获得多少结果 -->
    <div v-if="logs.length" ref="logBox" class="rv-log">
      <div v-for="(l, i) in logs" :key="i" class="rv-log-line">
        <span class="rv-log-ts">{{ fmtClock(l.ts) }}</span>{{ l.text }}
      </div>
    </div>

    <el-alert v-if="abortedHint" class="rv-result" type="warning" show-icon :closable="false" :title="abortedHint" />
    <el-alert v-if="errorText" class="rv-result" type="error" show-icon :closable="false" :title="errorText" />

    <template v-if="result">
      <el-alert
        class="rv-result"
        :type="result.matched ? 'success' : 'warning'"
        show-icon
        :closable="false"
        :title="result.reason"
      />
      <el-descriptions :column="2" border size="small" class="rv-metrics">
        <el-descriptions-item label="实名 UID">{{ selectedUid }}</el-descriptions-item>
        <el-descriptions-item label="匿名 PID">{{ anonymPid }}</el-descriptions-item>
        <el-descriptions-item label="__ROWS（实名）">
          {{ result.author.rows }}<span v-if="result.author.rowsRecovered" class="rv-recovered">（末页还原）</span>
        </el-descriptions-item>
        <el-descriptions-item label="__ROWS（匿名）">
          {{ result.anonymous.rows }}<span v-if="result.anonymous.rowsRecovered" class="rv-recovered">（末页还原）</span>
        </el-descriptions-item>
        <el-descriptions-item label="实名可见楼层">{{ result.author.lous.length }} 层 / {{ result.author.pages }} 页</el-descriptions-item>
        <el-descriptions-item label="匿名可见楼层">{{ result.anonymous.lous.length }} 层 / {{ result.anonymous.pages }} 页</el-descriptions-item>
        <el-descriptions-item label="交集楼层">{{ result.intersection.length }} 个</el-descriptions-item>
        <el-descriptions-item label="并集覆盖">
          {{ result.unionCount }} / {{ result.author.rows }}（{{ (result.coverage * 100).toFixed(1) }}%）
        </el-descriptions-item>
      </el-descriptions>
      <div class="rv-lou-line"><span class="rv-label">实名可见：</span>{{ joinLous(result.author.lous) }}</div>
      <div class="rv-lou-line"><span class="rv-label">匿名可见：</span>{{ joinLous(result.anonymous.lous) }}</div>
    </template>

    <template v-if="matches">
      <el-alert
        class="rv-result"
        :type="matches.length ? 'success' : 'warning'"
        show-icon
        :closable="false"
        :title="scanInfo"
      />
      <el-table v-if="matches.length" :data="matches" size="small" border class="rv-table">
        <el-table-column label="用户" min-width="180">
          <template #default="{ row }">{{ candidateName(row) }}（{{ candidateUid(row) }}）</template>
        </el-table-column>
        <el-table-column label="__ROWS" width="100">
          <template #default="{ row }">{{ candidateRows(row) }}</template>
        </el-table-column>
        <el-table-column label="实名楼层" width="100">
          <template #default="{ row }">{{ candidateAuthorLous(row) }}</template>
        </el-table-column>
        <el-table-column label="匿名楼层" width="100">
          <template #default="{ row }">{{ candidateAnonLous(row) }}</template>
        </el-table-column>
        <el-table-column label="并集覆盖" min-width="130">
          <template #default="{ row }">{{ candidateCoverage(row) }}</template>
        </el-table-column>
      </el-table>
      <div v-else class="rv-empty">未找到满足判定口径的用户。</div>
    </template>

    <template #footer>
      <el-button v-if="busy" type="danger" plain :disabled="abortController?.signal.aborted" @click="abort">
        中止识破
      </el-button>
      <el-button :disabled="busy" @click="close">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.rv-target {
  font-size: 13px;
  margin-bottom: 8px;
}
.rv-hint {
  margin-bottom: 12px;
}
.rv-form {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.rv-label {
  font-size: 13px;
  color: var(--nga-txt2, #8a93a6);
  white-space: nowrap;
}
.rv-select {
  width: 300px;
  max-width: 100%;
}
.rv-progress {
  font-size: 12px;
  color: var(--nga-txt2, #8a93a6);
}
.rv-log {
  margin-top: 10px;
  max-height: 180px;
  overflow-y: auto;
  border: 1px solid var(--nga-border, #e5e7eb);
  border-radius: 6px;
  background: var(--nga-bg2, #fafbfc);
  padding: 6px 10px;
  font-size: 12px;
  line-height: 1.7;
}
.rv-log-line {
  word-break: break-all;
  font-variant-numeric: tabular-nums;
}
.rv-log-ts {
  color: var(--nga-txt2, #8a93a6);
  margin-right: 8px;
}
.rv-result {
  margin-top: 12px;
}
.rv-metrics {
  margin-top: 12px;
}
.rv-recovered {
  font-size: 11px;
  color: var(--nga-txt2, #8a93a6);
}
.rv-lou-line {
  margin-top: 8px;
  font-size: 12px;
  line-height: 1.6;
  word-break: break-all;
}
.rv-table {
  margin-top: 12px;
}
.rv-empty {
  margin-top: 12px;
  font-size: 13px;
  color: var(--nga-txt2, #8a93a6);
}
</style>
