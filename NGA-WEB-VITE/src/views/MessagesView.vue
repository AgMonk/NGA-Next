<script setup lang="ts">
/**
 * 私信中心（9.5–9.7）
 *
 * 契约：`api/message.ts`（MessageApi.md §1–§6、§10）。三块能力：
 * - **列表 / 阅读**（`act=list` / `act=read`）：左列表右会话，支持翻页（`nextPage`）；
 * - **新建 / 回复 / 参与者**（`act=new|reply|add|leave_topic`）：新对话受
 *   「每天 1 个」配额限制；添加参与者对被添加者等同新对话；
 * - **删除会话**（`act=del_topic`）：普通账号服务端一律返回「权限不够」，
 *   这里仍提供入口，把服务端文案原样提示（版主账号可能可用）。
 *
 * 路由：`/messages?mid=<会话ID>`，提醒消息里的私信项可直达。
 */
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { InfoFilled } from '@element-plus/icons-vue'
import {
  addParticipants,
  deleteConversations,
  fetchConversation,
  fetchConversations,
  isSystemAccount,
  removeParticipant,
  replyConversation,
  type PrivateConversation,
  type PrivateConversationDetail,
} from '@/api/message'
import { fmtUnixTime } from '@/utils/format'
import { useAccountsStore } from '@/stores/accounts'
import BbsCodeRender from '@/components/BbsCodeRender.vue'
import NewMessageDialog from '@/components/NewMessageDialog.vue'

const route = useRoute()
const router = useRouter()
const accounts = useAccountsStore()

const listLoading = ref(false)
const listError = ref('')
const conversations = ref<PrivateConversation[]>([])
const page = ref(1)
const hasMore = ref(true)

const detailLoading = ref(false)
const detailError = ref('')
const detail = ref<PrivateConversationDetail>()
const current = ref<PrivateConversation>()
const replyText = ref('')
const sending = ref(false)
const addTo = ref('')
const actionBusy = ref(false)

const newVisible = ref(false)

const myUid = computed(() => Number(accounts.activeUid ?? 0))
const selectedMid = computed(() => Number(route.query.mid ?? 0) || 0)

/** 会话参与者显示（排除自己更直观？这里全部列出，标出「我」） */
function participantsOf(c: PrivateConversation | undefined): string {
  if (!c) return ''
  const names = c.users.map((u) => (u.uid === myUid.value ? `${u.username}（我）` : u.username))
  // 系统会话的 `all_user` 为空串、`from=0`，直接显示「系统」
  if (!names.length && Number(c.from) === 0) return '系统'
  return names.length ? names.join('、') : c.fromUsername || `UID ${c.from}`
}

/**
 * 会话是否由系统发起（`#SYSTEM#`）。判定只看阅读页 `userInfo` 里是否存在系统账号卡片
 * （`users["0"]` 的 uid=0 / username=#SYSTEM# / honor=系统账号）；detail 未到达时
 * 用列表项的 `from=0` 兜底。系统发起的会话服务端不接受回复，因此隐藏回复框。
 *
 * ⚠️ `read` 的 `starterUid` 实测恒为空串，不能作为依据；`groupid/memberid` 也不是系统标记。
 */
const systemLocked = computed(() => {
  const d = detail.value
  const sysCard = d?.users['0']
  if (sysCard && isSystemAccount(sysCard)) return true
  if (!d) return !!current.value && Number(current.value.from) === 0
  return false
})

/**
 * 展示用的消息顺序。
 *
 * 普通会话按服务端返回的**时间升序**（旧→新，与底部回复框一致）；
 * **系统发起的会话**（`#SYSTEM#` 通知类）改按**时间降序**（新→旧），最新通知置顶。
 * 底层数组保持升序不动（`loadMoreMessages` 靠它做「前插更早一页」），只在展示层排序。
 */
const displayMessages = computed(() => {
  const list = detail.value?.messages ?? []
  if (!systemLocked.value) return list
  return [...list].sort((a, b) => b.time - a.time)
})

