<script lang="ts">
/**
 * BBCode AST 渲染器（D3）
 *
 * 输入来自 `@/utils/bbscode` 的 parse() AST。按标签规范名分发：
 * - 样式/引用/列表/表格/代码/折叠/图片/表情/内部链接等常用标签真实渲染；
 * - media/flash/album/iframe/dice/crypt 等降级为占位文本（本期范围外）；
 * - 未知标签降级为原文文本。
 *
 * 内部链接站内化：tid→`/topic/:tid`、fid→`/forum/:fid`、stid→`/set/:stid`、
 * uid→`/user/:uid`；pid 走 to=1 定位（fetchReplyLocation）后站内跳转。
 * 图片统一走 `/static/attach/`、`/static/res/` 代理（toProxyUrl）。
 *
 * 实现为**渲染函数组件**（defineComponent + setup 返回 render）：VNode 数组
 * 无法用 `<component :is>` 渲染（:is 只接受组件定义或标签名），渲染函数形式
 * 天然支持递归 AST。样式用全局选择器（.bbs-render 前缀隔离，无 scoped）。
 * 全部渲染逻辑位于 setup 闭包内（useRouter 须在 setup 上下文调用）。
 */
import { defineComponent, h, type PropType, type VNode } from 'vue'
import { useRouter } from 'vue-router'
import { parse, type BbscodeNode, type TagNode } from '@/utils/bbscode'
import { fetchReplyLocation, anonymousNameOf } from '@/api/topicRead'
import { toProxyUrl } from '@/utils/imageUrl'
import { smileUrlOf } from '@/utils/smiles'
import { showImagePreview } from '@/utils/imagePreview'
import { notImplemented } from '@/utils/placeholder'

