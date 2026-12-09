<script setup lang="ts">
import { ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CaretBottom, Delete, User } from '@element-plus/icons-vue'
import { nukeRequest } from '@/api/http'
import { useAccountsStore, parseCookieText } from '@/stores/accounts'
import { useFavorForumsStore } from '@/stores/favorForums'
import { useNoticesStore } from '@/stores/notices'

const router = useRouter()
const store = useAccountsStore()
const favorStore = useFavorForumsStore()
const notices = useNoticesStore()
const importVisible = ref(false)
const cookieText = ref('')

function openImport() {
  cookieText.value = ''
  importVisible.value = true
}

function doImport() {
  try {
    const acc = parseCookieText(cookieText.value)
    store.upsert(acc)
    importVisible.value = false
    ElMessage.success(`账号已导入（UID ${acc.uid}）`)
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
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '解析失败')
  }
}

async function doRemove(uid: string) {
  try {
    await ElMessageBox.confirm('确定删除该账号凭据？', '删除账号', { type: 'warning' })
  } catch {
    return
  }
  store.remove(uid)
  favorStore.drop(uid)
  notices.drop(uid)
}

/** 下拉项命令：切换账号（「导入新账号…」用 __noop 占位，不走此处理） */
function onCommand(command: string | number | object) {
  if (command === '__noop') return
  store.switchTo(String(command))
}

// 账号切换：提醒消息按账号隔离，切换后立即拉取该账号数据并重启轮询
watch(
  () => store.activeUid,
  () => {
    if (store.active) notices.startPolling()
    else notices.stopPolling()
  },
)
</script>

<template>
  <div class="account-switcher">
    <el-dropdown trigger="click" @command="onCommand">
      <span class="trigger" @click="store.active && router.push({ name: 'user-center', params: { uid: store.active.uid } })">
        <el-icon class="avatar"><User /></el-icon>
        <span class="label">{{ store.active ? store.active.label : '未登录' }}</span>
        <el-icon class="caret" @click.stop="void 0"><CaretBottom /></el-icon>
      </span>
      <template #dropdown>
        <el-dropdown-menu>
          <el-dropdown-item
            v-for="a in store.accounts"
            :key="a.uid"
            :command="a.uid"
            :class="{ 'is-active': a.uid === store.activeUid }"
          >
            <span class="acc-item">
              <span class="acc-label">{{ a.label }}（UID {{ a.uid }}）</span>
              <!-- 删除该账号：图标按钮，阻止冒泡避免同时触发下拉的切换命令 -->
              <el-icon
                v-if="a.uid === store.activeUid"
                class="acc-del"
                title="删除该账号凭据"
                @click.stop="doRemove(a.uid)"
              >
                <Delete />
              </el-icon>
            </span>
          </el-dropdown-item>
          <el-dropdown-item divided command="__noop" @click.prevent>
            <span class="hint" @click="openImport">导入新账号…</span>
          </el-dropdown-item>
        </el-dropdown-menu>
      </template>
    </el-dropdown>

    <el-dialog v-model="importVisible" title="导入账号（Cookie）" width="480px">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="粘贴包含 ngaPassportUid / ngaPassportUrlencodedUname / ngaPassportCid 的 Cookie 字符串"
        style="margin-bottom: 12px"
      />
      <el-input
        v-model="cookieText"
        type="textarea"
        :rows="5"
        placeholder="ngaPassportUid=...; ngaPassportUrlencodedUname=...; ngaPassportCid=..."
      />
      <template #footer>
        <el-button @click="importVisible = false">取消</el-button>
        <el-button type="primary" @click="doImport">导入</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.account-switcher {
  display: flex;
  align-items: center;
  gap: 4px;
}
.trigger {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  cursor: pointer;
  color: var(--nga-txt0);
}
.trigger .avatar {
  color: var(--nga-color-primary);
}
.label {
  max-width: 10em;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.is-active {
  color: var(--nga-color-primary);
  font-weight: 600;
}
.hint {
  color: var(--nga-color-link);
}
/* 下拉项：账号名 + 删除图标 */
.acc-item {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
}
.acc-label {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.acc-del {
  color: var(--nga-txt2);
  cursor: pointer;
  flex-shrink: 0;
}
.acc-del:hover {
  color: var(--nga-color-danger);
}
</style>