async function loadList(reset = false) {
  if (reset) {
    page.value = 1
    hasMore.value = true
    conversations.value = []
  }
  listLoading.value = true
  listError.value = ''
  try {
    const r = await fetchConversations(page.value)
    const exist = new Set(conversations.value.map((c) => c.mid))
    conversations.value.push(...r.list.filter((c) => !exist.has(c.mid)))
    // 没有 rowsPerPage 信息时以「本页条数」判断是否还有下一页
    hasMore.value = r.list.length > 0 && (r.rowsPerPage ? r.list.length >= r.rowsPerPage : true)
    if (r.list.length === 0) hasMore.value = false
  } catch (e) {
    listError.value = e instanceof Error ? e.message : String(e)
  } finally {
    listLoading.value = false
  }
}

async function loadMore() {
  if (!hasMore.value || listLoading.value) return
  page.value += 1
  await loadList()
}

async function openConversation(mid: number) {
  if (!mid) return
  if (Number(route.query.mid ?? 0) !== mid) {
    await router.replace({ path: '/messages', query: { mid: String(mid) } })
  }
  detailLoading.value = true
  detailError.value = ''
  detail.value = undefined
  replyText.value = ''
  addTo.value = ''
  try {
    detail.value = await fetchConversation(mid, 1)
    current.value = conversations.value.find((c) => c.mid === mid)
  } catch (e) {
    detailError.value = e instanceof Error ? e.message : String(e)
  } finally {
    detailLoading.value = false
  }
}

/** 会话还有下一页消息时继续追加（`read` 的 `nextPage`） */
async function loadMoreMessages() {
  const mid = selectedMid.value
  const next = detail.value?.nextPage
  if (!mid || !next) return
  detailLoading.value = true
  try {
    const r = await fetchConversation(mid, Number(next))
    if (detail.value) {
      detail.value.messages = [...r.messages, ...detail.value.messages]
      detail.value.nextPage = r.nextPage
      detail.value.users = { ...r.users, ...detail.value.users }
    }
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    detailLoading.value = false
  }
}

function senderName(uid: number): string {
  if (uid === myUid.value) return '我'
  if (!uid) return '系统'
  const card = detail.value?.users[String(uid)]
  if (card?.username && card.username !== '#SYSTEM#') return card.username
  return `UID ${uid}`
}

async function sendReply() {
  const mid = selectedMid.value
  const content = replyText.value.trim()
  if (!mid || !content) return
  if (systemLocked.value) {
    ElMessage.warning('该会话由系统发起，无法回复')
    return
  }
  sending.value = true
  try {
    const msg = await replyConversation({ mid, content })
    ElMessage.success(msg || '已发送')
    replyText.value = ''
    await openConversation(mid)
    await loadList(true)
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    sending.value = false
  }
}

async function doAddParticipant() {
  const mid = selectedMid.value
  const to = addTo.value.trim()
  if (!mid || !to) return
  actionBusy.value = true
  try {
    const msg = await addParticipants(mid, to)
    ElMessage.success(msg || '已添加')
    addTo.value = ''
    await openConversation(mid)
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    actionBusy.value = false
  }
}

async function doRemove(uid: number) {
  const mid = selectedMid.value
  if (!mid) return
  try {
    await ElMessageBox.confirm(`确定把该用户移出会话？`, '移除参与者', { type: 'warning' })
  } catch {
    return
  }
  actionBusy.value = true
  try {
    const msg = await removeParticipant(mid, uid)
    ElMessage.success(msg || '已移除')
    await openConversation(mid)
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    actionBusy.value = false
  }
}

async function doDelete() {
  const mid = selectedMid.value
  if (!mid) return
  try {
    await ElMessageBox.confirm('确定删除该私信会话？删除后不可恢复。', '删除会话', {
      type: 'warning',
      confirmButtonText: '删除',
      confirmButtonClass: 'el-button--danger',
    })
  } catch {
    return
  }
  actionBusy.value = true
  try {
    const msg = await deleteConversations([mid])
    ElMessage.success(msg || '已删除')
    detail.value = undefined
    current.value = undefined
    await router.replace({ path: '/messages' })
    await loadList(true)
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    actionBusy.value = false
  }
}

