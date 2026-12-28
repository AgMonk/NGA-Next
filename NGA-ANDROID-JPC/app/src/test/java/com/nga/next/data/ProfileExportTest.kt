package com.nga.next.data

import com.nga.next.ui.profile.ProfilePngRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 画像报告导出（A22）纯 JVM 单测：BBCode / HTML / PNG 布局规划 / 文件命名。
 *
 * 不初始化 Android 框架；PNG 只测 [ProfilePngRenderer] 的布局模型与文案，位图绘制未目视。
 * 口径对齐 web-vite `src/utils/profileExport.ts`。
 */
class ProfileExportTest {

    private val forumNames = mapOf(
        650L to "原神",
        324L to "手游综合",
        146L to "NGA 版务",
        -61285727L to "测试合集",
    )
    private val forumStids = mapOf(-61285727L to 61285727L)

    private fun records(): List<ActivityRecord> = listOf(
        ActivityRecord(ActivityKind.TOPIC, 1001, 650, "原神版主题A", 1765300000L),
        ActivityRecord(ActivityKind.TOPIC, 1002, 650, "原神版主题B", 1765301000L),
        ActivityRecord(ActivityKind.TOPIC, 1003, 324, "手游版主题", 1765302000L),
        ActivityRecord(ActivityKind.TOPIC, 1004, 146, "版务主题", 1765303000L),
        ActivityRecord(ActivityKind.TOPIC, 1005, -61285727, "合集主题", 1765304000L),
        ActivityRecord(ActivityKind.REPLY, 1001, 650, "回复原神", 1765305000L),
        ActivityRecord(ActivityKind.REPLY, 1003, 324, "回复手游", 1765306000L),
    )

    private fun report(
        records: List<ActivityRecord> = records(),
        truncated: Boolean = false,
    ) = ProfileReportData(
        uid = 10000004,
        uname = "示例版面",
        rangeStart = 1765296000L,
        rangeEnd = 1765382399L,
        records = records,
        truncated = truncated,
        createdAt = 1765382400000L,
        finishedAt = 1765382460000L,
    )

    // ==================== GBK 字节长度 ====================

    @Test
    fun `gbkByteLength ASCII 每字符 1 字节`() {
        assertEquals(3, ProfileExport.gbkByteLength("abc"))
        assertEquals(17, ProfileExport.gbkByteLength("[tid=1001]A[/tid]"))
    }

    @Test
    fun `gbkByteLength 中文每字符 2 字节`() {
        assertEquals(4, ProfileExport.gbkByteLength("你好"))
        assertEquals(11, ProfileExport.gbkByteLength("原神版主题A"))
    }

    @Test
    fun `gbkByteLength 含 emoji 不抛异常且字节数为正`() {
        // GB18030 对增补平面符号的字节口径与服务端实体仅近似（见 KDoc），这里只断言不抛异常、长度为正
        val bytes = ProfileExport.gbkByteLength("😨test")
        assertTrue("emoji 内容字节数应为正：$bytes", bytes > 0)
    }

    // ==================== BBCode ====================

    @Test
    fun `BBCode 头部 含标题 用户行 元信息`() {
        val bb = ProfileExport.buildBbcode(report(), forumNames, forumStids)
        assertTrue(bb.contains("[quote][b]用户画像分析[/b]"))
        assertTrue(bb.contains("[uid=10000004]示例版面[/uid]"))
        assertTrue(bb.contains("时间范围："))
        assertTrue(bb.contains("主题 5 条 / 回复 2 条"))
        assertTrue(bb.contains("查询操作："))
    }

    @Test
    fun `BBCode 三张分布表齐全`() {
        val bb = ProfileExport.buildBbcode(report(), forumNames, forumStids)
        assertEquals(3, bb.split("[table]").size - 1)
        assertTrue(bb.contains("主题的版面分布"))
        assertTrue(bb.contains("回复的版面分布"))
        assertTrue(bb.contains("主题 + 回复的版面分布"))
        assertTrue(bb.contains("[tr][td]版面[/td][td]数量[/td][td]占比[/td][/tr]"))
    }

