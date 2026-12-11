<script setup lang="ts">
/**
 * 全部版面页（ResourceApi.md §1 indexForums）
 *
 * 数据源：/static/res/proxy/cache_attach/bbs_index_data.js（img4 域，经 nginx /static/res/）。
 * 分类 → 子分组 → 版面/合集条目（bit&16=合集）。搜索框本地过滤。
 * 数据内存缓存（forumsIndex store），刷新按钮强制重拉。
 */
import { computed, onMounted, ref } from 'vue'

import { flattenEntries, type ForumEntry, type ForumGroup } from '@/api/resource'
import { useForumsIndexStore } from '@/stores/forumsIndex'
import { forumRouteOf, isForumSet } from '@/utils/forumLink'
import ForumIcon from '@/components/ForumIcon.vue'


const store = useForumsIndexStore()

const groups = computed<ForumGroup[]>(() => store.groups)
const keyword = ref('')

function load() {
  void store.fetch()
}

async function refresh() {
  await store.fetch(true)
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

/**
 * 合集条目必须走独立 stid 路由（`fid` 是父版面 id，实测 2026-12-09：
 * thread.php 用 fid=stid 会报「56:版面ID<stid>不存在」），该规则由 `forumRouteOf` 承担，
 * 模板里的 `router-link :to="forumRouteOf(e)"` 直接复用。
 */

onMounted(load)
</script>

<template>
  <div v-loading="store.loading" class="forums-index">
    <div class="search-bar">
      <el-input v-model="keyword" placeholder="过滤版面名 / 备注 / fid" clearable />
      <span class="total">{{ total }} 个版面</span>
      <el-button size="small" :disabled="store.loading" @click="refresh">刷新</el-button>
    </div>

    <el-alert v-if="store.error" type="warning" :title="`加载失败：${store.error}`" show-icon :closable="false" />

    <section v-for="g in filtered" :key="g.id" class="group">
      <h3 class="group-title">{{ g.name || g.id }}</h3>
      <section v-for="s in g.subGroups" :key="s.name" class="subgroup">
        <div class="subgroup-name">{{ s.name || '未分组' }}</div>
        <div class="entry-grid">
<router-link
            v-for="e in s.forums"
            :key="`${e.stid ?? ''}${e.fid ?? ''}`"
            custom
            :to="forumRouteOf(e)"
            v-slot="{ navigate }"
          >
            <div
              class="entry-card"
              :class="{ 'is-set': isForumSet(e) }"
              @click="navigate"
            >
              <!-- 合集条目的 fid 是父版面 id，图标取父版面 -->
              <ForumIcon :fid="e.fid ?? e.stid ?? 0" />
              <div class="entry-main">
                <div class="entry-name">
                  {{ e.name }}
                  <span v-if="isForumSet(e)" class="set-tag">合集</span>
                </div>
                <div v-if="e.info" class="entry-info">{{ e.info }}</div>
              </div>
            </div>
          </router-link>
        </div>
      </section>
    </section>

    <el-empty v-if="!store.loading && !store.error && groups.length === 0" description="暂无数据" />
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
