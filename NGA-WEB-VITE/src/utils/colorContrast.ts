/**
 * BBCode 工具栏颜色项：色值与色块文字色
 *
 * `[color=…]` 的取值会被渲染端直接当作 CSS 颜色（`BbsCodeRender` 的 `case 'color'`：
 * `h('span', { style: { color: value } })`），所以工具栏下拉项用同一套颜色值作底色，
 * 保证「看到的色块 = 插入后正文的颜色」。
 */

/** 一项颜色：`value` 是写进 `[color=…]` 的取值，`hex` 是它对应的 CSS 颜色 */
export interface ToolbarColor {
  value: string
  label: string
  hex: string
}

/** 工具栏提供的颜色（CSS 颜色关键字 → 等值色码） */
export const TOOLBAR_COLORS: ToolbarColor[] = [
  { value: 'red', label: '红', hex: '#ff0000' },
  { value: 'blue', label: '蓝', hex: '#0000ff' },
  { value: 'green', label: '绿', hex: '#008000' },
  { value: 'orange', label: '橙', hex: '#ffa500' },
  { value: 'purple', label: '紫', hex: '#800080' },
  { value: 'gray', label: '灰', hex: '#808080' },
]

/** WCAG 相对亮度（0-1） */
function luminance(hex: string): number {
  const channel = (v: number) => {
    const s = v / 255
    return s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4
  }
  const r = parseInt(hex.slice(1, 3), 16)
  const g = parseInt(hex.slice(3, 5), 16)
  const b = parseInt(hex.slice(5, 7), 16)
  return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)
}

/** 两个颜色的对比度（1-21） */
export function contrastRatio(a: string, b: string): number {
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x)
  return (hi + 0.05) / (lo + 0.05)
}

/**
 * 色块上的文字色：取背景色的**反色**（逐通道取补，如红 → 青）；
 * 反色与背景对比不足时（绿色、灰色的反色仍与背景接近，如绿 #008000 的反色 #ff7fff），
 * 退为黑/白中对比更高的一个，保证文字可读。
 */
export function inverseText(hex: string): string {
  const inv =
    '#' +
    [1, 3, 5]
      .map((i) => (255 - parseInt(hex.slice(i, i + 2), 16)).toString(16).padStart(2, '0'))
      .join('')
  if (contrastRatio(inv, hex) >= 4.5) return inv
  return contrastRatio('#ffffff', hex) >= contrastRatio('#000000', hex) ? '#ffffff' : '#000000'
}