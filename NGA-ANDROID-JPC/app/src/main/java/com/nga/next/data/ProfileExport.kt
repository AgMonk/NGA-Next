package com.nga.next.data

import java.nio.charset.Charset
import java.util.Locale

/**
 * 用户画像分析 —— 导出（BBCode / 单文件 HTML / PNG 共用口径，A22）。
 *
 * 逐条对应 web-vite `src/utils/profileExport.ts`：三种导出都基于同一份 [ProfileReportData]，
 * 保证内容口径一致：
 * - **BBCode**：`[quote]` 头信息 + 三张 `[table]` 版面分布表（主题 / 回复 / 合计）+ 按版面列出的主题明细，
 *   可直接贴进 NGA 帖子；服务端按 GBK 字节校验 `6~65530 byte`，超限自动精简明细段（三阶段，见 [buildBbcode]）。
 * - **HTML**：自包含单文件（内联样式 + div 条形图 + 表格 + 按版面的主题明细），离线可看；
 *   站内实体一律用官方绝对地址。
 * - **PNG**：布局规划见 [ProfilePngRenderer]，位图绘制见 `ui.profile.ProfilePngBitmap`；
 *   图表按前 [CHART_TOP_N] 个版面绘制，其余合并「其他」，完整明细走 HTML / BBCode。
 *
 * 说明：聚合口径只按所属版面，主题明细同样按版面分组（与结果页的「主题明细」标签页一致）。
 * 本文件为纯 Kotlin/JVM，不依赖 Android 框架。
 */
object ProfileExport {

    /** NGA 服务端 `post_content` 上限（GBK 字节口径，见 PostApi.md 实测补充 2026-12-12）。 */
    const val BBCODE_MAX_BYTES = 65530

    /** 图表里最多画多少个版面（其余合并为「其他」）。 */
    const val CHART_TOP_N = 12

    /** HTML 条形图取前 N 个版面（口径同 [CHART_TOP_N]）。 */
    const val HTML_TOP_N = 12

    /** 明细精简第一阶段的版面数下限：逐个移除发帖数最少的版面，减到该数为止。 */
    const val DETAIL_MIN_GROUPS = 3

    /** 官方站根地址（HTML 导出用；与 `TopicListView` 分享链接同源）。 */
    const val OFFICIAL_BASE = "https://bbs.nga.cn"

    private val GB18030: Charset = Charset.forName("GB18030")

    /**
     * 估算文本提交到服务端后的 GBK 字节数（对齐 `6~65530 byte` 校验口径）。
     *
     * 实现：按 GB18030 字符集编码后取字节数——ASCII 1 字节、CJK 2 字节；GBK 字符集外的字符
     * （emoji 等增补平面符号）在 GB18030 下编为 4 字节，与服务端「转义为 `&#N;` 实体后按 ASCII 计」
     * 的口径只是**近似**一致（web-vite `gbkSubmitBytes` 对实体字符按 7~10 字节计）。
     *
     * 注意：本函数仅用于导出前的超限精简判定；真正发送到 `post.php` 前仍须走 `encodeNotGbk`
     * 把非 GBK 字符转成实体，不能依赖这里的字节数做提交合法性结论。
     */
    fun gbkByteLength(text: String): Int = text.toByteArray(GB18030).size

    /* ==================== 链接拼装（BBCode 用标签，HTML 用官方绝对地址） ==================== */

    /** 官方用户中心绝对地址。 */
    internal fun userUrl(uid: Long): String = "$OFFICIAL_BASE/nuke.php?func=ucp&uid=$uid"

    /** 官方版面绝对地址：合集走 `stid=`，普通/个人版面（含负 fid）走 `fid=`。 */
    internal fun forumUrl(fid: Long, stid: Long? = null): String =
        if (stid != null) "$OFFICIAL_BASE/thread.php?stid=$stid"
        else "$OFFICIAL_BASE/thread.php?fid=$fid"

