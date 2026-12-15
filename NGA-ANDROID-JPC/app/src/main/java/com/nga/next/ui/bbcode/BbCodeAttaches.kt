package com.nga.next.ui.bbcode

import com.nga.webapi.model.AttachItem

/**
 * `[attach]…[/attach]` 的还原（6.13 的附件部分）。
 *
 * 正文明细里附件的两种写法，实测都有人用：
 * - `[img]./mon_202301/27/xxx.jpg[/img]` —— 路径形态，主流；不需要附件表；
 * - `[attach]落盘名[/attach]` —— 附件形态，**只有查过 `__R[pid].attachs` 才知道它是什么**。
 *
 * 模型侧（`AttachItem`）由 7.14 那批一起落地：楼层附件列表与图片查看器已经用它，
 * 这里只补「标签 → 附件条目」的查表规则。纯 Kotlin，能被单测钉住。
 */
object BbCodeAttaches {

    /**
     * 按 `[attach]` 的内容在附件表里找条目。
     *
     * 顺序：落盘名全等 → 地址全等（忽略 `./` 前缀）→ 内容以落盘名结尾（正文里只写了文件名）。
     * 纯数字的旧 `aid` 目前映射不了：现代响应里 `attachs` 是按序号键的对象、**没有 aid 字段**
     * （见 `Attachment.kt` 文件头），所以宁可返回 null 给占位，也不猜地址。
     */
    fun resolve(raw: String, attachs: List<AttachItem>): AttachItem? {
        if (attachs.isEmpty()) return null
        val needle = raw.trim().removePrefix("./")
        if (needle.isEmpty()) return null

        attachs.firstOrNull { it.name.isNotEmpty() && it.name == needle }?.let { return it }
        attachs.firstOrNull {
            val source = it.source.removePrefix("./")
            source.isNotEmpty() && source == needle
        }?.let { return it }
        return attachs.firstOrNull { it.name.isNotEmpty() && needle.endsWith(it.name) }
    }

    /** 文件大小的可读文案（`AttachItem.size` 单位是 KB）；0 或负数返回空串，不显示括号。 */
    fun sizeText(kb: Int): String = when {
        kb <= 0 -> ""
        kb < 1024 -> "$kb KB"
        else -> {
            val mb = kb / 1024.0
            val rounded = Math.round(mb * 10) / 10.0
            if (rounded >= 10) "${Math.round(mb)} MB" else "$rounded MB"
        }
    }
}
