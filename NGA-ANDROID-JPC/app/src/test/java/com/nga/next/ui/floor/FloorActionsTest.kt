package com.nga.next.ui.floor

import com.nga.next.viewmodel.pickPeekedPost
import com.nga.webapi.model.TopicPost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 楼层「更多」三项的纯逻辑（5.8 速览挑选 / 5.12 历史正文前缀 / 5.13 举报理由拼装）。
 *
 * 界面本身留给真机目视，这里只钉住「挑错楼层」「把标记当正文」「空理由也能提交」这类
 * 不靠眼睛就能判死的错误。
 */
class FloorActionsTest {

    @Test
    fun `速览按 pid 挑楼层 不拿第一行凑数`() {
        val wrong = TopicPost(pid = 111, content = "别的楼层")
        val target = TopicPost(pid = 222, content = "目标楼层")

        assertEquals(target, pickPeekedPost(listOf(wrong, target), 222))
        // HTML 降级时返回整页，目标可能不在第一行——挑不到就必须是 null
        assertNull(pickPeekedPost(listOf(wrong), 222))
        assertNull(pickPeekedPost(emptyList(), 222))
    }

    @Test
    fun `历史版本正文剥掉 beforeeditby 前缀`() {
        assertEquals("旧正文", stripBeforeEditBy("[beforeeditby]123 旧正文"))
        assertEquals("旧正文", stripBeforeEditBy("[BeforeEditBy]39841854 旧正文"))
        // 没有前缀（版主视角/老数据）时原样保留，不能吃掉第一个字
        assertEquals("普通正文", stripBeforeEditBy("普通正文"))
        // 前缀只剥开头一次，正文中间的同样字样属于内容
        assertEquals("前 [beforeeditby]1 后", stripBeforeEditBy("前 [beforeeditby]1 后"))
    }

    @Test
    fun `举报理由与补充说明拼成一段文本`() {
        assertEquals("不友善的发言", reportInfoOf(listOf("不友善的发言"), ""))
        assertEquals("补充说明", reportInfoOf(emptyList(), "补充说明"))
        // 与官方 join('；') 一致：理由在前、说明在最后
        assertEquals("不友善的发言；补充说明", reportInfoOf(listOf("不友善的发言"), "补充说明"))
        // 多选：按点选顺序排，说明在最后
        assertEquals(
            "违规广告；政治敏感内容；同一链接刷了三遍",
            reportInfoOf(listOf("违规广告", "政治敏感内容"), "同一链接刷了三遍"),
        )
        // 只有空白 = 什么都没填，提交按钮据此置灰
        assertEquals("", reportInfoOf(emptyList(), "   "))
        assertEquals("", reportInfoOf(listOf("  "), ""))
    }

    @Test
    fun `内置举报词表非空且没有空白项`() {
        assert(DEFAULT_REPORT_REASONS.isNotEmpty())
        assertEquals(DEFAULT_REPORT_REASONS.distinct(), DEFAULT_REPORT_REASONS)
        assert(DEFAULT_REPORT_REASONS.none { it.isBlank() })
    }

    @Test
    fun `踩数为 0 时踩按钮不带数字 合起来是 赞 与 踩`() {
        assertEquals("赞 5", floorAgreeLabel(5))
        assertEquals("踩", floorDisagreeLabel(0))
        // 异常负值按 0 处理，不能显示「踩 -1」
        assertEquals("踩", floorDisagreeLabel(-2))
        assertEquals("赞 0", floorAgreeLabel(-1))
        // 有踩数时带数字
        assertEquals("踩 3", floorDisagreeLabel(3))
    }

    @Test
    fun `赞踩分色阈值对齐 web-vite`() {
        assertEquals(FloorRateTone.INFO, floorRateTone(0))
        assertEquals(FloorRateTone.INFO, floorRateTone(5))
        assertEquals(FloorRateTone.PRIMARY, floorRateTone(6))
        assertEquals(FloorRateTone.PRIMARY, floorRateTone(10))
        assertEquals(FloorRateTone.SUCCESS, floorRateTone(11))
        assertEquals(FloorRateTone.SUCCESS, floorRateTone(20))
        assertEquals(FloorRateTone.WARNING, floorRateTone(21))
        assertEquals(FloorRateTone.WARNING, floorRateTone(30))
        assertEquals(FloorRateTone.DANGER, floorRateTone(31))
        // 异常负值按 0 处理，落到 info 档
        assertEquals(FloorRateTone.INFO, floorRateTone(-1))
    }
}
