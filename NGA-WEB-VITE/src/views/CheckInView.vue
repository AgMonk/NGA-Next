<script setup lang="ts">
/**
 * 签到 / 任务页
 *
 * 对应功能点：追踪表 2.3（签到状态查询 / 执行签到）、14.1（任务列表 / 检查完成任务）、
 * 16.1（顶部导航入口）。参考实现：nga-kot `fragment/main/me/CheckInStatusFragment.kt`
 * （签到状态 + 手动签到 + 自动签到开关）、`MissionFragment.kt`（签到任务列表 + 点按完成
 * + 自动任务开关）。
 *
 * - 签到：`check_in get_stat` 取状态（连续 / 总天数 / 上次签到 / 「一句骚话」），
 *   `check_in`（POST）执行签到；`now_day === last_day` 即今日已签，按钮置灰；
 * - 任务：`mission get&available=1&event=1&type=1` 只返回**当前可做**的签到任务，
 *   点「完成任务」走 `mission checkin_count_add&mid=`，回执文案（如「获得声望 N币(61) 1」）
 *   直接展示，然后刷新列表；
 * - 自动：两个开关**按账号**存在 `stores/accounts.ts` 的账号条目上（不是全局设置），
 *   打开某账号的开关时立刻为该账号跑一次；之后每次打开页面 / 新导入账号，由
 *   `utils/autoTask.ts` 对**所有开启开关的账号**各执行一次（与当前标签页用哪个号无关），
 *   对齐 Android 的 AutoCheckIn / AutoMissionWorker。
 *
 * 契约见 `api/checkin.ts` 与 `NGA-WEB-API/documents/MissionApi.md` §5、`AccountApi.md` §1–2。
 */
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  checkMission,
  fetchCheckIn,
  fetchMissions,
  postCheckIn,
  type CheckInInfo,
  type MissionItem,
} from '@/api/checkin'
import { NgaApiError, NgaRateLimitError } from '@/api/http'
import { useAccountsStore } from '@/stores/accounts'
import { runAutoTasksWithToast } from '@/utils/autoTask'
import { fmtRelative, fmtUnixTime } from '@/utils/format'

const accounts = useAccountsStore()

const info = ref<CheckInInfo | null>(null)
const missions = ref<MissionItem[]>([])
const loading = ref(false)
const error = ref('')
/** 签到按钮 loading */
const signing = ref(false)
/** 正在完成的任务 id（按钮 loading） */
const busyMid = ref(0)

/** 错误文案归一：限流 / 业务错误优先用服务端原文 */
function errText(e: unknown): string {
  if (e instanceof NgaRateLimitError || e instanceof NgaApiError) return e.message
  return e instanceof Error ? e.message : String(e)
}

/** 两个接口并行取；任一失败都提示服务端原文，另一个成功的结果照常展示 */
async function load() {
  if (!accounts.active) {
    info.value = null
    missions.value = []
    error.value = '请先在右上角导入账号 Cookie'
    return
  }
  loading.value = true
  error.value = ''
  const [ci, ms] = await Promise.allSettled([fetchCheckIn(), fetchMissions()])
  const errs: string[] = []
  if (ci.status === 'fulfilled') info.value = ci.value
  else {
    info.value = null
    errs.push(`签到状态：${errText(ci.reason)}`)
  }
  if (ms.status === 'fulfilled') missions.value = ms.value
  else {
    missions.value = []
    errs.push(`任务列表：${errText(ms.reason)}`)
  }
  error.value = errs.join('；')
  loading.value = false
}

/** 立即签到（写操作）：成功后用服务端回执提示，并重取状态 */
async function sign() {
  if (signing.value || info.value?.signedToday) return
  signing.value = true
  try {
    const r = await postCheckIn()
    ElMessage.success(
      r.info.status?.continued ? `${r.message}（连续 ${r.info.status.continued} 天）` : r.message,
    )
    await load()
  } catch (e) {
    ElMessage.error(errText(e))
  } finally {
    signing.value = false
  }
}

/** 完成一个任务（写操作）：回执即奖励文案，随后刷新任务列表与签到状态 */
async function complete(m: MissionItem) {
  if (!m.checkable || busyMid.value) return
  busyMid.value = m.id
  try {
    const r = await checkMission(m.id)
    ElMessage.success(r.message)
    await load()
  } catch (e) {
    ElMessage.error(errText(e))
  } finally {
    busyMid.value = 0
  }
}

/** 开关按账号保存；打开时立刻为该账号执行一次，让开关马上见效 */
function setAuto(uid: string, patch: { autoCheckIn?: boolean; autoMission?: boolean }) {
  accounts.setAuto(uid, patch)
  if (patch.autoCheckIn === true || patch.autoMission === true) void applyAuto(uid)
}

