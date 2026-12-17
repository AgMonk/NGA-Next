package com.nga.next.ui.floor

import com.nga.webapi.model.AttachItem

/**
 * 7.17 楼层「更多」菜单新增两项（「本版回复」「附件」）的纯判定 / 文案逻辑。
 *
 * 界面接线（菜单项插入、弹窗状态）在 `routes/TopicReadScreen.kt` 由宿主串行挂载；
 * 这里只放不依赖 Compose 状态机、可在 JVM 单测里钉死的口径：
 *
 * - 「本版回复」：查该作者在**当前版面**内的回复；作者匿名 / 无效或版面号缺失时不可用。
 * - 「附件」：列出本楼附件；楼内没有带真实地址的附件时不出现（对齐既有「编辑」「匿名楼层」
 *   的条件隐藏口径，而不是摆一个置灰死项）。
 */

/**
 * 「本版回复」是否可用：作者 uid 有效（`>0`）且当前版面号有效（`!= 0`）。
 *
 * 匿名楼 `authorid` 为负数（见 `TopicReadScreen` 匿名判定），负 uid 查不到版面发言；
 * NGA 正式版面大量是负 `fid`（如大漩涡 `-7`、原神 `-344175`），只有 `fid == 0` 才代表缺失。
 */
fun forumReplyEnabled(authorid: Long, fid: Long): Boolean = authorid > 0 && fid != 0L

/** 「附件」是否可用：存在带真实地址的附件条目（空串 / 空白源地址不算有效附件）。 */
fun attachmentsAvailable(attachs: List<AttachItem>): Boolean =
    attachs.any { it.source.isNotBlank() }

/**
 * 附件条目展示文案：图片只给文件名（缩略图在弹窗里另走图片预览）；
 * 非图片附「（N KB）」大小，缺大小（`size <= 0`）时不拼后缀。
 */
fun attachmentRowLabel(item: AttachItem): String {
    val name = item.displayName
    if (item.isImage) return name
    return if (item.size > 0) "$name（${item.size} KB）" else name
}

/** 附件弹窗标题：带条目数；[count] 为负时按 0 兜底。 */
fun attachmentDialogTitle(count: Int): String = "附件（${count.coerceAtLeast(0)}）"