    /**
     * 站内版面**相对**地址（`/thread.php?fid=…`）：BBCode 导出用这种不带域名的写法
     * （2026-12-18 口径，省字节也更贴合站内贴子；正文渲染层按站内路由解析，见
     * `NgaUrlRoutes`）。HTML 导出仍走 [forumUrl] 的绝对地址，单文件离线也能点。
     */
    internal fun forumPath(fid: Long, stid: Long? = null): String =
        if (stid != null) "/thread.php?stid=$stid" else "/thread.php?fid=$fid"

    /** 官方主题绝对地址。 */
    internal fun topicUrl(tid: Long): String = "$OFFICIAL_BASE/read.php?tid=$tid"

    /** BBCode 用户链接：`[uid=]<名字>[/uid]`。 */
    private fun bbUser(uid: Long, name: String): String = "[uid=$uid]$name[/uid]"

    /** BBCode 版面链接：`[url=]<名称>[/url]`，地址取站内相对形态（[forumPath]）。 */
    private fun bbForum(fid: Long, stid: Long?, rawName: String): String {
        val name = rawName.ifBlank {
            when {
                stid != null -> "合集 $stid"
                fid != 0L -> "版面 $fid"
                else -> ""
            }
        }
        return if (fid != 0L || stid != null) "[url=${forumPath(fid, stid)}]$name[/url]" else name
    }

    /**
     * 主题标题里的话题标签（`[有剧透]` / `[攻略]` 这类中括号段，官方话题标签就拼在标题前缀）。
     *
     * 只剥**开头连续**的标签段：正文里带内容的中括号（如 `[数据]说明`）虽也可能被剥，
     * 但标题首段的中括号在实际数据里都是话题标签；若整条标题全是标签则不剥（避免标题变空）。
     */
    private val SUBJECT_TAG_PREFIX = Regex("""^(\s*\[[^\[\]]{1,24}\]\s*)+""")

    /** 导出 / 明细展示前统一去掉标题开头的话题标签（画像分析三种导出与结果页同口径）。 */
    fun stripSubjectTags(subject: String): String {
        val raw = subject.trim()
        if (raw.isEmpty()) return raw
        val stripped = raw.replace(SUBJECT_TAG_PREFIX, "").trim()
        return stripped.ifEmpty { raw }
    }

    /** BBCode 主题链接：`[tid=]<标题>[/tid]`；标题为空兜底「（无标题）」。 */
    private fun bbTopic(tid: Long, subject: String): String {
        val text = stripSubjectTags(subject).ifBlank { "（无标题）" }
        return if (tid != 0L) "[tid=$tid]$text[/tid]" else text
    }

    /** 占比文案：`12.3%`。 */
    internal fun formatPct(ratio: Double): String =
        String.format(Locale.US, "%.1f%%", ratio * 100)

    /** 目标用户展示名（不带 uid 后缀，供链接文字用）。 */
    private fun displayName(data: ProfileReportData): String =
        data.uname?.takeIf { it.isNotBlank() } ?: "uid ${data.uid}"

    /** 报告头部的元信息行（三种导出共用文案；对应 web-vite `metaLines`）。 */
    fun buildMetaLines(data: ProfileReportData): List<String> {
        val startedAt = data.createdAt
        val finishedAt = data.finishedAt
        val cost = if (startedAt > 0L && finishedAt > 0L) {
            ProfileStats.fmtDuration(finishedAt - startedAt)
        } else {
            "进行中"
        }
        val span = data.timeSpan
        return listOf(
            "时间范围：${ProfileStats.fmtTime(data.rangeStart)} ~ ${ProfileStats.fmtTime(data.rangeEnd)}",
            "查询操作：${ProfileStats.fmtMs(startedAt)} ~ ${if (finishedAt > 0L) ProfileStats.fmtMs(finishedAt) else "进行中"}（耗时 $cost）",
            "结果范围：${span?.let { "${ProfileStats.fmtTime(it.first)} ~ ${ProfileStats.fmtTime(it.last)}" } ?: "无记录"}",
            "主题 ${data.topicCount} 条 / 回复 ${data.replyCount} 条" +
                if (data.truncated) "（翻页上限或限流中断，结果可能不完整）" else "",
        )
    }

