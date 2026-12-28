<script setup lang="ts">
/**
 * 第三方表情包上传
 *
 * 路由 `/emote-upload`，query：`tid`（目标主题）、`fid`、`subject`（展示用）。
 *
 * 图片不是上传到 Gitee，而是先作为**该主题回复的附件**上传；提交时在同一回复里
 * 写入 `[code]` 包裹的第三方表情分类 JSON（结构见 api/thirdPartyEmote.ts）。
 * 这样 NGA 附件就是表情图床，回复正文里的 code 块就是可直接复制的分类数据。
 *
 * 附件契约复用 api/post.ts：`prepare(action=reply)` → `uploadAttachment`（每张一个）
 * → `sendPost` 时把各条的 `attachments` / `attachments_check` 用 `\t` 拼接回传。
 * 未发布的附件是临时文件，服务端会清理；本地移除无需调删除接口。
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  preparePost,
  sendPost,
  uploadAttachment,
  type PrepareInfo,
  type SendPostResult,
  type UploadedAttachment,
} from '@/api/post'
import { buildThirdPartyEmoteCategory, thirdPartyEmotePreferredImgPath } from '@/api/thirdPartyEmote'
import { fetchReplyLocation } from '@/api/topicRead'
import { gbkSubmitBytes } from '@/utils/gbkSafe'
import { useAccountsStore } from '@/stores/accounts'

const route = useRoute()
const router = useRouter()
const accounts = useAccountsStore()

function num(v: unknown): number {
  if (typeof v !== 'string' || v === '') return 0
  const n = Number(v)
  return Number.isFinite(n) && n > 0 ? n : 0
}
function str(v: unknown): string {
  return typeof v === 'string' ? v : ''
}

const tid = computed(() => num(route.query.tid))
const fid = computed(() => num(route.query.fid))
const topicSubject = computed(() => str(route.query.subject))

const prepare = ref<PrepareInfo>()
const preparing = ref(false)
const prepareError = ref('')

/** 作者名默认为空，由用户按需填写 */
const author = ref('')
const categoryName = ref('')
const groupName = ref('')

type ItemStatus = 'uploading' | 'done' | 'error'
interface UploadItem {
  id: number
  file: File
  /** 表情名，默认取原文件名（去扩展名），可编辑、可清空 */
  name: string
  status: ItemStatus
  error?: string
  attachment?: UploadedAttachment
  raw?: string
  check?: string
  /** 本地预览（objectURL）；上传成功后仍保留，避免代理尚未就绪时闪空 */
  preview: string
}

const items = ref<UploadItem[]>([])
const submitting = ref(false)
const submitError = ref('')
const fileInput = ref<HTMLInputElement>()
let nextId = 1

const readyItems = computed(() => items.value.filter((i) => i.status === 'done' && i.attachment && i.raw && i.check))
const uploadingCount = computed(() => items.value.filter((i) => i.status === 'uploading').length)

/** 分类名 + 分组名 + 至少一张已上传图片才生成 JSON */
const canBuild = computed(
  () => !!categoryName.value.trim() && !!groupName.value.trim() && readyItems.value.length > 0,
)

const categoryJson = computed(() => {
  if (!canBuild.value) return ''
  return JSON.stringify(
    buildThirdPartyEmoteCategory({
      categoryName: categoryName.value,
      author: author.value,
      groupName: groupName.value,
      items: readyItems.value.map((i) => ({
        img: i.attachment ? thirdPartyEmotePreferredImgPath(i.attachment) : '',
        name: i.name,
      })),
    }),
    null,
    2,
  )
})

const replyContent = computed(() => (categoryJson.value ? `[code]${categoryJson.value}[/code]` : ''))

const canSubmit = computed(
  () =>
    !!accounts.active &&
    !!prepare.value &&
    canBuild.value &&
    uploadingCount.value === 0 &&
    !submitting.value,
)

function revoke(item: UploadItem) {
  if (item.preview.startsWith('blob:')) URL.revokeObjectURL(item.preview)
}

function removeItem(item: UploadItem) {
  revoke(item)
  items.value = items.value.filter((i) => i.id !== item.id)
}

