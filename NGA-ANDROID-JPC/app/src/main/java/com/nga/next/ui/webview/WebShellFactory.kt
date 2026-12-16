package com.nga.next.ui.webview

/**
 * WebView 壳页装配（纯函数，JVM 可单测）。
 *
 * 壳模板 `shell.html` 里原本用相对路径引用 `bbscode.css` / `bbscode.js`；
 * `loadDataWithBaseURL` 的 base 是 `https://bbs.nga.cn`，相对子资源会解析到站外地址、
 * 拿不到内置样式 / 桥脚本。这里把内置 css/js **内联**进壳页，保证内置兜底一定渲染：
 *  - `<link href="bbscode.css">` → `<style>…</style>`；
 *  - `<script src="bbscode.js">` → `<script>…</script>`。
 *
 * 远端壳资源 URL 尚未核实（见 `RemoteAssetsContract.md`），本轮不接远端；
 * 匹配不到标签时原样返回壳模板，不做额外改写。
 */
object WebShellFactory {

    private val cssLinkRegex = Regex(
        """<link\b[^>]*href=["']bbscode\.css["'][^>]*>""",
        RegexOption.IGNORE_CASE,
    )

    private val jsScriptRegex = Regex(
        """<script\b[^>]*src=["']bbscode\.js["'][^>]*>\s*</script>""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * 把内置 css/js 内联进壳模板。
     *
     * @param shell 壳模板原文（含 `%THEME%` / `%CONTENT%` 占位符，占位符替换仍在 `BbsCodeWebView.load`）
     * @param css 内置样式表；空串时退化成空 `<style>`，不报错
     * @param js 内置桥脚本；空串时退化成空 `<script>`，不报错
     */
    fun inline(shell: String, css: String, js: String): String {
        val withCss = cssLinkRegex.replace(shell) {
            "<style>\n$css\n</style>"
        }
        return jsScriptRegex.replace(withCss) {
            "<script>\n$js\n</script>"
        }
    }
}
