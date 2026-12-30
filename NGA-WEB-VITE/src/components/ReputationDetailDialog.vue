<script setup lang="ts">
/**
 * 用户全部声望明细弹窗。
 *
 * 数据源是主题详情 `__U[uid].reputation` 原始逗号串（`种类id_值`），
 * 种类名称取本地缓存的 `__U.__REPUTATIONS` 全外层键映射；缺失显示「声望种类 #ID」，
 * `***` 值显示「未公开」。
 */
import { computed } from 'vue'
import {
  parseReputationString,
  reputationKindLabel,
  reputationKindName,
  reputationValueText,
} from '@/utils/reputation'

const props = defineProps<{
  modelValue: boolean
  username: string
  /** `__U[uid].reputation` 原始串 */
  reputation: string
}>()
const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>()

const rows = computed(() =>
  parseReputationString(props.reputation).map((entry) => ({
    kind: entry.kind,
    label: reputationKindLabel(entry.kind, reputationKindName(entry.kind)),
    value: reputationValueText(entry.value),
  })),
)
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="`${username} 的声望`"
    width="440px"
    append-to-body
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div v-if="rows.length" class="rep-list">
      <div v-for="row in rows" :key="row.kind" class="rep-row">
        <span class="rep-label">{{ row.label }}</span>
        <span class="rep-value">{{ row.value }}</span>
      </div>
    </div>
    <div v-else class="rep-empty muted">暂无声望数据</div>
  </el-dialog>
</template>

<style scoped>
.rep-list {
  display: flex;
  flex-direction: column;
  max-height: 52vh;
  overflow: auto;
}
.rep-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 16px;
  padding: 7px 2px;
  border-bottom: 1px solid var(--el-border-color-lighter);
  font-size: 13px;
}
.rep-row:last-child {
  border-bottom: 0;
}
.rep-label {
  color: var(--nga-txt1, #f0edf2);
  word-break: break-all;
}
.rep-value {
  flex-shrink: 0;
  font-variant-numeric: tabular-nums;
  color: var(--nga-txt1, #f0edf2);
}
.rep-empty {
  padding: 12px 0;
  text-align: center;
}
</style>
