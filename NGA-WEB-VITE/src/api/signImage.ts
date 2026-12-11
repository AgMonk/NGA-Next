/**
 * SignImageApi — 签名图片（用户中心「编辑签名」里的图片区，2.11）
 *
 * 契约来源：官方 `imgEdit.js:1470-1600`（`commonui.saveFile`）+ `common.js:6313-6340`
 * （签名弹窗调用 `saveFile(e, uid, …, 1)`，故 `opt=1`）。
 *
 * 三步：
 * 1. **取编辑上下文**：`GET nuke.php?__lib=set_sign&__act=get_edit&uid=&opt=1&__output=3`
 *    → `data[1]` = `checksum`；`data[2]` = `upload_base`
 *    （形如 `https://img8.nga.cn/attach.php?checksum=xxx&opt=`，含 checksum 段）。
 * 2. **列已有图片**：`GET <upload_base>&func=uget&uid=&__output=1`
 *    → `data.thumbs`（制表符分隔的文件串）+ `data.base`（基址）。
 * 3. **上传/删除**：都走 `<upload_base>&func=uupload&uid=&__output=1`
 *    - 上传：multipart 字段 `upload_file_base64_1=<data:image/...;base64,…>`，
 *      另带 `opt=1` / `checksum`；图片**不能超过 15360K**（官方 `imgEdit.js:1543`）；
 *    - 删除：`GET <upload_base>&func=uupload&opt=16&uid=&del=<文件名>`
 *      （文件名去掉 `.t.jpg` 后缀与 `[img]` 包裹，官方 `imgEdit.js:1494-1500`）。
 *
 * 插入签名用的值是短名 `[img].u/<文件名>[/img]`（官方 `userfile2Short` =
 * `.u/` + 路径末段，`common.js:4093`；`.t.jpg` 循环去掉）。
 *
 * ⚠️ 上传端点不在 `bbs.nga.cn`，与头像同一套 `/upload` 反代（请求带账号 Cookie）。
 */
import { NgaApiError, parseEnvelope, rawRequest } from './http'
import { parseJsLiteral } from './jsLiteral'
import { useAccountsStore } from '@/stores/accounts'

/** 签名图片（列表项） */
export interface SignImage {
  /** 完整展示地址（`base + 文件串`） */
  url: string
  /** 插入签名用的短名（`.u/<文件名>`） */
  short: string
  /** 服务端文件名（删除用，不含 `.t.jpg`） */
  name: string
}

/** 编辑上下文 */
export interface SignImageContext {
  checksum: string
  /**
   * 上传端点（**保留** checksum 查询段，官方 `getck` 只去掉 `checksum=` 用于展示，
   * 上传时仍单独带 `checksum` 字段；这里保留原始串，实际请求改走 `/upload`）。
   */
  uploadBase: string
}

function pick(data: unknown, index: number): unknown {
  if (Array.isArray(data)) return data[index]
  if (data && typeof data === 'object') return (data as Record<string, unknown>)[String(index)]
  return undefined
}

/** 取签名图片编辑上下文（`set_sign get_edit`，`opt=1`） */
export async function fetchSignImageContext(uid: string | number): Promise<SignImageContext> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'set_sign', __act: 'get_edit', uid, opt: 1, __output: 3, __inchst: 'UTF8' },
    'GET',
  )
  const data = parseEnvelope<unknown>(payload)
  const checksum = String(pick(data, 1) ?? '')
  const uploadBase = String(pick(data, 2) ?? '')
  if (!checksum || !uploadBase) {
    throw new NgaApiError('无法获取签名图片上传参数（可能不是本人账号或未登录）')
  }
  return { checksum, uploadBase }
}

/**
 * 文件串 → 展示地址 + 插入短名。
 *
 * 官方 `nn(v, bs)`：`r = bs + v`（展示）、`sv = userfile2Short(v).replace('.t.jpg','')`
 * （插入签名），`userfile2Short` = `.u/` + 末段（`common.js:4093`）。
 */
export function signImageOf(file: string, base: string): SignImage {
  const f = file.trim()
  const url = `${base}${f}`
  const name = (f.split('/').pop() ?? f).replace(/\.t\.jpg$/i, '')
  return { url, short: `.u/${name}`, name }
}