    /* ==================== 聚合结果解析（供 BBCode / HTML / PNG 复用） ==================== */

    /** 某版面的主题明细（版面名 / 合集 id 由调用方传入的映射解析后填入）。 */
    internal data class ResolvedGroup(
        val fid: Long,
        val stid: Long?,
        val name: String,
        val count: Int,
        val topics: List<ActivityRecord>,
    )

    /** 报告解析结果：三组分布 + 按版面分组的主题明细。 */
    internal data class ReportContent(
        val topicRows: List<DistributionRow>,
        val replyRows: List<DistributionRow>,
        val allRows: List<DistributionRow>,
        val groups: List<ResolvedGroup>,
    )

    /** 版面名解析：映射缺省 / 空白时回退「版面 <fid>」。 */
    private fun resolveName(names: Map<Long, String>, fid: Long): String =
        names[fid]?.takeIf { it.isNotBlank() } ?: "版面 $fid"

    /** 由报告记录解析三组分布与主题分组（聚合口径见 [ProfileStats]）。 */
    internal fun resolveReport(
        data: ProfileReportData,
        forumNames: Map<Long, String>,
        forumStids: Map<Long, Long>,
    ): ReportContent {
        // 记录内已保存分析时解析出的实际版面名；调用方传入的映射作为覆盖 / 补充。
        val recordedNames = data.records
            .filter { it.forumName.isNotBlank() }
            .associate { it.fid to it.forumName }
        val names = recordedNames + forumNames.filterValues { it.isNotBlank() }
        val buckets = ProfileStats.buildForumBuckets(data.records)
        fun rows(mode: DistributionMode): List<DistributionRow> =
            ProfileStats.distributionOf(buckets, mode) { resolveName(names, it) }
                .map { it.copy(stid = forumStids[it.fid]) }
        val groups = ProfileStats.buildForumTopicGroups(data.records).map { g ->
            ResolvedGroup(
                fid = g.fid,
                stid = forumStids[g.fid],
                name = names[g.fid]?.takeIf { it.isNotBlank() }
                    ?: g.name.takeIf { it.isNotBlank() }
                    ?: resolveName(emptyMap(), g.fid),
                count = g.count,
                topics = g.topics,
            )
        }
        return ReportContent(
            topicRows = rows(DistributionMode.TOPIC),
            replyRows = rows(DistributionMode.REPLY),
            allRows = rows(DistributionMode.ALL),
            groups = groups,
        )
    }

    /* ==================== BBCode ==================== */

    private fun bbTable(rows: List<DistributionRow>): String {
        if (rows.isEmpty()) return "[i]（无记录）[/i]"
        val head = "[tr][td]版面[/td][td]数量[/td][td]占比[/td][/tr]"
        val body = rows.joinToString("\n") { r ->
            "[tr][td]${bbForum(r.fid, r.stid, r.name)}[/td][td]${r.value}[/td][td]${formatPct(r.ratio)}[/td][/tr]"
        }
        return "[table]\n$head\n$body\n[/table]"
    }

    /** 生成「主题明细（按版面）」段落；版面被截断时组尾标注省略条数。 */
    private fun detailLines(groups: List<ResolvedGroup>, note: String?): List<String> {
        val lines = mutableListOf("[b][size=130%]主题明细（按版面）[/size][/b]")
        if (note != null) lines.add(note)
        if (groups.isEmpty()) {
            if (note == null) lines.add("[i]（无主题记录）[/i]")
            return lines
        }
        for (g in groups) {
            lines.add("[b]${bbForum(g.fid, g.stid, g.name)}（${g.count} 条）[/b]")
            lines.add("[list]")
            for (t in g.topics) {
                lines.add("[*] ${ProfileStats.fmtTime(t.time)} · ${bbTopic(t.tid, t.subject)}")
            }
            if (g.count > g.topics.size) {
                lines.add("[*] …（其余 ${g.count - g.topics.size} 条已省略）")
            }
            lines.add("[/list]")
            lines.add("")
        }
        return lines
    }

