<script setup lang="ts">
/**
 * 编辑签名（用户中心，仅本人）
 *
 * 契约：`fetchSignature` / `setSignature`（`api/user.ts`，官方 `common.js:293-302`）。
 * - 打开时先取当前签名；保存时把 BBCode 原文提交；
 * - 清空并保存 = 删除签名（服务端接受空串，`[实测]` 2026-12-10）；
 * - 签名是 BBCode，这里给一个预览（`BbsCodeRender`）。
 */
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { fetchSignature, setSignature } from '@/api/user'
import {
  deleteSignImage,
  fetchSignImageContext,
  listSignImages,
  uploadSignImage,
  type SignImage,
  type SignImageContext,
} from '@/api/signImage'
import BbsCodeRender from '@/components/BbsCodeRender.vue'

const props = defineProps<{ modelValue: boolean; uid: string | number }>()
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'saved', sign: string): void
}>()

const loading = ref(false)
const saving = ref(false)
const sign = ref('')
const errorText = ref('')
const showPreview = ref(false)

/* ── 签名图片（2.11，官方 `imgEdit.js:1470-1600` + `common.js:6313-6340`） ── */
const imgCtx = ref<SignImageContext>()
const images = ref<SignImage[]>([])
const imgLoading = ref(false)
const uploading = ref(false)
const imgError = ref('')
const fileInput = ref<HTMLInputElement>()

/** 取上下文 + 已有图片；失败只提示图片区错误，不影响签名正文的编辑/保存 */
async function loadImages() {
  imgLoading.value = true
  imgError.value = ''
  try {
    if (!imgCtx.value) imgCtx.value = await fetchSignImageContext(props.uid)
    images.value = await listSignImages(imgCtx.value, props.uid)
  } catch (e) {
    imgError.value = e instanceof Error ? e.message : String(e)
  } finally {
    imgLoading.value = false
  }
}

/** 选择文件 → 读成 dataURL → 上传（官方单文件上限 15360K） */
function pickFile() {
  fileInput.value?.click()
}

async function onFileChange(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  if (file.size > 1024 * 15360) {
    ElMessage.warning('文件大小不能超过 15360K')
    return
  }
  if (!imgCtx.value) {
    ElMessage.warning('签名图片上传参数未就绪')
    return
  }
  uploading.value = true
  try {
    const dataUrl = await readAsDataUrl(file)
    await uploadSignImage(imgCtx.value, props.uid, dataUrl)
    ElMessage.success('已上传')
    await loadImages()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : String(err))
  } finally {
    uploading.value = false
  }
}

function readAsDataUrl(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result ?? ''))
    reader.onerror = () => reject(new Error('读取文件失败'))
    reader.readAsDataURL(file)
  })
}

/** 把图片插入签名正文（官方：`[img].u/<文件名>[/img]`） */
function insertImage(img: SignImage) {
  const tag = `[img]${img.short}[/img]`
  sign.value = sign.value.trimEnd() ? `${sign.value.trimEnd()}\n${tag}` : tag
}

async function removeImage(img: SignImage) {
  if (!imgCtx.value) return
  try {
    await deleteSignImage(imgCtx.value, props.uid, img.name)
    ElMessage.success('已删除')
    await loadImages()
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  }
}

async function load() {
  loading.value = true
  errorText.value = ''
  try {
    sign.value = await fetchSignature(props.uid)
    void loadImages()
  } catch (e) {
    errorText.value = e instanceof Error ? e.message : String(e)
  } finally {
    loading.value = false
  }
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      showPreview.value = false
      void load()
    }
  },
)

async function save() {
  saving.value = true
  try {
    const msg = await setSignature(props.uid, sign.value.trim())
    ElMessage.success(msg || '签名已保存')
    emit('saved', sign.value.trim())
    emit('update:modelValue', false)
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    saving.value = false
  }
}

function clearSign() {
  sign.value = ''
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    title="编辑签名"
    width="640px"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-alert v-if="errorText" type="warning" :title="errorText" show-icon :closable="false" />
    <div v-loading="loading">
      <el-input
        v-model="sign"
        type="textarea"
        :rows="6"
        maxlength="2000"
        show-word-limit
        placeholder="支持 BBCode，例如 [b]加粗[/b]、[img]图片地址[/img]；留空并保存即删除签名"
      />
      <div class="row">
        <el-checkbox v-model="showPreview">预览</el-checkbox>
        <span class="muted">签名会显示在你发布的每个楼层下方</span>
      </div>

      <!-- 签名图片（2.11）：上传 / 已有列表 / 插入 / 删除（官方 imgEdit.js saveFile，opt=1） -->
      <div class="img-sec" v-loading="imgLoading">
        <div class="img-head">
          <span class="img-title">签名图片</span>
          <el-button size="small" :loading="uploading" @click="pickFile">上传图片</el-button>
          <el-button size="small" text @click="loadImages">刷新列表</el-button>
          <span class="muted">单张不超过 15360K；插入后为 [img].u/文件名[/img]</span>
        </div>
        <input
          ref="fileInput"
          type="file"
          accept="image/*"
          class="img-file"
          @change="onFileChange"
        />
        <el-alert v-if="imgError" type="info" :title="imgError" show-icon :closable="false" />
        <div v-if="images.length" class="img-list">
          <div v-for="img in images" :key="img.name" class="img-item">
            <el-image
              :src="img.url"
              :preview-src-list="images.map((i) => i.url)"
              fit="contain"
              preview-teleported
              hide-on-click-modal
              class="img-thumb"
            />
            <div class="img-ops">
              <el-button size="small" text type="primary" @click="insertImage(img)">插入</el-button>
              <el-button size="small" text type="danger" @click="removeImage(img)">删除</el-button>
            </div>
          </div>
        </div>
        <div v-else-if="!imgError" class="muted">（还没有上传过签名图片）</div>
      </div>
      <div v-if="showPreview" class="preview">
        <BbsCodeRender v-if="sign.trim()" :bbcode="sign" />
        <span v-else class="muted">（空签名）</span>
      </div>
    </div>
    <template #footer>
      <el-button @click="clearSign">清空</el-button>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="saving" :disabled="loading" @click="save">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 10px;
}
.muted {
  font-size: 12px;
  color: var(--nga-txt2);
}
.preview {
  margin-top: 10px;
  padding: 10px;
  background: var(--nga-bg1);
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  max-height: 220px;
  overflow: auto;
}
/* 签名图片区（2.11） */
.img-sec {
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px dashed var(--nga-border1);
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.img-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.img-title {
  font-weight: 600;
  font-size: 13px;
}
.img-file {
  display: none;
}
.img-list {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}
.img-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  padding: 4px;
}
.img-thumb {
  width: 96px;
  height: 96px;
  cursor: zoom-in;
}
.img-ops {
  display: flex;
  gap: 2px;
}
</style>
