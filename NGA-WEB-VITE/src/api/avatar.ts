/**
 * AvatarApi — 头像上传 / 设置 / 删除（用户中心「编辑头像」）
 *
 * 契约来源（`ResourceApi.md` §12、官方 `common.js:283-292`、`imgEdit.js:1295-1465`）：
 *
 * 1. **取编辑上下文**：`GET nuke.php?__lib=set_avatar&__act=get&uid=&edit=1&raw=3`
 *    - `data[0]` = 头像列表串（`|` 分隔，首段为绝对地址，后段为 `.a/<uid>_<n>.<ext>?<ts>` 变体）；
 *    - `data[1]` = `checksum`（上传校验码）；
 *    - `data[2]` = `upload_base`（形如 `https://img8.nga.cn/attach.php?checksum=xxx&opt=`，
 *      官方会去掉其中的 `checksum=` 段，上传时再单独带上）。
 * 2. **上传**：`POST <upload_base>&func=upload&avatar=1&uid=&lite=js&checksum=`，
 *    **全部字段为文本**（FormData），每个头像一项 `n<uid>_<序号>`：
 *    - 已有头像 → 值 `keep`（保留，序号取自 `.a/<uid>_<n>.<ext>` 的 `<n>`）；
 *    - 新上传 → 值 `data:image/...;base64,...`（序号取第一个未占用位，官方上限 5 张）。
 *    响应 `data[0].url` 为「设置」接口要用的头像串。
 * 3. **设置/删除**：`POST nuke.php?__lib=set_avatar&__act=set&uid=&avatar=&disable=&raw=3`
 *    - `avatar` 传上传返回的 url（重设/删单张后重设）；
 *    - **清空头像**传空串（`[实测]` 2026-12-10 已闭环：设置 → 清空）；
 *    - `disable` 为「禁止修改头像 N 天」，仅版主对他人可传，本客户端不传。
 *
 * ⚠️ 上传端点不在 `bbs.nga.cn`，本客户端统一经 `/upload` 反代（nginx 与 vite dev 中间件
 * 均需带账号 Cookie，见 `nginx/nginx.conf.example` 与 `vite.config.ts`）。
 * 服务端可能把 PNG 转成 JPG，**不能假设上传格式与原文件一致**。
 */
import { NgaApiError, parseEnvelope, rawRequest } from './http'
import { parseJsLiteral } from './jsLiteral'
import { avatarUrlsOf } from '@/utils/imageUrl'
import { useAccountsStore } from '@/stores/accounts'

/** 头像编辑上下文 */
export interface AvatarEditInfo {
  /** 当前头像地址（按 `|` 拆好，首段绝对 + 变体文件补全为完整地址） */
  avatars: string[]
  /** 上传校验码 */
  checksum: string
  /**
   * 上传端点（已去掉 `checksum=` 查询段，形如 `https://img8.nga.cn/attach.php?opt=`）。
   * 实际请求改走同源 `/upload`，见 `uploadAvatar`。
   */
  uploadBase: string
}

/** 取 `data` 的第 n 项（兼容数组与数字键对象两种形态） */
function pick(data: unknown, index: number): unknown {
  if (Array.isArray(data)) return data[index]
  if (data && typeof data === 'object') return (data as Record<string, unknown>)[String(index)]
  return undefined
}

/** 头像列表串 → 完整地址数组（复用 `avatarUrlsOf`，`|.a` 变体补全同目录前缀） */
export function parseAvatarList(raw: unknown): string[] {
  const text = typeof raw === 'string' ? raw : ''
  if (!text) return []
  // avatarUrlsOf 按 `|.a` 拆；若服务端给出的是纯 `|` 分隔的绝对地址，也能正确拆
  return avatarUrlsOf(text).filter(Boolean)
}

/** 头像编辑上下文：`set_avatar get&edit=1` */
export async function fetchAvatarEditInfo(uid: string | number): Promise<AvatarEditInfo> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'set_avatar', __act: 'get', uid, edit: 1, raw: 3, __output: 3, __inchst: 'UTF8' },
    'GET',
  )
  const data = parseEnvelope<unknown>(payload)
  const checksum = String(pick(data, 1) ?? '')
  const uploadRaw = String(pick(data, 2) ?? '')
  if (!checksum || !uploadRaw) {
    throw new NgaApiError('无法获取头像上传参数（可能不是本人账号或未登录）')
  }
  // 官方 uploadbase 会去掉 checksum=xxx& 段，上传时再单独作为字段带上
  const uploadBase = uploadRaw.replace(/checksum=[a-z0-9]+&?/i, '')
  return { avatars: parseAvatarList(pick(data, 0)), checksum, uploadBase }
}

