package com.nga.next.ui.post

import com.nga.next.viewmodel.QuickReplyKind
import com.nga.webapi.model.TopicPage
import com.nga.webapi.model.TopicPost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 回复目标弹窗纯逻辑：目标楼层选择、标题与楼层角标。 */
class ReplyTargetLogicTest {

    private fun page(vararg posts: TopicPost): TopicPage = TopicPage(
        header = null,
        posts = posts.toList(),
        users = emptyMap(),
        totalRows = posts.size,
        page = 1,
        rowsPage = 20,
    )

    @Test
    fun `pid 大于 0 时按 pid 精确匹配目标楼层`() {
        val target = TopicPost(pid = 222L, tid = 42L, lou = 5, content = "目标正文")
        val p = page(TopicPost(pid = 111L, tid = 42L, lou = 1), target, TopicPost(pid = 333L, tid = 42L, lou = 6))
        assertEquals(target, pickReplyTargetPost(p, 222L))
        assertNull(pickReplyTargetPost(p, 999L))
    }

    @Test
    fun `pid 为 0 时取主楼并回退首楼`() {
        val main = TopicPost(pid = 42L, tid = 42L, lou = 0, content = "主楼正文")
        val reply = TopicPost(pid = 43L, tid = 42L, lou = 1, content = "回复")
        assertEquals(main, pickReplyTargetPost(page(reply, main), 0L))
        assertEquals(reply, pickReplyTargetPost(page(reply), 0L))
        assertNull(pickReplyTargetPost(page(), 0L))
    }

    @Test
    fun `弹窗标题按回复类型区分`() {
        assertEquals("回复目标", replyTargetDialogTitle(QuickReplyKind.REPLY))
        assertEquals("引用目标", replyTargetDialogTitle(QuickReplyKind.QUOTE))
        assertEquals("评论目标", replyTargetDialogTitle(QuickReplyKind.COMMENT))
    }

    @Test
    fun `楼层角标区分主楼与普通楼层 pid`() {
        assertEquals("主楼", replyTargetFloorLabel(TopicPost(pid = 0L, lou = 0, type = 1)))
        assertEquals("pid 43", replyTargetFloorLabel(TopicPost(pid = 43L, lou = 0, type = 0)))
        assertEquals("pid 44", replyTargetFloorLabel(TopicPost(pid = 44L, lou = 0, type = 1)))
    }
}