/** 「已读」提示：未读数只能靠整体拉取 noti，这里不做本地已读推导 */
onMounted(async () => {
  if (!accounts.active) {
    listError.value = '请先在右上角导入账号 Cookie'
    return
  }
  await loadList(true)
  if (selectedMid.value) await openConversation(selectedMid.value)
  else if (route.query.system === '1') {
    const systemThread = conversations.value.find((c) => Number(c.from) === 0)
    if (systemThread) await openConversation(systemThread.mid)
  }
})
</script>

<template>
  <div class="messages">
    <el-alert v-if="listError" type="warning" :title="listError" show-icon :closable="false" />

    <div class="layout">
      <!-- 会话列表 -->
      <aside class="side">
        <div class="side-head">
          <span class="side-title">私信</span>
          <el-button size="small" type="primary" @click="newVisible = true">新建</el-button>
        </div>
        <div v-loading="listLoading" class="conv-list">
          <button
            v-for="c in conversations"
            :key="c.mid"
            type="button"
            class="conv"
            :class="{ active: c.mid === selectedMid }"
            @click="openConversation(c.mid)"
          >
            <div class="conv-top">
              <span class="conv-subject">{{ c.subject || '(无标题)' }}</span>
              <span class="conv-time">{{ c.lastModify ? fmtUnixTime(c.lastModify) : '' }}</span>
            </div>
            <div class="conv-sub">{{ participantsOf(c) }} · {{ c.posts }} 条</div>
          </button>
          <div v-if="!conversations.length && !listLoading" class="empty">还没有私信</div>
          <el-button v-if="hasMore" text size="small" :loading="listLoading" @click="loadMore">
            加载更多
          </el-button>
        </div>
      </aside>

      <!-- 会话内容 -->
      <section class="main">
        <div v-if="!selectedMid" class="empty big">选择左侧会话查看内容</div>
        <template v-else>
          <el-alert v-if="detailError" type="warning" :title="detailError" show-icon :closable="false" />
          <div v-loading="detailLoading" class="detail">
            <div class="detail-head">
              <h3>{{ current?.subject || detail?.messages[0]?.subject || `会话 ${selectedMid}` }}</h3>
              <div class="meta">
                <span>{{ participantsOf(current) }}</span>
                <el-button size="small" type="danger" plain :disabled="actionBusy" @click="doDelete">
                  删除会话
                </el-button>
              </div>
              <div class="add-row">
                <el-input
                  v-model="addTo"
                  size="small"
                  placeholder="添加参与者（UID 或用户名）"
                  style="width: 220px"
                />
                <el-button size="small" :loading="actionBusy" @click="doAddParticipant">添加</el-button>
                <el-dropdown v-if="(current?.users?.length ?? 0) > 1" trigger="click">
                  <el-button size="small">移除参与者</el-button>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item
                        v-for="u in (current?.users ?? []).filter((u) => u.uid !== myUid)"
                        :key="u.uid"
                        @click="doRemove(u.uid)"
                      >
                        {{ u.username }}（UID {{ u.uid }}）
                      </el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </div>
            </div>

            <div class="msg-list">
              <!-- 「更早」放在列表尾部的会话（系统发起、时间降序）见下方第二个按钮 -->
              <el-button v-if="detail?.nextPage && !systemLocked" text size="small" @click="loadMoreMessages">
                加载更早的消息
              </el-button>
              <div
                v-for="m in displayMessages"
                :key="m.id"
                class="msg"
                :class="{ mine: m.from === myUid }"
              >
                <div class="msg-head">
                  <b>{{ senderName(m.from) }}</b>
                  <span class="muted">{{ fmtUnixTime(m.time) }}</span>
                </div>
                <div v-if="m.subject" class="msg-subject">{{ m.subject }}</div>
                <div class="msg-body">
                  <BbsCodeRender :bbcode="m.content" />
                </div>
              </div>
              <div v-if="detail && !detail.messages.length" class="empty">（空会话）</div>
              <el-button v-if="detail?.nextPage && systemLocked" text size="small" @click="loadMoreMessages">
                加载更早的消息
              </el-button>
            </div>

            <div v-if="systemLocked" class="reply-locked">
              <el-icon><InfoFilled /></el-icon>
              <span>该会话由系统（#SYSTEM#）发起，不支持回复。</span>
            </div>
            <div v-else class="reply">
              <el-input
                v-model="replyText"
                type="textarea"
                :rows="4"
                maxlength="20000"
                show-word-limit
                placeholder="回复内容（支持 BBCode）"
                @keydown.ctrl.enter.prevent="sendReply"
              />
              <div class="reply-foot">
                <span class="muted">Ctrl + Enter 发送</span>
                <el-button type="primary" :loading="sending" @click="sendReply">发送</el-button>
              </div>
            </div>
          </div>
        </template>
      </section>
    </div>

    <NewMessageDialog v-model="newVisible" @sent="loadList(true)" />
  </div>
