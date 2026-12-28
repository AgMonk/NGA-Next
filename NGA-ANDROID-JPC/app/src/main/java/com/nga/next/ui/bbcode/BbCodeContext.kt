package com.nga.next.ui.bbcode

import com.nga.webapi.model.AttachItem

/**
 * 正文渲染的宿主能力注入（6.2 / 6.8 / 6.13）。
 *
 * 为什么单独一个类：`BbCodeContent` 原来只有 `onOpenTid` / `onOpenUrl` 两个回调，要再加
 * 「楼层 / 用户 / 版面 / 按用户名找人」四个参数会一路糊到所有内部递归里去。收敛成 context
 * 之后，新增跳转类型只改这里 + `BbCodeLinks`，渲染层签名不变。
 *
 * 回调为空 = 宿主不支持这种跳转：此时链接**不挂点击注解**（渲染成普通主题色文本），
 * 避免出现「点了没反应」的死链。
 */
data class BbCodeContext(
    /** 外链 / 裸链接：交给宿主决定内置浏览器还是外部浏览器。 */
    val onOpenUrl: ((String) -> Unit)? = null,
    /** `[tid=…]`：打开另一个主题。 */
    val onOpenTopic: ((Long) -> Unit)? = null,
    /** `[pid=…]` / 引用头：定位楼层。第二个参数是跨帖引用自带的 tid（可能没有）。 */
    val onOpenFloor: ((pid: Long, tid: Long?) -> Unit)? = null,
    /** `[uid=…]`：打开用户中心。 */
    val onOpenUser: ((Long) -> Unit)? = null,
    /**
     * `[pid=…]` 尾部的「+」按钮：查看该回复正文（速览），不跳页。
     *
     * 与 [onOpenFloor] 的区别：点楼层文本是定位/跳转，点「+」是旁路弹窗速览；宿主没给
     * 回调时不渲染这个按钮（渲染层不自己弹弹窗）。
     */
    val onPidPlus: ((pid: Long) -> Unit)? = null,
    /** `[@用户名]` / `[at=用户名]`：按用户名找人（11.6 用户名 → uid 解析）。 */
    val onOpenUserByName: ((String) -> Unit)? = null,
    /** `[fid=…]`：打开版面。 */
    val onOpenForum: ((Long) -> Unit)? = null,
    /**
     * 本楼附件表（`__R[pid].attachs`），用于还原 `[attach]落盘名[/attach]`。
     * 单楼私有数据，所以由每个楼层自己 copy 进来，不要挂在宿主级 context 上。
     */
    val attaches: List<AttachItem> = emptyList(),
    /** `[album]` 相册：把整组图片交给宿主的查看器（列表是**原始地址**，归一由宿主做）。 */
    val onOpenAlbum: ((List<String>) -> Unit)? = null,
    /**
     * 骰子种子元数据：作者 ID（默认 0；三者皆 0 时骰子降级显示，不崩）。
     * 种子口径 = authorId + topicId + postId（与旧 App `DiceUtils` 一致）。
     */
    val authorId: Long = 0L,
    /** 骰子种子元数据：主题 ID。 */
    val topicId: Long = 0L,
    /** 骰子种子元数据：楼层 / 回复 ID。 */
    val postId: Long = 0L,
) {
    companion object {
        val None = BbCodeContext()
    }
}
