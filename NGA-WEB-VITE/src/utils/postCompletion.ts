/**
 * 发帖正文自动补全规则（供 `PostTextArea.vue` 的 `@codemirror/autocomplete` 使用）
 *
 * 架构参考 ts-nga-local 的 `PostTextArea`：每条规则是 `{ expr, options }`，
 * `expr` 匹配光标前的文本段（`matchBefore`），命中后把 `options` 汇入候选；
 * 候选的 `apply` 自定义插入内容、`info` 渲染预览（色块 / 表情图）。
 *
 * 触发符约定（与 ts-nga-local 一致）：
 * - `[` → BBCode 标签与颜色（`BB_CODE_COMPLETION`，PostTextArea 内置）；
 * - `@` → 官方表情（`officialSmileCompletion()`，父组件传入）；
 * - `#` → 第三方表情（**预留**：数据源就绪后追加一条 `/#…/` 规则即可，
 *   `apply` 插入 `[img]…[/img]`，形态同 ts-nga-local 的 thirdPartyEmote）。
 */
import type { Completion } from '@codemirror/autocomplete'
import type { EditorView } from '@codemirror/view'
import { EditorSelection } from '@codemirror/state'
import { SMILE_GROUPS } from './smiles-data'
import { TOOLBAR_COLORS, inverseText } from './colorContrast'
import { displaySrc } from './imageSource'
import type { ThirdPartyEmoteCategory } from '@/api/thirdPartyEmote'

/** 一条补全规则：`expr` 匹配光标前文本，命中后 `options` 汇入候选 */
export interface CompletionOption {
  expr: RegExp
  options: Array<Completion>
}

/**
 * BBCode 成对标签插入（ts-nga-local 同款）：
 * 把光标前的触发词替换为 `prefix + suffix`，光标停在开标签后；
 * `suffix` 缺右括号（形如 `[/b`）时按上下文自动补 `]`。
 */
export function bbsCodeApply(prefix: string, suffix: string) {
  return (view: EditorView, _completion: Completion, from: number, to: number): void => {
    const text = view.state.doc.toString()
    const insert = prefix + suffix + (suffix && text[to] !== ']' ? ']' : '')
    const anchor = from + prefix.length
    view.dispatch({
      changes: { from, to, insert },
      selection: EditorSelection.range(anchor, anchor),
    })
  }
}

/** 候选预览：色块（背景 = 插入后的颜色，文字取反色） */
function colorSwatch(hex: string): () => HTMLElement {
  return () => {
    const e = document.createElement('span')
    e.textContent = '　　'
    e.style.backgroundColor = hex
    e.style.color = inverseText(hex)
    return e
  }
}

/**
 * 候选预览：表情图。
 *
 * 传**原始地址**（官方 `img4.nga.cn` 绝对地址 / 第三方 `./mon_xxx` 相对路径），
 * 取图方式（直连 / 站内代理）在这里按「设置 - 行为 - 图片加载」现算——
 * 补全候选是加载数据时一次性构建的闭包，渲染时才解析地址，切换设置无需重建候选。
 */
function smileThumb(url: string): () => HTMLElement {
  return () => {
    const e = document.createElement('img')
    e.src = displaySrc(url) ?? url
    e.style.maxHeight = '60px'
    return e
  }
}

/**
 * BBCode / 颜色补全（`[` 触发）：标签清单按本项目 `utils/bbscode/tags.ts`
 * 的支持范围选取常用项；`apply` 插入成对标签，光标停在占位处。
 */
