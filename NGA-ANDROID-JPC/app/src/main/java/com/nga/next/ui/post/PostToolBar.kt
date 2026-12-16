package com.nga.next.ui.post

/**
 * 发帖 / 回复 / 编辑编辑器底部工具条的纯逻辑（不依赖 Android / Compose，JVM 可单测）。
 *
 * 对齐旧 App `PostActivity.kt:120-125` 的 `bottomToolFragments`：
 * 表情（[PostToolId.Emoji]）→ 代码（[PostToolId.Code]）→ 图片附件（[PostToolId.Attachment]）
 * → 分类（[PostToolId.Category]），顺序固定。
 *
 * 旧 App 四个按钮 prepare 完成后常驻；本端按宿主槽位可用性挂出（附件 / 分类槽位都没有时
 * 不占按钮位），可见性口径与既有 Compose 行为保持一致，不回退。
 */

/** 底部工具按钮标识；[label] 同时用于无障碍描述与面板标签。 */
enum class PostToolId(val label: String) {
    /** 表情面板（旧 App `PostEmojiFragment` / `ic_emoji_24`）。 */
    Emoji("表情"),

    /** BBS 代码面板（旧 App `PostBbsCodeFragment` / `ic_code_24`）。 */
    Code("代码"),

    /** 图片 / 附件面板（旧 App `PostAttachmentFragment` / `ic_image_24`）。 */
    Attachment("附件"),

    /** 话题标签 / 主题分类面板（旧 App `PostTopicKeyFragment` / `ic_topic_key_24`）。 */
    Category("话题标签"),
}

/** 一个工具按钮：标识 + 展示名。 */
data class PostToolItem(
    val id: PostToolId,
    val label: String,
)

/**
 * 计算可见工具按钮清单（纯函数，保序）。
 *
 * @param attachmentAvailable 附件槽位是否存在（上方附件区或底部附件面板任一即算）
 * @param categoryAvailable 分类槽位是否存在（分类下拉或底部分类面板任一即算）
 */
fun postToolBarItems(
    attachmentAvailable: Boolean,
    categoryAvailable: Boolean,
): List<PostToolItem> = buildList {
    add(PostToolItem(PostToolId.Emoji, PostToolId.Emoji.label))
    add(PostToolItem(PostToolId.Code, PostToolId.Code.label))
    if (attachmentAvailable) {
        add(PostToolItem(PostToolId.Attachment, PostToolId.Attachment.label))
    }
    if (categoryAvailable) {
        add(PostToolItem(PostToolId.Category, PostToolId.Category.label))
    }
}

/**
 * 底部面板展开 / 选中状态（纯数据；组件内部状态，回调用宿主席位）。
 *
 * @param visible 面板是否展开；收起不占布局，稿纸内容不被遮挡
 * @param selectedIndex 当前选中页在工具清单里的下标；收起时保留，再次展开回到上次页
 */
data class PostToolPanelState(
    val visible: Boolean,
    val selectedIndex: Int,
) {
    companion object {
        /** 初始态：收起，默认落到第一页。 */
        val Collapsed = PostToolPanelState(visible = false, selectedIndex = 0)
    }
}

/**
 * 点按工具按钮后的状态转移（纯函数，对齐旧 App `onTabSelected` / `onTabReselected`）：
 * 选中即展开面板并切到该页；**重复点当前页保持展开，不折叠**——折叠只走工具条右侧的
 * 收起按钮（旧 App `iv_down`），避免点表情翻页时面板被误收。
 */
fun PostToolPanelState.onToolTapped(index: Int): PostToolPanelState =
    copy(visible = true, selectedIndex = index)

/** 收起面板（保留当前选中页，再次展开回到上次页）。 */
fun PostToolPanelState.collapse(): PostToolPanelState = copy(visible = false)
