<script setup lang="ts">
/**
 * 收藏主题弹窗（选择收藏夹）
 *
 * 对齐官方 `commonui.favor`（`common.js:6048-6096`）：
 * 1. `topic_favor_v2&__act=list_folder` 拉取收藏夹（来自 `stores/favorFolders` 缓存）；
 * 2. 单选一个夹，末尾额外给「新建收藏夹」（radio 值 `-1`）；
 * 3. 确认 → `topic_favor_v2&__act=add`（`folder/tid/pid`）。
 *
 * `folder=-1` 的语义（FavorApi 9.9 节实测）：服务端**随这次收藏新建**一个夹，自动命名
 * 「未命名的收藏夹#NNN」（是否同时抢走默认标记不稳定，2026-12-10 两次实测结果不同：
 * 一次 `type=2` 抢默认、一次 `type=0` 不抢）。收藏夹没有独立的新建接口，故「新建」
 * 只能走这里，建好后可在收藏夹页改名。
 *
 * 楼层收藏（`[实测]` 2026-12-10，FavorApi #3）：传 `pid=<楼层 pid>` 即收藏该回复，官方
 * 标题也随之从「收藏主题到」变成「收藏回复到」。服务端**不按 tid 去重**：同一夹里可同时
 * 有主楼与某个楼层两条同 tid 记录，重复收藏同一 `(tid,pid)` 才提示「已经收藏了这个帖子」。
 */
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { addFavorTopic, type FavorFolder } from '@/api/favor'
import { useAccountsStore } from '@/stores/accounts'
import { useFavorFoldersStore } from '@/stores/favorFolders'

const props = defineProps<{
  modelValue: boolean
  /** 被收藏的主题 tid */
  tid: number | string
  /** 收藏某条回复时传该回复 pid；主楼收藏省略/0 */
  pid?: number | string
  /** 回复模式下的楼层标识（如「3 楼」），仅用于文案 */
  floorLabel?: string
}>()
const emit = defineEmits<{
  'update:modelValue': [boolean]
  /** 收藏成功（调用方可用于刷新收藏态） */
  done: []
}>()

const accounts = useAccountsStore()
const folders = useFavorFoldersStore()

const visible = computed({
  get: () => props.modelValue,
  set: (v: boolean) => emit('update:modelValue', v),
})

const list = computed<FavorFolder[]>(() => folders.cached(accounts.activeUid) ?? [])
/** 回复模式：收藏单条楼层而非整帖（官方文案「收藏回复到」） */
const isReply = computed(() => Number(props.pid ?? 0) > 0)
const title = computed(() => (isReply.value ? '收藏回复到' : '收藏主题到'))
/** 选中的夹 id；`-1` = 新建收藏夹 */
const choice = ref<number>(-1)
const submitting = ref(false)

watch(
  () => props.modelValue,
  (isOpen) => {
    if (isOpen) void initChoice()
  },
)

async function initChoice() {
  choice.value = -1
  if (!accounts.active) {
    ElMessage.warning('请先在右上角导入账号 Cookie')
    return
  }
  await folders.fetch()
  // 默认夹预选（服务端保证任一时刻只有一个 `type & 2`）；没有夹时只能新建
  choice.value = folders.defaultFolder(accounts.activeUid)?.id ?? -1
}

async function submit() {
  if (submitting.value) return
  const isNew = choice.value === -1
  if (isNew) {
    try {
      await ElMessageBox.confirm(
        '将新建一个收藏夹（系统自动命名「未命名的收藏夹#NNN」并设为默认收藏夹），可稍后在「收藏夹」页改名。确定新建并收藏？',
        '新建收藏夹',
        { type: 'info', confirmButtonText: '新建并收藏' },
      )
    } catch {
      return
    }
  }
  submitting.value = true
  try {
    const msg = await addFavorTopic(isNew ? -1 : choice.value, props.tid, props.pid ?? 0)
    ElMessage.success(msg)
    // 夹内条数/新夹都会变：缓存失效，下次进入收藏夹页重拉
    folders.invalidate(accounts.activeUid)
    emit('done')
    visible.value = false
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="title" width="380px" append-to-body>
    <div class="favor-subject" :title="isReply ? '收藏这条回复，而不是整帖' : '收藏整帖（主楼）'">
      <span class="kind" :class="{ reply: isReply }">{{ isReply ? '楼层' : '主题' }}</span>
      <span v-if="isReply" class="what">{{ floorLabel ? `${floorLabel}（pid ${pid}）` : `pid ${pid}` }}</span>
      <span v-else class="what">tid {{ tid }}</span>
    </div>
    <p v-if="isReply" class="favor-tip">
      楼层收藏与整帖收藏互不影响：同一收藏夹里可以同时有该主题的主楼和这条回复。
    </p>
    <div v-loading="folders.loading" class="favor-pick">
      <el-alert
        v-if="folders.error"
        type="warning"
        :title="folders.error"
        show-icon
        :closable="false"
      />
      <el-radio-group v-else v-model="choice" class="favor-options">
        <el-radio v-for="f in list" :key="f.id" :value="f.id" class="favor-option">
          {{ f.name }}
          <span v-if="(f.type & 2) === 2" class="tag default">默认</span>
          <span v-if="(f.type & 1) === 1" class="tag public">公开</span>
          <span class="count">{{ f.length }} 条</span>
        </el-radio>
        <el-radio :value="-1" class="favor-option">
          新建收藏夹
          <span class="count">（系统自动命名，可稍后改名）</span>
        </el-radio>
      </el-radio-group>
    </div>
    <template #footer>
      <el-button size="small" :disabled="submitting" @click="visible = false">取消</el-button>
      <el-button
        size="small"
        type="primary"
        :loading="submitting"
        :disabled="!accounts.active"
        @click="submit"
      >
        {{ isReply ? '收藏回复' : '收藏' }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.favor-subject {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 8px;
  font-size: 12px;
  color: var(--nga-txt2);
}
.favor-subject .kind {
  border: 1px solid currentColor;
  border-radius: 3px;
  padding: 0 3px;
  font-size: 11px;
  line-height: 1.4;
  color: var(--nga-color-link);
}
.favor-subject .kind.reply {
  color: var(--nga-color-highlight);
}
.favor-subject .what {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.favor-tip {
  margin: 0 0 10px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--nga-txt2);
}
.favor-pick {
  min-height: 80px;
}
.favor-options {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 10px;
}
.favor-option {
  margin-right: 0;
  height: auto;
}
.tag {
  margin-left: 4px;
  border: 1px solid currentColor;
  border-radius: 3px;
  padding: 0 3px;
  font-size: 11px;
  line-height: 1.4;
}
.tag.default {
  color: var(--nga-color-highlight);
}
.tag.public {
  color: var(--nga-color-link);
}
.count {
  margin-left: 4px;
  font-size: 12px;
  color: var(--nga-txt2);
}
</style>
