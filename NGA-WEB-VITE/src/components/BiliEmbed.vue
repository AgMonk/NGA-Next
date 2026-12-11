<script setup lang="ts">
/**
 * B 站视频内嵌播放器（`[flash]` / `[media]` / `[iframe]` 里的 B 站链接）
 *
 * 识别统一走 `utils/bili.ts`，覆盖四种输入：
 * - `https://www.bilibili.com/video/BV1xx…` / `…/video/av123` → 直接拼播放器；
 * - `https://m.bilibili.com/video/BV1xx…` → 同上；
 * - `//player.bilibili.com/player.html?bvid=BV1xx&page=2`（`[iframe]` 常见写法）→ 取 `bvid/aid/page`；
 * - `https://b23.tv/xxxx` → 先调 `resolveBiliBvid`（`url_conv bili_from_btv`）换 BV 号。
 *
 * `[iframe=W,H]` 的尺寸由父组件通过 `width` / `height` 传入（官方同样按 `bbscode.js:751`
 * 的尺寸参数渲染，超过 1000/2000 时分别退化为 100% / 500px）。
 *
 * 短链解析是**按需**的：只有真的渲染到这一楼才发请求；解析失败（404/504/网络）
 * 降级为普通链接，不阻塞整楼渲染。
 */
import { computed, onMounted, ref, watch } from 'vue'
import { resolveBiliBvid } from '@/api/urlConv'
import { biliRefOf } from '@/utils/bili'

const props = defineProps<{
  url: string
  /** `[iframe=W,H]` 的宽（px）；省略按 16:9 自适应 */
  width?: number
  /** `[iframe=W,H]` 的高（px）；省略按 16:9 自适应 */
  height?: number
}>()

const resolved = ref('')
const error = ref('')
const loading = ref(false)

/** 链接自身的 BV / av / 短链 / 分 P */
const refInfo = computed(() => biliRefOf(props.url))

const bvid = computed(() => refInfo.value?.bvid ?? resolved.value)

const playerSrc = computed(() => {
  const page = refInfo.value?.page
  const pageQs = page && page > 1 ? `&page=${page}` : ''
  if (bvid.value) {
    return `https://player.bilibili.com/player.html?bvid=${bvid.value}&high_quality=1&autoplay=0${pageQs}`
  }
  const aid = refInfo.value?.aid
  if (aid) {
    return `https://player.bilibili.com/player.html?aid=${aid}&high_quality=1&autoplay=0${pageQs}`
  }
  return ''
})

/** `[iframe=W,H]` 尺寸（官方：宽 >1000 → 100%，高 >2000 → 500px） */
const frameStyle = computed(() => {
  const w = props.width && props.width > 0 ? Math.min(props.width, 1000) : undefined
  const h = props.height && props.height > 0 ? Math.min(props.height, 2000) : undefined
  if (!w && !h) return undefined
  return {
    ...(w ? { width: `${w}px`, maxWidth: '100%' } : {}),
    ...(h ? { height: `${h}px` } : {}),
  }
})

async function resolveShort() {
  const code = refInfo.value?.short
  if (!code || bvid.value) return
  loading.value = true
  error.value = ''
  try {
    resolved.value = await resolveBiliBvid(code)
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  } finally {
    loading.value = false
  }
}

onMounted(resolveShort)
watch(() => props.url, resolveShort)
</script>

<template>
  <div class="bili-embed">
    <iframe
      v-if="playerSrc"
      class="bili-frame"
      :class="{ 'bili-frame-sized': !!frameStyle }"
      :style="frameStyle"
      :src="playerSrc"
      allowfullscreen
      frameborder="0"
      scrolling="no"
    />
    <div v-else-if="loading" class="bili-tip">正在解析 B 站短链…</div>
    <div v-else class="bili-tip">
      <a :href="url" class="bb-link" target="_blank" rel="noopener noreferrer">{{ url }}</a>
      <span v-if="error" class="muted">（{{ error }}）</span>
    </div>
  </div>
</template>

<style scoped>
.bili-embed {
  margin: 6px 0;
}
.bili-frame {
  width: 100%;
  max-width: 720px;
  aspect-ratio: 16 / 9;
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  background: #000;
}
/* `[iframe=W,H]` 给了尺寸时按 px 渲染，不再强制 16:9 */
.bili-frame-sized {
  aspect-ratio: auto;
  max-width: none;
}
.bili-tip {
  font-size: 12px;
  color: var(--nga-txt2);
  word-break: break-all;
}
.muted {
  margin-left: 4px;
}
</style>