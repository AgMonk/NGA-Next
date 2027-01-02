<script setup lang="ts">
/**
 * 长图裁剪弹窗（Web 端，2027-01）
 *
 * 当用户选择 / 粘贴高度超过 2000px 的静态图片时由 `PostForm` 逐个弹出：
 * - 左侧整图缩略总览（切点位置 + 当前可视窗口，点击可跳转），右侧主预览区按可读宽度显示，
 *   可上下滚动查看细节，并支持缩放（默认适应宽度，可 ± 调整到 300% / 适应宽度重置）；
 * - 主预览叠加可拖动切线；拖动到可视区上下边缘会自动滚动；默认按「段数 = ceil(高/2000)」均分；
 * - 可「＋添加切线」（在当前大图预览可视区中心插入）、双击预览空白处在点击位置插入切线、
 *   「删除选中切线」（或双击切线）、「清除所有切线」（不切直接整张上传）、「重置均分」；
 * - 底部分段高度标签可点击，跳转到该段起始位置（上一道切线）并选中该切线；
 * - 不硬限制单段高度：超过 2000px 仅橙色提示「可能被压缩」，不阻止「裁剪并上传」；
 * - 三个动作与 Android 端同口径：裁剪并上传 / 原图上传 / 取消（这张不传）。
 *
 * 组件只负责交互与决策，不碰上传；决定后 `emit('decide', decision)`，由父组件关闭并继续。
 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  LONG_IMAGE_MAX_HEIGHT,
  LONG_IMAGE_MANY_SLICES,
  canCropSize,
  clampCutValue,
  defaultCutLines,
  validateCutLines,
  type ImageSize,
  type LongImageCropDecision,
  type SliceRange,
} from '@/utils/longImage'

const props = defineProps<{
  file: File
  /** 显示尺寸（已按 EXIF 方向校正） */
  size: ImageSize
  /** 本批长图里的第几张（从 1 开始） */
  queueIndex: number
  /** 本批共选中几张长图 */
  queueTotal: number
}>()

const emit = defineEmits<{
  (e: 'decide', d: LongImageCropDecision): void
}>()

const H = computed(() => props.size.height)
/** 像素规模过大（宽×高 > 5000 万）时不提供预览与裁剪，只允许原图上传 / 取消 */
const canCrop = computed(() => canCropSize(props.size))
const imgW = computed(() => props.size.width || 1)
const imgH = computed(() => props.size.height || 1)

/* ── 预览图 URL ── */
const previewUrl = ref('')
watch(
  () => props.file,
  (file) => {
    if (previewUrl.value) URL.revokeObjectURL(previewUrl.value)
    previewUrl.value = file ? URL.createObjectURL(file) : ''
  },
  { immediate: true },
)

/* ── 切点状态 ── */
const cuts = ref<number[]>([])
const selectedLine = ref<number | null>(null)
const dragIndex = ref<number | null>(null)
const autoInsert = ref(true)

function resetCuts() {
  cuts.value = defaultCutLines(H.value)
  selectedLine.value = null
  dragIndex.value = null
}

/* ── 尺寸测量（主预览可视区 + 左侧总览） ── */
const viewportRef = ref<HTMLDivElement | null>(null)
const ovWrapRef = ref<HTMLDivElement | null>(null)
const stageRef = ref<HTMLDivElement | null>(null)
const ovStageRef = ref<HTMLDivElement | null>(null)
const view = ref({ w: 640, h: 460 })
const ovBox = ref({ w: 76, h: 460 })
let ro: ResizeObserver | null = null

function measure() {
  const vp = viewportRef.value
  if (vp && vp.clientWidth > 0 && vp.clientHeight > 0) {
    view.value = { w: vp.clientWidth, h: vp.clientHeight }
  }
  const ov = ovWrapRef.value
  if (ov && ov.clientWidth > 0 && ov.clientHeight > 0) {
    ovBox.value = { w: ov.clientWidth, h: ov.clientHeight }
  }
}

