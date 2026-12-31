<script setup lang="ts">
/**
 * 提醒消息抽屉（NoticeApi.md）
 *
 * 数据：`noti get_all`（`src/api/notice.ts`），服务端按位分组返回三类：
 * 回复/评论/提及/道具评价、私信会话、系统（关键词监视/IP 变化/点赞）。
 *
 * **未读状态在本地管理**（`src/stores/notices.ts`）：服务端 `get_all` 是「拉取即已读」
 * （响应 `unread` 立即归零），拿不到服务端未读数，故客户端用已读 key 集合做差集。
 *
 * **以抽屉而非路由呈现**：由顶部导航的铃铛入口唤起。
 */
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { NoticeBit, NoticeType, type NoticeItem } from '@/api/notice'
import { fmtRelative, fmtUnixTime } from '@/utils/format'
import { useAccountsStore } from '@/stores/accounts'
import { noticeKey, useNoticesStore } from '@/stores/notices'
import { useSettingsStore } from '@/stores/settings'

const props = defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>()

const router = useRouter()
const accounts = useAccountsStore()
const store = useNoticesStore()
const settings = useSettingsStore()

const visible = computed({
  get: () => props.modelValue,
  set: (v) => emit('update:modelValue', v),
})

/** 当前分组筛选（'all' | 0 | 1 | 2） */
const filter = ref<'all' | number>('all')

const tabs = [
  { key: 'all' as const, label: '全部' },
  { key: NoticeBit.REPLY, label: '回复与评论' },
  { key: NoticeBit.MSG, label: '私信' },
  { key: NoticeBit.SYS, label: '系统' },
]

const items = computed<NoticeItem[]>(() => {
  if (filter.value === 'all') return store.items
  return store.items.filter((i) => i.bit === filter.value)
})

/**
 * 分组按钮上的数字 = **未读数**。
 *
 * 未读数随已读操作（点条目 / 一键全部已读）与后台轮询实时变化；
 * 总条数放在 title 提示里，避免数字含义混淆。
 *
 * 用 computed 显式声明对 `store.unreadItems` 的依赖：若写成普通函数，
 * 数字只能靠渲染期重读碰巧拿到新值，依赖关系是隐式的（易在
 * 未读状态变化而组件未重渲染时残留旧数字）。
 */
const unreadCounts = computed<Record<string, number>>(() => {
  const counts: Record<string, number> = { all: store.unreadItems.length }
  for (const t of tabs) {
    if (t.key === 'all') continue
    counts[String(t.key)] = store.unreadItems.filter((i) => i.bit === t.key).length
  }
  return counts
})

function countOf(bit: 'all' | number): number {
  return unreadCounts.value[String(bit)] ?? 0
}

/** 分组总条数（用于 title 提示） */
const totalCounts = computed<Record<string, number>>(() => {
  const counts: Record<string, number> = { all: store.items.length }
  for (const t of tabs) {
    if (t.key === 'all') continue
    counts[String(t.key)] = store.items.filter((i) => i.bit === t.key).length
  }
  return counts
})

function totalOf(bit: 'all' | number): number {
  return totalCounts.value[String(bit)] ?? 0
}

/** 打开抽屉时刷新一次 */
async function onOpen() {
  await store.refresh()
}

/** 跳转到触发者用户中心（uid 缺失时为系统消息，无跳转） */
/**
 * 通知里的链接点击：先标记已读并关闭抽屉，**跳转交给 router-link**。
 *
 * 三个入口（用户 / 主题 / 私信）侧效相同，统一走这里；守卫条件由模板 v-if 保证。
 */
function onNoticeLink(item: NoticeItem) {
  store.markRead(item)
  visible.value = false
}

/**
 * 打开站内主题详情并定位到指定楼层（不再跳官方 bbs.nga.cn）。
 *
 * ⚠️ 提醒条目自带的 `page` 是通知生成时的页码快照，楼层增删后会指错页
 * （用户要求，2026-12-09），故一律走 **to=1 定位**：只带 `query.pid`，
 * 由详情页 `fetchReplyLocation` 换算真实页码后落到 `#P<pid>`。
 */
