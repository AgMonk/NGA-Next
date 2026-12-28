/**
 * 正文视频播放弹窗的状态（全局单例）。
 *
 * 背景：`[img]` / `[flash]` / `[media]` 混用时，地址后缀为 `mp4` 等的就是视频。
 * 正文里不直接内联播放器（多个 `[flash]` 会把楼层撑爆，也会同时发起多路 Range 请求），
 * 只渲染一个**缩略片 + 播放按钮**，点击后由全局唯一的弹窗播放（`components/VideoPlayerDialog.vue`）。
 *
 * 与 `stores/pidPeek` 同样的理由：`BbsCodeRender` 是递归渲染函数组件，正文/引用/评论里
 * 到处可能出现视频，共用一个弹窗最省事。
 */
import { defineStore } from 'pinia'
import { ref } from 'vue'

export const useVideoPlayerStore = defineStore('videoPlayer', () => {
  const visible = ref(false)
  /** 播放地址（已按「直连/站内」与代理改写） */
  const src = ref('')
  /** 弹窗标题：附件文件名，没有则用「视频」 */
  const title = ref('视频')

  function open(url: string, name?: string) {
    if (!url) return
    src.value = url
    title.value = name || '视频'
    visible.value = true
  }

  /** 关闭并清空（弹窗 `destroy-on-close` 会卸载 `<video>`，声音/请求随之停止） */
  function close() {
    visible.value = false
    src.value = ''
  }

  return { visible, src, title, open, close }
})