    /**
     * 生成可直接贴进 NGA 的 BBCode（用户/版面/主题均为官方站内标签，点击可跳转）。
     *
     * 服务端按 GBK 字节校验 `6~65530 byte`；超出时自动精简「主题明细」段
     * （头部与三张分布表保持完整），策略：
     * 1. 按主题数降序**逐个移除**发帖数最少的版面，直到不超限或只剩 [DETAIL_MIN_GROUPS] 个版面；
     * 2. 到 `DETAIL_MIN_GROUPS` 个版面仍超限 → 逐步限制每版面的主题条数（二分找最大可行条数）；
     * 3. 每版面 1 条仍超限 → 继续移除版面，直至完全省略明细段。
     * 精简后的输出一律带 `[i]` 注记说明，不会静默丢数据。
     */
    fun buildBbcode(
        data: ProfileReportData,
        forumNames: Map<Long, String> = emptyMap(),
        forumStids: Map<Long, Long> = emptyMap(),
    ): String {
        val content = resolveReport(data, forumNames, forumStids)

        // 头部 + 三张分布表（各精简阶段保持不变）
        val head = mutableListOf(
            "[quote][b]用户画像分析[/b]",
            "用户：${bbUser(data.uid, displayName(data))}",
        )
        head += buildMetaLines(data)
        head += listOf(
            "[/quote]",
            "",
            "[collapse=详情][quote]",
            "[b][size=130%]主题的版面分布[/size][/b]",
            bbTable(content.topicRows),
            "",
            "[b][size=130%]回复的版面分布[/size][/b]",
            bbTable(content.replyRows),
            "",
            "[b][size=130%]主题 + 回复的版面分布[/size][/b]",
            bbTable(content.allRows),
            "",
        )

        fun join(groups: List<ResolvedGroup>, note: String?): String =
            (head + detailLines(groups, note) + listOf("[/quote][/collapse]"))
                .joinToString("\n")

        fun within(groups: List<ResolvedGroup>, note: String?): Boolean =
            gbkByteLength(join(groups, note)) <= BBCODE_MAX_BYTES

        // 不超限：完整输出
        if (within(content.groups, null)) return join(content.groups, null)

        // —— 第一阶段：按主题数降序，逐个移除发帖数最少的版面 ——
        val sorted = content.groups.sortedByDescending { it.count }
        for (keep in sorted.size - 1 downTo DETAIL_MIN_GROUPS) {
            val groups = sorted.take(keep)
            val note = "[i]（内容超出 65530 字节上限，已按发帖数精简明细：保留发帖最多的 $keep 个版面）[/i]"
            if (within(groups, note)) return join(groups, note)
        }

        // —— 第二阶段：固定保留发帖最多的 3 个版面，逐步限制每版面的主题条数 ——
        // bytes 随 limit 单调递减，二分找最大可行条数（与逐步递减检查等价，避免 O(n) 次全量重算）
        val top = sorted.take(DETAIL_MIN_GROUPS)
        val maxPer = top.maxOfOrNull { it.topics.size } ?: 1
        var best: List<ResolvedGroup>? = null
        var bestNote = ""
        var lo = 1
        var hi = maxPer - 1
        while (lo <= hi) {
            val limit = (lo + hi) / 2
            val groups = top.map { it.copy(topics = it.topics.take(limit)) }
            val note = "[i]（内容超出 65530 字节上限，已精简明细：保留发帖最多的 ${top.size} 个版面、每版面最多 $limit 条）[/i]"
            if (within(groups, note)) {
                best = groups
                bestNote = note
                lo = limit + 1
            } else {
                hi = limit - 1
            }
        }
        best?.let { return join(it, bestNote) }

        // —— 兜底：每版面 1 条仍超限 → 继续移除版面，直至完全省略明细 ——
        for (keep in top.size - 1 downTo 1) {
            val groups = sorted.take(keep).map { it.copy(topics = it.topics.take(1)) }
            val note = "[i]（内容超出 65530 字节上限，已精简明细：仅保留发帖最多的 $keep 个版面、各 1 条）[/i]"
            if (within(groups, note)) return join(groups, note)
        }
        return join(
            emptyList(),
            "[i]（内容超出 65530 字节上限，主题明细已省略；完整明细请用单文件 HTML 导出）[/i]",
        )
    }