/** 列已有签名图片（`func=uget`，制表符分隔 + base） */
export async function listSignImages(ctx: SignImageContext, uid: string | number): Promise<SignImage[]> {
  const uploadUrl = ctx.uploadBase
  const qs = uploadUrl.includes('?') ? uploadUrl.slice(uploadUrl.indexOf('?')) : ''
  const acc = useAccountsStore().active
  const resp = await fetch(`/upload${qs}&func=uget&uid=${uid}&__output=1`, {
    headers: acc
      ? { 'X-Nga-Account': JSON.stringify({ uid: acc.uid, uname: acc.uname, cid: acc.cid }) }
      : {},
  })
  if (!resp.ok) throw new NgaApiError(`签名图片列表失败：HTTP ${resp.status}`)
  const text = await resp.text()
  let payload: unknown
  try {
    payload = parseJsLiteral(text)
  } catch {
    throw new NgaApiError(`签名图片列表失败：无法解析响应（${text.slice(0, 120)}）`)
  }
  const p0 = payload as Record<string, unknown> | null
  if (p0?.error !== undefined) {
    const e = p0.error
    throw new NgaApiError(String((e as Record<string, unknown>)?.['0'] ?? e ?? '签名图片列表失败'))
  }
  const data = (p0?.data ?? {}) as Record<string, unknown>
  const thumbs = String(data.thumbs ?? '')
  const base = String(data.base ?? '')
  return thumbs
    .split('\t')
    .map((s) => s.trim())
    .filter(Boolean)
    .map((f) => signImageOf(f, base))
}

/** 上传一张签名图片（dataURL；官方单文件上限 15360K） */
export async function uploadSignImage(
  ctx: SignImageContext,
  uid: string | number,
  dataUrl: string,
): Promise<void> {
  const qs = ctx.uploadBase.includes('?')
    ? ctx.uploadBase.slice(ctx.uploadBase.indexOf('?'))
    : ''
  const form = new FormData()
  form.append('upload_file_base64_1', dataUrl)
  form.append('opt', '1')
  form.append('checksum', ctx.checksum)
  form.append('uid', String(uid))
  form.append('__output', '1')

  const acc = useAccountsStore().active
  const resp = await fetch(`/upload${qs}&func=uupload&uid=${uid}&__output=1`, {
    method: 'POST',
    body: form,
    headers: acc
      ? { 'X-Nga-Account': JSON.stringify({ uid: acc.uid, uname: acc.uname, cid: acc.cid }) }
      : {},
  })
  if (!resp.ok) throw new NgaApiError(`签名图片上传失败：HTTP ${resp.status}`)
  const text = await resp.text()
  let payload: unknown
  try {
    payload = parseJsLiteral(text)
  } catch {
    throw new NgaApiError(`签名图片上传失败：无法解析响应（${text.slice(0, 120)}）`)
  }
  const p0 = payload as Record<string, unknown> | null
  if (p0?.error !== undefined) {
    const e = p0.error
    throw new NgaApiError(String((e as Record<string, unknown>)?.['0'] ?? e ?? '签名图片上传失败'))
  }
  const data = p0?.data as unknown
  const first = Array.isArray(data) ? data[0] : (data as Record<string, unknown> | undefined)?.['0']
  // 成功形态 data[0].url（同头像）；容错：无 url 但无 error 也算成功
  if (first && typeof first === 'object' && !(first as Record<string, unknown>).url) {
    const msg = (first as Record<string, unknown>).msg
    if (msg) throw new NgaApiError(String(msg))
  }
}

/** 删除一张签名图片（`opt=16`，`del=<文件名>`） */
export async function deleteSignImage(
  ctx: SignImageContext,
  uid: string | number,
  name: string,
): Promise<void> {
  const qs = ctx.uploadBase.includes('?')
    ? ctx.uploadBase.slice(ctx.uploadBase.indexOf('?'))
    : ''
  const del = name.replace(/^\[img\]|\[\/img\]$/g, '').replace(/\.t\.jpg$/i, '')
  const acc = useAccountsStore().active
  const resp = await fetch(
    `/upload${qs}&func=uupload&opt=16&uid=${uid}&__output=1&del=${encodeURIComponent(del)}`,
    {
      method: 'POST',
      headers: acc
        ? { 'X-Nga-Account': JSON.stringify({ uid: acc.uid, uname: acc.uname, cid: acc.cid }) }
        : {},
    },
  )
  if (!resp.ok) throw new NgaApiError(`签名图片删除失败：HTTP ${resp.status}`)
  const text = await resp.text()
  let payload: unknown
  try {
    payload = parseJsLiteral(text)
  } catch {
    return // 删除响应可能是空/非 JSON，无 error 即视为成功
  }
  const p0 = payload as Record<string, unknown> | null
  if (p0?.error !== undefined) {
    const e = p0.error
    throw new NgaApiError(String((e as Record<string, unknown>)?.['0'] ?? e ?? '签名图片删除失败'))
  }
  const data = p0?.data as unknown
  const first = Array.isArray(data) ? data[0] : (data as Record<string, unknown> | undefined)?.['0']
  const msg = (first as Record<string, unknown> | undefined)?.msg
  if (msg) throw new NgaApiError(String(msg))
}