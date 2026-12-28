/**
 * 主题标题里的 `[***]` 话题标签统一剥离（画像分析导出与所有链接型 BBCode 输出 / 复制共用）。
 *
 * 官方话题标签（`[有剧透]` / `[攻略]` 这类中括号段）可能出现在标题任意位置；这类 `[***]`
 * 若原样放进会渲染成链接的 BBCode 标签内部（`[tid=…]` / `[pid=…]` / `[url=…]` / `[uid=…]`），
 * 会被 BBCode 解析器当成标签，导致链接文案渲染异常。
 *
 * 不限制位置：标题中所有 1~24 字的 `[...]` 段一律剔除，残留的连续空白合并为一个空格。
 * 剥完为空时返回空串，由调用方退化兜底（主题标题退化为「主题」）；口径与安卓 `SubjectTags.strip` 一致。
 */
const SUBJECT_TAG_ANYWHERE = /\[[^[\]]{1,24}\]/g
const MULTI_SPACE = /[ \t\u3000]{2,}/g

export function stripSubjectTags(subject: string): string {
  const raw = (subject || '').trim()
  if (!raw) return ''
  return raw.replace(SUBJECT_TAG_ANYWHERE, '').replace(MULTI_SPACE, ' ').trim()
}