    /* ==================== 单文件 HTML ==================== */

    /** HTML 转义：`& < > "`（口径同 web-vite `esc`）。 */
    internal fun escapeHtml(s: String): String =
        s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")

    /** 版面名 HTML：可点击时为官方绝对地址，汇总行（fid=0）为纯文本。 */
    private fun htmlForum(fid: Long, stid: Long?, name: String): String {
        if (fid == 0L && stid == null) return escapeHtml(name)
        return "<a class=\"lnk\" href=\"${forumUrl(fid, stid)}\" target=\"_blank\" rel=\"noopener\">${escapeHtml(name)}</a>"
    }

    /** 主题标题 HTML：有 tid 时链到官方主题页。 */
    private fun htmlTopic(tid: Long, subject: String): String {
        val text = escapeHtml(stripSubjectTags(subject).ifBlank { "（无标题）" })
        return if (tid != 0L) {
            "<a class=\"lnk\" href=\"${topicUrl(tid)}\" target=\"_blank\" rel=\"noopener\">$text</a>"
        } else {
            text
        }
    }

    private fun htmlBars(rows: List<DistributionRow>): String {
        val items = ProfileStats.topWithOther(rows, HTML_TOP_N)
        if (items.isEmpty()) return "<p class=\"empty\">（无记录）</p>"
        val max = items.maxOf { it.value }.coerceAtLeast(1)
        return items.joinToString("\n") { r ->
            val w = String.format(Locale.US, "%.2f", r.value.toDouble() / max * 100)
            "<div class=\"bar-row\">\n" +
                "  <span class=\"bar-label\" title=\"${escapeHtml(r.name)}\">${htmlForum(r.fid, r.stid, r.name)}</span>\n" +
                "  <span class=\"bar-track\"><span class=\"bar-fill\" style=\"width:$w%\"></span></span>\n" +
                "  <span class=\"bar-value\">${r.value}<em>${formatPct(r.ratio)}</em></span>\n" +
                "</div>"
        }
    }

