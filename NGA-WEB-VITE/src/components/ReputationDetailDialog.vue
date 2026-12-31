<script setup lang="ts">
/**
 * 用户全部声望明细弹窗。
 *
 * 数据源是主题详情 `__U[uid].reputation` 原始逗号串（`种类id_值`），
 * 种类名称取本地缓存的 `__U.__REPUTATIONS` 全外层键映射；缺失显示「声望种类 #ID」，
 * `***` 值显示「未公开」。每个种类下方缩进展示关联版面入口（可点击跳转）。
 */
import { computed, ref, watch } from 'vue'
import { fetchUcpUsername } from '@/api/user'
import {
  derivedReputationUid,
  ensureForumReputationCacheReady,
  getForumsByReputationKind,
  type ForumReputationForumRef,
} from '@/utils/forumPrivilege'
import { forumRouteOf } from '@/utils/forumLink'
import {
  parseReputationString,
  reputationKindLabel,
  reputationKindName,
  reputationValueText,
} from '@/utils/reputation'

const props = defineProps<{
  modelValue: boolean
  username: string
  /** `__U[uid].reputation` 原始串 */
  reputation: string
}>()
const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>()

/** 负 kind 的 uid 派生个人声望名：打开弹窗时按 uid 查用户名拼回（不入缓存）。 */
const derivedUsernames = ref<Record<number, string>>({})
const forumCacheReady = ref(false)
let resolveSeq = 0

async function resolveDerivedUsernames() {
  const seq = ++resolveSeq
  const kinds = parseReputationString(props.reputation)
    .map((entry) => entry.kind)
    .filter((kind) => derivedReputationUid(kind) !== undefined && !reputationKindName(kind))
  const next: Record<number, string> = {}
  for (const kind of Array.from(new Set(kinds))) {
    const uid = derivedReputationUid(kind)
    if (uid === undefined) continue
    const uname = await fetchUcpUsername(uid)
    if (uname) next[kind] = uname
  }
  if (seq === resolveSeq) derivedUsernames.value = next
}

watch(
  () => [props.modelValue, props.reputation] as const,
  ([visible]) => {
    if (!visible) {
      resolveSeq++
      derivedUsernames.value = {}
      forumCacheReady.value = false
      return
    }
    void resolveDerivedUsernames()
    forumCacheReady.value = false
    void ensureForumReputationCacheReady().finally(() => {
      forumCacheReady.value = true
    })
  },
  { immediate: true },
)

const rows = computed(() => {
  // 读取 forumCacheReady 作为依赖：覆盖层缓存加载完成后重新计算关联版面。
  void forumCacheReady.value
  return parseReputationString(props.reputation).map((entry) => ({
    kind: entry.kind,
    label: reputationKindLabel(
      entry.kind,
      reputationKindName(entry.kind),
      derivedUsernames.value[entry.kind],
    ),
    value: reputationValueText(entry.value),
    forums: getForumsByReputationKind(entry.kind) as ForumReputationForumRef[],
  }))
})
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="`${username} 的声望`"
    width="440px"
    append-to-body
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div v-if="rows.length" class="rep-list">
      <div v-for="row in rows" :key="row.kind" class="rep-item">
        <div class="rep-row">
          <span class="rep-label">{{ row.label }}</span>
          <span class="rep-value">{{ row.value }}</span>
        </div>
        <div v-if="row.forums.length" class="rep-forums">
          <span class="rep-forums-label">相关版面：</span>
          <span class="rep-forums-links">
            <router-link
              v-for="forum in row.forums"
              :key="forum.fid"
              class="rep-forum-link"
              :to="forumRouteOf({ fid: forum.fid })"
              :title="`前往版面：${forum.name}`"
              @click="emit('update:modelValue', false)"
            >{{ forum.name }}</router-link>
          </span>
        </div>
      </div>
    </div>
    <div v-else class="rep-empty muted">暂无声望数据</div>
  </el-dialog>
</template>

<style scoped>
.rep-list {
  display: flex;
  flex-direction: column;
  max-height: 52vh;
  overflow: auto;
}
.rep-item {
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.rep-item:last-child {
  border-bottom: 0;
}
.rep-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 16px;
  padding: 7px 2px;
  font-size: 13px;
}
.rep-label {
  color: var(--nga-txt1, #f0edf2);
  word-break: break-all;
}
.rep-value {
  flex-shrink: 0;
  font-variant-numeric: tabular-nums;
  color: var(--nga-txt1, #f0edf2);
}
.rep-forums {
  display: flex;
  align-items: flex-start;
  gap: 4px;
  padding: 0 2px 8px 16px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}
.rep-forums-label {
  flex-shrink: 0;
  line-height: 1.5;
}
.rep-forums-links {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: 4px 10px;
  min-width: 0;
  line-height: 1.5;
}
.rep-forum-link {
  color: var(--el-color-primary);
  text-decoration: none;
  word-break: break-all;
}
.rep-forum-link:hover {
  text-decoration: underline;
}
.rep-empty {
  padding: 12px 0;
  text-align: center;
}
</style>
