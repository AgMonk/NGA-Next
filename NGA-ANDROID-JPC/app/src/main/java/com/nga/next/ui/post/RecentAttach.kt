package com.nga.next.ui.post

import com.nga.webapi.model.AttachItem

/**
 * 最近附件（12.6）列表归约后的 UI 行模型。
 *
 * 本文件只放纯函数 / 数据模型，不碰 Android、Compose 组件 API，方便在 JVM 单测里直接钉住
 * 展示名回退、副行归约与 BBCode 形态。
 *
 * @param item 接口层原始附件；BBCode 由 [com.nga.webapi.model.AttachSnippet.bbCode] 生成。
 * @param title 展示名（原始文件名 → 落盘名 → 路径末段）。
 * @param subtitle 副行：`ext · size B`。
 */
data class RecentAttachRow(
    val item: AttachItem,
    val title: String,
    val subtitle: String,
)

/**
 * 把服务端最近附件列表归约成 UI 行（12.6）：展示名复用 [AttachItem.displayName]，副行写扩展名与大小。
 * 接口层返回空列表即「无附件」；失败与空在 UI 上提示一致，都不阻塞发帖表单。
 */
fun recentAttachRows(items: List<AttachItem>): List<RecentAttachRow> =
    items.map { item ->
        val ext = item.ext.ifBlank { item.source.substringAfterLast('.', "") }
        RecentAttachRow(
            item = item,
            title = item.displayName,
            subtitle = "$ext · ${item.size} B",
        )
    }

/**
 * 生成最近附件插入正文的 BBCode（12.6）。
 *
 * 走接口层 [com.nga.webapi.model.AttachSnippet.bbCode]，不自己拼字符串：图片按所选尺寸档拼后缀，
 * 非图片忽略 [size]（附件不按尺寸分档）。落点仍由宿主（PostEditor 内部光标处）承接，与 12.13 同一通道。
 */
fun recentAttachBbCode(item: AttachItem, size: AttachSize): String =
    com.nga.webapi.model.AttachSnippet.bbCode(item, size.suffix)
