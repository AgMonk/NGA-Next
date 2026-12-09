<script setup lang="ts">
/**
 * 设置页
 *
 * 按**标签（分区）**组织设置项，当前只有第一个标签「行为」。
 * 「行为」分区的第一个设置项：**清空提醒消息的方式**
 * - 只清本地（默认）：记录当前已有消息的最大时间戳，之后拉取到的消息按该
 *   时间戳过滤（`<= 水位` 视为已清空）；服务端数据保留不动。
 * - 清空远程：在「清本地」基础上，额外请求服务端清空提醒（`noti del`，
 *   不可逆）。
 *
 * 设置项本身存于 `src/stores/settings.ts`（localStorage 持久化，跨标签页同步）。
 */
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { useSettingsStore, type NoticeClearMode } from '@/stores/settings'

const settings = useSettingsStore()

/** 当前标签 */
const activeTab = ref('behavior')

/**
 * 清空提醒消息方式（与 store 双向绑定）。
 *
 * 写成 computed 而非 `v-model` 直连 store：单选组回传的是宽类型
 * （`string | number | boolean | undefined`），在此收窄为受控取值。
 */
const clearMode = computed<NoticeClearMode>({
  get: () => settings.settings.noticeClearMode,
  set: (v) => {
    const mode: NoticeClearMode = v === 'remote' ? 'remote' : 'local'
    settings.set('noticeClearMode', mode)
    ElMessage.success(mode === 'remote' ? '清空提醒消息时将同时清空服务器上的提醒' : '清空提醒消息时只清本地')
  },
})
</script>

<template>
  <div class="settings-view">
    <el-tabs v-model="activeTab" class="settings-tabs">
      <!-- 第一个标签：行为 -->
      <el-tab-pane label="行为" name="behavior">
        <div class="setting-item">
          <div class="setting-head">
            <span class="setting-label">清空提醒消息</span>
            <el-radio-group v-model="clearMode" size="small">
              <el-radio-button value="local">只清本地</el-radio-button>
              <el-radio-button value="remote">清空远程</el-radio-button>
            </el-radio-group>
          </div>
          <p class="setting-desc">
            <b>只清本地</b>：记录此时已有消息的最大时间戳，后续请求获得的消息按该时间戳过滤，
            服务端上的提醒保留不动（下次拉取仍会返回，但不再展示）。
          </p>
          <p class="setting-desc">
            <b>清空远程</b>：在「只清本地」的基础上，额外请求服务端清空提醒消息——该操作
            <b>不可撤销</b>，其他端（官方客户端等）的提醒也会一并消失。
          </p>
        </div>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<style scoped>
.settings-view {
  min-height: 200px;
}
.settings-tabs {
  max-width: 760px;
}
.setting-item {
  padding: 16px 4px 8px;
  border-bottom: 1px solid var(--nga-border2);
}
.setting-head {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}
.setting-label {
  font-size: 14px;
  color: var(--nga-txt0);
  font-weight: 600;
}
.setting-desc {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.8;
  color: var(--nga-txt2);
}
.setting-desc b {
  color: var(--nga-txt1);
}
</style>
