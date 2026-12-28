<script lang="ts">
/**
 * BBCode AST 渲染器（D3）
 *
 * 输入来自 `@/utils/bbscode` 的 parse() AST。按标签规范名分发：
 * - 样式/引用/列表/表格/代码/折叠/图片/表情/内部链接等常用标签真实渲染；
 * - `img`/`flash`/`media` 混用按**地址后缀**分派（图 / mp4 弹窗播放 / 音频 / 链接）；
 *   `iframe` 按 ts-nga-local 的方式内嵌站内附件、bilibili 换官方播放器；
 * - `dice` 按官方 `bbscode.js` 口径求值（种子 = authorId + topicId + postId，见
 *   `utils/bbscode/dice`）并渲染成带边框的结果框；缺上下文（三个 id 全 0）时同样按种子 0
 *   求值，与 Android 共享库 `BbsCodeDice` 同参同结果；非法表达式降级灰色占位；
 * - album 走轮播/相册组件；crypt 等降级为占位文本；
 * - 未知标签降级为原文文本。
 *
 * **站内链接识别**（utils/ngaLink）：`[url]` 与正文裸链只要指向 NGA 站点
 * （read.php?tid/pid、thread.php?fid/stid、forum.php、nuke.php?func=ucp 等），
 * 一律改写为本站路由并由 vue-router 站内跳转；非 NGA 域名才在新标签页打开。
 * `[tid]`/`[fid]`/`[stid]`/`[uid]` 各自的站内路由保持原样；`[pid=<pid>[,tid[,page]]]`
 * 一律走 **to=1 定位**（page 是旧页码快照，不可靠 → query.pid 由详情页换算真实页码）。
 *
 * 图片统一走 `/static/attach/`、`/static/res/` 代理（toProxyUrl），点击预览用
 * Element Plus `el-image` 的预览层（同一楼层内的图片可左右翻页）。
 *
 * 实现为**渲染函数组件**（defineComponent + setup 返回 render）：VNode 数组
 * 无法用 `<component :is>` 渲染（:is 只接受组件定义或标签名），渲染函数形式
 * 天然支持递归 AST。样式用全局选择器（.bbs-render 前缀隔离，无 scoped）。
 * 全部渲染逻辑位于 setup 闭包内（useRouter 须在 setup 上下文调用）。
 */
import { computed, defineComponent, Fragment, h, type Component, type PropType, type VNode } from 'vue'
import { RouterLink, useRouter, type RouteLocationRaw } from 'vue-router'
import { ElIcon, ElImage, ElMessage, ElTooltip } from 'element-plus'
import { CopyDocument, Download } from '@element-plus/icons-vue'
import { parse, type BbscodeNode, type TagNode } from '@/utils/bbscode'
import { fetchReplyLocation } from '@/api/topicRead'
import { explainInvisibleReply, floorLocationFailureText } from '@/api/replyDiagnosis'
import { resolveUserByNameOrUid } from '@/api/user'
import { anonymousUidDisplay } from '@/utils/anonymous'
import { toProxyUrl } from '@/utils/imageUrl'
import { displaySrc, imageExhausted, reportImageError } from '@/utils/imageSource'
import { downloadBlob } from '@/utils/profileExport'
import {
  describeActionError,
  imageBbcodeOf,
  imageDownloadName,
  originalImageCandidates,
} from '@/utils/bodyImage'
import { parseNgaLink, splitNgaLinks } from '@/utils/ngaLink'
import { smileBbcodeOf, smileUrlOf } from '@/utils/smiles'
import { mediaKindOf, mediaNameOf } from '@/utils/media'
import { isBiliUrl } from '@/utils/bili'
import BrokenImage from '@/components/BrokenImage.vue'
import BiliEmbed from '@/components/BiliEmbed.vue'
import AlbumBlock from '@/components/AlbumBlock.vue'
import RandomBlockCarousel from '@/components/RandomBlockCarousel.vue'
import { randomBlockAttachNamesOf, randomBlockHasLayout, randomBlockImagesOf } from '@/utils/bbscode/randomBlock'
import { evaluateDice } from '@/utils/bbscode/dice'
import { normalizeReplyTemplate } from '@/utils/bbscode/replyTemplate'
import { extractQuoteTemplateHeader, type QuoteTemplateHeader } from '@/utils/bbscode/quoteTemplate'
import { usePidPeekStore } from '@/stores/pidPeek'
import { useVideoPlayerStore } from '@/stores/videoPlayer'

interface RenderOptions {
  /** 文本节点是否把 NGA 站内裸链识别成链接（链接标签内部关闭，避免嵌套 <a>） */
  linkify?: boolean
}