export const BB_CODE_COMPLETION: CompletionOption = {
  expr: /\[[\w=]*/,
  options: [
    { label: '[b]', detail: '粗体', apply: bbsCodeApply('[b]', '[/b') },
    { label: '[i]', detail: '斜体', apply: bbsCodeApply('[i]', '[/i') },
    { label: '[u]', detail: '下划线', apply: bbsCodeApply('[u]', '[/u') },
    { label: '[del]', detail: '删除线', apply: bbsCodeApply('[del]', '[/del') },
    { label: '[sup]', detail: '上标', apply: bbsCodeApply('[sup]', '[/sup') },
    { label: '[sub]', detail: '下标', apply: bbsCodeApply('[sub]', '[/sub') },
    { label: '[h]', detail: '段落标题', apply: bbsCodeApply('[h]', '[/h') },
    { label: '[quote]', detail: '引用框', apply: bbsCodeApply('[quote]', '[/quote') },
    { label: '[code]', detail: '代码框', apply: bbsCodeApply('[code]', '[/code') },
    { label: '[collapse]', detail: '折叠框', apply: bbsCodeApply('[collapse=标题可选]', '[/collapse') },
    { label: '[align]', detail: '对齐', apply: bbsCodeApply('[align=center]', '[/align') },
    { label: '[url]', detail: '链接', apply: bbsCodeApply('[url=地址]', '[/url') },
    { label: '[img]', detail: '图片', apply: bbsCodeApply('[img]', '[/img') },
    { label: '[size]', detail: '字体大小', apply: bbsCodeApply('[size=100%]', '[/size') },
    { label: '[font]', detail: '字体', apply: bbsCodeApply('[font=微软雅黑]', '[/font') },
    { label: '[list]', detail: '列表', apply: bbsCodeApply('[list]\n[*]列表项\n[*]列表项\n', '\n[/list') },
    { label: '[table]', detail: '表格', apply: bbsCodeApply('[table]\n[tr][td]单元格1[td][td]单元格2[td][/tr]', '\n[/table') },
    { label: '[tr]', detail: '表格行', apply: bbsCodeApply('[tr]', '[/tr') },
    { label: '[td]', detail: '表格单元格', apply: bbsCodeApply('[td]', '[/td') },
    { label: '[dice]', detail: '骰子', apply: bbsCodeApply('[dice]1d100', '[/dice') },
    { label: '[tid]', detail: '主题ID', apply: bbsCodeApply('[tid]', '[/tid') },
    { label: '[pid]', detail: '回复ID', apply: bbsCodeApply('[pid]', '[/pid') },
    { label: '[uid]', detail: '用户ID', apply: bbsCodeApply('[uid]', '[/uid') },
    { label: '[fid]', detail: '版面ID', apply: bbsCodeApply('[fid]', '[/fid') },
    { label: '[stid]', detail: '合集ID', apply: bbsCodeApply('[stid]', '[/stid') },
    { label: '[at]', detail: 'At 用户', apply: bbsCodeApply('[at]', '[/at') },
    // 颜色：与工具栏同一套色值（看到的色块 = 插入后正文的颜色）
    ...TOOLBAR_COLORS.map(
      (c): Completion => ({
        label: `[color=${c.value}]`,
        detail: `颜色（${c.label}）`,
        apply: bbsCodeApply(`[color=${c.value}]`, '[/color'),
        info: colorSwatch(c.hex),
      }),
    ),
  ],
}

/**
 * 官方表情补全（`@` 触发，ts-nga-local 同款交互）：
 * 候选 label 为 `@表情描述`（note 缺省退回 code），选中插入 `[s:组:位]`，
 * 右侧 info 面板展示表情图。数据来自静态 `SMILE_GROUPS`（自动生成表）。
 */
export function officialSmileCompletion(disabledGroupIds?: ReadonlySet<string>): CompletionOption {
  const options: Completion[] = []
  for (const [gid, group] of Object.entries(SMILE_GROUPS)) {
    if (disabledGroupIds?.has(gid)) continue
    for (const s of group.smiles) {
      options.push({
        label: `@${s.note || s.code}`,
        detail: `${group.name}(${gid})`,
        apply: bbsCodeApply(s.code, ''),
        info: smileThumb(s.url),
      })
    }
  }
  return { expr: /@[^@]*/, options }
}

/**
 * 第三方表情补全（`#` 触发，ts-nga-local 同款交互）：
 * label 为 `#组名+表情名`（无名表情退回序号）；插入 `[img]./mon_xxx[/img]`——
 * NGA 附件相对路径是官方渲染端原生支持的形态，无需换算绝对地址；
 * info 预览图传原始相对路径，由 `smileThumb` 按「图片加载」设置现算取图方式。
 */
export function thirdPartyEmoteCompletion(categories: ThirdPartyEmoteCategory[]): CompletionOption {
  const options: Completion[] = []
  for (const cat of categories) {
    for (const group of cat.groups) {
      group.data.forEach((emote, index) => {
        options.push({
          label: `#${group.name}${emote.name || index + 1}`,
          detail: `${cat.name} · ${group.name}`,
          apply: bbsCodeApply(`[img]${emote.img}[/img]`, ''),
          info: smileThumb(emote.img),
        })
      })
    }
  }
  return { expr: /#([^#]*)/, options }
}
