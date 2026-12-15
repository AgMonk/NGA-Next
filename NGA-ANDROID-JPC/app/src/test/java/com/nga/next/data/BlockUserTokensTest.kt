package com.nga.next.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [parseBlockUserTokens] 与 [BlockUserToken] 展示字段单测：覆盖纯 UID、纯用户名、
 * 存量 `uid/用户名`、斜杠在首位（uid 段为空）的边界、重复 token、空串 / 空白与混合串。
 *
 * 解析只服务 App 侧展示与移出定位；契约层写回归一不在本文件覆盖。
 */
class BlockUserTokensTest {

    @Test
    fun `纯 UID token 解析出 uid 无用户名`() {
        val token = parseBlockUserTokens("12345").single()
        assertEquals("12345", token.raw)
        assertEquals(12345L, token.uid)
        assertNull(token.name)
        assertEquals("12345", token.title)
        assertNull(token.subtitle)
    }

    @Test
    fun `纯用户名 token 解析出 name 无 uid`() {
        val token = parseBlockUserTokens("某用户").single()
        assertEquals("某用户", token.raw)
        assertNull(token.uid)
        assertEquals("某用户", token.name)
        assertEquals("某用户", token.title)
        assertNull(token.subtitle)
    }

    @Test
    fun `存量 uid 斜杠用户名 两边都解出`() {
        val token = parseBlockUserTokens("12345/某用户").single()
        assertEquals("12345/某用户", token.raw)
        assertEquals(12345L, token.uid)
        assertEquals("某用户", token.name)
        // 主标题给用户名，次行给 UID
        assertEquals("某用户", token.title)
        assertEquals("UID 12345", token.subtitle)
    }

    @Test
    fun `斜杠在首位 uid 段为空 整体按用户名处理`() {
        // 与契约层 normalizeUsers 口径一致：斜杠必须在首位之后才算 uid 段
        val token = parseBlockUserTokens("/某用户").single()
        assertEquals("/某用户", token.raw)
        assertNull(token.uid)
        assertEquals("/某用户", token.name)
        assertEquals("/某用户", token.title)
        assertNull(token.subtitle)
    }

    @Test
    fun `uid 斜杠后用户名段为空 name 置空`() {
        val token = parseBlockUserTokens("12345/").single()
        assertEquals("12345/", token.raw)
        assertEquals(12345L, token.uid)
        assertNull(token.name)
        assertEquals("12345", token.title)
        assertNull(token.subtitle)
    }

    @Test
    fun `重复 token 按 raw 去重保持原顺序`() {
        val tokens = parseBlockUserTokens("12345 12345 某用户")
        assertEquals(2, tokens.size)
        assertEquals("12345", tokens[0].raw)
        assertEquals("某用户", tokens[1].raw)
    }

    @Test
    fun `空串与空白串返回空列表`() {
        assertEquals(emptyList<BlockUserToken>(), parseBlockUserTokens(""))
        assertEquals(emptyList<BlockUserToken>(), parseBlockUserTokens("   "))
        assertEquals(emptyList<BlockUserToken>(), parseBlockUserTokens("\t\n  "))
    }

    @Test
    fun `空格 制表 换行混排的多种 token 依次解析`() {
        val tokens = parseBlockUserTokens("12345/某用户\t67890\n另一名 /坏名")
        assertEquals(4, tokens.size)

        assertEquals("12345/某用户", tokens[0].raw)
        assertEquals(12345L, tokens[0].uid)
        assertEquals("某用户", tokens[0].name)

        assertEquals("67890", tokens[1].raw)
        assertEquals(67890L, tokens[1].uid)
        assertNull(tokens[1].name)

        assertEquals("另一名", tokens[2].raw)
        assertNull(tokens[2].uid)
        assertEquals("另一名", tokens[2].name)

        // `/坏名` 斜杠在首位，整体落用户名分支
        assertEquals("/坏名", tokens[3].raw)
        assertNull(tokens[3].uid)
        assertEquals("/坏名", tokens[3].name)
    }

    @Test
    fun `uid 与用户名都缺失的兜底标题是未知用户`() {
        // 正常解析不会产出这种 token，这里只约束展示兜底：uid/name 都为空时 title 不抛 NPE
        val token = BlockUserToken(raw = "", uid = null, name = null)
        assertEquals("未知用户", token.title)
        assertNull(token.subtitle)
    }

    @Test
    fun `点击去向 有 uid 时直接跳 只有用户名时反查 都没有时不可用`() {
        // 有 UID（纯 UID 与存量 uid/用户名 两种形态）：直接 Screen.User(uid)
        assertEquals(
            BlockUserClickTarget.Direct(12345L),
            parseBlockUserTokens("12345").single().clickTarget,
        )
        assertEquals(
            BlockUserClickTarget.Direct(12345L),
            parseBlockUserTokens("12345/某用户").single().clickTarget,
        )
        // 只有用户名：走 SearchApi 反查
        assertEquals(
            BlockUserClickTarget.ByName("某用户"),
            parseBlockUserTokens("某用户").single().clickTarget,
        )
        // 解析结果为空 / uid=0：不可跳转，UI 提示而不是点了没反应
        assertEquals(
            BlockUserClickTarget.Unavailable,
            BlockUserToken(raw = "", uid = null, name = null).clickTarget,
        )
        assertEquals(
            BlockUserClickTarget.Unavailable,
            BlockUserToken(raw = "0", uid = 0L, name = null).clickTarget,
        )
    }

    @Test
    fun `可点判定只看 uid 是否为正数`() {
        assertTrue(parseBlockUserTokens("12345").single().canOpenUserCenter)
        assertTrue(parseBlockUserTokens("12345/某用户").single().canOpenUserCenter)
        assertFalse(parseBlockUserTokens("某用户").single().canOpenUserCenter)
        assertFalse(BlockUserToken(raw = "0", uid = 0L, name = null).canOpenUserCenter)
        // uid 为 null 但带用户名：不能直跳，但可反查，所以仍是 ByName 而不是 Unavailable
        assertEquals(
            BlockUserClickTarget.ByName("某人"),
            BlockUserToken(raw = "某人", uid = null, name = "某人").clickTarget,
        )
    }
}
