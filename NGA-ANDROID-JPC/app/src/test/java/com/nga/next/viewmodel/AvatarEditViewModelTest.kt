package com.nga.next.viewmodel

import com.nga.webapi.api.AvatarApi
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

/**
 * 头像编辑 VM（2.10）。钉住的口径：
 * ① load 成功填充头像 / 失败只写错误文案不崩；
 * ② toggleRemove 加入再撤销；addImage 上限拦截、重复去重；
 * ③ save 保留项 `keep` 与无槽位绝对地址回传、新增图交给 upload 分配槽位；
 * ④ 成功出一次性回执并清 pending/removed；失败保留状态、busy 复位、不崩；busy 连点只调一次；
 * ⑤ clearAll 调 `set("")`；requestClear / cancelClear 管理二次确认。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AvatarEditViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val uid = 63137267L

    private inner class Harness {
        var loadCalls = 0
        val uploadCalls = mutableListOf<UploadCall>()
        val setCalls = mutableListOf<String>()

        var loadResult: Result<AvatarApi.AvatarEditInfo> = Result.success(
            AvatarApi.AvatarEditInfo(emptyList(), "cs123", "https://img8.nga.cn/attach.php?opt="),
        )
        var uploadResult: Result<String> = Result.success("|.a/63137267_0.jpg?n")
        var setResult: Result<String> = Result.success("操作成功")

        fun vm(): AvatarEditViewModel = AvatarEditViewModel(
            uid = uid,
            loadInfo = { loadCalls++; loadResult.getOrThrow() },
            upload = { checksum, uploadBase, keep, files ->
                uploadCalls += UploadCall(checksum, uploadBase, keep, files)
                uploadResult.getOrThrow()
            },
            set = { avatar -> setCalls += avatar; setResult.getOrThrow() },
        )
    }

    private data class UploadCall(
        val checksum: String,
        val uploadBase: String,
        val keep: List<AvatarApi.AvatarKeep>,
        val files: List<String>,
    )

    private fun editInfo(avatars: List<String>) = AvatarApi.AvatarEditInfo(
        avatars = avatars,
        checksum = "cs123",
        uploadBase = "https://img8.nga.cn/attach.php?opt=",
    )

    @Test
    fun `load 成功 填充头像 结束 loading`() = runTest(main.dispatcher) {
        val h = Harness()
        h.loadResult = Result.success(
            editInfo(listOf("https://img.nga.cn/avatars/ab/63137267_0.jpg?n", ".a/63137267_1.jpg?n")),
        )
        val vm = h.vm()

        vm.load()
        advanceUntilIdle()

        assertEquals(2, vm.state.value.avatars.size)
        assertFalse(vm.state.value.loading)
        assertNull(vm.state.value.error)
        assertEquals(1, h.loadCalls)
    }

    @Test
    fun `load 失败 写错误文案 不崩`() = runTest(main.dispatcher) {
        val h = Harness()
        h.loadResult = Result.failure(NgaApiException.ApiError(200, null, "未登录"))
        val vm = h.vm()

        vm.load()
        advanceUntilIdle()

        assertNotNull(vm.state.value.error)
        assertFalse(vm.state.value.loading)
        assertTrue(vm.state.value.avatars.isEmpty())
    }

    @Test
    fun `toggleRemove 加入删除标记 再撤销`() = runTest(main.dispatcher) {
        val h = Harness()
        val url1 = "https://img.nga.cn/avatars/ab/63137267_0.jpg?n"
        val url2 = ".a/63137267_1.jpg?n"
        h.loadResult = Result.success(editInfo(listOf(url1, url2)))
        val vm = h.vm()
        vm.load()
        advanceUntilIdle()

        vm.toggleRemove(url1)
        assertTrue(vm.state.value.removed.contains(url1))
        assertEquals(1, vm.state.value.kept.size)

        vm.toggleRemove(url1)
        assertFalse(vm.state.value.removed.contains(url1))
        assertEquals(2, vm.state.value.kept.size)
    }

    @Test
    fun `addImage 未满加入 重复 dataURL 去重`() = runTest(main.dispatcher) {
        val h = Harness()
        val vm = h.vm()

        vm.addImage("data:image/png;base64,A")
        vm.addImage("data:image/png;base64,B")
        assertEquals(2, vm.state.value.pending.size)

        vm.addImage("data:image/png;base64,A")
        assertEquals(2, vm.state.value.pending.size)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `addImage 达上限 拒绝并写错误文案`() = runTest(main.dispatcher) {
        val h = Harness()
        h.loadResult = Result.success(
            editInfo((0 until AvatarEditViewModel.MAX).map { ".a/63137267_$it.jpg?n" }),
        )
        val vm = h.vm()
        vm.load()
        advanceUntilIdle()

        vm.addImage("data:image/png;base64,X")
        assertEquals(0, vm.state.value.pending.size)
        assertNotNull(vm.state.value.error)
        assertTrue(vm.state.value.error!!.contains("最多"))
    }

    @Test
    fun `save 保留项 keep 与无槽位绝对地址回传 新图交给 upload`() = runTest(main.dispatcher) {
        val h = Harness()
        h.loadResult = Result.success(
            editInfo(
                listOf(
                    "https://img.nga.cn/avatars/ab/63137267_0.jpg?n",
                    "https://example.com/old.png",
                ),
            ),
        )
        val vm = h.vm()
        vm.load()
        advanceUntilIdle()

        vm.addImage("data:image/png;base64,NEW")
        vm.save()
        advanceUntilIdle()

        assertEquals(1, h.uploadCalls.size)
        val call = h.uploadCalls.first()
        assertEquals("cs123", call.checksum)
        assertEquals(AvatarApi.AvatarKeep("0", "keep"), call.keep[0])
        assertEquals(AvatarApi.AvatarKeep("", "https://example.com/old.png"), call.keep[1])
        assertEquals(listOf("data:image/png;base64,NEW"), call.files)
        // 上传返回的 url 交给 set 持久化
        assertEquals(listOf("|.a/63137267_0.jpg?n"), h.setCalls)
    }

    @Test
    fun `save 成功 出回执 清 pending 与删除标记`() = runTest(main.dispatcher) {
        val h = Harness()
        h.loadResult = Result.success(editInfo(listOf(".a/63137267_0.jpg?n")))
        val vm = h.vm()
        vm.load()
        advanceUntilIdle()

        vm.toggleRemove(".a/63137267_0.jpg?n")
        vm.addImage("data:image/png;base64,NEW")
        vm.save()
        advanceUntilIdle()

        assertEquals("操作成功", vm.outcome.value)
        assertTrue(vm.state.value.pending.isEmpty())
        assertTrue(vm.state.value.removed.isEmpty())
        assertFalse(vm.state.value.busy)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `save 失败 保留待上传列表 写错误文案 busy 复位 不崩`() = runTest(main.dispatcher) {
        val h = Harness()
        h.loadResult = Result.success(editInfo(listOf(".a/63137267_0.jpg?n")))
        h.uploadResult = Result.failure(NgaApiException.ApiError(200, 6, "6 文件类型错误"))
        val vm = h.vm()
        vm.load()
        advanceUntilIdle()

        vm.addImage("data:image/png;base64,NEW")
        vm.save()
        advanceUntilIdle()

        assertNull(vm.outcome.value)
        assertNotNull(vm.state.value.error)
        assertTrue(vm.state.value.error!!.contains("文件类型错误"))
        assertFalse(vm.state.value.busy)
        // 失败保留待上传列表，不静默清空
        assertEquals(1, vm.state.value.pending.size)
        assertEquals(0, h.setCalls.size)
    }

    @Test
    fun `busy 连点 上传只调一次`() = runTest(main.dispatcher) {
        val h = Harness()
        val vm = h.vm()
        vm.load()
        advanceUntilIdle()

        vm.save()
        vm.save()
        advanceUntilIdle()

        assertEquals(1, h.uploadCalls.size)
    }

    @Test
    fun `save 尚未加载完成 不调上传 写错误`() = runTest(main.dispatcher) {
        val h = Harness()
        val vm = h.vm()

        vm.save()
        advanceUntilIdle()

        assertEquals(0, h.uploadCalls.size)
        assertEquals(0, h.setCalls.size)
        assertNotNull(vm.state.value.error)
    }

    @Test
    fun `clearAll 调 set 空串 出清空回执`() = runTest(main.dispatcher) {
        val h = Harness()
        val vm = h.vm()

        vm.clearAll()
        advanceUntilIdle()

        assertEquals(listOf(""), h.setCalls)
        assertEquals("操作成功", vm.outcome.value)
        assertFalse(vm.state.value.busy)
    }

    @Test
    fun `clearAll 失败 保留状态 写错误`() = runTest(main.dispatcher) {
        val h = Harness()
        h.setResult = Result.failure(NgaApiException.ApiError(200, null, "未登录"))
        val vm = h.vm()

        vm.clearAll()
        advanceUntilIdle()

        assertEquals(1, h.setCalls.size)
        assertNull(vm.outcome.value)
        assertNotNull(vm.state.value.error)
        assertFalse(vm.state.value.busy)
    }

    @Test
    fun `requestClear 与 cancelClear 管理二次确认状态`() = runTest(main.dispatcher) {
        val h = Harness()
        val vm = h.vm()

        assertFalse(vm.state.value.confirmClear)
        vm.requestClear()
        assertTrue(vm.state.value.confirmClear)
        vm.cancelClear()
        assertFalse(vm.state.value.confirmClear)
    }
}
