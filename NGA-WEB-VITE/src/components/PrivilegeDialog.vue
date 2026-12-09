<script setup lang="ts">
/**
 * 版面权限信息弹窗（TopicListApi.md §7 view_privilege）
 *
 * 内容为官方接口返回的 HTML（h4.til 分段：版面层级/访问条件/回复权限等），
 * 经 v-html 渲染；来源为 NGA 服务端官方数据。
 *
 * **链接路由化**：官方 HTML 中的用户链接形如
 * `<a href='/nuke.php?func=ucp&uid=553117'>月弧</a>`（实测 2026-12-09）。
 * 组件拦截这类链接的点击，改为 vue-router 跳转到本站用户中心页
 * （`/user/:uid`），其余链接交由浏览器默认处理。
 */
import { ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { fetchForumPrivilege } from '@/api/topicList'

const props = defineProps<{ fid: string; modelValue: boolean }>()
const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>()

const router = useRouter()
const visible = ref(props.modelValue)
const html = ref('')
const loading = ref(false)
const errorText = ref('')

watch(
  () => props.modelValue,
  async (v) => {
    visible.value = v
    if (v && !html.value) {
      loading.value = true
      errorText.value = ''
      try {
        html.value = await fetchForumPrivilege(props.fid)
      } catch (e) {
        errorText.value = `加载失败：${e instanceof Error ? e.message : String(e)}`
      } finally {
        loading.value = false
      }
    }
  },
)

/** 从 href 中解析用户中心 uid（`/nuke.php?func=ucp&uid=123`，含相对/绝对形态） */
function ucpUidOf(href: string | null | undefined): string | null {
  if (!href) return null
  const m = href.match(/[?&]func=ucp\b[^#]*?[?&]uid=(\d+)/i) ?? href.match(/[?&]uid=(\d+)[^#]*[?&]func=ucp\b/i)
  return m ? m[1] : null
}

/**
 * 点击代理：命中用户中心链接时改为站内路由。
 * 用事件委托而非逐个绑定，因为内容是 v-html 注入的。
 */
function onContentClick(e: MouseEvent) {
  const target = (e.target as HTMLElement | null)?.closest?.('a') as HTMLAnchorElement | null
  if (!target) return
  const uid = ucpUidOf(target.getAttribute('href'))
  if (!uid) return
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
      <!-- 内容来自 NGA 官方接口的 HTML 片段 -->
      <div v-else-if="html" class="nga-html" @click="onContentClick" v-html="html" />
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
