<script setup lang="ts">
/**
 * 收藏夹管理页（主题收藏）
 *
 * 功能与官方 `commonui.genFav` / `commonui.modifyFavFolder` 对齐（`common.js:5900-6024`）：
 * - 左栏：收藏夹列表（默认夹 / 公开夹标记、收藏条数），点选切换；
 * - 右栏：所选夹的主题列表（`thread.php?favor=<夹ID>`，35 条/页，分批翻页）；
 * - 夹操作：改名 / 公开 / 默认（`modify_folder`）、删除（`del_folder`，含不可恢复警告）；
 * - 收藏操作：勾选批量移出 / 单条移出（`topic_favor_v2&__act=del`）；
 * - 楼层收藏（行内带 `__P`）：显示「楼层」徽章 + 回复摘要，点击跳到该楼，移出用 `{tid}_{pid}`。
 *
 * 服务端**不按 tid 去重**（`[实测]` 2026-12-10）：同一夹内同一主题的主楼与楼层可以是两行，
 * 因此表格行 key 必须用 `{tid}_{pid}`（`favorRowKey`），不能用 tid。
 *
 * 新建收藏夹没有独立接口：服务端只在「收藏主题」时以 `folder=-1` 随收藏建夹
 * （FavorApi 9.9 节实测），故本页只提示入口，建夹发生在主题详情页的「收藏」弹窗。
 *
 * 路由：`/favor-topics?folder=<夹ID>&page=<页>`，便于分享与刷新定位；
 * 未带 `folder` 时落到默认夹（`type & 2`）或列表首个。
 */
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter, type RouteLocationRaw } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Edit, Star, StarFilled } from '@element-plus/icons-vue'
import {
  delFavorFolder,
  delFavorTopics,
  favorRowKey,
  fetchFavorTopics,
  modifyFavorFolder,
  type FavorFolder,
  type FavorTopicRow,
} from '@/api/favor'
import { NgaApiError, NgaRateLimitError } from '@/api/http'
import { fetchReplyByPid } from '@/api/topicRead'
import { useAccountsStore } from '@/stores/accounts'
import { useFavorFoldersStore } from '@/stores/favorFolders'
import BbsCodeRender from '@/components/BbsCodeRender.vue'
import { fmtRelative, fmtUnixTime } from '@/utils/format'
import { authorDisplayName, isAnonymousAuthor } from '@/utils/anonymous'

const route = useRoute()
const router = useRouter()
const accounts = useAccountsStore()
const folders = useFavorFoldersStore()

const folderList = computed<FavorFolder[]>(() => folders.cached(accounts.activeUid) ?? [])

/**
 * 当前选中的夹：路由 `folder` 优先，其次默认夹。
 *
 * 删除夹后路由里的 `folder` 会失效（不再命中任何夹），此时 computed 自动回落到默认夹，
 * 不会出现「选中一个不存在的夹」的空白态。
 */
const selectedId = computed<number | null>(() => {
  const q = Number(route.query.folder)
  if (Number.isFinite(q) && folderList.value.some((f) => f.id === q)) return q
  return folders.defaultFolder(accounts.activeUid)?.id ?? null
})
const selectedFolder = computed(() => folderList.value.find((f) => f.id === selectedId.value))
/** 页码（路由 `page`） */
const page = computed(() => {
  const p = Number(route.query.page)
  return Number.isInteger(p) && p > 0 ? p : 1
})

const rows = ref<FavorTopicRow[]>([])
/** 收藏总数（`__ROWS`）；与当前页行数可能不等（受限行会被服务端过滤展示） */
const total = ref(0)
const pageSize = ref(35)
const loading = ref(false)
const errorText = ref('')
/** 勾选的行（批量移出用） */
const selectedRows = ref<FavorTopicRow[]>([])