onMounted(() => {
  measure()
  void nextTick(measure)
  if (typeof ResizeObserver !== 'undefined') {
    ro = new ResizeObserver(measure)
    if (viewportRef.value) ro.observe(viewportRef.value)
    if (ovWrapRef.value) ro.observe(ovWrapRef.value)
  }
})

/* ── 主预览缩放：默认适应宽度（最多放大到 2 倍，避免过窄长图缩成一条），可手动 20%~300% ── */
const zoom = ref<'fit' | number>('fit')
const fitScale = computed(() => Math.min(2, Math.max(0.05, view.value.w / imgW.value)))
const scale = computed(() => (zoom.value === 'fit' ? fitScale.value : zoom.value))
const stageW = computed(() => Math.max(1, Math.round(imgW.value * scale.value)))
const stageH = computed(() => Math.max(1, Math.round(imgH.value * scale.value)))
const zoomPct = computed(() => Math.round(scale.value * 100))
const scrollTop = ref(0)

function syncScroll() {
  scrollTop.value = viewportRef.value?.scrollTop ?? 0
}

function applyZoom(target: 'fit' | number) {
  const vp = viewportRef.value
  const oldH = stageH.value
  // 缩放时保持可视区中心对应的图片位置不变
  const ratio = vp && oldH > 0 ? (vp.scrollTop + vp.clientHeight / 2) / oldH : 0
  zoom.value = target
  void nextTick(() => {
    const el = viewportRef.value
    if (!el) return
    el.scrollTop = Math.max(0, ratio * stageH.value - el.clientHeight / 2)
    syncScroll()
  })
}

function zoomIn() {
  applyZoom(Math.min(3, Math.round((scale.value + 0.15) * 100) / 100))
}

function zoomOut() {
  applyZoom(Math.max(0.2, Math.round((scale.value - 0.15) * 100) / 100))
}

watch(
  () => props.file,
  () => {
    resetCuts()
    zoom.value = 'fit'
    scrollTop.value = 0
    void nextTick(() => {
      if (viewportRef.value) viewportRef.value.scrollTop = 0
    })
  },
  { immediate: true },
)

/* ── 左侧总览：整图缩略 + 切点标记 + 当前可视窗口 ── */
const ovRender = computed(() => {
  const w = ovBox.value.w || 76
  const h = ovBox.value.h || 420
  const s = Math.min(w / imgW.value, h / imgH.value)
  return { w: Math.max(1, Math.round(imgW.value * s)), h: Math.max(1, Math.round(imgH.value * s)) }
})

const ovWindow = computed(() => {
  const sh = stageH.value || 1
  const top = Math.min(100, Math.max(0, (scrollTop.value / sh) * 100))
  const hPct = Math.min(100, (view.value.h / sh) * 100)
  return { top, height: Math.max(hPct, 2) }
})

function onOverviewClick(e: MouseEvent) {
  const stage = ovStageRef.value
  const vp = viewportRef.value
  if (!stage || !vp) return
  const rect = stage.getBoundingClientRect()
  if (rect.height <= 0) return
  const ratio = Math.min(1, Math.max(0, (e.clientY - rect.top) / rect.height))
  vp.scrollTop = Math.max(0, ratio * stageH.value - vp.clientHeight / 2)
  syncScroll()
}

/* ── 切线拖动（拖动到预览可视区上下边缘自动滚动） ── */
let rafId = 0
let lastClientY = 0

function updateDragCut() {
  const i = dragIndex.value
  if (i === null) return
  const stage = stageRef.value
  if (!stage || scale.value <= 0) return
  const rect = stage.getBoundingClientRect()
  const raw = (lastClientY - rect.top) / scale.value
  const next = [...cuts.value]
  const val = clampCutValue(cuts.value, i, raw, H.value)
  if (next[i] !== val) {
    next[i] = val
    cuts.value = next
  }
}

