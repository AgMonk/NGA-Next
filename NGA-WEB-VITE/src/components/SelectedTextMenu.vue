<script setup lang="ts">
/**
 * 正文选区浮动菜单（复制 / 引用 / 条件「解码」）。
 *
 * 使用 `mousedown.prevent` 阻止点击菜单时浏览器清空选区，
 * 位置由父组件按选区包围盒换算成 fixed 坐标传入。
 */
defineProps<{
  x: number
  y: number
  canDecode: boolean
}>()

const emit = defineEmits<{
  copy: []
  quote: []
  decode: []
}>()
</script>

<template>
  <Teleport to="body">
    <div
      class="selected-text-menu"
      :style="{ left: `${x}px`, top: `${y}px` }"
      role="menu"
      @mousedown.prevent
      @pointerdown.stop
    >
      <button type="button" class="selected-text-menu-item" role="menuitem" @click="emit('copy')">
        复制
      </button>
      <button type="button" class="selected-text-menu-item" role="menuitem" @click="emit('quote')">
        引用
      </button>
      <button
        v-if="canDecode"
        type="button"
        class="selected-text-menu-item"
        role="menuitem"
        @click="emit('decode')"
      >
        解码
      </button>
    </div>
  </Teleport>
</template>

<style scoped>
.selected-text-menu {
  position: fixed;
  z-index: 4000;
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 4px;
  transform: translateX(-50%);
  background: var(--el-bg-color-overlay, #fff);
  border: 1px solid var(--el-border-color-light, #e4e7ed);
  border-radius: 6px;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.16);
  user-select: none;
  -webkit-user-select: none;
}
.selected-text-menu-item {
  padding: 4px 10px;
  border: none;
  border-radius: 4px;
  background: transparent;
  color: var(--el-text-color-primary, #303133);
  font-size: 13px;
  line-height: 1.4;
  cursor: pointer;
  white-space: nowrap;
}
.selected-text-menu-item:hover {
  color: var(--nga-color-primary, #409eff);
  background: var(--el-fill-color-light, #f5f7fa);
}
</style>