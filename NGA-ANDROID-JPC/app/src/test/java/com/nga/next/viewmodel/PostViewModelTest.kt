/*
 * PostViewModel 单测（12.1/12.2/12.5）：
 * 加载 Ready（计费说明+分类）、灰底强制分类拦截、分类标题前缀拼接、
 * 空/短内容提示、发送成功 Success(newTid)、发送失败透传服务端原文。
 */

package com.nga.next.viewmodel

import com.nga.next.data.PostRepository
import com.nga.next.ui.post.PostOptions as AppPostOptions
import com.nga.webapi.api.PostApi
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.AttachItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PostViewModelTest {

    @get:Rule
    val rule = MainDispatcherRule()

    private class FakePostRepository : PostRepository {
        var nextPrepared = PostApi.PreparedNew(
            fid = -10000004,
            auth = "check",
            costInfo = "匿名主题50银币 版主免费 付费会员免费(每月限量)",
            warning = "",
            forumName = "示例版面",
            attachUrl = "",
        )
        var nextKeys: List<PostApi.TopicKey> = emptyList()
        var nextSend: PostApi.SendNewResult = PostApi.SendNewResult(true, "发贴完毕 ...", 48090099)
        var sendError: Exception? = null

        val prepareCalls = mutableListOf<Long>()
        val sendCalls = mutableListOf<Pair<Long, String>>() // fid to fullSubject
        val optionsCalls = mutableListOf<PostApi.PostOptions?>()

        override suspend fun prepareNew(fid: Long): PostApi.PreparedNew {
            prepareCalls += fid
            return nextPrepared
        }

        override suspend fun topicKeys(fid: Long): List<PostApi.TopicKey> = nextKeys

        override suspend fun sendNew(
            fid: Long,
            subject: String,
            content: String,
            attachmentsRaw: String?,
            checkRaw: String?,
            options: PostApi.PostOptions?,
        ): PostApi.SendNewResult {
            sendCalls += fid to subject
            optionsCalls += options
            sendError?.let { throw it }
            return nextSend
        }

        override suspend fun prepareModify(tid: Long, pid: Long): PostApi.PreparedModify =
            throw UnsupportedOperationException("PostViewModel 不用 prepareModify")

        override suspend fun sendModify(
            tid: Long,
            pid: Long,
            fid: Long,
            subject: String,
            content: String,
            appendMode: Int?,
            attachmentsRaw: String?,
            checkRaw: String?,
            options: PostApi.PostOptions?,
        ): PostApi.SendModifyResult = throw UnsupportedOperationException("PostViewModel 不用 sendModify")

        override suspend fun uploadAttachment(
            attachUrl: String,
            auth: String,
            fid: Long,
            fileName: String,
            bytes: ByteArray,
            contentType: String,
        ): PostApi.UploadedAttachment = throw UnsupportedOperationException("PostViewModelTest 不用 uploadAttachment")

        override suspend fun deleteAttachment(name: String, tid: Long, pid: Long): String =
            throw UnsupportedOperationException("PostViewModelTest 不用 deleteAttachment")

        override suspend fun recentAttach(tid: Long): List<AttachItem> {
            recentCalls += tid
            return recentItems
        }

        var recentItems: List<AttachItem> = emptyList()
        val recentCalls = mutableListOf<Long>()
    }

    private fun key(name: String, gray: Boolean = false) = PostApi.TopicKey(name = name, gray = gray, bit = null)

    @Test
    fun `loads ready with forum name cost info and keys`() = runTest {
        val repo = FakePostRepository()
        repo.nextKeys = listOf(key("[同人创作]", gray = true), key("[攻略]"))
        val vm = PostViewModel(repo, fid = -10000004)
        advanceUntilIdle()

        val s = vm.uiState.value as PostUiState.Ready
        assertEquals("示例版面", s.forumName)
        assertEquals(2, s.keys.size)
        assertTrue(s.keys[0].gray)
        assertEquals(-10000004L, repo.prepareCalls.single())
    }

    @Test
    fun `submit blocked when mandatory key not selected`() = runTest {
        val repo = FakePostRepository()
        repo.nextKeys = listOf(key("[同人创作]", gray = true))
        val vm = PostViewModel(repo, fid = -10000004)
        advanceUntilIdle()
        vm.updateSubject("标题")
        vm.updateContent("正文超过六字节的内容")

        vm.submit()
        advanceUntilIdle()

        // 灰底强制分类未选：不发请求
        assertTrue(repo.sendCalls.isEmpty())
        assertEquals("该版面需要选择一个分类", vm.message.value)
    }

    @Test
    fun `submit prefixes selected key to subject`() = runTest {
        val repo = FakePostRepository()
        repo.nextKeys = listOf(key("[同人创作]"))
        val vm = PostViewModel(repo, fid = -10000004)
        advanceUntilIdle()
        vm.selectKey(key("[同人创作]"))
        vm.updateSubject("测试主题")
        vm.updateContent("测试正文内容")

        vm.submit()
        advanceUntilIdle()

        // 官方口径：分类名拼在 post_subject 前面（分类名自带 [xx]）
        assertEquals(listOf(-10000004L to "[同人创作]测试主题"), repo.sendCalls)
        val s = vm.uiState.value as PostUiState.Success
        assertEquals(48090099L, s.newTid)
        assertTrue(s.message.contains("发贴完毕"))
    }

    @Test
    fun `submit without keys sends plain subject`() = runTest {
        val repo = FakePostRepository()
        val vm = PostViewModel(repo, fid = -10000004)
        advanceUntilIdle()
        vm.updateSubject("标题")
        vm.updateContent("正文")

        vm.submit()
        advanceUntilIdle()

        assertEquals(listOf(-10000004L to "标题"), repo.sendCalls)
    }

    @Test
    fun `empty subject or content blocks submit`() = runTest {
        val repo = FakePostRepository()
        val vm = PostViewModel(repo, fid = -10000004)
        advanceUntilIdle()

        vm.submit()
        advanceUntilIdle()
        assertEquals("标题不能为空", vm.message.value)

        vm.updateSubject("标题")
        vm.submit()
        advanceUntilIdle()
        assertEquals("正文不能为空", vm.message.value)
        assertTrue(repo.sendCalls.isEmpty())
    }

    @Test
    fun `send failure surfaces server text and stays ready`() = runTest {
        val repo = FakePostRepository()
        repo.nextSend = PostApi.SendNewResult(false, "你在214秒后方可发布主题", null)
        val vm = PostViewModel(repo, fid = -10000004)
        advanceUntilIdle()
        vm.updateSubject("标题")
        vm.updateContent("正文")

        vm.submit()
        advanceUntilIdle()

        assertTrue(vm.uiState.value is PostUiState.Ready) // 不切 Error/Success
        assertEquals("你在214秒后方可发布主题", vm.message.value)
    }

    @Test
    fun `prepare failure maps to error state with needLogin`() = runTest {
        val repo = FakePostRepository()
        val failing = object : PostRepository by repo {
            override suspend fun prepareNew(fid: Long): PostApi.PreparedNew =
                throw NgaApiException.NotLoggedIn("请先登录")
        }
        val vm = PostViewModel(failing, fid = -10000004)
        advanceUntilIdle()

        val s = vm.uiState.value as PostUiState.Error
        assertTrue(s.needLogin)
    }

    @Test
    fun `submit carries chosen options to repository`() = runTest {
        val repo = FakePostRepository()
        val vm = PostViewModel(repo, fid = -10000004)
        advanceUntilIdle()
        vm.setOptions(AppPostOptions(hidden = true, anonymous = true, replyOnce = true))
        vm.updateSubject("标题")
        vm.updateContent("正文内容")

        vm.submit()
        advanceUntilIdle()

        val opt = repo.optionsCalls.single()
        requireNotNull(opt)
        assertEquals(PostApi.PostHidden.HIDDEN, opt.hidden)
        assertTrue(opt.anonymous)
        assertTrue(opt.replyOnce)
        assertFalse(opt.followPush)
    }

    @Test
    fun `recent attach loads once for new topic with tid zero`() = runTest {
        // 12.6 最近附件：新帖页也保留该档（不被错误移除），新帖 tid 传 0；幂等不重复请求
        val repo = FakePostRepository()
        repo.recentItems = listOf(AttachItem(url = "mon_1/a.jpg", size = 10))
        val vm = PostViewModel(repo, fid = -10000004)
        advanceUntilIdle()

        vm.loadRecentAttach()
        advanceUntilIdle()
        vm.loadRecentAttach() // 已加载，不再打接口
        advanceUntilIdle()

        assertEquals(listOf(0L), repo.recentCalls)
        assertEquals(1, vm.recentAttach.value.size)
        assertTrue(vm.recentAttachLoaded.value)
        assertEquals(null, vm.recentAttachError.value)
    }
}
