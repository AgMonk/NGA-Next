<script setup lang="ts">
/**
 * 主题/回复搜索弹窗（主题列表页入口）
 *
 * 仅承载 TopicSearchForm，确认后把搜索条件抛给调用方跳转搜索页执行；
 * 顶部导航入口不走本弹窗，直接进入搜索页（见 App.vue）。
 */
import { ref, watch } from 'vue'
import TopicSearchForm from '@/components/TopicSearchForm.vue'
import type { SearchScopeOption, TopicSearchParams } from '@/api/search'

const props = defineProps<{
  modelValue: boolean
  initial?: TopicSearchParams
  options?: SearchScopeOption[]
}>()
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'submit', params: TopicSearchParams): void
}>()

const visible = ref(props.modelValue)
watch(
  () => props.modelValue,
  (v) => { visible.value = v },
)

function onSubmit(params: TopicSearchParams) {
  emit('submit', params)
  visible.value = false
  emit('update:modelValue', false)
}
</script>

<template>
  <el-dialog
    v-model="visible"
    title="搜索主题/回复"
    width="640px"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <TopicSearchForm :initial="initial" :options="options" @submit="onSubmit" />
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
    </template>
  </el-dialog>
</template>
