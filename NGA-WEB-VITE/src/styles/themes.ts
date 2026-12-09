/**
 * NGA 官方主题色板
 *
 * **来源**：NGA 服务端下发的 `__COLOR` 色板（官方 JS `js_color*.js`），
 * 经官方页面 `read.php` 的 `<script>` 注入，取自
 * `http://img4.nga.cn/ngabbs/nga_classic/js_color*.js`（实测 2026-12-09）。
 *
 * 官方「界面色调」共 4 档（官方 JS `common.js` 的设置面板）：
 * | 序号 | 官方标签 | 样式文件            | 色板 JS       |
 * |---|---|---|---|---|
 * | 0 | 默认（黄） | css_default.css  | js_color.js  |
 * | 1 | 青（绿）   | css_default1.css | js_color1.js |
 * | 2 | 紫          | css_default2.css | js_color2.js |
 * | 3 | 黑          | css_default3.css | js_color3.js |
 *
 * **绿色款 = 官方「青」色调**（第 1 档）：`bg0:#f5faf9` 为淡绿基调，
 * 是 nga.178.com 域名下的默认配色（社区俗称「绿色版」）。
 *
 * 本文件只保留**实际用到**的 token（与 `theme.css` 的变量一一对应），
 * 其余官方 token（quote / uitxt / shaw 等系列）未纳入。
 */

/** 官方色板原始 token 子集 */
export interface OfficialPalette {
  /** 页面底色 */
  bg0: string
  /** 面板/卡片底 */
  bg1: string
  /** 表头/悬浮底 */
  bg2: string
  /** 更亮层 */
  bg3: string
  /** 最深层 */
  bg4: string
  /** 深色主题下的分层底（浅色主题下用作灰色阶） */
  gbg0: string
  gbg1: string
  gbg2: string
  gbg3: string
  /** 主边框 / 强调色 */
  border0: string
  /** 主边框悬停 */
  border0_h: string
  /** 次边框 */
  border1: string
  /** 弱边框 */
  border2: string
  /** 更弱边框 */
  border3: string
  /** 链接色 */
  link: string
  /** 链接悬停 */
  link_h: string
  /** 次级链接色 */
  link2: string
  /** 主文本色 */
  txt: string
  /** 次文本色 */
  txt2: string
  /** 橙色（官方 border5） */
  border5: string
  /** 红色（官方 border6） */
  border6: string
  /** 深色主题的反色文本 */
  inverttxt1: string
  inverttxt2: string
}

/**
 * 官方色板（2026-12-09 实测值）。
 *
 * - `default`（黄）：`bg0:#fffcee` 米黄基调
 * - `teal`（青/绿）：`bg0:#f5faf9` 淡绿基调 —— **默认选择**
 * - `purple`（紫）：`bg0:#f9f3f4` 淡粉紫基调
 * - `dark`（黑）：`bg0:#1a1a1a` 纯黑暗色（与前三套的浅底相反，`inverttxt*` 反转）
 */
export const OFFICIAL_PALETTES: Record<string, OfficialPalette> = {
  /** 官方「默认」——黄 */
  default: {
    bg0: '#fffcee',
    bg1: '#fff8e7',
    bg2: '#fff6df',
    bg3: '#fff3d5',
    bg4: '#fff0cd',
    gbg0: '#27231c',
    gbg1: '#423d35',
    gbg2: '#5f5951',
    gbg3: '#dfd6cb',
    border0: '#591804',
    border0_h: '#bc735e',
    border1: '#a98466',
    border2: '#e6c3a8',
    border3: '#eacfbb',
    link: '#1a3959',
    link_h: '#2c5787',
    link2: '#708295',
    txt: '#10273f',
    txt2: '#58697b',
    border5: '#ff9c00',
    border6: '#f5541e',
    inverttxt1: '#fffcee',
    inverttxt2: '#bbb',
  },

  /** 官方「青」——绿（nga.178.com 默认配色，社区俗称绿色版） */
  teal: {
    bg0: '#f5faf9',
    bg1: '#f0f7f5',
    bg2: '#ecf5f3',
    bg3: '#e6f1ee',
    bg4: '#e1efeb',
    gbg0: '#202425',
    gbg1: '#3a3e3f',
    gbg2: '#565a5b',
    gbg3: '#d4d8d9',
    border0: '#274349',
    border0_h: '#79a2a0',
    border1: '#5d8790',
    border2: '#afc6cf',
    border3: '#c8d7de',
    link: '#1a3959',
    link_h: '#2c5787',
    link2: '#708295',
    txt: '#10273f',
    txt2: '#58697b',
    border5: '#ff9c00',
    border6: '#f5541e',
    inverttxt1: '#f5faf9',
    inverttxt2: '#bbb',
  },

  /** 官方「紫」 */
  purple: {
    bg0: '#f9f3f4',
    bg1: '#f7eff1',
    bg2: '#f4e9ec',
    bg3: '#f1e2e6',
    bg4: '#efdde2',
    gbg0: '#292223',
    gbg1: '#453b3d',
    gbg2: '#615759',
    gbg3: '#e2d4d6',
    border0: '#4a2731',
    border0_h: '#a27884',
    border1: '#915c60',
    border2: '#cfafae',
    border3: '#dec8c7',
    link: '#4c333b',
    link_h: '#75515c',
    link2: '#52474a',
    txt: '#75515c',
    txt2: '#7b6d71',
    border5: '#ff9c00',
    border6: '#f5541e',
    inverttxt1: '#f9f3f4',
    inverttxt2: '#bbb',
  },

  /** 官方「黑」 */
  dark: {
    bg0: '#1a1a1a',
    bg1: '#1d1d1d',
    bg2: '#212121',
    bg3: '#252422',
    bg4: '#292826',
    gbg0: '#bfbfbf',
    gbg1: '#adadad',
    gbg2: '#9a9a9a',
    gbg3: '#404040',
    border0: '#ba9d95',
    border0_h: '#91766f',
    border1: '#80776f',
    border2: '#504b46',
    border3: '#45423f',
    link: '#acb2bd',
    link_h: '#959ba6',
    link2: '#838386',
    txt: '#bdbec3',
    txt2: '#8f8f92',
    border5: '#b28556',
    border6: '#a56059',
    inverttxt1: '#1f1d1c',
    inverttxt2: '#525252',
  },
}

/** 主题定义 */
export interface ThemeDef {
  /** 主题 key（对应 `OFFICIAL_PALETTES` 的键） */
  key: string
  /** 中文名（与官方「界面色调」标签对应） */
  label: string
  /** 官方标签原文 */
  official: string
  /** 官方样式文件名（可追溯） */
  cssFile: string
  /** 官方色板 JS 文件名 */
  colorFile: string
}

/** 全部可选主题（顺序即选择器展示顺序） */
export const THEMES: ThemeDef[] = [
  { key: 'teal', label: '绿色', official: '青', cssFile: 'css_default1.css', colorFile: 'js_color1.js' },
  { key: 'default', label: '经典黄', official: '默认', cssFile: 'css_default.css', colorFile: 'js_color.js' },
  { key: 'purple', label: '淡紫', official: '紫', cssFile: 'css_default2.css', colorFile: 'js_color2.js' },
  { key: 'dark', label: '暗黑', official: '黑', cssFile: 'css_default3.css', colorFile: 'js_color3.js' },
]

/** 默认主题（官方「青」= 绿色款） */
export const DEFAULT_THEME = 'teal'
