/**
 * 自动签到 / 自动完成任务（对齐 nga-kot `worker/AutoCheckInWorker.kt`、`AutoMissionWorker.kt`）
 *
 * 开关**按账号**配置（存 `stores/accounts.ts` 的账号条目里），不是全局设置：
 * 打开应用时对**所有开启开关的已登记账号**各执行一次——与当前标签页用哪个账号无关，
 * 也不需要在标签页之间来回切换。请求通过 `X-Nga-Account` 显式指定账号（`api/http.ts`
 * 的 `account` 参数），因此不会干扰本标签页正在展示的数据。
 *
 * 和 Android 端一样是**一次性、静默**的：应用打开时执行一次，不在后台常驻、不定时轮询；
 * 差异在于失败只提示一次、不重试（Android 用 WorkManager 退避重试）。
 *
 * 只在账号开启了开关时发请求；「已签到 / 无任务」这类无事可做的结果不弹提示，
 * 避免每次开页面都打扰。
 */
import { ElMessage } from 'element-plus'
import { checkMission, fetchCheckIn, fetchMissions, postCheckIn } from '@/api/checkin'
import { useAccountsStore, type NgaAccount } from '@/stores/accounts'

/** 本页面生命周期内已执行过的账号（每个账号只跑一次，失败也不反复重试） */
const ranUids = new Set<string>()
/** 正在执行（防止启动、账号列表变化、手动开关同时触发） */
let running = false
/** 执行期间又被要求（force）跑的账号：本轮结束后补跑，避免连点两个开关时丢一次 */
let queuedUids: string[] | null = null

function errText(e: unknown): string {
  return e instanceof Error ? e.message : String(e)
}

/**
 * 对单个账号执行自动签到 / 自动任务。
 *
 * 顺序与 Android 一致：先查签到状态，今日未签才提交（避免重复签到）；再拉当前
 * 可做的签到任务逐个提交，单个任务失败不中断其余任务。
 */
async function runForAccount(acc: NgaAccount): Promise<string[]> {
  const notes: string[] = []
  if (acc.autoCheckIn) {
    try {
      const before = await fetchCheckIn(acc)
      if (!before.signedToday) {
        const r = await postCheckIn(acc)
        const days = r.info.status?.continued
        notes.push(days ? `已自动签到（连续 ${days} 天）` : `已自动签到：${r.message}`)
      }
    } catch (e) {
      notes.push(`自动签到失败：${errText(e)}`)
    }
  }

  if (acc.autoMission) {
    try {
      const pending = (await fetchMissions(1, 1, acc)).filter((m) => m.checkable)
      if (pending.length) {
        const rewards: string[] = []
        let done = 0
        for (const m of pending) {
          try {
            const r = await checkMission(m.id, acc)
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
  return notes
}

/**
 * 执行自动签到 / 自动任务（遍历所有开启开关的账号）。
 *
 * @param force 为 true 时跳过去重（用户刚打开某账号的开关，希望立刻生效）
 * @param onlyUid 只处理该账号（签到页打开某个账号的开关时用）；省略 = 全部账号
 * @returns 需要展示的提示条目（无事可做时为空数组）
 */
export async function runAutoTasks(force = false, onlyUid?: string): Promise<string[]> {
  const accounts = useAccountsStore()
  const targets = accounts.accounts.filter(
    (a) =>
      (a.autoCheckIn === true || a.autoMission === true) &&
      (!onlyUid || a.uid === onlyUid) &&
      (force || !ranUids.has(a.uid)),
  )
  if (!targets.length) return []
  if (running) {
    // 正在跑：记下来等本轮结束后补跑（force 才有意义；非 force 的重复触发直接忽略）
    if (force) queuedUids = [...new Set([...(queuedUids ?? []), ...targets.map((a) => a.uid)])]
    return []
  }

  running = true
  const notes: string[] = []
  try {
    let batch = targets
    while (batch.length) {
      const multi = batch.length > 1
      for (const acc of batch) {
        const accNotes = await runForAccount(acc)
        // 多账号时前置账号名，避免只看文案分不清是哪个号
        if (multi) notes.push(...accNotes.map((n) => `【${acc.label}】${n}`))
        else notes.push(...accNotes)
        // 失败也记一次：同一账号不必每次刷新页面都重试（用户可手动刷新签到页）
        ranUids.add(acc.uid)
      }
      // 执行期间用户又开了别的账号的开关 → 补跑这些账号
      const queued = queuedUids
      queuedUids = null
      batch = queued
        ? accounts.accounts.filter(
            (a) => queued.includes(a.uid) && (a.autoCheckIn === true || a.autoMission === true),
          )
        : []
    }
  } finally {
    running = false
  }
  return notes
}

/** 顶部导航 / 签到页调用：执行并按结果给一条汇总提示 */
export async function runAutoTasksWithToast(force = false, onlyUid?: string): Promise<void> {
  const notes = await runAutoTasks(force, onlyUid)
  if (!notes.length) return
  const failed = notes.some((n) => n.includes('失败'))
  ElMessage({
    type: failed ? 'warning' : 'success',
    message: notes.join('；'),
    duration: 5000,
    showClose: true,
  })
}
