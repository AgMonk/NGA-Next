<script setup lang="ts">
/**
 * 账号切换器（右上角）
 *
 * **账号作用域**：账号按**标签页**隔离——本组件切换的账号只影响当前标签页
 * （见 `stores/accounts.ts`），其他标签页保持各自的账号。
 * 「默认账号」是跨标签页共享的，新开标签页时生效。
 *
 * 下拉项内两个图标按钮：
 * - ⭐ 设为/取消默认账号（跨标签页共享，影响新开标签页）；
 * - 🗑 删除该账号凭据（凭据列表跨标签页共享，故对所有标签页生效）。
 */
import { ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CaretBottom, Delete, Star, StarFilled, User } from '@element-plus/icons-vue'
import { useAccountsStore } from '@/stores/accounts'
import { useFavorForumsStore } from '@/stores/favorForums'
import { useNoticesStore } from '@/stores/notices'
import AccountImportDialog from '@/components/AccountImportDialog.vue'

const router = useRouter()
const store = useAccountsStore()
const favorStore = useFavorForumsStore()
const notices = useNoticesStore()
const importVisible = ref(false)
/** el-dropdown 实例：用于点击触发器时主动收起面板 */
const dropdownRef = ref<{ handleClose?: () => void }>()

/**
 * 点击触发器：进入**我的**用户中心，并收起下拉面板。
 *
 * 这是显式的主动动作（hover 展开下拉不再依赖点击），故保留跳转；
 * 面板需手动收起，否则 hover 状态下会停留在新页面上。
 */
function onTriggerClick() {
  dropdownRef.value?.handleClose?.()
  if (!store.active) return
  void router.push({ name: 'user-center', params: { uid: store.active.uid } })
}

function openImport() {
  importVisible.value = true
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
  // 切换的是**本标签页**的账号（sessionStorage），不影响其他标签页
  store.switchTo(String(command), 'user')
}

/**
 * 设为/取消默认账号。
 *
 * 默认账号跨标签页共享：新开标签页时作为初始账号；已在本标签页手动切换过
 * 账号的标签页不受影响（它们跟随的是自己的显式选择）。
 */
function onToggleDefault(uid: string) {
  if (store.isDefault(uid)) {
    store.clearDefault()
    ElMessage.info('已取消默认账号')
  } else {
    store.setDefault(uid)
    ElMessage.success('已设为默认账号（新开标签页将使用该账号）')
  }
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
    <!--
      **hover 展开**：原为 `trigger="click"`，而触发器上挂着「跳用户中心」的
      @click —— 于是「展开下拉」与「跳用户中心」被迫绑定：想看账号列表就得先
      跳走。改为 hover 展开后，展开下拉不再需要点击，故点击不再「必定跳转」。

      - 展开下拉：鼠标悬停即展开（`enterable` 默认 true，鼠标移入面板不会关闭）；
      - 点击触发器：仍是显式的「进入我的用户中心」动作（非展开下拉的副作用），
        并主动收起面板，避免面板停留在新页面上；
      - 下拉内容 `teleported`（挂到 body），故点击菜单项不冒泡到触发器，
        不会误跳转；⭐/🗑 图标另有 `@click.stop` 阻断冒泡与切换命令。
    -->
    <el-dropdown ref="dropdownRef" trigger="hover" :hide-timeout="300" @command="onCommand">
      <span
        class="trigger"
        @click="onTriggerClick"
      >
        <el-icon class="avatar"><User /></el-icon>
        <span class="label">{{ store.active ? store.active.label : '未登录' }}</span>
        <el-icon class="caret"><CaretBottom /></el-icon>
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
              <!-- 设为默认账号：⭐ 实心表示当前默认账号 -->
              <el-icon
                class="acc-star"
                :class="{ 'is-default': a.uid === store.defaultUid }"
                :title="a.uid === store.defaultUid ? '取消默认账号' : '设为默认账号（新开标签页使用）'"
                @click.stop="onToggleDefault(a.uid)"
              >
                <StarFilled v-if="a.uid === store.defaultUid" />
                <Star v-else />
              </el-icon>
              <!-- 删除该账号：图标按钮，阻止冒泡避免同时触发下拉的切换命令 -->
              <el-icon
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
          <el-dropdown-item v-if="store.hasTabChoice" divided command="__noop" @click.prevent>
            <span class="hint" @click="store.followDefault()">恢复跟随默认账号</span>
          </el-dropdown-item>
          <!-- 作用域提示：说明切换只作用于本标签页（原靠触发器的 title 提示，
               改为 hover 展开后 title 会与面板同时出现，故移入面板内） -->
          <el-dropdown-item divided command="__noop" disabled>
            <span class="scope-hint">切换仅作用于当前标签页</span>
          </el-dropdown-item>
        </el-dropdown-menu>
      </template>
    </el-dropdown>

    <!-- 导入弹窗抽到 AccountImportDialog：未登录页面（收藏版面等）的引导也复用同一个 -->
    <AccountImportDialog v-model="importVisible" />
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
/* 作用域提示（面板底部）：灰色只读说明 */
.scope-hint {
  color: var(--nga-txt2);
  font-size: 12px;
}
/* 下拉项：账号名 + 星标（默认账号）+ 删除图标 */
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
.acc-star {
  color: var(--nga-txt2);
  cursor: pointer;
  flex-shrink: 0;
}
.acc-star:hover,
.acc-star.is-default {
  color: var(--nga-color-warning, #efb973);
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
