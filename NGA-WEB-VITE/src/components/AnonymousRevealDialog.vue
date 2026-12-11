<script setup lang="ts">
/**
 * 匿名识破弹窗（只读）
 *
 * 从匿名楼层的「👤 → 识破匿名」进入。选择一个实名用户（当前页用户上下文候选，
 * 也可直接输入 UID），对同一主题分别抓「只看作者」与「只看匿名」视图，按
 * `__ROWS` 一致 + 楼层号无交集 + 并集覆盖 ≥90% 判定是否为同一人。
 *
 * 判定实现与契约见 `src/api/anonymousReveal.ts` / `TopicReadApi.md` §17。
 */
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { TopicUser } from '@/api/topicRead'
import { revealAnonymous, type RevealResult } from '@/api/anonymousReveal'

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
const result = ref<RevealResult>()
const errorText = ref('')

const candidates = computed(() =>
  props.users
    .filter((u) => u.uid > 0)
    .map((u) => ({ value: u.uid, label: `${u.username} (${u.uid})` }))
    .sort((a, b) => a.label.localeCompare(b.label)),
)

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
    if (!open) return
    selectedUid.value = props.defaultUid && props.defaultUid > 0 ? props.defaultUid : undefined
    result.value = undefined
    errorText.value = ''
  },
)

function close() {
  emit('update:modelValue', false)
}

/** 楼层号列表过长时截断展示，避免一个高匿名帖把弹窗撑到几屏 */
function joinLous(lous: number[]): string {
  const head = lous.slice(0, 120).join(', ')
  return lous.length > 120 ? `${head} …（共 ${lous.length} 个）` : head || '（无可见楼层）'
}

async function run() {
  if (busy.value) return
  const uid = Number(selectedUid.value)
  if (!Number.isFinite(uid) || uid <= 0) {
    ElMessage.warning('请选择或输入有效的实名用户 UID')
    return
  }
  busy.value = true
  result.value = undefined
  errorText.value = ''
  try {
    result.value = await revealAnonymous({ tid: props.tid, uid, anonymPid: props.anonymPid })
  } catch (e) {
    errorText.value = e instanceof Error ? e.message : String(e)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    append-to-body
    title="匿名识破"
    width="760px"
    top="6vh"
    @update:model-value="emit('update:modelValue', $event)"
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
        placeholder="选择当前页用户，或直接输入 UID"
        class="rv-select"
      >
        <el-option v-for="u in candidates" :key="u.value" :label="u.label" :value="u.value" />
      </el-select>
      <el-button type="primary" :loading="busy" :disabled="!selectedUid" @click="run">开始识破</el-button>
    </div>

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
        <el-descriptions-item label="__ROWS（实名）">{{ result.author.rows }}</el-descriptions-item>
        <el-descriptions-item label="__ROWS（匿名）">{{ result.anonymous.rows }}</el-descriptions-item>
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

    <template #footer>
      <el-button @click="close">关闭</el-button>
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
  width: 340px;
  max-width: 100%;
}
.rv-result {
  margin-top: 12px;
}
.rv-metrics {
  margin-top: 12px;
}
.rv-lou-line {
  margin-top: 8px;
  font-size: 12px;
  line-height: 1.6;
  word-break: break-all;
}
</style>
