<script setup lang="ts">
/**
 * 正文视频播放弹窗（全局唯一，挂载在 `App.vue`）。
 *
 * 由 `BbsCodeRender` 的媒体渲染（`[img]`/`[flash]`/`[media]` 中后缀为视频的地址）
 * 调用 `stores/videoPlayer` 的 `open(src, name)` 打开。
 *
 * - `destroy-on-close`：关闭即卸载 `<video>`，播放与 Range 请求一起停掉；
 * - `autoplay` 依赖用户点击（点击本身是一次手势，浏览器策略允许带声音播放）；
 * - 用 `el-dialog` 的默认宽高上限 + `max-height` 约束，竖屏视频不撑出视口。
 */
import { computed } from 'vue'
import { useVideoPlayerStore } from '@/stores/videoPlayer'

const store = useVideoPlayerStore()

/** el-dialog 的 v-model 读写 store（与 PidPeekDialog 同款） */
const visible = computed({
  get: () => store.visible,
  set: (v: boolean) => {
    if (v) store.visible = true
    else store.close()
  },
})
</script>

<template>
  <el-dialog
    v-model="visible"
    class="video-player-dialog"
    :title="store.title"
    width="min(960px, 92vw)"
    top="6vh"
    append-to-body
    destroy-on-close
  >
    <div class="vp-body">
      <video v-if="store.src" :src="store.src" class="vp-video" controls autoplay playsinline />
    </div>
    <template #footer>
      <div class="vp-foot">
        <a :href="store.src" target="_blank" rel="noopener noreferrer" class="vp-origin">新窗口打开原文件</a>
      </div>
    </template>
  </el-dialog>
</template>

<style>
.video-player-dialog .vp-body {
  display: flex;
  justify-content: center;
  background: #000;
  border-radius: 4px;
  overflow: hidden;
}
.video-player-dialog .vp-video {
  display: block;
  max-width: 100%;
  max-height: 70vh;
  background: #000;
}
.video-player-dialog .vp-foot {
  text-align: right;
}
.video-player-dialog .vp-origin {
  font-size: 12px;
  color: var(--nga-color-link, #80c0c0);
  text-decoration: none;
}
.video-player-dialog .vp-origin:hover {
  text-decoration: underline;
}
</style>
