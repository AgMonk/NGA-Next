/*
 * 设置页分组归属纯逻辑单测：校验「行为」/「界面」两个 tab 各挂哪些分组、
 * 「显示与渲染」分组下有哪些选项，以及已下线的「版头默认折叠」不再出现在任一归属清单里。
 *
 * 不初始化 Compose 运行时，只对 [SettingsGrouping] 常量清单做断言；Compose 层标题/文案与这里
 * 的字面量保持一致，迁移分组或下线选项时先改常量、由测试兜底。
 */

package com.nga.next.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsGroupingTest {

    @Test
    fun `行为 tab 包含主题打开行为与发帖回复分组`() {
        assertEquals(
            listOf(SettingsGrouping.GROUP_BEHAVIOR_OPEN, SettingsGrouping.GROUP_BEHAVIOR_POST),
            SettingsGrouping.behaviorTabGroups,
        )
        assertFalse(
            SettingsGrouping.behaviorTabGroups.contains(SettingsGrouping.GROUP_APPEARANCE_RENDER),
        )
    }

    @Test
    fun `界面 tab 归属显示与渲染分组`() {
        assertTrue(
            SettingsGrouping.appearanceTabGroups.contains(SettingsGrouping.GROUP_APPEARANCE_RENDER),
        )
    }

    @Test
    fun `显示与渲染分组包含 IP 属地开关与正文渲染引擎`() {
        assertEquals(
            listOf(SettingsGrouping.OPTION_SHOW_IP_LOC, SettingsGrouping.OPTION_RENDER_ENGINE),
            SettingsGrouping.appearanceRenderOptions,
        )
    }

    @Test
    fun `版头默认折叠选项不再出现在任一归属清单`() {
        assertFalse(
            SettingsGrouping.behaviorTabGroups.contains(SettingsGrouping.REMOVED_FORUM_HEADER_COLLAPSED),
        )
        assertFalse(
            SettingsGrouping.appearanceTabGroups.contains(SettingsGrouping.REMOVED_FORUM_HEADER_COLLAPSED),
        )
        assertFalse(
            SettingsGrouping.appearanceRenderOptions.contains(SettingsGrouping.REMOVED_FORUM_HEADER_COLLAPSED),
        )
    }

    @Test
    fun `分组标题与选项清单无重复条目`() {
        assertEquals(
            SettingsGrouping.behaviorTabGroups.distinct(),
            SettingsGrouping.behaviorTabGroups,
        )
        assertEquals(
            SettingsGrouping.appearanceTabGroups.distinct(),
            SettingsGrouping.appearanceTabGroups,
        )
        assertEquals(
            SettingsGrouping.appearanceRenderOptions.distinct(),
            SettingsGrouping.appearanceRenderOptions,
        )
    }
}
