/*
 * EditViewModel 单测（12.3）：
 * 正常编辑预填装载与可改、超时续写态（appendMode：正文只填追加/位置单选 1|2）、
 * 保存成功 Success(newPid)、失败透传服务端原文、prepare 未登录。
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
class EditViewModelTest {

    @get:Rule
    val rule = MainDispatcherRule()

    private class FakePostRepository : PostRepository {
        var nextPrepared = PostApi.PreparedModify(
            fid = -10000004,
            tid = 44276715,
            pid = 835170143,
            subject = "原标题",
            content = "原正文",
            contentOrg = "",
            modifyAppend = null,
        )
        var nextSend = PostApi.SendModifyResult(true, "编辑完毕 ...", 835170143)
        var sendError: Exception? = null

        val prepareCalls = mutableListOf<Pair<Long, Long>>()
        val sendCalls = mutableListOf<SendCall>()
        val uploadCalls = mutableListOf<String>()
        val deleteAttachmentCalls = mutableListOf<String>()
        var uploadNext = PostApi.UploadedAttachment(
            attachmentsRaw = "fid~-10000004~name~up.jpg",
            attachmentsCheck = "chk",
            url = "mon_202612/15/up.jpg",
            name = "up.jpg",
            aid = "-up0",
            ext = "jpg",
            size = 8,
            isImg = true,
            thumb = "24",
        )
        var deleteAttachmentError: Exception? = null

        data class SendCall(
            val tid: Long,
            val pid: Long,
            val fid: Long,
            val subject: String,
            val content: String,
            val append: Int?,
            val attachmentsRaw: String?,
            val options: PostApi.PostOptions?,
        )

        override suspend fun prepareNew(fid: Long): PostApi.PreparedNew =
            throw UnsupportedOperationException("编辑 VM 不用 prepareNew")

        override suspend fun topicKeys(fid: Long): List<PostApi.TopicKey> = emptyList()

        override suspend fun sendNew(
            fid: Long,
            subject: String,
            content: String,
            attachmentsRaw: String?,
            checkRaw: String?,
            options: PostApi.PostOptions?,
        ): PostApi.SendNewResult = throw UnsupportedOperationException("编辑 VM 不用 sendNew")

        override suspend fun prepareModify(tid: Long, pid: Long): PostApi.PreparedModify {
            prepareCalls += tid to pid
            return nextPrepared
        }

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
        ): PostApi.SendModifyResult {
            sendCalls += SendCall(tid, pid, fid, subject, content, appendMode, attachmentsRaw, options)
            sendError?.let { throw it }
            return nextSend
        }

        override suspend fun uploadAttachment(
            attachUrl: String,
            auth: String,
            fid: Long,
            fileName: String,
            bytes: ByteArray,
            contentType: String,
        ): PostApi.UploadedAttachment {
            uploadCalls += fileName
            return uploadNext
        }

        override suspend fun deleteAttachment(name: String, tid: Long, pid: Long): String {
            deleteAttachmentCalls += name
            deleteAttachmentError?.let { throw it }
            return "操作成功 图片附件将从服务器删除"
        }

        val recentAttachCalls = mutableListOf<Long>()
        var nextRecentAttach: List<AttachItem> = emptyList()
        var recentAttachError: Exception? = null

        override suspend fun recentAttach(tid: Long): List<AttachItem> {
            recentAttachCalls += tid
            recentAttachError?.let { throw it }
            return nextRecentAttach
        }
    }

    @Test
    fun `loads prefilled subject and content`() = runTest {
        val repo = FakePostRepository()
        val vm = EditViewModel(repo, tid = 44276715, pid = 835170143)
        advanceUntilIdle()

        val s = vm.uiState.value as EditUiState.Ready
        assertEquals(-10000004L, s.fid)
        assertEquals("原标题", vm.subject)
        assertEquals("原正文", vm.content)
        assertEquals(null, s.appendMode)
        assertEquals(listOf(44276715L to 835170143L), repo.prepareCalls)
    }

    @Test
    fun `normal edit sends subject and content without append mode`() = runTest {
        val repo = FakePostRepository()
        val vm = EditViewModel(repo, tid = 44276715, pid = 835170143)
        advanceUntilIdle()
        vm.updateSubject("改后标题")
        vm.updateContent("改后正文")

        vm.submit()
        advanceUntilIdle()

        val call = repo.sendCalls.single()
        assertEquals("改后标题", call.subject)
        assertEquals(null, call.append)
        val s = vm.uiState.value as EditUiState.Success
        assertEquals(835170143L, s.newPid)
    }

    @Test
    fun `reply floor edit allows blank subject while main floor requires it`() = runTest {
        // 回复楼层（pid != 0）：标题可空，正常提交
        val replyRepo = FakePostRepository()
        val replyVm = EditViewModel(replyRepo, tid = 44276715, pid = 835170143)
        advanceUntilIdle()
        replyVm.updateSubject("")
        replyVm.updateContent("改后正文")
        replyVm.submit()
        advanceUntilIdle()
        assertEquals("", replyRepo.sendCalls.single().subject)
        assertTrue(replyVm.uiState.value is EditUiState.Success)

        // 主题主楼（pid == 0）：标题仍不能为空
        val topicRepo = FakePostRepository()
        val topicVm = EditViewModel(topicRepo, tid = 44276715, pid = 0L)
        advanceUntilIdle()
        topicVm.updateSubject("")
        topicVm.updateContent("改后正文")
        topicVm.submit()
        advanceUntilIdle()
        assertTrue(topicRepo.sendCalls.isEmpty())
        assertEquals("标题不能为空", topicVm.message.value)
    }

    @Test
    fun `append mode blocks subject edit and sends modify_append`() = runTest {
        val repo = FakePostRepository()
        // 超时楼：content 空（只填追加）、contentOrg 只读、modify_append=1
        repo.nextPrepared = PostApi.PreparedModify(
            fid = -547859, tid = 37938704, pid = 869127456,
            subject = "超时楼标题", content = "", contentOrg = "原文 BBCode", modifyAppend = 1,
        )
        val vm = EditViewModel(repo, tid = 37938704, pid = 869127456)
        advanceUntilIdle()

        val s = vm.uiState.value as EditUiState.Ready
        assertEquals(1, s.appendMode)
        assertEquals("", vm.content)

        // 超时态改标题被拒（updateSubject 只在正常编辑生效；预填值保持，提交时原样回传，
        // UI 上超时态不渲染标题框）
        vm.updateSubject("不应生效")
        assertEquals("超时楼标题", vm.subject)
        // 默认末尾（1），可切开头（2）
        assertTrue(vm.isAppendAtEnd())
        vm.setAppendAtEnd(false)

        vm.updateContent("追加的内容")
        vm.submit()
        advanceUntilIdle()

        val call = repo.sendCalls.single()
        assertEquals("超时楼标题", call.subject) // 标题保持预填
        assertEquals(2, call.append) // 开头
        assertEquals("追加的内容", call.content)
        assertTrue(vm.uiState.value is EditUiState.Success)
    }

    @Test
    fun `append with empty content blocked`() = runTest {
        val repo = FakePostRepository()
        repo.nextPrepared = PostApi.PreparedModify(
            fid = -547859, tid = 37938704, pid = 869127456,
            subject = "标题", content = "", contentOrg = "原文", modifyAppend = 1,
        )
        val vm = EditViewModel(repo, tid = 37938704, pid = 869127456)
        advanceUntilIdle()

        vm.submit()
        advanceUntilIdle()

        assertTrue(repo.sendCalls.isEmpty())
        assertEquals("要追加的内容不能为空", vm.message.value)
    }

    @Test
    fun `send failure surfaces server text and stays ready`() = runTest {
        val repo = FakePostRepository()
        repo.nextSend = PostApi.SendModifyResult(false, "你在60秒后方可发言", null)
        val vm = EditViewModel(repo, tid = 44276715, pid = 835170143)
        advanceUntilIdle()
        vm.updateContent("新正文")

        vm.submit()
        advanceUntilIdle()

        assertTrue(vm.uiState.value is EditUiState.Ready)
        assertEquals("你在60秒后方可发言", vm.message.value)
    }

    @Test
    fun `prepare failure maps to needLogin error`() = runTest {
        val repo = FakePostRepository()
        val failing = object : PostRepository by repo {
            override suspend fun prepareModify(tid: Long, pid: Long): PostApi.PreparedModify =
                throw NgaApiException.NotLoggedIn("请先登录")
        }
        val vm = EditViewModel(failing, tid = 1, pid = 2)
        advanceUntilIdle()

        val s = vm.uiState.value as EditUiState.Error
        assertTrue(s.needLogin)
    }

    @Test
    fun `upload appends pending and submit carries tab joined raw`() = runTest {
        val repo = FakePostRepository()
        val vm = EditViewModel(repo, tid = 44276715, pid = 835170143)
        advanceUntilIdle()
        vm.updateContent("新正文")

        // busy 标记防并发：每次上传须等上一次落地（advanceUntilIdle）再发起
        vm.addAttachment("file1.png", ByteArray(8), "image/png")
        advanceUntilIdle()
        vm.addAttachment("file2.png", ByteArray(8), "image/png")
        advanceUntilIdle()

        assertEquals(listOf("file1.png", "file2.png"), repo.uploadCalls)
        assertEquals(2, vm.pendingAttachments.value.size)

        vm.submit()
        advanceUntilIdle()

        val call = repo.sendCalls.single()
        // 多附件官方按 \t 拼接（§实测补充 2026-12-10 晚 4）
        assertEquals("fid~-10000004~name~up.jpg\tfid~-10000004~name~up.jpg", call.attachmentsRaw)
        assertEquals("新正文", call.content)
    }

    @Test
    fun `delete existing surfaces server verdict and removes locally`() = runTest {
        val repo = FakePostRepository()
        repo.nextPrepared = PostApi.PreparedModify(
            fid = -10000004, tid = 44276715, pid = 835170143,
            subject = "标题", content = "正文", contentOrg = "", modifyAppend = null,
            existing = listOf(PostApi.ExistingAttachment("alive.jpg", "mon_x/alive.jpg", "jpg", 100, true)),
        )
        val vm = EditViewModel(repo, tid = 44276715, pid = 835170143)
        advanceUntilIdle()

        vm.deleteExisting(vm.existingAttachments.value.single())
        advanceUntilIdle()

        assertEquals(listOf("alive.jpg"), repo.deleteAttachmentCalls)
        assertTrue(vm.existingAttachments.value.isEmpty())
        assertTrue(vm.message.value!!.contains("操作成功"))

        // 服务端拒绝（超时楼）原话透传且本地不移除
        repo.deleteAttachmentError = NgaApiException.ApiError(null, -1, "超过修改时限，如需删除请联系版主")
        vm.deleteExisting(PostApi.ExistingAttachment("x.jpg", "mon_x/x.jpg", "jpg", 1, true))
        advanceUntilIdle()
        assertEquals("超过修改时限，如需删除请联系版主", vm.message.value)
    }

    @Test
    fun `submit carries chosen options to repository`() = runTest {
        val repo = FakePostRepository()
        val vm = EditViewModel(repo, tid = 44276715, pid = 835170143)
        advanceUntilIdle()
        // 编辑态只有隐藏可用：即使调用方传入其余三项，VM 也会按编辑态规则归 false
        vm.setOptions(
            AppPostOptions(hidden = true, anonymous = true, replyOnce = true, followPush = true),
        )
        vm.updateContent("改后正文")

        vm.submit()
        advanceUntilIdle()

        val opt = repo.sendCalls.single().options
        requireNotNull(opt)
        // 原帖未隐藏，勾选隐藏 → hidden=1（HIDDEN）
        assertEquals(PostApi.PostHidden.HIDDEN, opt.hidden)
        assertFalse(opt.anonymous)
        assertFalse(opt.replyOnce)
        assertFalse(opt.followPush)
    }

    @Test
    fun `hidden option echoes prepare state and submits tri state`() = runTest {
        val repo = FakePostRepository()
        repo.nextPrepared = repo.nextPrepared.copy(hidden = true)
        val vm = EditViewModel(repo, tid = 44276715, pid = 835170143)
        advanceUntilIdle()

        // prepare 回显：初始隐藏、选项默认勾选
        assertTrue(vm.initiallyHidden)
        assertTrue(vm.options.hidden)

        // 不改选项直接保存 → NOT_CHANGE（不下发）
        vm.updateContent("改后正文")
        vm.submit()
        advanceUntilIdle()
        assertEquals(PostApi.PostHidden.NOT_CHANGE, repo.sendCalls.last().options!!.hidden)

        // 取消勾选保存 → CANCEL（hidden=2）
        vm.setOptions(AppPostOptions(hidden = false))
        vm.submit()
        advanceUntilIdle()
        assertEquals(PostApi.PostHidden.CANCEL, repo.sendCalls.last().options!!.hidden)
    }

    @Test
    fun `visible post stays not change unless hidden is checked`() = runTest {
        val repo = FakePostRepository()
        val vm = EditViewModel(repo, tid = 44276715, pid = 835170143)
        advanceUntilIdle()

        assertFalse(vm.initiallyHidden)
        assertFalse(vm.options.hidden)

        vm.updateContent("改后正文")
        vm.submit()
        advanceUntilIdle()
        assertEquals(PostApi.PostHidden.NOT_CHANGE, repo.sendCalls.last().options!!.hidden)
    }

    // ---------- 最近附件（12.6） ----------

    private fun recentAttach(
        url: String,
        ext: String,
        size: Int,
        type: String,
        orgName: String = "",
    ) = AttachItem(
        url = url,
        attachUrl = url,
        size = size,
        type = type,
        urlUtf8OrgName = orgName,
        name = url.substringAfterLast('/'),
        ext = ext,
    )

    @Test
    fun `load recent attach populates list and idempotent second call`() = runTest {
        val repo = FakePostRepository()
        repo.nextRecentAttach = listOf(
            recentAttach("mon_202612/12/a.jpg", "jpg", 402, type = "0", orgName = "148349094_p0.jpg"),
            recentAttach("mon_202612/12/file.zip", "zip", 88, type = "1"),
        )
        val vm = EditViewModel(repo, tid = 44276715, pid = 835170143)
        advanceUntilIdle()

        vm.loadRecentAttach()
        advanceUntilIdle()

        assertEquals(2, vm.recentAttach.value.size)
        assertTrue(vm.recentAttachLoaded.value)
        assertEquals(null, vm.recentAttachError.value)
        assertEquals(listOf(44276715L), repo.recentAttachCalls)

        // 幂等：已加载不重复请求
        vm.loadRecentAttach()
        advanceUntilIdle()
        assertEquals(1, repo.recentAttachCalls.size)
    }

    @Test
    fun `recent attach failure surfaces error and retry re-calls`() = runTest {
        val repo = FakePostRepository()
        repo.recentAttachError = NgaApiException.ApiError(null, null, "读取最近附件失败")
        val vm = EditViewModel(repo, tid = 44276715, pid = 835170143)
        advanceUntilIdle()

        vm.loadRecentAttach()
        advanceUntilIdle()

        assertTrue(vm.recentAttach.value.isEmpty())
        assertEquals("读取最近附件失败", vm.recentAttachError.value)
        assertFalse(vm.recentAttachLoaded.value)

        // 重试：失败被清掉后再拉一次
        repo.recentAttachError = null
        repo.nextRecentAttach = listOf(recentAttach("mon_x/a.jpg", "jpg", 12, type = "0"))
        vm.loadRecentAttach()
        advanceUntilIdle()

        assertEquals(1, vm.recentAttach.value.size)
        assertTrue(vm.recentAttachLoaded.value)
        assertEquals(2, repo.recentAttachCalls.size)
    }
}
