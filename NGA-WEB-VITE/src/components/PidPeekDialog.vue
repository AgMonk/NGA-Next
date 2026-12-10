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
import BbsCodeRender from '@/components/BbsCodeRender.vue'
import { usePidPeekStore, type PidPeekBlock } from '@/stores/pidPeek'
import { useAccountsStore } from '@/stores/accounts'

const store = usePidPeekStore()
const accounts = useAccountsStore()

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
          <span class="pid-block-pid">pid {{ b.pid }}</span>
        </div>
        <div v-if="b.loading" class="pid-block-loading">加载中…</div>
        <div v-else-if="b.error" class="pid-block-error">
          <el-alert :title="b.error" type="error" :closable="false" show-icon />
          <el-button size="small" @click="store.retry(b.key)">重试</el-button>
        </div>
        <template v-else>
          <BbsCodeRender
            v-if="b.reply?.content"
            class="pid-block-html"
            :bbcode="b.reply.content"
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
.pid-block-pid {
  margin-left: auto;
  font-family: monospace;
  opacity: 0.75;
}
.pid-block-loading,
.pid-block-empty {
  font-size: 13px;
  color: var(--nga-txt2);
}
.pid-block-error {
  display: flex;
  align-items: center;
  gap: 8px;
}
.pid-block-error :deep(.el-alert) {
  flex: 1;
}
</style>
