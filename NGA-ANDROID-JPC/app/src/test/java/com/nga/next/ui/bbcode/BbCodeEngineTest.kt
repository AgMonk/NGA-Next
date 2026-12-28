/*
 * BbCodeEngine 单测：auto 分流规则（§6.4）逐条钉住。
 * AST 来自 BBSCODE 解析库；fixsize/style/iframe/合并表格 → WebView，其余（含相册）原生。
 */

package com.nga.next.ui.bbcode

import com.nga.bbscode.parse
import org.junit.Assert.assertEquals
import org.junit.Test

class BbCodeEngineTest {

    private fun auto(src: String): BbCodeRenderEngine =
        BbCodeEngine.choose(parse(src).children, BbCodeEngineSetting.AUTO)

    @Test
    fun `plain text goes native`() {
        assertEquals(BbCodeRenderEngine.NATIVE, auto("普通文字[b]加粗[/b][quote]引用[/quote][img]https://img.nga.cn/a.jpg[/img]"))
    }

    @Test
    fun `fixsize goes webview`() {
        assertEquals(BbCodeRenderEngine.WEBVIEW, auto("[fixsize height 19.3 width 90]版头[/fixsize]"))
    }

    @Test
    fun `style goes webview`() {
        assertEquals(BbCodeRenderEngine.WEBVIEW, auto("[style left 1 top 0.5]徽标[/style]"))
    }

    @Test
    fun `album stays native iframe goes webview`() {
        // D7：相册已能原生出封面 + 张数 + 站内查看器，不再落 WebView
        assertEquals(BbCodeRenderEngine.NATIVE, auto("[album]./mon_1.jpg[/album]"))
        assertEquals(BbCodeRenderEngine.WEBVIEW, auto("[iframe]https://img.nga.cn/x.html[/iframe]"))
    }

    @Test
    fun `merged table goes webview plain table stays native`() {
        assertEquals(BbCodeRenderEngine.WEBVIEW, auto("[table][tr][td colspan=2]宽[/td][/tr][/table]"))
        assertEquals(BbCodeRenderEngine.WEBVIEW, auto("[table][tr][td rowspan=2]高[/td][/tr][/table]"))
        assertEquals(BbCodeRenderEngine.NATIVE, auto("[table][tr][td]A[/td][td]B[/td][/tr][/table]"))
    }

    @Test
    fun `nested fixsize inside quote still webview`() {
        assertEquals(BbCodeRenderEngine.WEBVIEW, auto("[quote]套一层[style left 2]里[/style][/quote]"))
    }

    @Test
    fun `explicit settings override auto`() {
        val ast = parse("纯文字").children
        assertEquals(BbCodeRenderEngine.NATIVE, BbCodeEngine.choose(ast, BbCodeEngineSetting.NATIVE))
        assertEquals(BbCodeRenderEngine.WEBVIEW, BbCodeEngine.choose(ast, BbCodeEngineSetting.WEBVIEW))
    }
}
