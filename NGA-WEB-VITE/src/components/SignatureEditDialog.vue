<script setup lang="ts">
/**
 * 编辑签名（用户中心，仅本人）
 *
 * 契约：`fetchSignature` / `setSignature`（`api/user.ts`，官方 `common.js:293-302`）。
 * - 打开时先取当前签名；保存时把 BBCode 原文提交；
 * - 清空并保存 = 删除签名（服务端接受空串，`[实测]` 2026-12-10）；
 * - 签名是 BBCode，这里给一个预览（`BbsCodeRender`）。
 */
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { fetchSignature, setSignature } from '@/api/user'
import BbsCodeRender from '@/components/BbsCodeRender.vue'

const props = defineProps<{ modelValue: boolean; uid: string | number }>()
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'saved', sign: string): void
}>()

const loading = ref(false)
const saving = ref(false)
const sign = ref('')
const errorText = ref('')
const showPreview = ref(false)

async function load() {
  loading.value = true
  errorText.value = ''
  try {
    sign.value = await fetchSignature(props.uid)
  } catch (e) {
    errorText.value = e instanceof Error ? e.message : String(e)
  } finally {
    loading.value = false
  }
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      showPreview.value = false
      void load()
    }
  },
)

async function save() {
  saving.value = true
  try {
    const msg = await setSignature(props.uid, sign.value.trim())
    ElMessage.success(msg || '签名已保存')
    emit('saved', sign.value.trim())
    emit('update:modelValue', false)
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    saving.value = false
  }
}

function clearSign() {
  sign.value = ''
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    title="编辑签名"
    width="640px"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-alert v-if="errorText" type="warning" :title="errorText" show-icon :closable="false" />
    <div v-loading="loading">
      <el-input
        v-model="sign"
        type="textarea"
        :rows="6"
        maxlength="2000"
        show-word-limit
        placeholder="支持 BBCode，例如 [b]加粗[/b]、[img]图片地址[/img]；留空并保存即删除签名"
      />
      <div class="row">
        <el-checkbox v-model="showPreview">预览</el-checkbox>
        <span class="muted">签名会显示在你发布的每个楼层下方</span>
      </div>
      <div v-if="showPreview" class="preview">
        <BbsCodeRender v-if="sign.trim()" :bbcode="sign" />
        <span v-else class="muted">（空签名）</span>
      </div>
    </div>
    <template #footer>
      <el-button @click="clearSign">清空</el-button>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="saving" :disabled="loading" @click="save">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 10px;
}
.muted {
  font-size: 12px;
  color: var(--nga-txt2);
}
.preview {
  margin-top: 10px;
  padding: 10px;
  background: var(--nga-bg1);
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  max-height: 220px;
  overflow: auto;
}
</style>
