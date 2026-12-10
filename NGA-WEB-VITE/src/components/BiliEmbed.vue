<script setup lang="ts">
/**
 * B 站视频内嵌播放器（`[flash]` / `[media]` / `[iframe]` 里的 B 站链接）
 *
 * 支持三种输入：
 * - `https://www.bilibili.com/video/BV1xx…` → 直接用 `bvid` 拼播放器；
 * - `https://www.bilibili.com/video/av123` → 用 `aid` 拼播放器（老播放器同样支持）；
 * - `https://b23.tv/xxxx` → 先调 `resolveBiliBvid`（`url_conv bili_from_btv`）换 BV 号。
 *
 * 短链解析是**按需**的：只有真的渲染到这一楼才发请求；解析失败（404/504/网络）
 * 降级为普通链接，不阻塞整楼渲染。
 */
import { computed, onMounted, ref, watch } from 'vue'
import { biliShortCodeOf, resolveBiliBvid } from '@/api/urlConv'

const props = defineProps<{ url: string }>()

const resolved = ref('')
const error = ref('')
const loading = ref(false)

/** 直链里的 BV 号 */
const directBv = computed(() => /\/video\/(BV[0-9A-Za-z]+)/i.exec(props.url)?.[1])
/** 直链里的 av 号 */
const directAid = computed(() => /\/video\/av(\d+)/i.exec(props.url)?.[1])
/** 短链 code */
const shortCode = computed(() => biliShortCodeOf(props.url))

const bvid = computed(() => directBv.value ?? resolved.value)

const playerSrc = computed(() => {
  if (bvid.value) {
    return `https://player.bilibili.com/player.html?bvid=${bvid.value}&high_quality=1&autoplay=0`
  }
  if (directAid.value) {
    return `https://player.bilibili.com/player.html?aid=${directAid.value}&high_quality=1&autoplay=0`
  }
  return ''
})

async function resolveShort() {
  if (!shortCode.value || directBv.value) return
  loading.value = true
  error.value = ''
  try {
    resolved.value = await resolveBiliBvid(shortCode.value)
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
.bili-tip {
  font-size: 12px;
  color: var(--nga-txt2);
  word-break: break-all;
}
.muted {
  margin-left: 4px;
}
</style>
