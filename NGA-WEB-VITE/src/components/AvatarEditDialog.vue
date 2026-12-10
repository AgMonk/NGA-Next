<script setup lang="ts">
/**
 * 编辑头像（用户中心，仅本人）
 *
 * 契约：`api/avatar.ts`（官方 `common.js:283-292` / `imgEdit.js:1295-1465`）：
 * 1. `set_avatar get&edit=1` 取当前头像列表 + checksum + 上传端点；
 * 2. 上传：把「保留的旧头像（keep）+ 新图片（dataURL）」一起 multipart 提交到 `/upload`；
 * 3. 设置：把上传返回的头像串提交给 `set_avatar set`；**空串 = 删除全部头像**。
 *
 * 限制（官方同款）：最多 5 张、单张 ≤15MB、仅 png/jpeg/gif；服务端可能把图片
 * 转成 jpg（不能假设扩展名不变）。
 */
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  avatarSlotOf,
  fetchAvatarEditInfo,
  setAvatar,
  uploadAvatar,
  type AvatarEditInfo,
} from '@/api/avatar'
import { displaySrc, imageExhausted, reportImageError } from '@/utils/imageSource'
import BrokenImage from '@/components/BrokenImage.vue'

const props = defineProps<{ modelValue: boolean; uid: string | number }>()
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'saved'): void
}>()

const loading = ref(false)
const busy = ref(false)
const errorText = ref('')
const ctx = ref<AvatarEditInfo>()
/** 现有头像里被标记删除的地址 */
const removed = ref<Set<string>>(new Set())
/** 新增图片（dataURL） */
const pending = ref<Array<{ name: string; dataUrl: string }>>([])
const fileInput = ref<HTMLInputElement>()

const MAX = 5
const MAX_SIZE = 15 * 1024 * 1024

const kept = computed(() =>
  (ctx.value?.avatars ?? []).filter((url) => !removed.value.has(url)),
)
const total = computed(() => kept.value.length + pending.value.length)
const canAdd = computed(() => total.value < MAX)

async function load() {
  loading.value = true
  errorText.value = ''
  removed.value = new Set()
  pending.value = []
  try {
    ctx.value = await fetchAvatarEditInfo(props.uid)
  } catch (e) {
    errorText.value = e instanceof Error ? e.message : String(e)
  } finally {
    loading.value = false
  }
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) void load()
  },
)

function toggleRemove(url: string) {
  const next = new Set(removed.value)
  if (next.has(url)) next.delete(url)
  else next.add(url)
  removed.value = next
}

function pickFile() {
  fileInput.value?.click()
}

function readFile(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result ?? ''))
    reader.onerror = () => reject(new Error('读取文件失败'))
    reader.readAsDataURL(file)
  })
}

async function onFiles(e: Event) {
  const input = e.target as HTMLInputElement
  const files = Array.from(input.files ?? [])
  input.value = ''
  for (const f of files) {
    if (!/^image\/(png|jpeg|gif)$/i.test(f.type)) {
      ElMessage.warning(`${f.name}：仅支持 png / jpeg / gif`)
      continue
    }
    if (f.size > MAX_SIZE) {
      ElMessage.warning(`${f.name}：超过 15MB`)
      continue
    }
    if (total.value >= MAX) {
      ElMessage.warning(`最多 ${MAX} 张头像`)
      break
    }
    pending.value.push({ name: f.name, dataUrl: await readFile(f) })
  }
}

function dropPending(index: number) {
  pending.value.splice(index, 1)
}

async function save() {
  const info = ctx.value
  if (!info) return
  busy.value = true
  try {
    // 保留项：站内头像传 keep，绝对/站外条目原样回传
    const keep = kept.value.map((url) => {
      const slot = avatarSlotOf(url, props.uid)
      return slot ? { key: slot, value: 'keep' } : { key: '', value: url }
    })
    const url = await uploadAvatar({
      uid: props.uid,
      checksum: info.checksum,
      keep,
      files: pending.value.map((p) => p.dataUrl),
    })
    const msg = await setAvatar(props.uid, url)
    ElMessage.success(msg || '头像已保存')
    emit('saved')
    emit('update:modelValue', false)
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    busy.value = false
  }
}

async function clearAll() {
  try {
    await ElMessageBox.confirm('确定删除全部头像？删除后恢复需要重新上传。', '删除头像', {
      type: 'warning',
      confirmButtonText: '删除',
      confirmButtonClass: 'el-button--danger',
    })
  } catch {
    return
  }
  busy.value = true
  try {
    const msg = await setAvatar(props.uid, '')
    ElMessage.success(msg || '头像已清空')
    emit('saved')
    emit('update:modelValue', false)
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    title="编辑头像"
    width="640px"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-alert v-if="errorText" type="warning" :title="errorText" show-icon :closable="false" />
    <div v-loading="loading">
      <p class="tip">
        最多 {{ MAX }} 张，单张 ≤15MB，支持 png / jpeg / gif；服务端可能把图片转成 jpg。
        当前 {{ total }} / {{ MAX }}。
      </p>
      <div class="grid">
        <div
          v-for="(url, i) in ctx?.avatars ?? []"
          :key="`old-${i}`"
          class="cell"
          :class="{ removed: removed.has(url) }"
        >
          <BrokenImage v-if="imageExhausted(url)" class="thumb" title="头像加载失败" />
          <img
            v-else
            :src="displaySrc(url)"
            class="thumb"
            alt="头像"
            loading="lazy"
            @error="reportImageError(url)"
          />
          <el-button size="small" text type="danger" @click="toggleRemove(url)">
            {{ removed.has(url) ? '撤销' : '删除' }}
          </el-button>
        </div>
        <div v-for="(p, i) in pending" :key="`new-${i}`" class="cell pending">
          <img :src="p.dataUrl" class="thumb" :alt="p.name" />
          <el-button size="small" text type="danger" @click="dropPending(i)">移除</el-button>
        </div>
        <div v-if="canAdd" class="cell add" @click="pickFile">
          <span>＋ 添加</span>
        </div>
      </div>
      <input
        ref="fileInput"
        type="file"
        accept="image/png,image/jpeg,image/gif"
        multiple
        hidden
        @change="onFiles"
      />
    </div>
    <template #footer>
      <el-button :disabled="busy" type="danger" plain @click="clearAll">删除全部头像</el-button>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="busy" :disabled="loading || !ctx" @click="save">
        保存
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.tip {
  margin: 0 0 10px;
  font-size: 12px;
  color: var(--nga-txt2);
}
.grid {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
}
.cell {
  width: 96px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}
.cell.removed .thumb {
  opacity: 0.3;
  filter: grayscale(1);
}
.thumb {
  width: 88px;
  height: 88px;
  object-fit: cover;
  border-radius: 6px;
  border: 1px solid var(--nga-border1);
}
.cell.add {
  width: 88px;
  height: 88px;
  border: 1px dashed var(--nga-border1);
  border-radius: 6px;
  justify-content: center;
  color: var(--nga-txt2);
  cursor: pointer;
}
.cell.add:hover {
  border-color: var(--el-color-primary);
  color: var(--el-color-primary);
}
</style>
