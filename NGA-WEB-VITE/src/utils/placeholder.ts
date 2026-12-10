/**
 * 「未处理的命令」兜底提示
 *
 * 历史：2026-12-09 详情页写操作只做占位时，所有入口都调这里弹「功能暂未开放」。
 * 现在写操作（回复/引用/评论/赞踩/收藏/举报/投票/道具/编辑/编辑历史/附件）都已接，
 * 故它只剩一个用途：**下拉菜单出现了处理函数没覆盖的 command**（改菜单忘改
 * dispatch 的兜底），属于开发者失误，不是用户可见的功能缺失。
 *
 * ⚠️ 真实错误（请求失败、数据缺字段）不要走这里——那会把用户引向「功能没做」的
 * 错误结论，应直接用 `ElMessage.warning/error` 报具体原因。
 */
import { ElMessage } from 'element-plus'

export function notImplemented(action: string): void {
  ElMessage.warning(`未识别的操作：${action}`)
}