    /** 生成自包含的单文件 HTML 报告（站内实体一律用官方绝对地址，可直接点击跳转）。 */
    fun buildStandaloneHtml(
        data: ProfileReportData,
        forumNames: Map<Long, String> = emptyMap(),
        forumStids: Map<Long, Long> = emptyMap(),
    ): String {
        val content = resolveReport(data, forumNames, forumStids)
        val meta = buildMetaLines(data).joinToString("") { "<li>${escapeHtml(it)}</li>" }
        val topicDetails = if (content.groups.isEmpty()) {
            "<p class=\"empty\">（无主题记录）</p>"
        } else {
            content.groups.joinToString("\n") { g ->
                "<div class=\"detail-group\"><h3>${htmlForum(g.fid, g.stid, g.name)} " +
                    "<span class=\"detail-count\">${g.count} 条</span></h3>\n" +
                    "<table class=\"tbl detail-table\">\n" +
                    "<thead><tr><th class=\"col-time\">时间</th><th>主题</th></tr></thead>\n" +
                    "<tbody>\n" +
                    g.topics.joinToString("\n") { t ->
                        "<tr><td class=\"col-time\">${escapeHtml(ProfileStats.fmtTime(t.time))}</td>" +
                            "<td>${htmlTopic(t.tid, t.subject)}</td></tr>"
                    } +
                    "\n</tbody>\n</table>\n</div>"
            }
        }
        val userName = data.uname?.takeIf { it.isNotBlank() }?.let { "$it（uid ${data.uid}）" } ?: "uid ${data.uid}"
        val now = ProfileStats.fmtMs(System.currentTimeMillis())

        return """<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8" />
<meta name="viewport" content="width=device-width, initial-scale=1" />
<title>用户画像分析 - ${escapeHtml(userName)}</title>
<style>
  :root { color-scheme: light; }
  body { margin: 0; padding: 24px; background: #f5f6f8; color: #23272f;
    font-family: "Microsoft YaHei", "PingFang SC", "Segoe UI", system-ui, sans-serif; font-size: 14px; }
  .wrap { max-width: 900px; margin: 0 auto; }
  h1 { font-size: 22px; margin: 0 0 8px; }
  h2 { font-size: 16px; margin: 24px 0 10px; padding-left: 8px; border-left: 4px solid #4080ff; }
  .lnk { color: #2f6fe0; text-decoration: none; }
  .lnk:hover { text-decoration: underline; }
  .meta { background: #fff; border-radius: 8px; padding: 12px 16px; margin: 0 0 8px; list-style: none;
    box-shadow: 0 1px 3px rgba(0,0,0,.06); }
  .meta li { line-height: 1.9; color: #4b5563; }
  .card { background: #fff; border-radius: 8px; padding: 14px 16px; box-shadow: 0 1px 3px rgba(0,0,0,.06); }
  .bar-row { display: flex; align-items: center; gap: 10px; padding: 3px 0; }
  .bar-label { flex: 0 0 180px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .bar-track { flex: 1 1 auto; height: 14px; background: #eef1f5; border-radius: 7px; overflow: hidden; }
  .bar-fill { display: block; height: 100%; background: linear-gradient(90deg, #6aa8ff, #4080ff); border-radius: 7px; }
  .bar-value { flex: 0 0 96px; text-align: right; font-variant-numeric: tabular-nums; }
  .bar-value em { font-style: normal; color: #8a94a6; margin-left: 6px; font-size: 12px; }
  .tbl { width: 100%; border-collapse: collapse; margin-top: 10px; }
  .tbl th, .tbl td { padding: 6px 8px; border-bottom: 1px solid #eef1f5; text-align: left; }
  .tbl th { color: #6b7280; font-weight: 600; background: #fafbfc; }
  /* 主题明细：时间列固定宽度（略宽于 "YYYY-MM-DD HH:mm" ≈118px）并左对齐，主题列吃掉剩余宽度 */
  .detail-table { table-layout: fixed; }
  .detail-table .col-time { width: 132px; white-space: nowrap; }
  .detail-table td:last-child { overflow-wrap: anywhere; }
  .detail-group { margin-top: 14px; }
  .detail-group h3 { font-size: 14px; margin: 0 0 6px; color: #2f6fe0; }
  .detail-count { font-weight: 400; color: #8a94a6; font-size: 12px; margin-left: 6px; }
  .empty { color: #9aa4b2; }
  .foot { margin: 20px 0 0; color: #9aa4b2; font-size: 12px; }
</style>
</head>
<body>
<div class="wrap">
  <h1>用户画像分析 · <a class="lnk" href="${userUrl(data.uid)}" target="_blank" rel="noopener">${escapeHtml(displayName(data))}</a></h1>
  <ul class="meta">
    $meta
  </ul>

  <h2>主题的版面分布</h2>
  <div class="card">
    ${htmlBars(content.topicRows)}
  </div>

  <h2>回复的版面分布</h2>
  <div class="card">
    ${htmlBars(content.replyRows)}
  </div>

  <h2>主题 + 回复的版面分布</h2>
  <div class="card">
    ${htmlBars(content.allRows)}
  </div>

  <h2>主题明细（按版面）</h2>
  <div class="card">
    $topicDetails
  </div>

  <p class="foot">由 NGA-Next 用户画像分析导出 · 生成于 ${escapeHtml(now)}</p>
</div>
</body>
</html>"""
    }
}
