package com.nga.next.ui.post

import com.nga.webapi.api.PostApi

/**
 * 话题标签（旧 App `PostTopicKeyFragment` / `ON_CLICK_TOPIC_KEY`）插入标题的纯函数。
 *
 * 对齐旧 App `PostActivity.handleMessage`：点击主题标签后把标签文本插到标题最前面
 * （`etTitle.text.insert(0, text)`），因为服务端按标题前缀校验分类/标签。
 *
 * 额外防重：标题已以该标签开头时不重复叠加（连续点同一标签不会变成 `[标签][标签]…`）。
 */
fun applyTopicKeyToTitle(title: String, tag: String): String {
    val t = tag.trim()
    if (t.isEmpty()) return title
    return if (title.startsWith(t)) title else t + title
}

/**
 * 话题标签的展示文案：版面强制分类（`key.gray == true`，旧 App 锁定图标 / 新帖分类面板同口径）
 * 追加「（必选）」，其余原样展示标签名。点击回调仍传 [PostApi.TopicKey.name]，不带后缀。
 */
fun topicKeyLabel(key: PostApi.TopicKey): String = key.name + if (key.gray) "（必选）" else ""