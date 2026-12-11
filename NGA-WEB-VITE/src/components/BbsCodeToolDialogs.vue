<script setup lang="ts">
/**
 * BBCode 工具栏的插入类弹窗（折叠 / 列表 / 表格 / 骰子）
 *
 * 用法：`PostForm` 的工具栏按钮调用 `open(kind, 选区文本)` 打开对应弹窗，
 * 用户确认后 `emit('insert', text, cursor)`，由调用方按打开时记录的光标区间替换文本。
 *
 * 语法契约（见 `utils/bbscode/tags.ts` 与 `components/BbsCodeRender.vue`）：
 * - 折叠：`[collapse=标题]正文[/collapse]`，标题即参数（官方限制 1-50 字）；
 *   不填标题写 `[collapse]正文[/collapse]`，渲染时占位文案为「折叠内容」。
 * - 列表：`[list]` 无序 / `[list=1]` 有序（渲染端按 `params.value === '1'` 判定），
 *   条目以自闭合 `[*]` 分段。
 * - 表格：`[table]` 包住多行 `[tr]`，每行内多格 `[td]`。
 * - 骰子：官方 `bbscode.js:685` 正则 `\[dice\]([\dd+\s]+?)\[/dice\]`，多项以 `+` 连接
 *   （如 `[dice]1d100+2d50[/dice]`）；单个骰子数量上限 10、面数上限 100000，
 *   超限服务端会渲染成「OUT OF LIMIT / ERROR」。
 */
import { computed, ref } from 'vue'

/** 支持的插入类型 */
type ToolKind = 'collapse' | 'list' | 'table' | 'dice'

/** 骰子一项：`count` 个 `sides` 面 */
interface DiceRow {
  count: number
  sides: number
}

const emit = defineEmits<{
  /** `text` 为生成的 BBCode；`cursor` 为插入后光标相对插入文本的偏移（缺省落在末尾） */
  insert: [text: string, cursor?: number]
}>()

/** 折叠标题长度上限（官方 `[collapse(=[^\]]{1,50})?]`） */
const COLLAPSE_TITLE_MAX = 50
/** 单个骰子数量 / 面数上限（官方 `bbscode.js:685`） */
const DICE_COUNT_MAX = 10
const DICE_SIDES_MAX = 100000
/** 列表条目数 / 表格行列数的界面可输入范围 */
const LIST_COUNT_MAX = 30
const TABLE_SIZE_MAX = 20
/** 骰子最多可配置的项数（避免一次插入过长） */
const DICE_ROWS_MAX = 10

const visible = ref(false)
const kind = ref<ToolKind>('collapse')
/** 打开弹窗时编辑区的选区文本（折叠作正文、列表按行拆成条目） */
const selection = ref('')

const collapseTitle = ref('')
const listOrdered = ref(false)
const listCount = ref(3)
const tableRows = ref(3)
const tableCols = ref(3)
const diceRows = ref<DiceRow[]>([])

const TITLES: Record<ToolKind, string> = {
  collapse: '插入折叠',
  list: '插入列表',
  table: '插入表格',
  dice: '插入骰子',
}

/** 打开指定类型的弹窗（每次打开都重置为默认值） */
function open(k: ToolKind, sel = '') {
  kind.value = k
  selection.value = sel
  if (k === 'collapse') collapseTitle.value = ''
  if (k === 'list') {
    listOrdered.value = false
    listCount.value = sel.trim() ? Math.max(1, sel.split(/\r?\n/).filter((s) => s.trim()).length) : 3
  }
  if (k === 'table') {
    tableRows.value = 3
    tableCols.value = 3
  }
  if (k === 'dice') diceRows.value = [{ count: 1, sides: 100 }]
  visible.value = true
}
defineExpose({ open })

/** 取整并夹在 [min, max]（输入框清空时 `v-model.number` 可能给出 NaN/空串） */
function clampInt(v: unknown, min: number, max: number): number {
  const n = Math.round(Number(v))
  if (!Number.isFinite(n)) return min
  return Math.min(max, Math.max(min, n))
}

/** 列表条目：优先取选区里的非空行，不够则用占位文案补齐 */
function listItems(n: number): string[] {
  const lines = selection.value
    .split(/\r?\n/)
    .map((s) => s.trim())
    .filter(Boolean)
  return Array.from({ length: n }, (_, i) => lines[i] ?? `条目 ${i + 1}`)
}

/** 各类型的生成结果（骰子同时作为预览展示） */
const preview = computed(() => {
  if (kind.value === 'collapse') {
    const title = collapseTitle.value.trim().slice(0, COLLAPSE_TITLE_MAX)
    const head = title ? `[collapse=${title}]` : '[collapse]'
    return `${head}${selection.value}[/collapse]`
  }
  if (kind.value === 'list') {
    const body = listItems(clampInt(listCount.value, 1, LIST_COUNT_MAX))
      .map((s) => `[*] ${s}`)
      .join('\n')
    return `${listOrdered.value ? '[list=1]' : '[list]'}\n${body}\n[/list]`
  }
  if (kind.value === 'table') {
    const rows = clampInt(tableRows.value, 1, TABLE_SIZE_MAX)
    const cols = clampInt(tableCols.value, 1, TABLE_SIZE_MAX)
    const row = `[tr]${'[td][/td]'.repeat(cols)}[/tr]`
    return `[table]\n${Array.from({ length: rows }, () => row).join('\n')}\n[/table]`
  }
  const terms = diceRows.value.map(
    (d) => `${clampInt(d.count, 1, DICE_COUNT_MAX)}d${clampInt(d.sides, 2, DICE_SIDES_MAX)}`,
  )
  return `[dice]${terms.join('+') || '1d100'}[/dice]`
})

