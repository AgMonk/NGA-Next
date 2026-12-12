<script setup lang="ts">
/**
 * 发帖正文编辑器：CodeMirror 6 封装（参考 ts-nga-local 的 `PostTextArea`）
 *
 * 替代原生 `<textarea>`，行为对齐原控件语义：
 * - `v-model` 同步正文（字数统计 / 预览 / 提交逻辑不变）；
 * - IDE 式自动补全：`[` → BBCode 标签与颜色（内置），`@` → 官方表情（带图预览，
 *   父组件经 `autoCompletion` 传入）；第三方表情等新规则将来以同一形态追加；
 * - 对父组件暴露 `bracket` / `insertAt` / `replaceRange` / `getSelection` / `focus`，
 *   签名对应原 textarea 的 selectionStart/End 拼接写法，工具栏函数按位平移；
 * - 粘贴图片（剪贴板 `image/*`）→ `emit('paste-image', files)`，由父组件上传为附件，
 *   正文不插入任何文本（普通文字粘贴仍走默认行为）。
 */
import { nextTick, ref, watch } from 'vue'
import { Codemirror } from 'vue-codemirror'
import { EditorView, keymap, placeholder as cmPlaceholder } from '@codemirror/view'
import { EditorSelection, EditorState, Prec } from '@codemirror/state'
import {
  autocompletion,
  type Completion,
  type CompletionContext,
  type CompletionResult,
} from '@codemirror/autocomplete'
import { BB_CODE_COMPLETION, type CompletionOption } from '@/utils/postCompletion'

const props = withDefaults(
  defineProps<{
    modelValue?: string
    placeholder?: string
    /** 近似原 textarea 的 rows：决定编辑器最小高度 */
    rows?: number
    disabled?: boolean
    autoFocus?: boolean
    /** 追加的补全规则（表情等），与内置 BBCode 规则合并 */
    autoCompletion?: Array<CompletionOption>
  }>(),
  {
    modelValue: '',
    placeholder: '',
    rows: 12,
    disabled: false,
    autoFocus: false,
    autoCompletion: () => [],
  },
)
const emit = defineEmits<{
  (e: 'update:modelValue', v: string): void
  (e: 'ctrlEnter'): void
  /**
   * 粘贴图片（剪贴板里的 `image/*` 文件）：交给父组件按附件上传，
   * 正文不插入任何内容。父组件不监听时图片粘贴被吞掉（默认也不会产生文本）。
   */
  (e: 'paste-image', files: File[]): void
}>()

const content = ref(props.modelValue)
// 编辑器 → 外部（打字）
watch(content, (c) => emit('update:modelValue', c))
// 外部 → 编辑器（回填 / 清空 / 评论弹窗重置）：
// 程序化改写正文后把光标跟随落到文档末尾——CodeMirror 的 changes 默认把光标
// clamp 在原偏移（回填前光标在 0，替换后仍停 0），表现为「光标在开头」。
watch(
  () => props.modelValue,
  (v) => {
    if (v !== content.value) {
      content.value = v
      void nextTick(() => {
        const view = viewRef.value
        if (view) view.dispatch({ selection: { anchor: view.state.doc.length } })
      })
    }
  },
)

/**
 * 补全匹配：遍历规则，`matchBefore` 命中的把候选汇总到同一面板
 * （如输入 `[` 只出 BBCode；`@` 只出表情）。无命中返回 null 不弹面板。
 */
function autoCompletionMatcher(context: CompletionContext): CompletionResult | null {
  const options: Completion[] = []
  let from = 0
  for (const rule of [BB_CODE_COMPLETION, ...props.autoCompletion]) {
    const word = context.matchBefore(rule.expr)
    if (word) {
      from = word.from
      options.push(...rule.options)
    }
  }
  return options.length ? { from, options } : null
}

/**
 * 从剪贴板取图片文件。
 *
 * 浏览器对「复制图片 / 截图 / 网页图片另存为剪贴板」的投递形态不一：
 * 多数走 `items[kind=file]`（可从 `getAsFile()` 拿到 Blob），个别只填 `files`，
 * 所以两条路都收；只要不是 `image/*` 一律不处理，文本框的普通文字粘贴保持不变。
 */
function clipboardImageFiles(dt: DataTransfer | null): File[] {
  if (!dt) return []
  const out: File[] = []
  for (const item of Array.from(dt.items ?? [])) {
    if (item.kind !== 'file' || !item.type.startsWith('image/')) continue
    const f = item.getAsFile()
    if (f) out.push(f)
  }
  if (!out.length) {
    for (const f of Array.from(dt.files ?? [])) {
      if (f.type.startsWith('image/')) out.push(f)
    }
  }
  return out
}

