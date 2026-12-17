package com.nga.next.viewmodel

import com.nga.webapi.model.TopicPost
import org.junit.Assert.assertEquals
import org.junit.Test

/** 7.17 赞 / 踩：按服务端返回的增量修改对应计数。 */
class TopicReadRateTest {

    private val posts = listOf(
        TopicPost(pid = 0, score = 10, score2 = 2, content = "主楼"),
        TopicPost(pid = 111, score = 3, score2 = 0, content = "目标"),
        TopicPost(pid = 222, score = 7, score2 = 4, content = "别的楼"),
    )

    @Test
    fun `点赞生效加一 取消减一 只改命中楼层`() {
        val added = applyRateDelta(posts, pid = 111, value = 1, delta = 1)
        assertEquals(4, added.first { it.pid == 111L }.score)
        assertEquals(0, added.first { it.pid == 111L }.score2)
        // 其余楼层不受影响
        assertEquals(10, added.first { it.pid == 0L }.score)
        assertEquals(7, added.first { it.pid == 222L }.score)

        val removed = applyRateDelta(added, pid = 111, value = 1, delta = -1)
        assertEquals(3, removed.first { it.pid == 111L }.score)
    }

    @Test
    fun `点踩生效与取消只改踩数 且计数不为负`() {
        val added = applyRateDelta(posts, pid = 111, value = -1, delta = 1)
        assertEquals(1, added.first { it.pid == 111L }.score2)
        assertEquals(3, added.first { it.pid == 111L }.score)

        // 脏增量/连续取消不能把踩数减成负数
        val removed = applyRateDelta(added, pid = 111, value = -1, delta = -1)
        assertEquals(0, removed.first { it.pid == 111L }.score2)
        val floored = applyRateDelta(removed, pid = 111, value = -1, delta = -1)
        assertEquals(0, floored.first { it.pid == 111L }.score2)
    }

    @Test
    fun `增量 0 或未命中楼层时原样返回`() {
        assertEquals(posts, applyRateDelta(posts, pid = 111, value = 1, delta = 0))
        assertEquals(posts, applyRateDelta(posts, pid = 999, value = 1, delta = 1))
    }

    @Test
    fun `热评与评论带独立 pid 时递归更新对应计数`() {
        val nested = listOf(
            TopicPost(
                pid = 100,
                score = 5,
                comments = listOf(TopicPost(pid = 1001, score = 2, score2 = 1)),
                hotReplies = listOf(TopicPost(pid = 1002, score = 8, score2 = 0)),
            ),
            TopicPost(pid = 200, score = 1),
        )
        val liked = applyRateDelta(nested, pid = 1001, value = 1, delta = 1)
        assertEquals(3, liked[0].comments.single().score)
        assertEquals(5, liked[0].score)
        assertEquals(8, liked[0].hotReplies.single().score)
        assertEquals(1, liked[1].score)

        val disliked = applyRateDelta(liked, pid = 1002, value = -1, delta = 1)
        assertEquals(1, disliked[0].hotReplies.single().score2)
        assertEquals(3, disliked[0].comments.single().score)
    }
}