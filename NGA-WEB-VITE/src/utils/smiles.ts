/**
 * NGA 官方表情映射（bbscode-smiles）
 *
 * 数据来源：`NGA-BBSCODE-SMILES/data/groups.json`（从官方 `bbscode.js` 提取，
 * GitHub Actions 随上游同步）。code 形态：默认分组 `[s::1]`、命名分组 `[s:a2:干杯]`。
 * url 基址 `https://img4.nga.cn/ngabbs/...`。
 *
 * 这里只保存**原始 URL**：直连还是走 `/static/res/` 由渲染层按「图片加载」设置决定
 * （`utils/imageSource.ts: displaySrc`），这样切换设置后无需重建映射表。
 */
import { SMILE_GROUPS } from './smiles-data'

const SMILE_MAP = new Map<string, string>()
for (const group of Object.values(SMILE_GROUPS)) {
  for (const s of group.smiles) {
    if (s.code && s.url && !SMILE_MAP.has(s.code)) {
      SMILE_MAP.set(s.code, s.url)
    }
  }
}

/**
 * 解析器给出的 rawParams → 映射表 code 里的参数段。
 *
 * 三种正文形态解析出来的 rawParams 各不相同（实测 2026-12-14，见
 * `00-conventions.md` §9.55 第 3 条），不归一就整页表情都查不到：
 * - `[s:a2:干杯]` → `=a2:干杯`（预处理补了 `=`）→ 去掉 `=` 即 `a2:干杯`；
 * - `[s::1]`（默认分组）→ `::1`（**两个**冒号、没有 `=`）→ 归一成 `:1`；
 * - `[s:1]`（老数字形态）→ `=1` → 归一成 `:1`。
 */
function normalizeSmileParam(rawParam: string): string {
  const p = rawParam.replace(/^=/, '')
  if (/^\d+$/.test(p)) return `:${p}`
  if (p.startsWith('::')) return p.slice(1)
  return p
}

/**
 * `[s:<raw>]` 的 rawParams（如 `=a2:干杯` / `::1` / `=1`）→ 表情图片原始地址。
 * 未命中（新表情/未收录分组）返回 undefined，由调用方降级。
 */
export function smileUrlOf(rawParam: string | undefined): string | undefined {
  if (!rawParam) return undefined
  return SMILE_MAP.get(`[s:${normalizeSmileParam(rawParam)}]`)
}

/** `[s:<raw>]` / smile 标签的 rawParam → 规范 BBCode（如 `[s:a2:干杯]`）。 */
export function smileBbcodeOf(rawParam: string | undefined): string | undefined {
  if (!rawParam) return undefined
  return `[s:${normalizeSmileParam(rawParam)}]`
}
