<script setup lang="ts">
/**
 * 发帖页（完整模式）
 *
 * 路由 `/post`，query：
 * - `action`：`new` | `reply` | `quote` | `modify`（默认 `new`）
 * - `fid`：版面（`new` 必填）
 * - `tid`：主题（回复/引用/编辑必填）
 * - `pid`：目标楼层（引用/编辑/评论必填）
 * - `lou`：目标楼层号（仅用于展示「N 楼」，缺省时按 pid 反查失败则不显示）
 * - `subject`：主题标题（列表/详情页跳转时带上，省一次 read.php 请求）
 *
 * 与弹窗模式的差异（用户要求）：**回复/引用时**在正文框上方展示被回复楼层，
 * 数据用 `read.php?pid=<PID>`（**不带 `to=1`**，`fetchReplyByPid`）取回原文，
 * 而不是只拿定位信息。
 */
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { fetchReplyByPid, fetchTopic, type ReplyItem, type TopicDetail } from '@/api/topicRead'
import type { PostAction, QuotedPreview, SendPostResult } from '@/api/post'
import PostForm from '@/components/PostForm.vue'
import { anonymousNameOf } from '@/utils/anonymous'
import { readSelectedQuoteForPost } from '@/utils/selectionQuote'
import { useAccountsStore } from '@/stores/accounts'

const route = useRoute()
const router = useRouter()
const accounts = useAccountsStore()

const ACTIONS: PostAction[] = ['new', 'reply', 'quote', 'modify']

function num(v: unknown): number | undefined {
  if (typeof v !== 'string' || v === '') return undefined
  const n = Number(v)
  return Number.isFinite(n) && n !== 0 ? n : undefined
}
function str(v: unknown): string {
  return typeof v === 'string' ? v : ''
}

const action = computed<PostAction>(() => {
  const raw = str(route.query.action) as PostAction
  return ACTIONS.includes(raw) ? raw : 'new'
})
const fid = computed(() => num(route.query.fid) ?? 0)
const tid = computed(() => num(route.query.tid) ?? 0)
const pid = computed(() => num(route.query.pid) ?? 0)
const lou = computed(() => num(route.query.lou))
const querySubject = computed(() => str(route.query.subject))

const quoted = ref<QuotedPreview | null>(null)
const quoteSelection = ref('')
const quotedLoading = ref(false)
const quotedError = ref('')
const topicSubject = ref(querySubject.value)
const detail = ref<TopicDetail>()
const postError = ref('')

const pageTitle = computed(
  () =>
    ({ new: '发布新主题', reply: '回复主题', quote: '引用回复', modify: '编辑帖子' } as Record<string, string>)[
      action.value
    ],
)

/** 需要展示「被回复楼层」：回复/引用且指定了楼层 */
const showQuoted = computed(() => (action.value === 'reply' || action.value === 'quote') && pid.value > 0)

function authorNameOf(reply: ReplyItem, detailLike?: Pick<TopicDetail, 'users' | 'anonymous'> | null): string {
  if (reply.authorid < 0) return detailLike?.anonymous?.[reply.authorid] ?? '匿名'
  const raw = detailLike?.users?.[reply.authorid]?.username
  return anonymousNameOf(raw) ?? (reply.authorid ? `UID ${reply.authorid}` : '')
}

/** 从主题详情里找楼层（含楼中楼/热评；本页用于「lou 反查」与兜底摘要） */
function findFloor(d: TopicDetail, targetPid: number): ReplyItem | undefined {
  for (const item of d.items) {
    if (item.pid === targetPid) return item
    for (const sub of [...(item.comments ?? []), ...(item.hotReplies ?? [])]) {
      if (sub.pid === targetPid) return sub
    }
  }
  return undefined
}

/** 列表页跳转时带了 lou，直接用它；否则延迟到详情兜底里补 */
const floorLabel = ref(lou.value ? `${lou.value} 楼` : '')

async function loadQuoted() {
  if (!showQuoted.value) {
    quoted.value = null
    quotedLoading.value = false
    quotedError.value = ''
    return
  }
  quotedLoading.value = true
  quotedError.value = ''
  try {
    const res = await fetchReplyByPid(pid.value)
    // 单帖视图的 lou 恒为 0（相对值），楼层号只能用路由带来的 query.lou
    quoted.value = {
      pid: pid.value,
      authorid: res.reply.authorid,
      floorLabel: floorLabel.value || undefined,
      author: authorNameOf(res.reply, { users: res.users, anonymous: res.anonymous }),
      timeText: res.reply.postdate,
      content: res.reply.content,
    }
    if (res.subject) topicSubject.value = res.subject
  } catch (e) {
    quoted.value = null
    quotedError.value = e instanceof Error ? e.message : String(e)
  } finally {
    quotedLoading.value = false
  }
}

