package com.nga.webapi.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `topic_misc` 实测样本（2026-12-14 抓自 `thread.php?__output=11`）。
 * 编码：base64（无 padding）+ 每 5 字节一组 [字段号, 4 字节大端值]。
 */
class TopicMiscTest {

    @Test
    fun `合集 id 取字段 2`() {
        // 实测 fid=-7「左光右存算电协同v6」等行，topic_misc_var 同值 {"2":47206901}
        assertEquals(47206901L, TopicMisc.stid("AgLQUfU"))
    }

    @Test
    fun `多字段串 逐组解析`() {
        // 实测 fid=7「团队管理经验交流」：topic_misc_var = {"3":255,"1":34}
        val f = TopicMisc.fields("AwAAAP8BAAAAIg")
        assertEquals(255L, f[TopicMisc.FIELD_SFID])
        assertEquals(34L, f[TopicMisc.FIELD_FONT])
        assertEquals(34, TopicMisc.fontBits("AwAAAP8BAAAAIg"))
    }

    @Test
    fun `单字段串 只回自己那组`() {
        // 实测 fid=7「精英议会」：topic_misc_var = {"3":310}
        val f = TopicMisc.fields("AwAAATY")
        assertEquals(mapOf(TopicMisc.FIELD_SFID to 310L), f)
        assertEquals(0L, TopicMisc.stid("AwAAATY"))
        // 「[官方活动]…」标题红 + 粗
        assertEquals(33, TopicMisc.fontBits("AQAAACE"))
    }

    @Test
    fun `非法与空串不崩`() {
        assertTrue(TopicMisc.fields("").isEmpty())
        assertTrue(TopicMisc.fields("   ").isEmpty())
        assertEquals(0L, TopicMisc.stid("!!!not-base64!!!"))
        assertEquals(0, TopicMisc.fontBits("abc"))
    }

    @Test
    fun `十进制老形态保留兜底`() {
        assertEquals(1L, TopicMisc.stid("16777216"))
    }

    @Test
    fun `补齐 padding 与非整除长度都能解`() {
        // "AgLQUfU" 长度 7，需要补 1 个 '='
        assertEquals(1, TopicMisc.fields("AgLQUfU").size)
        // URL-safe 变体不应抛异常
        assertTrue(TopicMisc.fields("AgLQUfU-").isNotEmpty())
    }

    @Test
    fun `按 stid 编码的 topic_misc 可被 stid 解回`() {
        assertEquals(0L, TopicMisc.stid(TopicMisc.encodeStid(0)))
        assertEquals(35925536L, TopicMisc.stid(TopicMisc.encodeStid(35925536)))
    }
}
