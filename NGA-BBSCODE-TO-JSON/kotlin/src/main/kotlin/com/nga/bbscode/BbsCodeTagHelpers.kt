/*
 * 标签取值的小工具（两个渲染引擎共用的取值口径）。
 *
 * 解析层把参数放在两个地方的组合里：`params["value"]`（`[at=名字]` / `[uid=123]`）
 * 和 `rawParams`（形如 `=123`，`[uid123]` 这类省略等号的写法只留在这里）。
 * 取值顺序必须是「先 params，再 rawParams 去 =，最后再退到子节点文本」——三个引擎
 * 各自实现过一遍后口径已经跑偏过一次（`[at=用户名]` 的内容在参数里，按子节点取会拿到空串）。
 */

package com.nga.bbscode

/** 标签参数里的值（`params["value"]` → `rawParams` 去 `=`），没有则 null。 */
fun tagValue(tag: TagNode): String? {
    tag.params["value"]?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    val raw = tag.rawParams?.trim()?.removePrefix("=")?.trim()
    return raw?.takeIf { it.isNotEmpty() }
}

/** 标签内部的纯文本（不含嵌套标签语义，`[uid=1]名字[/uid]` → `名字`）。 */
fun tagInnerText(tag: TagNode): String =
    tag.children.filterIsInstance<TextNode>().joinToString("") { it.content }.trim()

/**
 * `[@用户名]` / `[at=用户名]` 的用户名。
 *
 * 官方两种写法都有人用：内容形态与参数形态，取值时还要去掉可能带上的 `@`。
 */
fun atUserName(tag: TagNode): String {
    val raw = tagInnerText(tag).ifEmpty { tagValue(tag) ?: "" }
    return raw.trim().removePrefix("@").trim()
}
