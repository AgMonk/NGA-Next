/**
 * 回复「为什么不可见」诊断（全程只读）
 *
 * 场景：`read.php?pid=<pid>` 拿不到该楼（锚点定位失败、`[pid]` 的回复弹窗空白）时，
 * 客户端只知道"看不到"，不知道原因。`post.php` 的 prepare 会让服务端说出原因：
 * 对目标楼发一次 **`action=reply` 的只读 prepare**，失败信封里带
 * `58:此回复被锁定` 这类文案（实测见 `NGA-WEB-API/documents/PostApi.md` 末节）。
 *
 * ⚠️ **不能用 `action=modify` 诊断**：它先校验归属，非作者一律回
 * `23:只有作者或版主可以修改内容`，真实原因被盖住。`quote` 与 `reply` 等价。
 * ⚠️ prepare 受**发言冷却**（`39:你在N秒后方可发言`）影响，`39`/`2048` 属于
 * "我方状态"而不是"这楼为什么看不见"，故 `explainInvisibleReply` 会把它们过滤掉。
 * ⚠️ 调用方必须只在失败路径调用一次并缓存结果，不要每次渲染都请求。
 */
import { parseEnvelope, rawRequest } from './http'

/** 一条回复的归属（`read.php?pid=` 的 `__T`，该楼不可见时也照常返回） */
export interface ReplyPosition {
  tid: number
  /** 版面 id（个人版面为负） */
  fid: number
}

/** 服务端给出的不可见原因 */
export interface InvisibleReason {
  /** 服务端错误码：`58`=此回复被锁定、`59`=此回复正等待审核、`23`=非作者/版主、`56`=版面 ID 不存在… */
  code?: number
  /** 服务端原文（`__MESSAGE[1]` / `error[0]` 去掉 `code:` 前缀） */
  message: string
  /** 403 信封里 `view_privilege&id=<fid>` 的 fid，可用于展示「所需权限」 */
  privilegeFid?: number
}

function toNumber(v: unknown): number {
  const n = Number(v)
  return Number.isFinite(n) ? n : 0
}

/**
 * 取该楼的归属信息。
 *
 * 关键：**该楼不可见时 `read.php?pid=` 依然返回 `__T{tid,fid,subject}`**
 * （`__R` 无行），所以这里不依赖楼层数据本身。
 */
export async function fetchReplyPosition(pid: number): Promise<ReplyPosition> {
  const payload = await rawRequest('read.php', { pid, __output: 11, __inchst: 'UTF8' })
  const data = parseEnvelope<Record<string, unknown>>(payload)
  const t = data.__T as Record<string, unknown> | undefined
  const tid = toNumber(t?.tid)
  const fid = toNumber(t?.fid)
  if (!tid) throw new Error('该回复已无主题归属（可能整帖已删除）')
  return { tid, fid }
}

/** 从 `view_privilege&__act=view&id=<fid>` 链接里取 fid */
function privilegeFidOf(text: string): number | undefined {
  const m = /view_privilege[^'"<>]*?[?&]id=(-?\d+)/i.exec(text)
  return m ? Number(m[1]) : undefined
}

/**
 * 对目标楼发一次 `action=reply` 只读 prepare，读出服务端给的原因。
 *
 * 返回 `code` 为空表示**服务端没有报错**（该楼其实可回复，说明它本身可见）。
 */
export async function diagnoseInvisibleReply(p: {
  pid: number
  tid: number
  fid: number
}): Promise<InvisibleReason> {
  const payload = await rawRequest(
    'post.php',
    { __output: 8, __inchst: 'UTF8' },
    'POST',
    { action: 'reply', fid: p.fid, tid: p.tid, pid: p.pid },
  )
  const raw = payload as Record<string, unknown> | null
  const data = (raw?.data ?? {}) as Record<string, unknown>

  // `__MESSAGE` 可能是数组，也可能是数字键对象
  const msgRaw = data.__MESSAGE
  const msg = Array.isArray(msgRaw)
    ? msgRaw.map((x) => (x === null || x === undefined ? '' : String(x)))
    : msgRaw && typeof msgRaw === 'object'
      ? Object.keys(msgRaw as Record<string, unknown>)
          .sort((a, b) => Number(a) - Number(b))
          .map((k) => String((msgRaw as Record<string, unknown>)[k] ?? ''))
      : []

  const err = raw?.error
  const errObj =
    err && typeof err === 'object' && !Array.isArray(err) ? (err as Record<string, unknown>) : undefined

  // 文案形如 "58:此回复被锁定"；但 `__MESSAGE` 数字键对象/数组里
  // `0` 可能只是纯数字错误码（实测审核中：`{"0":59,"1":"此回复正等待审核","3":403}`），
  // 此时消息在 `1`。两种形态都要解析，不能只匹配 `code:message`。
  const msgHead = String(msg[0] ?? '').trim()
  const errHead = String(errObj?.['0'] ?? '').trim()
  const head = msgHead || errHead
  const m = /^\s*(\d+)\s*:\s*([\s\S]*)$/.exec(head)
  let code: number | undefined
  let message = ''
  if (m) {
    code = Number(m[1])
    message = m[2].trim()
  } else if (/^\d+$/.test(head)) {
    code = Number(head)
    message = String(msg[1] ?? '').trim()
  } else {
    message = head
  }
  if (!message) message = String(msg[1] ?? '').trim() || (code ? `服务端错误码 ${code}` : '')
  const extra = [msg[2], errObj?.['1'], errObj?.['2']]
    .filter((x) => typeof x === 'string' && x)
    .join(' ')

  return {
    code,
    message,
    privilegeFid: extra ? privilegeFidOf(extra) : undefined,
  }
}

/**
 * 面向 UI 的一站式诊断：解析归属 → 只读 prepare → 过滤"我方状态"错误。
 *
 * @returns 有意义的不可见原因；`undefined` 表示"问不出结论"（未登录、冷却、
 *          网络失败、或服务端其实允许回复），调用方此时应回退到通用提示。
 */
export async function explainInvisibleReply(
  pid: number,
  ctx: { tid?: number; fid?: number } = {},
): Promise<InvisibleReason | undefined> {
  if (!Number.isFinite(pid) || pid <= 0) return undefined
  try {
    let { tid, fid } = ctx
    if (!tid || !fid) {
      const pos = await fetchReplyPosition(pid)
      tid = pos.tid
      fid = pos.fid
    }
    const r = await diagnoseInvisibleReply({ pid, tid, fid })
    // 1 = 未登录、39 = 发言冷却、2048 = 未登录/参数：都不是"这楼为什么看不见"
    if (r.code === 1 || r.code === 39 || r.code === 2048) return undefined
    // 没报错 = 该楼可回复，说明它本身可见，只是页面没渲染/翻页没到位
    if (!r.code) return undefined
    return r
  } catch {
    return undefined
  }
}

/**
 * 楼层定位失败时给用户的提示文案（与 Android `floorLocationFailureText` 对齐）。
 *
 * - 有服务端诊断结论：展示报错原文 `服务端：<code>:<message>`（如 `59:此回复正等待审核`）；
 * - 问不出原因：回退通用提示「找不到对应楼层」。
 */
export function floorLocationFailureText(reason?: InvisibleReason): string {
  if (!reason) return '找不到对应楼层'
  const code = reason.code
  const message = reason.message.trim()
  if (code !== undefined) {
    return message ? `服务端：${code}:${message}` : `服务端错误码 ${code}`
  }
  return message || '找不到对应楼层'
}
