/**
 * 自动签到 / 自动完成任务（对齐 nga-kot `worker/AutoCheckInWorker.kt`、`AutoMissionWorker.kt`）
 *
 * 和 Android 端一样是**一次性、静默**的：应用打开（或切换账号）时按设置执行一次，
 * 不在后台常驻、不定时轮询。与 Android 的差异：
 * - 只处理**当前生效账号**（web 端多账号按标签页隔离，见 `stores/accounts.ts`），
 *   不像 Android 那样遍历所有开了开关的账号；
 * - 结果用 `ElMessage` 汇总提示，失败只提示一次、不重试（Android 用 WorkManager 退避重试）。
 *
 * 只在设置开启时发请求；「已签到 / 无任务」这类无事可做的结果不弹提示，避免每次开页面都打扰。
 */
import { ElMessage } from 'element-plus'
import { checkMission, fetchCheckIn, fetchMissions, postCheckIn } from '@/api/checkin'
import { useAccountsStore } from '@/stores/accounts'
import { useSettingsStore } from '@/stores/settings'

/** 已执行过的账号（同一页面生命周期内每个账号只跑一次） */
const ranUids = new Set<string>()
/** 正在执行（防止启动 + 账号切换同时触发） */
let running = false

function errText(e: unknown): string {
  return e instanceof Error ? e.message : String(e)
}

/**
 * 执行自动签到 / 自动任务。
 *
 * @param force 为 true 时跳过去重（用户刚在设置/页面里打开开关，希望立刻生效）
 * @returns 需要展示的提示条目（无事可做时为空数组）
 */
export async function runAutoTasks(force = false): Promise<string[]> {
  const accounts = useAccountsStore()
  const settings = useSettingsStore()
  const uid = accounts.activeUid
  if (!uid) return []
  if (!settings.autoCheckIn && !settings.autoMission) return []
  if (running) return []
  if (!force && ranUids.has(uid)) return []

  running = true
  const notes: string[] = []
  try {
    if (settings.autoCheckIn) {
      try {
        const before = await fetchCheckIn()
        if (!before.signedToday) {
          const r = await postCheckIn()
          const days = r.info.status?.continued
          notes.push(days ? `已自动签到（连续 ${days} 天）` : `已自动签到：${r.message}`)
        }
      } catch (e) {
        notes.push(`自动签到失败：${errText(e)}`)
      }
    }

    if (settings.autoMission) {
      try {
        const pending = (await fetchMissions()).filter((m) => m.checkable)
        if (pending.length) {
          const rewards: string[] = []
          let done = 0
          for (const m of pending) {
            try {
              const r = await checkMission(m.id)
              done += 1
              const reward = r.message.replace(/^获得声望\s*/, '').replace(/[,，]\s*$/, '').trim()
              if (reward) rewards.push(reward)
            } catch {
              // 单个任务失败不中断其余任务
            }
          }
          if (done) notes.push(`已自动完成 ${done} 个任务${rewards.length ? `（${rewards.join('；')}）` : ''}`)
        }
      } catch (e) {
        notes.push(`自动任务失败：${errText(e)}`)
      }
    }

    // 失败也记一次：同一账号不必每次刷新页面都重试（用户可手动刷新签到页）
    ranUids.add(uid)
  } finally {
    running = false
  }
  return notes
}

/** 顶部导航 / 设置页调用：执行并按结果给一条汇总提示 */
export async function runAutoTasksWithToast(force = false): Promise<void> {
  const notes = await runAutoTasks(force)
  if (!notes.length) return
  const failed = notes.some((n) => n.includes('失败'))
  ElMessage({
    type: failed ? 'warning' : 'success',
    message: notes.join('；'),
    duration: 5000,
    showClose: true,
  })
}