/** 从现有头像地址里取「序号」（`.a/<uid>_<n>.<ext>` 或 `/avatars/.../<uid>_<n>.<ext>`） */
export function avatarSlotOf(url: string, uid: string | number): string | undefined {
  const m = new RegExp(`/${uid}_(\\d+)\\.[a-z.]+`, 'i').exec(url)
  return m?.[1]
}

/**
 * 上传头像（可同时保留 / 新增）。
 *
 * @param p.uid      目标用户（只能是自己，服务端按会话校验）
 * @param p.checksum 取上下文拿到的校验码
 * @param p.keep     要保留的现有头像：`key` 为 `<uid>_<序号>` 后缀（绝对地址条目用空串），
 *                   `value` 为 `keep`（站内头像）或原绝对地址（老式/站外条目）
 * @param p.files    新增头像的 dataURL（png/jpeg/gif；官方上限 5 张、单文件 15MB）
 * @returns 上传后的头像串（给 `setAvatar` 用）
 */
export async function uploadAvatar(p: {
  uid: string | number
  checksum: string
  keep?: Array<{ key: string; value: string }>
  files?: string[]
}): Promise<string> {
  const form = new FormData()
  form.append('func', 'upload')
  form.append('avatar', '1')
  form.append('uid', String(p.uid))
  form.append('lite', 'js')
  form.append('checksum', p.checksum)
  form.append('__output', '1')

  const used = new Set<string>()
  for (const item of p.keep ?? []) {
    used.add(item.key)
    form.append(`n${p.uid}_${item.key}`, item.value)
  }
  for (const dataUrl of p.files ?? []) {
    // 官方：从 0 开始找第一个未占用序号（保留项也算占用）
    let slot = 0
    while (used.has(String(slot))) slot++
    used.add(String(slot))
    form.append(`n${p.uid}_${slot}`, dataUrl)
  }

  // 走同源 /upload 反代（nginx / vite dev 中间件注入账号 Cookie 与 Referer）。
  // 查询串照抄官方拼接形态：opt（可空）+ func/avatar/uid/lite/checksum。
  const query = new URLSearchParams({
    opt: '',
    func: 'upload',
    avatar: '1',
    uid: String(p.uid),
    lite: 'js',
    checksum: p.checksum,
  })
  const acc = useAccountsStore().active
  const resp = await fetch(`/upload?${query.toString()}`, {
    method: 'POST',
    body: form,
    headers: acc
      ? { 'X-Nga-Account': JSON.stringify({ uid: acc.uid, uname: acc.uname, cid: acc.cid }) }
      : {},
  })
  if (!resp.ok) throw new NgaApiError(`头像上传失败：HTTP ${resp.status}`)
  const text = await resp.text()
  let payload: unknown
  try {
    // attach.php 的 `__output=1` 是裸 JS 对象字面量（键无引号、值单引号），
    // 可能还带 `window.script_muti_get_var_store=` 前缀，用宽松解析。
    payload = parseJsLiteral(text)
  } catch {
    throw new NgaApiError(`头像上传失败：无法解析响应（${text.slice(0, 120)}）`)
  }
  const p0 = payload as Record<string, unknown> | null
  if (p0?.error !== undefined) {
    const e = p0.error
    throw new NgaApiError(String((e as Record<string, unknown>)?.['0'] ?? e ?? '头像上传失败'))
  }
  const data = p0?.data
  const first = Array.isArray(data) ? data[0] : (data as Record<string, unknown> | undefined)?.['0']
  const url =
    typeof first === 'string'
      ? first
      : String((first as Record<string, unknown> | undefined)?.url ?? '')
  if (!url) throw new NgaApiError(`头像上传失败：服务端未返回地址（${text.slice(0, 120)}）`)
  return url
}

/**
 * 设置头像（`avatar` 为空串即清空所有头像）。
 *
 * @returns 服务端提示文案（官方 `alert(d.data[0])`，实测形如「操作成功」）
 */
export async function setAvatar(
  uid: string | number,
  avatar: string,
  disable?: number,
): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    {
      __lib: 'set_avatar',
      __act: 'set',
      uid,
      avatar,
      disable: disable ?? '',
      raw: 3,
      __output: 3,
      __inchst: 'UTF8',
    },
    'POST',
  )
  const data = parseEnvelope<unknown>(payload)
  const first = pick(data, 0)
  return String(first ?? '操作成功')
}
