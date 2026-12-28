<script setup lang="ts">
/**
 * 被屏蔽内容的占位条
 *
 * 只负责展示与触发事件：命中原因文案 + 「展开」（一次性豁免）+ 「规则」跳设置。
 * 列表行与楼层共用，楼层形态会显示楼层号，保证 lou 连续可核对。
 */
import { computed } from 'vue'
import { describeHits, type BlockHit } from '@/utils/blockMatch'

const props = withDefaults(
  defineProps<{
    hits: BlockHit[]
    /** 楼层号（列表行不传） */
    lou?: number
    /** 主题标题（仅「按作者屏蔽」时展示：标题本身没泄露关键词） */
    subject?: string
    kind?: 'topic' | 'floor'
  }>(),
  { kind: 'floor', lou: undefined, subject: undefined },
)

const emit = defineEmits<{
  (e: 'expand'): void
  (e: 'edit-rules'): void
}>()

const reason = computed(() => describeHits(props.hits))
/** 只在命中原因与标题无关时显示标题，避免把关键词语境又露出来 */
const showSubject = computed(() => !!props.subject && props.hits.every((h) => h.kind === 'user'))
</script>

<template>
  <div class="blocked-item" :class="`is-${kind}`">
    <div class="blocked-head">
      <span v-if="lou != null" class="blocked-lou">#{{ lou }}</span>
      <span class="blocked-tag">已屏蔽</span>
      <span v-if="showSubject" class="blocked-subject">{{ subject }}</span>
      <span class="blocked-reason">{{ reason }}</span>
      <span class="blocked-actions">
        <el-button link type="primary" size="small" @click="emit('expand')">展开</el-button>
        <el-button link size="small" @click="emit('edit-rules')">规则</el-button>
      </span>
    </div>
  </div>
</template>

<style scoped>
.blocked-item {
  border: 1px dashed var(--nga-border2, var(--el-border-color));
  border-radius: 4px;
  background: var(--el-fill-color-lighter);
  color: var(--nga-txt2, var(--el-text-color-secondary));
  font-size: 13px;
  padding: 8px 10px;
  margin: 6px 0;
}
.blocked-item.is-topic {
  padding: 4px 8px;
  margin: 0;
  border: none;
  background: transparent;
}
.blocked-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.blocked-lou {
  font-weight: 600;
  color: var(--nga-txt1, var(--el-text-color-regular));
}
.blocked-tag {
  font-size: 11px;
  padding: 0 4px;
  border-radius: 3px;
  border: 1px solid var(--nga-border2, var(--el-border-color));
  color: var(--nga-txt2, var(--el-text-color-secondary));
  flex-shrink: 0;
}
.blocked-reason {
  min-width: 0;
}
.blocked-subject {
  max-width: 46em;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--nga-txt1, var(--el-text-color-regular));
}
.blocked-actions {
  margin-left: auto;
  flex-shrink: 0;
}
</style>
