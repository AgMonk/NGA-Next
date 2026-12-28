<script setup lang="ts">
/**
 * 子版面管理弹窗
 *
 * - 列表来自 thread.php 响应 __F.sub_forums（含版面与合集条目）
 * - 可配置判据：bit & SELECTABLE(2)（版主未开放选择的子版面不可配置）
 * - 开关当前状态由 bit 推断（4=合并显示中，256=已屏蔽）：
 *   NGA 无已屏蔽列表的有效读取契约（Kotlin blockSubForumList 实测 500）
 * - 切换即调用 add/del（mirrorId 为目标；勾选=取消屏蔽 del，取消勾选=屏蔽 add），成功后刷新主题列表生效
 */
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  blockSubForumAdd,
  blockSubForumDel,
  type SubForumEntry,
} from '@/api/forum'

const props = defineProps<{
  fid: string
  subForums: SubForumEntry[]
  modelValue: boolean
}>()
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'changed'): void
  (e: 'open', entry: SubForumEntry): void
}>()

const switching = ref<number | null>(null)
const visible = ref(props.modelValue)
watch(
  () => props.modelValue,
  (v) => {
    visible.value = v
  },
)

async function onSwitch(entry: SubForumEntry, merged: boolean) {
  if (!entry.mirrorId) return
  switching.value = entry.mirrorId
  try {
    // 服务端语义是「屏蔽列表」：add = 屏蔽（不显示），del = 取消屏蔽（合并显示）。
    // 与官方勾选框一致（`common.js:5853`：checked → ignore=false → del）。
    const msg = merged
      ? await blockSubForumDel(props.fid, entry.mirrorId)
      : await blockSubForumAdd(props.fid, entry.mirrorId)
    entry.merged = merged
    // 服务端返回提示（如"操作成功 请刷新页面"）
    ElMessage.success(msg)
    emit('changed')
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
    entry.merged = !merged
  } finally {
    switching.value = null
  }
}
</script>

<template>
  <el-dialog
    v-model="visible"
    title="子版面合并显示设置"
    width="560px"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <el-alert
      type="info"
      :closable="false"
      show-icon
      title="开关控制子版面主题是否合并显示在当前版面列表中；灰色的子版面未开放合并配置"
      style="margin-bottom: 12px"
    />
    <div v-for="s in subForums" :key="`${s.isSet ? 't' : 'f'}${s.id}`" class="sub-row">
      <span class="sub-tag" :class="{ set: s.isSet }">{{ s.isSet ? '合集' : '版面' }}</span>
      <!-- 名称可点击：跳转到该子版面/合集的主题列表 -->
      <span class="sub-name nga-link" @click="$emit('open', s)">{{ s.name }}</span>
      <el-switch
        v-if="s.selectable && s.mirrorId"
        :model-value="s.merged"
        :loading="switching === s.mirrorId"
        inline-prompt
        active-text="合并"
        inactive-text="屏蔽"
        @change="(v: unknown) => onSwitch(s, Boolean(v))"
      />
      <span v-else class="unavailable">不可配置</span>
    </div>
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.sub-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 4px;
  border-bottom: 1px solid var(--nga-border1);
}
.sub-row:last-of-type {
  border-bottom: none;
}
.sub-tag {
  font-size: 11px;
  border: 1px solid var(--nga-color-link);
  color: var(--nga-color-link);
  border-radius: 3px;
  padding: 0 4px;
  flex-shrink: 0;
}
.sub-tag.set {
  border-color: var(--nga-color-highlight);
  color: var(--nga-color-highlight);
}
.sub-name {
  flex: 1;
  min-width: 0;
  color: var(--nga-txt0);
  font-size: 14px;
}
.unavailable {
  font-size: 12px;
  color: var(--nga-txt2);
}
</style>
