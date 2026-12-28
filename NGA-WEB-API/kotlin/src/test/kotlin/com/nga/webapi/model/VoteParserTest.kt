package com.nga.webapi.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 投票 / 投注解析契约测试（5.10）。
 *
 * 口径来源：官方 `NGA-OFFICIAL-JS/data/read.js` 的 `commonui.vote`
 * （2026-12-14 逐行核对）+ `00-conventions.md` §9.44 + `TopicReadApi.md` §11。
 */
class VoteParserTest {

    /** 固定「当前时间」，让 [VoteData.ended] 可断言。 */
    private val now = 1_700_000_000L

    @Test
    fun `没有投票串时返回 null`() {
        assertNull(VoteParser.parse(null))
        assertNull(VoteParser.parse(""))
        // 没有 ~ 分隔就不是键值流（服务端给空串表示没有投票）
        assertNull(VoteParser.parse("0"))
    }

    @Test
    fun `解析选项 票数 与参与人数`() {
        // 官方实测样本形态：<选项id>~<选项文本>~…~_<选项id>~<票数,投注额,总人数>
        val vote = VoteParser.parse(
            "215170~选项甲~215171~选项乙~max_select~1~end~1796783906" +
                "~_215170~3,0,7~_215171~2,0,7",
            tid = 48_045_991,
            nowSeconds = now,
        )!!

        assertEquals(VoteKind.VOTE, vote.kind)
        assertEquals(2, vote.options.size)
        assertEquals(215170L, vote.options[0].id)
        assertEquals("选项甲", vote.options[0].label)
        assertEquals(3, vote.options[0].count)
        assertEquals(2, vote.options[1].count)
        assertEquals(5, vote.totalCount)
        // 总人数取各条统计里的最大值
        assertEquals(7, vote.totalPeople)
        assertEquals(1, vote.maxSelect)
        assertEquals(1796783906L, vote.end)
        assertFalse(vote.done)
        assertTrue(vote.winners.isEmpty())
    }

    @Test
    fun `投注型解析上下限与投注额`() {
        val vote = VoteParser.parse(
            "214988~甲~214989~乙~type~1~min~500~max~10000" +
                "~_214988~50,140999,147~_214989~10,20000,147",
            tid = 48_028_922,
            nowSeconds = now,
        )!!

        assertEquals(VoteKind.BET, vote.kind)
        assertTrue(vote.isBet)
        assertEquals(500L, vote.min)
        assertEquals(10000L, vote.max)
        assertEquals(140999L, vote.options[0].money)
        assertEquals(160999L, vote.totalMoney)
    }

    @Test
    fun `done 逗号分隔时按列表解析并标出胜出项`() {
        // 旧 Kotlin 实现只按单值解析 done，多胜出会漏标（§9.44 第 2 条）
        val vote = VoteParser.parse(
            "214988~甲~214989~乙~214990~丙~done~214988,214990" +
                "~_214988~5,0,3~_214989~2,0,3~_214990~5,0,3",
            tid = 48_028_922,
            nowSeconds = now,
        )!!

        assertEquals(listOf(214988L, 214990L), vote.winners)
        assertTrue(vote.done)
        assertTrue(vote.options[0].winner)
        assertFalse(vote.options[1].winner)
        assertTrue(vote.options[2].winner)
    }

    @Test
    fun `老主题里分组标记项是普通选项 只有新主题才切组`() {
        val raw = "1~甲~2~===~3~乙~_1~1,0,1~_2~2,0,1~_3~1,0,1"

        // 老主题（tid <= 38056407）：官方 if(til.substr(0,3)==='===' && tid>38056407) 不成立，
        // 该项当**普通选项**渲染，并计入本组票数
        val old = VoteParser.parse(raw, tid = 38_056_407, nowSeconds = now)!!
        assertEquals(3, old.options.size)
        assertEquals("===", old.options[1].label)
        assertEquals(0, old.options[0].group)
        assertEquals(0, old.options[1].group)
        assertEquals(0, old.options[2].group)
        assertFalse(old.grouped)

        // 新主题：=== 是分组边界，该项不下发
        val new = VoteParser.parse(raw, tid = 38_056_408, nowSeconds = now)!!
        assertEquals(2, new.options.size)
        assertEquals(0, new.options[0].group)
        assertEquals(1, new.options[1].group)
        assertTrue(new.grouped)
    }

    @Test
    fun `分组标记按文本前缀判定而不是全等`() {
        // 官方用 til.substr(0,3)==='===' —— 以 === 开头就算标记
        val vote = VoteParser.parse(
            "1~甲~2~===第二组~3~乙~_1~1,0,1~_3~1,0,1",
            tid = 48_045_991,
            nowSeconds = now,
        )!!

        assertEquals(2, vote.options.size)
        assertEquals(0, vote.options[0].group)
        assertEquals(1, vote.options[1].group)
    }

