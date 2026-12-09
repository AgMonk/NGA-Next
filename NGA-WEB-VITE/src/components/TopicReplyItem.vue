<script setup lang="ts">
/**
 * 楼层条目（主题详情页）
 *
 * 布局为本项目自行设计（计划约定不参考参考项目版式），展示信息对齐参考项目：
 * 楼层号 / 作者（头像、用户组、声望、威望、发帖数、徽章、匿名名）/ 发帖与编辑时间 /
 * 来源客户端 / 赞踩数 / 推荐分 / 回复目标 / 状态徽章 / 附件 / 正文 / 主题内处罚标记。
 * 赞、踩、回复、引用、收藏、举报、道具均为写操作占位（不发请求）。
 */
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import type { ReplyItem, TopicDetail, TopicUser } from '@/api/topicRead'
import { isImageAttach } from '@/api/topicRead'
import { notImplemented } from '@/utils/placeholder'
import { fmtUnixTime } from '@/utils/format'

const props = defineProps<{
  item: ReplyItem
  detail: TopicDetail
}>()

const emit = defineEmits<{
  /** 回复目标跳转（to=1 定位由父组件统一处理） */
  (e: 'jump-pid', pid: number): void
}>()

const router = useRouter()

const user = computed<TopicUser | undefined>(() => props.detail.users[props.item.authorid])
const isAnonymous = computed(() => props.item.authorid < 0)
const displayName = computed(() => {
  if (isAnonymous.value) return props.detail.anonymous[props.item.authorid] ?? '匿名'
  return user.value?.username ?? `UID ${props.item.authorid}`
})
const groupName = computed(() => {
  const u = user.value
  if (!u) return undefined
  const byMap = u.memberid !== undefined ? props.detail.groups[u.memberid] : undefined
  return byMap ?? u.groupName
})
const reputationValue = computed(() => {
  const u = user.value
  const kind = props.detail.reputationKind
  if (!u || kind === undefined) return undefined
  return u.reputation[kind] ?? 0
})
const timeText = computed(() =>
  props.item.postTimestamp ? fmtUnixTime(props.item.postTimestamp) : props.item.postdate ?? '—',
)
const imageAttachs = computed(() => props.item.attachments.filter(isImageAttach))
const fileAttachs = computed(() => props.item.attachments.filter((a) => !isImageAttach(a)))

function goUser() {
  if (isAnonymous.value || !props.item.authorid) return
  void router.push({ name: 'user-center', params: { uid: String(props.item.authorid) } })
}
</script>

<template>
  <div class="reply-item" :class="{ punished: item.punished }">
    <div :id="`P${item.pid || '0'}`" class="anchor" />
    <!-- 左：作者列 -->
    <div class="author-col">
      <template v-if="!isAnonymous && user">
        <el-image v-if="user.avatarUrl" :src="user.avatarUrl" class="avatar" fit="cover" />
        <span class="author-name u-link" @click="goUser">{{ user.username }}</span>
        <span v-if="groupName" class="muted">{{ groupName }}<template v-if="user.memberid">({{ user.memberid }})</template></span>
        <span v-if="reputationValue !== undefined" class="muted">
          {{ detail.reputationName ?? '声望' }} {{ reputationValue }}
        </span>
        <span class="muted">威望 {{ user.prestige }}</span>
        <span v-if="user.postCount" class="muted">发帖 {{ user.postCount }}</span>
        <span v-if="user.medals.length" class="medals">
          <el-tooltip v-for="m in user.medals" :key="m.id" :content="`${m.name}：${m.description}`" placement="top">
            <img :src="m.url" class="medal" :alt="m.name" loading="lazy" />
          </el-tooltip>
        </span>
      </template>
      <template v-else>
        <span class="author-name">{{ displayName }}</span>
        <span class="muted">匿名</span>
      </template>
    </div>

    <!-- 右：内容列 -->
    <div class="body-col">
      <div class="reply-head">
        <span class="lou" :id="`F${item.lou}`">#{{ item.lou }}</span>
        <span v-if="item.punished" class="st-badge warn">主题内被处罚</span>
        <span v-for="b in item.statusBadges" :key="b.key" class="st-badge" :class="b.kind">{{ b.label }}</span>
        <el-tooltip v-if="item.lastEditTime" :content="`最后编辑：${fmtUnixTime(item.lastEditTime)}`" placement="top">
          <span class="muted clickable" @click="notImplemented('编辑历史')">编辑</span>
        </el-tooltip>
        <span class="spacer" />
        <el-tooltip content="回复该楼层（占位）" placement="top">
          <el-button size="small" text type="primary" @click="notImplemented('回复')">回复</el-button>
        </el-tooltip>
        <el-tooltip content="引用该楼层（占位）" placement="top">
          <el-button size="small" text @click="notImplemented('引用')">引用</el-button>
        </el-tooltip>
        <el-tooltip content="收藏该楼层（占位）" placement="top">
          <el-button size="small" text @click="notImplemented('收藏')">收藏</el-button>
        </el-tooltip>
        <el-tooltip content="举报该楼层（占位）" placement="top">
          <el-button size="small" text type="danger" @click="notImplemented('举报')">举报</el-button>
        </el-tooltip>
      </div>

      <div class="reply-meta">
        <span v-if="item.replyTo" class="muted reply-to u-link" @click="emit('jump-pid', item.replyTo)">
          回复 #{{ item.replyTo }}
        </span>
        <span class="muted">{{ timeText }}</span>
        <span v-if="item.fromClient" class="muted client">{{ item.fromClient }}</span>
        <span class="spacer" />
        <span class="votes">
          <el-button size="small" text class="vote-btn" @click="notImplemented('赞')">
            <span class="vote-num" :class="{ active: item.score > 0 }">赞 {{ item.score }}</span>
          </el-button>
          <el-button size="small" text class="vote-btn" @click="notImplemented('踩')">
            <span class="vote-num" :class="{ down: item.score2 > 0 }">踩 {{ item.score2 }}</span>
          </el-button>
          <span v-if="item.recommend > 0" class="muted">推荐 {{ item.recommend }}</span>
        </span>
      </div>

      <h3 v-if="item.subject" class="reply-subject">{{ item.subject }}</h3>

      <!-- 正文：降级 HTML（净化后）或 BBCode 渲染 -->
      <div v-if="item.contentHtml" class="reply-content html-mode" v-html="item.contentHtml" />
      <div v-else-if="item.content" class="reply-content">
        <BbsCodeRender :bbcode="item.content" />
      </div>
      <div v-else class="reply-content muted">（无正文）</div>

      <div v-if="imageAttachs.length" class="attach-images">
        <el-image
          v-for="(a, i) in imageAttachs"
          :key="i"
          :src="a.url"
          :preview-src-list="[a.url]"
          :initial-index="i"
          fit="contain"
          class="attach-img"
          :alt="a.description ?? a.name"
        />
      </div>
      <div v-if="fileAttachs.length" class="attach-files">
        <a
          v-for="(a, i) in fileAttachs"
          :key="i"
          class="bb-link attach-file"
          :href="a.url"
          target="_blank"
          rel="noopener noreferrer"
        >
          📎 {{ a.name ?? a.url.split('/').pop() }}
          <span v-if="a.sizeKb" class="muted">（{{ a.sizeKb }} KB）</span>
          <span v-if="a.description" class="muted">　{{ a.description }}</span>
        </a>
      </div>
    </div>
  </div>