    @Test
    fun `BBCode 主题明细 按版面分组带 tid 链接`() {
        val bb = ProfileExport.buildBbcode(report(), forumNames, forumStids)
        assertTrue(bb.contains("主题明细（按版面）"))
        assertTrue(bb.contains("[list]"))
        assertTrue(bb.contains("[*] "))
        assertTrue(bb.contains("[tid=1001]原神版主题A[/tid]"))
        assertTrue(bb.contains("（2 条）"))
    }

    @Test
    fun `BBCode 合集链接走 stid 普通版面走 fid`() {
        val bb = ProfileExport.buildBbcode(report(), forumNames, forumStids)
        assertTrue(bb.contains("/thread.php?stid=61285727"))
        assertTrue(bb.contains("/thread.php?fid=650"))
    }

    /**
     * 2026-12-18 口径：`[url=]` 里的官方地址**不带域名**，直接写站内相对路径 `/xxx.php`；
     * 正文渲染层按站内路由解析（安卓 `NgaUrlRoutes` / web-vite `ngaLink.toSitePath`）。
     */
    @Test
    fun `BBCode 版面链接不带域名 走站内相对路径`() {
        val bb = ProfileExport.buildBbcode(report(), forumNames, forumStids)
        assertFalse(bb.contains("https://bbs.nga.cn/thread.php"))
        assertTrue(bb.contains("[url=/thread.php?fid=650]"))
        assertTrue(bb.contains("[url=/thread.php?stid=61285727]"))
        // 负载正则是 `[url=]` 里只认站点相对路径，不能出现协议前缀
        assertFalse(Regex("""\[url=(?!\s*/)[^\]]*://""").containsMatchIn(bb))
    }

    @Test
    fun `HTML 导出仍保留绝对版面地址`() {
        val html = ProfileExport.buildStandaloneHtml(report(), forumNames, forumStids)
        assertTrue(html.contains("href=\"https://bbs.nga.cn/thread.php?fid=650\""))
        assertTrue(html.contains("href=\"https://bbs.nga.cn/thread.php?stid=61285727\""))
        // 渲染出来的链接文字两端带方括号（对齐 NGA 链接显示口径）
        assertTrue(html.contains(">[原神]</a>"))
        assertTrue(html.contains(">[原神版主题A]</a>"))
        assertTrue(html.contains(">[示例版面]</a>"))
    }

    // ==================== 标题话题标签 ====================

    @Test
    fun `stripSubjectTags 去掉任意位置的话题标签`() {
        assertEquals("标题在这", ProfileExport.stripSubjectTags("[有剧透]标题在这"))
        assertEquals("标题在这", ProfileExport.stripSubjectTags("[有剧透][攻略] 标题在这"))
        assertEquals("标题在这", ProfileExport.stripSubjectTags("  [有剧透]  标题在这  "))
        // 中间/结尾的标签同样剥离，残留连续空白合并
        assertEquals("标题在这", ProfileExport.stripSubjectTags("标题[有剧透]在这"))
        assertEquals("标题 在这", ProfileExport.stripSubjectTags("标题 [有剧透] 在这"))
        assertEquals("A C", ProfileExport.stripSubjectTags("A [B] C"))
        // 剥完为空退化为「主题」
        assertEquals("主题", ProfileExport.stripSubjectTags("[有剧透]"))
        assertEquals("主题", ProfileExport.stripSubjectTags("[有剧透][攻略]"))
        assertEquals("主题", ProfileExport.stripSubjectTags("   "))
        // 超过 24 字的中括号段不是话题标签（比如被截断的长引用），不剥
        val long = "[" + "x".repeat(30) + "]标题"
        assertEquals(long, ProfileExport.stripSubjectTags(long))
    }

