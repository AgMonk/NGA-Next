package com.nga.next.data

import com.nga.webapi.api.UserApi
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.model.UserDetail
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 8.15 用户信息 HTML 模式：JSON 主路径失败（503 / ParseError / NoResult 等）时自动回退
 * `func=ucp` HTML 形态取同一份 [UserDetail]；HTML 也失败则**保留原始 JSON 错误**，不炸、
 * 不伪造空资料。回退状态由 [UserSnapshot.fromHtml] 记录（纯记录，无 UI 开关）。
 *
 * 数据源走 open 接缝 [DefaultUserRepository.loadJsonInfo] / [DefaultUserRepository.loadHtmlInfo]，
 * 不引网络、不建缓存。
 */
class UserRepositoryHtmlFallbackTest {

    private val uid = 39841854L

    private class FallbackTestRepo(
        private val jsonInfo: suspend (Long) -> UserDetail,
        private val htmlInfo: suspend (Long) -> UserDetail,
    ) : DefaultUserRepository(UserApi(NgaClient())) {
        val jsonCalls = mutableListOf<Long>()
        val htmlCalls = mutableListOf<Long>()

        override suspend fun loadJsonInfo(uid: Long): UserDetail {
            jsonCalls += uid
            return jsonInfo(uid)
        }

        override suspend fun loadHtmlInfo(uid: Long): UserDetail {
            htmlCalls += uid
            return htmlInfo(uid)
        }
    }

    @Test
    fun `JSON 主路径成功不触发 HTML 回退`() = runTest {
        val repo = FallbackTestRepo(
            jsonInfo = { UserDetail(uid = it, username = "JSON 用户") },
            htmlInfo = { throw AssertionError("JSON 成功时不该回退 HTML") },
        )

        val snap = repo.infoSnapshot(uid)

        assertFalse(snap.fromHtml)
        assertEquals("JSON 用户", snap.detail.username)
        assertEquals(listOf(uid), repo.jsonCalls)
        assertTrue(repo.htmlCalls.isEmpty())
    }

    @Test
    fun `JSON 限流失败自动回退 HTML 并标记 fromHtml`() = runTest {
        val repo = FallbackTestRepo(
            jsonInfo = { throw NgaApiException.RateLimited() },
            htmlInfo = { UserDetail(uid = it, username = "HTML 用户") },
        )

        val snap = repo.infoSnapshot(uid)

        assertTrue(snap.fromHtml)
        assertEquals("HTML 用户", snap.detail.username)
        assertEquals(1, repo.jsonCalls.size)
        assertEquals(1, repo.htmlCalls.size)
    }

    @Test
    fun `ParseError 与 NoResult 同样触发回退`() = runTest {
        val repo = FallbackTestRepo(
            jsonInfo = { throw NgaApiException.NoResult("没有符合条件的结果") },
            htmlInfo = { UserDetail(uid = it, username = "回退用户") },
        )

        val snap = repo.infoSnapshot(uid)

        assertTrue(snap.fromHtml)
        assertEquals("回退用户", snap.detail.username)
        assertEquals(1, repo.jsonCalls.size)
        assertEquals(1, repo.htmlCalls.size)
    }

    @Test
    fun `两条路径都失败时保留原始 JSON 错误`() = runTest {
        val jsonError = NgaApiException.ParseError("ucp get 解析失败")
        val repo = FallbackTestRepo(
            jsonInfo = { throw jsonError },
            htmlInfo = { throw NgaApiException.ParseError("HTML 缺 __UCPUSER") },
        )

        val e = runCatching { repo.infoSnapshot(uid) }.exceptionOrNull()

        assertSame(jsonError, e)
        assertTrue(e!!.message!!.contains("ucp get"))
        assertEquals(1, repo.jsonCalls.size)
        assertEquals(1, repo.htmlCalls.size)
    }
}
