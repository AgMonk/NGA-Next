package com.nga.next.ui.floor

import com.nga.next.mmkv.ForumReputationRef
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
    fun `uid 派生个人声望名由查询到的用户名拼回并显示`() {
        assertEquals(
            "用户笨猫汤(61285727)的声望（-61285727）",
            reputationKindLabel(-61285727, null, "用户笨猫汤(61285727)的声望"),
        )
        assertEquals(
            "声望种类 #-61285727",
            reputationKindLabel(-61285727, null, null),
        )
        assertEquals(
            listOf(
                ReputationDetailRow(-61285727, "用户笨猫汤(61285727)的声望（-61285727）", "7"),
            ),
            reputationDetailRows(
                "-61285727_7",
                emptyMap(),
                mapOf(-61285727 to "用户笨猫汤(61285727)的声望"),
            ),
        )
    }

    @Test
    fun `明细行附加该声望种类关联版面且无关联时为空`() {
        val refs = mapOf(
            91 to listOf(
                ForumReputationRef(-61285727L, "手游瓜事件"),
                ForumReputationRef(428L, "原神"),
            ),
        )
        val rows = reputationDetailRows(
            "91_-500,61_284",
            mapOf(61 to "N币"),
            forumsByKind = { refs[it].orEmpty() },
        )
        assertEquals(
            listOf(
                ForumReputationRef(-61285727L, "手游瓜事件"),
                ForumReputationRef(428L, "原神"),
            ),
            rows.first { it.kind == 91 }.forums,
        )
        assertTrue(rows.first { it.kind == 61 }.forums.isEmpty())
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