function autoScrollTick() {
  if (dragIndex.value === null) return
  const vp = viewportRef.value
  if (vp) {
    const rect = vp.getBoundingClientRect()
    const edge = 44
    let dy = 0
    if (lastClientY < rect.top + edge) dy = -Math.ceil((rect.top + edge - lastClientY) / 4)
    else if (lastClientY > rect.bottom - edge) dy = Math.ceil((lastClientY - (rect.bottom - edge)) / 4)
    if (dy !== 0) {
      dy = Math.max(-18, Math.min(18, dy))
      const before = vp.scrollTop
      vp.scrollTop += dy
      if (vp.scrollTop !== before) {
        syncScroll()
        updateDragCut()
      }
    }
  }
  rafId = requestAnimationFrame(autoScrollTick)
}

function stopAutoScroll() {
  if (rafId) {
    cancelAnimationFrame(rafId)
    rafId = 0
  }
}

function onLineDown(i: number, e: PointerEvent) {
  e.preventDefault()
  selectedLine.value = i
  dragIndex.value = i
  lastClientY = e.clientY
  const el = e.currentTarget as HTMLElement | null
  el?.setPointerCapture?.(e.pointerId)
  stopAutoScroll()
  rafId = requestAnimationFrame(autoScrollTick)
}

function onLineMove(i: number, e: PointerEvent) {
  if (dragIndex.value !== i) return
  lastClientY = e.clientY
  updateDragCut()
}

function onLineUp(i: number, e: PointerEvent) {
  if (dragIndex.value !== i) return
  dragIndex.value = null
  stopAutoScroll()
  const el = e.currentTarget as HTMLElement | null
  el?.releasePointerCapture?.(e.pointerId)
  syncScroll()
}

/** 在指定源像素高度处插入切线（四舍五入并夹到 1 ~ H-1；该位置已有切线则改为选中它） */
function insertCutAt(value: number) {
  const h = H.value
  if (!Number.isFinite(h) || h <= 1) return
  const v = Math.min(h - 1, Math.max(1, Math.round(value)))
  const existing = cuts.value.findIndex((c) => c === v)
  if (existing >= 0) {
    selectedLine.value = existing
    return
  }
  const next = [...cuts.value, v].sort((a, b) => a - b)
  cuts.value = next
  selectedLine.value = next.indexOf(v)
}

/** 「＋ 添加切线」：直接在当前大图预览可视区的垂直中心插入切线 */
function addCut() {
  const vp = viewportRef.value
  const stage = stageRef.value
  if (!vp || !stage || scale.value <= 0) return
  const vpRect = vp.getBoundingClientRect()
  const stageRect = stage.getBoundingClientRect()
  const centerClientY = vpRect.top + vp.clientTop + vp.clientHeight / 2
  insertCutAt((centerClientY - stageRect.top) / scale.value)
}

/** 双击大图预览空白处：在点击位置插入切线（切线上双击仍是删除，由 `.stop` 拦住） */
function onStageDblClick(e: MouseEvent) {
  const stage = stageRef.value
  if (!stage || scale.value <= 0) return
  const rect = stage.getBoundingClientRect()
  insertCutAt((e.clientY - rect.top) / scale.value)
}

/** 清除所有切线（不切，整张输出） */
function clearCuts() {
  cuts.value = []
  selectedLine.value = null
  dragIndex.value = null
  stopAutoScroll()
}

/** 点击底部分段标签：滚动到该段起始位置（即上一道切线处），并选中那条切线；第 1 段回到图片顶部 */
function jumpToSlice(s: SliceRange) {
  const vp = viewportRef.value
  if (!vp) return
  const lineIndex = s.index - 1
  selectedLine.value = lineIndex >= 0 && lineIndex < cuts.value.length ? lineIndex : null
  vp.scrollTop = Math.max(0, s.start * scale.value - Math.round(vp.clientHeight * 0.3))
  syncScroll()
}

