<script setup lang="ts">
/**
 * 版面分布卡片：条形图 + 明细表
 *
 * - 图：按数量倒序，取前 `chartTop` 项，其余合并为「其他」（长尾不把条形压扁）；
 * - 表：完整分布（数量 + 占比）；「主题 + 回复」维度额外分列主题/回复数。
 *
 * 数据来自 `utils/profileStats.ts` 的 `distributionOf`，版面名由父视图用 forumNames 解析。
 */
import { computed } from 'vue'
import { topWithOther, type DistributionRow } from '@/utils/profileStats'

const props = withDefaults(
  defineProps<{
    title: string
    rows: DistributionRow[]
    /** 数值列表头文案（主题数 / 回复数 / 合计） */
    valueLabel?: string
    /** 图表最多展示多少个版面 */
    chartTop?: number
    /** 表格是否分列展示主题/回复数（仅「主题 + 回复」合计维度需要） */
    split?: boolean
  }>(),
  { valueLabel: '数量', chartTop: 12, split: false },
)

const chartRows = computed(() => topWithOther(props.rows, props.chartTop))
const maxValue = computed(() => Math.max(...chartRows.value.map((r) => r.value), 1))
const total = computed(() => props.rows.reduce((s, r) => s + r.value, 0))
/** 「主题 + 回复」维度：表格分列展示主题/回复（其余维度不重复展示同一数字） */
const hasSplit = computed(() => props.split)

function pct(ratio: number): string {
  return `${(ratio * 100).toFixed(1)}%`
}
</script>

<template>
  <section class="pd-card">
    <header class="pd-head">
      <h3>{{ title }}</h3>
      <span class="pd-total">共 {{ total }} 条 · {{ rows.length }} 个版面</span>
    </header>

    <div v-if="!rows.length" class="pd-empty">（无记录）</div>
    <template v-else>
      <div class="pd-chart">
        <div v-for="r in chartRows" :key="`${r.fid}-${r.name}`" class="pd-bar-row">
          <span class="pd-bar-label" :title="r.name">{{ r.name }}</span>
          <span class="pd-bar-track">
            <span class="pd-bar-fill" :style="{ width: `${(r.value / maxValue) * 100}%` }" />
          </span>
          <span class="pd-bar-value">{{ r.value }}<em>{{ pct(r.ratio) }}</em></span>
        </div>
      </div>

      <div class="pd-table-wrap">
        <table class="pd-table">
          <thead>
            <tr>
              <th>版面</th>
              <th v-if="hasSplit" class="num">主题</th>
              <th v-if="hasSplit" class="num">回复</th>
              <th class="num">{{ valueLabel }}</th>
              <th class="num">占比</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="r in rows" :key="r.fid">
              <td class="pd-name" :title="r.name">{{ r.name }}</td>
              <td v-if="hasSplit" class="num">{{ r.topics || '—' }}</td>
              <td v-if="hasSplit" class="num">{{ r.replies || '—' }}</td>
              <td class="num strong">{{ r.value }}</td>
              <td class="num muted">{{ pct(r.ratio) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </template>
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
.pd-table-wrap {
  margin-top: 10px;
  max-height: 360px;
  overflow: auto;
  border-top: 1px solid var(--nga-border, #eef1f5);
}
.pd-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}
.pd-table th,
.pd-table td {
  padding: 5px 8px;
  border-bottom: 1px solid var(--nga-border, #f1f3f6);
  text-align: left;
}
.pd-table th {
  position: sticky;
  top: 0;
  z-index: 1;
  background: var(--nga-bg2, #fafbfc);
  color: var(--nga-txt2, #6b7280);
  font-weight: 600;
}
.pd-table .num {
  text-align: right;
  font-variant-numeric: tabular-nums;
}
.pd-table .strong {
  font-weight: 600;
}
.pd-table .muted {
  color: var(--nga-txt2, #8a94a6);
}
.pd-name {
  max-width: 320px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>