export default defineComponent({
  name: 'BbsCodeRender',
  props: {
    /** BBCode 原文；为空且无 nodes 时不渲染 */
    bbcode: { type: String, default: undefined },
    /** 已解析的 AST（优先于 bbcode）；降级 HTML 模式传空 */
    nodes: { type: Array as PropType<BbscodeNode[]>, default: undefined },
    /**
     * `[pid]` 旁 `+` 按钮的接管回调（参数为 pid）。
     *
     * 不传时点 `+` 打开全局速览弹窗（`stores/pidPeek`）；回复速览弹窗内部传入自己的
     * 回调，把新取的回复插到**当前块上方**，而不是重置整个弹窗。
     */
    pidPlus: { type: Function as PropType<(pid: number) => void>, default: undefined },
    /** 楼中楼/热评：剥掉开头的「Reply to … Post by … (时间)」模板（用户要求 2026-12-10） */
    stripReplyTo: { type: Boolean, default: false },
    /**
     * 骰子种子上下文（`[dice]`）：官方 `bbscode.js` 的 `arg.authorId` / `arg.tId` / `arg.pId`。
     * 三者相加即骰子初始种子——同一楼层每次渲染结果必须一致，所以由调用方传入楼层自身
     * 的作者 / 主题 / 楼层 id；无法提供时保持 0（与 Android 引擎缺省口径一致）。
     */
    authorId: { type: Number, default: 0 },
    topicId: { type: Number, default: 0 },
    postId: { type: Number, default: 0 },
  },
  setup(props) {
    const router = useRouter()
    const pidPeek = usePidPeekStore()
    const videoPlayer = useVideoPlayerStore()

    /** BBCode 预处理（回复模板归一/匿名名/换行占位），只做一次 */
    const preparedBbcode = computed(() => {
      let bbcode = props.bbcode
      if (!bbcode) return ''
      // 回复模板归一（对齐 Android JPC ReplyTemplate.normalize）：
      // - stripReplyTo（楼中楼评论/引用预览）：剥掉开头「Reply to … Post by … (时间)」模板；
      // - 其它位置：`[b]Reply to …[/b]` 整段套进 `[quote]`，交给渲染层按模板头特殊渲染；
      // - 匿名 uid 模板转中文匿名名，裸 `#anony_<hex>` 兜底替换。
      bbcode = normalizeReplyTemplate(bbcode, props.stripReplyTo)
      // 真实换行 → NL 占位（\x07）：parser 仅把 \x07 识别为 newline 节点，裸 \n 会
      // 落入 TextNode 且被 HTML 空白折叠（<br> 由 parse 内部 preprocess 归一）
      return bbcode.replace(/\r\n?/g, '\n').replace(/\n/g, '\x07')
    })

    /** 解析后的 AST（props.nodes 优先） */
    const parsedNodes = computed<BbscodeNode[]>(() => {
      if (props.nodes) return props.nodes
      const src = preparedBbcode.value
      if (!src) return []
      return parse({ source: src, options: { preserveHtmlEntities: true } }).children
    })

    /**
     * 媒体类标签（`img` / `flash` / `media`）的**地址**。
     *
     * - `[img=W,H]url[/img]`：参数是显示尺寸，地址在 children；
     * - `[flash=video]url[/flash]`、`[media=audio]url[/media]`：参数是**类型提示**（官方
     *   `bbscode.js:3579`），地址在 children；
     * - `[flash]url[/flash]`、`[media]url[/media]`、`[flash]http://…[/flash]`：地址可能落在
     *   参数位（`[flash=URL]` 这种老写法）也可能在 children，两个位置都兜住。
     */
    function mediaUrlOf(node: TagNode): { url: string; dims?: RegExpExecArray } {
      const value = (node.params.value ?? '').trim()
      const dims = /^(\d+)[,x](\d+)$/i.exec(value)
      if (dims) return { url: textOf(node.children).trim(), dims }
      // 类型提示不是地址
      if (/^(video|audio)$/i.test(value)) return { url: textOf(node.children).trim() }
      return { url: (value || textOf(node.children)).trim() }
    }

    /**
     * 正文图片：`display` 是页面上实际加载的地址（可带官方缩略图后缀），
     * `preview` 是点击放大时使用的原图地址（去掉 `.medium/.thumb*` 后缀）。
     */
    interface ImageEntry {
      display: string
      preview: string
    }

    /** 官方缩略图后缀（`post.js` `getDispThumb`）→ 原图地址 */
    function originalImageUrl(url: string): string {
      return url.replace(/\.(?:medium|thumb|thumb_s|thumb_ss)\.jpg$/i, '')
    }

    /** 收集本楼层内的全部图片（渲染顺序）→ el-image 预览可左右翻页 */
    function collectImages(nodes: BbscodeNode[], out: ImageEntry[] = []): ImageEntry[] {
      for (const n of nodes) {
        if (n.type !== 'tag') continue
        // `[img]` 与混用的 `[flash]`/`[media]`：后缀是图片（或 `[img]` 且后缀未知）都进预览列表
        if (n.name === 'img' || n.name === 'flash' || n.name === 'media') {
          const raw = mediaUrlOf(n).url
          const kind = mediaKindOf(raw)
          const isImage = n.name === 'img' ? kind !== 'video' && kind !== 'audio' : kind === 'image'
          if (!isImage) continue
          const src = displaySrc(raw)
          if (src) {
            out.push({ display: src, preview: displaySrc(originalImageUrl(raw)) ?? src })
          }
          continue
        }
        // code/urlreplace 内部是原文，不参与图片预览
        if (n.name === 'code' || n.name === 'urlreplace') continue
        collectImages(n.children, out)
      }
      return out
    }

    const imageEntries = computed(() => collectImages(parsedNodes.value))
    const previewSrcs = computed(() => imageEntries.value.map((i) => i.preview))

    /** pid → to=1 定位 → 站内跳转到目标页锚点 */
    async function jumpToPid(pid: number) {
      try {
        const loc = await fetchReplyLocation(pid)
        await router.push({
          name: 'topic-read',
          params: { tid: String(loc.tid) },
          query: { page: String(loc.page) },
          hash: `#P${loc.pid || pid}`,
        })
      } catch {
        // 定位失败是请求/数据问题，不能报成「功能暂未开放」（会把用户引向错误结论）；
        // 先发一次只读 reply prepare 问服务端原因，问不出再回退「找不到对应楼层」。
        const reason = await explainInvisibleReply(pid)
        ElMessage.warning(floorLocationFailureText(reason))
      }
    }

    /**
     * `[pid]` 后面的 `+`：查看这条回复的正文。
     *
     * 弹窗里自己渲染的正文也走本组件，此时由弹窗传入 `pidPlus`（插到该块上方）；
     * 页面里的正文没有回调，直接开弹窗。
     */
    function onPidPlus(pid: number) {
      if (props.pidPlus) props.pidPlus(pid)
      else pidPeek.open(pid)
    }

    function textOf(children: BbscodeNode[]): string {
      return children.map((c) => (c.type === 'text' ? c.content : '')).join('')
    }

    /**
     * 版头块（`[fixsize]` / `[style]`）里的换行要去掉。
     *
     * 官方 parseFix 区域内的 `<br>` 在管线里是 `\x00` 占位符（浏览器当空字符忽略），
     * 不会真的产生换行；本站保留 `<br>` 会把绝对定位子块整体往下挤（实测
     * tid=38789197：遮罩图从 y=0 掉到 y=27、卡片高度多出 8~17px）。
     */
    function dropBlankNodes(nodes: BbscodeNode[]): BbscodeNode[] {
      return nodes.filter(
        (n) => n.type !== 'newline' && !(n.type === 'text' && n.content.trim() === ''),
      )
    }

    // ================= 版头排版：[fixsize] / [style] =================

    /**
     * 官方 `ubbcode.parseFix`（`NGA-OFFICIAL-JS/data/bbscode.js:1467`）的移植。
     *
     * 游戏版面的「版头」整块排版只靠这两个标签：`[fixsize height 19.3 width 90 153
     * background #080605]` 给出定高外框，内部一串 `[style left 1 top 0.5]` /
     * `[style width 19 padding 0 0]` 用**绝对定位 + em 尺寸**把徽标、按钮、卡片、
     * 背景图叠出来。以前这里把二者都渲染成普通 `<div>`，版面直接塌成流式（图片
     * 全部堆在左上、整块高度丢失），看起来和官方完全不一样。
     *
     * 官方 em 基准是正文 13px，这里统一换算成 px，避免本站字号不同导致尺寸漂移。
     */
    const FIX_EM = 13

    /** `[fixsize]` / `[style]` 的空格交替参数里被官方识别为 key 的单词 */
    const FIX_KEYS = new Set([
      // fixsize
      'width', 'height', 'background',
      // style
      'rotate', 'scale', 'margin', 'padding', 'clear', 'float',
      'top', 'right', 'bottom', 'left', 'align',
      'border-radius', 'line-height', 'line', 'font', 'innerHTML', 'src',
      'extendtop', 'color', 'background-repeat', 'filter-drop-shadow',
      'dybg', 'parentfitwidth', 'aligntobottom', 'randprop',
    ])

    /** 无值开关型 key（`[style parentfitwidth padding 0 0]`） */
    const FIX_BOOL_KEYS = new Set(['parentfitwidth', 'aligntobottom', 'extendtop', 'randprop'])

    /** 每个 key 最多吃几个 value（官方按 key 特判） */
    const FIX_VALUE_LIMIT: Record<string, number> = {
      width: 2, // fixsize: width 90 153 → width + max-width
      background: 2, // fixsize: background #080605 #080605
      font: 3, // style: font 2 #fff serif
      margin: 4,
      padding: 4,
    }

    interface SpaceArgs {
      /** 是否有该 key（布尔开关型 key 也记 true） */
      has: (key: string) => boolean
      /** 该 key 的全部值（按出现顺序） */
      values: (key: string) => string[]
      first: (key: string) => string | undefined
    }

    /** 按官方 switch-case 的「key value key value…」顺序解析参数 */
    function parseSpaceArgs(raw: string | undefined): SpaceArgs {
      const map = new Map<string, string[]>()
      const tokens = (raw ?? '')
        .replace(/^=/, '')
        .split(/[\s,]+/)
        .filter(Boolean)
      for (let i = 0; i < tokens.length; i++) {
        const key = tokens[i].toLowerCase()
        if (!FIX_KEYS.has(key)) continue
        const list = map.get(key) ?? []
        map.set(key, list)
        if (FIX_BOOL_KEYS.has(key)) continue
        const limit = FIX_VALUE_LIMIT[key] ?? 1
        while (i + 1 < tokens.length && list.length < limit) {
          const next = tokens[i + 1].toLowerCase()
          if (FIX_KEYS.has(next)) break
          list.push(tokens[++i])
        }
      }
      return {
        has: (key) => map.has(key),
        values: (key) => map.get(key) ?? [],
        first: (key) => map.get(key)?.[0],
      }
    }

    /** em → px（官方基准 13px）；带 `%` 原样保留；`auto` 原样保留 */
    function emPx(raw: string | undefined): string | undefined {
      if (raw == null) return undefined
      const t = raw.trim()
      if (!t) return undefined
      if (t === 'auto') return 'auto'
      const n = Number.parseFloat(t)
      if (!Number.isFinite(n)) return undefined
      if (t.endsWith('%')) return `${n}%`
      return `${n * FIX_EM}px`
    }

    function emNum(raw: string | undefined): number {
      if (raw == null) return 0
      const n = Number.parseFloat(raw)
      return Number.isFinite(n) ? n : 0
    }

    function hexColor(raw: string | undefined): string | undefined {
      return raw && /^#[0-9a-fA-F]{3,8}$/.test(raw.trim()) ? raw.trim() : undefined
    }

    /** `[style]` 参数 → CSS（含 `dybg` 背景图的尺寸/位置） */
    function styleCssOf(args: SpaceArgs): Record<string, string> {
      const css: Record<string, string> = { display: 'inline-block' }
      const transforms: string[] = []

      const rotate = emNum(args.first('rotate'))
      if (rotate) transforms.push(`rotate(${rotate}deg)`)
      const scale = emNum(args.first('scale'))
      if (scale) transforms.push(`scale(${scale})`)

      for (const box of ['margin', 'padding'] as const) {
        const vals = args.values(box).map((v) => emPx(v)).filter((v): v is string => !!v)
        if (vals.length) css[box] = vals.join(' ')
      }

      if (args.first('clear') === 'both') css.clear = 'both'
      const float = args.first('float')
      if (float === 'left' || float === 'right') css.float = float

      for (const pos of ['top', 'right', 'bottom', 'left'] as const) {
        const v = emPx(args.first(pos))
        if (v) {
          css.position = 'absolute'
          css[pos] = v
        }
      }
      if (args.has('aligntobottom')) {
        css.position = 'absolute'
        if (!css.bottom) css.bottom = '0'
      }

      const align = args.first('align')
      if (align === 'justify-all') {
        css.textAlign = 'justify'
      } else if (align === 'center' || align === 'left' || align === 'right') {
        css.textAlign = align
      }

      for (const prop of ['border-radius', 'line-height'] as const) {
        const v = emPx(args.first(prop))
        if (v) css[prop] = v
      }
      for (const prop of ['width', 'height'] as const) {
        const v = emPx(args.first(prop))
        if (v) css[prop] = v
      }

      // font：字号（em）+ 可选颜色/字体族
      const fontVals = args.values('font')
      if (fontVals.length) {
        const size = emPx(fontVals[0])
        if (size) css.fontSize = size
        for (const extra of fontVals.slice(1)) {
          const color = hexColor(extra)
          if (color) css.color = color
          else if (extra === 'serif') css.fontFamily = 'serif'
        }
      }

      const bg = hexColor(args.first('background'))
      if (bg) css.background = bg
      const color = hexColor(args.first('color'))
      if (color) css.color = color

      const repeat = args.first('background-repeat')
      if (repeat != null) css.backgroundRepeat = emNum(repeat) ? 'repeat' : 'no-repeat'

      const shadow = args.first('filter-drop-shadow')
      if (shadow) {
        const co = /#[0-9a-fA-F]{3,8}/.exec(shadow)?.[0]
        if (co) {
          const nums = shadow
            .replace(co, '')
            .match(/-?[\d.]+%?/g)
            ?.map((n) => (n.endsWith('%') ? n : `${n}em`))
          if (nums?.length) css.filter = `drop-shadow(${nums.join(' ')} ${co})`
        }
      }

      // dybg：背景图（可随鼠标平移）。格式：缩放%;x%;y%;横向活动;纵向活动;./附件路径
      const dybg = args.first('dybg')
      if (dybg) {
        const segs = dybg.split(';')
        const path = segs.find((s) => /^\.\//.test(s))
        const nums = segs.filter((s) => /^-?[\d.]+%?$/.test(s))
        const url = path ? displaySrc(path) : undefined
        if (url) {
          css.backgroundImage = `url("${url}")`
          if (nums[0]) css.backgroundSize = `${emNum(nums[0])}%`
          css.backgroundPosition = `${nums[1] ?? '0%'} ${nums[2] ?? '0%'}`
          css.backgroundRepeat = 'no-repeat'
          css.transition = 'background-position 0.1s linear'
        }
      }

      if (transforms.length) css.transform = transforms.join(' ')
      return css
    }

    /** `[style src]`：官方把该 div 直接换成 `<img>`（地址必须是附件相对路径） */
    const FIX_SRC_RE = /^\.\/[a-zA-Z0-9_/.-]+\.(?:jpg|jpeg|png|svg|webp)$/

    /** `[code]` 块右上角的「复制全部」：复制原文，不含 code 标签本身 */
    function copyCode(text: string) {
      if (!text) {
        ElMessage.warning('代码为空')
        return
      }
      void navigator.clipboard
        .writeText(text)
        .then(() => ElMessage.success('已复制全部代码'))
        .catch((e) => ElMessage.error(`复制失败：${String(e)}`))
    }

    /** 正文图片「复制 BBCode」：地址原样（保留缩略后缀、相对/绝对形态），不带尺寸参数 */
    function copyImageBbcode(rawUrl: string) {
      if (!rawUrl) {
        ElMessage.warning('图片地址为空')
        return
      }
      void navigator.clipboard
        .writeText(imageBbcodeOf(rawUrl))
        .then(() => ElMessage.success('已复制图片 BBCode'))
        .catch((e) => ElMessage.error(`复制失败：${describeActionError(e)}`))
    }

    /** 正文图片「保存原图」：先去缩略后缀取原图，fetch → blob → a[download]；代理/直连依次兜底 */
    async function saveOriginalImage(rawUrl: string) {
      const candidates = originalImageCandidates(rawUrl)
      if (!candidates.length) {
        ElMessage.warning('图片地址无效')
        return
      }
      const name = imageDownloadName(rawUrl)
      let lastErr: unknown
      for (const target of candidates) {
        try {
          const resp = await fetch(target, { credentials: 'omit', mode: 'cors' })
          if (!resp.ok) throw new Error(`HTTP ${resp.status}`)
          const blob = await resp.blob()
          if (!blob.size) throw new Error('响应内容为空')
          downloadBlob(name, blob)
          ElMessage.success('已保存原图')
          return
        } catch (e) {
          lastErr = e
        }
      }
      ElMessage.error(`保存原图失败：${describeActionError(lastErr)}`)
    }

    /** 悬浮操作区里的单个按钮（图标 + 文案），点击不冒泡到图片预览 */
    function imageActionButton(
      icon: Component,
      label: string,
      title: string,
      onClick: (e: MouseEvent) => void,
    ): VNode {
      return h(
        'button',
        {
          type: 'button',
          class: 'bb-img-action',
          title,
          onClick: (e: MouseEvent) => {
            e.preventDefault()
            e.stopPropagation()
            onClick(e)
          },
        },
        [h(ElIcon, { class: 'bb-img-action-icon' }, () => h(icon)), h('span', label)],
      )
    }

    /**
     * 站内路由链接：直接渲染成 `router-link`（普通左键站内跳转，
     * 带修饰键时由 RouterLink 交还浏览器开新标签，与原来的手写判断等价）。
     * 路由解析失败（参数缺失等）由 RouterLink 自行处理，这里不再预先 resolve。
     */
    /**
     * 链接文字两端的中括号（对齐官方 `bbscode.js` `writelink` / `[uid]` 的渲染口径）：
     * 官方渲染器给每个链接的锚内容外包 `[` 与 `]` 两个 `span.apd`，这里用同样的文本节点包一层。
     */
    function withLinkBrackets(children: VNode[] | string): VNode[] {
      const inner = typeof children === 'string' ? [h('span', children)] : children
      return [h('span', { class: 'bb-link-bracket' }, '['), ...inner, h('span', { class: 'bb-link-bracket' }, ']')]
    }

    function internalAnchor(loc: RouteLocationRaw, children: VNode[] | string): VNode {
      return h(
        RouterLink,
        {
          to: loc,
          class: 'bb-link',
          // 站内跳转后关掉「回复速览」弹窗，否则新页面被弹窗盖住
          onClick: () => pidPeek.close(),
        },
        () => (typeof children === 'string' ? [h('span', children)] : children),
      )
    }

    /**
     * `[@xxx]` / `[at=xxx]` 点击：走用户中心。
     * 规则：@ 后是纯数字时优先按用户名反查，用户名不存在再按 uid（api/user.resolveUserByNameOrUid）。
     */
    async function openMention(name: string) {
      const target = name.trim()
      if (!target) return
      try {
        const uid = await resolveUserByNameOrUid(target)
        pidPeek.close()
        await router.push({ name: 'user-center', params: { uid } })
      } catch {
        ElMessage.warning(`找不到用户「${target}」`)
      }
    }

    /** `[@xxx]` 提及节点：保留原文 `[@xxx]` 作链接文字（官方 bbscode.js:840 同款展示）。 */
    function mentionAnchor(raw: string, name: string): VNode {
      return h(
        'a',
        {
          class: 'bb-link bb-at bb-mention',
          role: 'link',
          tabIndex: 0,
          onClick: (e: MouseEvent) => {
            e.preventDefault()
            e.stopPropagation()
            void openMention(name)
          },
        },
        raw,
      )
    }

    /**
     * 文本节点渲染：识别 `[@用户名]` 提及与 NGA 站内裸链。
     *
     * `[@用户名]` 在官方 `bbscode.js:840` 是文本阶段正则替换成用户中心链接的；
     * 官方正则 `.{2,20}?` 会把中间的 `]` 吞进去，这里用 `[^\]\r\n]{2,30}?` 避免跨段，
     * 上限 30 与发帖 `mention` 字段提取口径一致。
     */
    function renderText(content: string, linkify: boolean): VNode {
      if (!linkify) return h('span', content)
      const re = /\[@([^\]\r\n]{2,30}?)\]/g
      const out: VNode[] = []
      let last = 0
      let hasMention = false
      const pushPlain = (text: string) => {
        if (!text) return
        for (const s of splitNgaLinks(text)) {
          if (s.link) out.push(internalAnchor(s.link, withLinkBrackets(s.text)))
          else out.push(h('span', s.text))
        }
      }
      let m: RegExpExecArray | null
      while ((m = re.exec(content)) !== null) {
        const name = m[1].trim()
        if (!name) continue
        hasMention = true
        pushPlain(content.slice(last, m.index))
        out.push(mentionAnchor(m[0], name))
        last = m.index + m[0].length
      }
      if (!hasMention) {
        const segs = splitNgaLinks(content)
        if (segs.length === 1 && !segs[0].link) return h('span', content)
        return h(
          Fragment,
          segs.map((s) => (s.link ? internalAnchor(s.link, withLinkBrackets(s.text)) : h('span', s.text))),
        )
      }
      pushPlain(content.slice(last))
      return h(Fragment, out)
    }

    /** 列表：children 按 `*` 自闭合标签分组为 li */
    function renderList(node: TagNode): VNode {
      const ordered = node.params.value === '1'
      const groups: BbscodeNode[][] = [[]]
      for (const child of node.children) {
        if (child.type === 'tag' && child.name === '*') groups.push([])
        else groups[groups.length - 1].push(child)
      }
      const items = groups
        .filter((g) => g.length > 0)
        .map((g) => h('li', renderNodes(g)))
      return h(ordered ? 'ol' : 'ul', { class: 'bb-list' }, items)
    }

    /**
     * 表格里的换行/纯空白：官方 `bbscode.js:959` 的表格正则把 `[table]/[tr]/[td]`
     * 前后的空白与换行（`\s*\x07\s*`）一并吞掉。我们不吞就会渲染成 `<br>`，
     * `<br>` 落在 `<table>`/`<tr>` 里会生成匿名行/单元格，把表格行撑开（tid=47523310 4 楼）。
     */
    function isTableBlank(n: BbscodeNode): boolean {
      return n.type === 'newline' || (n.type === 'text' && n.content.trim() === '')
    }

    /** `[table]` / `[tr]` 的子节点：丢掉换行与纯空白，只保留行 / 单元格 */
    function tableKids(children: BbscodeNode[]): VNode[] {
      return children.filter((n) => !isTableBlank(n)).map((n) => renderNode(n))
    }

    /** `[td]` 内容：去掉与 `[td]`、`[/td]` 相邻的换行；单元格内部的换行仍保留为 `<br>` */
    function trimTableEdges(children: BbscodeNode[]): BbscodeNode[] {
      let start = 0
      let end = children.length
      while (start < end && isTableBlank(children[start])) start++
      while (end > start && isTableBlank(children[end - 1])) end--
      return children.slice(start, end)
    }

    /** `[table=80]`：官方按百分比宽度处理（`bbscode.js:998`） */
    function tableWidthStyle(width?: string): Record<string, string> | undefined {
      if (!width) return undefined
      if (/^auto$/i.test(width)) return { width: 'auto' }
      const n = Number(width)
      return Number.isFinite(n) && n > 0 ? { width: `${n}%` } : undefined
    }

    /** `[td=30]` / `[td width=30 colspan=2 rowspan=3 top]`：宽度是百分比，不是 px（官方 tagTd） */
    function cellStyle(p: Record<string, string>): Record<string, string> | undefined {
      const style: Record<string, string> = {}
      if (p.width) {
        if (/^auto$/i.test(p.width)) style.width = 'auto'
        else if (Number.isFinite(Number(p.width))) style.width = `${Number(p.width)}%`
      }
      if (p.verticalAlign) style.verticalAlign = p.verticalAlign
      return Object.keys(style).length ? style : undefined
    }

    /** 媒体地址 → 可播放/可加载地址（`./mon_x` 相对路径走站内附件代理） */
    function mediaSrc(url: string): string {
      return toProxyUrl(url) ?? url
    }

    /**
     * 视频：正文里只渲染**缩略片 + 播放按钮**，点击交给全局弹窗播放（`stores/videoPlayer`）。
     * 不直接内联 `<video controls>`：一页 20 楼多个视频会同时建连接，且会把楼层撑得极高。
     */
    function renderVideo(url: string, name: string): VNode {
      const src = mediaSrc(url)
      return h(
        'div',
        {
          class: 'bb-video',
          title: `播放视频${name ? `：${name}` : ''}`,
          onClick: () => videoPlayer.open(src, name),
        },
        [
          // muted + preload=metadata：只取首帧当封面，不自动出声
          h('video', { class: 'bb-video-thumb', src, preload: 'metadata', muted: true, playsinline: true }),
          h('span', { class: 'bb-video-play', 'aria-hidden': 'true' }, '▶'),
          h('span', { class: 'bb-video-name' }, name || '视频'),
        ],
      )
    }

    /** 音频：直接给原生播放器（体积小、不会同时发起多路请求） */
    function renderAudio(url: string, name: string): VNode {
      return h('audio', { class: 'bb-audio', src: mediaSrc(url), controls: true, preload: 'none', title: name })
    }

    /**
     * 常见视频站 → 官方播放器 iframe 地址（不支持内嵌的站返回 undefined，降级成链接）。
     *
     * B 站由 `BiliEmbed` 组件接管（要按需解析 `b23.tv` 短链），这里只处理
     * 优酷 / 腾讯视频两种「有稳定 embed 域名」的站点。
     */
    function playerIframeOf(url: string): string | undefined {
      const youku = /v\.youku\.com\/v_show\/id_([0-9A-Za-z=]+)\.html/i.exec(url)?.[1]
      if (youku) return `https://player.youku.com/embed/${youku}`
      const qq = /v\.qq\.com\/(?:x\/page|cover\/[0-9A-Za-z]+\/[0-9A-Za-z]+)\/([0-9A-Za-z]+)\.html/i.exec(url)?.[1]
      if (qq) return `https://v.qq.com/txp/iframe/player.html?vid=${qq}`
      return undefined
    }

    /**
     * `[album]` 内的图片地址（官方 `bbscode.js:711-727`）。
     *
     * 两种写法都要收：
     * - 裸地址，每行一张：`[album=标题]https://a.jpg\n./b.jpg[/album]`；
     * - 标签包裹：`[album]…[img]https://a.jpg[/img][url]https://b.jpg[/url]…[/album]`。
     * 只收 `http(s)://` 与 `./` 开头的地址（官方同样只认这两种），去重保序。
     */
    function albumImagesOf(node: TagNode): string[] {
      const out: string[] = []
      const push = (raw: string) => {
        const v = raw.trim()
        if (!v) return
        if (!/^(?:https?:\/\/|\.\/)/i.test(v)) return
        if (!out.includes(v)) out.push(v)
      }
      const walk = (nodes: BbscodeNode[]) => {
        for (const n of nodes) {
          if (n.type === 'text') {
            // 裸地址可能一行多个/制表分隔，按空白切
            for (const tok of n.content.split(/[\s\u3000]+/)) push(tok)
            continue
          }
          if (n.type !== 'tag') continue
          if (n.name === 'img' || n.name === 'url') {
            push(n.params.value ?? '')
            push(textOf(n.children))
            continue
          }
          walk(n.children)
        }
      }
      walk(node.children)
      return out
    }

    /**
     * 相册封面：首图，附件域（含 `./` 相对路径）补 `.thumb.jpg` 取缩略
     * （官方 `bbscode.js:722-724`：`ifUrlAttach(a) && 末尾不是 .thumb.jpg → 追加`）。
     */
    function albumCoverOf(images: string[]): string | undefined {
      const first = images[0]
      if (!first) return undefined
      const isAttach =
        /^\s*\.\//.test(first) ||
        /^https?:\/\/(?:img\d?\.ngacn\.cc|img\d?\.nga\.cn|ngaimg\.178\.com|img\d?\.nga\.178\.com|img\.nga\.donews\.com|img\.nga\.bnbsky\.com|user-file\.nga\.178\.com)\//i.test(
          first,
        )
      return isAttach && !/\.thumb\.jpg$/i.test(first) ? `${first}.thumb.jpg` : first
    }

    /**
     * `img` / `flash` / `media` 统一入口：按**地址后缀**决定图 / 视频 / 音频。
     *
     * - 图片：走原 `[img]` 的 el-image 预览（保留 `[img=W,H]` 显示尺寸）；
     * - 视频：缩略片 + 弹窗播放；
     * - 音频：`<audio controls>`；
     * - **视频站链接**（`[flash]`/`[media]` 里贴 B 站/优酷/腾讯）：内嵌官方播放器；
     * - **后缀不认识**时回退到标签本意：`[img]` 仍按图片处理（老附件路径偶尔没有扩展名，
     *   以前也是照图渲染），`[flash]`/`[media]` 才降级成链接（老 `.swf` 落这里）。
     */
    function renderMedia(node: TagNode): VNode {
      const { url, dims } = mediaUrlOf(node)
      if (!url) return h('span', { class: 'bb-muted' }, `[${node.name}]`)
      if (node.name !== 'img') {
        if (isBiliUrl(url)) return h(BiliEmbed, { url })
        const player = playerIframeOf(url)
        if (player) return h('iframe', { class: 'bb-iframe', src: player, allowfullscreen: true, frameborder: '0', scrolling: 'no' })
      }
      const kind = mediaKindOf(url)
      if (kind === 'video') return renderVideo(url, mediaNameOf(url))
      if (kind === 'audio') return renderAudio(url, mediaNameOf(url))
      if (kind === 'other' && node.name !== 'img') {
        return h('span', { class: 'bb-media-link' }, [
          h(
            'a',
            { href: mediaSrc(url), class: 'bb-link', target: '_blank', rel: 'noopener noreferrer' },
            withLinkBrackets([h('span', mediaNameOf(url) || `[${node.name}]`)]),
          ),
        ])
      }

      // 站外图床（如 i0.hdslb.com 的 GIF）对任何站外 Referer 返回 403，靠 index.html 的
      // `<meta name="referrer" content="no-referrer">` 压制 Referer（缩略图 + 预览层一起生效）。
      const src = displaySrc(url)
      if (!src) return h('span', { class: 'bb-muted' }, '[图片]')
      const style: Record<string, string> = {}
      if (dims) {
        if (Number(dims[1]) > 0) style.width = `${dims[1]}px`
        if (Number(dims[2]) > 0) style.height = `${dims[2]}px`
      }
      // 两条取图路径都失败 → 「裂开的图片」占位（保留 [img=W,H] 的显示尺寸）
      if (imageExhausted(url)) {
        return h(BrokenImage, { style, title: `${node.params.dscp ?? '图片'}加载失败`, 'data-image-text': '[图片]' })
      }
      const index = imageEntries.value.findIndex((i) => i.display === src)
      const image = h(ElImage, {
        // key 跟随最终地址：切换「直连/站内」或失败回退时强制重建组件实例，
        // 否则 el-image 内部的 imageSrc 状态会停留在旧地址（实测：prop 已更新、
        // 内部 <img> 仍是旧 src 且不再重试）
        key: src,
        src,
        class: 'bb-img',
        'data-image-text': '[图片]',
        alt: node.params.dscp ?? url,
        fit: 'scale-down',
        lazy: true,
        style,
        previewSrcList: previewSrcs.value.length ? previewSrcs.value : [src],
        initialIndex: index > 0 ? index : 0,
        previewTeleported: true,
        hideOnClickModal: true,
        // 首选方式失败 → 记进失败表，重渲染时自动换另一种方式（`utils/imageSource.ts`）
        onError: () => reportImageError(url),
      })
      // 悬浮操作区：el-tooltip hover 触发，鼠标可从图片移入 popper 点击按钮；
      // 按钮在 teleported popper 内，不冒泡到图片，点击图片仍走 el-image 预览/翻页
      return h(
        ElTooltip,
        {
          placement: 'bottom',
          trigger: 'hover',
          enterable: true,
          offset: 8,
          showArrow: false,
          hideAfter: 150,
          popperClass: 'bb-img-actions-popper',
        },
        {
          default: () => image,
          content: () =>
            h('div', { class: 'bb-img-actions' }, [
              imageActionButton(
                CopyDocument,
                '复制 BBCode',
                '复制图片 BBCode（地址原样，保留缩略后缀）',
                () => copyImageBbcode(url),
              ),
              imageActionButton(
                Download,
                '保存原图',
                '去掉缩略后缀后下载原图',
                () => void saveOriginalImage(url),
              ),
            ]),
        },
      )
    }

    interface RandomBlockImage {
      raw: string
      display: string
      preview: string
    }

    /** 连续 `[randomblock]` 收集的图片 → 轮播可加载条目（含 `[attach]` 落盘名、去重保序） */
    function randomBlockImageEntries(tags: TagNode[]): RandomBlockImage[] {
      const rawList = new Set<string>([
        ...randomBlockImagesOf(tags),
        ...randomBlockAttachNamesOf(tags),
      ])
      const out: RandomBlockImage[] = []
      const seenDisplay = new Set<string>()
      for (const raw of rawList) {
        const kind = mediaKindOf(raw)
        if (kind === 'video' || kind === 'audio') continue
        const display = displaySrc(raw)
        if (!display || seenDisplay.has(display)) continue
        seenDisplay.add(display)
        out.push({
          raw,
          display,
          preview: displaySrc(originalImageUrl(raw)) ?? display,
        })
      }
      return out
    }

    /**
     * `[randomblock]` 渲染：与 Android / 共享 HTML 引擎对齐。
     * - 含版头布局块或无图片：退回渲染子节点，保持原布局；
     * - 其余按图片列表渲染为轮播图（连续多个随机块由 renderNodes 合并传入）。
     */
    function renderRandomBlock(tags: TagNode[]): VNode {
      if (!randomBlockHasLayout(tags)) {
        const images = randomBlockImageEntries(tags)
        if (images.length) {
          return h(RandomBlockCarousel, {
            images,
            previewSrcList: previewSrcs.value.length
              ? previewSrcs.value
              : images.map((i) => i.preview),
          })
        }
      }
      return h(
        'div',
        { class: 'bb-randomblock-fallback' },
        tags.flatMap((tag) => renderNodes(tag.children)),
      )
    }

    /**
     * 回复/引用模板头的一行特殊渲染（对齐 JPC `QuoteTemplateHeaderRow`）：
     * `回复` 按钮（`[pid]`/`[tid]`，点击走原有楼层/主题跳转）→ `+` 按钮（仅 `pid` 楼层，
     * 打开回复速览）→ 可点用户名（有效 uid 走用户中心）→ `yyyy-MM-dd HH:mm` 时间（不带括号）。
     */
    function renderQuoteTemplateHeader(header: QuoteTemplateHeader): VNode {
      const children: VNode[] = []
      const action = header.action
      if (action) {
        const act = action
        const label = [h('span', '回复')]
        const cls = 'bb-quote-reply-btn'
        if (act.kind === 'topic') {
          children.push(
            h(
              RouterLink,
              {
                to: { name: 'topic-read', params: { tid: String(act.tid) } },
                class: cls,
                onClick: () => pidPeek.close(),
              },
              () => label,
            ),
          )
        } else if (act.tid != null) {
          children.push(
            h(
              RouterLink,
              {
                to: {
                  name: 'topic-read',
                  params: { tid: String(act.tid) },
                  query: { pid: String(act.pid) },
                },
                class: cls,
                onClick: () => pidPeek.close(),
              },
              () => label,
            ),
          )
        } else {
          children.push(
            h(
              'a',
              {
                class: cls,
                href: `#P${act.pid}`,
                onClick: (e: MouseEvent) => {
                  e.preventDefault()
                  void jumpToPid(act.pid).then(() => pidPeek.close())
                },
              },
              label,
            ),
          )
        }
      }
      const floor = header.floor
      if (floor) {
        const pid = floor.pid
        children.push(
          h(
            'button',
            {
              type: 'button',
              class: 'bb-quote-plus',
              title: `查看该回复内容（pid ${pid}）`,
              onClick: (e: MouseEvent) => {
                e.preventDefault()
                e.stopPropagation()
                onPidPlus(pid)
              },
            },
            '+',
          ),
        )
      }
      if (header.uid != null) {
        children.push(
          h(
            RouterLink,
            {
              to: { name: 'user-center', params: { uid: String(header.uid) } },
              class: 'bb-link bb-quote-user',
              onClick: () => pidPeek.close(),
            },
            () => [h('span', header.userName)],
          ),
        )
      } else {
        children.push(h('span', { class: 'bb-quote-user' }, header.userName))
      }
      children.push(h('span', { class: 'bb-quote-time' }, header.time))
      return h('div', { class: 'bb-quote-template-head' }, children)
    }

    /**
     * `[quote]` 渲染（对齐 JPC `QuoteBlock`）：
     * 开头是回复/引用模板头时改画特殊头部行（引用模板加分隔线 + 正文，回复模板无分隔线）；
     * 否则保持原有 `[quote=xxx]`「引用 xxx」头 + 全部子节点。
     */
    function renderQuote(node: TagNode): VNode {
      const template = extractQuoteTemplateHeader(node.children)
      if (template) {
        return h('div', { class: 'bb-quote bb-quote-template' }, [
          renderQuoteTemplateHeader(template),
          template.kind === 'quote' ? h('div', { class: 'bb-quote-divider' }) : null,
          template.body.length
            ? h('div', { class: 'bb-quote-body' }, renderNodes(template.body))
            : null,
        ])
      }
      const value = (node.params.value ?? '').trim()
      return h('div', { class: 'bb-quote' }, [
        value ? h('div', { class: 'bb-quote-head' }, `引用 ${value}`) : null,
        h('div', { class: 'bb-quote-body' }, renderNodes(node.children)),
      ])
    }

    function renderTag(node: TagNode): VNode | string {
      // table/tr/td 自行处理子节点（要剔除换行），randomblock 由轮播 / 回退分支接管，
      // quote 由 renderQuote 识别模板头后只渲染正文，这里不预渲染，避免同一份内容渲染两次
      const isTableTag = node.name === 'table' || node.name === 'tr' || node.name === 'td'
      const kids =
        isTableTag || node.name === 'randomblock' || node.name === 'quote'
          ? []
          : renderNodes(node.children)
      const p = node.params
      const value = p.value ?? ''
      switch (node.name) {
        case 'bold':
          return h('b', kids)
        case 'italic':
          return h('i', kids)
        case 'underline':
          return h('u', kids)
        case 'strikethrough':
          return h('del', kids)
        case 'superscript':
          return h('sup', kids)
        case 'subscript':
          return h('sub', kids)
        case 'color':
          return h('span', { style: { color: value } }, kids)
        case 'size': {
          // 官方两种写法：`[size=4]`（px 基准）与 `[size=130%]`（相对父级百分比，
          // 版头表格的表头就用 130%）。以前直接 Number('130%') = NaN → 字号丢失。
          const raw = value.trim()
          if (/%$/.test(raw)) {
            const n = Number.parseFloat(raw)
            return h('span', { style: { fontSize: Number.isFinite(n) ? `${n}%` : undefined } }, kids)
          }
          const n = Number(raw)
          return h('span', { style: { fontSize: Number.isFinite(n) && n > 0 ? `${n}px` : undefined } }, kids)
        }
        case 'font':
          return h('span', { style: { fontFamily: value } }, kids)
        case 'align': {
          // 官方：[align=left|right|center] → <span style="display:block;text-align:...">
          const map: Record<string, string> = { l: 'left', r: 'right', c: 'center' }
          return h('span', { style: { display: 'block', textAlign: map[value] ?? value } }, kids)
        }
        case 'left':
        case 'right':
          // [l]/[r] 浮动块：官方 bbscode.js:3394 → <span style="display:block" class="left|right">
          // （类名 left/right 即 float:left/right），用于图片靠边排版
          // 例：tid=37938704 主楼 `[r] [img]...[/img][/r]`
          return h('span', { style: { display: 'block', float: node.name } }, kids)
        case 'span':
          return h('span', kids)
        case 'url': {
          const raw = (value || textOf(node.children)).trim()
          const inner = withLinkBrackets(renderNodes(node.children, { linkify: false }))
          const internal = parseNgaLink(raw)
          if (internal) return internalAnchor(internal, inner)
          const href = toProxyUrl(raw) ?? raw
          if (!href) return h('span', { class: 'bb-muted' }, '[链接]')
          return h('a', { href, class: 'bb-link', target: '_blank', rel: 'noopener noreferrer' }, inner)
        }
        case 'img':
        case 'flash':
        case 'media':
          // 三个标签混用（老帖的附件视频写成 `[flash]./x.mp4[/flash]`，也有 `[media]…jpg[/media]`），
          // 一律按**地址后缀**分派：图片 → el-image 预览、mp4 等 → 缩略片 + 弹窗播放、
          // 音频 → <audio>、后缀不认识 → 链接。详见 `utils/media.ts`。
          return renderMedia(node);
        case 'attach': {
          const src = value || textOf(node.children)
          const name = p.filename ?? decodeURIComponent(src.split('/').pop() ?? src)
          if (!src) return h('span', { class: 'bb-muted' }, '[附件]')
          const proxied = toProxyUrl(src)
          return h('a', { href: proxied, target: '_blank', rel: 'noopener noreferrer', class: 'bb-link bb-attach' }, [
            h('span', { class: 'bb-link-bracket' }, '['),
            h('span', { class: 'bb-attach-icon' }, '📎'),
            h('span', name),
            h('span', { class: 'bb-link-bracket' }, ']'),
          ])
        }
        case 'quote':
          return renderQuote(node)
        case 'list':
          return renderList(node)
        case 'table':
          // 官方 `bbscode.js` 的表格正则把 `[table]/[tr]/[td]` 前后的换行一并吞掉；
          // 不吞的话这些换行会变成 `<br>`，在 table/tr 里生成匿名行/单元格，行与行被撑开。
          return h('table', { class: 'bb-table', style: tableWidthStyle(p.width) }, tableKids(node.children))
        case 'tr':
          // 官方 `[tr th]` → `<tr class="th">`（表头行加粗 + 双线底边）
          return h('tr', { class: p.th ? 'th' : undefined }, tableKids(node.children))
        case 'td': {
          const cell = trimTableEdges(node.children)
          return h('td', { style: cellStyle(p), colspan: p.colspan, rowspan: p.rowspan }, renderNodes(cell))
        }
        case 'code': {
          // rawContent 分支内 \x07（换行占位）还原为换行；去掉 code 标签自带的首尾空行
          const codeText = textOf(node.children)
            .replace(/\x07/g, '\n')
            .replace(/^\n+|\n+$/g, '')
          const lineCount = codeText ? codeText.split('\n').length : 0
          const copyButton = h(
            'button',
            {
              type: 'button',
              class: 'bb-code-copy',
              title: '复制 code 标签内的全部内容',
              onClick: (e: MouseEvent) => {
                // 长代码块外层是 <summary>，复制按钮不能触发折叠切换
                e.preventDefault()
                e.stopPropagation()
                copyCode(codeText)
              },
            },
            '复制全部',
          )
          // 超过 10 行默认折叠；短代码块保持原样展开
          if (lineCount > 10) {
            return h('details', { class: 'bb-code-block bb-code-folded' }, [
              h('summary', { class: 'bb-code-bar' }, [
                h('span', { class: 'bb-code-toggle' }, [
                  h('span', { class: 'bb-code-when-closed' }, `展开代码（${lineCount} 行）`),
                  h('span', { class: 'bb-code-when-open' }, '收起代码'),
                ]),
                copyButton,
              ]),
              h('pre', { class: 'bb-code' }, codeText),
            ])
          }
          return h('div', { class: 'bb-code-block' }, [
            h('div', { class: 'bb-code-bar' }, [copyButton]),
            h('pre', { class: 'bb-code' }, codeText),
          ])
        }
        case 'collapse':
          return h('details', { class: 'bb-collapse' }, [
            h('summary', value || '折叠内容'),
            h('div', { class: 'bb-collapse-body' }, kids),
          ])
        case 'randomblock':
          return renderRandomBlock([node])
        case 'heading':
          return h('h4', { class: 'bb-heading' }, kids)
        case 'tid': {
          const tid = value || textOf(node.children)
          return internalAnchor(
            { name: 'topic-read', params: { tid } },
            withLinkBrackets(renderNodes(node.children, { linkify: false })),
          )
        }
        case 'pid': {
          // 官方形态三种：`[pid=<pid>]`、`[pid=<pid>,<tid>]`、`[pid=<pid>,<tid>,<page>]`。
          // ⚠️ `page` 是发帖时快照的页码，楼层增删后不可靠（用户要求，2026-12-09），
          // 故一律走 **to=1 定位**（query.pid → 详情页用 fetchReplyLocation 换算真实页码），
          // 只把 tid 用来保证站内路由能落到正确主题。
          const parts = (value || textOf(node.children))
            .split(',')
            .map((s) => Number(s.trim()))
          const [pid, tid] = parts
          const inner = withLinkBrackets(renderNodes(node.children, { linkify: false }))
          if (Number.isFinite(pid) && pid > 0) {
            // 跳转（原有行为）＋ 尾部「+」按钮（查看该楼正文，不跳页）
            const plus = h(
              'button',
              {
                type: 'button',
                class: 'bb-pid-plus',
                title: `查看该回复内容（pid ${pid}）`,
                onClick: (e: MouseEvent) => {
                  e.preventDefault()
                  e.stopPropagation()
                  onPidPlus(pid)
                },
              },
              '+',
            )
            const anchor = (Number.isFinite(tid) && tid > 0
              ? internalAnchor(
                  { name: 'topic-read', params: { tid: String(tid) }, query: { pid: String(pid) } },
                  inner,
                )
              : h(
                  'a',
                  {
                    class: 'bb-link',
                    href: `#P${pid}`,
                    onClick: (e: MouseEvent) => {
                      e.preventDefault()
                      void jumpToPid(pid).then(() => pidPeek.close())
                    },
                  },
                  inner,
                )) as VNode
            // 带 tid 的站内链接是 router-link，非左键（新标签）保持原样，仅左键左转后关弹窗
            return h('span', { class: 'bb-pid' }, [anchor, plus])
          }
          return h('span', renderNodes(node.children, { linkify: false }))
        }
        case 'fid':
          return internalAnchor(
            { name: 'topic-list', params: { fid: value } },
            withLinkBrackets(renderNodes(node.children, { linkify: false })),
          )
        case 'stid':
          return internalAnchor(
            { name: 'topic-list-set', params: { stid: value } },
            withLinkBrackets(renderNodes(node.children, { linkify: false })),
          )
        case 'uid': {
          const inner = textOf(node.children).trim()
          // 匿名/无效 uid（#anony_ 串或负数，含 `[uid=-1]中文匿名名[/uid]`）：无用户中心可跳，
          // 只显示标签内/换算后的中文匿名名，绝不把 `-1` 或空 uid 拼成用户链接。
          const anonName = anonymousUidDisplay(value, inner)
          if (anonName != null) {
            return h('span', { class: 'bb-at' }, anonName)
          }
          if (!/^\d+$/.test(value) || value === '0') {
            return h('span', { class: 'bb-at' }, inner || value)
          }
          return internalAnchor(
            { name: 'user-center', params: { uid: value } },
            withLinkBrackets(renderNodes(node.children, { linkify: false })),
          )
        }
        case 'smile': {
          // 查 bbscode-smiles 映射（[s::1] / [s:a2:干杯]）；未命中降级为占位文本
          const raw = smileUrlOf(node.rawParams)
          const url = raw ? displaySrc(raw) : undefined
          const smileCode = smileBbcodeOf(node.rawParams) ?? `[s:${value}]`
          if (url && raw) {
            if (imageExhausted(raw)) {
              return h('span', { class: 'bb-smile-fallback', 'data-bbcode': smileCode }, [
                h(BrokenImage, { inline: true, title: '表情加载失败' }),
              ])
            }
            return h('img', {
              src: url,
              class: 'bb-smile',
              'data-bbcode': smileCode,
              alt: `[表情 ${value}]`,
              loading: 'lazy',
              onError: () => reportImageError(raw),
            })
          }
          return h('span', { class: 'bb-muted' }, `[表情:${value}]`)
        }
        case 'atUser': {
          const name = (value || textOf(node.children)).trim()
          if (!name) return h('span', { class: 'bb-at' }, '@')
          return h(
            'a',
            {
              class: 'bb-link bb-at',
              role: 'link',
              tabIndex: 0,
              onClick: (e: MouseEvent) => {
                e.preventDefault()
                e.stopPropagation()
                void openMention(name)
              },
            },
            `@${name}`,
          )
        }
        case 'dice': {
          // 官方 `bbscode.js:685-704`：`[dice]` 不显示原始表达式，而是按种子确定性地掷骰，
          // 输出 `<table class='dice'><b>ROLL : 表达式</b>=明细=<b>总和</b></table>`。
          // 求值口径统一在 `utils/bbscode/dice`（与 Android 同参同结果）；这里还原外观：
          // 表达式段与总和加粗、明细不加粗，米黄底 + 棕色细边 + 深红字的结果框。
          const expr = textOf(node.children)
          const result = evaluateDice(expr, props.authorId, props.topicId, props.postId)
          if (!result.valid || result.total === null) {
            return h('span', { class: 'bb-muted' }, `[骰子: ${result.expression}]`)
          }
          return h('div', { class: 'bb-dice' }, [
            h('b', {}, `ROLL : ${result.expression}`),
            `=${result.breakdown}=`,
            h('b', {}, String(result.total)),
          ])
        }
        case 'crypt':
          return h('span', { class: 'bb-muted' }, '[加密内容]')
        case 'iframe': {
          // 官方 `[iframe(=W,H)]url[/iframe]`（`bbscode.js:751-776`）：参数是**尺寸**，
          // 地址在标签内部；host 需在内嵌白名单里才渲染（官方 `checkIframeTable` 只有
          // wow.178.com / challonge.com / music.163.com）。
          //
          // 本站落地：
          // - B 站（视频页 / 官方播放器页 / b23.tv 短链）→ `BiliEmbed`，尺寸透传；
          // - 优酷 / 腾讯视频 → 官方播放器 iframe；
          // - 站内附件（`./xxx.swf` 等相对路径）→ `/static/attach/…` 内嵌并掐掉脚本；
          // - 其它外链 → **不内嵌**，降级为普通链接（任意站点 iframe 风险不可控）。
          //
          // ⚠️ 参数解析：`[iframe=800,450]` 会被通用 key=value 解析成 `value='800,450'`，
          // 此时地址只能在 children 里，不能把尺寸当地址（否则整楼显示 "800,450" 链接）。
          const dims = /^(\d{1,4})(?:\s*,\s*(\d{1,4}))?$/.exec(value.trim())
          const raw = (dims ? textOf(node.children) : value || textOf(node.children)).trim()
          if (!raw) return h('span', { class: 'bb-muted' }, '[嵌入内容]')
          const frameW = dims?.[1] ? Number(dims[1]) : undefined
          const frameH = dims?.[2] ? Number(dims[2]) : undefined
          // B 站（含 b23.tv 短链与 `player.bilibili.com/player.html?bvid=`，播放器由组件按需解析）
          if (isBiliUrl(raw)) return h(BiliEmbed, { url: raw, width: frameW, height: frameH })
          const player = playerIframeOf(raw)
          if (player) {
            return h('iframe', {
              class: 'bb-iframe',
              src: player,
              allowfullscreen: true,
              frameborder: '0',
              scrolling: 'no',
            })
          }
          if (/^https?:/i.test(raw)) {
            return h(
              'a',
              { href: raw, class: 'bb-link', target: '_blank', rel: 'noopener noreferrer' },
              raw,
            )
          }
          return h('iframe', {
            class: 'bb-iframe',
            src: mediaSrc(raw),
            sandbox: 'allow-same-origin',
            frameborder: '0',
            scrolling: 'no',
          })
        }
        case 'album': {
          // 官方 `bbscode.js:711-737`：每行一张图，首图作封面（附件域取 `.thumb.jpg`），
          // 文案「标题 + 共 N 张图片 点击查看全部」，点击打开相册查看器。
          const images = albumImagesOf(node)
          if (!images.length) return h('span', { class: 'bb-muted' }, '[相册]')
          return h(AlbumBlock, {
            title: value,
            images,
            cover: albumCoverOf(images),
          })
        }
        case 'urlreplace':
          return h('span', textOf(node.children))
        case 'fixsize': {
          // 官方 ubbcode.parseFix：定高外框 + 居中的定宽内框；h 超过 300（或宽高非法）
          // 时不渲染排版，只保留内容（官方此时显示「点击或复制」按钮）。
          const args = parseSpaceArgs(node.rawParams)
          const boxW = emNum(args.first('width'))
          const boxMaxW = emNum(args.values('width')[1])
          const boxH = emNum(args.first('height'))
          const bg = hexColor(args.values('background')[0])
          const bg2 = hexColor(args.values('background')[1])
          const body = renderNodes(dropBlankNodes(node.children))
          if (!(boxW > 0 && boxW < 300 && boxH > 0 && boxH < 300)) return h('div', body)
          return h(
            'div',
            {
              class: 'bb-fixblk',
              style: {
                clear: 'both',
                // 官方外框是 overflow:hidden，内框 min-width 90em（1170px）；
                // 窄窗口下内框比外框宽，这里让外框横向滚动，滚动条落在版头下方
                overflowX: 'auto',
                overflowY: 'hidden',
                width: 'auto',
              },
            },
            [
              h(
                'div',
                {
                  class: 'bb-fixblk-box',
                  style: {
                    overflow: 'hidden',
                    height: `${boxH * FIX_EM}px`,
                    background: bg ?? 'var(--el-fill-color-light)',
                  },
                },
                [
                  h(
                    'div',
                    {
                      class: 'bb-fixblk-inner',
                      style: {
                        margin: 'auto',
                        overflow: 'hidden',
                        position: 'relative',
                        zIndex: '0',
                        height: `${boxH * FIX_EM}px`,
                        ...(boxMaxW > 0
                          ? { maxWidth: `${boxMaxW * FIX_EM}px`, minWidth: `${boxW * FIX_EM}px` }
                          : { width: `${boxW * FIX_EM}px` }),
                        ...(bg2 ? { background: bg2 } : {}),
                      },
                    },
                    body,
                  ),
                ],
              ),
            ],
          )
        }
        case 'style': {
          const args = parseSpaceArgs(node.rawParams)
          const css = styleCssOf(args)
          const src = args.first('src')
          if (src && FIX_SRC_RE.test(src)) {
            const url = displaySrc(src)
            if (url) return h('img', { src: url, style: css, alt: '' })
          }
          return h('div', { class: 'bb-style', style: css }, renderNodes(dropBlankNodes(node.children)))
        }
        case 'parentfitwidth':
        case 'extendtop':
        case 'lessernuke':
          return h('div', kids)
        default:
          // 未知标签：原文降级
          return h('span', { class: 'bb-muted' }, [`[${node.name}${value ? `=${value}` : ''}]`, ...kids])
      }
    }

    function renderNodes(nodes: BbscodeNode[], opts: RenderOptions = {}): VNode[] {
      const out: VNode[] = []
      for (let i = 0; i < nodes.length; i++) {
        const n = nodes[i]
        // 连续的多个 `[randomblock]`（中间允许空行/空白）合并为一个轮播图
        if (n.type === 'tag' && n.name === 'randomblock') {
          const tags: TagNode[] = [n]
          let j = i + 1
          while (j < nodes.length) {
            let k = j
            while (k < nodes.length && isTableBlank(nodes[k])) k++
            const next = nodes[k]
            if (next && next.type === 'tag' && next.name === 'randomblock') {
              tags.push(next)
              j = k + 1
            } else {
              break
            }
          }
          out.push(renderRandomBlock(tags))
          i = j - 1
          continue
        }
        out.push(renderNode(n, opts))
      }
      return out
    }

    /** 块级标签：`[l]/[r]` 浮动块紧邻这些标签时，中间的裸空行应被折叠 */
    const BLOCK_TAGS = new Set([
      'quote', 'align', 'left', 'right', 'list', 'table', 'code', 'collapse',
      'heading', 'randomblock', 'iframe', 'album', 'media', 'flash',
    ])

    /**
     * 顶层空行归一：`[r][img]…[/img][/r]<br/><br/>[quote]…` 这种写法里，两个 `<br>`
     * 会生成空行把引用块往下顶 2 行，浮动图顶部就露出引用框上缘（用户要求
     * 图片应完整落在第三个引用框内）。浮动块本身已经占住这段垂直空间，把其后
     * 紧跟块级标签之间的空行丢掉，块级标签顶端即与浮动块顶端齐平。
     */
    function collapseBlankAfterFloat(nodes: BbscodeNode[]): BbscodeNode[] {
      const out: BbscodeNode[] = []
      for (let i = 0; i < nodes.length; i++) {
        const node = nodes[i]
        out.push(node)
        if (node.type !== 'tag' || (node.name !== 'left' && node.name !== 'right')) continue
        let j = i + 1
        while (j < nodes.length) {
          const t = nodes[j]
          if (t.type !== 'newline' && !(t.type === 'text' && t.content.trim() === '')) break
          j++
        }
        const next = nodes[j]
        if (next && next.type === 'tag' && BLOCK_TAGS.has(next.name)) i = j - 1
      }
      return out
    }

    function renderNode(node: BbscodeNode, opts: RenderOptions = {}): VNode {
      if (node.type === 'text') return renderText(node.content, opts.linkify !== false)
      if (node.type === 'newline') return h('br')
      const out = renderTag(node)
      return typeof out === 'string' ? h('span', out) : out
    }

    return () => {
      // 根为块级容器 + flow-root：浮动块（[l]/[r]）被限制在楼层正文内，
      // 不会溢出到卡片外、也不会影响相邻楼层（div 根避免 block-in-inline 分裂）
      return h('div', { class: 'bbs-render' }, renderNodes(collapseBlankAfterFloat(parsedNodes.value)))
    }
  },
})
</script>

