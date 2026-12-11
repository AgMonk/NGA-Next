<script setup lang="ts">
/**
 * `[album]` 相册块（官方 `bbscode.js:711-737`）
 *
 * 官方行为：
 * - `[album=标题]` 内**每行一个图片地址**（也允许 `[img]`/`[url]` 包裹）；
 * - 首图作封面，附件域图片补 `.thumb.jpg` 取缩略；封面限幅 400px；
 * - 文案：`标题 + 共 N 张图片 点击查看全部`，点击打开相册查看器。
 *
 * 本站落地：不跳官方 `nuke/album.html`（外部页面无站内交互），改为 Element Plus
 * 图片查看器（`el-image` 的 `preview-src-list`），可左右翻页、同楼层图片风格一致。
 */
import { computed } from 'vue'
import { ElImage } from 'element-plus'
import { displaySrc, displaySrcList } from '@/utils/imageSource'

const props = defineProps<{
  /** `[album=标题]` 的标题；缺省为「查看相册」 */
  title?: string
  /** 相册内全部图片原始地址（渲染顺序） */
  images: string[]
  /** 封面地址（附件域已补 `.thumb.jpg`；缺省取首图） */
  cover?: string
}>()

const title = computed(() => (props.title ?? '').trim() || '查看相册')
const count = computed(() => props.images.length)
const previewList = computed(() => displaySrcList(props.images))
const coverSrc = computed(() => displaySrc(props.cover ?? props.images[0]))
</script>

<template>
  <div class="bb-album">
    <ElImage
      v-if="coverSrc"
      class="bb-album-cover"
      :src="coverSrc"
      :alt="title"
      fit="contain"
      lazy
      :preview-src-list="previewList"
      :initial-index="0"
      preview-teleported
      hide-on-click-modal
      :title="`点击查看全部 ${count} 张图片`"
    />
    <div class="bb-album-meta">
      <span class="bb-album-title">{{ title }}</span>
      <span class="bb-album-count">共 {{ count }} 张图片 点击查看全部</span>
    </div>
  </div>
</template>

<style scoped>
.bb-album {
  margin: 8px 0;
  max-width: 460px;
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  overflow: hidden;
  background: var(--nga-bg2, transparent);
}
.bb-album-cover {
  display: block;
  width: 100%;
  /* 官方封面限幅 400px，这里按可用宽度自适应但不超过 400 */
  max-width: 400px;
  max-height: 400px;
  margin: 0 auto;
  cursor: zoom-in;
}
.bb-album-meta {
  display: flex;
  gap: 8px;
  align-items: baseline;
  padding: 4px 8px;
  font-size: 12px;
  color: var(--nga-txt2);
  border-top: 1px solid var(--nga-border1);
}
.bb-album-title {
  font-weight: 600;
  color: var(--nga-txt1, inherit);
}
</style>