function pickFiles() {
  if (!prepare.value) {
    ElMessage.warning(prepareError.value || '正在准备回复，请稍候')
    return
  }
  fileInput.value?.click()
}

async function uploadOne(item: UploadItem) {
  const info = prepare.value
  if (!info?.attachUrl || !info.auth) {
    item.status = 'error'
    item.error = '当前状态不能上传附件'
    return
  }
  item.status = 'uploading'
  item.error = ''
  try {
    const r = await uploadAttachment({
      attachUrl: info.attachUrl,
      auth: info.auth,
      fid: info.fid || fid.value,
      file: item.file,
    })
    item.attachment = r.attachment
    item.raw = r.attachments
    item.check = r.attachmentsCheck
    item.status = 'done'
    // 服务端会重压缩/转格式，最终文件名与扩展名以返回值为准
    item.name = item.name.trim() || item.file.name.replace(/\.[^.]+$/, '')
    // 预览继续用本地 objectURL：刚上传的附件在 `/static/attach/` 上还不可用
  } catch (e) {
    item.status = 'error'
    item.error =
      e instanceof DOMException && e.name === 'TimeoutError'
        ? '上传超时（90 秒），请重试'
        : e instanceof Error
          ? e.message
          : String(e)
  }
}

async function onFiles(e: Event) {
  const input = e.target as HTMLInputElement
  const files = Array.from(input.files ?? [])
  input.value = ''
  if (!files.length) return
  if (!prepare.value) {
    ElMessage.warning('正在准备回复，请稍候')
    return
  }
  for (const file of files) {
    if (!file.type.startsWith('image/')) {
      ElMessage.warning(`已跳过非图片文件：${file.name}`)
      continue
    }
    const item: UploadItem = {
      id: nextId++,
      file,
      name: file.name.replace(/\.[^.]+$/, ''),
      status: 'uploading',
      preview: URL.createObjectURL(file),
    }
    items.value.push(item)
    await uploadOne(item)
  }
}

function retry(item: UploadItem) {
  if (item.status === 'uploading') return
  void uploadOne(item)
}

async function loadPrepare() {
  if (!accounts.active) return
  if (!tid.value) {
    prepareError.value = '缺少主题 tid，请从主题详情页进入'
    return
  }
  preparing.value = true
  prepareError.value = ''
  prepare.value = undefined
  try {
    prepare.value = await preparePost({
      action: 'reply',
      tid: tid.value,
      fid: fid.value || undefined,
    })
  } catch (e) {
    prepareError.value = e instanceof Error ? e.message : String(e)
  } finally {
    preparing.value = false
  }
}

watch(
  () => accounts.active?.uid,
  (uid) => {
    if (uid && !prepare.value && !preparing.value) void loadPrepare()
  },
  { immediate: true },
)

