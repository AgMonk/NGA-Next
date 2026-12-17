/*
 * BBCode 解析统一入口（6.14 Markdown 兼容解析，服务端 `opt & 65536` / 官方 `bbscodeMd.js`）。
 *
 * 库侧 `com.nga.bbscode.parse` 已支持 `ParseOptions.markdownCompat`；这里在 app 层收口：
 * - 显式传参版是纯函数，供单测 / 调用点持有开关值时使用；
 * - 运行时版直接读 `SettingsStore.markdownCompat`。Compose 调用点建议先
 *   [markdownCompatEnabled] 取出开关值，再放进 `remember(content, md)` key，
 *   这样开关切换后重组即生效（不要在 `remember` 体内直接读设置）。
 *
 * 解析顺序不变：调用点先 [ReplyTemplate.normalize]，再进本函数解析。
 */

package com.nga.next.ui.bbcode

import com.nga.bbscode.NL_PLACEHOLDER
import com.nga.bbscode.ParseOptions
import com.nga.bbscode.ParseResult
import com.nga.next.mmkv.SettingsStore

/** 当前设置里是否开启 Markdown 兼容解析（供 Compose 调用点读取并纳入 remember key）。 */
fun markdownCompatEnabled(): Boolean = SettingsStore.markdownCompat

/**
 * 显式开关版纯函数：把 [source] 按 [ParseOptions.markdownCompat] 解析为 AST。
 *
 * 这里用全限定名调库侧 `parse`，避免与本文件同名入口互相递归/遮蔽。
 */
fun parseBbCode(source: String, markdownCompat: Boolean): ParseResult {
    // 与 web-vite `preparedBbcode` 对齐：裸 \n 先转成解析器识别的 NL 占位符，
    // 否则 HTML 兜底回填的正文（`<br>` 转成 `\n`）会把换行留在 TextNode 里，
    // 模板尾部空行不会被清理，表现为大段空白。
    val normalized = source
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .replace("\n", NL_PLACEHOLDER.toString())
    return com.nga.bbscode.parse(normalized, ParseOptions(markdownCompat = markdownCompat))
}

/** 运行时入口：读取 `SettingsStore.markdownCompat` 后解析。 */
fun parseBbCode(source: String): ParseResult =
    parseBbCode(source, SettingsStore.markdownCompat)