    @Test
    fun `导出用户与版面链接文案同样剥话题标签`() {
        val data = report().copy(uname = "[标签]示例版面")
        val bb = ProfileExport.buildBbcode(
            data,
            mapOf(650L to "[公告]原神", 324L to "手游综合", 146L to "NGA 版务"),
            forumStids,
        )
        assertTrue(bb.contains("[uid=10000004]示例版面[/uid]"))
        assertTrue(bb.contains("[url=/thread.php?fid=650]原神[/url]"))
        assertFalse(bb.contains("[标签]"))
        assertFalse(bb.contains("[公告]"))
    }

    @Test
    fun `导出主题标题不带话题标签`() {
        val tagged = listOf(
            ActivityRecord(ActivityKind.TOPIC, 7001, 650, "[有剧透]带标签的主题", 1765300000L),
            ActivityRecord(ActivityKind.TOPIC, 7002, 650, "[攻略][数据]另一个", 1765301000L),
        )
        val data = report(tagged)
        val bb = ProfileExport.buildBbcode(data, forumNames, forumStids)
        assertFalse(bb.contains("[有剧透]"))
        assertFalse(bb.contains("[攻略]"))
        assertTrue(bb.contains("[tid=7001]带标签的主题[/tid]"))
        assertTrue(bb.contains("[tid=7002]另一个[/tid]"))

        val html = ProfileExport.buildStandaloneHtml(data, forumNames, forumStids)
        assertFalse(html.contains("[有剧透]"))
        assertTrue(html.contains("带标签的主题"))

        val plan = ProfilePngRenderer.buildPngLayout(data, forumNames, forumStids)
        val samples = plan.details.flatMap { it.samples }
        assertTrue(samples.isNotEmpty())
        assertFalse(samples.any { it.contains("[有剧透]") || it.contains("[攻略]") })
    }

    @Test
    fun `BBCode 标题按口径原样插入 不转义方括号`() {
        val escRecords = listOf(
            ActivityRecord(ActivityKind.TOPIC, 3001, 650, "A < B & \"C\" [abcdefghijklmnopqrstuvwxyz]", 1765300000L),
        )
        val bb = ProfileExport.buildBbcode(report(escRecords), forumNames, forumStids)
        // web-vite BBCode 不转义 `[` `]`，标题原样插入（超长方括号段不当话题标签）
        assertTrue(bb.contains("A < B & \"C\" [abcdefghijklmnopqrstuvwxyz]"))
    }

    @Test
    fun `空记录 BBCode 表与明细占位文案`() {
        val bb = ProfileExport.buildBbcode(report(emptyList()), forumNames, forumStids)
        assertTrue(bb.contains("[i]（无记录）[/i]"))
        assertTrue(bb.contains("[i]（无主题记录）[/i]"))
    }

    @Test
    fun `记录内 forumName 在无外部映射时也可用于导出`() {
        val recs = listOf(
            ActivityRecord(ActivityKind.TOPIC, 4001, 999, "带版面名主题", 1765300000L, forumName = "已记录版面"),
        )
        val bb = ProfileExport.buildBbcode(report(recs), emptyMap(), emptyMap())
        assertTrue(bb.contains("已记录版面"))
        assertFalse(bb.contains("版面 999"))

        val html = ProfileExport.buildStandaloneHtml(report(recs), emptyMap(), emptyMap())
        assertTrue(html.contains("已记录版面"))
        assertFalse(html.contains("版面 999"))
    }

    // ==================== 单文件 HTML ====================

    @Test
    fun `HTML 自包含结构 内联样式 条形图 绝对链接`() {
        val html = ProfileExport.buildStandaloneHtml(report(), forumNames, forumStids)
        assertTrue(html.startsWith("<!DOCTYPE html>"))
        assertTrue(html.contains("<style>"))
        assertTrue(html.contains("bar-row"))
        assertTrue(html.contains("https://bbs.nga.cn/read.php?tid=1001"))
        assertTrue(html.contains("https://bbs.nga.cn/thread.php?fid=650"))
        assertTrue(html.contains("https://bbs.nga.cn/thread.php?stid=61285727"))
        assertTrue(html.contains("<title>用户画像分析 - 示例版面（uid 10000004）</title>"))
    }

