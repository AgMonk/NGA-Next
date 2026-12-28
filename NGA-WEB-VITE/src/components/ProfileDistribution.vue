<script setup lang="ts">
/**
 * 版面分布卡片：条形图
 *
 * - 图：按数量倒序，取前 `chartTop` 项，其余合并为「其他」（长尾不把条形压扁）；
 * - 条形图本身已给出「版面名 + 数量 + 占比」，故不再在下方重复一张同样口径的表格
 *   （结果弹窗里图、表内容重复，用户要求移除表格）；
 * - 版面名可点击跳转：由父视图通过 `toOf` 传入路由目标（合集 `/set/<stid>`、版面 `/forum/<fid>`），
 *   返回 undefined 的「其他」汇总行保持纯文本。
 *
 * 数据来自 `utils/profileStats.ts` 的 `distributionOf`，版面名由父视图用 forumNames 解析。
 */
import { computed } from 'vue'
import type { RouteLocationRaw } from 'vue-router'
import { topWithOther, type DistributionRow } from '@/utils/profileStats'

const props = withDefaults(
  defineProps<{
    title: string
    rows: DistributionRow[]
    /** 数值列表头文案（主题数 / 回复数 / 合计） */
    valueLabel?: string
    /** 图表最多展示多少个版面 */
    chartTop?: number
    /** 版面行 → 跳转目标；undefined 表示不可跳转（汇总行） */
    toOf?: (row: DistributionRow) => RouteLocationRaw | undefined
  }>(),
  { valueLabel: '数量', chartTop: 12, toOf: undefined },
)

const chartRows = computed(() => topWithOther(props.rows, props.chartTop))
const maxValue = computed(() => Math.max(...chartRows.value.map((r) => r.value), 1))
const total = computed(() => props.rows.reduce((s, r) => s + r.value, 0))

function pct(ratio: number): string {
  return `${(ratio * 100).toFixed(1)}%`
}

function toOf(row: DistributionRow): RouteLocationRaw | undefined {
  return props.toOf?.(row)
}
</script>

<template>
  <section class="pd-card">
    <header class="pd-head">
      <h3>{{ title }}</h3>
      <span class="pd-total">共 {{ total }} 条 · {{ rows.length }} 个版面</span>
    </header>

    <div v-if="!rows.length" class="pd-empty">（无记录）</div>
    <div v-else class="pd-chart">
      <div
        v-for="r in chartRows"
        :key="`${r.fid}-${r.name}`"
        class="pd-bar-row"
        :title="`${r.name}：${r.value} 条（${pct(r.ratio)}）`"
      >
        <span class="pd-bar-label">
          <router-link v-if="toOf(r)" class="pd-bar-link" :to="toOf(r)!" :title="r.name">{{ r.name }}</router-link>
          <template v-else>{{ r.name }}</template>
        </span>
        <span class="pd-bar-track">
          <span class="pd-bar-fill" :style="{ width: `${(r.value / maxValue) * 100}%` }" />
        </span>
        <span class="pd-bar-value">{{ r.value }}<em>{{ pct(r.ratio) }}</em></span>
      </div>
    </div>
  </section>
</template>

<style scoped>
.pd-card {
  border: 1px solid var(--nga-border, #e5e7eb);
  border-radius: 8px;
  padding: 12px 14px;
  background: var(--nga-bg1, #fff);
}
.pd-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;
}
.pd-head h3 {
  margin: 0;
  font-size: 15px;
  font-weight: 700;
}
.pd-total {
  color: var(--nga-txt2, #8a94a6);
  font-size: 12px;
}
.pd-empty {
  color: var(--nga-txt2, #9aa4b2);
  font-size: 13px;
  padding: 8px 0;
}
.pd-chart {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.pd-bar-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.pd-bar-label {
  flex: 0 0 180px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 13px;
}
.pd-bar-link {
  color: inherit;
  text-decoration: none;
}
.pd-bar-link:hover {
  color: var(--el-color-primary, #4080ff);
  text-decoration: underline;
}
.pd-bar-track {
  flex: 1 1 auto;
  height: 14px;
  border-radius: 7px;
  background: var(--nga-bg2, #eef1f5);
  overflow: hidden;
}
.pd-bar-fill {
  display: block;
  height: 100%;
  border-radius: 7px;
  background: linear-gradient(90deg, #6aa8ff, #4080ff);
}
.pd-bar-value {
  flex: 0 0 92px;
  text-align: right;
  font-variant-numeric: tabular-nums;
  font-size: 13px;
}
.pd-bar-value em {
  font-style: normal;
  margin-left: 6px;
  font-size: 12px;
  color: var(--nga-txt2, #8a94a6);
}
</style>