</template>

<style scoped>
.reply-item {
  display: flex;
  gap: 14px;
  padding: 14px 8px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.reply-item.punished {
  background: rgba(255, 99, 99, 0.05);
}
.anchor {
  position: relative;
  top: -70px;
}
.author-col {
  flex: 0 0 150px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  text-align: center;
}
.avatar {
  width: 72px;
  height: 72px;
  border-radius: 6px;
}
.author-name {
  font-weight: 600;
  color: var(--nga-txt1, #f0edf2);
  word-break: break-all;
}
.u-link {
  cursor: pointer;
}
.u-link:hover {
  text-decoration: underline;
}
.muted {
  color: var(--nga-txt2, #8a93a6);
  font-size: 12px;
}
.medals {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  justify-content: center;
}
.medal {
  width: 20px;
  height: 20px;
}
.body-col {
  flex: 1;
  min-width: 0;
}
.reply-head {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.lou {
  font-weight: 700;
  color: var(--nga-color-primary, #3cb5e2);
}
.spacer {
  flex: 1;
}
.clickable {
  cursor: pointer;
}
.reply-meta {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 4px;
  flex-wrap: wrap;
}
.reply-to {
  color: var(--nga-color-highlight, #efb973);
}
.client {
  max-width: 12em;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.votes {
  display: inline-flex;
  align-items: center;
  gap: 2px;
}
.vote-btn {
  padding: 2px 6px;
}
.vote-num {
  font-size: 12px;
  color: var(--nga-txt2, #8a93a6);
}
.vote-num.active {
  color: var(--nga-color-danger, #e26a6a);
}
.vote-num.down {
  color: var(--nga-color-success, #67c23a);
}
.reply-subject {
  margin: 8px 0 4px;
  font-size: 15px;
  font-weight: 600;
}
.reply-content {
  margin-top: 6px;
}
.attach-images {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 8px;
}
.attach-img {
  width: 180px;
  max-height: 180px;
  border-radius: 4px;
  cursor: pointer;
}
.attach-files {
  margin-top: 8px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.attach-file {
  font-size: 13px;
}
.st-badge {
  font-size: 11px;
  border-radius: 3px;
  padding: 0 4px;
  border: 1px solid;
  white-space: nowrap;
}
.st-badge.warn {
  color: var(--nga-color-danger);
  border-color: var(--nga-color-danger);
}
.st-badge.info {
  color: var(--nga-color-primary);
  border-color: var(--nga-color-primary);
}
.st-badge.mute {
  color: var(--nga-txt2);
  border-color: var(--nga-txt2);
}
@media (max-width: 640px) {
  .reply-item {
    flex-direction: column;
    gap: 8px;
  }
  .author-col {
    flex: none;
    flex-direction: row;
    flex-wrap: wrap;
    text-align: left;
    justify-content: flex-start;
    align-items: center;
  }
  .avatar {
    width: 40px;
    height: 40px;
  }
}
</style>