function gotoFloor(item: NoticeItem, pid: number | undefined) {
  if (!pid) return
  // 缺 tid 是数据问题（该条提醒没带主题号），不是"功能没做"，别报成「暂未开放」
  if (!item.tid) {
    ElMessage.info('该提醒缺少主题信息，无法定位楼层')
    return
  }
  // 确认能跳转才置已读：跳不过去时保持未读，用户还能再点一次
  store.markRead(item)
  visible.value = false
  void router.push({ name: 'topic-read', params: { tid: String(item.tid) }, query: { pid: String(pid) } })
}

/** 打开站内主题页 */
function gotoTopic(item: NoticeItem) {
  if (!item.tid) return
  store.markRead(item)
  visible.value = false
  void router.push({ name: 'topic-read', params: { tid: String(item.tid) } })
}

/**
 * 私信：直达站内私信页并选中该会话（`/messages?mid=`）。
 *
 * mid 的来源：官方 `notification.js:90` 的私信模板 `_M:'...?func=message#mid={_ABOUT_ID}'`，
 * 而 `_ABOUT_ID` 就是字段 **6**（同文件 `:32`），本仓库把字段 6 解到 `NoticeItem.tid`，
 * 所以私信提醒里的 `tid` 是**会话 mid**，不是主题号（见 `api/notice.ts` 该字段注释）。
 */
function gotoMessage(item: NoticeItem) {
  store.markRead(item)
  visible.value = false
  void router.push(messageRoute(item))
}


/**
 * 渲染提醒文案（对齐官方 notification.js 的 TPL 模板语义，改为纯文本）。
 *
 * 触发者名已单独渲染在文案之前，故此处只输出「动作 + 对象」部分，避免重复。
 *
 * ⚠️ type 17（_TYPE_UPVOTE）官方文案是「获得了支持或反对」，但**实际含义是
 * 「累积又获得了 10 个赞」**——实测 2026-12-09：楼层赞数（`score`）9→10 时
 * 才产生一条 type 17 通知，11→12 不再产生。即服务端**每累计 10 个赞**才推一条。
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
    case NoticeType.UPVOTE: {
      // 服务端「每累计满 10 个赞」才推一条 type 17（实测 2026-12-09），
      // 楼层与主楼统一展示为同一文案；主题标题取自 field5，空白时兜底「该主题」。
      const title = (item.title ?? '').trim()
      return title
        ? `你在 ${title} 中的发言累积又获得了10个赞`
        : '你在该主题中的发言累积又获得了10个赞'
    }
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
 *
 * 三种情况必须按顺序判：
 * 1. **匿名**（`fromAnonymous`）：服务端给 `1`=0、`2`=`#ANONYMOUS#`（或 `#anony_<hex>`），
 *    与系统消息同形，只能靠名字区分；名字缺省时显示「匿名用户」。
 * 2. **系统**：`2`=`#SYSTEM#`，`1` 为 0/缺省 → 显示「系统」。
 * 3. 普通用户：用 `2` 的名字，缺名字回落 `UID:xxx`。
 */
function actorName(item: NoticeItem): string {
  if (item.fromAnonymous) return item.fromUname || '匿名用户'
  if (!item.fromUid) return '系统'
  return item.fromUname ?? `UID:${item.fromUid}`
}

/**
 * 点击条目 → 执行下方一排跳转按钮中的第一个：
 * 楼层按钮 → 查看主题 → 查看私信；没有跳转入口时仅标记该条为已读。
 *
 * 条目内的链接同样是「看过这条提醒」：各跳转处理器（`gotoFloor`/`gotoTopic`/
 * `gotoMessage`、用户链接的 `onNoticeLink`）在**确认能跳转后**自行调
 * `store.markRead(item)`，故链接仍用 `.stop` 阻断冒泡也不会漏置已读
 * （用户要求，2026-12-11；此前「跳转不置已读」的行为已废弃）。
 */
