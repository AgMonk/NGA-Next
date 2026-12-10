<script setup lang="ts">
/**
 * 版面图标
 *
 * 契约来源：NGA-OFFICIAL-JS commonSpec.js:1839-1869 forumIcon + 内置 f 映射表。
 * URL 前缀（部署 nginx 形态）：/static/res/ → img4.nga.cn（Referer=img4，UA 注入）；
 * app 客户端取 f/app/<fid>.png。
 * 解析规则（官方 g 函数）：f 表为成对数组 [fid, value?]；
 *   - fid 在表中且后继为字符串 → 用映射名
 *   - 否则 → icon 名即 fid 本身
 * 逐级降级：app/<icon>.png → <icon>.png → 占位块。
 */
import { ref, watch } from 'vue'
import { displaySrc, reportImageError } from '@/utils/imageSource'
import BrokenImage from '@/components/BrokenImage.vue'

/** 官方 f 表（commonSpec.js:1840，逐字拷贝） */
const F: (number | string)[] = [
  320, 181, 182, 183, 184, 185, 186, 187, 188, 189, 255, '10', 306, '10', 336, '10', 190, 213, 218,
  258, 272, 191, 200, 240, 274, 315, 333, 327, 318, 332, 321, 7, -7, '354', 354, 310, 323, 264, 10,
  335, 18, 13, 16, 12, 8, 102, 254, 355, 116, 193, 201, 230, 334, 335, 29, 387, 388, 390, 391,
  -46468, 393, 394, 395, 396, 397, 398, 399, -152678, 403, -447601, -2371813, -65653, 411, 412,
  414, 311, '414', 420, 422, -8725919, 425, 428, 427, -7861121, -6194253, -84, 431, 430, 435, 432,
  442, 444, 445, 426, -362960, 452, -187579, -47218, -51095, -452227, -532408, 459, -7202235, 464,
  441, -1437546, 469, 463, 474, 406, 446, -343809, 476, 477, 486, 's8702375', 492, -149110, 124,
  494, 490, 501, 482, 480, 497, -5080470, 465, 526, 489, -81981, 485, 529, -547859, 537, 538, 540,
  418, 479, '418', 545, '418', 550, 549, 555, 551, 484, -4567100, '-4567100b', -353371, -608808,
  556, 559, -15219445, 560, 563, -8180483, 493, '493_1', 564, 568, 0,
]

/** 官方 g 函数等价实现：查 f 表得 icon 文件名（不含扩展名） */
function iconFile(fid: string | number): string {
  const p = F.indexOf(Number(fid))
  if (p === -1 || p + 1 >= F.length) return String(fid)
  const nxt = F[p + 1]
  return typeof nxt === 'string' ? nxt : String(fid)
}

const props = defineProps<{ fid: string | number }>()
const stage = ref<0 | 1 | 2>(0)
watch(
  () => props.fid,
  () => {
    stage.value = 0
  },
)

/**
 * app 版图标（用户提供，优先）：f/app/<fid>.png 直接用 fid，不经 f 表映射；
 * 降级：f/<映射名>.png（官方 g 函数）。
 *
 * 路径保持站内代理形态（`/static/res/...`），实际取图方式（直连/站内）与失败回退
 * 由 `utils/imageSource.ts` 统一决定：某级在首选方式下失败 → 先换另一种方式重试该级，
 * 仍失败才进入下一级。
 */
function pathOf(stage: 0 | 1, fid: string | number): string {
  return stage === 0
    ? `/static/res/ngabbs/nga_classic/f/app/${fid}.png`
    : `/static/res/ngabbs/nga_classic/f/${iconFile(fid)}.png`
}

function src(stage: 0 | 1, fid: string | number): string | undefined {
  return displaySrc(pathOf(stage, fid))
}

function onErr() {
  // 记录失败后若已切到另一种方式，`displaySrc` 会让同一级重新取一次，无需前进降级
  if (stage.value < 2 && reportImageError(pathOf(stage.value as 0 | 1, props.fid))) return
  stage.value = (stage.value + 1) as 0 | 1 | 2
}
</script>

<template>
  <img
    v-if="stage < 2"
    class="forum-icon"
    :src="src(stage === 2 ? 1 : stage, fid)"
    loading="lazy"
    alt=""
    @error="onErr"
  />
  <BrokenImage v-else class="forum-icon fallback" title="版面图标加载失败" />
</template>

<style scoped>
.forum-icon {
  width: 40px;
  height: 40px;
  border-radius: 4px;
  flex-shrink: 0;
  object-fit: cover;
}
.forum-icon.fallback {
  display: inline-block;
  background: var(--nga-bg3);
  border: 1px solid var(--nga-border1);
}
</style>