function toggleCheckIn(uid: string, v: string | number | boolean) {
  setAuto(uid, { autoCheckIn: v === true })
}

function toggleMission(uid: string, v: string | number | boolean) {
  setAuto(uid, { autoMission: v === true })
}

/** 只为指定账号跑一次（当前账号的话顺便刷新本页数据） */
async function applyAuto(uid: string) {
  await runAutoTasksWithToast(true, uid)
  if (uid === accounts.activeUid) await load()
}

/** 任务状态文本：可完成 / 已完成 */
function missionState(m: MissionItem): { label: string; type: 'warning' | 'success' } {
  return m.checkable ? { label: '可完成', type: 'warning' } : { label: '已完成', type: 'success' }
}

/** 有效期文案（服务端两个时间戳都可能为 0/缺失） */
function periodOf(m: MissionItem): string {
  if (!m.startTime && !m.endTime) return ''
  return `${m.startTime ? fmtUnixTime(m.startTime) : '不限'} ~ ${m.endTime ? fmtUnixTime(m.endTime) : '不限'}`
}

watch(
  () => accounts.activeUid,
  () => void load(),
  { immediate: true },
)
</script>

<template>
  <div class="checkin-page">
    <div class="toolbar">
      <span class="page-title">签到 / 任务</span>
      <span class="hint">签到状态、立即签到，以及当前可做的签到任务</span>
      <div class="spacer" />
      <el-button size="small" :loading="loading" :disabled="!accounts.active" @click="load">
        刷新
      </el-button>
    </div>

    <el-alert v-if="error" :title="error" type="error" show-icon :closable="false" />

    <!-- 签到 -->
    <section v-loading="loading" class="card">
      <div class="card-head">
        <span class="card-title">签到</span>
        <el-tag v-if="info" :type="info.signedToday ? 'success' : 'warning'" size="small">
          {{ info.signedToday ? '今日已签到' : '今日未签到' }}
        </el-tag>
        <span v-if="info?.today" class="muted">今天 {{ info.today }}</span>
        <div class="spacer" />
        <el-button
          type="primary"
          size="small"
          :loading="signing"
          :disabled="!accounts.active || !info || info.signedToday"
          @click="sign"
        >
          {{ info?.signedToday ? '今日已签到' : '立即签到' }}
        </el-button>
      </div>

      <p v-if="info?.message" class="saying">「{{ info.message }}」</p>

      <div v-if="info?.status" class="stats">
        <div class="stat">
          <span class="stat-label">连续签到</span>
          <span class="stat-value">{{ info.status.continued ?? 0 }} 天</span>
        </div>
        <div class="stat">
          <span class="stat-label">总签到</span>
          <span class="stat-value">{{ info.status.sum ?? 0 }} 天</span>
        </div>
        <div class="stat">
          <span class="stat-label">上次签到</span>
          <span class="stat-value" :title="fmtUnixTime(info.status.lastTime)">
            {{ fmtUnixTime(info.status.lastTime) }}
            <span v-if="info.status.lastTime" class="muted">
              （{{ fmtRelative(info.status.lastTime) }}）
            </span>
          </span>
        </div>
        <div class="stat">
          <span class="stat-label">上次连续</span>
          <span class="stat-value">{{ info.status.lastContinued ?? 0 }} 天</span>
        </div>
        <div class="stat">
          <span class="stat-label">上次签到日</span>
          <span class="stat-value">{{ info.lastDate || '—' }}</span>
        </div>
        <div class="stat">
          <span class="stat-label">金币 / N币</span>
          <span class="stat-value">
            {{ info.money?.money ?? '—' }} / {{ info.money?.moneyN ?? '—' }}
          </span>
        </div>
      </div>
      <p v-else-if="!loading && !error" class="muted">暂无签到状态</p>

      <p class="tip">
        「今日是否已签到」按服务端的天数序号判断（<code>now_day === last_day</code>，UTC 日界）。
      </p>
    </section>

    <!-- 任务 -->
    <section v-loading="loading" class="card">
      <div class="card-head">
        <span class="card-title">任务</span>
        <span class="muted">签到任务（event=1 / type=1），服务端只返回当前可做的</span>
      </div>

      <ul v-if="missions.length" class="mission-list">
        <li v-for="m in missions" :key="m.id" class="mission">
          <div class="mission-head">
            <span class="mission-name">{{ m.name || `任务 ${m.id}` }}</span>
            <el-tag :type="missionState(m).type" size="small">{{ missionState(m).label }}</el-tag>
            <div class="spacer" />
            <span v-if="m.count !== undefined" class="muted">
              连续 {{ m.count }} 次 · 总计 {{ m.total ?? 0 }} 次
            </span>
            <el-button
              type="primary"
              size="small"
              :loading="busyMid === m.id"
              :disabled="!m.checkable || busyMid !== 0"
              @click="complete(m)"
            >
              完成任务
            </el-button>
          </div>

          <p v-if="m.stat" class="mission-stat">{{ m.stat }}</p>

          <div class="mission-meta">
            <span v-if="periodOf(m)" class="muted">有效期：{{ periodOf(m) }}</span>
            <span v-if="m.completedTime" class="muted">完成时间：{{ fmtUnixTime(m.completedTime) }}</span>
            <span v-if="m.lastCountTime" class="muted">
              上次完成：{{ fmtUnixTime(m.lastCountTime) }}
            </span>
          </div>

          <el-collapse v-if="m.detail" class="mission-detail">
            <el-collapse-item title="任务条件与奖励" :name="m.id">
              <pre class="pre-line">{{ m.detail }}</pre>
            </el-collapse-item>
          </el-collapse>
        </li>
      </ul>
      <el-empty
        v-else-if="!loading"
        description="暂无可用任务（签到任务完成后当天不再返回）"
        :image-size="56"
      />
    </section>

    <!-- 自动 -->
    <section class="card">
      <div class="card-head">
        <span class="card-title">自动</span>
        <span class="muted">按账号配置；每次打开页面时对所有开启的账号各执行一次</span>
      </div>

      <div v-for="a in accounts.accounts" :key="a.uid" class="auto-row">
        <span class="auto-label">
          {{ a.label }}
          <span class="muted">（UID {{ a.uid }}）</span>
        </span>
        <el-tag v-if="a.uid === accounts.activeUid" size="small" type="info">当前标签页</el-tag>
        <div class="spacer" />
        <el-switch
          :model-value="a.autoCheckIn === true"
          active-text="自动签到"
          @change="(v) => toggleCheckIn(a.uid, v)"
        />
        <el-switch
          :model-value="a.autoMission === true"
          active-text="自动完成任务"
          @change="(v) => toggleMission(a.uid, v)"
        />
      </div>

      <el-empty
        v-if="!accounts.accounts.length"
        description="还没有导入账号（右上角导入 Cookie）"
        :image-size="56"
      />

      <p class="tip">
        <b>自动签到</b>先查 <code>check_in get_stat</code>，今日未签才提交 <code>check_in</code>（不会重复签到）；
        <b>自动完成任务</b>拉取该账号当前可做的签到任务并逐个提交 <code>mission checkin_count_add</code>。
        开关跟着账号存（不随标签页），所以对一个账号打开后，无论当前标签页用哪个号都会执行。
      </p>
      <p class="tip">
        自动执行是一次性的（不像 Android 用 WorkManager 定时重试），失败只提示一次；
        需要立刻重试时点上方「刷新」或手动签到 / 完成任务。
      </p>
    </section>
  </div>
