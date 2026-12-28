/**
 * 第三方表情包数据（gitee：AgMonk/nga-common-asset）
 *
 * 数据链路（参考 ts-nga-local `ResourceStore.thirdPartyEmoteCategory`）：
 * 1. `emotes/url.json`：分类 JSON 的绝对地址列表；
 * 2. 各分类 JSON：`{name, groups: [{author, name, data: [{img, name?}]}]}`，
 *    `img` 是 NGA 附件相对路径（`./mon_xxx`，基于 `img.nga.cn/attachments/`），
 *    发帖时以 `[img]./mon_xxx[/img]` 原样插入（官方渲染端原生解析该形态），
 *    本站展示走 `/static/attach/attachments/`（utils/imageUrl.ts 的 attachProxyUrl）。
 *
 * 跨域：gitee raw 文件一律 302 → raw.giteeusercontent.com（两跳均无 CORS 头，
 * 实测 2026-12-11），浏览器直连必被拦；`proxy_redirect` 改写成同源相对路径也会
 * 被 nginx 补成绝对 URL（`$scheme://$host:$server_port`），dev 下照样跨域。
 * 因此统一走站内代理 `/gitee/`，由 nginx **单跳直连** raw.giteeusercontent.com
 * （同路径、不带签名、无 302），见 nginx/nginx.conf.example。
 */
export interface ThirdPartyEmote {
  img: string
  name?: string
}

export interface ThirdPartyEmoteGroup {
  author: string
  name: string
  data: ThirdPartyEmote[]
  source?: string
  version?: string
}

export interface ThirdPartyEmoteCategory {
  name: string
  groups: ThirdPartyEmoteGroup[]
}

const INDEX_URL = '/gitee/AgMonk/nga-common-asset/raw/master/emotes/url.json'

/** 会话级缓存：两个弹窗/表单共用同一份 Promise，全站只拉一次 */
let cachePromise: Promise<ThirdPartyEmoteCategory[]> | undefined

async function fetchJson<T>(url: string, label: string): Promise<T> {
  const res = await fetch(url)
  if (!res.ok) throw new Error(`${label}加载失败：HTTP ${res.status}`)
  return (await res.json()) as T
}

/**
 * 拉取全部分类（url.json → 并行拉各分类）。
 * 失败后清缓存：下次调用（重开弹窗等）可重试；调用方决定失败是否静默。
 */
export function fetchThirdPartyEmoteCategories(): Promise<ThirdPartyEmoteCategory[]> {
  cachePromise ??= (async () => {
    const urls = await fetchJson<string[]>(INDEX_URL, '第三方表情索引')
    return Promise.all(
      urls.map((u) =>
        fetchJson<ThirdPartyEmoteCategory>(u.replace('https://gitee.com', '/gitee'), `第三方表情分类(${u})`),
      ),
    )
  })()
  void cachePromise.catch(() => {
    cachePromise = undefined
  })
  return cachePromise
}

/** 上传页里一张已上传图片 → 第三方表情规范的一项 */
export interface NewEmoteItem {
  /** 附件相对路径（`./mon_...`） */
  img: string
  /** 表情名，留空则不写入 JSON */
  name?: string
}

/**
 * NGA 上传响应里的 `path` 是**目录**（如 `mon_202612/12`），不是完整文件路径；
 * 第三方表情规范要求 `./mon_202612/12/<落盘文件名>` 形态。
 */
export function thirdPartyEmoteImgPath(p: { path: string; name: string }): string {
  const dir = p.path.trim().replace(/^\.?\//, '').replace(/\/+$/, '')
  const file = p.name.trim().replace(/^\/+/, '')
  return dir ? `./${dir}/${file}` : `./${file}`
}

/**
 * 表情包优先使用服务端缩略图，避免第三方加载器直接拉原图。
 *
 * 顺序与用户约定一致：`.thumb.jpg` → `.thumb_s.jpg` → `.thumb_ss.jpg`
 * → `.medium.jpg` → 原图。`thumb` 是上传响应里的 bitmask（官方
 * `post.js` `getDispThumb`）；没有对应位就继续往下顺延。
 */
export function thirdPartyEmotePreferredImgPath(p: {
  path: string
  name: string
  thumb?: string | number
}): string {
  const base = thirdPartyEmoteImgPath(p)
  const t = Number.parseInt(String(p.thumb ?? ''), 10) || 0
  if (t & 32 || t === 1) return `${base}.thumb.jpg`
  if (t & 16 || t === 2) return `${base}.thumb_s.jpg`
  if (t & 8 || t === 3) return `${base}.thumb_ss.jpg`
  if (t & 64) return `${base}.medium.jpg`
  return base
}

/**
 * 生成第三方表情分类 JSON（已上传图片 + 一个分组）。
 *
 * 结构必须与 gitee `nga-common-asset/emotes/*.json` 一致：
 * `{name, groups:[{author,name,data:[{img,name?}]}]}`。
 * `name` 字段留空时整个键省略，避免第三方加载器把空串当表情名。
 */
export function buildThirdPartyEmoteCategory(p: {
  categoryName: string
  author: string
  groupName: string
  items: NewEmoteItem[]
}): ThirdPartyEmoteCategory {
  return {
    name: p.categoryName.trim(),
    groups: [
      {
        author: p.author.trim(),
        name: p.groupName.trim(),
        data: p.items.map((it) => {
          const name = it.name?.trim()
          return name ? { img: it.img.trim(), name } : { img: it.img.trim() }
        }),
      },
    ],
  }
}

/** 分类 JSON → 可直接作为回复正文的 `[code]` 块 */
export function buildThirdPartyEmoteReply(p: Parameters<typeof buildThirdPartyEmoteCategory>[0]): string {
  // 不在 [code] 内外加换行：复制按钮取到的是纯 JSON，不会带首尾空行
  return `[code]${JSON.stringify(buildThirdPartyEmoteCategory(p), null, 2)}[/code]`
}
