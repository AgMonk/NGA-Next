<script setup lang="ts">
/**
 * 快捷回复弹窗（回复 / 引用）
 *
 * 与「完整模式」（`PostView` 路由页）共用 `PostForm`：弹窗只保留正文与开关，
 * 不在弹窗里拉被回复楼层（数据由调用页从已加载的楼层列表里带进来），
 * 需要看完整上下文时点「完整模式」跳到 `/post`。
 */
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import type { QuotedPreview, SendPostResult } from '@/api/post'
import PostForm from '@/components/PostForm.vue'
import { clearSelectedQuoteForPost, storeSelectedQuoteForPost } from '@/utils/selectionQuote'

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    action: 'reply' | 'quote'
    tid: number
    fid?: number
    pid?: number
    subject?: string
    quoted?: QuotedPreview | null
    /** 正文选区引用：替换官方引用正文的选中文本（已转义）；普通引用为空串 */
    quoteSelection?: string
  }>(),
  { fid: 0, pid: 0, subject: '', quoted: null, quoteSelection: '' },
)
const emit = defineEmits<{
  'update:modelValue': [boolean]
  success: [SendPostResult]
}>()

const router = useRouter()

const visible = computed({
  get: () => props.modelValue,
  set: (v: boolean) => emit('update:modelValue', v),
})
const title = computed(() =>
  props.action === 'quote'
    ? `引用${props.quoted?.floorLabel ? ` ${props.quoted.floorLabel}` : ''}`
    : '回复主题',
)

function onSuccess(result: SendPostResult) {
  emit('update:modelValue', false)
  emit('success', result)
}

function openFull() {
  const hasSelection = props.action === 'quote' && props.quoteSelection !== ''
  if (hasSelection) storeSelectedQuoteForPost(props.quoteSelection, props.quoted ?? null)
  else clearSelectedQuoteForPost()
  emit('update:modelValue', false)
  void router.push({
    name: 'post',
    query: {
      action: props.action,
      tid: String(props.tid),
      ...(props.fid ? { fid: String(props.fid) } : {}),
      ...(props.pid ? { pid: String(props.pid) } : {}),
      ...(hasSelection ? { selectedQuote: '1' } : {}),
    },
  })
}
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="title"
    width="780px"
    top="6vh"
    append-to-body
    destroy-on-close
    class="quick-reply-dialog"
  >
    <PostForm
      v-if="visible"
      compact
      :action="action"
      :fid="fid"
      :tid="tid"
      :pid="pid"
      :subject="subject"
      :quoted="quoted"
      :quote-selection="quoteSelection"
      @success="onSuccess"
      @cancel="visible = false"
    />
    <template #footer>
      <el-button link type="primary" size="small" @click="openFull">完整模式</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.quick-reply-dialog :deep(.el-dialog__footer) {
  padding-top: 0;
  text-align: left;
}
</style>
