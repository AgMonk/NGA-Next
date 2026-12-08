<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { fetchForumList, type ForumListData, type OrderBy, type TopicRow } from '@/api/topicList'
import { NgaApiError, NgaRateLimitError } from '@/api/http'
import { useAccountsStore } from '@/stores/accounts'
import { fmtRelative } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const accounts = useAccountsStore()

const fid = computed(() => String(route.params.fid ?? ''))
const forumName = ref('')
const topics = ref<TopicRow[]>([])
const total = ref(0)
const page = ref(Number(route.query.page ?? 1) || 1)
const orderBy = ref<OrderBy>((route.query.order_by as OrderBy) || 'postdatedesc')
const loading = ref(false)
const errorText = ref('')

const PAGE_SIZE = 35

async function load() {
  if (!fid.value) return
  if (!accounts.active) {
    errorText.value = '请先在右上角导入账号 Cookie'
    return
  }
  loading.value = true
  errorText.value = ''
  try {
    const data: ForumListData = await fetchForumList(fid.value, page.value, orderBy.value)
    topics.value = data.__T ?? []
    total.value = data.__ROWS ?? 0
    forumName.value = data.__F?.name ?? `fid ${fid.value}`
  } catch (e) {
    if (e instanceof NgaRateLimitError) errorText.value = e.message
    else if (e instanceof NgaApiError) errorText.value = `加载失败：${e.message}`
    else errorText.value = `加载失败：${String(e)}`
  } finally {
    loading.value = false
  }
}

function syncQuery() {
  router.replace({
    query: { page: String(page.value), order_by: orderBy.value },
  })
}

watch([page, orderBy], () => {
  syncQuery()
  load()
})
watch(fid, load)
onMounted(load)
</script>

<template>
  <div v-loading="loading" class="topic-list">
    <div class="toolbar">
      <el-breadcrumb separator="/">
        <el-breadcrumb-item :to="{ name: 'favor-forums' }">收藏版面</el-breadcrumb-item>
        <el-breadcrumb-item>{{ forumName }}</el-breadcrumb-item>
      </el-breadcrumb>
      <div class="spacer" />
      <el-radio-group v-model="orderBy" size="small">
        <el-radio-button value="postdatedesc">发帖时间</el-radio-button>
        <el-radio-button value="lastpostdesc">最后回复</el-radio-button>
      </el-radio-group>
    </div>

    <el-alert v-if="errorText" type="warning" :title="errorText" show-icon :closable="false" />

    <el-table v-else :data="topics" stripe style="width: 100%">
      <el-table-column label="主题" min-width="55%">
        <template #default="{ row }">
          <span class="subject nga-link">{{ row.subject }}</span>
          <span v-if="row.recommend" class="nga-highlight tag">精</span>
          <span v-if="row.jdata" class="tag-collection">合集</span>
        </template>
      </el-table-column>
      <el-table-column label="作者" width="130">
        <template #default="{ row }">
          <span class="author">{{ row.author }}</span>
        </template>
      </el-table-column>
      <el-table-column label="回复" width="70" prop="replies" align="center" />
      <el-table-column label="最后回复" width="150">
        <template #default="{ row }">
          <span class="muted">{{ row.lastposter || '—' }}</span>
          <div class="muted time">{{ fmtRelative(row.lastpost) }}</div>
        </template>
      </el-table-column>
    </el-table>

    <div class="pager">
      <el-pagination
        v-model:current-page="page"
        :page-size="PAGE_SIZE"
        :total="total"
        layout="prev, pager, next, total"
        background
      />
    </div>
  </div>
</template>

<style scoped>
.topic-list {
  min-height: 200px;
}
.toolbar {
  display: flex;
  align-items: center;
  margin-bottom: 12px;
}
.spacer {
  flex: 1;
}
.subject {
  font-size: 14px;
  cursor: pointer;
}
.tag {
  margin-left: 6px;
  font-size: 12px;
  border: 1px solid var(--nga-color-highlight);
  border-radius: 3px;
  padding: 0 4px;
}
.tag-collection {
  margin-left: 6px;
  font-size: 12px;
  color: var(--nga-color-primary);
  border: 1px solid var(--nga-color-primary);
  border-radius: 3px;
  padding: 0 4px;
}
.author {
  color: var(--nga-txt1);
}
.muted {
  color: var(--nga-txt2);
  font-size: 12px;
}
.muted.time {
  margin-top: 2px;
}
.pager {
  display: flex;
  justify-content: center;
  margin-top: 16px;
}
@media (max-width: 768px) {
  .toolbar {
    flex-wrap: wrap;
    gap: 8px;
  }
}
</style>
