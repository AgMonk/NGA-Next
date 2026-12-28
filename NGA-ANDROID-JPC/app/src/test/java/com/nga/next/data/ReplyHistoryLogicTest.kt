/*
 * ReplyHistory 纯逻辑单测（A09 / B1.6）：复合键条目时间戳、recordsOf 映射（含图 / 匿名 /
 * 主楼登记 / 登记时间 / 空输入）、检索 SQL 构造、末两页区间、任务状态流转、日志实体构造。
 * 纯函数，不触 Android / Room / MMKV / WorkManager，不引 Robolectric。
 */

package com.nga.next.data

import com.nga.next.database.ReplyHistoryLogResult
import com.nga.next.database.ReplyHistoryTaskStatus
import com.nga.next.database.ReplyHistoryTaskType
import com.nga.webapi.model.NgaUser
import com.nga.webapi.model.TopicPost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyHistoryLogicTest {

    private fun post(
        pid: Long,
        authorid: Long = 123L,
        lou: Int = 1,
        content: String = "正文",
        postdate: Long = 1_700_000_000_000L,
        postdateTimestamp: Long = 0L,
        subject: String = "",
    ) = TopicPost(
        pid = pid,
        authorid = authorid,
        lou = lou,
        content = content,
        postdate = postdate,
        postdateTimestamp = postdateTimestamp,
        subject = subject,
    )

    // ------------------------------------------------------------ 映射口径

    @Test
    fun `条目时间戳取编辑时间与发布时间较大值 登记时间取 now`() {
        val records = replyHistoryRecordsOf(
            topicId = 48000001L,
            topicTitle = "主题",
            posts = listOf(post(pid = 1001L, postdate = 1_700_000_000_000L, postdateTimestamp = 1_700_000_000_500L)),
            users = mapOf(123L to NgaUser(uid = 123L, username = "张三")),
            now = 1_700_000_001_000L,
        )
        assertEquals(1, records.size)
        assertEquals(1_700_000_000_500L, records.first().itemTimestamp)
        assertEquals(1_700_000_000_000L, records.first().postDateTime)
        assertEquals(1_700_000_001_000L, records.first().createdAt)
        assertEquals(1_700_000_001_000L, records.first().createdAt)
    }

    @Test
    fun `正文含 img 标签判定为含图`() {
        val records = replyHistoryRecordsOf(
            topicId = 1L,
            topicTitle = null,
            posts = listOf(post(pid = 1L, content = "[img]./mon_xxx.jpg[/img]")),
            users = null,
            now = 1L,
        )
        assertTrue(records.first().hasImage)
    }

    @Test
    fun `正文含 attach 标签判定为含图`() {
        val records = replyHistoryRecordsOf(
            topicId = 1L,
            topicTitle = null,
            posts = listOf(post(pid = 1L, content = "[attach]file.zip[/attach]")),
            users = null,
            now = 1L,
        )
        assertTrue(records.first().hasImage)
    }

    @Test
    fun `纯文本正文不含图`() {
        val records = replyHistoryRecordsOf(
            topicId = 1L,
            topicTitle = null,
            posts = listOf(post(pid = 1L, content = "纯文本回复")),
            users = null,
            now = 1L,
        )
        assertFalse(records.first().hasImage)
    }

    @Test
    fun `作者 uid 为 0 判定为匿名并取空用户名`() {
        val records = replyHistoryRecordsOf(
            topicId = 1L,
            topicTitle = null,
            posts = listOf(post(pid = 1L, authorid = 0L)),
            users = null,
            now = 1L,
        )
        assertTrue(records.first().anonymous)
        assertEquals("", records.first().username)
    }

    @Test
    fun `匿名楼层用户名转换为中文匿名名`() {
        val hex = "#anony_d336230eb421f412160655e58c448a62"
        val records = replyHistoryRecordsOf(
            topicId = 1L,
            topicTitle = null,
            posts = listOf(post(pid = 1L, authorid = -123L)),
            users = mapOf(-123L to NgaUser(uid = -123L, username = hex)),
            now = 1L,
        )
        assertTrue(records.first().anonymous)
        assertEquals(com.nga.webapi.model.anonymousNameOf(hex), records.first().username)
        assertTrue(records.first().username.any { it.code >= 0x4E00 })
    }

    @Test
    fun `普通作者用户名取自用户表`() {
        val records = replyHistoryRecordsOf(
            topicId = 1L,
            topicTitle = null,
            posts = listOf(post(pid = 1L, authorid = 123L)),
            users = mapOf(123L to NgaUser(uid = 123L, username = "李四")),
            now = 1L,
        )
        assertFalse(records.first().anonymous)
        assertEquals("李四", records.first().username)
    }

    @Test
    fun `编辑时间缺省回落发布时间`() {
        val records = replyHistoryRecordsOf(
            topicId = 1L,
            topicTitle = null,
            posts = listOf(post(pid = 1L, postdate = 1_700_000_000_000L, postdateTimestamp = 0L)),
            users = null,
            now = 1L,
        )
        assertEquals(1_700_000_000_000L, records.first().lastEdit)
        assertEquals(1_700_000_000_000L, records.first().postDateTime)
    }

    @Test
    fun `最后编辑时间早于发布时间时条目时间戳取发布时间`() {
        val records = replyHistoryRecordsOf(
            topicId = 1L,
            topicTitle = null,
            posts = listOf(post(pid = 1L, postdate = 1_700_000_100_000L, postdateTimestamp = 1_700_000_000_000L)),
            users = null,
            now = 1L,
        )
        assertEquals(1_700_000_100_000L, records.first().itemTimestamp)
    }

    @Test
    fun `编辑时间存在时优先取编辑时间戳`() {
        val records = replyHistoryRecordsOf(
            topicId = 1L,
            topicTitle = null,
            posts = listOf(
                post(pid = 1L, postdate = 1_700_000_000_000L, postdateTimestamp = 1_700_000_100_000L),
            ),
            users = null,
            now = 1L,
        )
        assertEquals(1_700_000_100_000L, records.first().lastEdit)
        assertEquals(1_700_000_100_000L, records.first().itemTimestamp)
    }

    @Test
    fun `秒级 postdate 映射为毫秒`() {
        val records = replyHistoryRecordsOf(
            topicId = 1L,
            topicTitle = null,
            posts = listOf(post(pid = 7L, postdate = 1_797_272_160L, postdateTimestamp = 0L)),
            users = null,
            now = 1L,
        )
        assertEquals(1_797_272_160_000L, records.first().postDateTime)
        assertEquals(1_797_272_160_000L, records.first().lastEdit)
        assertEquals(1_797_272_160_000L, records.first().itemTimestamp)
    }

    @Test
    fun `主楼 lou 等于 0 同样登记为历史记录`() {
        val records = replyHistoryRecordsOf(
            topicId = 1L,
            topicTitle = null,
            posts = listOf(post(pid = 1L, lou = 0, content = "主楼全文"), post(pid = 2L, lou = 1)),
            users = null,
            now = 1L,
        )
        assertEquals(2, records.size)
        assertEquals(0, records.first().floorNumber)
        assertEquals("主楼全文", records.first().content)
        assertEquals(2L, records.last().replyId)
    }

    @Test
    fun `空帖子列表与 null 都返回空记录`() {
        assertTrue(replyHistoryRecordsOf(1L, null, emptyList(), null, 1L).isEmpty())
        assertTrue(replyHistoryRecordsOf(1L, null, null, null, 1L).isEmpty())
    }

    @Test
    fun `空白 subject 落为 null 标题`() {
        val records = replyHistoryRecordsOf(
            topicId = 1L,
            topicTitle = null,
            posts = listOf(post(pid = 1L, subject = "   ")),
            users = null,
            now = 1L,
        )
        assertNull(records.first().title)
    }

    // ------------------------------------------------------------ 扫描对象上限

    @Test
    fun `扫描对象超过 5 个只取前 5 个`() {
        val objects = (1L..6L).toList()
        val limited = limitScanObjects(objects, MAX_SCAN_OBJECTS)
        assertEquals(5, limited.size)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), limited)
    }

    @Test
    fun `扫描对象不足 5 个原样保留`() {
        val objects = listOf(1L, 2L, 3L)
        assertEquals(objects, limitScanObjects(objects))
    }

    // ------------------------------------------------------------ 主题页「扫描此主题」任务草稿

    @Test
    fun `扫描此主题草稿 起始页1 结束页取当前主题最大页数`() {
        val draft = scannerTaskDraftOf(topicId = 13055900L, title = "某个主题", totalPages = 12)
        assertEquals(13055900L, draft.topicId)
        assertEquals("某个主题", draft.title)
        assertEquals("", draft.remark)
        assertEquals(ReplyHistoryTaskType.SCANNER, draft.type)
        assertEquals(1, draft.startPage)
        assertEquals(12, draft.endPage)
    }

    @Test
    fun `扫描此主题草稿 总页数非法时兜底1页 标题空时用主题加tid`() {
        val zero = scannerTaskDraftOf(48000001L, "  ", 0)
        assertEquals(1, zero.startPage)
        assertEquals(1, zero.endPage)
        assertEquals("主题 48000001", zero.title)
        val negative = scannerTaskDraftOf(48000001L, null, -5)
        assertEquals(1, negative.endPage)
    }

    @Test
    fun `同主题进行中或排队的扫描任务视为占用 不重复添加`() {
        val tasks = listOf(
            task(id = 1L, topicId = 100L, type = ReplyHistoryTaskType.SCANNER, status = ReplyHistoryTaskStatus.IN_PROCESS),
            task(id = 2L, topicId = 200L, type = ReplyHistoryTaskType.MONITOR, status = ReplyHistoryTaskStatus.WAITING),
            task(id = 3L, topicId = 300L, type = ReplyHistoryTaskType.SCANNER, status = ReplyHistoryTaskStatus.WAITING),
        )
        assertEquals(1L, activeScannerTaskOf(tasks, 100L)?.id)
        assertEquals(3L, activeScannerTaskOf(tasks, 300L)?.id)
        assertNull(activeScannerTaskOf(tasks, 200L))
    }

    @Test
    fun `已暂停 完成 错误的扫描任务不视为占用`() {
        val tasks = listOf(
            task(id = 1L, topicId = 100L, type = ReplyHistoryTaskType.SCANNER, status = ReplyHistoryTaskStatus.PAUSED),
            task(id = 2L, topicId = 100L, type = ReplyHistoryTaskType.SCANNER, status = ReplyHistoryTaskStatus.COMPLETED),
            task(id = 3L, topicId = 100L, type = ReplyHistoryTaskType.SCANNER, status = ReplyHistoryTaskStatus.ERROR),
        )
        assertNull(activeScannerTaskOf(tasks, 100L))
    }

    private fun task(
        id: Long,
        topicId: Long,
        type: ReplyHistoryTaskType,
        status: ReplyHistoryTaskStatus,
    ) = ReplyHistoryTaskEntry(
        id = id,
        topicId = topicId,
        title = "主题",
        remark = "",
        type = type,
        status = status,
        totalPage = 10,
        currentPage = 2,
        startPage = 1,
        endPage = 10,
        updatedAt = 1000L,
    )

    // ------------------------------------------------------------ 末两页

    @Test
    fun `末两页区间 1 页只含第 1 页`() {
        assertEquals(listOf(1), tailPages(1))
    }

    @Test
    fun `末两页区间 2 页含第 1 2 页`() {
        assertEquals(listOf(1, 2), tailPages(2))
    }

    @Test
    fun `末两页区间 10 页含第 9 10 页`() {
        assertEquals(listOf(9, 10), tailPages(10))
    }

    @Test
    fun `总页数非法时兜底至少 1 页`() {
        assertEquals(listOf(1), tailPages(0))
        assertEquals(listOf(1), tailPages(-3))
    }

    // ------------------------------------------------------------ 编辑任务页数上限

    @Test
    fun `页数输入不超过已记录最大页时原样保留数字`() {
        assertEquals("11327", sanitizeTaskPageInput("11327", 11327))
        assertEquals("500", sanitizeTaskPageInput("500", 11327))
    }

    @Test
    fun `页数输入包含非数字字符时拒绝本次变更`() {
        assertNull(sanitizeTaskPageInput("12a3", 11327))
        assertNull(sanitizeTaskPageInput("abc", 11327))
        assertNull(sanitizeTaskPageInput("12.3", 11327))
        assertNull(sanitizeTaskPageInput("-5", 11327))
        assertNull(sanitizeTaskPageInput("１２３", 11327))
    }

    @Test
    fun `页数输入超过已记录最大页时自动改为最大页`() {
        assertEquals("11327", sanitizeTaskPageInput("11328", 11327))
        assertEquals("11327", sanitizeTaskPageInput("39999999", 11327))
        assertEquals("11327", sanitizeTaskPageInput("999999999999999999", 11327))
        assertEquals("8", sanitizeTaskPageInput("99", 8))
    }

    @Test
    fun `未记录最大页时不限制页数输入且允许清空`() {
        assertEquals("39999999", sanitizeTaskPageInput("39999999", null))
        assertEquals("", sanitizeTaskPageInput("", 11327))
        assertNull(sanitizeTaskPageInput("abc", 11327))
    }

    // ------------------------------------------------------------ 间隔校验

    @Test
    fun `间隔 30 分钟满足最小间隔`() {
        assertTrue(isValidIntervalMinutes(30))
        assertTrue(isValidIntervalMinutes(60))
    }

    @Test
    fun `间隔不足 30 分钟不满足`() {
        assertFalse(isValidIntervalMinutes(29))
        assertFalse(isValidIntervalMinutes(0))
        assertFalse(isValidIntervalMinutes(-10))
    }

    // ------------------------------------------------------------ 状态流转

    @Test
    fun `暂停动作只把进行中与排队中切到暂停`() {
        assertEquals(ReplyHistoryTaskStatus.PAUSED, nextStatus(ReplyHistoryTaskStatus.IN_PROCESS, TaskAction.PAUSE))
        assertEquals(ReplyHistoryTaskStatus.PAUSED, nextStatus(ReplyHistoryTaskStatus.WAITING, TaskAction.PAUSE))
        assertEquals(ReplyHistoryTaskStatus.COMPLETED, nextStatus(ReplyHistoryTaskStatus.COMPLETED, TaskAction.PAUSE))
        assertEquals(ReplyHistoryTaskStatus.ERROR, nextStatus(ReplyHistoryTaskStatus.ERROR, TaskAction.PAUSE))
    }

    @Test
    fun `继续动作只把暂停与错误切到排队中`() {
        assertEquals(ReplyHistoryTaskStatus.WAITING, nextStatus(ReplyHistoryTaskStatus.PAUSED, TaskAction.RESUME))
        assertEquals(ReplyHistoryTaskStatus.WAITING, nextStatus(ReplyHistoryTaskStatus.ERROR, TaskAction.RESUME))
        assertEquals(ReplyHistoryTaskStatus.IN_PROCESS, nextStatus(ReplyHistoryTaskStatus.IN_PROCESS, TaskAction.RESUME))
        assertEquals(ReplyHistoryTaskStatus.COMPLETED, nextStatus(ReplyHistoryTaskStatus.COMPLETED, TaskAction.RESUME))
    }

    // ------------------------------------------------------------ 日志构造

    @Test
    fun `日志实体保留 code message 与时间戳`() {
        val log = taskLogOf(taskId = 7L, code = 200, message = "第 3 页，请求成功", now = 1_700_000_000_000L)
        assertEquals(7L, log.taskId)
        assertEquals(200, log.code)
        assertEquals("第 3 页，请求成功", log.message)
        assertEquals(1_700_000_000_000L, log.timestamp)
    }

    @Test
    fun `失败日志 code 为 400 文案带异常类型`() {
        val log = taskLogOf(taskId = 7L, code = 400, message = "第 3 页，请求失败：SocketTimeoutException: timeout", now = 2L)
        assertEquals(400, log.code)
        assertTrue(log.message.contains("SocketTimeoutException"))
    }

    @Test
    fun `结构化日志保留页码尝试次数与结果类型`() {
        val log = taskLogOf(
            taskId = 7L,
            code = 400,
            message = "第 3 页，重试",
            now = 2L,
            page = 3,
            attempt = 2,
            result = ReplyHistoryLogResult.RETRY,
        )
        assertEquals(3, log.page)
        assertEquals(2, log.attempt)
        assertEquals("RETRY", log.result)
    }

    @Test
    fun `检索 SQL 多关键词全部命中并转义通配符`() {
        val query = buildReplyHistoryQuerySpec(
            ReplyHistoryFilter(
                keyword = " 图  文本 ",
                username = "张_三",
                from = 100L,
                to = 200L,
                hasImage = 1,
                anonymous = 0,
            ),
            limit = 30,
        )
        assertEquals(8, query.args.size)
        assertEquals("%张\\_三%", query.args[0])
        assertEquals("%图%", query.args[1])
        assertEquals("%文本%", query.args[2])
        assertEquals(100L, query.args[3])
        assertEquals(200L, query.args[4])
        assertEquals(1, query.args[5])
        assertEquals(0, query.args[6])
        assertEquals(30, query.args[7])
        assertTrue(query.sql.contains("item_timestamp >= ?"))
        assertTrue(query.sql.contains("has_image = ?"))
        assertTrue(query.sql.endsWith("ORDER BY item_timestamp DESC, created_at DESC LIMIT ?"))
    }
}
