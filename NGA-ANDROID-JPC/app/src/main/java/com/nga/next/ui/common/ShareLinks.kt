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
 * 统一在这里拼，避免三个页面各写一份字符串：
 * - 主题：`read.php?tid=`（旧 App `mi_copy_link` 同址）；
 * - 版面：`thread.php?fid=`；
 * - 用户主页：`nuke.php?func=ucp&uid=`（官方个人页）。
 *
 * 只做纯函数拼接 + 剪贴板/分享两个动作，不持有状态，方便页面直接调用。
 */
internal object ShareLinks {

    fun topicLink(tid: Long): String = "https://bbs.nga.cn/read.php?tid=$tid"

    /** 主题 BBCode：`[url=…]标题[/url]`，标题空时退化成「主题 tid」。 */
    fun topicBbCode(tid: Long, title: String): String =
        "[url=${topicLink(tid)}]${title.ifBlank { "主题 $tid" }}[/url]"

    fun forumLink(fid: Long): String = "https://bbs.nga.cn/thread.php?fid=$fid"

    fun forumBbCode(fid: Long, name: String): String =
        "[url=${forumLink(fid)}]${name.ifBlank { "版面 $fid" }}[/url]"

    fun userLink(uid: Long): String = "https://bbs.nga.cn/nuke.php?func=ucp&uid=$uid"

    fun userBbCode(uid: Long, name: String): String =
        "[url=${userLink(uid)}]${name.ifBlank { "UID:$uid" }}[/url]"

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