/**
 * 插入后光标位置：
 * - 折叠且无选区 → 落在两个标签之间，方便直接写正文；
 * - 其余 → 落在插入文本末尾（列表/表格/骰子均为整块插入）。
 */
const insertCursor = computed(() => {
  if (kind.value === 'collapse' && !selection.value) return preview.value.indexOf('[/collapse]')
  return preview.value.length
})

function addDice() {
  if (diceRows.value.length >= DICE_ROWS_MAX) return
  diceRows.value.push({ count: 1, sides: 100 })
}
function removeDice(index: number) {
  diceRows.value.splice(index, 1)
  if (!diceRows.value.length) diceRows.value.push({ count: 1, sides: 100 })
}

function confirm() {
  emit('insert', preview.value, insertCursor.value)
  visible.value = false
}
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="TITLES[kind]"
    width="460px"
    append-to-body
    class="bbs-tool-dialog"
  >
    <!-- 折叠：标题可为空 -->
    <template v-if="kind === 'collapse'">
      <div class="td-row">
        <span class="td-label">折叠标题</span>
        <el-input
          v-model="collapseTitle"
          :maxlength="COLLAPSE_TITLE_MAX"
          show-word-limit
          clearable
          placeholder="可留空（展开后显示「折叠内容」）"
        />
      </div>
      <p class="td-tip">
        标题作为 <code>[collapse=标题]</code> 的参数；当前选区会作为折叠正文，
        留空标题则插入 <code>[collapse]</code>。
      </p>
    </template>

    <!-- 列表：有序 / 无序 + 条目数 -->
    <template v-else-if="kind === 'list'">
      <div class="td-row">
        <span class="td-label">类型</span>
        <el-radio-group v-model="listOrdered" size="small">
          <el-radio-button :value="false">无序</el-radio-button>
          <el-radio-button :value="true">有序</el-radio-button>
        </el-radio-group>
      </div>
      <div class="td-row">
        <span class="td-label">条目数</span>
        <el-input-number v-model="listCount" :min="1" :max="LIST_COUNT_MAX" size="small" />
      </div>
      <p class="td-tip">
        有序列表写作 <code>[list=1]</code>，无序为 <code>[list]</code>；条目以 <code>[*]</code> 分隔。
        选区里有内容时按行填入条目，不足的用占位文案补齐。
      </p>
    </template>

    <!-- 表格：行列数 -->
    <template v-else-if="kind === 'table'">
      <div class="td-row">
        <span class="td-label">行数</span>
        <el-input-number v-model="tableRows" :min="1" :max="TABLE_SIZE_MAX" size="small" />
      </div>
      <div class="td-row">
        <span class="td-label">列数</span>
        <el-input-number v-model="tableCols" :min="1" :max="TABLE_SIZE_MAX" size="small" />
      </div>
      <p class="td-tip">
        生成 <code>[table]</code> + 每行 <code>[tr]</code> + 每格 <code>[td]</code>，单元格留空待填。
      </p>
    </template>

    <!-- 骰子：多个骰子 + BBCode 预览 -->
    <template v-else>
      <div v-for="(d, i) in diceRows" :key="i" class="td-dice-row">
        <span class="td-label">骰子 {{ i + 1 }}</span>
        <el-input-number v-model="d.count" :min="1" :max="DICE_COUNT_MAX" size="small" />
        <span class="td-unit">个</span>
        <el-input-number v-model="d.sides" :min="2" :max="DICE_SIDES_MAX" size="small" class="td-sides" />
        <span class="td-unit">面</span>
        <el-button
          size="small"
          text
          type="danger"
          :disabled="diceRows.length === 1"
          @click="removeDice(i)"
        >
          移除
        </el-button>
      </div>
      <div class="td-dice-actions">
        <el-button size="small" :disabled="diceRows.length >= DICE_ROWS_MAX" @click="addDice">
          添加骰子
        </el-button>
        <span class="td-tip">多个骰子以 <code>+</code> 连接，例如 <code>1d100+2d50</code>（合计仍是一次投掷结果）。</span>
      </div>
      <div class="td-preview-label">BBCode 预览</div>
      <code class="td-preview">{{ preview }}</code>
      <p class="td-tip">
        单个骰子数量不超过 {{ DICE_COUNT_MAX }}、面数不超过 {{ DICE_SIDES_MAX }}，
        否则官方渲染为「OUT OF LIMIT」。
      </p>
    </template>

    <template #footer>
      <el-button size="small" @click="visible = false">取消</el-button>
      <el-button size="small" type="primary" @click="confirm">插入</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.td-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}
.td-label {
  flex: 0 0 64px;
  color: var(--nga-txt2, #606266);
  font-size: 13px;
}
.td-unit {
  color: var(--nga-txt2, #909399);
  font-size: 12px;
}
.td-sides {
  width: 140px;
}
.td-tip {
  margin: 4px 0 0;
  color: var(--nga-txt2, #909399);
  font-size: 12px;
  line-height: 1.7;
}
.td-dice-row {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 8px;
}
.td-dice-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}
.td-preview-label {
  margin-bottom: 4px;
  font-size: 12px;
  color: var(--nga-txt2, #606266);
}
.td-preview {
  display: block;
  padding: 8px;
  border-radius: 4px;
  background: var(--nga-bg2, #f5f7fa);
  font-size: 12px;
  line-height: 1.6;
  word-break: break-all;
  white-space: pre-wrap;
}
code {
  padding: 0 2px;
  border-radius: 2px;
  background: var(--nga-bg2, #f5f7fa);
}
</style>