    @Test
    fun `HTML 特殊字符转义`() {
        val escRecords = listOf(
            ActivityRecord(ActivityKind.TOPIC, 3001, 650, "A < B & \"C\" [D]", 1765300000L),
        )
        val html = ProfileExport.buildStandaloneHtml(report(escRecords), forumNames, forumStids)
        // `[D]` 作为话题标签被剥离，其余 HTML 特殊字符仍正常转义
        assertTrue(html.contains("A &lt; B &amp; &quot;C&quot;"))
        assertFalse(html.contains("[D]"))
        assertFalse(html.contains("A < B & \"C\""))
    }

    @Test
    fun `HTML 不依赖外链脚本`() {
        val html = ProfileExport.buildStandaloneHtml(report(), forumNames, forumStids)
        assertFalse(html.contains("<script"))
        assertFalse(html.contains("src=\"http"))
    }

    @Test
    fun `空记录 HTML 占位文案`() {
        val html = ProfileExport.buildStandaloneHtml(report(emptyList()), forumNames, forumStids)
        assertTrue(html.contains("（无记录）"))
        assertTrue(html.contains("（无主题记录）"))
    }

    // ==================== PNG 布局规划 ====================

    @Test
    fun `PNG 布局 前 12 个版面其余合并其他`() {
        val out = mutableListOf<ActivityRecord>()
        repeat(15) { g ->
            out += ActivityRecord(ActivityKind.TOPIC, 2000L + g, 200L + g, "版面$g 主题", 1765300000L + g)
        }
        val plan = ProfilePngRenderer.buildPngLayout(report(out), forumNames, forumStids)
        val all = plan.sections.first { it.title == "主题 + 回复的版面分布" }
        assertEquals(13, all.items.size)
        assertTrue(all.items.last().name.startsWith("其他（3 个版面）"))
        assertEquals(12, all.items.dropLast(1).size)
    }

    @Test
    fun `PNG 布局 truncated 提示进入元信息`() {
        val plan = ProfilePngRenderer.buildPngLayout(report(), forumNames, forumStids)
        assertFalse(plan.metaLines.any { it.contains("翻页上限或限流中断") })

        val truncatedPlan = ProfilePngRenderer.buildPngLayout(report(truncated = true), forumNames, forumStids)
        assertTrue(truncatedPlan.metaLines.any { it.contains("翻页上限或限流中断，结果可能不完整") })
    }

    @Test
    fun `PNG 布局 元信息用户与计数`() {
        val plan = ProfilePngRenderer.buildPngLayout(report(), forumNames, forumStids)
        assertEquals("示例版面（uid 10000004）", plan.userName)
        assertTrue(plan.metaLines.any { it == "主题 5 条 / 回复 2 条" })
        assertTrue(plan.heightPx >= ProfilePngRenderer.MIN_HEIGHT)
    }

    /**
     * 回归：布局 y 累计是「基准宽 [ProfilePngRenderer.BASE_WIDTH]」口径，画布高度必须按
     * `sx = widthPx / BASE_WIDTH` 一起放大，否则默认 1080 宽时底部被裁掉约 8%
     * （2026-12-18「PNG 导出内容不全、疑似被高度截断」）。
     */
    @Test
    fun `PNG 布局 高度随画布宽度等比放大`() {
        val base = ProfilePngRenderer.buildPngLayout(report(), forumNames, forumStids, widthPx = 1000)
        val hd = ProfilePngRenderer.buildPngLayout(report(), forumNames, forumStids, widthPx = 1080)

        assertTrue(base.heightPx >= ProfilePngRenderer.MIN_HEIGHT)
        // 1.08 倍宽 → 高度同比放大（允许 ±2px 的取整误差）
        val expected = base.heightPx * 1080.0 / 1000.0
        assertTrue(
            "1080 宽高度 ${hd.heightPx} 应约等于 $expected",
            kotlin.math.abs(hd.heightPx - expected) <= 2.0,
        )
        assertTrue(hd.heightPx > base.heightPx)
    }

