<script setup lang="ts">
/**
 * 主题/回复搜索表单（与 TopicSearchDialog / TopicSearchView 共用）
 *
 * 范围二选一：
 * - 多选版面（fid，最多 5 个）：来自当前版面/子版面参数或「添加版面」弹窗；
 * - 单选合集（stid，独占）：选中后版面不可再选，且两者不会同时下发。
 *
 * 契约见 src/api/search.ts 与 NGA-WEB-API/documents/TopicListApi.md §3.1。
 */
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { searchForums, type ForumSearchItem } from '@/api/forum'
import {
  hasScope,
  normalizeSearchType,
  type SearchScopeOption,
  type TopicSearchParams,
  type TopicSearchScope,
  type TopicSearchType,
} from '@/api/search'

const props = defineProps<{
  initial?: TopicSearchParams
  options?: SearchScopeOption[]
  submitting?: boolean
}>()
const emit = defineEmits<{ (e: 'submit', params: TopicSearchParams): void }>()

const MAX_FIDS = 5

const keyword = ref('')
const type = ref<TopicSearchType>('title')
const recommend = ref(false)
const fids = ref<string[]>([])
const stid = ref('')
/** 手动从版面搜索加入的候选项（保留名称，便于回显） */
const manualOptions = ref<SearchScopeOption[]>([])

function applyInitial(p: TopicSearchParams | undefined) {
  if (!p) return
  keyword.value = p.key
  type.value = normalizeSearchType(p.type)
  recommend.value = p.type !== 'reply' && p.recommend
  stid.value = p.scope.stid ?? ''
  fids.value = p.scope.stid ? [] : [...p.scope.fids]
}
/**
 * 只按搜索条件签名重置：父组件的版面名/子版面列表异步到位会让 initial 对象换新引用，
 * 若直接 watch 对象会在用户填写过程中把输入清空。
 */
watch(
  () => {
    const p = props.initial
    if (!p) return ''
    return `${p.key}|${p.type}|${p.recommend ? '1' : '0'}|${p.scope.stid ?? ''}|${p.scope.fids.join(',')}`
  },
  () => applyInitial(props.initial),
  { immediate: true },
)

const options = computed(() => {
  const out: SearchScopeOption[] = []
  for (const o of [...(props.options ?? []), ...manualOptions.value]) {
    if (!out.some((x) => x.id === o.id && x.kind === o.kind)) out.push(o)
  }
  return out
})

const canSubmit = computed(
  () => !!keyword.value.trim() && hasScope({ fids: fids.value, stid: stid.value }),
)

function toggleForum(id: string, checked: unknown) {
  if (stid.value) return
  if (checked) {
    if (fids.value.length >= MAX_FIDS) {
      ElMessage.warning(`最多选择 ${MAX_FIDS} 个版面`)
      return
    }
    if (!fids.value.includes(id)) fids.value = [...fids.value, id]
  } else {
    fids.value = fids.value.filter((x) => x !== id)
  }
}

function toggleSet(id: string, checked: unknown) {
  if (checked) {
    stid.value = id
    fids.value = []
  } else if (stid.value === id) {
    stid.value = ''
  }
}

function submit() {
  if (!canSubmit.value) {
    ElMessage.warning('请输入关键词，并至少选择一个搜索版面或合集')
    return
  }
  const scope: TopicSearchScope = stid.value ? { stid: stid.value, fids: [] } : { fids: [...fids.value] }
  emit('submit', {
    key: keyword.value.trim(),
    type: type.value,
    recommend: type.value !== 'reply' && recommend.value,
    scope,
  })
}

/* ---------- 复用版面搜索：手动添加范围 ---------- */
const pickerVisible = ref(false)
const pickerKeyword = ref('')
const pickerResults = ref<ForumSearchItem[]>([])
const pickerSearching = ref(false)
const pickerSearched = ref(false)

async function doPickerSearch() {
  const k = pickerKeyword.value.trim()
  if (!k) return
  pickerSearching.value = true
  pickerSearched.value = true
  try {
    pickerResults.value = await searchForums(k)
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    pickerSearching.value = false
  }
}

function isPicked(item: ForumSearchItem): boolean {
  return item.stid ? stid.value === String(item.stid) : fids.value.includes(String(item.fid))
}

function pick(item: ForumSearchItem) {
  if (item.stid) {
    const id = String(item.stid)
    toggleSet(id, stid.value !== id)
    if (!manualOptions.value.some((o) => o.kind === 'set' && o.id === id)) {
      manualOptions.value.push({ id, name: item.name, kind: 'set' })
    }
  } else if (item.fid !== undefined && item.fid !== null) {
    const id = String(item.fid)
    toggleForum(id, !fids.value.includes(id))
    if (!manualOptions.value.some((o) => o.kind === 'forum' && o.id === id)) {
      manualOptions.value.push({ id, name: item.name, kind: 'forum' })
    }
  }
}
</script>

