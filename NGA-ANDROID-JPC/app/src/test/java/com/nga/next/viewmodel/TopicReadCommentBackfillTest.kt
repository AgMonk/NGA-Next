package com.nga.next.viewmodel

import com.nga.webapi.model.TopicPost
import org.junit.Assert.assertEquals
import org.junit.Test

/** 贴条占位楼层回填：只填充 content 为空的命中楼，不覆盖已有正文。 */
class TopicReadCommentBackfillTest {

    @Test
    fun `空正文贴条楼层按 pid 回填正文`() {
        val posts = listOf(
            TopicPost(pid = 100, content = "主楼"),
            TopicPost(pid = 889984480, subject = "对主题发表了一条评论", content = ""),
        )
        val filled = fillPostContent(posts, pid = 889984480, content = "贴条正文")
        assertEquals("贴条正文", filled.first { it.pid == 889984480L }.content)
        assertEquals("对主题发表了一条评论", filled.first { it.pid == 889984480L }.subject)
        assertEquals("主楼", filled.first { it.pid == 100L }.content)
    }

    @Test
    fun `已有正文的楼层不会被覆盖 未命中 pid 原样返回`() {
        val posts = listOf(TopicPost(pid = 1, content = "原有正文"))
        assertEquals(posts, fillPostContent(posts, pid = 1, content = "新正文"))
        assertEquals(posts, fillPostContent(posts, pid = 2, content = "新正文"))
    }
}