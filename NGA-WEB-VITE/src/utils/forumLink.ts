/**
 * 版面/合集跳转工具
 *
 * **为什么必须区分 fid 与 stid**（实测 2026-12-09）：
 * `thread.php` 只接受独立的 `stid=` 参数来定位合集：
 * - `thread.php?fid=<fid>` → 普通版面 ✓
 * - `thread.php?stid=<stid>` → 合集 ✓
 * - `thread.php?fid=t<stid>` → ❌「2048:参数错误 (fid)」
 * - `thread.php?fid=<stid>` → ❌「56:版面ID<stid>不存在」
 *
 * 官方 JS 同款约定（`common.js:5835`）：
 * `f.herf = (f[4]&16) ? "/thread.php?stid="+f[0] : ...+"/thread.php?fid="+f[0]`
 *
 * 数据来源的字段形态差异：
 * - 全部版面（`get_all_forums`）：合集条目 `fid`=**父版面 id**、`stid`=合集 id
 * - 收藏版面（`forum_favor`）：合集条目 **`fid` 缺失**、`stid`/`id`=合集 id
 * - 版面搜索（`forum.php`）：**每个条目都带 `stid` 字段**（实测 2026-12-10），
 *   普通版面的 `stid` 为 **0** —— 故判据必须是「stid 为正数」，
 *   只判「存在」会把普通版面跳成 `/set/0`（bug 实测：搜「菠菜」点普通版面进 /set/0）
 *
 * 故判断合集一律以 **`stid` 为正数**为准，不看 fid。
 */

/** 可跳转的版面/合集条目（字段形态兼容三个数据源） */
export interface ForumLinkTarget {
  fid?: number | string | null
  stid?: number | string | null
}

/**
 * 判断条目是否为合集（`stid` 为正数）。
 *
 * ⚠️ 不可用 `fid` 是否存在来判断：收藏接口的合集条目 `fid` 缺失，
 * 而全部版面接口的合集条目 `fid` 却是父版面 id。
 * ⚠️ 也不可只判 `stid` 存在：版面搜索的普通版面条目 `stid=0`。
 */
export function isForumSet(t: ForumLinkTarget): boolean {
  return Number(t.stid) > 0
}

/**
 * 生成主题列表页的路由目标。
 *
 * - 合集 → `{ name: 'topic-list-set', params: { stid } }`（`/set/<stid>`）
 * - 普通版面 → `{ name: 'topic-list', params: { fid } }`（`/forum/<fid>`）
 *
 * `fid` 可能是负数（个人版面 = -uid），路由参数接受负数字符串。
 */
export function forumRouteOf(t: ForumLinkTarget): {
  name: 'topic-list-set' | 'topic-list'
  params: { stid?: string; fid?: string }
} {
  if (isForumSet(t)) {
    return { name: 'topic-list-set', params: { stid: String(t.stid) } }
  }
  return { name: 'topic-list', params: { fid: String(t.fid ?? '') } }
}
