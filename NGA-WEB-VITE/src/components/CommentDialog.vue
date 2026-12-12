<script setup lang="ts">
/**
 * 评论（贴条）弹窗 —— 对齐官方 `commonui.comment_sub`（`common.js:178740`）
 *
 * 官方流程：`commonui.comment` → `prepare(action=reply&comment=1)` →
 * `comment_sub(...prepare.content, prepare.warning)`：
 * - 标题「评论/帖条」；
 * - 正文上方文案「不超过300字, 一些BBSCODE无效」；
 * - `warning` 逐条**红色加粗**（贴条/匿名等消耗提示）；
 * - 有 warning 时追加银色说明「主题发布者 可以评论主题中的回复 /
 *   如果一个帖子被其他人评论 那么它的发布者也可以评论」；
 * - 5 行文本框 + 「匿名(100铜币)」勾选 + 确定；
 * - 提交时把 prepare 返回的引用脚手架（`content`）**拼在用户输入之前**
 *   （官方 `c ? c+x.value : x.value`），文本框本身是空的。
 *
 * 消耗提示：官方弹窗只渲染 `warning`，而 `cost_info`（匿名/贴条价格）由服务端
 * 页面展示；SPA 里两者都展示，文案使用服务端原串，与官方页面一致。
 */
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { preparePost, sendPost, type PrepareInfo, type SendPostResult } from '@/api/post'
import { useAccountsStore } from '@/stores/accounts'
import PostTextArea from '@/components/PostTextArea.vue'
import {
  officialSmileCompletion,
  thirdPartyEmoteCompletion,
  type CompletionOption,
} from '@/utils/postCompletion'
import { fetchThirdPartyEmoteCategories } from '@/api/thirdPartyEmote'

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    tid: number
    pid: number
    fid?: number
    /** 目标楼层标识（如「3 楼」），仅用于上下文 */
    floorLabel?: string
    /** 目标楼层作者，仅用于上下文 */
    author?: string
  }>(),
  { fid: 0, floorLabel: '', author: '' },
)
const emit = defineEmits<{
  'update:modelValue': [boolean]
  success: [SendPostResult]
}>()

const accounts = useAccountsStore()
const visible = computed({
  get: () => props.modelValue,
  set: (v: boolean) => emit('update:modelValue', v),
})

const preparing = ref(false)
const prefill = ref('')
const prepare = ref<PrepareInfo>()
const prepareError = ref('')
const text = ref('')
const anony = ref(false)
const submitting = ref(false)
const submitError = ref('')

/**
 * 自动补全规则：官方表情（@）+ 第三方表情（#，异步加载成功后并入，失败静默）；
 * BBCode（[）内置在 PostTextArea。
 */
const thirdPartyOptions = ref<CompletionOption[]>([])
void fetchThirdPartyEmoteCategories()
  .then((cats) => (thirdPartyOptions.value = [thirdPartyEmoteCompletion(cats)]))
  .catch((e) => console.warn('[CommentDialog] 第三方表情加载失败', e))
const autoCompletionOptions = computed(() => [officialSmileCompletion(), ...thirdPartyOptions.value])

const warnings = computed(() => prepare.value?.warnings ?? [])
const costInfo = computed(() => prepare.value?.costInfo ?? '')
const totalLength = computed(() => (prefill.value + text.value).trim().length)
const contextText = computed(() => {
  const floor = props.floorLabel ? ` ${props.floorLabel}` : ''
  const author = props.author ? ` @${props.author}` : ''
  return floor || author ? `评论${floor}${author}` : ''
})

watch(
  () => props.modelValue,
  (open) => {
    if (open) void load()
  },
  { immediate: true },
)

async function load() {
  text.value = ''
  submitError.value = ''
  prepareError.value = ''
  prepare.value = undefined
  if (!accounts.active) {
    prepareError.value = '请先在右上角导入账号 Cookie'
    return
  }
  preparing.value = true
  try {
    const info = await preparePost({ action: 'reply', comment: true, tid: props.tid, pid: props.pid, fid: props.fid || undefined })
    prepare.value = info
    prefill.value = info.content || ''
  } catch (e) {
    prepareError.value = e instanceof Error ? e.message : String(e)
  } finally {
    preparing.value = false
  }
}

/** Ctrl+Enter 提交（编辑框内触发）：与「确定」按钮同一可用性条件（submit 内只防重复提交） */
function onSubmitShortcut() {
  if (preparing.value || prepareError.value || submitting.value) return
  void submit()
}

async function submit() {
  if (submitting.value) return
  submitError.value = ''
  if (!text.value.trim()) return
  if (totalLength.value < 3) {
    submitError.value = '内容过短'
    return
  }
  if (totalLength.value > 420) {
    submitError.value = '内容过长'
    return
  }
  submitting.value = true
  try {
    const info = prepare.value
    const result = await sendPost({
      action: 'reply',
      fid: info?.fid || props.fid,
      tid: info?.tid || props.tid,
      pid: props.pid,
      content: prefill.value + text.value,
      comment: true,
      anony: anony.value,
    })
    emit('update:modelValue', false)
    emit('success', result)
  } catch (e) {
    submitError.value = e instanceof Error ? e.message : String(e)
    ElMessage.error(submitError.value)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" title="评论/帖条" width="520px" append-to-body destroy-on-close>
    <div v-loading="preparing" class="comment-dialog">
      <div v-if="contextText" class="cd-context muted">{{ contextText }}</div>
      <div class="cd-hint">不超过300字, 一些BBSCODE无效</div>
      <div v-if="warnings.length" class="cd-warnings">
        <div v-for="(w, i) in warnings" :key="i">{{ w.text }}</div>
      </div>
      <div v-if="warnings.length" class="cd-silver">
        主题发布者 可以评论主题中的回复<br />
        如果一个帖子被其他人评论 那么它的发布者也可以评论
      </div>
      <div v-if="costInfo" class="cd-cost">消耗提示：{{ costInfo }}</div>
      <el-alert v-if="prepareError" type="error" :title="prepareError" show-icon :closable="false" />
      <PostTextArea
        v-model="text"
        :rows="5"
        placeholder="说点什么…"
        :disabled="Boolean(prepareError)"
        :auto-completion="autoCompletionOptions"
        @ctrl-enter="onSubmitShortcut"
      />
      <div class="cd-count muted">{{ text.length }} / 300</div>
      <el-checkbox v-model="anony">匿名(100铜币)</el-checkbox>
      <el-alert v-if="submitError" type="error" :title="submitError" show-icon :closable="false" />
    </div>
    <template #footer>
      <el-button size="small" @click="visible = false">取消</el-button>
      <el-button
        size="small"
        type="primary"
        :loading="submitting"
        :disabled="preparing || Boolean(prepareError)"
        title="编辑框内 Ctrl+Enter 提交"
        @click="submit"
      >
        确定 (Ctrl+Enter)
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.comment-dialog {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 13px;
}
.cd-context {
  font-size: 12px;
}
.cd-hint {
  color: #303133;
}
.cd-warnings {
  color: #f56c6c;
  font-weight: 700;
  line-height: 1.6;
}
.cd-silver {
  color: #909399;
  font-size: 12px;
  line-height: 1.5;
}
.cd-cost {
  color: #909399;
  font-size: 12px;
}
.cd-count {
  text-align: right;
  font-size: 12px;
}
</style>
