<script setup lang="ts">
/**
 * 版面权限信息弹窗（TopicListApi.md §7 view_privilege）
 *
 * 内容为官方接口返回的 HTML（h4.til 分段：版面层级/访问条件/回复权限等），
 * 经 v-html 渲染；来源为 NGA 服务端官方数据。
 *
 * **用户中心链接站内化**：官方 HTML 中的用户链接形如
 * `<a href='/nuke.php?func=ucp&uid=553117'>月弧</a>`（实测 2026-12-09，
 * 权限页只下发 uid 形态）。加载后由 `rewriteUserCenterLinks` 把这类链接的
 * href 改写为本站用户中心路由 `/user/:uid`（并加 `data-nga-uid` 标记）：
 * - 普通左键 → 拦截并 vue-router 站内跳转，不整页刷新、不跳站外
 * - Ctrl/⌘/Shift+点击、中键 → 走浏览器原生行为，落在站内地址上
 */
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { fetchForumPrivilege } from '@/api/topicList'
import { parseForumReputationFromHtml, rememberForumReputation } from '@/utils/forumPrivilege'
import { rememberReputationKindNames } from '@/utils/reputation'
import { rewriteUserCenterLinks } from '@/utils/userLinks'

const props = defineProps<{ fid: string; modelValue: boolean }>()
const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>()

const router = useRouter()
const visible = ref(props.modelValue)
const html = ref('')
const loading = ref(false)
const errorText = ref('')

/**
 * 官方 HTML → 站内化后的 HTML：用户中心链接的 href 换成 `/user/:uid`。
 * 用 router.resolve 生成路径，路由 base 变化时自动跟随。
 */
const renderedHtml = computed(() =>
  rewriteUserCenterLinks(html.value, (uid) =>
    router.resolve({ name: 'user-center', params: { uid } }).href,
  ),
)

async function loadPrivilege() {
  loading.value = true
  errorText.value = ''
  html.value = ''
  try {
    html.value = await fetchForumPrivilege(props.fid)
    try {
      // 顺手记录发布主题声望门槛与种类名：覆盖层压缩存 localStorage，失败不影响权限页展示
      const parsed = parseForumReputationFromHtml(html.value)
      rememberReputationKindNames(parsed.kindNames)
      const fid = Number(props.fid)
      if (Number.isSafeInteger(fid) && fid !== 0) void rememberForumReputation(fid, parsed)
    } catch {
      // 忽略缓存持久化异常
    }
  } catch (e) {
    errorText.value = `加载失败：${e instanceof Error ? e.message : String(e)}`
  } finally {
    loading.value = false
  }
}

watch(
  () => props.modelValue,
  async (v) => {
    visible.value = v
    if (v && !html.value) await loadPrivilege()
  },
)

// 切换版面时清空缓存：同一路由 /forum/:fid 复用组件实例，
// 不清会显示上一个版面的权限信息。
watch(
  () => props.fid,
  () => {
    html.value = ''
    errorText.value = ''
    if (visible.value) void loadPrivilege()
  },
)

/**
 * 点击代理：命中站内化的用户中心链接时改为 vue-router 跳转。
 * 用事件委托而非逐个绑定，因为内容是 v-html 注入的。
 * 带修饰键的点击交还浏览器（新标签页打开站内地址）。
 */
function onContentClick(e: MouseEvent) {
  const target = (e.target as HTMLElement | null)?.closest?.('a') as HTMLAnchorElement | null
  if (!target) return
  const uid = target.getAttribute('data-nga-uid')
  if (!uid) return
  if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button !== 0) return
  e.preventDefault()
  e.stopPropagation()
  emit('update:modelValue', false)
  router.push({ name: 'user-center', params: { uid } })
}
</script>

<template>
  <el-dialog
    v-model="visible"
    title="版面权限信息"
    width="640px"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <div v-loading="loading" class="priv-body">
      <el-alert v-if="errorText" type="warning" :title="errorText" show-icon :closable="false" />
      <!-- 内容来自 NGA 官方接口的 HTML 片段；用户中心链接已改写为站内路由 -->
      <div v-else-if="renderedHtml" class="nga-html" @click="onContentClick" v-html="renderedHtml" />
    </div>
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.priv-body {
  min-height: 80px;
  max-height: 60vh;
  overflow: auto;
}
/* 官方 h4.til 分段样式（适配暗色主题） */
.priv-body :deep(h4.til) {
  margin: 14px 0 6px;
  font-size: 14px;
  color: var(--nga-color-primary);
  border-left: 3px solid var(--nga-color-primary);
  padding-left: 8px;
}
.priv-body :deep(h4:first-child) {
  margin-top: 0;
}
.priv-body :deep(b) {
  color: var(--nga-txt0);
  font-weight: 600;
}
.priv-body :deep(b[style*="gray"]) {
  color: var(--nga-txt2);
  font-weight: 400;
}
</style>
