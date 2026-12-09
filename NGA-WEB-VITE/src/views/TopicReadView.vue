<script setup lang="ts">
/**
 * 主题详情页（只读 + 写操作占位）
 *
 * 数据：`read.php?tid=&page=&authorid=&__output=8`（截断降级 HTML 解析，见 api/topicRead.ts）。
 * 路由：`/topic/:tid`；query `page`（数字或 `e`=末页）、`authorid`（只看作者）；
 * query `pid` 触发官方 `to=1` 定位（换算页码后站内跳转，nga-web.conf 302→JSON 已就绪）。
 * 锚点：`#P<pid>` 定位楼层、`#F<lou>` 定位楼层号。
 */
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchReplyLocation, fetchTopic, type TopicDetail } from '@/api/topicRead'
import TopicReplyItem from '@/components/TopicReplyItem.vue'
import { notImplemented } from '@/utils/placeholder'
import { fmtUnixTime } from '@/utils/format'
import { useAccountsStore } from '@/stores/accounts'

const route = useRoute()
const router = useRouter()
const accounts = useAccountsStore()

const loading = ref(false)
const errorText = ref('')
const detail = ref<TopicDetail>()

const PAGE_SIZE_FALLBACK = 20
const rowsPage = computed(() => detail.value?.rowsPage ?? PAGE_SIZE_FALLBACK)

/** query.page：数字或 'e'（末页） */
function pageParam(r = route): number | string | undefined {
  const raw = r.query.page
  if (typeof raw !== 'string' || raw === '') return undefined
  if (raw === 'e') return 'e'
  const n = Number(raw)
  return Number.isFinite(n) && n > 0 ? n : undefined
}

