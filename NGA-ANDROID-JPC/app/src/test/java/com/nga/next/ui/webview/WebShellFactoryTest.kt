package com.nga.next.ui.webview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [WebShellFactory] 内置 css/js 内联口径。
 *
 * 纯字符串变换，不碰 WebView / Android 资源；占位符 `%THEME%` / `%CONTENT%` 必须原样保留。
 */
class WebShellFactoryTest {

    private val shell = """
        <!DOCTYPE html>
        <html>
        <head>
        <link rel="stylesheet" href="bbscode.css">
        </head>
        <body>
        <div id="content" class="bbs-render %THEME%">%CONTENT%</div>
        <script src="bbscode.js"></script>
        </body>
        </html>
    """.trimIndent()

    @Test
    fun `inline replaces css link with style block`() {
        val out = WebShellFactory.inline(shell, "css-body {}", "js-body")
        assertTrue(out.contains("<style>"))
        assertTrue(out.contains("css-body {}"))
        assertFalse(out.contains("href=\"bbscode.css\""))
    }

    @Test
    fun `inline replaces js script with inline script block`() {
        val out = WebShellFactory.inline(shell, "css-body {}", "js-body")
        assertTrue(out.contains("<script>"))
        assertTrue(out.contains("js-body"))
        assertFalse(out.contains("src=\"bbscode.js\""))
    }

    @Test
    fun `theme and content placeholders preserved`() {
        val out = WebShellFactory.inline(shell, "css", "js")
        assertTrue(out.contains("%THEME%"))
        assertTrue(out.contains("%CONTENT%"))
    }

    @Test
    fun `shell without match stays intact`() {
        val plain = "<html><body>%CONTENT%</body></html>"
        assertEquals(plain, WebShellFactory.inline(plain, "css", "js"))
    }

    @Test
    fun `empty css js produce empty blocks without throwing`() {
        val out = WebShellFactory.inline(shell, "", "")
        assertTrue(out.contains("<style>"))
        assertTrue(out.contains("<script>"))
        assertTrue(out.contains("%CONTENT%"))
    }
}
