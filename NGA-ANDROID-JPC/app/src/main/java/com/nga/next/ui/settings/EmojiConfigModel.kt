package com.nga.next.ui.settings

import com.nga.next.data.remote.ThirdPartyEmoteCategory
import com.nga.next.ui.bbcode.Smiles
import com.nga.next.ui.image.NgaImageUrl
import com.nga.next.ui.post.SmileGroup
import com.nga.next.ui.post.ThirdPartyEmoteGroupView
import com.nga.next.ui.post.smileGroupsOf
import com.nga.next.ui.post.thirdPartyEmoteGroupsOf

/**
 * 「增强 → 表情包」配置页的纯数据模型、归并与开关逻辑（B7.5）。
 *
 * 本文件只做数据归并 / 计数 / 开关集合推演，**不持有 Android Context、不发网络请求、不读 MMKV**，
 * 方便 JVM 单测直接覆盖；第三方分组由宿主用既有仓库（`RemoteAssets.thirdPartyEmoteCategories()`）
 * 取到缓存 / 远端结果后传入，拿不到就传空表，不在此处伪造远端分组。
 */

/** 表情来源：官方内置静态表 / 第三方远端包。 */
enum class EmojiSource { OFFICIAL, THIRD_PARTY }

/** 隐藏集合里官方分组键前缀；与第三方前缀拼唯一键（对齐旧 App `GenericEmojiGroup.getUniqueName()`）。 */
private const val EMOJI_KEY_PREFIX_OFFICIAL = "official"

/** 隐藏集合里第三方分组键前缀。 */
private const val EMOJI_KEY_PREFIX_THIRD_PARTY = "thirdParty"

/**
 * 设置页一行表情包分组摘要。
 *
 * @property label 分组显示名；官方走 `SMILE_GROUP_LABELS`，第三方由分类名·组名拼成
 * @property itemCount 分组内表情条数；空分组在归并阶段已丢弃
 * @property source 来源标记，区分官方 / 第三方
 */
data class EmojiPackageSummary(
    val label: String,
    val itemCount: Int,
    val source: EmojiSource,
)

/** 官方表情分组（内置静态表 [Smiles]，纯函数归组，不发请求）。 */
fun officialEmojiGroups(): List<SmileGroup> = smileGroupsOf(Smiles.entries)

/**
 * 第三方表情分组归并（纯函数）。
 *
 * 入参是既有仓库读到的远端分类；归并口径同发帖面板（`thirdPartyEmoteGroupsOf`）：
 * 空白 `img` 条目与空分组直接丢弃，分组名取「分类名·组名」，两者都空退作者名，再空给「第三方」。
 */
fun thirdPartyEmoteGroups(categories: List<ThirdPartyEmoteCategory>): List<ThirdPartyEmoteGroupView> =
    thirdPartyEmoteGroupsOf(categories)

/**
 * 把官方 / 第三方分组汇成摘要列表；官方在前、第三方在后，顺序沿用入参顺序。
 *
 * @param official 官方分组（来自内置静态表）
 * @param thirdParty 第三方分组（来自既有仓库缓存 / 远端结果）
 */
fun summarizeEmojiPackages(
    official: List<SmileGroup>,
    thirdParty: List<ThirdPartyEmoteGroupView>,
): List<EmojiPackageSummary> {
    val out = ArrayList<EmojiPackageSummary>(official.size + thirdParty.size)
    official.mapTo(out) { EmojiPackageSummary(it.label, it.codes.size, EmojiSource.OFFICIAL) }
    thirdParty.mapTo(out) { EmojiPackageSummary(it.label, it.items.size, EmojiSource.THIRD_PARTY) }
    return out
}

/** 全部分组的表情总条数（用于摘要「共 N 个表情」）；空表返回 0。 */
fun totalEmoteCount(summaries: List<EmojiPackageSummary>): Int = summaries.sumOf { it.itemCount }

/** 摘要是否为空：无官方分组且无第三方分组。 */
fun isEmojiPackageEmpty(summaries: List<EmojiPackageSummary>): Boolean = summaries.isEmpty()

/**
 * 分组来源展示文案：官方 / 第三方。
 *
 * 单独抽成纯函数，避免 UI 层散落 `when` 分支；未知来源兜底为「第三方」不抛异常。
 */
fun emojiSourceLabel(source: EmojiSource): String = when (source) {
    EmojiSource.OFFICIAL -> "官方"
    EmojiSource.THIRD_PARTY -> "第三方"
}

/**
 * 独立页面上的一条表情分组行（已归并好展示名 / 条数 / 来源 / 隐藏集合键）。
 *
 * @property key 隐藏集合里的唯一键（见 [officialEmojiGroupKey] / [thirdPartyEmoteGroupKey]）
 * @property label 分组显示名
 * @property itemCount 分组内表情条数
 * @property source 来源标记，区分官方 / 第三方
 */
data class EmojiGroupEntry(
    val key: String,
    val label: String,
    val itemCount: Int,
    val source: EmojiSource,
)

