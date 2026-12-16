package com.nga.next.viewmodel

import com.nga.webapi.api.InvisibleReason
import com.nga.webapi.model.NgaUser
import com.nga.webapi.model.TopicPost

/**
 * `[pid]` 「+」速览弹窗里的一块回复（对齐 web-vite `PidPeekDialog` 的多块链式速览）。
 *
 * 每块用单调递增的 [key] 标识（同一个 pid 只保留一块，避免重复插入）；[pid] 用于跳转目标
 * 与去重，[loading]/[post]/[error]/[reason] 描述这一块的加载状态。
 */
data class ReplyPeekBlock(
    val key: Long,
    val pid: Long,
    val loading: Boolean = false,
    val post: TopicPost? = null,
    val user: NgaUser? = null,
    /** 用户所属用户组（`TopicPage.groupNameOf(user)`）。 */
    val groupName: String? = null,
    /** 附件/正文相对图片路径的基址（`__GLOBAL._ATTACH_BASE_VIEW`）。 */
    val attachBase: String? = null,
    val error: String? = null,
    /** 5.21 反查「这楼为什么不可见」的结论（只读 prepare 失败文案）。 */
    val reason: InvisibleReason? = null,
)

/**
 * 速览弹窗状态：按显示顺序排列的块列表 + 最近插入/定位的块 key（用于滚动定位与高亮）。
 */
data class ReplyPeekState(
    val blocks: List<ReplyPeekBlock> = emptyList(),
    val lastInsertedKey: Long? = null,
)

/** 插入结果：`targetKey` 是新建块或已存在同 pid 块的 key；`inserted=false` 表示命中去重。 */
data class PidPeekInsert(
    val blocks: List<ReplyPeekBlock>,
    val targetKey: Long,
    val inserted: Boolean,
)

/**
 * 把 pid 块插到 `aboveKey` 块的上方（对齐 web-vite `expandAbove(currentKey, pid)`）；
 * `aboveKey` 为 null 或找不到时插到顶部。同 pid 已存在时去重，返回原块 key 且不改列表；
 * `pid <= 0` 或 `newKey <= 0` 视为无效插入。
 */
fun insertPidPeekBlock(
    blocks: List<ReplyPeekBlock>,
    aboveKey: Long?,
    pid: Long,
    newKey: Long,
): PidPeekInsert {
    if (pid <= 0L || newKey <= 0L) {
        return PidPeekInsert(blocks = blocks, targetKey = blocks.firstOrNull { it.pid == pid }?.key ?: 0L, inserted = false)
    }
    blocks.firstOrNull { it.pid == pid }?.let { existing ->
        return PidPeekInsert(blocks = blocks, targetKey = existing.key, inserted = false)
    }
    val index = aboveKey?.let { key ->
        blocks.indexOfFirst { it.key == key }.let { if (it < 0) 0 else it }
    } ?: 0
    val block = ReplyPeekBlock(key = newKey, pid = pid, loading = true)
    val updated = blocks.toMutableList().apply { add(index, block) }
    return PidPeekInsert(blocks = updated, targetKey = newKey, inserted = true)
}

/** 只更新指定 key 的块，其它块保持不动。 */
fun updatePidPeekBlock(
    blocks: List<ReplyPeekBlock>,
    key: Long,
    transform: (ReplyPeekBlock) -> ReplyPeekBlock,
): List<ReplyPeekBlock> = blocks.map { if (it.key == key) transform(it) else it }