function removeCut(i: number | null) {
  if (i === null || i < 0 || i >= cuts.value.length) return
  cuts.value = cuts.value.filter((_, idx) => idx !== i)
  selectedLine.value = null
  dragIndex.value = null
  stopAutoScroll()
}

onBeforeUnmount(() => {
  stopAutoScroll()
  ro?.disconnect()
  ro = null
  if (previewUrl.value) URL.revokeObjectURL(previewUrl.value)
})

/* ── 校验与展示 ── */
const validation = computed(() => validateCutLines(cuts.value, H.value))
const suggestedCount = computed(() => Math.max(1, Math.ceil(H.value / LONG_IMAGE_MAX_HEIGHT)))
const sliceCount = computed(() => validation.value.slices.length)
const manySlices = computed(() => sliceCount.value > LONG_IMAGE_MANY_SLICES)
/** 超过 2000px 的段（仅提示可能被压缩，不拦截上传） */
const oversizeSlices = computed(() =>
  validation.value.slices.filter((s) => s.height > LONG_IMAGE_MAX_HEIGHT),
)

function sliceOversize(s: SliceRange): boolean {
  return s.height > LONG_IMAGE_MAX_HEIGHT
}

function fmt(n: number): string {
  return n.toLocaleString('en-US')
}
</script>

