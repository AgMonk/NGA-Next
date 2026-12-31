package com.nga.next.mmkv

import com.nga.webapi.model.ForumReputationRequirement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 版面发布主题声望门槛基线 / 覆盖层 JSON 编解码。 */
class ForumReputationStoreTest {

    @Test
    fun `基线 JSON 解析 kinds 与多条件 forums 并过滤 uid 派生名`() {
        val raw = """
            {
              "version": 1,
              "kinds": {"61": "N币", "91": "手游瓜事件", "-61285727": "用户笨猫汤(61285727)的声望", "191": "  "},
              "forums": {
                "-61285727": [[91, -500], [-61285727, 0]],
                "428": [[91, 1]],
                "bad": [[1, 2]]
              },
              "forumNames": {"-61285727": "手游瓜事件", "428": "原神", "0": "坏", "61": "  "}
            }
        """.trimIndent()
        val baseline = decodeForumPrivilegeBaseline(raw)
        assertEquals(mapOf(61 to "N币", 91 to "手游瓜事件"), baseline.kinds)
        assertEquals(
            mapOf(
                -61285727L to listOf(
                    ForumReputationRequirement(91, -500),
                    ForumReputationRequirement(-61285727, 0),
                ),
                428L to listOf(ForumReputationRequirement(91, 1)),
            ),
            baseline.forums,
        )
        assertEquals(mapOf(-61285727L to "手游瓜事件", 428L to "原神"), baseline.forumNames)
    }

    @Test
    fun `反查索引按有效门槛聚合多版面并支持覆盖层清空与名称兜底`() {
        val baseline = ForumPrivilegeBaseline(
            kinds = mapOf(91 to "脱非入欧", 128 to "其他"),
            forums = mapOf(
                -61285727L to listOf(
                    ForumReputationRequirement(91, -500),
                    ForumReputationRequirement(-61285727, 0),
                ),
                428L to listOf(ForumReputationRequirement(91, 1)),
                846L to listOf(
                    ForumReputationRequirement(91, -500),
                    ForumReputationRequirement(128, -500),
                ),
            ),
            forumNames = mapOf(-61285727L to "手游瓜事件", 428L to "原神"),
        )
        val index = buildKindForumIndex(baseline, emptyMap())
        assertEquals(
            listOf(
                ForumReputationRef(-61285727L, "手游瓜事件"),
                ForumReputationRef(428L, "原神"),
                ForumReputationRef(846L, "版面 #846"),
            ),
            index[91],
        )
        assertEquals(listOf(ForumReputationRef(-61285727L, "手游瓜事件")), index[-61285727])
        assertEquals(listOf(ForumReputationRef(846L, "版面 #846")), index[128])
        assertTrue(index[61].orEmpty().isEmpty())

        val observed = mapOf(
            428L to emptyList(),
            999L to listOf(ForumReputationRequirement(91, 0)),
        )
        val withOverlay = buildKindForumIndex(baseline, observed)
        assertEquals(
            listOf(
                ForumReputationRef(-61285727L, "手游瓜事件"),
                ForumReputationRef(846L, "版面 #846"),
                ForumReputationRef(999L, "版面 #999"),
            ),
            withOverlay[91],
        )
    }

    @Test
    fun `基线 JSON 空值与坏数据返回空表`() {
        assertTrue(decodeForumPrivilegeBaseline(null).kinds.isEmpty())
        assertTrue(decodeForumPrivilegeBaseline("not-json").forums.isEmpty())
        assertTrue(decodeForumPrivilegeBaseline("[]").kinds.isEmpty())
    }

    @Test
    fun `覆盖层可往返编解码 含空列表覆盖`() {
        val overlay = mapOf(
            -61285727L to listOf(
                ForumReputationRequirement(91, -500),
                ForumReputationRequirement(-61285727, 0),
            ),
            428L to emptyList(),
        )
        val encoded = encodeObservedRequirements(overlay)
        assertEquals(overlay, decodeObservedRequirements(encoded))
        assertTrue(decodeObservedRequirements("bad").isEmpty())
        assertTrue(decodeObservedRequirements(null).isEmpty())
    }
}
