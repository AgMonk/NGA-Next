<script setup lang="ts">
/**
 * `[pid]` 回复速览弹窗
 *
 * 列表每块 = 一条回复（作者 + 时间 + 正文），由 `stores/pidPeek` 统一管理：
 * - 从正文 `[pid]` 后的 `+` 打开时只有一条；
 * - 弹窗内某块的 `+` 触发 `expandAbove`，把新回复插到**该块上方**（引用链向上叠）。
 *
 * 正文照旧交给 `BbsCodeRender`，所以块内的 `[pid]` 也有 `+`，可以一路往上追。
 */
import { computed, nextTick, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'
import BbsCodeRender from '@/components/BbsCodeRender.vue'
import { fetchReplyLocation } from '@/api/topicRead'
import { explainInvisibleReply, floorLocationFailureText } from '@/api/replyDiagnosis'
import { usePidPeekStore, type PidPeekBlock } from '@/stores/pidPeek'
import { useAccountsStore } from '@/stores/accounts'

const store = usePidPeekStore()
const accounts = useAccountsStore()
const router = useRouter()

/** 弹窗显隐（el-dialog 用 v-model，写回 store） */
const visible = computed({
  get: () => store.visible,
  set: (v: boolean) => {
    store.visible = v
  },
})

const bodyRef = ref<HTMLElement>()

/** 块标题：作者名（匿名楼用匿名名） */
function authorOf(b: PidPeekBlock): string {
  const uid = b.reply?.authorid ?? 0
  if (uid < 0) return b.anonymous[uid] ?? '匿名'
  return b.users[uid]?.username ?? (uid ? `UID ${uid}` : '')
}

/** 块标题：会员组（有则附在后面，便于区分匿名楼） */
function groupOf(b: PidPeekBlock): string | undefined {
  const uid = b.reply?.authorid ?? 0
  if (uid <= 0) return undefined
  return b.users[uid]?.groupName
}

/** 新块插入后滚到它（插在上方时，否则新内容可能顶出可视区） */
watch(
  () => store.lastInsertedKey,
  async (key) => {
    if (!key || !visible.value) return
    await nextTick()
    const el = bodyRef.value?.querySelector<HTMLElement>(`[data-key="${key}"]`)
    el?.scrollIntoView({ block: 'nearest' })
  },
)

function onPlus(b: PidPeekBlock, pid: number) {
  store.expandAbove(b.key, pid)
}

/**
 * 点块标题里的 pid：走 **to=1** 定位后跳到主题内该楼。
 *
 * 与正文 `[pid]` 的跳转同一套口径：`read.php?pid=&to=1` 换算真实页码
 * （快照页码不可靠），落 `#P<pid>` 锚点；跳转后关掉弹窗，否则新页面被盖住。
 */
async function goToReply(pid: number) {
  if (!Number.isFinite(pid) || pid <= 0) return
  try {
    const loc = await fetchReplyLocation(pid)
    store.close()
    await router.push({
      name: 'topic-read',
      params: { tid: String(loc.tid || 0) },
      query: { page: String(loc.page) },
      hash: `#P${loc.pid || pid}`,
    })
  } catch {
    const reason = await explainInvisibleReply(pid)
    ElMessage.warning(floorLocationFailureText(reason))
  }
}
</script>

<template>
  <el-dialog v-model="visible" class="pid-peek-dialog" title="回复内容" width="760px" top="6vh" append-to-body>
    <div ref="bodyRef" class="pid-peek-body">
      <div v-if="!accounts.active" class="pid-peek-note">请先在右上角导入账号 Cookie 后查看回复内容</div>
      <div v-for="b in store.blocks" :key="b.key" class="pid-block" :data-key="b.key">
        <div class="pid-block-head">
          <span class="pid-block-author">{{ authorOf(b) }}</span>
          <span v-if="groupOf(b)" class="pid-block-group">{{ groupOf(b) }}</span>
          <span v-if="b.reply?.postdate" class="pid-block-time">{{ b.reply.postdate }}</span>
          <span v-if="b.subject" class="pid-block-subject" :title="b.subject">{{ b.subject }}</span>
          <button
            type="button"
            class="pid-block-pid"
            :title="`在主题中定位该楼（to=1）pid ${b.pid}`"
            @click="goToReply(b.pid)"
          >
            pid {{ b.pid }}
          </button>
        </div>
        <div v-if="b.loading" class="pid-block-loading">加载中…</div>
        <div v-else-if="b.error" class="pid-block-error">
          <el-alert :title="b.error" type="error" :closable="false" show-icon />
          <el-button size="small" @click="store.retry(b.key)">重试</el-button>
          <!-- 取不到回复时，服务端的原因（只读 prepare 问出来的，见 api/replyDiagnosis） -->
          <div v-if="b.reason" class="pid-block-reason">
            可能原因：{{ b.reason.message }}
            <span v-if="b.reason.privilegeFid" class="pid-block-privilege">
              （该版面需额外权限，fid {{ b.reason.privilegeFid }}）
            </span>
          </div>
        </div>
        <template v-else>
          <BbsCodeRender
            v-if="b.reply?.content"
            class="pid-block-html"
            :bbcode="b.reply.content"
            :author-id="b.reply.authorid"
            :topic-id="b.reply.tid || b.tid || 0"
            :post-id="b.reply.pid || b.pid"
            :pid-plus="(pid: number) => onPlus(b, pid)"
          />
          <div v-else class="pid-block-empty">（该回复没有正文）</div>
        </template>
      </div>
    </div>
  </el-dialog>
</template>

<style scoped>
.pid-peek-body {
  max-height: 70vh;
  overflow-y: auto;
  padding-right: 4px;
}
.pid-peek-note {
  font-size: 13px;
  color: var(--nga-txt2);
}
.pid-block {
  border: 1px solid var(--nga-border1);
  border-radius: 4px;
  padding: 8px 10px;
  margin-bottom: 8px;
  background: var(--nga-bg1);
}
.pid-block-head {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 6px;
  font-size: 12px;
  color: var(--nga-txt2);
}
.pid-block-author {
  font-weight: 600;
  color: var(--nga-txt1);
}
.pid-block-subject {
  max-width: 320px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--nga-color-primary);
}
/* pid 是可点的：点了按 to=1 定位跳转到该楼 */
.pid-block-pid {
  margin-left: auto;
  padding: 0;
  font-family: monospace;
  font-size: 12px;
  color: var(--nga-color-link, #80c0c0);
  background: none;
  border: none;
  border-bottom: 1px dashed currentColor;
  cursor: pointer;
  opacity: 0.85;
}
.pid-block-pid:hover {
  color: var(--nga-color-primary);
  opacity: 1;
}
.pid-block-loading,
.pid-block-empty {
  font-size: 13px;
  color: var(--nga-txt2);
}
.pid-block-error {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.pid-block-error :deep(.el-alert) {
  flex: 1;
}
/* 诊断出的原因：独占一行，弱化显示（是补充说明，不是新的报错） */
.pid-block-reason {
  flex-basis: 100%;
  font-size: 12px;
  color: var(--nga-txt2);
}
.pid-block-privilege {
  opacity: 0.75;
}
</style>