/** 表格行的最小形状（el-table 作用域插槽给的是 DefaultRow，此处只约束用到的字段） */
interface RowLike {
  tid?: number
  denied?: string | number
  error?: string
  subject?: string
  author?: string
  authorid?: number
  /** 楼层收藏：被收藏回复的 pid（主楼收藏为空） */
  floorPid?: number
  floorContent?: string
  floorAuthorid?: number
}

/** 行被服务端标记为不可见（denied + error 文案）：不可点、不可勾选 */
function isDenied(row: { denied?: string | number }): boolean {
  return Boolean(row.denied)
}
function selectable(row: RowLike): boolean {
  return !isDenied(row)
}

async function load() {
  const id = selectedId.value
  if (!accounts.active) {
    errorText.value = '请先在右上角导入账号 Cookie'
    rows.value = []
    total.value = 0
    return
  }
  if (!id) {
    rows.value = []
    total.value = 0
    errorText.value = ''
    return
  }
  loading.value = true
  errorText.value = ''
  // 换夹/换页后旧页的完整正文失效（按行 key 缓存，留着只会占内存）
  bodies.clear()
  bodyQueue.length = 0
  try {
    const data = await fetchFavorTopics(id, page.value)
    rows.value = data.rows
    total.value = data.total
    pageSize.value = data.pageSize
    queueFloorBodies(data.rows)
    expandedRows.clear()
  } catch (e) {
    rows.value = []
    total.value = 0
    if (e instanceof NgaRateLimitError) errorText.value = e.message
    else if (e instanceof NgaApiError) errorText.value = e.message
    else errorText.value = `请求失败：${String(e)}`
  } finally {
    loading.value = false
    // 换夹/换页后清空勾选（避免把上一页的 tid 带到下一页提交）
    selectedRows.value = []
  }
}

/**
 * 刷新收藏夹列表（增删夹/收藏后条数会变）。
 *
 * 主题列表**不在这里显式重载**：缓存失效会让 `folderList` 短暂为空 → `selectedId` 变
 * null → 重新拉取后又回到原夹 id，`selectedId` 的这条变化本身就会触发下面的 watcher
 * 重载；再手动 `load()` 一次会并发两个同样的 `thread.php?favor=` 请求。
 */
async function refreshAll() {
  folders.invalidate(accounts.activeUid)
  await folders.fetch(true)
}

function onSelectionChange(sel: FavorTopicRow[]) {
  selectedRows.value = sel
}

function selectFolder(f: FavorFolder) {
  if (f.id === selectedId.value) return
  void router.push({ name: 'favor-topics', query: { folder: String(f.id) } })
}

function onPageChange(p: number) {
  void router.replace({
    query: { ...(selectedId.value ? { folder: String(selectedId.value) } : {}), page: String(p) },
  })
}

/** 标题/整行共用的导航目标（楼层收藏带 pid，阅读页走官方 to=1 定位） */
function topicLink(row: RowLike): RouteLocationRaw {
  if (isDenied(row) || !row.tid) {
    return { name: route.name ?? 'favor-topics', params: route.params, query: route.query }
  }
  return {
    name: 'topic-read',
    params: { tid: String(row.tid) },
    query: row.floorPid ? { pid: String(row.floorPid) } : {},
  }
}

function openTopic(row: RowLike) {
  if (isDenied(row) || !row.tid) return
  void router.push(topicLink(row))
}

/**
 * 移出收藏（批量/单条共用）：失败原样展示服务端文案。
 *
 * `keys` 是服务端匹配用的收藏键（`favorRowKey`）：主楼 `tid`、楼层 `{tid}_{pid}`。
 * `[实测]` 2026-12-10：传裸 tid 只删主楼那条，传 `{tid}_{pid}` 只删楼层那条，
 * 两者同 tid 可并存（服务端不按 tid 去重）。
 */
