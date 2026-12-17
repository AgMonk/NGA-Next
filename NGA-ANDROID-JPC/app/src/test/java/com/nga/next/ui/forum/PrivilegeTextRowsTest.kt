package com.nga.next.ui.forum

import com.nga.webapi.model.PrivilegePart
import org.junit.Assert.assertEquals
import org.junit.Test

/** 版面权限弹窗：版主 / 副版主名称每行一个（用户口径 2026-12-17）。 */
class PrivilegeTextRowsTest {

    @Test
    fun `多个版主名称 每个链接独占一行 分隔符丢弃`() {
        val rows = privilegeTextRows(
            listOf(
                PrivilegePart.Text("版主："),
                PrivilegePart.UserLink(111, "甲"),
                PrivilegePart.Text("、"),
                PrivilegePart.UserLink(222, "乙"),
                PrivilegePart.UserLink(333, "丙"),
            ),
        )
        assertEquals(
            listOf(
                PrivilegePart.Text("版主："),
                PrivilegePart.UserLink(111, "甲"),
                PrivilegePart.UserLink(222, "乙"),
                PrivilegePart.UserLink(333, "丙"),
            ),
            rows,
        )
    }

    @Test
    fun `文本里换行拆行 版主与副版主各占一行`() {
        val rows = privilegeTextRows(
            listOf(
                PrivilegePart.Text("版主：\n"),
                PrivilegePart.UserLink(1, "甲"),
                PrivilegePart.Text("\n副版主："),
                PrivilegePart.UserLink(2, "乙"),
            ),
        )
        assertEquals(
            listOf(
                PrivilegePart.Text("版主："),
                PrivilegePart.UserLink(1, "甲"),
                PrivilegePart.Text("副版主："),
                PrivilegePart.UserLink(2, "乙"),
            ),
            rows,
        )
    }

    @Test
    fun `普通说明文本 原样保留行内容`() {
        val rows = privilegeTextRows(
            listOf(PrivilegePart.Text("公开版面，任何访客可浏览。")),
        )
        assertEquals(listOf(PrivilegePart.Text("公开版面，任何访客可浏览。")), rows)
    }
}