<style>
.bbs-render {
  display: flow-root;
  position: relative;
  line-height: 1.7;
  word-break: break-word;
}
/* 版头定高外框（[fixsize]）：内部子块一律绝对定位，靠外框裁掉溢出；
   窄窗口下内框（min-width 90em）会比外框宽，外框因此可横向滚动 */
.bbs-render .bb-fixblk {
  max-width: 100%;
  scrollbar-width: thin;
  scrollbar-color: rgba(128, 128, 128, 0.55) transparent;
}
/* 定高框按内框固有宽度撑开（窄窗口下比外层宽），外层才有可滚动的内容 */
.bbs-render .bb-fixblk-box {
  width: max-content;
  min-width: 100%;
}
.bbs-render .bb-fixblk::-webkit-scrollbar {
  height: 8px;
}
.bbs-render .bb-fixblk::-webkit-scrollbar-track {
  background: transparent;
}
.bbs-render .bb-fixblk::-webkit-scrollbar-thumb {
  border-radius: 4px;
  background: rgba(128, 128, 128, 0.55);
}
.bbs-render .bb-fixblk::-webkit-scrollbar-thumb:hover {
  background: rgba(128, 128, 128, 0.8);
}
/* 版头里的图片按块级排版：el-image 是 inline-block，行框的下沿空隙会让每个
   [style] 子块凭空高出 8px（官方没有这个空隙） */