<template>
  <div class="topic-search-form">
    <el-form label-position="top" @submit.prevent="submit">
      <el-form-item label="关键词">
        <el-input
          v-model="keyword"
          placeholder="输入搜索关键词"
          clearable
          @keyup.enter="submit"
        />
      </el-form-item>

      <el-form-item label="搜索类型">
        <el-radio-group v-model="type">
          <el-radio-button value="title">标题</el-radio-button>
          <el-radio-button value="content">正文（标题+正文）</el-radio-button>
          <el-radio-button value="reply">回复</el-radio-button>
        </el-radio-group>
      </el-form-item>

      <el-form-item v-if="type !== 'reply'" label="仅精华主题">
        <el-switch v-model="recommend" />
      </el-form-item>

      <el-form-item label="搜索范围">
        <div class="scope-box">
          <div v-if="options.length" class="scope-list">
            <div v-for="o in options" :key="`${o.kind}:${o.id}`" class="scope-row">
              <el-checkbox
                v-if="o.kind === 'forum'"
                :model-value="fids.includes(o.id)"
                :disabled="!!stid"
                @change="(v: unknown) => toggleForum(o.id, v)"
              >
                {{ o.name }} <span v-if="o.fromFavor" class="tag-favor">收藏</span>
                <span class="scope-id">fid {{ o.id }}</span>
              </el-checkbox>
              <el-checkbox
                v-else
                :model-value="stid === o.id"
                @change="(v: unknown) => toggleSet(o.id, v)"
              >
                {{ o.name }} <span class="tag-set">合集</span>
                <span v-if="o.fromFavor" class="tag-favor">收藏</span>
                <span class="scope-id">stid {{ o.id }}</span>
              </el-checkbox>
            </div>
          </div>
          <div v-else class="scope-empty">尚未选择范围，可用下方「添加版面」搜索并添加</div>
          <div class="scope-actions">
            <el-button size="small" :disabled="!!stid || fids.length >= MAX_FIDS" @click="pickerVisible = true">
              添加版面
            </el-button>
            <span class="scope-count">
              已选 {{ stid ? '合集 1 个（独占）' : `${fids.length} 个版面（最多 ${MAX_FIDS}）` }}
            </span>
          </div>
          <div v-if="!hasScope({ fids, stid })" class="scope-warn">请至少选择一个搜索版面或合集</div>
        </div>
      </el-form-item>

      <el-form-item>
        <el-button type="primary" :loading="submitting" :disabled="!canSubmit" @click="submit">
          搜索
        </el-button>
      </el-form-item>
    </el-form>

    <el-dialog v-model="pickerVisible" title="添加搜索版面/合集" width="560px">
      <el-input
        v-model="pickerKeyword"
        placeholder="输入版面名关键词，如：NGA / 炉石 / 少女前线"
        clearable
        @keyup.enter="doPickerSearch"
      >
        <template #append>
          <el-button :loading="pickerSearching" @click="doPickerSearch">搜索</el-button>
        </template>
      </el-input>
      <div class="picker-results">
        <div
          v-for="f in pickerResults"
          :key="`${f.stid ? 't' : 'f'}${f.stid ?? f.fid}`"
          class="picker-row"
          :class="{ picked: isPicked(f) }"
          @click="pick(f)"
        >
          <span class="picker-name">{{ f.name }}</span>
          <span v-if="f.stid" class="tag-set">合集</span>
          <span class="scope-id">{{ f.stid ? `stid ${f.stid}` : `fid ${f.fid}` }}</span>
        </div>
        <el-empty v-if="pickerSearched && !pickerResults.length && !pickerSearching" description="无匹配版面" />
      </div>
      <template #footer>
        <el-button type="primary" @click="pickerVisible = false">完成</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.topic-search-form {
  max-width: 760px;
}
.scope-box {
  width: 100%;
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  padding: 10px 12px;
}
.scope-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 18px;
  max-height: 180px;
  overflow-y: auto;
}
.scope-row {
  min-width: 180px;
}
.scope-empty,
.scope-warn {
  color: var(--nga-txt2);
  font-size: 12px;
}
.scope-warn {
  color: var(--nga-color-danger);
  margin-top: 6px;
}
.scope-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 10px;
  border-top: 1px solid var(--nga-border1);
  padding-top: 8px;
}
.scope-count {
  font-size: 12px;
  color: var(--nga-txt2);
}
.scope-id {
  font-size: 11px;
  color: var(--nga-txt2);
  margin-left: 4px;
}
.tag-set {
  font-size: 11px;
  border: 1px solid var(--nga-color-primary);
  color: var(--nga-color-primary);
  border-radius: 3px;
  padding: 0 4px;
  margin-left: 4px;
}
.tag-favor {
  font-size: 11px;
  border: 1px solid var(--nga-txt2);
  color: var(--nga-txt2);
  border-radius: 3px;
  padding: 0 4px;
  margin-left: 4px;
}
.picker-results {
  margin-top: 12px;
  max-height: 320px;
  overflow-y: auto;
}
.picker-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 8px;
  border-bottom: 1px solid var(--nga-border1);
  cursor: pointer;
}
.picker-row:hover {
  background: var(--nga-bg2);
}
.picker-row.picked {
  color: var(--nga-color-primary);
}
.picker-name {
  flex: 1;
  min-width: 0;
}
</style>