    @Test
    fun `PNG 布局 大记录集高度同样按宽度放大`() {
        val data = report(bigRecords())
        val base = ProfilePngRenderer.buildPngLayout(data, forumNames, forumStids, widthPx = 1000)
        val hd = ProfilePngRenderer.buildPngLayout(data, forumNames, forumStids, widthPx = 1080)
        val expected = base.heightPx * 1080.0 / 1000.0
        assertTrue(
            "大记录集 1080 宽高度 ${hd.heightPx} 应约等于 $expected",
            kotlin.math.abs(hd.heightPx - expected) <= 2.0,
        )
    }

    @Test
    fun `PNG 布局 空记录分区与明细均为空`() {
        val plan = ProfilePngRenderer.buildPngLayout(report(emptyList()), forumNames, forumStids)
        assertTrue(plan.sections.all { it.empty })
        assertTrue(plan.details.isEmpty())
        assertTrue(plan.detailOverflowNote == null)
    }

    // ==================== 超限精简 ====================

    /** 构造超大记录集：30 个版面 × 每版 40 条主题，足以触发 BBCode 明细精简。 */
    private fun bigRecords(): List<ActivityRecord> {
        val out = mutableListOf<ActivityRecord>()
        var tid = 5000L
        repeat(30) { g ->
            val fid = 100L + g
            repeat(40) { t ->
                out += ActivityRecord(
                    ActivityKind.TOPIC, tid++, fid,
                    "超长测试标题内容一二三四五六七八九十$g-$t", 1765300000L + t,
                )
            }
            // 每版面补 1 条回复，保证三张分布表都有数据（回复 / 主题+回复表均非空）
            out += ActivityRecord(
                ActivityKind.REPLY, tid++, fid,
                "回复测试内容$g", 1765304000L + g,
            )
        }
        return out
    }

    @Test
    fun `超限 BBCode 自动精简 带注记且字节不超限`() {
        val bb = ProfileExport.buildBbcode(report(bigRecords()), forumNames, forumStids)
        assertTrue(ProfileExport.gbkByteLength(bb) <= ProfileExport.BBCODE_MAX_BYTES)
        assertTrue(bb.contains("65530"))
        assertTrue(bb.contains("[i]"))
        // 头部与三张分布表保持完整
        assertTrue(bb.contains("[quote][b]用户画像分析[/b]"))
        assertEquals(3, bb.split("[table]").size - 1)
        // 精简注记（三阶段任一文案）
        val hasNote = listOf("保留发帖最多", "每版面最多", "仅保留发帖最多", "主题明细已省略")
            .any { bb.contains(it) }
        assertTrue("应带精简注记文案", hasNote)
    }

    @Test
    fun `小报告 BBCode 不带超限注记`() {
        val bb = ProfileExport.buildBbcode(report(), forumNames, forumStids)
        assertFalse(bb.contains("65530 字节上限"))
        assertFalse(bb.contains("主题明细已省略"))
    }

    // ==================== 文件命名 ====================

    @Test
    fun `文件名 含用户名时间戳扩展名`() {
        val name = ProfileExportWriter.buildFileName(
            10000004, "示例版面", ProfileExportFormat.BBCode, 1765382460000L,
        )
        assertTrue(Regex("^画像分析-示例版面-\\d{8}_\\d{6}\\.txt$").matches(name))
    }

    @Test
    fun `文件名 非法字符替换为下划线`() {
        val dirty = ProfileExportWriter.buildFileName(
            10000004, "a/b:c?", ProfileExportFormat.HTML, 1765382460000L,
        )
        assertTrue(dirty.startsWith("画像分析-a_b_c_"))
        assertTrue(dirty.endsWith(".html"))
    }

    @Test
    fun `文件名 缺省用户名回退 uid`() {
        val name = ProfileExportWriter.buildFileName(
            10000004, null, ProfileExportFormat.PNG, 1765382460000L,
        )
        assertTrue(name.startsWith("画像分析-uid10000004-"))
        assertTrue(name.endsWith(".png"))
    }
}
