<script setup lang="ts">
/**
 * 新建私信（9.6）
 *
 * 契约：`newConversation`（`api/message.ts`，MessageApi.md §3）：
 * `POST nuke.php?__lib=message&__act=message&act=new&raw=3`，body `subject/content/to`。
 *
 * **配额**：普通账号每天只能发起 1 个新对话，服务端会回
 * 「你每天只能发起1个新对话」——原样提示，不做前端拦截（版主等账号可能不受限）。
 * `to` 接受逗号分隔的 UID 或用户名。
 */
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { newConversation } from '@/api/message'

const props = defineProps<{
  modelValue: boolean
  /** 预填收件人（uid 或用户名，逗号分隔） */
  to?: string
  /** 收件人显示名（仅提示用） */
  toName?: string
}>()
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'sent', message: string): void
}>()

const subject = ref('')
const content = ref('')
const to = ref('')
const sending = ref(false)

watch(
  () => props.modelValue,
  (open) => {
    if (!open) return
    subject.value = ''
    content.value = ''
    to.value = props.to ?? ''
  },
)

async function submit() {
  if (!to.value.trim()) {
    ElMessage.warning('请填写收件人（UID 或用户名）')
    return
  }
  if (!subject.value.trim()) {
    ElMessage.warning('请填写标题')
    return
  }
  if (!content.value.trim()) {
    ElMessage.warning('请填写内容')
    return
  }
  sending.value = true
  try {
    const msg = await newConversation({
      subject: subject.value.trim(),
      content: content.value.trim(),
      to: to.value.trim(),
    })
    ElMessage.success(msg || '已发送')
    emit('sent', msg)
    emit('update:modelValue', false)
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    sending.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    title="发起私信"
    width="560px"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-form label-width="64px" @submit.prevent>
      <el-form-item label="收件人">
        <el-input v-model="to" placeholder="UID 或用户名，多人用英文逗号分隔" />
        <div v-if="toName" class="hint">将发送给：{{ toName }}</div>
      </el-form-item>
      <el-form-item label="标题">
        <el-input v-model="subject" maxlength="65" show-word-limit />
      </el-form-item>
      <el-form-item label="内容">
        <el-input v-model="content" type="textarea" :rows="6" maxlength="20000" show-word-limit />
      </el-form-item>
    </el-form>
    <p class="hint">普通账号每天只能发起 1 个新对话；多人群聊可用英文逗号分隔多个收件人。</p>
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="sending" @click="submit">发送</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.hint {
  font-size: 12px;
  color: var(--nga-txt2);
  line-height: 1.6;
}
</style>
