package com.nga.next.mmkv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 主题行点击 / 长按翻页模式的归一化纯函数校验。
 *
 * 只覆盖 [topicClickPageModeOf] / [topicLongPressModeOf]：不初始化 MMKV、不启 Compose 运行时，
 * 未知 / 空串 / 空白值必须回落默认档，老版本升级后落盘脏值不会把行为带到非法分支。
 */
class SettingsStoreModesTest {

    @Test
    fun `click mode keeps lastRead and falls back to first otherwise`() {
        assertEquals(
            SettingsStore.TOPIC_CLICK_LAST_READ,
            topicClickPageModeOf(SettingsStore.TOPIC_CLICK_LAST_READ),
        )
        assertEquals(SettingsStore.TOPIC_CLICK_FIRST, topicClickPageModeOf(null))
        assertEquals(SettingsStore.TOPIC_CLICK_FIRST, topicClickPageModeOf(""))
        assertEquals(SettingsStore.TOPIC_CLICK_FIRST, topicClickPageModeOf("   "))
        assertEquals(SettingsStore.TOPIC_CLICK_FIRST, topicClickPageModeOf("nope"))
    }

    @Test
    fun `long press mode keeps choosePage and falls back to lastPage otherwise`() {
        assertEquals(
            SettingsStore.TOPIC_LONG_PRESS_CHOOSE,
            topicLongPressModeOf(SettingsStore.TOPIC_LONG_PRESS_CHOOSE),
        )
        assertEquals(SettingsStore.TOPIC_LONG_PRESS_LAST, topicLongPressModeOf(null))
        assertEquals(SettingsStore.TOPIC_LONG_PRESS_LAST, topicLongPressModeOf(""))
        assertEquals(SettingsStore.TOPIC_LONG_PRESS_LAST, topicLongPressModeOf("  "))
        assertEquals(SettingsStore.TOPIC_LONG_PRESS_LAST, topicLongPressModeOf("nope"))
    }

    @Test
    fun `mode constants keep exact literals referenced by other modules`() {
        assertEquals("first", SettingsStore.TOPIC_CLICK_FIRST)
        assertEquals("lastRead", SettingsStore.TOPIC_CLICK_LAST_READ)
        assertEquals("lastPage", SettingsStore.TOPIC_LONG_PRESS_LAST)
        assertEquals("choosePage", SettingsStore.TOPIC_LONG_PRESS_CHOOSE)
    }

    @Test
    fun `notice clear mode keeps remote and falls back to local otherwise`() {
        assertEquals(
            SettingsStore.NOTICE_CLEAR_REMOTE,
            noticeClearModeOf(SettingsStore.NOTICE_CLEAR_REMOTE),
        )
        assertEquals(SettingsStore.NOTICE_CLEAR_LOCAL, noticeClearModeOf(SettingsStore.NOTICE_CLEAR_LOCAL))
        assertEquals(SettingsStore.NOTICE_CLEAR_LOCAL, noticeClearModeOf(null))
        assertEquals(SettingsStore.NOTICE_CLEAR_LOCAL, noticeClearModeOf(""))
        assertEquals(SettingsStore.NOTICE_CLEAR_LOCAL, noticeClearModeOf("   "))
        assertEquals(SettingsStore.NOTICE_CLEAR_LOCAL, noticeClearModeOf("nope"))
    }

    @Test
    fun `hidden emoji group keys normalize blank duplicates and empty slots`() {
        assertTrue(hiddenEmojiGroupKeysOf(null).isEmpty())
        assertTrue(hiddenEmojiGroupKeysOf("").isEmpty())
        assertTrue(hiddenEmojiGroupKeysOf("   ").isEmpty())

        val keys = hiddenEmojiGroupKeysOf(" official_0 , , thirdParty_梗图·打包 , official_0 ,")
        assertEquals(setOf("official_0", "thirdParty_梗图·打包"), keys)
    }
}