async function removeTopics(keys: string[], label: string) {
  const id = selectedId.value
  if (!id || !keys.length) return
  try {
    await ElMessageBox.confirm(`确定取消收藏这 ${keys.length} 条？${label}`, '取消收藏', {
      type: 'warning',
      confirmButtonText: '取消收藏',
    })
  } catch {
    return
  }
  loading.value = true
  try {
    const msg = await delFavorTopics(id, keys, page.value)
    ElMessage.success(msg)
    await refreshAll()
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    loading.value = false
  }
}

function removeSelected() {
  const keys = selectedRows.value.filter((r) => !isDenied(r)).map((r) => favorRowKey(r))
  if (!keys.length) return
  void removeTopics(keys, `（夹：${selectedFolder.value?.name ?? ''}）`)
}

function removeOne(row: RowLike) {
  if (isDenied(row) || !row.tid) return
  const what = row.floorPid ? `${row.subject ?? ''}」的楼层` : `${row.subject ?? ''}」`
  void removeTopics([rowKey(row)], `「${what}`)
}

/** 行唯一键（同一 tid 的主楼收藏与楼层收藏是两条行，不能用 tid 当 key） */
function rowKey(row: RowLike): string {
  return favorRowKey({ tid: row.tid ?? 0, floorPid: row.floorPid })
}

/* ---------------- 楼层正文 ---------------- */

/**
 * 楼层正文的展开状态（默认折叠）。
 *
 * 完整正文（含引用块、图片、表格）整段铺开会把表格行撑到几屏高，故默认折叠到约 4 行，
 * 点「展开全文」再铺开。
 */
const expandedRows = reactive(new Set<string>())
function toggleExpand(key: string) {
  if (expandedRows.has(key)) expandedRows.delete(key)
  else expandedRows.add(key)
}

/**
 * 楼层正文的完整内容（按行加载）。
 *
 * `[实测]` 收藏列表里的 `__P.content` 是**剥掉了开头引用块的正文**（不截断，`<br/>`/表情原样保留）：
 * `pid=669218593` 的完整正文 262 字（引用块 ~90 字 + 正文 ~170 字），`__P.content` 78 字且与引用块
 * 之后的尾部逐字一致。要连引用一起看就必须按 pid 单独取（`read.php?pid=` → `fetchReplyByPid`），
 * 所以这里先用 `__P.content` 垫着渲染，拿到完整正文后替换。
 */
interface FloorBody {
  loading: boolean
  /** 拉到的完整 BBCode 正文（失败时为空，回落到摘要） */
  content: string
  error: string
}
const bodies = reactive(new Map<string, FloorBody>())
/** 待取的楼层（限并发，避免一页几十条同时打 read.php） */
const bodyQueue: Array<{ key: string; pid: number }> = []
let bodyRunning = 0
const BODY_CONCURRENCY = 3

function bodyOf(row: RowLike): FloorBody | undefined {
  return bodies.get(rowKey(row))
}
/** 该行是否真的有"更多内容"可展开（完整正文或摘要够长才给按钮，免得每行都挂个链接） */
function canExpand(row: RowLike): boolean {
  const full = bodyOf(row)?.content ?? ''
  return full.length > 160 || (row.floorContent ?? '').length > 100
}

function pumpBodyQueue() {
  while (bodyRunning < BODY_CONCURRENCY && bodyQueue.length) {
    const job = bodyQueue.shift()
    if (!job) break
    const entry = bodies.get(job.key)
    if (!entry || entry.content) continue
    bodyRunning += 1
    entry.loading = true
    fetchReplyByPid(job.pid)
      .then((res) => {
        entry.content = res.reply.content ?? ''
      })
      .catch((e) => {
        entry.error = e instanceof Error ? e.message : String(e)
      })
      .finally(() => {
        entry.loading = false
        bodyRunning -= 1
        pumpBodyQueue()
      })
  }
}

