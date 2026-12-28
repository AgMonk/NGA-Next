package com.nga.next.ui.common

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import com.nga.next.data.SubjectTags
import com.nga.next.ui.image.NgaImageUrl

/**
 * 复制用的站内链接与 BBCode 片段（2026-12-16 用户口径：右上角「更多」只提供
 * 「复制 BBCode」「复制官方链接」，不再吊起系统分享面板）。
 *
 * 统一在这里拼，避免各页面各写一份字符串：
 * - 主题：`read.php?tid=`，BBCode 用 id 标签 `[tid=…]标题[/tid]`；
 * - 用户主页：`nuke.php?func=ucp&uid=`，BBCode 用 `[uid=…]用户名[/uid]`；
 * - 版面：`thread.php?fid=`，BBCode 只能用 `[url=…]`（官方 APP 不支持 `[fid=]` 标签）；
 * - 合集：`thread.php?stid=`，BBCode 同样只能用 `[url=…]`（不支持 `[stid=]` 标签）；
 * - 楼层：`read.php?pid=`，BBCode `[pid=…]<用户名> 在 <主题标题> 的回复 <pid>[/pid]`
     *   （2026-12-16 对齐 00-conventions §9.61）；主楼服务端 `pid=0`（`read.php` 实测主楼
     *   `__R.pid=0`），此时退回到主题形态：链接 `read.php?tid=`、BBCode `[tid=]<标题>[/tid]`，
     *   避免真机出现 `read.php?pid=0` / `[pid=0]` 的坏链接。
 *
 * 只做纯函数拼接 + 剪贴板复制动作，不持有状态，方便页面直接调用。
 *
 * 所有会渲染为链接的 BBCode 标签内文案（标题 / 用户名 / 版面名等）统一先剥开头 `[***]`
 * 话题标签（[SubjectTags.strip]），避免 `[有剧透]` 这类标签段被 BBCode 解析器当成标签、
 * 破坏链接渲染；口径与画像分析导出 `ProfileExport.stripSubjectTags` 一致。
 */
internal object ShareLinks {

    // ---- 主题（回复列表 / 正文页）----

    fun topicLink(tid: Long): String = "https://bbs.nga.cn/read.php?tid=$tid"

    /** 主题 BBCode：`[tid=<tid>]<标题>[/tid]`，标题空时退化成「主题 <tid>」。 */
    fun topicBbCode(tid: Long, title: String): String =
        "[tid=$tid]${SubjectTags.strip(title).ifBlank { "主题" }}[/tid]"

    // ---- 用户中心 ----

    fun userLink(uid: Long): String = "https://bbs.nga.cn/nuke.php?func=ucp&uid=$uid"

    /** 用户 BBCode：`[uid=<uid>]<用户名>[/uid]`，用户名空时退化成「UID:<uid>」。 */
    fun userBbCode(uid: Long, name: String): String =
        "[uid=$uid]${SubjectTags.strip(name).ifBlank { "UID:$uid" }}[/uid]"

    // ---- 版面列表 ----

    fun forumLink(fid: Long): String = "https://bbs.nga.cn/thread.php?fid=$fid"

    /**
     * 版面 BBCode：只能用 `[url=<版面链接>]<版面名>[/url]`（官方 APP 不支持 `[fid=]` 标签
     * 形式引用版面）；名字空时退化成「版面 <fid>」。
     */
    fun forumBbCode(fid: Long, name: String): String =
        "[url=${forumLink(fid)}]${SubjectTags.strip(name).ifBlank { "版面 $fid" }}[/url]"

    // ---- 合集列表 ----

    fun collectionLink(stid: Long): String = "https://bbs.nga.cn/thread.php?stid=$stid"

    /**
     * 合集 BBCode：只能用 `[url=<合集链接>]<合集名>[/url]`（官方 APP 不支持 `[stid=]` 标签
     * 形式引用合集）；名字空时退化成「合集 <stid>」。
     */
    fun collectionBbCode(stid: Long, name: String): String =
        "[url=${collectionLink(stid)}]${SubjectTags.strip(name).ifBlank { "合集 $stid" }}[/url]"

    // ---- 楼层 ----

    /**
     * 楼层链接（00-conventions §9.61）：`read.php?pid=<pid>`。
     * 可见楼层必有 pid，不再带 tid/page，也不存在 pid 缺省回退。
     */
    fun floorLink(pid: Long, tid: Long = 0): String =
        if (pid > 0) "https://bbs.nga.cn/read.php?pid=$pid"
        else if (tid > 0) "https://bbs.nga.cn/read.php?tid=$tid"
        else "https://bbs.nga.cn/read.php?pid=$pid"

    /**
     * 楼层 BBCode（00-conventions §9.61）：
     * `[pid=<pid>]<用户名> 在 <主题标题> 的回复 <pid>[/pid]`。
     * 用户名为空时退化成 `UID:<uid>`；标题为空时退化成 `主题 <tid>`。
     */
    fun floorBbCode(tid: Long, pid: Long, uid: Long, name: String, title: String): String {
        // 主楼 pid=0（read.php __R.pid=0）：不输出 [pid=0]，回退成主题的 [tid=] 标签。
        if (pid <= 0) return topicBbCode(tid, title)
        val user = SubjectTags.strip(name).ifBlank { "UID:$uid" }
        val topic = SubjectTags.strip(title).ifBlank { "主题" }
        return "[pid=$pid]$user 在 $topic 的回复 $pid[/pid]"
    }

    /**
     * 图片 BBCode：`[img]<地址>[/img]`。
     *
     * 地址先经 [NgaImageUrl.bbCodeRelative] 归一：站内附件转相对路径 `./...`（相对 `attachments/`），
     * 外站绝对地址原样保留；**不剔除缩略图后缀**（去后缀是「保存原图」的口径，见保存流程）。
     */
    fun imageBbCode(url: String?): String = "[img]${NgaImageUrl.bbCodeRelative(url)}[/img]"

    /** 写入剪贴板并轻提示（与正文页楼层复制同一套系统 `ClipboardManager` 写法）。 */
    fun copy(context: Context, text: String, tip: String = "已复制") {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("NGA-Next", text))
        Toast.makeText(context, tip, Toast.LENGTH_SHORT).show()
    }
}
