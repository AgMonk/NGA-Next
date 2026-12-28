<script setup lang="ts">
/**
 * 导入账号（Cookie）弹窗
 *
 * 抽成独立组件，供两处复用：
 * - 右上角账号切换器的「导入新账号…」；
 * - 未登录页面（如收藏版面）里的登录引导（`AccountLoginGuide` 的「导入 Cookie」）。
 *
 * 契约：`stores/accounts.ts` 的 `parseCookieText` / `upsert`（三元组语义见 00-conventions §3.1）。
 * 首个账号由 `upsert` 自动设为默认账号（新开标签页即可直接用），本组件不再重复处理。
 */
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { nukeRequest } from '@/api/http'
import { useAccountsStore, parseCookieText, type NgaAccount } from '@/stores/accounts'

const props = defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{
  'update:modelValue': [boolean]
  /** 导入成功（账号已写入 store 并切为本标签页账号） */
  imported: [NgaAccount]
}>()

const store = useAccountsStore()
const cookieText = ref('')
const importing = ref(false)

const visible = computed({
  get: () => props.modelValue,
  set: (v: boolean) => emit('update:modelValue', v),
})

// 每次打开清空上次粘贴内容，避免误把旧 Cookie 再导一次
watch(visible, (v) => {
  if (v) cookieText.value = ''
})

async function doImport() {
  if (importing.value) return
  let acc: ReturnType<typeof parseCookieText>
  try {
    acc = parseCookieText(cookieText.value)
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '解析失败')
    return
  }
  importing.value = true
  try {
    store.upsert(acc)
    visible.value = false
    ElMessage.success(`账号已导入（UID ${acc.uid}）`)
    emit('imported', store.accounts.find((a) => a.uid === acc.uid) ?? { ...acc, label: acc.uid })
    // 用户名非必要字段：无 uname 时调 userinfo 自查并回填显示名
    if (!acc.uname) {
      nukeRequest<{ 0?: { username?: string } }>('ucp', 'get', { uid: acc.uid, __output: 8 })
        .then((data) => {
          const username = data?.['0']?.username
          if (username) {
            store.updateLabel(acc.uid, username)
            ElMessage.success(`账号名：${username}`)
          }
        })
        .catch(() => {
          // 自查失败保持 uid 显示
        })
    }
  } finally {
    importing.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" title="导入账号（Cookie）" width="480px">
    <el-alert
      type="info"
      :closable="false"
      show-icon
      title="粘贴包含 ngaPassportUid / ngaPassportCid 的 Cookie 字符串"
      style="margin-bottom: 12px"
    />
    <el-input
      v-model="cookieText"
      type="textarea"
      :rows="5"
      placeholder="ngaPassportUid=...; ngaPassportUrlencodedUname=...; ngaPassportCid=..."
    />
    <p class="tip">
      只认三个 <code>ngaPassport*</code> 字段，整串 Cookie（含其他字段）也可以直接粘贴；
      站点只把这个账号存在本机浏览器里，不会上传到别处。
    </p>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="importing" @click="doImport">导入</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.tip {
  margin: 8px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--nga-txt2);
}
.tip code {
  padding: 0 3px;
  border-radius: 2px;
  background: var(--nga-bg2);
}
</style>