/** 为当前页的楼层收藏排入完整正文请求（同一行只排一次） */
function queueFloorBodies(list: FavorTopicRow[]) {
  for (const row of list) {
    if (!row.floorPid) continue
    const key = favorRowKey(row)
    if (bodies.has(key)) continue
    const entry: FloorBody = { loading: false, content: '', error: '' }
    bodies.set(key, entry)
    bodyQueue.push({ key, pid: row.floorPid })
  }
  pumpBodyQueue()
}

/* ---------------- 修改收藏夹（改名 / 公开 / 默认） ---------------- */

const editVisible = ref(false)
const editSaving = ref(false)
const editTarget = ref<FavorFolder | null>(null)
const editName = ref('')
const editPublic = ref(false)
const editDefault = ref(false)

function openEdit(f: FavorFolder) {
  editTarget.value = f
  editName.value = f.name
  editPublic.value = (f.type & 1) === 1
  editDefault.value = (f.type & 2) === 2
  editVisible.value = true
}

/**
 * 保存夹设置。
 *
 * `opt` 位掩码：`1`=公开、`2`=默认（FavorApi 9.8 节实测 `type` 即 opt 结果）。
 * `name` 未改动时传空串，服务端保持原名（官方 JS 同款）。
 */
async function saveEdit() {
  const f = editTarget.value
  if (!f) return
  const name = editName.value.trim()
  if (!name) {
    ElMessage.warning('收藏夹名称不能为空')
    return
  }
  const opt = (editPublic.value ? 1 : 0) | (editDefault.value ? 2 : 0)
  editSaving.value = true
  try {
    const msg = await modifyFavorFolder(f.id, { name: name === f.name ? '' : name, opt })
    ElMessage.success(msg)
    editVisible.value = false
    await refreshAll()
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    editSaving.value = false
  }
}

/**
 * 删除收藏夹：夹内收藏一并消失且不可恢复（官方文案「删除收藏夹将失去收藏夹内的所有内容」）。
 * 删除的是当前夹时清空路由 `folder`，由 computed 回落到默认夹。
 */
async function removeFolder() {
  const f = editTarget.value
  if (!f) return
  try {
    await ElMessageBox.confirm(
      `删除收藏夹「${f.name}」将失去收藏夹内的所有内容（${f.length} 条收藏），且不可恢复。确定删除？`,
      '删除收藏夹',
      { type: 'warning', confirmButtonText: '删除', confirmButtonClass: 'el-button--danger' },
    )
  } catch {
    return
  }
  editSaving.value = true
  try {
    const msg = await delFavorFolder(f.id)
    ElMessage.success(msg)
    editVisible.value = false
    folders.invalidate(accounts.activeUid)
    await folders.fetch(true)
    // 删掉的是当前夹 → 清掉失效的 folder/page；selectedId 回落到默认夹，watcher 负责重载主题
    if (String(route.query.folder ?? '') === String(f.id)) {
      await router.replace({ name: 'favor-topics', query: {} })
    }
    // 删的是别的夹：当前夹没变，夹内主题不必重载（侧栏条数已随 fetch 刷新）
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    editSaving.value = false
  }
}

/**
 * 账号 / 夹 / 页变化 → 重新加载。
 *
 * `folders.fetch()` 先跑（缓存命中时立即返回）：首屏靠它把默认夹算出来，
 * `selectedId` 随之从 null 变成具体夹 id，再触发一轮真正的列表请求。
 */
watch(
  () => [accounts.activeUid, selectedId.value, page.value].join('|'),
  () => {
    if (!accounts.active) {
      errorText.value = '请先在右上角导入账号 Cookie'
      return
    }
    void folders.fetch()
    void load()
  },
  { immediate: true },
)
</script>