function onItemClick(item: NoticeItem) {
  const firstFloor = floorsOf(item)[0]
  if (firstFloor) {
    gotoFloor(item, firstFloor.pid)
    return
  }
  if (item.tid && item.bit !== NoticeBit.MSG) {
    gotoTopic(item)
    return
  }
  if (item.bit === NoticeBit.MSG) {
    gotoMessage(item)
    return
  }
  store.markRead(item)
}

/** 私信跳转：普通私信直达 mid；系统私信缺 mid 时带 system=1 由私信页定位系统会话。 */
function messageRoute(item: NoticeItem) {
  if (item.tid) return { name: 'messages', query: { mid: String(item.tid) } }
  if (!item.fromUid && !item.fromAnonymous) return { name: 'messages', query: { system: '1' } }
  return { name: 'messages' }
}

/** 该条目可跳转的楼层目标 */
function floorsOf(item: NoticeItem): Array<{ label: string; pid: number }> {
  switch (item.type) {
    case NoticeType.REPLY_TOPIC:
      // 回复我的主题：field7 = 对方的回复楼层
      return item.pid ? [{ label: '查看对方回复', pid: item.pid }] : []
    case NoticeType.REPLY_REPLY:
      // 回复我的回复：field7 = 对方回复楼层，field8 = 我的被回复楼层
      return [
        ...(item.pid ? [{ label: '查看对方回复', pid: item.pid }] : []),
        ...(item.pid2 ? [{ label: '查看我的回复', pid: item.pid2 }] : []),
      ]
    case NoticeType.COMMENT_TOPIC:
    case NoticeType.MENTION_TOPIC:
      return item.pid ? [{ label: '查看楼层', pid: item.pid }] : []
    case NoticeType.COMMENT_REPLY:
    case NoticeType.MENTION_REPLY:
      return [
        ...(item.pid ? [{ label: '查看对方回复', pid: item.pid }] : []),
        ...(item.pid2 ? [{ label: '查看我的回复', pid: item.pid2 }] : []),
      ]
    case NoticeType.RECOMMEND_POST:
      // field7 = 我被评价的那个楼层
      return item.pid ? [{ label: '查看该楼层', pid: item.pid }] : []
    case NoticeType.UPVOTE:
      // field7 = 被赞的楼层；缺失表示被赞的是主楼（官方模板同款判据）
      return item.pid ? [{ label: '查看被赞楼层', pid: item.pid }] : []
    default:
      return []
  }
}

/** 一键全部已读 */
function onMarkAllRead() {
  store.markAllRead()
  ElMessage.success('已全部标记为已读')
}

/**
 * 清空提醒消息。
 *
 * 行为由设置项「清空提醒消息方式」决定（设置页 → 行为）：
 * - **只清本地**（默认）：记录此时已有消息的最大时间戳，之后拉取到的消息按该
 *   时间戳过滤；服务端数据保留。
 * - **清空远程**：在本地清空的基础上，额外请求服务端清空提醒（不可逆）。
 */
