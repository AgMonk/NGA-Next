<script setup lang="ts">
/**
 * 楼层编辑历史（5.12）
 *
 * 契约：`fetchEditHistory` / `fetchEditVersion`（`api/topicRead.ts`，TopicReadApi.md §12）。
 *
 * **权限**：服务端只允许作者本人或版主查询，他人楼层返回空列表（`[实测]` 2026-12-10：
 * 查他人 pid 得到 `data["0"]={}`，不报错）。因此入口只在「本人楼层」出现，
 * 避免用户点开一个永远空的弹窗。
 */
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { fetchEditHistory, fetchEditVersion, type EditHistoryEntry } from '@/api/topicRead'
import { fmtUnixTime } from '@/utils/format'
import BbsCodeRender from '@/components/BbsCodeRender.vue'

const props = defineProps<{
  modelValue: boolean
  tid: number
  /** 回复 pid；主楼传 0 */
  pid: number
  /** 楼层号（展示用） */
  lou?: number
}>()
const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>()

const loading = ref(false)
const errorText = ref('')
const list = ref<EditHistoryEntry[]>([])
const active = ref<EditHistoryEntry>()
const versionLoading = ref(false)
const versionText = ref('')

const title = computed(() => `编辑历史${props.lou !== undefined ? `（${props.lou} 楼）` : ''}`)

async function load() {
  loading.value = true
  errorText.value = ''
  list.value = []
  active.value = undefined
  versionText.value = ''
  try {
    list.value = await fetchEditHistory({ tid: props.tid, pid: props.pid })
    // 打开即预览最新一版，省掉「列表有内容但右侧空白」的一步
    if (list.value.length) void openVersion(list.value[0])
  } catch (e) {
    errorText.value = e instanceof Error ? e.message : String(e)
  } finally {
    loading.value = false
  }
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) void load()
  },
)

async function openVersion(entry: EditHistoryEntry) {
  active.value = entry
  versionLoading.value = true
  versionText.value = ''
  try {
    const v = await fetchEditVersion({
      tid: props.tid,
      pid: props.pid,
      backupId: entry.backupId,
    })
    versionText.value = v.content
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    versionLoading.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="title"
    width="820px"
    top="6vh"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-alert v-if="errorText" type="warning" :title="errorText" show-icon :closable="false" />
    <div v-loading="loading" class="wrap">
      <div class="list">
        <div v-if="!loading && !errorText && !list.length" class="empty">
          没有编辑历史（发布后 5 分钟内的编辑不产生备份）
        </div>
        <button
          v-for="(e, i) in list"
          :key="e.backupId"
          type="button"
          class="item"
          :class="{ active: active?.backupId === e.backupId }"
          @click="openVersion(e)"
        >
          <span class="idx">{{ list.length - i }}</span>
          <span class="time">{{ fmtUnixTime(e.time) }}</span>
        </button>
      </div>
      <div class="view">
        <div v-if="!active" class="empty">选择左侧版本查看当时的正文</div>
        <div v-else v-loading="versionLoading" class="content">
          <BbsCodeRender v-if="versionText" :bbcode="versionText" />
          <span v-else-if="!versionLoading" class="empty">该版本没有可展示的正文</span>
        </div>
      </div>
    </div>
  </el-dialog>
</template>

<style scoped>
.wrap {
  display: flex;
  gap: 12px;
  min-height: 240px;
}
.list {
  width: 150px;
  flex-shrink: 0;
  border-right: 1px solid var(--nga-border1);
  padding-right: 8px;
  max-height: 60vh;
  overflow: auto;
}
.item {
  display: flex;
  gap: 8px;
  align-items: center;
  width: 100%;
  text-align: left;
  background: none;
  border: 0;
  padding: 6px 8px;
  border-radius: 4px;
  cursor: pointer;
  color: var(--nga-txt1);
  font-size: 12px;
}
.item:hover {
  background: var(--nga-bg1);
}
.item.active {
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
}
.idx {
  width: 18px;
  height: 18px;
  line-height: 18px;
  text-align: center;
  border-radius: 50%;
  background: var(--nga-bg2);
  font-size: 11px;
  flex-shrink: 0;
}
.view {
  flex: 1;
  min-width: 0;
  max-height: 60vh;
  overflow: auto;
}
.content {
  min-height: 120px;
}
.empty {
  color: var(--nga-txt2);
  font-size: 12px;
  padding: 8px;
}
</style>
