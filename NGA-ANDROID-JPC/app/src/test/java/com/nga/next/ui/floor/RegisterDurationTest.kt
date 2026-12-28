package com.nga.next.ui.floor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 注册时长文案测试（7.8）。
 *
 * 口径对齐 web-vite `TopicReplyItem.vue` 的 `registerText`：不足 3 个月（90 天）才显示。
 */
class RegisterDurationTest {

    private val now = 1_700_000_000L

    @Test
    fun `注册时间缺失时不显示`() {
        assertNull(registerDurationText(0L, now))
        assertNull(registerDurationText(-1L, now))
    }

    @Test
    fun `满三个月不再显示`() {
        assertNull(registerDurationText(now - 90 * 86400, now))
        assertNull(registerDurationText(now - 365 * 86400, now))
    }

    @Test
    fun `今天注册显示今天`() {
        assertEquals("今天", registerDurationText(now - 3600, now))
    }

    @Test
    fun `不足三十天显示天数`() {
        assertEquals("1 天", registerDurationText(now - 86400, now))
        assertEquals("29 天", registerDurationText(now - 29 * 86400, now))
    }

    @Test
    fun `三十天以上显示月数`() {
        assertEquals("1 个月", registerDurationText(now - 30 * 86400, now))
        assertEquals("2 个月", registerDurationText(now - 60 * 86400, now))
        assertEquals("2 个月", registerDurationText(now - 89 * 86400, now))
    }

    @Test
    fun `注册时间在将来不显示`() {
        assertNull(registerDurationText(now + 86400, now))
    }
}
