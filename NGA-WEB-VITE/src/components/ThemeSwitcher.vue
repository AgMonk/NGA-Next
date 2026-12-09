<script setup lang="ts">
/**
 * 界面主题选择器（官方配色）
 *
 * 主题为 NGA 官方「界面色调」4 档（青=绿 / 默认=黄 / 紫 / 黑），
 * 色值取自官方 `__COLOR` 色板（见 `src/styles/themes.ts`）。
 */
import { computed } from 'vue'
import { Picture } from '@element-plus/icons-vue'
import { useThemeStore } from '@/stores/theme'

const themeStore = useThemeStore()

const current = computed(() => themeStore.current)
const currentTheme = computed(() => themeStore.currentTheme)
const themes = computed(() => themeStore.themes)

/** 色板预览用的底色（与 theme.css 的 --nga-o-bg0 一致） */
const PREVIEW_BG: Record<string, string> = {
  teal: '#f5faf9',
  default: '#fffcee',
  purple: '#f9f3f4',
  dark: '#1a1a1a',
}
const PREVIEW_BORDER: Record<string, string> = {
  teal: '#274349',
  default: '#591804',
  purple: '#4a2731',
  dark: '#ba9d95',
}
</script>

<template>
  <el-dropdown trigger="click" @command="themeStore.setTheme">
    <el-button size="small" link class="theme-trigger" title="界面主题">
      <el-icon><Picture /></el-icon>
      <span class="theme-label">{{ currentTheme.label }}</span>
    </el-button>
    <template #dropdown>
      <el-dropdown-menu>
        <el-dropdown-item
          v-for="t in themes"
          :key="t.key"
          :command="t.key"
          :class="{ 'is-active': t.key === current }"
        >          <span
            class="theme-swatch"
            :style="{
              background: PREVIEW_BG[t.key],
              borderColor: PREVIEW_BORDER[t.key],
            }"
          />
          <span class="theme-item-label">{{ t.label }}</span>
          <span class="theme-official">官方{{ t.official }}</span>
        </el-dropdown-item>
      </el-dropdown-menu>
    </template>
  </el-dropdown>
</template>

<style scoped>
.theme-trigger {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--nga-txt1);
}
.theme-trigger:hover {
  color: var(--nga-color-primary);
}
.theme-label {
  font-size: 13px;
}
.theme-swatch {
  display: inline-block;
  width: 14px;
  height: 14px;
  border-radius: 3px;
  border: 1px solid;
  margin-right: 8px;
  vertical-align: -2px;
}
.theme-item-label {
  margin-right: 6px;
}
.theme-official {
  font-size: 11px;
  color: var(--nga-txt2);
}
</style>
