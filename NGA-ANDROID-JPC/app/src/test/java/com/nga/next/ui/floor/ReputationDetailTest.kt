package com.nga.next.ui.floor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 声望明细解析与展示文案：对齐 web-vite `ReputationDetailDialog.vue` / `utils/reputation.ts`。 */
class ReputationDetailTest {

    @Test
    fun `缓存命中显示名称与 ID 缺失回退声望种类井号`() {
        val names = mapOf(61 to "N币", 191 to "少前2：追放")
        val rows = reputationDetailRows("61_284,102_***,191_-45,102_240", names)
        assertEquals(
            listOf(
                ReputationDetailRow(61, "N币（61）", "284"),
                ReputationDetailRow(102, "声望种类 #102", "240"),
                ReputationDetailRow(191, "少前2：追放（191）", "-45"),
            ),
            rows,
        )
    }

    @Test
    fun `未公开值与空串空态`() {
        assertEquals("声望种类 #12", reputationKindLabel(12, null))
        assertEquals("声望种类 #12", reputationKindLabel(12, "  "))
        assertEquals("自定义（12）", reputationKindLabel(12, " 自定义 "))
        assertEquals(
            listOf(ReputationDetailRow(12, "声望种类 #12", "未公开")),
            reputationDetailRows("12_***", emptyMap()),
        )
        assertTrue(reputationDetailRows("", emptyMap()).isEmpty())
        assertEquals("某人 的声望", reputationDialogTitle("某人"))
    }
}
