<script setup lang="ts">
/**
 * 版面搜索页（ForumApi.md §1 search：forum.php?key=&__output=11）
 *
 * 「全部版面列表」说明：官方全量版面树为页面内联数据（__ALL_FORUM_DATA），
 * 无独立 JSON 接口（实测 index.php/forum.php 均 NOT FOUND）；本页以搜索覆盖
 * 版面入口需求，结果含父版面分类。
 */
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { searchForums, type ForumSearchItem } from '@/api/forum'
import { NgaApiError, NgaRateLimitError } from '@/api/http'
import { useAccountsStore } from '@/stores/accounts'
import { forumRouteOf } from '@/utils/forumLink'
import ForumIcon from '@/components/ForumIcon.vue'

const router = useRouter()
const accounts = useAccountsStore()

const keyword = ref('')
const results = ref<ForumSearchItem[]>([])
const searching = ref(false)
const errorText = ref('')
const searched = ref(false)

async function doSearch() {
  const k = keyword.value.trim()
  if (!k) return
  if (!accounts.active) {
    errorText.value = '请先在右上角导入账号 Cookie'
    return
  }
  searching.value = true
  errorText.value = ''
  searched.value = true
  try {
    results.value = await searchForums(k)
  } catch (e) {
    if (e instanceof NgaRateLimitError) errorText.value = e.message
    else if (e instanceof NgaApiError) errorText.value = `搜索失败：${e.message}`
    else errorText.value = `搜索失败：${String(e)}`
  } finally {
    searching.value = false
  }
}

/**
 * 打开主题列表。
 *
 * 合集条目 `fid`=父版面 id、`stid`=合集 id（实测 2026-12-09），
 * 必须走独立的 stid 路由，否则 thread.php 报「56:版面ID<stid>不存在」。
 */
function openForum(f: ForumSearchItem) {
  router.push(forumRouteOf(f))
}
</script>

<template>
  <div v-loading="searching" class="forum-search">
    <div class="search-bar">
      <el-input
        v-model="keyword"
        placeholder="输入版面名关键词，如：NGA / 炉石 / 少女前线"
        clearable
        @keyup.enter="doSearch"
      >
        <template #append>
          <el-button @click="doSearch">搜索</el-button>
        </template>
      </el-input>
    </div>

    <el-alert v-if="errorText" type="warning" :title="errorText" show-icon :closable="false" />

    <el-empty v-else-if="searched && results.length === 0 && !searching" description="无匹配版面" />

    <div v-else-if="results.length" class="result-list">
      <div v-for="f in results" :key="`${f.fid ?? ''}-${f.stid ?? ''}`" class="result-item" @click="openForum(f)">
        <!-- 合集条目的 fid 是父版面 id，图标取父版面 -->
        <ForumIcon :fid="f.fid ?? f.stid ?? 0" />
        <div class="result-main">
          <div class="result-name">
            {{ f.name }}
            <span v-if="f.stid" class="tag-collection">合集</span>
          </div>
          <div v-if="f.parent?.name" class="result-parent">分类：{{ f.parent.name }}</div>
          <div v-if="f.descrip" class="result-desc">{{ f.descrip }}</div>
        </div>
        <span class="result-fid">fid {{ f.fid }}</span>
      </div>
    </div>

    <el-empty v-else-if="!searched" description="输入关键词搜索版面" />
  </div>
</template>

<style scoped>
.forum-search {
  min-height: 200px;
}
.search-bar {
  margin-bottom: 16px;
  max-width: 560px;
}
.result-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.result-item {
  display: flex;
  align-items: center;
  gap: 10px;
  background: var(--nga-bg1);
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  padding: 10px 14px;
  cursor: pointer;
  transition: border-color 0.15s, background 0.15s;
}
.result-item:hover {
  border-color: var(--nga-color-primary);
  background: var(--nga-bg2);
}
.result-main {
  flex: 1;
  min-width: 0;
}
.result-name {
  color: var(--nga-txt0);
  font-size: 14px;
  font-weight: 600;
}
.tag-collection {
  margin-left: 6px;
  font-size: 12px;
  color: var(--nga-color-primary);
  border: 1px solid var(--nga-color-primary);
  border-radius: 3px;
  padding: 0 4px;
}
.result-parent {
  margin-top: 2px;
  font-size: 12px;
  color: var(--nga-color-link);
}
.result-desc {
  margin-top: 2px;
  font-size: 12px;
  color: var(--nga-txt2);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.result-fid {
  font-size: 12px;
  color: var(--nga-txt2);
}
@media (max-width: 768px) {
  .search-bar {
    max-width: 100%;
  }
}
</style>
