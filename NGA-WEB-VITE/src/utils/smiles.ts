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
 * `[s:<raw>]` 的 rawParams（如 `a2:干杯` / `:1`）→ 表情图片原始地址。
 * 未命中（新表情/旧数字形态）返回 undefined，由调用方降级。
 */
export function smileUrlOf(rawParam: string | undefined): string | undefined {
  if (!rawParam) return undefined
  const code = `[s:${rawParam.replace(/^=/, '')}]`
  return SMILE_MAP.get(code)
}