<template>
  <el-dialog
    :model-value="true"
    :title="queueTotal > 1 ? `长图裁剪（第 ${queueIndex}/${queueTotal} 张）` : '长图裁剪'"
    width="min(900px, 94vw)"
    top="5vh"
    :close-on-click-modal="false"
    append-to-body
    @update:model-value="(v: boolean) => { if (!v) emit('decide', { kind: 'cancel' }) }"
  >
    <div v-if="canCrop" class="lc-tip">
      原图 {{ size.width }}×{{ size.height }} px，高度超过 {{ LONG_IMAGE_MAX_HEIGHT }}px，NGA
      会明显压缩长图。建议拆成 {{ suggestedCount }} 张（每段 ≤ {{ LONG_IMAGE_MAX_HEIGHT }}px）上传，保留清晰度。
    </div>
    <div v-else class="lc-tip">
      原图 {{ size.width }}×{{ size.height }} px，像素过多，超出浏览器内可裁剪的范围（宽×高超过 5000 万像素）；
      请选择「原图上传」或「取消」。
    </div>

    <!-- 预览：左侧整图总览 + 右侧可滚动 / 可缩放主预览 -->
    <div v-if="canCrop" class="lc-preview">
      <div ref="ovWrapRef" class="lc-ov" title="整图总览：点击可跳转预览位置">
        <div
          v-if="ovRender.w > 1"
          ref="ovStageRef"
          class="lc-ov-stage"
          :style="{ width: `${ovRender.w}px`, height: `${ovRender.h}px` }"
          @click="onOverviewClick"
        >
          <img class="lc-img" :src="previewUrl" alt="" draggable="false" />
          <div
            v-for="(cut, i) in cuts"
            :key="i"
            class="lc-ov-line"
            :class="{ active: selectedLine === i }"
            :style="{ top: `${(cut / H) * 100}%` }"
          ></div>
          <div
            class="lc-ov-window"
            :style="{ top: `${ovWindow.top}%`, height: `${ovWindow.height}%` }"
          ></div>
        </div>
      </div>

      <div class="lc-main">
        <div class="lc-zoom">
          <span class="lc-zoom-label">预览</span>
          <el-button size="small" :disabled="scale <= 0.2" @click="zoomOut">−</el-button>
          <span class="lc-zoom-val">{{ zoomPct }}%</span>
          <el-button size="small" :disabled="scale >= 3" @click="zoomIn">＋</el-button>
          <el-button size="small" :disabled="zoom === 'fit'" @click="applyZoom('fit')">
            适应宽度
          </el-button>
          <span class="lc-hint">滚动预览查看细节；拖动切线调整裁剪位置</span>
        </div>
        <div ref="viewportRef" class="lc-viewport" @scroll="syncScroll">
          <div
            ref="stageRef"
            class="lc-stage"
            :style="{ width: `${stageW}px`, height: `${stageH}px` }"
            title="双击空白处添加切线"
            @dblclick="onStageDblClick"
          >
            <img class="lc-img" :src="previewUrl" alt="长图预览" draggable="false" />
            <div
              v-for="(cut, i) in cuts"
              :key="i"
              class="lc-line"
              :class="{ active: selectedLine === i, dragging: dragIndex === i }"
              :style="{ top: `${(cut / H) * 100}%` }"
              :title="`切点 ${cut}px（拖动调整，双击删除）`"
              @pointerdown="onLineDown(i, $event)"
              @pointermove="onLineMove(i, $event)"
              @pointerup="onLineUp(i, $event)"
              @pointercancel="onLineUp(i, $event)"
              @dblclick.stop="removeCut(i)"
            >
              <span class="lc-line-tag">✂ {{ fmt(cut) }}px</span>
            </div>
          </div>
        </div>
      </div>
    </div>

    <div v-if="canCrop" class="lc-toolbar">
      <el-button size="small" @click="addCut">＋ 添加切线</el-button>
      <el-button size="small" :disabled="selectedLine === null" @click="removeCut(selectedLine)">
        删除选中切线
      </el-button>
      <el-button size="small" :disabled="!cuts.length" @click="clearCuts">清除所有切线</el-button>
      <el-button size="small" @click="resetCuts">重置均分</el-button>
      <span class="lc-hint">双击预览空白处添加切线，双击切线删除；点左侧总览可跳到对应位置</span>
    </div>

    <div v-if="canCrop" class="lc-slices">
      <button
        v-for="s in validation.slices"
        :key="s.index"
        type="button"
        class="lc-slice"
        :class="{ over: sliceOversize(s) }"
        :title="s.index === 0 ? '回到图片顶部' : `跳转到第 ${s.index} 条切线（${s.start}px）`"
        @click="jumpToSlice(s)"
      >
        第 {{ s.index + 1 }} 段 · {{ s.height }}px
      </button>
    </div>
    <div v-if="canCrop && !validation.ok && validation.error" class="lc-error">{{ validation.error }}</div>
    <div v-if="canCrop && oversizeSlices.length" class="lc-warn">
      第 {{ oversizeSlices.map((s) => s.index + 1).join('、') }} 段超过 {{ LONG_IMAGE_MAX_HEIGHT }}px，
      上传后可能被 NGA 压缩；仍可继续裁剪并上传。
    </div>
    <div v-if="canCrop && manySlices" class="lc-warn">
      将拆成 {{ sliceCount }} 张，数量较多，可能触及单帖附件数量上限，也可能影响阅读；可考虑「原图上传」。
    </div>

    <template #footer>
      <div class="lc-footer">
        <el-checkbox v-model="autoInsert" :disabled="!canCrop">
          裁剪上传后自动插入正文（折叠收起，按顺序连排）
        </el-checkbox>
        <div class="lc-actions">
          <el-button @click="emit('decide', { kind: 'cancel' })">取消</el-button>
          <el-button @click="emit('decide', { kind: 'original' })">原图上传</el-button>
          <el-button
            type="primary"
            :disabled="!canCrop || !validation.ok"
            @click="emit('decide', { kind: 'slices', cuts: [...cuts], autoInsert })"
          >
            裁剪并上传
          </el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.lc-tip {
  font-size: 13px;
  line-height: 1.6;
  color: var(--nga-txt2, #909399);
}

/* 预览区：左总览 + 右主预览 */
.lc-preview {
  display: flex;
  gap: 8px;
  height: min(56vh, 540px);
  min-height: 300px;
  margin: 10px 0 8px;
}
.lc-ov {
  flex: none;
  width: 78px;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--nga-bg2, #f5f7fa);
  border-radius: 4px;
  overflow: hidden;
  cursor: pointer;
}
.lc-ov-stage {
  position: relative;
  flex: none;
  user-select: none;
  box-shadow: 0 1px 4px rgb(0 0 0 / 18%);
  overflow: hidden;
}
.lc-ov-line {
  position: absolute;
  left: 0;
  right: 0;
  height: 0;
  border-top: 1px solid var(--el-color-danger, #f56c6c);
  pointer-events: none;
}
.lc-ov-line.active {
  border-top: 2px solid var(--el-color-primary, #409eff);
}
.lc-ov-window {
  position: absolute;
  left: 0;
  right: 0;
  border: 1px solid var(--el-color-primary, #409eff);
  background: rgb(64 158 255 / 14%);
  box-sizing: border-box;
  pointer-events: none;
}
.lc-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.lc-zoom {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}
.lc-zoom .el-button + .el-button {
  margin-left: 0;
}
.lc-zoom-label {
  font-size: 12px;
  color: var(--nga-txt2, #909399);
}
.lc-zoom-val {
  min-width: 44px;
  text-align: center;
  font-size: 12px;
  font-variant-numeric: tabular-nums;
  color: var(--el-text-color-regular, #606266);
}
.lc-viewport {
  flex: 1;
  min-height: 0;
  overflow: auto;
  background: var(--nga-bg2, #f5f7fa);
  border-radius: 4px;
  overscroll-behavior: contain;
}
.lc-stage {
  position: relative;
  margin: 0 auto;
  user-select: none;
  box-shadow: 0 1px 6px rgb(0 0 0 / 18%);
}
.lc-img {
  display: block;
  width: 100%;
  height: 100%;
  pointer-events: none;
  -webkit-user-drag: none;
}
.lc-line {
  position: absolute;
  left: 0;
  right: 0;
  height: 26px;
  transform: translateY(-50%);
  display: flex;
  align-items: center;
  justify-content: flex-end;
  cursor: ns-resize;
  touch-action: none;
  z-index: 2;
}
.lc-line::before {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  top: 50%;
  border-top: 2px dashed var(--el-color-danger, #f56c6c);
  pointer-events: none;
}
.lc-line.active::before,
.lc-line.dragging::before {
  border-top-style: solid;
  border-top-color: var(--el-color-primary, #409eff);
  border-top-width: 3px;
}
.lc-line-tag {
  position: relative;
  margin-right: 4px;
  padding: 0 6px;
  font-size: 12px;
  line-height: 18px;
  color: #fff;
  background: rgb(0 0 0 / 66%);
  border-radius: 3px;
  white-space: nowrap;
  pointer-events: none;
}
.lc-line.active .lc-line-tag,
.lc-line.dragging .lc-line-tag {
  background: var(--el-color-primary, #409eff);
}
.lc-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-bottom: 8px;
}
.lc-toolbar .el-button + .el-button {
  margin-left: 0;
}
.lc-hint {
  font-size: 12px;
  color: var(--nga-txt2, #909399);
}
.lc-slices {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.lc-slice {
  padding: 1px 8px;
  font-family: inherit;
  font-size: 12px;
  line-height: 20px;
  border: 1px solid transparent;
  border-radius: 10px;
  cursor: pointer;
  color: var(--el-color-success, #67c23a);
  background: var(--el-color-success-light-9, #f0f9eb);
}
.lc-slice:hover {
  border-color: currentColor;
}
.lc-slice.over {
  color: var(--el-color-warning, #e6a23c);
  background: var(--el-color-warning-light-9, #fdf6ec);
}
.lc-error {
  margin-top: 6px;
  font-size: 12px;
  color: var(--el-color-danger, #f56c6c);
}
.lc-warn {
  margin-top: 6px;
  font-size: 12px;
  color: var(--el-color-warning, #e6a23c);
}
.lc-footer {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.lc-actions {
  display: flex;
  gap: 8px;
}
.lc-actions .el-button + .el-button {
  margin-left: 0;
}
</style>