/**
 * 独立页面上的一个表情包：旧 App `GenericEmojiPackage`（包名 + 组列表）的本端形态。
 *
 * @property label 包显示名（官方包固定「官方表情包」，第三方包固定「第三方表情包」）
 * @property groups 包内分组；空分组在归并阶段已丢弃
 */
data class EmojiPackageEntry(
    val label: String,
    val groups: List<EmojiGroupEntry>,
)

/** 官方分组在隐藏集合里的唯一键：`official_<group.key>`。 */
fun officialEmojiGroupKey(group: SmileGroup): String =
    "${EMOJI_KEY_PREFIX_OFFICIAL}_${group.key}"

/** 第三方分组在隐藏集合里的唯一键：`thirdParty_<group.label>`。 */
fun thirdPartyEmoteGroupKey(group: ThirdPartyEmoteGroupView): String =
    "${EMOJI_KEY_PREFIX_THIRD_PARTY}_${group.label}"

/** 分组是否启用：不在隐藏集合里即启用（对齐旧 App 勾选态 = 未被隐藏）。 */
fun isEmojiGroupEnabled(key: String, hiddenKeys: Set<String>): Boolean = key !in hiddenKeys

/**
 * 根据开关状态推演隐藏集合：启用 → 移出隐藏集；关闭 → 加入隐藏集。纯函数，返回新集合。
 */
fun toggleEmojiGroupHidden(key: String, enabled: Boolean, hiddenKeys: Set<String>): Set<String> {
    val next = hiddenKeys.toMutableSet()
    if (enabled) next.remove(key) else next.add(key)
    return next
}

/**
 * 一键全开：把当前列出的全部表情分组 key 从隐藏集合移除（其它未列出的键保持不动）。
 */
fun enableAllEmojiGroups(keys: Collection<String>, hiddenKeys: Set<String>): Set<String> =
    hiddenKeys - keys.toSet()

/**
 * 一键全关：把当前列出的全部表情分组 key 加入隐藏集合（其它未列出的键保持不动）。
 */
fun disableAllEmojiGroups(keys: Collection<String>, hiddenKeys: Set<String>): Set<String> =
    hiddenKeys + keys.toSet()

/** 当前列出的分组里已启用的数量（管理页顶部摘要行用）。 */
fun enabledEmojiGroupCount(keys: Collection<String>, hiddenKeys: Set<String>): Int =
    keys.count { it !in hiddenKeys }

/**
 * 把官方 / 第三方分组归成独立页面的「包 → 分组」结构：官方包在前、第三方包在后；
 * 某一侧为空就不出包（与旧 App 只列存在的包一致）。
 */
fun emojiPackageEntries(
    official: List<SmileGroup>,
    thirdParty: List<ThirdPartyEmoteGroupView>,
): List<EmojiPackageEntry> {
    val packages = ArrayList<EmojiPackageEntry>(2)
    if (official.isNotEmpty()) {
        packages += EmojiPackageEntry(
            label = "官方表情包",
            groups = official.map {
                EmojiGroupEntry(
                    key = officialEmojiGroupKey(it),
                    label = it.label,
                    itemCount = it.codes.size,
                    source = EmojiSource.OFFICIAL,
                )
            },
        )
    }
    if (thirdParty.isNotEmpty()) {
        packages += EmojiPackageEntry(
            label = "第三方表情包",
            groups = thirdParty.map {
                EmojiGroupEntry(
                    key = thirdPartyEmoteGroupKey(it),
                    label = it.label,
                    itemCount = it.items.size,
                    source = EmojiSource.THIRD_PARTY,
                )
            },
        )
    }
    return packages
}

// ============================================================================
// 预览弹窗数据（纯函数：整码查表 / 附件路径归一，不持有 Context、不碰 Compose）
// ============================================================================

/**
 * 预览弹窗里的一个表情格子。
 *
 * @property alt 无障碍 / 失败占位文案；官方用整码，第三方用表情名（缺省退回原始 img）
 * @property url 归一后的直连地址；查不到 / 空 img 为 null，由 UI 层给可辨识占位，不拼半截地址
 */
data class EmojiPreviewItem(
    val alt: String,
    val url: String?,
)

/**
 * 官方分组 → 预览格子列表（纯函数）：整码直接查 [Smiles] 静态表，不再拆 raw 二次包裹。
 * 查不到的条目 [EmojiPreviewItem.url] 为 null，UI 层占位，不丢弃整组。
 */
fun officialPreviewItems(group: SmileGroup): List<EmojiPreviewItem> =
    group.codes.map { code ->
        EmojiPreviewItem(alt = code, url = Smiles.urlOfCode(code))
    }

/**
 * 第三方分组 → 预览格子列表（纯函数）：`img` 交 [NgaImageUrl.direct] 归一为直连地址；
 * 空 / 不可归一的条目 url 为 null，UI 层占位。分组内条目在上游归并阶段已滤掉空白 img。
 */
fun thirdPartyPreviewItems(group: ThirdPartyEmoteGroupView): List<EmojiPreviewItem> =
    group.items.map { item ->
        val alt = item.name?.trim().orEmpty().ifEmpty { item.img }
        EmojiPreviewItem(alt = alt, url = NgaImageUrl.direct(item.img))
    }
