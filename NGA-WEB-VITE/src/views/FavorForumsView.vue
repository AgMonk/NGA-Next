<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { fetchFavorForums, type FavorForum } from '@/api/forum'
import { NgaApiError, NgaRateLimitError } from '@/api/http'
import { useAccountsStore } from '@/stores/accounts'
import ForumIcon from '@/components/ForumIcon.vue'

const router = useRouter()
const accounts = useAccountsStore()

const groups = ref<FavorForum[][]>([])
const loading = ref(false)
const errorText = ref('')

async function load() {
  if (!accounts.active) {
    errorText.value = '请先在右上角导入账号 Cookie'
    return
  }
  loading.value = true
  errorText.value = ''
  try {
    groups.value = await fetchFavorForums()
  } catch (e) {
    if (e instanceof NgaRateLimitError) errorText.value = e.message
    else if (e instanceof NgaApiError) errorText.value = `加载失败：${e.message}`
    else errorText.value = `加载失败：${String(e)}`
  } finally {
    loading.value = false
  }
}

function openForum(f: FavorForum) {
  router.push({ name: 'topic-list', params: { fid: String(f.stid ?? f.fid) } })
}

// 账号导入/切换后自动重新加载
watch(
  () => accounts.activeUid,
  (uid, old) => {
    if (uid && uid !== old) load()
  },
)

onMounted(load)
</script>

<template>
  <div v-loading="loading" class="favor-forums">
    <el-alert v-if="errorText" type="warning" :title="errorText" show-icon :closable="false" />

    <el-empty
      v-else-if="!loading && groups.every((g) => g.length === 0)"
      description="暂无收藏版面"
    />

    <section v-for="(g, gi) in groups" :key="gi" class="group" v-show="g.length > 0">
      <h3 class="group-title">{{ g.length }} 个版面 · 分组 {{ gi + 1 }}</h3>
      <div class="forum-grid">
        <div v-for="f in g" :key="f.id" class="forum-card" @click="openForum(f)">
          <div class="forum-head">
            <ForumIcon :fid="f.fid" />
            <div class="forum-name">{{ f.name }}</div>
          </div>
          <div class="forum-info" v-if="f.info">{{ f.info }}</div>
          <div class="forum-fid">fid {{ f.fid }}</div>
        </div>
      </div>
    </section>
  </div>
</template>

<style scoped>
.favor-forums {
  min-height: 200px;
}
.group {
  margin-bottom: 24px;
}
.group-title {
  margin: 8px 0 12px;
  font-size: 14px;
  color: var(--nga-txt1);
  border-left: 3px solid var(--nga-color-primary);
  padding-left: 8px;
}
.forum-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
  gap: 12px;
}
.forum-card {
  background: var(--nga-bg1);
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  padding: 14px;
  cursor: pointer;
  transition: border-color 0.15s, background 0.15s;
}
.forum-card:hover {
  border-color: var(--nga-color-primary);
  background: var(--nga-bg2);
}
.forum-head {
  display: flex;
  align-items: center;
  gap: 8px;
}
.forum-name {
  color: var(--nga-txt0);
  font-size: 15px;
  font-weight: 600;
}
.forum-info {
  margin-top: 6px;
  font-size: 12px;
  color: var(--nga-txt1);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.forum-fid {
  margin-top: 6px;
  font-size: 12px;
  color: var(--nga-txt2);
}
@media (max-width: 768px) {
  .forum-grid {
    grid-template-columns: repeat(auto-fill, minmax(140px, 1fr));
  }
}
</style>
