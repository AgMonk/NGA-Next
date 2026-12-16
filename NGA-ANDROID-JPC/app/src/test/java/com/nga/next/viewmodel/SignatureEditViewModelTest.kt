package com.nga.next.viewmodel

import com.nga.webapi.api.SignImage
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
 * 签名编辑 VM（2.4 / B5.3 写入部分）。钉住的口径：
 * ① 保存成功回读一致 → 原样展示服务端文案，不画蛇添足；
 * ② 回读仍是旧值 / 读失败 → 提示缓存延迟数秒，不假装已更新；
 * ③ 空串提交 = 删除签名；失败保留已输入内容，只透出异常文案；
 * ④ 保存中连点只写一次。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SignatureEditViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private fun vm(
        initial: String = "",
        onSet: suspend (String) -> String = { "操作成功" },
        onGet: suspend () -> String = { "" },
        loadSignImages: (suspend () -> List<SignImage>)? = null,
        uploadSignImage: (suspend (String) -> Unit)? = null,
        deleteSignImage: (suspend (String) -> Unit)? = null,
    ) = SignatureEditViewModel(
        initialSignature = initial,
        setSignature = onSet,
        getSignature = onGet,
        loadSignImages = loadSignImages,
        uploadSignImage = uploadSignImage,
        deleteSignImage = deleteSignImage,
    )

    @Test
    fun `保存成功且回读一致 提示服务端文案`() = runTest(main.dispatcher) {
        var submitted = ""
        val vm = vm(
            initial = "[b]old[/b]",
            onSet = { submitted = it; "操作成功" },
            onGet = { "[b]new[/b]" },
        )
        vm.updateText("[b]new[/b]")

        vm.save()
        advanceUntilIdle()

        assertEquals("[b]new[/b]", submitted)
        val outcome = vm.outcome.value!!
        assertEquals("操作成功", outcome.message)
        assertEquals("[b]new[/b]", outcome.freshRaw)
        assertFalse(vm.state.value.saving)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `回读仍是旧值 提示缓存延迟`() = runTest(main.dispatcher) {
        val vm = vm(
            onSet = { "操作成功" },
            onGet = { "[b]old[/b]" },
        )
        vm.updateText("[b]new[/b]")

        vm.save()
        advanceUntilIdle()

        val outcome = vm.outcome.value!!
        assertTrue(outcome.message.contains("服务端缓存可能延迟数秒生效"))
        // 回读滞后：本地展示如实保留旧值，不替换成提交内容
        assertEquals("[b]old[/b]", outcome.freshRaw)
    }

    @Test
    fun `回读失败 按滞后处理并回退提交内容`() = runTest(main.dispatcher) {
        val vm = vm(
            onSet = { "操作成功" },
            onGet = { throw IllegalStateException("timeout") },
        )
        vm.updateText("[b]new[/b]")

        vm.save()
        advanceUntilIdle()

        val outcome = vm.outcome.value!!
        assertTrue(outcome.message.contains("服务端缓存可能延迟数秒生效"))
        assertEquals("[b]new[/b]", outcome.freshRaw)
    }

    @Test
    fun `空串提交且回读为空 视为已删除不带延迟说明`() = runTest(main.dispatcher) {
        val vm = vm(
            initial = "[b]old[/b]",
            onSet = { "签名已删除" },
            onGet = { "" },
        )
        vm.updateText("")

        vm.save()
        advanceUntilIdle()

        val outcome = vm.outcome.value!!
        assertEquals("签名已删除", outcome.message)
        assertEquals("", outcome.freshRaw)
    }

    @Test
    fun `服务端文案为空 按保存或删除给兜底提示`() = runTest(main.dispatcher) {
        val saved = vm(onSet = { "" }, onGet = { "[b]x[/b]" })
        saved.updateText("[b]x[/b]")
        saved.save()
        advanceUntilIdle()
        assertEquals("签名已保存", saved.outcome.value!!.message)

        val cleared = vm(onSet = { "" }, onGet = { "" })
        cleared.updateText("   ")
        cleared.save()
        advanceUntilIdle()
        assertEquals("签名已删除", cleared.outcome.value!!.message)
    }

    @Test
    fun `保存失败 透出异常文案且保留输入`() = runTest(main.dispatcher) {
        var setCalls = 0
        var getCalls = 0
        val vm = vm(
            onSet = { setCalls++; throw NgaApiException.ApiError(200, 2048, "2048:你必须绑定手机激活账号以进行此操作") },
            onGet = { getCalls++; throw IllegalStateException("不该回读") },
        )
        vm.updateText("[b]草稿[/b]")

        vm.save()
        advanceUntilIdle()

        assertNull(vm.outcome.value)
        assertEquals("[b]草稿[/b]", vm.state.value.text)
        assertEquals("你必须绑定手机激活账号以进行此操作", vm.state.value.error)
        assertFalse(vm.state.value.saving)
        assertEquals(1, setCalls)
        assertEquals(0, getCalls)
    }

    @Test
    fun `未登录失败 提示未登录类文案`() = runTest(main.dispatcher) {
        val vm = vm(
            onSet = { throw NgaApiException.NotLoggedIn(null) },
            onGet = { throw IllegalStateException("不该回读") },
        )
        vm.updateText("[b]x[/b]")

        vm.save()
        advanceUntilIdle()

        assertEquals("未登录", vm.state.value.error)
        assertEquals("[b]x[/b]", vm.state.value.text)
    }

    @Test
    fun `保存中连点 只写一次`() = runTest(main.dispatcher) {
        var setCalls = 0
        val vm = vm(
            onSet = { setCalls++; "操作成功" },
            onGet = { "[b]x[/b]" },
        )
        vm.updateText("[b]x[/b]")

        vm.save()
        vm.save() // 闸门：上一次还在保存中，直接忽略
        advanceUntilIdle()

        assertEquals(1, setCalls)
    }

    // ------------------------------------------------------------ 签名图片（2.11）

    private fun img(name: String) = SignImage(
        url = "https://user-file.nga.cn/$name",
        short = ".u/$name",
        name = name,
    )

    @Test
    fun `图片加载成功 保存列表并清 loading`() = runTest(main.dispatcher) {
        val images = listOf(img("a.png"), img("b.webp"))
        val vm = vm(loadSignImages = { images })

        vm.loadImages()
        advanceUntilIdle()

        assertEquals(images, vm.state.value.images)
        assertFalse(vm.state.value.imageLoading)
        assertNull(vm.state.value.imageError)
        assertFalse(vm.state.value.imageUnavailable)
    }

    @Test
    fun `权限不够 标记不可用且正文保存仍正常`() = runTest(main.dispatcher) {
        val vm = vm(
            onGet = { "[b]old[/b]" },
            loadSignImages = { throw NgaApiException.ApiError(200, null, "权限不够") },
        )

        vm.loadImages()
        advanceUntilIdle()

        assertTrue(vm.state.value.imageUnavailable)
        assertTrue(vm.state.value.images.isEmpty())
        assertNull(vm.state.value.imageError)

        // 正文编辑 / 保存不受图片权限降级影响
        vm.updateText("[b]new[/b]")
        vm.save()
        advanceUntilIdle()
        assertNotNull(vm.outcome.value)
        assertEquals("[b]new[/b]", vm.state.value.text)
    }

    @Test
    fun `其它图片加载错误 写可读 imageError`() = runTest(main.dispatcher) {
        val vm = vm(loadSignImages = { throw IllegalStateException("timeout") })

        vm.loadImages()
        advanceUntilIdle()

        assertEquals("timeout", vm.state.value.imageError)
        assertFalse(vm.state.value.imageUnavailable)
    }

    @Test
    fun `上传成功后回读列表`() = runTest(main.dispatcher) {
        var firstLoad = true
        val vm = vm(
            loadSignImages = { if (firstLoad) listOf(img("a.png")) else listOf(img("a.png"), img("b.webp")) },
            uploadSignImage = { firstLoad = false },
        )

        vm.loadImages()
        advanceUntilIdle()
        assertEquals(1, vm.state.value.images.size)

        vm.uploadImage("data:image/png;base64,AAA")
        advanceUntilIdle()
        assertEquals(2, vm.state.value.images.size)
        assertFalse(vm.state.value.imageBusy)
        assertNull(vm.state.value.imageError)
    }

    @Test
    fun `上传失败写错误且 busy 连点只调一次`() = runTest(main.dispatcher) {
        var calls = 0
        val vm = vm(
            uploadSignImage = { calls++; throw NgaApiException.ApiError(200, 6, "文件类型错误") },
        )

        vm.uploadImage("data:image/png;base64,AAA")
        vm.uploadImage("data:image/png;base64,AAA") // 闸门：busy 中直接忽略
        advanceUntilIdle()

        assertEquals(1, calls)
        assertEquals("文件类型错误", vm.state.value.imageError)
        assertFalse(vm.state.value.imageBusy)
    }

    @Test
    fun `删除成功回读列表 失败写文案`() = runTest(main.dispatcher) {
        var deleteCalls = 0
        val ok = vm(
            loadSignImages = { listOf(img("a.png")) },
            deleteSignImage = { deleteCalls++ },
        )
        ok.deleteImage("a.png")
        advanceUntilIdle()
        assertEquals(1, deleteCalls)

        val failed = vm(deleteSignImage = { throw IllegalStateException("boom") })
        failed.deleteImage("a.png")
        advanceUntilIdle()
        assertEquals("boom", failed.state.value.imageError)
        assertFalse(failed.state.value.imageBusy)
    }

    @Test
    fun `insertSignImage 追加短名 BBCode 并保留已有正文`() = runTest(main.dispatcher) {
        val vm = vm(initial = "[b]x[/b]")

        vm.insertSignImage("xxx.png")
        assertEquals("[b]x[/b][img].u/xxx.png[/img]", vm.state.value.text)

        // 已带 .u/ 前缀时不重复补
        vm.insertSignImage(".u/yyy.png")
        assertEquals("[b]x[/b][img].u/xxx.png[/img][img].u/yyy.png[/img]", vm.state.value.text)
    }

    @Test
    fun `无图片依赖 loadImages 是 no-op`() = runTest(main.dispatcher) {
        val vm = vm()

        vm.loadImages()
        vm.uploadImage("data:image/png;base64,AAA")
        vm.deleteImage("a.png")
        advanceUntilIdle()

        assertTrue(vm.state.value.images.isEmpty())
        assertFalse(vm.state.value.imageLoading)
        assertFalse(vm.state.value.imageBusy)
        assertNull(vm.state.value.imageError)
    }
}