</template>

<style scoped>
.messages {
  min-height: 300px;
}
.layout {
  display: flex;
  gap: 12px;
  align-items: flex-start;
}
.side {
  width: 300px;
  flex-shrink: 0;
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  background: var(--nga-bg1);
  overflow: hidden;
}
.side-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 10px;
  border-bottom: 1px solid var(--nga-border1);
}
.side-title {
  font-weight: 600;
  color: var(--nga-txt0);
}
.conv-list {
  max-height: 70vh;
  overflow: auto;
  display: flex;
  flex-direction: column;
}
.conv {
  text-align: left;
  background: none;
  border: 0;
  border-bottom: 1px solid var(--nga-border1);
  padding: 8px 10px;
  cursor: pointer;
  color: var(--nga-txt1);
}
.conv:hover {
  background: var(--nga-bg2);
}
.conv.active {
  background: var(--el-color-primary-light-9);
}
.conv-top {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  font-size: 13px;
}
.conv-subject {
  font-weight: 600;
  color: var(--nga-txt0);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.conv-time {
  font-size: 11px;
  color: var(--nga-txt2);
  flex-shrink: 0;
}
.conv-sub {
  margin-top: 2px;
  font-size: 12px;
  color: var(--nga-txt2);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.main {
  flex: 1;
  min-width: 0;
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  background: var(--nga-bg1);
  padding: 12px;
  min-height: 300px;
}
.detail-head h3 {
  margin: 0 0 6px;
  font-size: 15px;
  color: var(--nga-txt0);
}
.meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
  color: var(--nga-txt2);
  margin-bottom: 8px;
}
.add-row {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-bottom: 10px;
}
.msg-list {
  max-height: 52vh;
  overflow: auto;
  padding: 4px 2px;
}
.msg {
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  padding: 8px 10px;
  margin-bottom: 8px;
  background: var(--nga-bg0);
}
.msg.mine {
  background: var(--el-color-primary-light-9);
}
.msg-head {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  margin-bottom: 4px;
}
.msg-subject {
  font-weight: 600;
  font-size: 13px;
  margin-bottom: 4px;
}
.msg-body {
  font-size: 13px;
  line-height: 1.7;
  word-break: break-word;
}
.reply {
  margin-top: 8px;
}
/* 系统发起的会话：回复入口整体替换为只读提示 */
.reply-locked {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 8px;
  padding: 10px 12px;
  border: 1px dashed var(--nga-border1);
  border-radius: 6px;
  background: var(--nga-bg0);
  color: var(--nga-txt2);
  font-size: 13px;
}
.reply-foot {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 6px;
}
.muted {
  font-size: 12px;
  color: var(--nga-txt2);
}
.empty {
  padding: 12px;
  text-align: center;
  color: var(--nga-txt2);
  font-size: 12px;
}
.empty.big {
  padding: 80px 12px;
  font-size: 13px;
}
</style>
