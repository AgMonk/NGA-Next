package com.nga.next.routes

import com.nga.next.ui.floor.attachmentsAvailable
import com.nga.webapi.model.AttachItem

/**
 * 需求 1：楼层操作行「附件（x）」按钮的纯文案 / 可见性判定（不碰 Compose，可直接 JVM 单测）。
 *
 * - [floorAttachButtonLabel]：按钮文案，全角括号包裹附件数量；
 * - [floorAttachButtonVisible]：是否出现按钮，沿用 [attachmentsAvailable] 的口径——
 *   存在带真实地址的可展示附件才出现，空楼 / 全是空白源地址时不摆置灰死项。
 *
 * 界面接线（`FloorActionLabel`、附件弹窗状态）在 `TopicReadScreen.kt` 挂载。
 */

/** 附件按钮文案：`附件（<count>）`，全角括号；count 为负时按 0 兜底。 */
internal fun floorAttachButtonLabel(attachCount: Int): String =
    "附件（${attachCount.coerceAtLeast(0)}）"

/** 是否展示附件按钮：本楼存在带真实地址的附件条目（空串 / 空白源地址不算）。 */
internal fun floorAttachButtonVisible(attachs: List<AttachItem>): Boolean =
    attachmentsAvailable(attachs)
