package com.nga.next.ui.bbcode

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import com.nga.bbscode.parse
import com.nga.bbscode.TagNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectedTextTest {

    @Test
    fun `表情还原为BBCode并忽略pid加号占位`() {
        val text = buildAnnotatedString {
            append("你好")
            val smileStart = length
            append("\uFFFC")
            addStringAnnotation(SELECTION_SMILE_TAG, "[s:ac:愁]", smileStart, length)
            val ignoreStart = length
            append(" +")
            addStringAnnotation(SELECTION_IGNORE_TAG, "", ignoreStart, length)
        }
        val restored = restoreSelectedText(listOf(text, AnnotatedString("第二行")))
        assertEquals("你好[s:ac:愁]\n第二行", restored)
    }

    @Test
    fun `非表情图片占位还原为图片文本`() {
        val image = buildAnnotatedString {
            append(IMAGE_SELECTION_TEXT)
            addStringAnnotation(SELECTION_IMAGE_TAG, IMAGE_SELECTION_TEXT, 0, IMAGE_SELECTION_TEXT.length)
        }
        assertEquals("上\n[图片]\n下", restoreSelectedText(listOf(AnnotatedString("上"), image, AnnotatedString("下"))))
    }

    @Test
    fun `引用转义保留表情标签并转义普通括号`() {
        assertEquals(
            "a&#91;b&#93;[s:ac:愁]c",
            escapeSelectedForQuote("a[b][s:ac:愁]c"),
        )
        assertEquals("&#91;图片&#93;", escapeSelectedForQuote(IMAGE_SELECTION_TEXT))
    }

    @Test
    fun `Base64严格解码判定与编解码模板`() {
        val cipher = encodeBase64("Hello NGA 中文")
        assertEquals("Hello NGA 中文", decodeBase64Strict(cipher))
        assertTrue(isBase64Decodable(cipher))

        assertNull(decodeBase64Strict("abcdefgh"))
        assertNull(decodeBase64Strict("short"))
        assertNull(decodeBase64Strict("AAAA===="))
        assertFalse(isBase64Decodable("普通文本不是Base64"))
        assertEquals(
            "[quote][collapse=Base64]$cipher[/collapse][/quote]",
            base64Bbcode(cipher),
        )
    }

    @Test
    fun `替换官方引用正文保留模板头`() {
        val official = "[quote][pid=123,tid=456,1]Reply[/pid] [b]Post by [uid=7]Alice[/uid] (2026-12-28 10:00):[/b]\n\n原始正文[/quote]\n\n"
        val selection = SelectedQuote(
            text = "选中的[s:a2:干杯]内容",
            pid = 123,
            tid = 456,
            authorId = 7,
            authorName = "Alice",
            postTime = "2026-12-28 10:00",
        )
        val result = applySelectedQuote(official, selection)
        assertTrue(result.startsWith("[quote][pid=123,tid=456,1]Reply[/pid] [b]Post by [uid=7]Alice[/uid] (2026-12-28 10:00):[/b]"))
        assertTrue(result.contains("\n\n选中的[s:a2:干杯]内容\n[/quote]"))
        assertFalse(result.contains("原始正文"))
    }

    @Test
    fun `官方未返回引用块时按楼层信息兜底`() {
        val selection = SelectedQuote(
            text = "兜底内容",
            pid = 999,
            tid = 888,
            authorId = 42,
            authorName = "Bob",
            postTime = "2026-12-28 11:00",
        )
        val result = applySelectedQuote("", selection)
        assertTrue(result.contains("[quote][pid=999,888,1]Reply[/pid]"))
        assertTrue(result.contains("[b]Post by [uid=42]Bob[/uid] (2026-12-28 11:00):[/b]"))
        assertTrue(result.contains("兜底内容\n[/quote]"))
    }

    @Test
    fun `表情参数规范化成官方BBCode`() {
        val tag = parse("[s::1]").children.filterIsInstance<TagNode>().first { it.name == "smile" }
        assertEquals("[s::1]", Smiles.codeOf(tag))
        assertEquals("[s:a2:干杯]", Smiles.codeOf("a2:干杯"))
        assertNull(Smiles.codeOf(""))
    }
}