package com.nga.next.ui.common

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast

/**
 * 分享 / 复制用的站内链接与 BBCode 片段（2026-12-15 用户口径：右上角「更多」按所在页面
 * 提供「复制 BBCode」「复制官方链接」，外加系统分享）。
 *
 * 统一在这里拼，避免各页面各写一份字符串：
 * - 主题：`read.php?tid=`，BBCode 用 id 标签 `[tid=…]标题[/tid]`；
 * - 用户主页：`nuke.php?func=ucp&uid=`，BBCode 用 `[uid=…]用户名[/uid]`；
 * - 版面：`thread.php?fid=`，BBCode 只能用 `[url=…]`（官方 APP 不支持 `[fid=]` 标签）；
 * - 合集：`thread.php?stid=`，BBCode 同样只能用 `[url=…]`（不支持 `[stid=]` 标签）；
 * - 楼层：`read.php?tid=&page=&pid=`，BBCode 优先 `[pid=…]回复[/pid]`，pid 缺失用 `[uid=…]回复[/uid]` 兜底。
 *
 * 只做纯函数拼接 + 剪贴板/分享两个动作，不持有状态，方便页面直接调用。
 */
internal object ShareLinks {

    // ---- 主题（回复列表 / 正文页）----

    fun topicLink(tid: Long): String = "https://bbs.nga.cn/read.php?tid=$tid"

    /** 主题 BBCode：`[tid=<tid>]<标题>[/tid]`，标题空时退化成「主题 <tid>」。 */
    fun topicBbCode(tid: Long, title: String): String =
        "[tid=$tid]${title.ifBlank { "主题 $tid" }}[/tid]"

    // ---- 用户中心 ----

    fun userLink(uid: Long): String = "https://bbs.nga.cn/nuke.php?func=ucp&uid=$uid"

    /** 用户 BBCode：`[uid=<uid>]<用户名>[/uid]`，用户名空时退化成「UID:<uid>」。 */
    fun userBbCode(uid: Long, name: String): String =
        "[uid=$uid]${name.ifBlank { "UID:$uid" }}[/uid]"

    // ---- 版面列表 ----

    fun forumLink(fid: Long): String = "https://bbs.nga.cn/thread.php?fid=$fid"

    /**
     * 版面 BBCode：只能用 `[url=<版面链接>]<版面名>[/url]`（官方 APP 不支持 `[fid=]` 标签
     * 形式引用版面）；名字空时退化成「版面 <fid>」。
     */
    fun forumBbCode(fid: Long, name: String): String =
        "[url=${forumLink(fid)}]${name.ifBlank { "版面 $fid" }}[/url]"

    // ---- 合集列表 ----

    fun collectionLink(stid: Long): String = "https://bbs.nga.cn/thread.php?stid=$stid"

    /**
     * 合集 BBCode：只能用 `[url=<合集链接>]<合集名>[/url]`（官方 APP 不支持 `[stid=]` 标签
     * 形式引用合集）；名字空时退化成「合集 <stid>」。
     */
    fun collectionBbCode(stid: Long, name: String): String =
        "[url=${collectionLink(stid)}]${name.ifBlank { "合集 $stid" }}[/url]"

    // ---- 楼层 ----

    /**
     * 楼层链接：`read.php?tid=<tid>&page=<page>&pid=<pid>`。
     * `page<=0` 时不带 `&page=`，`pid<=0` 时不带 `&pid=`；两者都缺省时退化成 `read.php?tid=<tid>`。
     */
    fun floorLink(tid: Long, pid: Long, page: Long): String {
        val base = "https://bbs.nga.cn/read.php?tid=$tid"
        val parts = mutableListOf<String>()
        if (page > 0) parts += "page=$page"
        if (pid > 0) parts += "pid=$pid"
        return if (parts.isEmpty()) base else parts.joinToString(separator = "&", prefix = "$base&")
    }

    /**
     * 楼层 BBCode：
     * - `pid>0`：`[pid=<pid>]回复[/pid] [b]Re:<标题>[/b]`，标题空则只用前半段；
     * - `pid<=0`：用 uid 兜底 `[uid=<uid>]回复[/uid] [b]Re:<标题>[/b]`；
     * - `uid<=0`：只剩 `[b]Re:<标题>[/b]`；标题与兜底都空时结果为空串。
     */
    fun floorBbCode(pid: Long, uid: Long, title: String): String {
        val head = when {
            pid > 0 -> "[pid=$pid]回复[/pid]"
            uid > 0 -> "[uid=$uid]回复[/uid]"
            else -> ""
        }
        val body = if (title.isBlank()) "" else "[b]Re:$title[/b]"
        return when {
            head.isEmpty() -> body
            body.isEmpty() -> head
            else -> "$head $body"
        }
    }

    /** 写入剪贴板并轻提示（与正文页楼层复制同一套系统 `ClipboardManager` 写法）。 */
    fun copy(context: Context, text: String, tip: String = "已复制") {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("NGA-Next", text))
        Toast.makeText(context, tip, Toast.LENGTH_SHORT).show()
    }

    /** 拉起系统分享面板（纯文本），chooser 标题按页面给。 */
    fun share(context: Context, text: String, chooserTitle: String = "分享") {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    }
}
