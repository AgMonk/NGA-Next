/**
 * 界面主题 store —— 官方配色切换
 *
 * 主题来源见 `src/styles/themes.ts`：NGA 官方「界面色调」4 档（青=绿 / 默认=黄 / 紫 / 黑），
 * 色值为服务端下发的 `__COLOR` 官方色板实测值。
 *
 * 生效机制：在 `<html>` 上设置 `data-theme="<key>"`，由 `theme.css` 的
 * `[data-theme='<key>']` 作用域切换 CSS 变量。
 *
 * 选择持久化在 localStorage（跨会话、跨标签页通过 `storage` 事件同步）。
 */
import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { DEFAULT_THEME, THEMES, type ThemeDef } from '@/styles/themes'

const LS_KEY = 'nga-web-vite:theme'

/** 读取已保存的主题（无效值回退默认） */
function loadTheme(): string {
  try {
    const v = localStorage.getItem(LS_KEY)
    return v && THEMES.some((t) => t.key === v) ? v : DEFAULT_THEME
  } catch {
    return DEFAULT_THEME
  }
}

/** 把主题写到 <html> 的 data-theme 上 */
function applyTheme(key: string) {
  if (typeof document === 'undefined') return
  const root = document.documentElement
  if (root.getAttribute('data-theme') !== key) root.setAttribute('data-theme', key)
}

export const useThemeStore = defineStore('theme', () => {
  const current = ref(loadTheme())

  /** 当前主题定义 */
  const currentTheme = computed<ThemeDef>(
    () => THEMES.find((t) => t.key === current.value) ?? THEMES[0],
  )

  /** 可选主题列表 */
  const themes = THEMES

  /** 切换主题 */
  function setTheme(key: string) {
    if (!THEMES.some((t) => t.key === key)) return
    current.value = key
    applyTheme(key)
    try {
      localStorage.setItem(LS_KEY, key)
    } catch {
      // 存储失败（隐私模式）时仅本次会话生效
    }
  }

  /** 首次应用（App 启动时调用） */
  function init() {
    applyTheme(current.value)
  }

  // 跨标签页同步主题选择
  if (typeof window !== 'undefined') {
    window.addEventListener('storage', (e) => {
      if (e.key !== LS_KEY || !e.newValue) return
      if (!THEMES.some((t) => t.key === e.newValue)) return
      current.value = e.newValue
      applyTheme(e.newValue)
    })
  }

  return { current, currentTheme, themes, setTheme, init }
})
