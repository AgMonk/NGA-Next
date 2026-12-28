/*
 * 12.11 第三方表情包上传 VM 单测：prepare 就绪 / 逐张上传 / JSON 生成 / 校验拦截 /
 * 附件串 \t 拼接回传 / 失败重试 / 准备失败文案。
 */

package com.nga.next.viewmodel

import com.nga.next.data.EmoteUploadRepository
import com.nga.webapi.api.PostApi
import com.nga.webapi.core.NgaApiException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EmoteUploadViewModelTest {

    @get:Rule
    val rule = MainDispatcherRule()

    private class FakeRepo : EmoteUploadRepository {

        var prepared = PostApi.PreparedReplyAttach(
            fid = -10000004,
            tid = 48092128,
            pid = 0L,
            auth = "auth",
            attachUrl = "https://img8.nga.cn/attach.php",
            content = "",
        )
        var reply: PostApi.SendReplyResult = PostApi.SendReplyResult(true, "发贴完毕 ...", 890696567)
        var uploadError: Exception? = null
        var sendError: Exception? = null

        val uploaded = mutableListOf<String>()
        var sentContent: String? = null
        var sentAttachments: String? = null
        var sentCheck: String? = null

        override suspend fun prepareReply(tid: Long, fid: Long, pid: Long) = prepared

        override suspend fun uploadAttachment(
            attachUrl: String,
            auth: String,
            fid: Long,
            fileName: String,
            bytes: ByteArray,
            contentType: String,
        ): PostApi.UploadedAttachment {
            uploaded += fileName
            uploadError?.let { throw it }
            return PostApi.UploadedAttachment(
                attachmentsRaw = "fid~-10000004~name~$fileName",
                attachmentsCheck = "chk",
                url = "mon_202612/12/-laxlQ59-$fileName",
                name = "-laxlQ59-$fileName",
                aid = "-laxlQ59-a",
                ext = "jpg",
                size = 100L,
                isImg = true,
                thumb = "32",
            )
        }

        override suspend fun sendReply(
            fid: Long,
            tid: Long,
            content: String,
            attachmentsRaw: String?,
            checkRaw: String?,
        ): PostApi.SendReplyResult {
            sentContent = content
            sentAttachments = attachmentsRaw
            sentCheck = checkRaw
            sendError?.let { throw it }
            return reply
        }
    }

    private fun newVm(repo: FakeRepo = FakeRepo()) =
        EmoteUploadViewModel(repo = repo, tid = 48092128, fid = -10000004)

    @Test
    fun `prepare success clears preparing and blocks submit without items`() = runTest {
        val repo = FakeRepo()
        val vm = newVm(repo)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.preparing)
        assertNull(vm.uiState.value.prepareError)
        assertNull(vm.categoryJson())
        assertFalse(vm.canSubmit())
    }

    @Test
    fun `upload done builds category json with preferred thumb path`() = runTest {
        val repo = FakeRepo()
        val vm = newVm(repo)
        advanceUntilIdle()

        vm.addFile("开心.png", ByteArray(8), "image/png", "开心.png", null)
        advanceUntilIdle()

        val item = vm.uiState.value.items.single()
        assertEquals(EmoteUploadStatus.DONE, item.status)
        assertNotNull(item.attachment)

        vm.updateMeta(categoryName = "大肥鱼", groupName = "pix_148349094", author = "作者")
        val body = vm.categoryJson()
        assertNotNull(body)
        assertTrue(body!!.contains("[code]"))
        // thumb=32 → .thumb.jpg；img 相对路径带 ./
        assertTrue(body.contains("./mon_202612/12/-laxlQ59-开心.png.thumb.jpg"))
        assertTrue(body.contains("\"name\": \"开心\""))
        assertTrue(body.contains("\"author\": \"作者\""))
        assertTrue(body.contains("\"groups\""))
    }

    @Test
    fun `submit sends reply with attachments joined by tab and code body`() = runTest {
        val repo = FakeRepo()
        val vm = newVm(repo)
        advanceUntilIdle()

        vm.addFile("a.png", ByteArray(8), "image/png", "a.png", null)
        vm.addFile("b.png", ByteArray(8), "image/png", "b.png", null)
        advanceUntilIdle()
        vm.updateMeta(categoryName = "大肥鱼", groupName = "pix_1", author = "")

        assertTrue(vm.canSubmit())
        vm.submit()
        advanceUntilIdle()

        val ready = repo.uploaded.size
        assertEquals(2, ready)
        assertNotNull(repo.sentContent)
        assertTrue(repo.sentContent!!.startsWith("[code]"))
        // 多附件 \t 拼接
        assertEquals("fid~-10000004~name~a.png\tfid~-10000004~name~b.png", repo.sentAttachments)
        assertEquals("chk\tchk", repo.sentCheck)
        assertTrue(vm.uiState.value.successMessage != null)
    }

    @Test
    fun `submit blocked when category group or images missing`() = runTest {
        val repo = FakeRepo()
        val vm = newVm(repo)
        advanceUntilIdle()

        // 没有图片
        vm.updateMeta(categoryName = "大肥鱼", groupName = "pix_1", author = "")
        assertFalse(vm.canSubmit())
        vm.submit()
        advanceUntilIdle()
        assertTrue(repo.sentContent == null)
        assertNotNull(vm.uiState.value.submitError)

        // 有图片但分类名 / 分组名缺失
        vm.addFile("a.png", ByteArray(8), "image/png", "a.png", null)
        advanceUntilIdle()
        vm.updateMeta(categoryName = "", groupName = "", author = "")
        assertFalse(vm.canSubmit())
        assertNull(vm.categoryJson())
    }

    @Test
    fun `blank emote name omitted from json`() = runTest {
        val repo = FakeRepo()
        val vm = newVm(repo)
        advanceUntilIdle()

        vm.addFile("b.png", ByteArray(8), "image/png", "b.png", null)
        advanceUntilIdle()
        vm.updateItemName(vm.uiState.value.items.single().id, "")
        vm.updateMeta(categoryName = "大肥鱼", groupName = "pix_1", author = "")

        val body = vm.categoryJson()
        assertNotNull(body)
        assertTrue(body!!.contains("./mon_202612/12/-laxlQ59-b.png.thumb.jpg"))
        // 留空表情名：不写 "name": "" / null
        assertFalse(body.contains("\"name\": \"\""))
        assertFalse(body.contains("\"name\": null"))
    }

    @Test
    fun `upload failure ends in error and retry succeeds`() = runTest {
        val repo = FakeRepo()
        repo.uploadError = NgaApiException.ApiError(null, null, "上传失败")
        val vm = newVm(repo)
        advanceUntilIdle()

        vm.addFile("a.png", ByteArray(8), "image/png", "a.png", null)
        advanceUntilIdle()
        assertEquals(EmoteUploadStatus.ERROR, vm.uiState.value.items.single().status)

        // 重试：错误清除，上传成功
        repo.uploadError = null
        vm.retry(vm.uiState.value.items.single().id)
        advanceUntilIdle()
        assertEquals(EmoteUploadStatus.DONE, vm.uiState.value.items.single().status)
    }

    @Test
    fun `prepare failure surfaces error and keeps submit disabled`() = runTest {
        val repo = FakeRepo()
        val failing = object : EmoteUploadRepository by repo {
            override suspend fun prepareReply(tid: Long, fid: Long, pid: Long) =
                throw NgaApiException.ApiError(null, null, "未登录")
        }
        val vm2 = EmoteUploadViewModel(failing, tid = 48092128, fid = -10000004)
        advanceUntilIdle()

        assertFalse(vm2.uiState.value.preparing)
        assertNotNull(vm2.uiState.value.prepareError)
        assertFalse(vm2.canSubmit())
    }
}
