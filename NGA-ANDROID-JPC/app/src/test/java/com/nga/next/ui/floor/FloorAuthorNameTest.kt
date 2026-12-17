package com.nga.next.ui.floor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloorAuthorNameTest {

    @Test
    fun `匿名楼层按官方规则换算成中文匿名名`() {
        // tid=47523310 3 楼真实样本：__U[-1].username = #anony_58753c... → 己柳龙丁蓝佘
        assertEquals(
            "己柳龙丁蓝佘",
            floorAuthorName(-1L, "#anony_58753c3a3f8373a17de4e88ba35046b6"),
        )
        // 契约锚点样本
        assertEquals(
            "卯卢莫甲沙夏",
            floorAuthorName(-2L, "#anony_d336230eb421f412160655e58c448a62"),
        )
    }

    @Test
    fun `匿名楼层缺名或换算出错时回退匿名`() {
        assertEquals("匿名", floorAuthorName(-1L, null))
        assertEquals("匿名", floorAuthorName(-1L, ""))
        assertEquals("匿名", floorAuthorName(-1L, "#anony_"))
        assertEquals("匿名", floorAuthorName(-1L, "普通用户"))
    }

    @Test
    fun `普通楼层保留用户名与 UID 兜底`() {
        assertEquals("左牵黄右擒苍", floorAuthorName(39841854L, "左牵黄右擒苍"))
        assertEquals("UID:39841854", floorAuthorName(39841854L, ""))
        assertEquals("UID:39841854", floorAuthorName(39841854L, null))
    }

    @Test
    fun `匿名楼层不显示用户组与声望`() {
        assertFalse(floorShowsGroupAndReputation(-1L))
        assertFalse(floorShowsGroupAndReputation(-19L))
        assertTrue(floorShowsGroupAndReputation(0L))
        assertTrue(floorShowsGroupAndReputation(39841854L))
    }
}