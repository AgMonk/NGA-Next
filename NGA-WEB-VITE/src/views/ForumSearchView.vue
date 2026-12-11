<script setup lang="ts">
/**
 * 版面搜索页（ForumApi.md §1 search：forum.php?key=&__output=11）
 *
 * 「全部版面列表」说明：官方全量版面树为页面内联数据（__ALL_FORUM_DATA），
 * 无独立 JSON 接口（实测 index.php/forum.php 均 NOT FOUND）；本页以搜索覆盖
 * 版面入口需求，结果含父版面分类。
 *
 * 关键字与结果的状态设计：
 * - 关键字落在 URL query（`/forum-search?key=菠菜`）：**搜索动作用 push**，
 *   从结果点进版面再后退时 query.key 还在历史里，逐级后退可回到之前的每个关键字；
 * - 结果按关键字缓存**在模块级 Map 里**（SPA 会话内存）：后退/重进命中缓存直接展示，
 *   不重复打接口；空结果也缓存（结果就是空），错误不缓存（可重试）。
 *   页面刷新（F5）后内存缓存自然失效，会按 query.key 重新请求一次。
 */
import { onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { searchForums, type ForumSearchItem } from '@/api/forum'
import { NgaApiError, NgaRateLimitError } from '@/api/http'
import { useAccountsStore } from '@/stores/accounts'
import { forumRouteOf } from '@/utils/forumLink'
import ForumIcon from '@/components/ForumIcon.vue'

const route = useRoute()
const router = useRouter()
const accounts = useAccountsStore()

const keyword = ref('')
const results = ref<ForumSearchItem[]>([])
const searching = ref(false)
const errorText = ref('')
const searched = ref(false)

/** 内存缓存：key → 搜索结果（模块级，路由切换不丢；F5 失效） */
const resultCache = new Map<string, ForumSearchItem[]>()
const CACHE_MAX = 20

function trimCache() {
  while (resultCache.size > CACHE_MAX) {
    const oldest = resultCache.keys().next().value
    if (oldest === undefined) break
    resultCache.delete(oldest)
  }
}

/** 当前 URL 上的关键字（query 可能是数组形态，只取字符串） */
function currentKey(): string {
  const raw = route.query.key
  return typeof raw === 'string' ? raw.trim() : ''
}

/**
 * 按 URL query 恢复/加载：缓存命中直接展示，未命中才请求。
 *
 * 请求返回时若 URL 已经换了关键字（用户快速连续搜索），丢弃旧响应不写入。
 */
async function loadFromQuery() {
  const key = currentKey()
  keyword.value = key
  if (!key) {
    results.value = []
    searched.value = false
    searching.value = false
    errorText.value = ''
    return
  }
  const cached = resultCache.get(key)
  if (cached) {
    results.value = cached
    searched.value = true
    searching.value = false
    errorText.value = ''
    return
  }
  if (!accounts.active) {
    results.value = []
    searched.value = true
    searching.value = false
    errorText.value = '请先在右上角导入账号 Cookie'
    return
  }
  searching.value = true
  searched.value = true
  errorText.value = ''
  try {
    const items = await searchForums(key)
    resultCache.set(key, items)
    trimCache()
    if (currentKey() === key) results.value = items
  } catch (e) {
    if (currentKey() === key) {
      results.value = []
      if (e instanceof NgaRateLimitError) errorText.value = e.message
      else if (e instanceof NgaApiError) errorText.value = `搜索失败：${e.message}`
      else errorText.value = `搜索失败：${String(e)}`
    }
  } finally {
    searching.value = false
  }
}

/**
 * 执行搜索：把关键字写进 URL（push，保留历史以便后退恢复）。
 *
 * URL 已是该关键字时 push 不会触发 watch（同词重搜/重复回车），手动走一次加载；
 * 缓存命中时直接展示缓存，不再打接口。
 */
function doSearch() {
  const key = keyword.value.trim()
  if (!key) return
  if (currentKey() === key) {
    void loadFromQuery()
    return
  }
  void router.push({ query: { key } })
}

watch(() => route.query.key, () => void loadFromQuery())
onMounted(() => void loadFromQuery())

/**
 * 合集条目 `fid`=父版面 id、`stid`=合集 id（实测 2026-12-09），必须走独立 stid 路由，
 * 否则 thread.php 报「56:版面ID<stid>不存在」——模板里 `router-link :to="forumRouteOf(f)"` 直接复用。
 */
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
<router-link
        v-for="f in results"
        :key="`${f.fid ?? ''}-${f.stid ?? ''}`"
        custom
        :to="forumRouteOf(f)"
        v-slot="{ navigate }"
      >
        <div class="result-item" @click="navigate">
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
      </router-link>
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