<template>
  <div class="favor-page">
    <div class="toolbar">
      <span class="page-title">收藏夹</span>
      <span class="hint">主题收藏按收藏夹分组，夹内增删即时生效</span>
      <div class="spacer" />
      <el-button size="small" :disabled="loading || folders.loading || !accounts.active" @click="refreshAll">
        刷新
      </el-button>
    </div>

    <el-alert
      v-if="folders.error"
      type="warning"
      :title="folders.error"
      show-icon
      :closable="false"
    />

    <el-empty
      v-else-if="!folders.loading && !folderList.length"
      description="暂无收藏夹（收藏任一主题后，服务端会自动创建默认收藏夹）"
    />

    <div v-else class="body">
      <!-- 左栏：收藏夹列表 -->
      <aside v-loading="folders.loading" class="folders">
        <div
          v-for="f in folderList"
          :key="f.id"
          class="folder-item"
          :class="{ active: f.id === selectedId }"
          @click="selectFolder(f)"
        >
          <el-icon class="folder-icon">
            <StarFilled v-if="(f.type & 2) === 2" />
            <Star v-else />
          </el-icon>
          <div class="folder-main">
            <div class="folder-name" :title="f.name">{{ f.name }}</div>
            <div class="folder-meta">
              <span>{{ f.length }} 条</span>
              <span v-if="(f.type & 2) === 2" class="tag default">默认</span>
              <span v-if="(f.type & 1) === 1" class="tag public">公开</span>
            </div>
          </div>
          <el-button
            class="folder-edit"
            link
            size="small"
            title="修改收藏夹"
            aria-label="修改收藏夹"
            @click.stop="openEdit(f)"
          >
            <el-icon><Edit /></el-icon>
          </el-button>
        </div>
        <p class="folders-tip">
          新建收藏夹：在主题页点「收藏」并选择「新建收藏夹」。服务端只支持随一次收藏建夹，
          新夹会被自动命名，可在此改名。
        </p>
      </aside>

      <!-- 右栏：夹内主题 -->
      <section class="topics">
        <div class="topics-head">
          <span class="current-name">{{ selectedFolder?.name ?? '未选择收藏夹' }}</span>
          <span v-if="selectedFolder" class="muted">收藏 {{ selectedFolder.length }} 条</span>
          <div class="spacer" />
          <el-button
            v-if="selectedFolder"
            size="small"
            @click="openEdit(selectedFolder)"
          >
            修改收藏夹
          </el-button>
          <el-button
            size="small"
            type="danger"
            plain
            :disabled="!selectedRows.length || loading"
            @click="removeSelected"
          >
            取消收藏（{{ selectedRows.length }}）
          </el-button>
        </div>

        <!-- 失败原样展示服务端文案，不重试、不渲染成空列表 -->
        <el-alert
          v-if="errorText"
          :title="errorText"
          type="error"
          show-icon
          :closable="false"
          class="err"
        />

        <template v-else>
          <el-table
            v-loading="loading"
            :data="rows"
            :row-key="rowKey"
            stripe
            style="width: 100%"
            @selection-change="onSelectionChange"
          >
            <el-table-column type="selection" width="44" :selectable="selectable" />
            <el-table-column label="回复" width="76" align="center">
              <template #default="{ row }">{{ row.replies ?? 0 }}</template>
            </el-table-column>
            <el-table-column label="主题" min-width="55%">
              <template #default="{ row }">
                <span v-if="isDenied(row)" class="denied-text">
                  {{ row.error || '该主题当前不可见' }}
                  <span class="st-badge">不可见</span>
                </span>
                <template v-else>
                  <router-link class="subject nga-link" :to="topicLink(row)">{{ row.subject }}</router-link>
                  <span
                    v-if="row.floorPid"
                    class="st-badge floor"
                    title="收藏的是该主题的一条回复，不是整帖；点击跳到该楼"
                    @click.stop="openTopic(row)"
                  >
                    楼层
                  </span>
                  <!-- 楼层收藏：渲染被收藏楼层的正文（BBCode → 富文本），默认折叠 -->
                  <div
                    v-if="row.floorPid"
                    class="floor-body"
                    :class="{ expanded: expandedRows.has(rowKey(row)) }"
                  >
                    <BbsCodeRender
                      :bbcode="bodyOf(row)?.content || row.floorContent || ''"
                      :author-id="row.floorAuthorid || row.authorid || 0"
                      :topic-id="row.tid || 0"
                      :post-id="row.floorPid || 0"
                    />
                    <span v-if="bodyOf(row)?.loading" class="floor-hint">正在加载原文…</span>
                    <span v-else-if="bodyOf(row)?.error" class="floor-hint is-error">
                      原文加载失败：{{ bodyOf(row)?.error }}
                    </span>
                  </div>
                  <span
                    v-if="row.floorPid && canExpand(row)"
                    class="floor-toggle"
                    @click.stop="toggleExpand(rowKey(row))"
                  >
                    {{ expandedRows.has(rowKey(row)) ? '收起' : '展开全文' }}
                  </span>
                </template>
              </template>
            </el-table-column>
            <el-table-column label="作者" width="140">
              <template #default="{ row }">
                <span v-if="isAnonymousAuthor(row)" class="author">{{ authorDisplayName(row) }}</span>
                <router-link
                  v-else-if="row.authorid > 0"
                  class="author nga-link"
                  :to="{ name: 'user-center', params: { uid: String(row.authorid) } }"
                >{{ row.author }}</router-link>
                <span v-else class="muted">—</span>
                <div v-if="row.postdate" class="muted time">
                  <el-tooltip :content="`发布：${fmtUnixTime(row.postdate)}`" placement="top">
                    <span>{{ fmtRelative(row.postdate) }}</span>
                  </el-tooltip>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="最后回复" width="140">
              <template #default="{ row }">
                <div v-if="row.lastpost" class="muted time">
                  <el-tooltip :content="`最后回复：${fmtUnixTime(row.lastpost)}`" placement="top">
                    <span>{{ fmtRelative(row.lastpost) }}</span>
                  </el-tooltip>
                  <div v-if="row.lastposter" class="lastposter">{{ row.lastposter }}</div>
                </div>
                <span v-else class="muted">—</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="76" align="center">
              <template #default="{ row }">
                <el-button
                  link
                  type="danger"
                  size="small"
                  :disabled="isDenied(row)"
                  @click="removeOne(row)"
                >
                  移除
                </el-button>
              </template>
            </el-table-column>
          </el-table>

          <div v-if="total > 0" class="pager">
            <el-pagination
              :current-page="page"
              :page-size="pageSize"
              :total="total"
              background
              layout="prev, pager, next, total"
              @current-change="onPageChange"
            />
          </div>
        </template>
      </section>
    </div>

    <!-- 修改收藏夹：名称 + 公开 / 默认（对齐官方 modifyFavFolder 弹窗） -->
    <el-dialog v-model="editVisible" title="修改收藏夹" width="380px" append-to-body>
      <div class="edit-form">
        <el-input v-model="editName" maxlength="40" show-word-limit placeholder="收藏夹名称" />
        <div class="edit-options">
          <el-checkbox v-model="editPublic">公开（其他用户也能看到夹内收藏）</el-checkbox>
          <el-checkbox v-model="editDefault">默认（收藏主题时默认选中）</el-checkbox>
        </div>
        <p class="edit-tip">
          取消默认会让服务端把默认标记转移到另一个收藏夹；夹内 {{ editTarget?.length ?? 0 }} 条收藏不变。
        </p>
      </div>
      <template #footer>
        <el-button size="small" :disabled="editSaving" @click="editVisible = false">取消</el-button>
        <el-button size="small" type="danger" plain :disabled="editSaving" @click="removeFolder">
          删除收藏夹
        </el-button>
        <el-button size="small" type="primary" :loading="editSaving" @click="saveEdit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.favor-page {
  min-height: 200px;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
}
.page-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--nga-txt0);
}
.toolbar .hint {
  font-size: 12px;
  color: var(--nga-txt2);
}
.spacer {
  flex: 1;
}
.body {
  display: flex;
  align-items: flex-start;
  gap: 16px;
}
.folders {
  width: 248px;
  flex-shrink: 0;
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  background: var(--nga-bg1);
  padding: 8px;
}
.folder-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px;
  border-radius: 4px;
  cursor: pointer;
  transition: background-color 0.15s;
}
.folder-item:hover {
  background: var(--nga-bg2);
}
.folder-item.active {
  background: var(--nga-bg2);
  box-shadow: inset 2px 0 0 var(--nga-color-primary);
}
.folder-icon {
  color: var(--nga-color-highlight);
  flex-shrink: 0;
}
.folder-main {
  flex: 1;
  min-width: 0;
}
.folder-name {
  font-size: 14px;
  color: var(--nga-txt0);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.folder-meta {
  margin-top: 2px;
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--nga-txt2);
}
.tag {
  border: 1px solid currentColor;
  border-radius: 3px;
  padding: 0 3px;
  line-height: 1.4;
}
.tag.default {
  color: var(--nga-color-highlight);
}
.tag.public {
  color: var(--nga-color-link);
}
.folder-edit.el-button {
  padding: 2px;
  height: auto;
  color: var(--nga-txt2);
  flex-shrink: 0;
}
.folders-tip {
  margin: 8px 4px 4px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--nga-txt2);
}
.topics {
  flex: 1;
  min-width: 0;
}
.topics-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}
.current-name {
  font-size: 15px;
  font-weight: 600;
  color: var(--nga-txt0);
}
.muted {
  font-size: 12px;
  color: var(--nga-txt2);
}
.err {
  margin-bottom: 12px;
}
.subject {
  font-size: 14px;
  cursor: pointer;
  word-break: break-word;
}
.denied-text {
  font-size: 13px;
  color: var(--nga-txt2);
}
.st-badge {
  margin-left: 4px;
  padding: 0 3px;
  font-size: 11px;
  color: var(--nga-color-highlight);
  border: 1px solid currentColor;
  border-radius: 3px;
}
.st-badge.floor {
  color: var(--nga-color-link);
}
/* 楼层正文：默认折叠到约 4 行，展开后完整显示（BBCode 渲染成富文本，可能含图片/引用） */
.floor-body {
  position: relative;
  margin-top: 4px;
  padding: 4px 8px;
  max-height: 6.4em;
  overflow: hidden;
  font-size: 13px;
  line-height: 1.6;
  background: var(--nga-bg2);
  border-left: 2px solid var(--nga-border1);
  border-radius: 3px;
}
.floor-body.expanded {
  max-height: none;
}
.floor-body::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  height: 2.4em;
  background: linear-gradient(transparent, var(--nga-bg2) 85%);
  pointer-events: none;
}
.floor-body.expanded::after {
  display: none;
}
/* 表格里不放原尺寸大图，避免单行撑到几屏 */
.floor-body :deep(img) {
  max-width: 100%;
  max-height: 120px;
  object-fit: contain;
}
.floor-toggle {
  display: inline-block;
  margin-top: 2px;
  font-size: 12px;
  color: var(--nga-color-link);
  cursor: pointer;
}
.floor-hint {
  display: block;
  margin-top: 2px;
  font-size: 12px;
  color: var(--nga-txt2);
}
.floor-hint.is-error {
  color: var(--el-color-danger);
}
.author {
  font-size: 13px;
}
.author.nga-link {
  cursor: pointer;
}
.time {
  margin-top: 2px;
}
.lastposter {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pager {
  display: flex;
  justify-content: center;
  margin-top: 14px;
}
.edit-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.edit-options {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.edit-tip {
  margin: 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--nga-txt2);
}
@media (max-width: 768px) {
  .body {
    flex-direction: column;
  }
  .folders {
    width: 100%;
  }
}
</style>
