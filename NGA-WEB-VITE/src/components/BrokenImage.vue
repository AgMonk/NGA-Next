<script setup lang="ts">
/**
 * 图片加载失败占位：一张「裂开的图片」图标。
 *
 * 用法：图片两条取图路径（直连 / 站内）都失败后（`utils/imageSource.ts: imageExhausted`）
 * 用它替换图片本体，避免浏览器原生的裂图图标散落在正文里。
 *
 * 尺寸跟随外层容器：默认按 210px 宽、4:3 的图片块占位（外层有固定尺寸时被其覆盖），
 * 传 `inline` 时按 1em 字号内联（表情等行内小图）。
 */
withDefaults(defineProps<{ inline?: boolean; title?: string }>(), {
  inline: false,
  title: '图片加载失败',
})
</script>

<template>
  <span class="img-broken" :class="{ inline }" :title="title" role="img" :aria-label="title">
    <svg viewBox="0 0 48 48" fill="none" aria-hidden="true">
      <!-- 相框 -->
      <rect x="5" y="9" width="38" height="30" rx="3" stroke="currentColor" stroke-width="2.2" />
      <!-- 太阳 -->
      <circle cx="16" cy="18" r="3" stroke="currentColor" stroke-width="2" />
      <!-- 山峦 -->
      <path d="M8 34l9-10 6 6.5 5-5.5 12 15" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" />
      <!-- 裂痕 -->
      <path d="M30 9.5l-4.5 8 6 2.5-3.5 7 5.5 2" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" />
    </svg>
  </span>
</template>

<style scoped>
.img-broken {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  /* 正文图默认按 4:3 的图片块呈现；外层若有固定尺寸（头像/勋章/附件缩略图）会被其
     自带类覆盖——父组件样式带 scoped 属性选择器，特异性高于本组件的单类选择器 */
  width: min(100%, 210px);
  /* 上限同样压到 210×158：正文 `[img=W,H]` 会带着原作者声明的尺寸进来，
     图裂了再撑出几百像素的虚线大框没有意义 */
  max-width: 210px;
  max-height: 158px;
  aspect-ratio: 4 / 3;
  color: var(--el-text-color-placeholder, #a8abb2);
  background: var(--el-fill-color-lighter, #f5f7fa);
  border: 1px dashed var(--el-border-color, #dcdfe6);
  border-radius: 4px;
  box-sizing: border-box;
  vertical-align: top;
}

.img-broken.inline {
  width: auto;
  height: auto;
  aspect-ratio: auto;
  padding: 0 1px;
  border: none;
  background: transparent;
  vertical-align: -0.15em;
}

.img-broken svg {
  width: 100%;
  height: 100%;
  max-width: 32px;
  max-height: 32px;
}

.img-broken.inline svg {
  width: 1.15em;
  height: 1.15em;
  max-width: none;
  max-height: none;
}
</style>
