<script setup lang="ts">
/**
 * 提醒消息（NoticeApi.md）
 *
 * 数据：`noti get_all`（`src/api/notice.ts`）。服务端按位分组返回三类：
 * 回复/评论/提及/道具评价、私信会话、系统（关键词监视/IP 变化/点赞）。
 *
 * **读取即已读**：服务端在 `get_all` 拉取后把 `unread` 归零并更新 `lasttime`
 * （实测 2026-12-09），因此本页不做本地已读标记。
 */
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  allNotices,
  clearNotices,
  fetchNotices,
  NoticeBit,
  NoticeType,
  type NoticeData,
  type NoticeItem,
} from '@/api/notice'
import { fmtRelative, fmtUnixTime } from '@/utils/format'
import { useAccountsStore } from '@/stores/accounts'

const router = useRouter()
const accounts = useAccountsStore()

const data = ref<NoticeData>()
const loading = ref(false)
const errorText = ref('')

/** 当前分组筛选（'all' | 0 | 1 | 2） */
const filter = ref<'all' | number>('all')

const tabs = [
  { key: 'all' as const, label: '全部' },
  { key: NoticeBit.REPLY, label: '回复与评论' },
  { key: NoticeBit.MSG, label: '私信' },
  { key: NoticeBit.SYS, label: '系统' },
]

const items = computed<NoticeItem[]>(() => {
  if (!data.value) return []
  if (filter.value === 'all') return allNotices(data.value)
  return data.value.groups[filter.value] ?? []
})

function countOf(bit: 'all' | number): number {
  if (!data.value) return 0
  if (bit === 'all') return allNotices(data.value).length
  return (data.value.groups[bit] ?? []).length
}

async function load() {
  if (!accounts.active) {
    errorText.value = '请先在右上角导入账号 Cookie'
    return
  }
  loading.value = true
  errorText.value = ''
  try {
    data.value = await fetchNotices(1)
  } catch (e) {
    errorText.value = `加载失败：${e instanceof Error ? e.message : String(e)}`
  } finally {
    loading.value = false
  }
}

/** 跳转到触发者用户中心（uid 缺失时为系统消息，无跳转） */
function gotoUser(item: NoticeItem) {
  if (!item.fromUid) return
  router.push({ name: 'user-center', params: { uid: String(item.fromUid) } })
}

/** 跳转到主题（fid 未知时只跳用户中心） */
function gotoTopic(item: NoticeItem) {
  if (!item.tid) return
  // 本站主题列表页以 fid 为路由参数；提醒消息仅带 tid，故优先按用户中心定位，
  // 若带 pid 则拼接官方 read.php 链接由浏览器新窗口打开
  if (item.pid) {
    window.open(`https://bbs.nga.cn/read.php?pid=${item.pid}`, '_blank', 'noopener')
    return
  }
  window.open(`https://bbs.nga.cn/read.php?tid=${item.tid}`, '_blank', 'noopener')
}

/**
 * 渲染提醒文案（对齐官方 notification.js 的 TPL 模板语义，改为纯文本）。
 *
 * 触发者名已单独渲染在文案之前，故此处只输出「动作 + 对象」部分，避免重复。
 */
function textOf(item: NoticeItem): string {
  switch (item.type) {
    case NoticeType.REPLY_TOPIC:
      return `回复了你的主题《${item.title ?? ''}》`
    case NoticeType.REPLY_REPLY:
      return `回复了你在《${item.title ?? ''}》中的发言`
    case NoticeType.COMMENT_TOPIC:
      return `评论了你的主题《${item.title ?? ''}》`
    case NoticeType.COMMENT_REPLY:
      return `评论了你在《${item.title ?? ''}》中的发言`
    case NoticeType.MENTION_TOPIC:
      return `在主题《${item.title ?? ''}》中提到了你`
    case NoticeType.MENTION_REPLY:
      return `在主题《${item.title ?? ''}》的发言中提到了你`
    case NoticeType.RECOMMEND_POST:
      return `评价了你在《${item.title ?? ''}》中的发言并使用了道具`
    case NoticeType.KEYWORD_WATCH_TOPIC:
      return `发布的主题《${item.title ?? ''}》触发了关键词监视`
    case NoticeType.KEYWORD_WATCH_REPLY:
      return `在主题《${item.title ?? ''}》中的发言触发了关键词监视`
    case NoticeType.KEYWORD_WATCH:
      return `FID:${item.tid ?? ''} 中的发帖触发了关键词监视`
    case NoticeType.IP_CHANGE:
      return '你的帐号可能记录到新的 IP'
    case NoticeType.MESSAGE_NEW:
      return '发起了新的私信会话'
    case NoticeType.MESSAGE_REPLY:
      return '回复了你的私信'
    case NoticeType.MESSAGE_ADD:
      return '邀请了新用户加入私信会话'
    case NoticeType.REPORT_TOPIC:
      return `举报了《${item.title ?? ''}》${item.text2 ? `（${item.text2}）` : ''}`
    case NoticeType.REPORT_REPLY:
      return `举报了《${item.title ?? ''}》中的发言${item.text2 ? `（${item.text2}）` : ''}`
    case NoticeType.UPVOTE:
      return `你的主题《${item.title ?? ''}》获得了支持或反对`
    default:
      return `产生了一条提醒（类型 ${item.type}）`
  }
}