export default defineComponent({
  name: 'BbsCodeRender',
  props: {
    /** BBCode 原文；为空且无 nodes 时不渲染 */
    bbcode: { type: String, default: undefined },
    /** 已解析的 AST（优先于 bbcode）；降级 HTML 模式传空 */
    nodes: { type: Array as PropType<BbscodeNode[]>, default: undefined },
  },
  setup(props) {
    const router = useRouter()

    /** pid → to=1 定位 → 站内跳转到目标页锚点 */
    async function jumpToPid(pid: number) {
      try {
        const loc = await fetchReplyLocation(pid)
        await router.push({
          name: 'topic-read',
          params: { tid: String(loc.tid) },
          query: { page: String(loc.page) },
          hash: `#P${pid}`,
        })
      } catch {
        notImplemented('楼层定位')
      }
    }

    function textOf(children: BbscodeNode[]): string {
      return children.map((c) => (c.type === 'text' ? c.content : '')).join('')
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

    function renderTag(node: TagNode): VNode | string {
      const kids = renderNodes(node.children)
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
          const n = Number(value)
          return h('span', { style: { fontSize: Number.isFinite(n) && n > 0 ? `${n}px` : undefined } }, kids)
        }
        case 'font':
          return h('span', { style: { fontFamily: value } }, kids)
    case 'align': {
      const map: Record<string, string> = { l: 'left', r: 'right', c: 'center' }
      return h('div', { style: { textAlign: map[value] ?? value } }, kids)
    }
    case 'left':
    case 'right':
      // [l]/[r] 浮动块（官方 bbscode.js:3394 → <span class="left|right">），
      // 用于图片靠边排版（如 tid=37938704 主楼 `[r] [img]...[/img][/r]`）
      return h('div', { style: { display: 'block', float: node.name } }, kids)
        case 'span':
          return h('span', kids)
        case 'url': {
          const href = toProxyUrl(value || textOf(node.children)) ?? value
          if (!href) return h('span', { class: 'bb-muted' }, '[链接]')
          if (/^https?:\/\//i.test(href)) {
            return h('a', { href, class: 'bb-link', target: '_blank', rel: 'noopener noreferrer' }, kids)
          }
          return h(
            'a',
            {
              href,
              class: 'bb-link',
              onClick: (e: MouseEvent) => {
                e.preventDefault()
                void router.push(href)
              },
            },
            kids,
          )
        }
    case 'img': {
      // [img]./x[/img] 无参；[img=W,H]./x[/img] 为显示尺寸（宽,高，官方编辑器产物），
      // 参数不是 URL——URL 恒取 children 文本。点击查看大图（原生预览层，utils/imagePreview）。
      const dims = /^(\d+)[,x](\d+)$/i.exec(value)
      const srcRaw = dims ? textOf(node.children) : value || textOf(node.children)
      const src = toProxyUrl(srcRaw.trim())
      if (!src) return h('span', { class: 'bb-muted' }, '[图片]')
      const style: Record<string, string> = {}
      if (dims) {
        if (Number(dims[1]) > 0) style.width = `${dims[1]}px`
        if (Number(dims[2]) > 0) style.height = `${dims[2]}px`
      }
      return h('img', {
        src,
        class: 'bb-img',
        alt: p.dscp ?? srcRaw,
        style,
        loading: 'lazy',
        onClick: () => showImagePreview(src),
      })
    }
        case 'attach': {
          const src = value || textOf(node.children)
          const name = p.filename ?? decodeURIComponent(src.split('/').pop() ?? src)
          if (!src) return h('span', { class: 'bb-muted' }, '[附件]')
          const proxied = toProxyUrl(src)
          return h('a', { href: proxied, target: '_blank', rel: 'noopener noreferrer', class: 'bb-link bb-attach' }, [
            h('span', { class: 'bb-attach-icon' }, '📎'),
            h('span', name),
          ])
        }
        case 'quote':
          return h('div', { class: 'bb-quote' }, [
            value ? h('div', { class: 'bb-quote-head' }, `引用 ${value}`) : null,
            h('div', { class: 'bb-quote-body' }, kids),
          ])
        case 'list':
          return renderList(node)
        case 'table':
          return h('table', { class: 'bb-table' }, kids)
        case 'tr':
          return h('tr', kids)
        case 'td':
          return h('td', { style: p.width ? { width: `${p.width}px` } : undefined }, kids)
        case 'code':
          // rawContent 分支内 \x07（换行占位）还原为换行；pre 包裹下正常显示
          return h('pre', { class: 'bb-code' }, textOf(node.children).replace(/\x07/g, '\n'))
        case 'collapse':
          return h('details', { class: 'bb-collapse' }, [
            h('summary', value || '折叠内容'),
            h('div', { class: 'bb-collapse-body' }, kids),
          ])
        case 'randomblock': {
          const pool = node.children.filter((c: BbscodeNode): c is TagNode => c.type === 'tag')
          const pick = pool.length ? pool[Math.floor(Math.random() * pool.length)] : undefined
          return pick ? renderTag(pick) : h('span', kids)
        }
        case 'heading':
          return h('h4', { class: 'bb-heading' }, kids)
        case 'tid': {
          const tid = value || textOf(node.children)
          return h(
            'a',
            {
              class: 'bb-link',
              href: `/topic/${tid}`,
              onClick: (e: MouseEvent) => {
                e.preventDefault()
                void router.push({ name: 'topic-read', params: { tid } })
              },
            },
            kids,
          )
        }
        case 'pid': {
          const pid = value || textOf(node.children)
          return h(
            'a',
            {
              class: 'bb-link',
              href: '#',
              onClick: (e: MouseEvent) => {
                e.preventDefault()
                void jumpToPid(Number(pid))
              },
            },
            kids,
          )
        }
        case 'fid':
          return h(
            'a',
            {
              class: 'bb-link',
              href: `/forum/${value}`,
              onClick: (e: MouseEvent) => {
                e.preventDefault()
                void router.push({ name: 'topic-list', params: { fid: value } })
              },
            },
            kids,
          )
        case 'stid':
          return h(
            'a',
            {
              class: 'bb-link',
              href: `/set/${value}`,
              onClick: (e: MouseEvent) => {
                e.preventDefault()
                void router.push({ name: 'topic-list-set', params: { stid: value } })
              },
            },
            kids,
          )
    case 'uid': {
      // 匿名/无效 uid（#anony_ 串或负数）：无用户中心可跳，显示文本
      if (value.startsWith('#anony_') || /^-\d+$/.test(value)) {
        const name = anonymousNameOf(value) ?? textOf(node.children) ?? value
        return h('span', { class: 'bb-at' }, name)
      }
      return h(
        'a',
        {
          class: 'bb-link',
          href: `/user/${value}`,
          onClick: (e: MouseEvent) => {
            e.preventDefault()
            void router.push({ name: 'user-center', params: { uid: value } })
          },
        },
        kids,
      )
    }
        case 'smile': {
          // 查 bbscode-smiles 映射（[s::1] / [s:a2:干杯]）；未命中降级为占位文本
          const url = smileUrlOf(node.rawParams)
          if (url) {
            return h('img', { src: url, class: 'bb-smile', alt: `[表情 ${value}]`, loading: 'lazy' })
          }
          return h('span', { class: 'bb-muted' }, `[表情:${value}]`)
        }
        case 'atUser':
          return h('span', { class: 'bb-at' }, `@${value || textOf(node.children)}`)
        case 'dice':
          return h('span', { class: 'bb-muted' }, `🎲 ${textOf(node.children)}`)
        case 'crypt':
          return h('span', { class: 'bb-muted' }, '[加密内容]')
        case 'media':
        case 'flash':
        case 'album':
        case 'iframe':
          return h('span', { class: 'bb-muted' }, `[${node.name} 内容暂不支持预览]`)
        case 'urlreplace':
          return h('span', textOf(node.children))
        case 'fixsize':
        case 'style':
        case 'parentfitwidth':
        case 'aligntobottom':
        case 'extendtop':
        case 'lessernuke':
          return h('div', kids)
        default:
          // 未知标签：原文降级
          return h('span', { class: 'bb-muted' }, [`[${node.name}${value ? `=${value}` : ''}]`, ...kids])
      }
    }

    function renderNodes(nodes: BbscodeNode[]): VNode[] {
      return nodes.map((n) => renderNode(n))
    }

    function renderNode(node: BbscodeNode): VNode {
      if (node.type === 'text') return h('span', node.content)
      if (node.type === 'newline') return h('br')
      const out = renderTag(node)
      return typeof out === 'string' ? h('span', out) : out
    }

    return () => {
      let bbcode = props.bbcode
      if (bbcode) {
        // 预设回复模板套 quote（ts-nga-local BbsCodeNode.ts:247-248 同款）：
        // 官方客户端回复的 `[b]Reply to xxx[/b]` 头部以 quote 块呈现
        bbcode = bbcode.replace(/(\[b]Reply to.+?\[\/b])/g, '[quote]$1[/quote]')
        // 匿名 uid 模板转中文匿名名（ts-nga-local BbsCodeNode.ts:244 同款）
        bbcode = bbcode.replace(/\[uid]\s*(#anony_[^\]]*?)\s*\[\/uid]/gi, (_m, g1: string) => anonymousNameOf(g1.trim()) ?? '')
        // 防御性兜底：任何位置的裸 `#anony_<hex>`（无论是否在 [uid] 内）都转为中文匿名名，
        // 覆盖官方客户端各版模板形态（用户报告模板内 #anony_ 残留，2026-12-09）
        bbcode = bbcode.replace(/#anony_[0-9a-f]{16,}/gi, (m) => anonymousNameOf(m) ?? m)
        // 真实换行 → NL 占位（\x07）：parser 仅把 \x07 识别为 newline 节点，裸 \n 会
        // 落入 TextNode 且被 HTML 空白折叠（<br> 由 parse 内部 preprocess 归一）
        bbcode = bbcode.replace(/\r\n?/g, '\n').replace(/\n/g, '\x07')
      }
      return h(
        'span',
        { class: 'bbs-render' },
        renderNodes(props.nodes ?? (bbcode ? parse({ source: bbcode, options: { preserveHtmlEntities: true } }).children : [])),
      )
    }
  },
})
</script>

<style>
.bbs-render {
  line-height: 1.7;
  word-break: break-word;
}
.bbs-render .bb-img {
  max-width: 100%;
  max-height: 60vh;
  border-radius: 3px;
  cursor: zoom-in;
}
.bbs-render .bb-smile {
  display: inline-block;
  vertical-align: text-bottom;
}
.bbs-render .bb-link {
  color: var(--nga-color-link, #80c0c0);
  text-decoration: none;
  cursor: pointer;
}
.bbs-render .bb-link:hover {
  text-decoration: underline;
}
.bbs-render .bb-quote {
  margin: 6px 0;
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
  background: var(--el-fill-color-light);
  overflow: hidden;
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
.bbs-render .bb-code {
  margin: 6px 0;
  padding: 8px 10px;
  background: var(--el-fill-color);
  border-radius: 4px;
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
