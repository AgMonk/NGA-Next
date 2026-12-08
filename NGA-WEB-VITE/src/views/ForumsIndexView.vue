<script setup lang="ts">
/**
 * 全部版面页（ResourceApi.md §1 indexForums）
 *
 * 数据源：/static/res/proxy/cache_attach/bbs_index_data.js（img4 域，经 nginx /static/res/）。
 * 分类 → 子分组 → 版面/合集条目（bit&16=合集）。搜索框本地过滤。
 */
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { fetchIndexForums, flattenEntries, type ForumEntry, type ForumGroup } from '@/api/resource'
import ForumIcon from '@/components/ForumIcon.vue'

const router = useRouter()
const groups = ref<ForumGroup[]>([])
const loading = ref(false)
const errorText = ref('')
const keyword = ref('')

async function load() {
  loading.value = true
  errorText.value = ''
  try {
    groups.value = await fetchIndexForums()
  } catch (e) {
    errorText.value = `加载失败：${e instanceof Error ? e.message : String(e)}`
  } finally {
    loading.value = false
  }
}

const filtered = computed<ForumGroup[]>(() => {
  const k = keyword.value.trim().toLowerCase()
  if (!k) return groups.value
  return groups.value
    .map((g) => ({
      ...g,
      subGroups: g.subGroups
        .map((s) => ({ ...s, forums: s.forums.filter(matchEntry) }))
        .filter((s) => s.forums.length > 0),
    }))
    .filter((g) => g.subGroups.length > 0)

  function matchEntry(e: ForumEntry): boolean {
    return (
      e.name.toLowerCase().includes(k) ||
      (e.nameS ?? '').toLowerCase().includes(k) ||
      (e.info ?? '').toLowerCase().includes(k) ||
      String(e.fid) === k
    )
  }
})

const total = computed(() => flattenEntries(groups.value).length)

function open(e: ForumEntry) {
  router.push({ name: 'topic-list', params: { fid: String(e.stid || e.fid) } })
}

onMounted(load)
</script>

<template>
  <div v-loading="loading" class="forums-index">
    <div class="search-bar">
      <el-input v-model="keyword" placeholder="过滤版面名 / 备注 / fid" clearable />
      <span class="total">{{ total }} 个版面</span>
    </div>

    <el-alert v-if="errorText" type="warning" :title="errorText" show-icon :closable="false" />

    <section v-for="g in filtered" :key="g.id" class="group">
      <h3 class="group-title">{{ g.name || g.id }}</h3>
      <section v-for="s in g.subGroups" :key="s.name" class="subgroup">
        <div class="subgroup-name">{{ s.name || '未分组' }}</div>
        <div class="entry-grid">
          <div
            v-for="e in s.forums"
            :key="`${e.stid ?? ''}${e.fid}`"
            class="entry-card"
            :class="{ 'is-set': !!(e.bit && e.bit & 16) }"
            @click="open(e)"
          >
            <ForumIcon :fid="e.fid" />
            <div class="entry-main">
              <div class="entry-name">
                {{ e.name }}
                <span v-if="e.bit && e.bit & 16" class="set-tag">合集</span>
              </div>
              <div v-if="e.info" class="entry-info">{{ e.info }}</div>
            </div>
          </div>
        </div>
      </section>
    </section>
  </div>
</template>

<style scoped>
.forums-index {
  min-height: 200px;
}
.search-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  max-width: 560px;
  margin-bottom: 16px;
}
.total {
  font-size: 12px;
  color: var(--nga-txt2);
  white-space: nowrap;
}
.group {
  margin-bottom: 20px;
}
.group-title {
  margin: 8px 0 10px;
  font-size: 15px;
  color: var(--nga-color-primary);
  border-left: 3px solid var(--nga-color-primary);
  padding-left: 8px;
}
.subgroup-name {
  margin: 10px 0 8px;
  font-size: 13px;
  color: var(--nga-txt1);
}
.entry-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 10px;
}
.entry-card {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  background: var(--nga-bg1);
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  padding: 10px 12px;
  cursor: pointer;
  transition: border-color 0.15s, background 0.15s;
}
.entry-card:hover {
  border-color: var(--nga-color-primary);
  background: var(--nga-bg2);
}
.entry-card.is-set {
  border-left: 2px solid var(--nga-color-highlight);
}
.entry-main {
  flex: 1;
  min-width: 0;
}
.entry-name {
  color: var(--nga-txt0);
  font-size: 14px;
  font-weight: 600;
}
.set-tag {
  margin-left: 6px;
  font-size: 11px;
  color: var(--nga-color-highlight);
  border: 1px solid var(--nga-color-highlight);
  border-radius: 3px;
  padding: 0 3px;
}
.entry-info {
  margin-top: 3px;
  font-size: 12px;
  color: var(--nga-txt2);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
@media (max-width: 768px) {
  .entry-grid {
    grid-template-columns: repeat(auto-fill, minmax(150px, 1fr));
  }
}
</style>