/** 分组标签 */
function bitLabel(item: NoticeItem): string {
  if (item.bit === NoticeBit.MSG) return '私信'
  if (item.bit === NoticeBit.SYS) return '系统'
  return '回复'
}

/**
 * 触发者显示名。
 * 服务端系统消息的 `2` 字段为 `#SYSTEM#`（占位名，无对应 uid），此处统一显示「系统」。
 */
function actorName(item: NoticeItem): string {
  if (!item.fromUid) return '系统'
  return item.fromUname ?? `UID:${item.fromUid}`
}

/** 私信类条目跳转官方会话页 */
function gotoMessage(item: NoticeItem) {
  if (item.bit !== NoticeBit.MSG) return
  window.open(`https://bbs.nga.cn/nuke.php?func=message#mid=${item.tid ?? ''}`, '_blank', 'noopener')
}

async function onClear() {
  try {
    await ElMessageBox.confirm('确定清空所有提醒消息？该操作不可撤销。', '清空提醒', {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    const msg = await clearNotices()
    ElMessage.success(msg)
    await load()
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  }
}

onMounted(load)
</script>

<template>
  <div v-loading="loading" class="notices">
    <div class="toolbar">
      <el-radio-group v-model="filter" size="small">
        <el-radio-button v-for="t in tabs" :key="String(t.key)" :value="t.key">
          {{ t.label }}（{{ countOf(t.key) }}）
        </el-radio-button>
      </el-radio-group>
      <div class="spacer" />
      <el-button size="small" :disabled="loading || !accounts.active" @click="load">刷新</el-button>
      <el-button size="small" type="danger" plain :disabled="loading || !accounts.active" @click="onClear">
        清空
      </el-button>
    </div>

    <el-alert v-if="errorText" type="warning" :title="errorText" show-icon :closable="false" />

    <el-empty v-else-if="!loading && items.length === 0" description="暂无提醒消息" />

    <ul v-else class="notice-list">
      <li v-for="(item, i) in items" :key="`${item.bit}-${item.type}-${item.time}-${i}`" class="notice-item">
        <span class="bit-tag" :class="`bit-${item.bit}`">{{ bitLabel(item) }}</span>
        <div class="notice-main">
          <div class="notice-text">
            <a
              v-if="item.fromUid"
              class="u-link"
              @click="gotoUser(item)"
            >{{ actorName(item) }}</a>
            <span v-else>{{ actorName(item) }}</span>
            <span class="notice-body">{{ textOf(item) }}</span>
          </div>
          <div class="notice-meta">
            <span :title="item.time ? fmtUnixTime(item.time) : ''">{{ fmtRelative(item.time) }}</span>
            <a v-if="item.tid && item.bit !== NoticeBit.MSG" class="u-link" @click="gotoTopic(item)">查看主题</a>
            <a v-if="item.bit === NoticeBit.MSG" class="u-link" @click="gotoMessage(item)">查看私信</a>
          </div>
        </div>
      </li>
    </ul>
  </div>
</template>

<style scoped>
.notices {
  min-height: 200px;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
}
.toolbar .spacer {
  flex: 1;
}
.notice-list {
  margin: 0;
  padding: 0;
  list-style: none;
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  overflow: hidden;
}
.notice-item {
  display: flex;
  gap: 10px;
  padding: 10px 12px;
  background: var(--nga-bg1);
  border-bottom: 1px solid var(--nga-border1);
}
.notice-item:last-child {
  border-bottom: none;
}
.notice-item:nth-child(even) {
  background: var(--nga-bg2);
}
.bit-tag {
  flex-shrink: 0;
  font-size: 11px;
  line-height: 18px;
  padding: 0 6px;
  border-radius: 3px;
  border: 1px solid;
  height: 18px;
}
.bit-tag.bit-0 {
  color: var(--nga-color-primary);
  border-color: var(--nga-color-primary);
}
.bit-tag.bit-1 {
  color: var(--nga-color-highlight);
  border-color: var(--nga-color-highlight);
}
.bit-tag.bit-2 {
  color: var(--nga-txt2);
  border-color: var(--nga-txt2);
}
.notice-main {
  flex: 1;
  min-width: 0;
}
.notice-text {
  font-size: 13px;
  color: var(--nga-txt0);
  line-height: 1.7;
}
.notice-body {
  margin-left: 4px;
}
.notice-meta {
  display: flex;
  gap: 12px;
  margin-top: 2px;
  font-size: 12px;
  color: var(--nga-txt2);
}
.u-link {
  color: var(--el-color-primary);
  cursor: pointer;
  text-decoration: none;
}
.u-link:hover {
  text-decoration: underline;
}
@media (max-width: 768px) {
  .toolbar {
    flex-wrap: wrap;
  }
}
</style>