async function onClear() {
  const remote = settings.clearRemoteNotices
  const tip = remote
    ? '确定清空所有提醒消息？将同时清空服务器上的提醒，该操作不可撤销。'
    : '确定清空本地提醒消息？服务器上的提醒将被保留。'
  try {
    await ElMessageBox.confirm(tip, '清空提醒', {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    if (remote) {
      const msg = await store.clearRemote()
      ElMessage.success(msg)
    } else {
      store.clearLocal()
      ElMessage.success('已清空本地提醒消息')
    }
    await store.refresh()
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  }
}
</script>

<template>
  <el-drawer
    v-model="visible"
    title="提醒消息"
    size="480px"
    direction="rtl"
    @open="onOpen"
  >
    <div class="notices-drawer">
      <div class="toolbar">
        <el-radio-group v-model="filter" size="small">
          <el-radio-button
            v-for="t in tabs"
            :key="String(t.key)"
            :value="t.key"
            :title="`共 ${totalOf(t.key)} 条`"
          >
            {{ t.label }}（{{ countOf(t.key) }}）
          </el-radio-button>
        </el-radio-group>
      </div>

      <div class="toolbar-actions">
        <span class="unread-hint">
          未读 <b>{{ store.unreadCount }}</b> 条
        </span>
        <div class="spacer" />
        <el-button size="small" :disabled="!store.unreadCount" @click="onMarkAllRead">全部已读</el-button>
        <el-button size="small" :loading="store.loading" @click="store.refresh()">刷新</el-button>
        <el-button
          size="small"
          type="danger"
          plain
          :disabled="store.loading || !accounts.active"
          :title="settings.clearRemoteNotices ? '清空本地，并清空服务器上的提醒' : '只清本地，服务器上的提醒保留'"
          @click="onClear"
        >
          清空
        </el-button>
      </div>

      <el-alert v-if="store.error" type="warning" :title="store.error" show-icon :closable="false" />

      <el-empty v-if="!store.loading && items.length === 0" description="暂无提醒消息" />

      <ul v-else class="notice-list">
        <li
          v-for="(item, i) in items"
          :key="noticeKey(item) + '-' + i"
          class="notice-item"
          :class="{ unread: !store.isRead(item) }"
          @click="onItemClick(item)"
        >
          <span class="bit-tag" :class="`bit-${item.bit}`">{{ bitLabel(item) }}</span>
          <div class="notice-main">
            <div class="notice-text">
              <template v-if="item.type !== NoticeType.UPVOTE">
                <router-link
                  v-if="item.fromUid && !item.fromAnonymous"
                  class="u-link"
                  :to="{ name: 'user-center', params: { uid: String(item.fromUid) } }"
                  @click.stop="onNoticeLink(item)"
                >{{ actorName(item) }}</router-link>
                <span v-else>{{ actorName(item) }}</span>
              </template>
              <span class="notice-body" :class="{ 'notice-body-upvote': item.type === NoticeType.UPVOTE }">{{ textOf(item) }}</span>
            </div>
            <div class="notice-meta">
              <span :title="item.time ? fmtUnixTime(item.time) : ''">{{ fmtRelative(item.time) }}</span>
              <a
                v-for="f in floorsOf(item)"
                :key="f.pid"
                class="u-link"
                @click.stop="gotoFloor(item, f.pid)"
              >{{ f.label }}</a>
              <a
                v-if="item.tid && item.bit !== NoticeBit.MSG"
                class="u-link"
                @click.stop="gotoTopic(item)"
              >查看主题</a>
              <a
                v-if="item.bit === NoticeBit.MSG"
                class="u-link"
                @click.stop="gotoMessage(item)"
              >查看私信</a>
            </div>
          </div>
        </li>
      </ul>
    </div>
  </el-drawer>
</template>

<style scoped>
.notices-drawer {
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.toolbar {
  margin-bottom: 10px;
}
.toolbar-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}
.toolbar-actions .spacer {
  flex: 1;
}
.unread-hint {
  font-size: 12px;
  color: var(--nga-txt2);
}
.unread-hint b {
  color: var(--nga-color-danger);
}
.notice-list {
  margin: 0;
  padding: 0;
  list-style: none;
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  overflow: hidden;
  overflow-y: auto;
  flex: 1;
  min-height: 0;
}
.notice-item {
  display: flex;
  gap: 10px;
  padding: 10px 12px;
  background: var(--nga-bg1);
  border-bottom: 1px solid var(--nga-border1);
  cursor: pointer;
}
.notice-item:last-child {
  border-bottom: none;
}
/* 未读：左侧红条 + 略深底色 */
.notice-item.unread {
  background: var(--nga-bg2);
  box-shadow: inset 3px 0 0 var(--nga-color-danger);
}
.notice-item.unread .notice-text {
  font-weight: 600;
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
.notice-body-upvote {
  margin-left: 0;
}
.notice-meta {
  display: flex;
  flex-wrap: wrap;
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
</style>