/** 无被回复楼层时（回复主题）也要有上下文：补一次主题详情拿标题/版面名 */
async function loadTopicContext() {
  if (!tid.value) return
  if (topicSubject.value && detail.value) return
  try {
    const d = await fetchTopic(tid.value, 1)
    detail.value = d
    if (!topicSubject.value) topicSubject.value = d.subject
    if (!floorLabel.value && pid.value) {
      const hit = findFloor(d, pid.value)
      if (hit && hit.lou > 0) floorLabel.value = `${hit.lou} 楼`
    }
  } catch {
    // 上下文拿不到不阻塞发帖（表单自己会显示 prepare 的错误）
  }
}

async function init() {
  postError.value = ''
  detail.value = undefined
  floorLabel.value = lou.value ? `${lou.value} 楼` : ''
  topicSubject.value = querySubject.value
  quoteSelection.value = ''
  quoted.value = null
  // 快捷回复弹窗「完整模式」携带的正文选区引用（sessionStorage + selectedQuote=1）
  if (action.value === 'quote' && route.query.selectedQuote === '1') {
    const stored = readSelectedQuoteForPost()
    if (stored) {
      quoteSelection.value = stored.text
      if (stored.quoted) {
        quoted.value = stored.quoted
        if (!floorLabel.value && stored.quoted.floorLabel) floorLabel.value = stored.quoted.floorLabel
      }
    }
  }
  await loadQuoted()
  // 被回复楼层的响应已经带了主题标题；回复主题/新主题才需要额外补上下文
  if (!showQuoted.value) void loadTopicContext()
}

watch(() => route.fullPath, () => void init(), { immediate: true })

function onSuccess(result: SendPostResult) {
  ElMessage.success(result.message)
  const targetTid = result.tid || tid.value
  if (action.value === 'new' && targetTid) {
    void router.replace({ name: 'topic-read', params: { tid: String(targetTid) } })
    return
  }
  if (result.pid && targetTid) {
    void router.replace({
      name: 'topic-read',
      params: { tid: String(targetTid) },
      query: { pid: String(result.pid) },
    })
    return
  }
  if (targetTid) {
    void router.replace({ name: 'topic-read', params: { tid: String(targetTid) } })
    return
  }
  void router.back()
}

function goBack() {
  if (tid.value) void router.push({ name: 'topic-read', params: { tid: String(tid.value) } })
  else if (fid.value) void router.push({ name: 'topic-list', params: { fid: String(fid.value) } })
  else void router.back()
}
</script>

<template>
  <div class="post-view">
    <div class="toolbar">
      <el-breadcrumb separator="/">
        <el-breadcrumb-item v-if="fid">
          <router-link class="crumb-link" :to="{ name: 'topic-list', params: { fid: String(fid) } }">
            版面 {{ fid }}
          </router-link>
        </el-breadcrumb-item>
        <el-breadcrumb-item v-if="tid">
          <router-link class="crumb-link" :to="{ name: 'topic-read', params: { tid: String(tid) } }">
            {{ topicSubject || `主题 ${tid}` }}
          </router-link>
        </el-breadcrumb-item>
        <el-breadcrumb-item>{{ pageTitle }}</el-breadcrumb-item>
      </el-breadcrumb>
      <span class="spacer" />
      <el-button size="small" @click="goBack">返回</el-button>
    </div>

    <el-alert
      v-if="!accounts.active"
      type="warning"
      title="请先在右上角导入账号 Cookie 后再发帖"
      show-icon
      :closable="false"
    />
    <el-alert v-if="postError" type="error" :title="postError" show-icon :closable="false" />

    <div v-if="accounts.active" class="post-panel">
      <PostForm
        :action="action"
        :fid="fid"
        :tid="tid"
        :pid="pid"
        :subject="topicSubject"
        :quoted="quoted"
        :quoted-loading="quotedLoading"
        :quoted-error="quotedError"
        :quote-selection="quoteSelection"
        @success="onSuccess"
        @cancel="goBack"
      />
    </div>
  </div>
</template>

<style scoped>
.post-view {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
}
.crumb-link {
  color: #409eff;
  text-decoration: none;
}
.post-panel {
  border: 1px solid #e4e7ed;
  border-radius: 6px;
  padding: 12px 14px;
  background: #fff;
}
</style>
