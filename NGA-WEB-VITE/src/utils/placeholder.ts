/**
 * 写操作占位提示（2026-12-09 主题详情页批准范围）
 *
 * 详情页上的写操作入口（回复/赞踩/收藏/举报/投票/道具）按计划**只占位不实现**：
 * 统一弹出提示，不发起任何 post.php / nuke.php 写请求。
 * 后续实现真实功能时，替换各调用点为本功能入口即可。
 */
import { ElMessage } from 'element-plus'

export function notImplemented(action: string): void {
  ElMessage.info(`「${action}」功能暂未开放`)
}
