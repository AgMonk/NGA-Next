package com.nga.next.ui.settings

/**
 * 设置页分组归属与选项清单的纯逻辑常量，便于 JVM 单测校验「哪些项归哪个 tab / 分组」。
 *
 * 本对象不持有任何 Compose 状态；Compose 层标题、文案与这里的字面量保持一致，
 * 迁移分组或下线选项时同步更新这里并由测试兜底。
 */
object SettingsGrouping {

    /** 「行为」tab 的分组标题：主题打开行为 + 发帖与回复（智能发帖优化）。 */
    const val GROUP_BEHAVIOR_OPEN = "主题打开行为"
    const val GROUP_BEHAVIOR_POST = "发帖与回复"

    /** 「界面」tab 的分组标题：现有外观项之后接「显示与渲染」分组。 */
    const val GROUP_APPEARANCE_RENDER = "显示与渲染"

    /** 「显示与渲染」分组下的选项标题：IP 属地开关 + 正文渲染引擎。 */
    const val OPTION_SHOW_IP_LOC = "显示作者 IP 属地"
    const val OPTION_RENDER_ENGINE = "正文渲染引擎"

    /** 已从「界面」tab 移除的选项；底层 `SettingsStore.forumHeaderCollapsed` 仍被下游引用（不在本包归属内）。 */
    const val REMOVED_FORUM_HEADER_COLLAPSED = "版头默认折叠"

    /** 「行为」tab 当前归属的分组标题清单。 */
    val behaviorTabGroups: List<String> = listOf(GROUP_BEHAVIOR_OPEN, GROUP_BEHAVIOR_POST)

    /** 「界面」tab 当前归属的分组标题清单。 */
    val appearanceTabGroups: List<String> = listOf(GROUP_APPEARANCE_RENDER)

    /** 「显示与渲染」分组下的选项标题清单。 */
    val appearanceRenderOptions: List<String> = listOf(OPTION_SHOW_IP_LOC, OPTION_RENDER_ENGINE)
}
