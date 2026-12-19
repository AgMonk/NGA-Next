<script setup lang="ts">
/**
 * 「打开官方链接」弹窗
 *
 * 顶部导航栏的链接图标打开本弹窗：粘贴 NGA 官方地址（read.php / thread.php /
 * forum.php / nuke.php?func=ucp 等），用 `parseNgaLink` 换算成本站路由后跳转
 * （识别规则与正文站内链接同一套，见 `utils/ngaLink.ts`）。
 * 识别不了时在弹窗内提示，不跳转。
 */
import { nextTick, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { parseNgaLink } from '@/utils/ngaLink'

const visible = defineModel<boolean>({ required: true })
const router = useRouter()

const inputRef = ref<{ focus: () => void }>()
const text = ref('')
const error = ref('')

watch(visible, (v) => {
  if (!v) return
  text.value = ''
  error.value = ''
})

watch(text, () => {
  if (error.value) error.value = ''
})

async function focusInput() {
  await nextTick()
  inputRef.value?.focus()
}

/** 去掉粘贴时可能带入的两端空白与成对引号/尖括号 */
function cleanInput(raw: string): string {
  return raw.trim().replace(/^[<「『“"']+|[>」』”"']+$/g, '').trim()
}

function onConfirm() {
  const raw = text.value.trim()
  if (!raw) {
    error.value = '请先粘贴 NGA 官方链接'
    return
  }
  const target = parseNgaLink(cleanInput(raw))
  if (!target) {
    error.value = '无法识别该链接：请粘贴 NGA 官方主题、版面、合集或用户主页地址，例如 https://bbs.nga.cn/read.php?tid=123456'
    return
  }
  visible.value = false
  void router.push(target)
}
</script>

<template>
  <el-dialog
    v-model="visible"
    class="open-official-link-dialog"
    title="打开官方链接"
    width="560px"
    append-to-body
    @opened="focusInput"
  >
    <div class="hint">
      粘贴 NGA 官方链接（支持主题、回复定位、版面、合集、用户主页），确认后跳转到本站对应页面。
    </div>
    <el-input
      ref="inputRef"
      v-model="text"
      placeholder="https://bbs.nga.cn/read.php?tid=..."
      clearable
      @keyup.enter="onConfirm"
    />
    <div v-if="error" class="error">{{ error }}</div>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" @click="onConfirm">打开</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.hint {
  margin-bottom: 10px;
  font-size: 13px;
  color: var(--nga-txt2);
  line-height: 1.6;
}
.error {
  margin-top: 8px;
  font-size: 12px;
  color: var(--nga-color-danger);
  line-height: 1.5;
  word-break: break-all;
}
</style>