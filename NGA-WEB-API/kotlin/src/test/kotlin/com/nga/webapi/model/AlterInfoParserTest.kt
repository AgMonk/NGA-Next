package com.nga.webapi.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 操作记录（`alterinfo` 的 L/U/A 段）解析契约测试（7.11 / 7.12）。
 *
 * 样本与口径来源：`00-conventions.md` §9.35（实测）+ 官方
 * `read.js` 的 `commonui.loadAlterInfo` + web-vite `parseAlterInfo`。
 */
class AlterInfoParserTest {

    @Test
    fun `空串返回空结果`() {
        val info = AlterInfoParser.parse(null)
        assertNull(info.lastEdit)
        assertTrue(info.logs.isEmpty())

        assertTrue(AlterInfoParser.parse("").logs.isEmpty())
    }

    @Test
    fun `E 段解析最后编辑 且不计入操作记录`() {
        val info = AlterInfoParser.parse("[E1785690788 39841854 某人]\t")

        val edit = info.lastEdit!!
        assertEquals(1785690788L, edit.timestamp)
        assertEquals(39841854L, edit.uid)
        assertEquals("某人", edit.username)
        assertTrue("E 段不进操作记录", info.logs.isEmpty())
    }

    @Test
    fun `多次 E 段取最后一条`() {
        val info = AlterInfoParser.parse("[E1700000000 1 甲]\t[L1 0 0 0 0 x]\t[E1700009999 2 乙]\t")
        assertEquals(1700009999L, info.lastEdit!!.timestamp)
        assertEquals("乙", info.lastEdit!!.username)
    }

    @Test
    fun `L 段解析处罚 禁言天数与声望威望`() {
        // 实测样本：[L6 0 0 300 20 不合适的内容] = 禁言 6 天、扣 300 声望、扣 2 威望
        val info = AlterInfoParser.parse("[L6 0 0 300 20 不合适的内容]")

        assertEquals(1, info.logs.size)
        val log = info.logs[0]
        assertEquals(AlterLogType.PUNISHMENT, log.type)
        assertEquals(6, log.days)
        assertNull("fid=0 表示不限版面", log.forumId)
        assertEquals(-300, log.reputation)
        assertEquals(-2.0, log.prestige!!, 1e-9)
        assertEquals("不合适的内容", log.reason)
        assertFalse(log.canceled)
    }

    @Test
    fun `A 段解析评分 负声望是扣分`() {
        // 实测样本：[A-300 0 0 45684785 要点脸吧] = 扣 300 声望
        val info = AlterInfoParser.parse("[A-300 0 0 45684785 要点脸吧]")

        val log = info.logs[0]
        assertEquals(AlterLogType.REWARD, log.type)
        assertEquals(-300, log.reputation)
        assertEquals(45684785L, log.operatorUid)
        assertEquals("要点脸吧", log.reason)
    }

    @Test
    fun `A 段威望按原值 L 段威望除以十`() {
        // L 段的服务端威望按 ×10 给（需 ÷10），A 段直接给真实值
        // （官方 read.js:1433 原样输出 $2[1]，web-vite 同样不换算）
        val reward = AlterInfoParser.parse("[A-300 2 0 1 甲]").logs[0]
        assertEquals(2.0, reward.prestige!!, 1e-9)

        val punish = AlterInfoParser.parse("[L1 0 0 0 20 甲]").logs[0]
        assertEquals(-2.0, punish.prestige!!, 1e-9)
    }

    @Test
    fun `U 段解析取消处罚 只留备注`() {
        val info = AlterInfoParser.parse("[U0 0 0 UB105]")

        val log = info.logs[0]
        assertEquals(AlterLogType.CANCELED, log.type)
        assertEquals("UB105", log.remark)
    }

    @Test
    fun `U 段按出现顺序撤销最近一条处罚`() {
        // 实测样本：[L2 0 0 0 0 不友善内容] + [U0 0 0 UB105]
        val info = AlterInfoParser.parse("[L2 0 0 0 0 不友善内容]\t[U0 0 0 UB105]")

        assertEquals(2, info.logs.size)
        assertTrue("处罚被撤销", info.logs[0].canceled)
        assertFalse(info.logs[1].canceled)
    }

    @Test
    fun `多条处罚多次撤销时各撤各的`() {
        val info = AlterInfoParser.parse(
            "[L1 0 0 0 0 甲]\t[L2 0 0 0 0 乙]\t[U0 0 0 U1]\t[U0 0 0 U2]\t"
        )

        // LIFO：第一个 U 撤第二条，第二个 U 撤第一条
        assertTrue(info.logs[0].canceled)
        assertTrue(info.logs[1].canceled)
    }

    @Test
    fun `加分记录不被撤销配对吃掉`() {
        val info = AlterInfoParser.parse("[A100 0 0 1 表扬]\t[U0 0 0 U1]\t")

        assertEquals(2, info.logs.size)
        assertFalse("加分不是可撤销的处罚", info.logs[0].canceled)
    }

    @Test
    fun `未识别类型保留原文`() {
        val info = AlterInfoParser.parse("[X1 2 3 未知段]")

        assertEquals(AlterLogType.OTHER, info.logs[0].type)
        assertEquals("[X1 2 3 未知段]", info.logs[0].raw)
    }

    @Test
    fun `无方括号的 edit 段忽略`() {
        val info = AlterInfoParser.parse("edit 1700000000\t[L1 0 0 0 0 甲]\t")
        assertEquals(1, info.logs.size)
        assertEquals(AlterLogType.PUNISHMENT, info.logs[0].type)
    }

    @Test
    fun `理由含空格时整段保留`() {
        val info = AlterInfoParser.parse("[L1 0 0 0 0 内容 不合适 真的 不行]")
        assertEquals("内容 不合适 真的 不行", info.logs[0].reason)
    }

    @Test
    fun `处罚等级 L 段为 2 负向 A 段为 1`() {
        val punish = AlterInfoParser.parse("[L6 0 0 300 20 甲]").logs
        assertEquals(2, AlterInfoParser.penaltyLevelOf(punish))

        val deduct = AlterInfoParser.parse("[A-300 0 0 1 甲]").logs
        assertEquals(1, AlterInfoParser.penaltyLevelOf(deduct))

        val add = AlterInfoParser.parse("[A300 0 0 1 甲]").logs
        assertEquals(0, AlterInfoParser.penaltyLevelOf(add))
    }

    @Test
    fun `撤销后不再参与处罚等级`() {
        val logs = AlterInfoParser.parse("[L6 0 0 300 20 甲]\t[U0 0 0 UB105]").logs
        assertEquals(0, AlterInfoParser.penaltyLevelOf(logs))
    }
}