.bbs-render .bb-fixblk .el-image,
.bbs-render .bb-fixblk-box .el-image,
.bbs-render .bb-style .el-image {
  display: block;
}
.bbs-render .bb-fixblk img,
.bbs-render .bb-fixblk-box img,
.bbs-render .bb-style img {
  max-width: 100%;
  vertical-align: top;
}
/* `[randomblock]` 轮播图（对齐 Android / 共享 HTML 引擎观感） */
.bbs-render .bb-carousel {
  width: 100%;
  margin: 6px 0;
}
.bbs-render .bb-carousel-stage {
  position: relative;
  width: 100%;
  overflow: hidden;
  border-radius: 6px;
  background: var(--el-fill-color-light);
  touch-action: pan-y;
}
.bbs-render .bb-carousel-track {
  display: flex;
  width: 100%;
  transition: transform 0.3s ease;
  will-change: transform;
}
.bbs-render .bb-carousel-slide {
  display: flex;
  flex: 0 0 100%;
  align-items: flex-start;
  justify-content: center;
  min-width: 0;
}
.bbs-render .bb-carousel-slide .bb-img {
  display: block;
  width: 100%;
}
.bbs-render .bb-carousel-slide .bb-img .el-image__inner {
  width: 100%;
  height: auto;
  max-height: 60vh;
}
.bbs-render .bb-carousel-broken {
  margin: 12px auto;
}
.bbs-render .bb-carousel-badge {
  position: absolute;
  top: 6px;
  right: 6px;
  z-index: 2;
  padding: 2px 6px;
  border-radius: 4px;
  font-size: 11px;
  line-height: 1.4;
  color: #fff;
  background: rgb(0 0 0 / 55%);
  pointer-events: none;
}
.bbs-render .bb-carousel-prev,
.bbs-render .bb-carousel-next {
  position: absolute;
  top: 50%;
  z-index: 2;
  width: 30px;
  height: 30px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  color: #fff;
  background: rgb(0 0 0 / 45%);
  font-size: 20px;
  line-height: 28px;
  text-align: center;
  cursor: pointer;
  transform: translateY(-50%);
}
.bbs-render .bb-carousel-prev {
  left: 6px;
}
.bbs-render .bb-carousel-next {
  right: 6px;
}
.bbs-render .bb-carousel-prev:hover,
.bbs-render .bb-carousel-next:hover {
  background: rgb(0 0 0 / 65%);
}
.bbs-render .bb-carousel-dots {
  display: flex;
  justify-content: center;
  gap: 6px;
  padding: 4px 0 2px;
}
.bbs-render .bb-carousel-dot {
  width: 6px;
  height: 6px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: var(--el-border-color, #dcdfe6);
  cursor: pointer;
}
.bbs-render .bb-carousel-dot.is-active {
  width: 8px;
  height: 8px;
  background: var(--nga-color-primary, #f0a020);
}
.bbs-render .bb-img {
  max-width: 100%;
  border-radius: 3px;
  cursor: zoom-in;
}
.bbs-render .bb-img .el-image__inner {
  max-height: 60vh;
}
/* 正文图片悬浮操作区（el-tooltip popper teleported 到 body，故不带 .bbs-render 前缀） */
.bb-img-actions-popper {
  display: flex;
  gap: 6px;
  padding: 5px;
}
.bb-img-action {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 10px;
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
  background: var(--el-fill-color-blank);
  color: var(--el-color-primary);
  font-size: 12px;
  line-height: 18px;
  cursor: pointer;
}
.bb-img-action:hover {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.bb-img-action-icon {
  font-size: 13px;
}
.bbs-render .bb-smile {
  display: inline-block;
  vertical-align: text-bottom;
}
/* 视频（`[flash]`/`[media]`/`[img]` 里后缀为 mp4 等的地址）：缩略片 + 播放按钮，点击开弹窗 */
.bbs-render .bb-video {
  position: relative;
  display: inline-block;
  max-width: min(100%, 480px);
  margin: 6px 0;
  background: #000;
  border-radius: 4px;
  overflow: hidden;
  cursor: pointer;
  vertical-align: top;
}
.bbs-render .bb-video-thumb {
  display: block;
  max-width: 100%;
  max-height: 60vh;
  pointer-events: none;
}
.bbs-render .bb-video-play {
  position: absolute;
  top: 50%;
  left: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 52px;
  height: 52px;
  padding-left: 4px;
  font-size: 22px;
  color: #fff;
  background: rgb(0 0 0 / 55%);
  border: 1px solid rgb(255 255 255 / 70%);
  border-radius: 50%;
  transform: translate(-50%, -50%);
  pointer-events: none;
}
.bbs-render .bb-video-name {
  position: absolute;
  right: 0;
  bottom: 0;
  left: 0;
  padding: 2px 8px;
  font-size: 12px;
  color: #fff;
  text-align: left;
  background: linear-gradient(transparent, rgb(0 0 0 / 65%));
  pointer-events: none;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}
.bbs-render .bb-video:hover .bb-video-play {
  background: var(--nga-color-primary, #f0a020);
  border-color: var(--nga-color-primary, #f0a020);
}
.bbs-render .bb-audio {
  display: block;
  max-width: min(100%, 420px);
  margin: 6px 0;
}
/* `[iframe]`：站内附件嵌入式内容（脚本能力已被 sandbox 关闭） */
.bbs-render .bb-iframe {
  display: block;
  width: 100%;
  max-width: 892px;
  height: 499px;
  margin: 6px 0;
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
  background: #fff;
}
.bbs-render .bb-media-link {
  display: inline;
}
.bbs-render .bb-link {
  color: var(--nga-color-link, #80c0c0);
  text-decoration: none;
  cursor: pointer;
}
/* `[pid]` 链接 + 尾随「+」按钮（查看该回复内容） */
.bbs-render .bb-pid {
  display: inline;
  white-space: nowrap;
}
.bbs-render .bb-pid-plus {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  vertical-align: baseline;
  width: 1.15em;
  height: 1.15em;
  margin-left: 2px;
  padding: 0;
  font-family: inherit;
  font-size: 0.85em;
  line-height: 1;
  color: var(--nga-txt2, #8a93a6);
  background: transparent;
  border: 1px solid var(--nga-border1, #d6dbe4);
  border-radius: 3px;
  cursor: pointer;
}
.bbs-render .bb-pid-plus:hover {
  color: var(--nga-color-primary);
  border-color: var(--nga-color-primary);
}
.bbs-render .bb-link:hover {
  text-decoration: underline;
}
.bbs-render .bb-quote {
  margin: 6px 0;
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
  background: var(--el-fill-color-light);
  /* ⚠️ 不能设 overflow:hidden：那会让引用块成为 BFC，`[r]/[l]` 浮动图会把
     引用块整体挤窄（图贴在框外）。保持 overflow 可见，浮动块才会叠在引用块
     右侧内部、正文绕排——与官方 `[quote]...[/quote][r][img][/r]` 的观感一致。 */
}
.bbs-render .bb-quote-head {
  font-size: 12px;
  color: var(--nga-txt2, #8a93a6);
  padding: 4px 10px;
  border-bottom: 1px solid var(--el-border-color);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.bbs-render .bb-quote-body {
  padding: 6px 10px;
}
/* 回复/引用模板头（对齐 JPC QuoteTemplateHeaderRow）：回复按钮 + 加号 + 用户名 + 时间 */
.bbs-render .bb-quote-template-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 5px 10px;
  font-size: 12px;
  line-height: 18px;
}
.bbs-render .bb-quote-reply-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  height: 18px;
  padding: 0 4px;
  box-sizing: border-box;
  font-size: 12px;
  line-height: 12px;
  color: var(--nga-color-primary, #3cb5e2);
  border: 1px solid var(--nga-color-primary, #3cb5e2);
  border-radius: 3px;
  text-decoration: none;
  cursor: pointer;
  white-space: nowrap;
}
.bbs-render .bb-quote-reply-btn:hover {
  opacity: 0.85;
  text-decoration: none;
}
.bbs-render .bb-quote-plus {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  width: 18px;
  height: 18px;
  padding: 0;
  box-sizing: border-box;
  font-family: inherit;
  font-size: 12px;
  line-height: 12px;
  color: var(--nga-color-primary, #3cb5e2);
  background: transparent;
  border: 1px solid var(--nga-color-primary, #3cb5e2);
  border-radius: 3px;
  cursor: pointer;
}
.bbs-render .bb-quote-plus:hover {
  opacity: 0.85;
}
.bbs-render .bb-quote-user {
  min-width: 0;
  color: var(--el-text-color-primary, inherit);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.bbs-render a.bb-quote-user {
  color: var(--nga-color-primary, #3cb5e2);
  text-decoration: none;
}
.bbs-render a.bb-quote-user:hover {
  text-decoration: underline;
}
.bbs-render .bb-quote-time {
  flex-shrink: 0;
  font-size: 12px;
  color: var(--nga-txt2, #8a93a6);
  white-space: nowrap;
}
.bbs-render .bb-quote-divider {
  height: 1px;
  background: var(--el-border-color);
}
.bbs-render .bb-code-block {
  margin: 6px 0;
  background: var(--el-fill-color);
  border-radius: 4px;
  overflow: hidden;
}
.bbs-render .bb-code-bar {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  padding: 3px 6px;
  border-bottom: 1px solid var(--el-border-color-lighter);
  list-style: none;
}
.bbs-render .bb-code-bar::-webkit-details-marker {
  display: none;
}
.bbs-render .bb-code-folded > .bb-code-bar {
  cursor: pointer;
}
.bbs-render .bb-code-toggle {
  margin-right: auto;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  user-select: none;
}
.bbs-render .bb-code-when-open {
  display: none;
}
.bbs-render .bb-code-folded[open] .bb-code-when-open {
  display: inline;
}
.bbs-render .bb-code-folded[open] .bb-code-when-closed {
  display: none;
}
.bbs-render .bb-code-copy {
  padding: 1px 8px;
  border: 1px solid var(--el-border-color);
  border-radius: 3px;
  background: var(--el-fill-color-blank);
  color: var(--el-color-primary);
  font-size: 12px;
  line-height: 20px;
  cursor: pointer;
}
.bbs-render .bb-code-copy:hover {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.bbs-render .bb-code {
  margin: 0;
  padding: 8px 10px;
  background: transparent;
  border-radius: 0;
  overflow-x: auto;
  font-size: 13px;
  white-space: pre-wrap;
}
.bbs-render .bb-collapse {
  margin: 6px 0;
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
}
.bbs-render .bb-collapse summary {
  cursor: pointer;
  padding: 4px 10px;
  color: var(--nga-color-link, #80c0c0);
}
.bbs-render .bb-collapse-body {
  padding: 6px 10px;
}
.bbs-render .bb-list {
  margin: 6px 0;
  padding-left: 1.6em;
}
.bbs-render .bb-table {
  border-collapse: collapse;
  margin: 6px 0;
}
.bbs-render .bb-table td {
  border: 1px solid var(--el-border-color);
  padding: 4px 8px;
}
.bbs-render .bb-table tr.th td {
  font-weight: 600;
  border-bottom-width: 2px;
}
/* 骰子（[dice]）：官方 `bbscode.js` 出的是 `<table class='dice'>`，观感为棕边、米黄底、
   深红字的**结果框**；这里还原同一张卡片（色值与 Android 两套引擎的 bb-dice / 旧 App
   `.dice-result` 一致），非法表达式不画框、只出灰色占位。 */
.bbs-render .bb-dice {
  display: block;
  width: fit-content;
  max-width: 100%;
  margin: 6px 0;
  padding: 10px;
  background: #e1c8a7;
  border: 1px solid #b9986e;
  color: #6b2d25;
  font-size: 13px;
  line-height: 1.5;
  overflow-wrap: break-word;
}
.bbs-render .bb-heading {
  margin: 8px 0 4px;
}
.bbs-render .bb-muted {
  color: var(--nga-txt2, #8a93a6);
  font-size: 12px;
}
.bbs-render .bb-at {
  color: var(--nga-color-primary, #3cb5e2);
}
.bbs-render .bb-attach-icon {
  margin-right: 4px;
}
</style>
