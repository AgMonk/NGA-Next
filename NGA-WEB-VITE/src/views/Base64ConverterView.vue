<script setup lang="ts">
/**
 * Base64 转换器（独立路由 `/base64`）
 *
 * 布局：左右分布的多行输入框——左侧为输入（原文 / 密文），右侧为结果。
 * 操作均以左侧文本为输入、结果写入右侧并同步复制到剪贴板：
 * - 编码并复制：UTF-8 文本 → Base64；
 * - 编码并复制为BBCode：Base64 套 `[quote][collapse=Base64]密文[/collapse][/quote]`；
 * - 解码：标准 Base64 → UTF-8 文本。
 */
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { base64Bbcode, decodeBase64Loose, encodeBase64 } from '@/utils/base64'

const source = ref('')
const result = ref('')

async function copyToClipboard(text: string, okMessage: string) {
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success(okMessage)
  } catch {
    ElMessage.error('复制失败，请手动复制结果框内容')
  }
}

function encodeAndCopy() {
  if (!source.value) {
    ElMessage.warning('请输入原文')
    return
  }
  const cipher = encodeBase64(source.value)
  result.value = cipher
  void copyToClipboard(cipher, '已编码并复制')
}

function encodeAndCopyBbcode() {
  if (!source.value) {
    ElMessage.warning('请输入原文')
    return
  }
  const cipher = encodeBase64(source.value)
  const bbcode = base64Bbcode(cipher)
  result.value = bbcode
  void copyToClipboard(bbcode, '已编码并复制为BBCode')
}

function decodeInput() {
  const input = source.value.trim()
  if (!input) {
    ElMessage.warning('请输入密文')
    return
  }
  const decoded = decodeBase64Loose(input)
  if (decoded === null) {
    ElMessage.error('不是合法的 Base64 文本')
    return
  }
  result.value = decoded
  ElMessage.success('已解码')
}

function clearAll() {
  source.value = ''
  result.value = ''
}
</script>

<template>
  <div class="base64-view">
    <div class="base64-toolbar">
      <div class="base64-title">Base64 转换器</div>
      <div class="base64-actions">
        <el-button type="primary" @click="encodeAndCopy">编码并复制</el-button>
        <el-button type="primary" plain @click="encodeAndCopyBbcode">编码并复制为BBCode</el-button>
        <el-button @click="decodeInput">解码</el-button>
        <el-button link @click="clearAll">清空</el-button>
      </div>
    </div>

    <div class="base64-panes">
      <div class="base64-pane">
        <div class="pane-label">原文 / 密文（输入）</div>
        <el-input
          v-model="source"
          class="base64-input"
          type="textarea"
          :rows="18"
          resize="none"
          placeholder="输入要编码的原文，或要解码的 Base64 密文"
        />
      </div>
      <div class="base64-pane">
        <div class="pane-label">结果（输出）</div>
        <el-input
          v-model="result"
          class="base64-input"
          type="textarea"
          :rows="18"
          resize="none"
          readonly
          placeholder="编码结果 / BBCode / 解码结果会显示在这里"
        />
      </div>
    </div>
  </div>
</template>

<style scoped>
.base64-view {
  display: flex;
  flex-direction: column;
  gap: 12px;
  height: 100%;
  min-height: 0;
}
.base64-toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}
.base64-title {
  font-size: 16px;
  font-weight: 600;
  margin-right: auto;
}
.base64-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.base64-panes {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  gap: 14px;
  flex: 1;
  min-height: 0;
}
.base64-pane {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}
.pane-label {
  font-size: 13px;
  color: var(--el-text-color-secondary, #909399);
}
.base64-input {
  flex: 1;
  min-height: 320px;
}
.base64-input :deep(.el-textarea__inner) {
  height: 100%;
  min-height: 320px !important;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  line-height: 1.5;
}
@media (max-width: 768px) {
  .base64-panes {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>