    @Test
    fun `选项 id 0 被跳过`() {
        // 官方 if((k|0)==0) continue —— id 0 不是选项
        val vote = VoteParser.parse("0~零号~1~甲~_1~1,0,1", tid = 1, nowSeconds = now)!!
        assertEquals(1, vote.options.size)
        assertEquals(1L, vote.options[0].id)
    }

    @Test
    fun `组内占比按组归一而不是全局归一`() {
        val vote = VoteParser.parse(
            "1~甲~2~乙~3~丙~4~丁~_1~3,0,5~_2~1,0,5~_3~10,0,5~_4~0,0,5",
            tid = 48_045_991,
            nowSeconds = now,
        )!!

        // 单组：甲 3/14、乙 1/14、丙 10/14、丁 0
        assertEquals(3.0 / 14.0, vote.options[0].countPer, 1e-9)
        assertEquals(1.0 / 14.0, vote.options[1].countPer, 1e-9)
        assertEquals(10.0 / 14.0, vote.options[2].countPer, 1e-9)
        assertEquals(0.0, vote.options[3].countPer, 1e-9)
        assertEquals(14, vote.totalCount)
    }

    @Test
    fun `进度条倍率让本组最高项至少占 75%`() {
        // 官方 mul = (mostrate < 0.75) ? (0.75 / mostrate) : 1
        // 1:1:1 → mostrate = 1/3 < 0.75 → mul = 2.25 → 每项条宽 = 1/3 * 2.25 = 0.75
        val even = VoteParser.parse(
            "1~甲~2~乙~3~丙~_1~1,0,3~_2~1,0,3~_3~1,0,3",
            tid = 48_045_991,
            nowSeconds = now,
        )!!
        assertEquals(0.75, even.options[0].countBar, 1e-9)
        assertEquals(0.75, even.options[2].countBar, 1e-9)

        // 3:1 → mostrate = 0.75，不触发倍率，条宽就是占比
        val skewed = VoteParser.parse(
            "1~甲~2~乙~_1~3,0,4~_2~1,0,4",
            tid = 48_045_991,
            nowSeconds = now,
        )!!
        assertEquals(0.75, skewed.options[0].countBar, 1e-9)
        assertEquals(0.25, skewed.options[1].countBar, 1e-9)
    }

    @Test
    fun `评分型与主题评分标记`() {
        val score = VoteParser.parse("1~甲~2~乙~type~2~_1~4,20,2~_2~6,30,2", tid = 1, nowSeconds = now)!!
        assertEquals(VoteKind.SCORE, score.kind)
        assertTrue(score.isScore)
        assertFalse(score.isBet)

        val scoreReply = VoteParser.parse("1~甲~type~3~_1~4,20,2", tid = 1, nowSeconds = now)!!
        assertEquals(VoteKind.SCORE_REPLY, scoreReply.kind)
        assertTrue(scoreReply.isScore)
    }

    @Test
    fun `问答图 type 4 单独标记`() {
        val qa = VoteParser.parse("1~甲~type~4~_1~1,0,1", tid = 1, nowSeconds = now)!!
        assertEquals(VoteKind.QA_CHART, qa.kind)
        assertTrue(qa.isQaChart)
    }

    @Test
    fun `截止时间与结束态`() {
        val end = 1_700_000_500L
        val raw = "1~甲~end~$end~_1~1,0,1"

        // 官方 atv = !x.end || now <= x.end → 边界秒仍算「未截止」
        assertFalse(VoteParser.parse(raw, tid = 1, nowSeconds = end - 1)!!.ended)
        assertFalse(VoteParser.parse(raw, tid = 1, nowSeconds = end)!!.ended)
        assertTrue(VoteParser.parse(raw, tid = 1, nowSeconds = end + 1)!!.ended)
    }

    @Test
    fun `结果可见方式与声望门槛原样保留`() {
        val vote = VoteParser.parse(
            "1~甲~opt~3~priv~r-21000_圈内人~_1~1,0,1",
            tid = 1,
            nowSeconds = now,
        )!!

        assertEquals(3, vote.opt)
        assertEquals("r-21000_圈内人", vote.priv)
    }

    @Test
    fun `max_select 缺省为 1 且不会小于 1`() {
        assertEquals(1, VoteParser.parse("1~甲~_1~1,0,1", tid = 1, nowSeconds = now)!!.maxSelect)
        assertEquals(1, VoteParser.parse("1~甲~max_select~0~_1~1,0,1", tid = 1, nowSeconds = now)!!.maxSelect)
        assertEquals(3, VoteParser.parse("1~甲~max_select~3~_1~1,0,1", tid = 1, nowSeconds = now)!!.maxSelect)
    }

    @Test
    fun `统计段缺失时票数为 0 而不是崩`() {
        // 官方 voteFormat 直接 x['_'+k].split 会崩，这里按 0 容错
        val vote = VoteParser.parse("1~甲~2~乙~_1~1,0,1", tid = 1, nowSeconds = now)!!
        assertNotNull(vote)
        assertEquals(1, vote.options[0].count)
        assertEquals(0, vote.options[1].count)
        assertEquals(1, vote.totalCount)
    }
}
