<script setup lang="ts">
/**
 * 举报楼层 / 主题（5.13）
 *
 * 契约：`fetchReportReasons` / `reportPost`（`api/topicRead.ts`，TopicReadApi.md §8/§14）。
 *
 * 理由来源两层：
 * 1. 服务端按版面下发的预置理由（`get_report_predef`，`fid`/`stid`）；
 * 2. 服务端取不到时回退**安卓端 `ReplyPopupMenuListener` 的本地词表**
 *    （挖坟 / 海豹 / 造谣 / 引战 / 人身攻击 / 广告）。
 *
 * 提交的是 `info` 自由文本：点选的理由 + 用户补充说明，用「；」连接。
 * 成功响应 `data[0]="操作成功"`；hidden 帖也可举报（服务端不要求可见）。
 */
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { fetchReportReasons, reportPost } from '@/api/topicRead'

const props = defineProps<{
  modelValue: boolean
  tid: number
  /** 回复 pid；主楼传 0 */
  pid: number
  fid?: number
  /** 楼层号（展示用） */
  lou?: number
}>()
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'reported'): void
}>()

const reasons = ref<string[]>([])
const loading = ref(false)
const submitting = ref(false)
const picked = ref<string[]>([])
const extra = ref('')

const info = computed(() => {
  const parts = [...picked.value]
  if (extra.value.trim()) parts.push(extra.value.trim())
  return parts.join('；')
})

async function load() {
  loading.value = true
  picked.value = []
  extra.value = ''
  try {
    reasons.value = await fetchReportReasons({ fid: props.fid })
  } finally {
    loading.value = false
  }
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) void load()
  },
)

function toggle(reason: string) {
  const i = picked.value.indexOf(reason)
  if (i >= 0) picked.value.splice(i, 1)
  else picked.value.push(reason)
}

async function submit() {
  submitting.value = true
  try {
    const msg = await reportPost({ tid: props.tid, pid: props.pid, info: info.value })
    ElMessage.success(msg || '举报已提交')
    emit('reported')
    emit('update:modelValue', false)
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="`举报${lou !== undefined ? `（${lou} 楼）` : ''}`"
    width="520px"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div v-loading="loading">
      <p class="tip">选择理由（可多选），也可以直接写补充说明：</p>
      <div class="chips">
        <el-check-tag
          v-for="r in reasons"
          :key="r"
          :checked="picked.includes(r)"
          @change="toggle(r)"
        >
          {{ r }}
        </el-check-tag>
      </div>
      <el-input
        v-model="extra"
        type="textarea"
        :rows="3"
        maxlength="200"
        show-word-limit
        placeholder="补充说明（可选）"
      />
      <p class="preview">将提交：{{ info || '（空，服务端按默认处理）' }}</p>
    </div>
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="danger" :loading="submitting" :disabled="loading" @click="submit">
        提交举报
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.tip {
  margin: 0 0 8px;
  font-size: 12px;
  color: var(--nga-txt2);
}
.chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
}
.preview {
  margin: 8px 0 0;
  font-size: 12px;
  color: var(--nga-txt2);
  word-break: break-all;
}
</style>