/**
 * 扩展：软换行、占位提示、自动补全（只读态由 vue-codemirror 的 disabled prop 处理）、
 * Ctrl+Enter（Mod-Enter：Windows/Linux 为 Ctrl，macOS 为 Cmd）→ emit('ctrlEnter')，
 * 由父组件接提交动作（只在编辑框内生效）。
 * 粘贴图片 → emit('paste-image') 交父组件上传为附件（阻止默认，避免把文件名当文本塞进正文）。
 */
const extensions = [
  EditorView.lineWrapping,
  cmPlaceholder(props.placeholder),
  autocompletion({ override: [autoCompletionMatcher] }),
  EditorView.domEventHandlers({
    paste(event) {
      const files = clipboardImageFiles(event.clipboardData)
      if (!files.length) return false
      event.preventDefault()
      emit('paste-image', files)
      return true
    },
  }),
  // 必须高于 basicSetup 的默认 keymap：@codemirror/commands 默认把
  // `Mod-Enter` 绑到 insertBlankLine，普通 keymap 会被它先消费。
  Prec.highest(
    keymap.of([
      {
        key: 'Mod-Enter',
        run: () => {
          emit('ctrlEnter')
          return true
        },
      },
    ]),
  ),
]

const viewRef = ref<EditorView>()

const onReady = (payload: { view: EditorView; state: EditorState }) => {
  const v = payload.view
  viewRef.value = v
  // 光标落到文档末尾（弹窗打开时从空内容起步）
  v.dispatch({ selection: { anchor: v.state.doc.length } })
  if (props.autoFocus) v.focus()
}

/** 选区快照（文档偏移）：工具栏弹窗用它记录「打开时的光标区间」 */
function getSelection(): { start: number; end: number } {
  const v = viewRef.value
  const range = v?.state.selection.ranges[0]
  const len = v ? v.state.doc.length : content.value.length
  return { start: range?.from ?? len, end: range?.to ?? len }
}

/** 选区前后包裹，选中中间部分（对齐原 textarea 的 `surround`） */
function bracket(before: string, after = before) {
  const v = viewRef.value
  if (!v) {
    content.value += before + after
    return
  }
  const { from, to } = v.state.selection.ranges[0]
  v.dispatch({ changes: { from: to, to, insert: after } })
  v.dispatch({
    changes: { from, to: from, insert: before },
    selection: EditorSelection.range(from + before.length, to + before.length),
  })
  focus()
}

/** 光标处插入（选区被替换，对齐原 `insertText`） */
function insertAt(text: string) {
  const v = viewRef.value
  if (!v) {
    content.value += text
    return
  }
  const { from, to } = v.state.selection.ranges[0]
  replaceRange(from, to, text)
}

/** 按 `[from, to)` 替换文本，`cursor` 为插入后光标的相对偏移（缺省落在末尾） */
function replaceRange(from: number, to: number, text: string, cursor?: number) {
  const v = viewRef.value
  if (!v) return
  const pos = from + (cursor ?? text.length)
  v.dispatch({ changes: { from, to, insert: text }, selection: { anchor: pos } })
  focus()
}

function focus() {
  setTimeout(() => viewRef.value?.focus(), 50)
}

defineExpose({ bracket, insertAt, replaceRange, getSelection, focus })
</script>

<template>
  <div class="post-text-area" :style="{ '--pta-rows': rows }">
    <codemirror v-model="content" :extensions="extensions" :disabled="disabled" @ready="onReady" />
  </div>
</template>

<style scoped>
.post-text-area {
  border: 1px solid var(--el-border-color, #e4e7ed);
  border-radius: 4px;
  overflow: hidden;
}
.post-text-area:focus-within {
  border-color: var(--el-color-primary, #409eff);
}
/* 对齐原 textarea 的字号行高与 rows 高度手感 */
.post-text-area :deep(.cm-editor) {
  min-height: calc(var(--pta-rows, 12) * 1.7em + 14px);
  font-size: 14px;
  line-height: 1.7;
}
.post-text-area :deep(.cm-editor.cm-focused) {
  outline: none;
}
.post-text-area :deep(.cm-content) {
  padding: 7px 0;
}
.post-text-area :deep(.cm-line) {
  padding: 0 8px;
}
.post-text-area :deep(.cm-placeholder) {
  color: var(--el-text-color-placeholder, #a8abb2);
}
/* 补全面板：紧凑行高、预览面板样式（info 渲染的色块/表情图） */
.post-text-area :deep(.cm-tooltip.cm-tooltip-autocomplete > ul) {
  font-family: inherit;
  max-height: 260px;
}
.post-text-area :deep(.cm-completionInfo) {
  padding: 6px;
  max-width: 300px;
}
</style>