</template>

<style scoped>
.checkin-page {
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
.muted {
  font-size: 12px;
  color: var(--nga-txt2);
}
.card {
  margin-top: 12px;
  padding: 12px 14px;
  background: var(--nga-bg1);
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
}
.card-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.card-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--nga-txt0);
}
.saying {
  margin: 10px 0 0;
  font-size: 13px;
  color: var(--nga-color-highlight);
}
.stats {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(190px, 1fr));
  gap: 10px 16px;
  margin-top: 12px;
}
.stat {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.stat-label {
  font-size: 12px;
  color: var(--nga-txt2);
}
.stat-value {
  font-size: 13px;
  color: var(--nga-txt0);
}
.tip {
  margin: 10px 0 0;
  font-size: 12px;
  color: var(--nga-txt2);
  line-height: 1.7;
}
.tip code {
  font-size: 12px;
}
.mission-list {
  list-style: none;
  margin: 10px 0 0;
  padding: 0;
}
.mission {
  padding: 10px 0;
  border-top: 1px solid var(--nga-border2);
}
.mission:first-child {
  border-top: none;
  padding-top: 0;
}
.mission-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.mission-name {
  font-size: 14px;
  color: var(--nga-txt0);
}
.mission-stat {
  margin: 6px 0 0;
  font-size: 12px;
  color: var(--nga-txt1);
  white-space: pre-line;
}
.mission-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 4px;
}
.mission-detail {
  margin-top: 6px;
}
.pre-line {
  margin: 0;
  font-family: inherit;
  font-size: 12px;
  color: var(--nga-txt1);
  white-space: pre-line;
}
.auto-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px solid var(--nga-border2);
}
.card-head + .auto-row {
  border-top: none;
  padding-top: 0;
}.auto-label {
  font-size: 13px;
  color: var(--nga-txt0);
}
@media (max-width: 768px) {
  .toolbar .hint {
    display: none;
  }
}
</style>