function fmtSize(bytes: number): string {
  if (!bytes) return ''
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

function copyJson() {
  if (!categoryJson.value) return
  void navigator.clipboard
    .writeText(categoryJson.value)
    .then(() => ElMessage.success('已复制 JSON'))
    .catch((e) => ElMessage.error(`复制失败：${String(e)}`))
}

async function gotoNewReply(result: SendPostResult) {
  const targetTid = result.tid || tid.value
  if (!result.pid || !targetTid) {
    void router.replace({ name: 'topic-read', params: { tid: String(targetTid) } })
    return
  }
  try {
    const loc = await fetchReplyLocation(result.pid)
    await router.replace({
      name: 'topic-read',
      params: { tid: String(loc.tid || targetTid) },
      query: { page: String(loc.page) },
      hash: `#P${result.pid}`,
    })
  } catch {
    // 新楼层审核中/定位失败时，至少回到主题末页
    await router.replace({
      name: 'topic-read',
      params: { tid: String(targetTid) },
      query: { page: 'e' },
      hash: `#P${result.pid}`,
    })
  }
}

async function submit() {
  if (submitting.value || !canSubmit.value || !prepare.value) return
  submitError.value = ''
  const body = replyContent.value
  if (!body) {
    submitError.value = '请先填写分类名、分组名并上传至少一张图片'
    return
  }
  const bytes = gbkSubmitBytes(body)
  if (bytes < 6) {
    submitError.value = '回复内容过短'
    return
  }
  if (bytes > 65530) {
    submitError.value = `回复正文超过服务端上限（${bytes} / 65530 字节），请减少图片或缩短名称`
    return
  }
  submitting.value = true
  try {
    const result = await sendPost({
      action: 'reply',
      fid: prepare.value.fid || fid.value,
      tid: tid.value,
      content: body,
      attachments: readyItems.value.map((i) => i.raw!).join('\t'),
      attachmentsCheck: readyItems.value.map((i) => i.check!).join('\t'),
    })
    ElMessage.success(result.message || '回复已发布')
    await gotoNewReply(result)
  } catch (e) {
    submitError.value = e instanceof Error ? e.message : String(e)
  } finally {
    submitting.value = false
  }
}

function goBack() {
  if (tid.value) void router.push({ name: 'topic-read', params: { tid: String(tid.value) } })
  else void router.back()
}

onBeforeUnmount(() => {
  for (const item of items.value) revoke(item)
})
</script>

<template>
  <div class="emote-upload-view">
    <div class="toolbar">
      <el-breadcrumb separator="/">
        <el-breadcrumb-item v-if="tid">
          <router-link class="crumb-link" :to="{ name: 'topic-read', params: { tid: String(tid) } }">
            {{ topicSubject || `主题 ${tid}` }}
          </router-link>
        </el-breadcrumb-item>
        <el-breadcrumb-item>第三方表情包上传</el-breadcrumb-item>
      </el-breadcrumb>
      <span class="spacer" />
      <el-button size="small" @click="goBack">返回</el-button>
    </div>

    <el-alert
      v-if="!tid"
      type="error"
      title="缺少主题 tid，请从主题详情页的「上传表情包」进入"
      show-icon
      :closable="false"
    />
    <el-alert
      v-else-if="!accounts.active"
      type="warning"
      title="请先在右上角导入账号 Cookie 后再上传表情包"
      show-icon
      :closable="false"
    />
    <el-alert v-if="prepareError" type="error" :title="prepareError" show-icon :closable="false" />

    <template v-if="tid && accounts.active">
      <div v-loading="preparing" class="panel">
        <div class="panel-title">回复目标</div>
        <div class="target-line">
          <span class="muted">主题：</span>
          <router-link class="crumb-link" :to="{ name: 'topic-read', params: { tid: String(tid) } }">
            {{ topicSubject || `tid ${tid}` }}
          </router-link>
          <span v-if="prepare" class="muted">（版面 {{ prepare.fid || fid }}）</span>
        </div>
        <div class="hint">
          图片会作为该主题下一条回复的附件上传；回复正文只包含 <code>[code]</code> 包裹的第三方表情 JSON。
          发布后可在楼层 code 块右上角「复制全部」取回。
        </div>

        <div class="meta-grid">
          <label class="field">
            <span class="field-label">分类名 <b>*</b></span>
            <el-input v-model="categoryName" placeholder="例如：大肥鱼" maxlength="80" />
          </label>
          <label class="field">
            <span class="field-label">分组名 <b>*</b></span>
            <el-input v-model="groupName" placeholder="例如：pix_148349094" maxlength="80" />
          </label>
          <label class="field">
            <span class="field-label">作者</span>
            <el-input v-model="author" placeholder="默认为空，可填写作者名" maxlength="80" />
          </label>
        </div>
      </div>

      <div class="panel">
        <div class="panel-head">
          <div class="panel-title">图片与表情名</div>
          <div class="actions">
            <span v-if="uploadingCount" class="muted">上传中 {{ uploadingCount }} 张…</span>
            <el-button size="small" type="primary" :disabled="!prepare || preparing" @click="pickFiles">
              选择图片
            </el-button>
          </div>
        </div>
        <input ref="fileInput" class="file-input" type="file" accept="image/*" multiple @change="onFiles" />
        <div class="hint">
          表情名默认取原文件名（去扩展名），可逐张修改；留空则 JSON 中不写 <code>name</code>。
          未发布的附件是临时文件，由服务端自动清理。
        </div>

        <div v-if="!items.length" class="empty">还没有选择图片</div>
        <ul v-else class="file-list">
          <li v-for="item in items" :key="item.id" class="file-row" :class="item.status">
            <el-image
              class="thumb"
              :src="item.preview"
              :preview-src-list="[item.preview]"
              :alt="item.file.name"
              fit="cover"
              preview-teleported
              hide-on-click-modal
            />
            <div class="file-main">
              <div class="file-origin">
                {{ item.file.name }}
                <span class="muted">{{ fmtSize(item.file.size) }}</span>
              </div>
              <el-input
                v-model="item.name"
                size="small"
                maxlength="60"
                placeholder="表情名，可留空"
                :disabled="item.status === 'uploading'"
              />
              <div v-if="item.error" class="file-error">{{ item.error }}</div>
              <div v-else-if="item.attachment" class="file-path">
                {{ item.attachment.path }}
              </div>
            </div>
            <div class="file-side">
              <el-tag v-if="item.status === 'uploading'" size="small" type="info">上传中</el-tag>
              <el-tag v-else-if="item.status === 'done'" size="small" type="success">已上传</el-tag>
              <el-tag v-else size="small" type="danger">失败</el-tag>
              <el-button v-if="item.status === 'error'" size="small" link type="primary" @click="retry(item)">
                重试
              </el-button>
              <el-button size="small" link type="danger" @click="removeItem(item)">移除</el-button>
            </div>
          </li>
        </ul>
      </div>

      <div class="panel">
        <div class="panel-head">
          <div class="panel-title">将发布的回复正文</div>
          <el-button size="small" :disabled="!categoryJson" @click="copyJson">复制 JSON</el-button>
        </div>
        <div v-if="!categoryJson" class="empty">填写分类名、分组名并上传至少一张图片后生成</div>
        <pre v-else class="json-preview">{{ categoryJson }}</pre>
        <div class="submit-line">
          <span class="muted">
            已上传 {{ readyItems.length }} 张；正文 {{ gbkSubmitBytes(replyContent) }} / 65530 字节
          </span>
          <el-button type="primary" :loading="submitting" :disabled="!canSubmit" @click="submit">
            发布回复并生成 JSON
          </el-button>
        </div>
        <el-alert v-if="submitError" type="error" :title="submitError" show-icon :closable="false" />
      </div>
    </template>
  </div>
</template>

<style scoped>
.emote-upload-view {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
}
.spacer {
  flex: 1;
}
.crumb-link {
  color: var(--el-color-primary);
  text-decoration: none;
}
.crumb-link:hover {
  text-decoration: underline;
}
.panel {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  padding: 12px 14px;
  background: var(--el-bg-color);
}
.panel-title {
  font-weight: 600;
  margin-bottom: 8px;
}
.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.panel-head .panel-title {
  margin-bottom: 0;
}
.actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.target-line {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
}
.hint {
  margin-top: 6px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
}
.hint code {
  background: var(--el-fill-color);
  border-radius: 2px;
  padding: 0 3px;
}
.meta-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 10px;
  margin-top: 12px;
}
.field {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.field-label {
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.field-label b {
  color: var(--el-color-danger);
  font-weight: normal;
}
.file-input {
  display: none;
}
.empty {
  padding: 18px;
  text-align: center;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.file-list {
  list-style: none;
  margin: 10px 0 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.file-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 8px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
}
.file-row.uploading {
  opacity: 0.75;
}
.file-row.error {
  border-color: var(--el-color-danger-light-5);
}
.thumb {
  display: block;
  width: 64px;
  height: 64px;
  object-fit: cover;
  border-radius: 3px;
  flex-shrink: 0;
  background: var(--el-fill-color);
  overflow: hidden;
  cursor: zoom-in;
}
.file-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.file-origin {
  font-size: 12px;
  color: var(--el-text-color-regular);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.file-path {
  font-size: 11px;
  color: var(--el-text-color-secondary);
  word-break: break-all;
}
.file-error {
  font-size: 12px;
  color: var(--el-color-danger);
  word-break: break-all;
}
.file-side {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 2px;
  flex-shrink: 0;
}
.json-preview {
  margin: 8px 0;
  max-height: 360px;
  overflow: auto;
  padding: 10px;
  background: var(--el-fill-color);
  border-radius: 4px;
  font-size: 12px;
  line-height: 1.5;
  white-space: pre-wrap;
  word-break: break-all;
}
.submit-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 8px;
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
