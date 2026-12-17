<script lang="ts">
/**
 * `[randomblock]` 轮播图（与 Android `RandomBlockCarousel` / 共享 HTML 引擎对齐）：
 * - 连续多个随机块收集到的图片合并展示；单块多图同样支持；
 * - 每 3 秒自动切下一张，鼠标悬停暂停，手动切换后重新计时；
 * - 左右按钮、底部指示点、右上角 `当前/总数` 角标；
 * - 支持触摸左右滑动切换，滑动后抑制图片预览误触；
 * - 点击图片走 Element Plus 预览层（沿用本楼层图片预览列表，可左右翻页）。
 */
import { computed, defineComponent, h, onBeforeUnmount, onMounted, ref, watch, type PropType, type VNode } from 'vue'
import { ElImage } from 'element-plus'
import BrokenImage from '@/components/BrokenImage.vue'
import { imageExhausted, reportImageError } from '@/utils/imageSource'

export interface CarouselImage {
  /** 原始地址（用于图片失败回退：直连 / 站内代理切换） */
  raw: string
  /** 当前实际加载地址（displaySrc 结果） */
  display: string
  /** 点击放大使用的原图地址 */
  preview: string
}

const INTERVAL_MS = 3000

export default defineComponent({
  name: 'RandomBlockCarousel',
  props: {
    images: { type: Array as PropType<CarouselImage[]>, required: true },
    /** 本楼层全部图片的预览地址列表（与 BbsCodeRender.previewSrcs 一致） */
    previewSrcList: { type: Array as PropType<string[]>, default: () => [] },
  },
  setup(props) {
    const current = ref(0)
    let timer: ReturnType<typeof setInterval> | undefined
    let touchStartX = 0
    let touchStartY = 0
    let suppressClick = false

    const count = computed(() => props.images.length)

    function stopTimer() {
      if (timer !== undefined) {
        clearInterval(timer)
        timer = undefined
      }
    }

    function startTimer() {
      stopTimer()
      if (count.value <= 1) return
      timer = setInterval(() => {
        if (count.value > 1) show(current.value + 1)
      }, INTERVAL_MS)
    }

    function show(next: number) {
      const n = count.value
      if (n <= 0) return
      current.value = ((next % n) + n) % n
    }

    function prev() {
      show(current.value - 1)
      startTimer()
    }

    function next() {
      show(current.value + 1)
      startTimer()
    }

    function goTo(index: number) {
      show(index)
      startTimer()
    }

    function onMouseEnter() {
      stopTimer()
    }

    function onMouseLeave() {
      startTimer()
    }

    function onTouchStart(e: TouchEvent) {
      const t = e.touches[0]
      if (!t) return
      touchStartX = t.clientX
      touchStartY = t.clientY
      stopTimer()
    }

    function onTouchEnd(e: TouchEvent) {
      const t = e.changedTouches[0]
      if (t) {
        const dx = t.clientX - touchStartX
        const dy = t.clientY - touchStartY
        if (Math.abs(dx) > 40 && Math.abs(dx) > Math.abs(dy)) {
          suppressClick = true
          if (dx < 0) next()
          else prev()
        }
      }
      startTimer()
    }

    function onStageClick(e: MouseEvent) {
      if (!suppressClick) return
      suppressClick = false
      e.stopPropagation()
      e.preventDefault()
    }

    function previewIndexFor(img: CarouselImage): number {
      const idx = props.previewSrcList.indexOf(img.preview)
      return idx >= 0 ? idx : 0
    }

    function previewListFor(img: CarouselImage): string[] {
      return props.previewSrcList.includes(img.preview) ? props.previewSrcList : [img.preview]
    }

    function renderSlide(img: CarouselImage, index: number): VNode {
      const alt = `轮播图 ${index + 1}/${count.value}`
      if (imageExhausted(img.raw)) {
        return h(BrokenImage, { class: 'bb-carousel-broken', title: `${alt}加载失败` })
      }
      return h(ElImage, {
        // 地址切换（直连/站内回退）时强制重建，避免 el-image 内部状态停留在旧地址
        key: img.display,
        src: img.display,
        class: 'bb-img bb-carousel-img',
        alt,
        fit: 'scale-down',
        lazy: false,
        previewSrcList: previewListFor(img),
        initialIndex: previewIndexFor(img),
        previewTeleported: true,
        hideOnClickModal: true,
        onError: () => reportImageError(img.raw),
      })
    }

    onMounted(startTimer)
    onBeforeUnmount(stopTimer)
    watch(count, (n) => {
      if (current.value >= n) current.value = 0
      startTimer()
    })

    return () =>
      h(
        'div',
        {
          class: 'bb-carousel',
          'data-count': count.value,
          'data-index': current.value,
          onMouseenter: onMouseEnter,
          onMouseleave: onMouseLeave,
        },
        [
          h(
            'div',
            {
              class: 'bb-carousel-stage',
              onTouchstart: onTouchStart,
              onTouchend: onTouchEnd,
              onClickCapture: onStageClick,
            },
            [
              h(
                'div',
                {
                  class: 'bb-carousel-track',
                  style: { transform: `translateX(-${current.value * 100}%)` },
                },
                props.images.map((img, index) =>
                  h(
                    'div',
                    {
                      class: ['bb-carousel-slide', index === current.value ? 'is-active' : ''],
                      key: `${img.raw}-${index}`,
                    },
                    [renderSlide(img, index)],
                  ),
                ),
              ),
              count.value > 1
                ? h(
                    'button',
                    { type: 'button', class: 'bb-carousel-prev', 'aria-label': '上一张', onClick: prev },
                    '‹',
                  )
                : null,
              count.value > 1
                ? h(
                    'button',
                    { type: 'button', class: 'bb-carousel-next', 'aria-label': '下一张', onClick: next },
                    '›',
                  )
                : null,
              count.value > 1
                ? h('span', { class: 'bb-carousel-badge' }, `${current.value + 1}/${count.value}`)
                : null,
            ],
          ),
          count.value > 1
            ? h(
                'div',
                { class: 'bb-carousel-dots' },
                props.images.map((_, index) =>
                  h('button', {
                    type: 'button',
                    class: ['bb-carousel-dot', index === current.value ? 'is-active' : ''],
                    'data-index': index,
                    'aria-label': `第 ${index + 1} 张`,
                    onClick: () => goTo(index),
                  }),
                ),
              )
            : null,
        ],
      )
  },
})
</script>