async function scrollToAnchor(hash: string) {
  if (!hash) return
  await nextTick()
  const el = document.getElementById(hash.slice(1))
  if (el) el.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

async function load() {
  const tid = Number(route.params.tid)
  if (!Number.isFinite(tid) || tid <= 0) {
    errorText.value = '无效的主题 ID'
    return
  }
  loading.value = true
  errorText.value = ''
  try {
    detail.value = await fetchTopic(tid, pageParam(), authoridParam())
    // 展示页码以服务端归一结果为准（page=e 会换算为实际末页）
    const p = detail.value.page
    if (pageParam() !== p) {
      void router.replace({ query: { ...route.query, page: String(p) } })
    }
    document.title = `${detail.value.subject || '主题详情'} · NGA-Next Web`
    await scrollToAnchor(route.hash)
  } catch (e) {
    errorText.value = e instanceof Error ? e.message : String(e)
    detail.value = undefined
  } finally {
    loading.value = false
  }
}

function authoridParam(): number | undefined {
  const raw = route.query.authorid
  if (typeof raw !== 'string' || raw === '') return undefined
  const n = Number(raw)
  return Number.isFinite(n) && n > 0 ? n : undefined
}

/** query.pid 存在时先走官方 to=1 定位，换算页码后落到锚点（用户批准的新增要求） */
async function syncLoad() {
  const pidRaw = route.query.pid
  const hasHashAnchor = route.hash.includes('P') || route.hash.includes('F')
  if (typeof pidRaw === 'string' && pidRaw && !hasHashAnchor) {
    const pid = Number(pidRaw)
    if (Number.isFinite(pid) && pid > 0) {
      loading.value = true
      errorText.value = ''
      try {
        const loc = await fetchReplyLocation(pid)
        await router.replace({
          params: { tid: String(loc.tid || route.params.tid) },
          query: { ...route.query, page: String(loc.page), pid: undefined },
          hash: loc.pid ? `#P${loc.pid}` : `#P${pid}`,
        })
        return // replace 触发 watch 再走正常加载
      } catch (e) {
        errorText.value = e instanceof Error ? e.message : String(e)
        loading.value = false
        return
      }
    }
  }
  await load()
}

function changePage(p: number | 'e') {
  void router.push({ query: { ...route.query, page: String(p) } })
}

function filterAuthor(uid: number | string) {
  void router.push({ query: { ...route.query, authorid: String(uid), page: 'e' } })
}

function clearAuthorFilter() {
  const q = { ...route.query }
  delete q.authorid
  void router.push({ query: q })
}

/** 楼层跳转：楼层号 → 页码 + #F 锚点 */
function jumpToFloor() {
  const max = Math.max(1, (detail.value?.rows ?? 1) - 1)
  ElMessageBox.prompt(`请输入楼层号（1 ~ ${max}）`, '楼层跳转', {
    inputType: 'number',
    inputErrorMessage: '请输入范围内的数字',
    inputValidator: (v: string) => {
      const n = Number(v)
      return Number.isFinite(n) && n >= 1 && n <= max
    },
  })
    .then(({ value }) => {
      const lou = Number(value)
      const page = Math.floor(lou / rowsPage.value) + 1
      void router.push({ query: { ...route.query, page: String(page) }, hash: `#F${lou}` })
    })
    .catch(() => undefined)
}

function copyText(text: string, label: string) {
  void navigator.clipboard
    .writeText(text)
    .then(() => ElMessage.success(`${label}已复制`))
    .catch(() => ElMessage.error('复制失败，请手动复制'))
}

function shareOfficial() {
  if (!detail.value) return
  copyText(`https://bbs.nga.cn/read.php?tid=${detail.value.tid}`, '官方地址')
}

function shareBbscode() {
  if (!detail.value) return
  copyText(`[tid=${detail.value.tid}]${detail.value.subject}[/tid]`, '论坛代码')
}

function backToList() {
  const d = detail.value
  if (window.history.length > 1) {
    router.back()
  } else if (d?.stid) {
    void router.push({ name: 'topic-list-set', params: { stid: String(d.stid) } })
  } else if (d?.fid) {
    void router.push({ name: 'topic-list', params: { fid: String(d.fid) } })
  }
}

function jumpPid(pid: number) {
  void router.push({ query: { ...route.query, pid: String(pid) } })
}

watch(route, () => void syncLoad(), { immediate: true })
</script>

<template>
  <div v-loading="loading" class="topic-read">
    <!-- 面包屑：版面（→ 合集）→ 主题 -->
    <div class="crumb-bar">
      <el-breadcrumb v-if="detail" separator="/">
        <el-breadcrumb-item>
          <router-link class="crumb-link" :to="{ name: 'topic-list', params: { fid: String(detail.fid) } }">
            {{ detail.forumName || `版面 ${detail.fid}` }}
          </router-link>
        </el-breadcrumb-item>
        <el-breadcrumb-item v-if="detail.stid">
          <router-link class="crumb-link" :to="{ name: 'topic-list-set', params: { stid: String(detail.stid) } }">
            合集 {{ detail.stid }}
          </router-link>
        </el-breadcrumb-item>
        <el-breadcrumb-item>{{ detail.subject || `主题 ${detail.tid}` }}</el-breadcrumb-item>
      </el-breadcrumb>
      <el-button v-if="detail" size="small" text class="back-btn" @click="backToList">返回</el-button>
    </div>

    <el-alert v-if="errorText" :title="errorText" type="error" show-icon :closable="false" class="err" />

    <template v-if="detail">
      <!-- 主题头 -->
      <div class="topic-head">
        <div class="subj-row">
          <span class="subject" :class="[detail.subjectStyle.color, { 't-bold': detail.subjectStyle.bold }]">
            {{ detail.subject }}
          </span>
          <span v-for="b in detail.typeBadges" :key="b.key" class="st-badge" :class="b.kind">{{ b.label }}</span>
          <span v-if="detail.recommend" class="tag">精 {{ detail.recommend }}</span>
        </div>
        <div class="head-meta">
          <span class="u-link muted author-link" @click="filterAuthor(detail.authorid)">
            {{ detail.authorName ?? detail.authorid }}
          </span>
          <span class="muted">{{ fmtUnixTime(detail.postdate) }}</span>
          <span class="muted">回复 {{ detail.replies }}</span>
          <span v-if="detail.source === 'html'" class="muted source-tag">（HTML 降级解析）</span>
        </div>
      </div>

      <!-- 工具条 -->
      <div class="toolbar">
        <el-button size="small" :disabled="loading" @click="load">刷新</el-button>
        <el-button size="small" @click="filterAuthor(detail.authorid)">只看作者</el-button>
        <el-button v-if="accounts.active?.uid" size="small" @click="filterAuthor(accounts.active.uid)">只看我</el-button>
        <el-button v-if="authoridParam()" size="small" type="warning" plain @click="clearAuthorFilter">
          取消只看（{{ authoridParam() }}）
        </el-button>
        <el-button size="small" @click="jumpToFloor">楼层跳转</el-button>
        <el-dropdown trigger="click" @command="(c: string) => (c === 'bbscode' ? shareBbscode() : shareOfficial())">
          <el-button size="small">分享</el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="url">复制官方地址</el-dropdown-item>
              <el-dropdown-item command="bbscode">复制论坛代码</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <span class="spacer" />
        <el-button size="small" type="primary" @click="notImplemented('回复主题')">回复</el-button>
        <el-button size="small" @click="notImplemented('收藏主题')">收藏</el-button>
        <el-button size="small" type="danger" plain @click="notImplemented('举报主题')">举报</el-button>
      </div>

      <!-- 分页（顶部） -->
      <div v-if="detail.totalPages > 1" class="pager top-pager">
        <el-pagination
          :current-page="detail.page"
          :page-size="detail.rowsPage"
          :total="detail.totalPages * detail.rowsPage"
          layout="prev, pager, next, jumper"
          size="small"
          background
          @current-change="(p: number) => changePage(p)"
        />
        <el-button size="small" link type="primary" @click="changePage('e')">末页</el-button>
      </div>

      <!-- 楼层列表 -->
      <div class="reply-list">
        <TopicReplyItem v-for="it in detail.items" :key="`${it.pid}-${it.lou}`" :item="it" :detail="detail" @jump-pid="jumpPid" />
        <div v-if="!detail.items.length && !loading" class="muted empty">本页无可见楼层</div>
      </div>

      <!-- 分页（底部） -->
      <div v-if="detail.totalPages > 1" class="pager">
        <el-pagination
          :current-page="detail.page"
          :page-size="detail.rowsPage"
          :total="detail.totalPages * detail.rowsPage"
          layout="prev, pager, next, jumper, total"
          size="small"
          background
          @current-change="(p: number) => changePage(p)"
        />
        <el-button size="small" link type="primary" @click="changePage('e')">末页</el-button>
      </div>
    </template>
  </div>
</template>

<style scoped>
.topic-read {
  min-height: 240px;
}
.crumb-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}
.crumb-link {
  color: var(--nga-color-link, #80c0c0);
  text-decoration: none;
}
.crumb-link:hover {
  text-decoration: underline;
}
.err {
  margin-bottom: 10px;
}
.topic-head {
  margin-bottom: 8px;
}
.subj-row {
  display: flex;
  align-items: baseline;
  gap: 8px;
  flex-wrap: wrap;
}
.subject {
  font-size: 18px;
  font-weight: 600;
  color: var(--nga-txt1, #f0edf2);
}
.subject.red { color: #c58080; }
.subject.blue { color: #8080c5; }
.subject.green { color: #80c080; }
.subject.orange { color: #ffd280; }
.subject.silver { color: #b6b9c7; }
.subject.t-bold { font-weight: 700; }
.tag {
  font-size: 12px;
  border: 1px solid var(--nga-color-highlight, #efb973);
  border-radius: 3px;
  padding: 0 4px;
  color: var(--nga-color-highlight, #efb973);
}
.head-meta {
  display: flex;
  gap: 12px;
  margin-top: 4px;
  align-items: center;
  flex-wrap: wrap;
}
.author-link:hover { text-decoration: underline; }
.source-tag {
  border: 1px dashed var(--nga-txt2, #8a93a6);
  border-radius: 3px;
  padding: 0 4px;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}
.spacer {
  flex: 1;
}
.pager {
  display: flex;
  justify-content: center;
  align-items: center;
  margin: 14px 0;
}
.top-pager {
  justify-content: flex-end;
  margin-top: 0;
}
.reply-list {
  border-top: 1px solid var(--el-border-color-lighter);
}
.empty {
  padding: 24px 0;
  text-align: center;
}
.muted {
  color: var(--nga-txt2, #8a93a6);
  font-size: 12px;
}
.st-badge {
  font-size: 11px;
  border-radius: 3px;
  padding: 0 4px;
  border: 1px solid;
  white-space: nowrap;
}
.st-badge.warn {
  color: var(--nga-color-danger);
  border-color: var(--nga-color-danger);
}
.st-badge.info {
  color: var(--nga-color-primary);
  border-color: var(--nga-color-primary);
}
.st-badge.mute {
  color: var(--nga-txt2);
  border-color: var(--nga-txt2);
}
</style>
