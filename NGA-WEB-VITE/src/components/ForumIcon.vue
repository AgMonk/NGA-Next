<script setup lang="ts">
/**
 * 版面图标
 *
 * 契约来源：NGA-OFFICIAL-JS commonSpec.js:1839-1869 forumIcon + 内置 f 映射表。
 * URL 前缀（实测）：img4.nga.cn/ngabbs/nga_classic/f/，app 客户端取 f/app/<fid>.png；
 * img4 域有 Referer/UA 校验，经同源代理 /nga-img/（vite dev / nginx 均注入 UA=NGA_WP_JW
 * 与 Referer=https://bbs.nga.cn）。
 * 解析规则（官方 g 函数）：f 表为成对数组 [fid, value?]；
 *   - fid 在表中且后继为字符串 → 用映射名
 *   - 否则 → icon 名即 fid 本身
 * 逐级降级：app/<icon>.png → <icon>.png → 占位块。
 */
import { ref, watch } from 'vue'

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

function src(stage: 0 | 1 | 2, fid: string | number): string {
  const name = iconFile(fid)
  return stage === 0
    ? `/nga-img/ngabbs/nga_classic/f/app/${name}.png`
    : `/nga-img/ngabbs/nga_classic/f/${name}.png`
}

function onErr() {
  stage.value = (stage.value + 1) as 0 | 1 | 2
}
</script>

<template>
  <img
    v-if="stage < 2"
    class="forum-icon"
    :src="src(stage, fid)"
    loading="lazy"
    alt=""
    @error="onErr"
  />
  <span v-else class="forum-icon fallback" />
</template>

<style scoped>
.forum-icon {
  width: 20px;
  height: 20px;
  border-radius: 3px;
  flex-shrink: 0;
  object-fit: cover;
}
.forum-icon.fallback {
  display: inline-block;
  background: var(--nga-bg3);
  border: 1px solid var(--nga-border1);
}
</style>
