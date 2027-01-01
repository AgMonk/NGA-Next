/*
 * 折叠框（`[collapse]`）展开状态的口径（2027-01-01：跳转返回后不能被复位）。
 *
 * 状态本身住在 Compose 里，能钉的是「状态键」这一层：同内容必须同键（返回/重建后能认回自己），
 * 不同内容或不同标题必须不同键（否则一楼的展开状态会串到别处）。AST 用解析库真实解析，
 * 不手搓节点。
 */

package com.nga.next.ui.bbcode

import com.nga.bbscode.TagNode
import com.nga.bbscode.parse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BbCodeCollapseStateTest {

    private fun collapseTag(src: String): TagNode =
        parse(src).children.filterIsInstance<TagNode>().first { it.name == "collapse" }

    private fun keyOf(src: String): String {
        val tag = collapseTag(src)
        return collapseStateKey(tag, tag.params["value"] ?: "折叠内容")
    }

    @Test
    fun `同一段正文重新解析后折叠键不变`() {
        val src = "[collapse=点开看]第一行\n第二行[/collapse]"
        assertEquals(keyOf(src), keyOf(src))
    }

    @Test
    fun `标题相同内容不同则折叠键不同`() {
        val a = keyOf("[collapse=点开看]甲内容[/collapse]")
        val b = keyOf("[collapse=点开看]乙内容[/collapse]")
        assertNotEquals(a, b)
    }

    @Test
    fun `内容相同标题不同则折叠键不同`() {
        val a = keyOf("[collapse=甲]同样的内容[/collapse]")
        val b = keyOf("[collapse=乙]同样的内容[/collapse]")
        assertNotEquals(a, b)
    }

    @Test
    fun `折叠键带上标题便于排查`() {
        val tag = collapseTag("[collapse=配置说明]内容[/collapse]")
        val key = collapseStateKey(tag, "配置说明")
        assertTrue("键里应含标题：$key", key.endsWith("-配置说明"))
    }

    @Test
    fun `无标题的折叠块统一按折叠内容命名`() {
        val tag = collapseTag("[collapse]内容[/collapse]")
        assertEquals("折叠内容", tag.params["value"] ?: "折叠内容")
    }
}
