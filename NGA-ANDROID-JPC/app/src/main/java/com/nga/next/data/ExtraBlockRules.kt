package com.nga.next.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Base64

/**
 * 额外屏蔽用户（对齐旧 App `BanUser`）：uid 为主键精确匹配；
 * [name] 只是展示快照，**不参与匹配**；[remark] 备注 / 描述，命中后随提示一起展示。
 */
@Serializable
data class ExtraBlockUser(
    val uid: Long,
    val name: String? = null,
    val remark: String? = null,
)

/**
 * 额外屏蔽关键词（对齐旧 App `BanKeyword`）：keyword 为主键；
 * 匹配前过 [normalizeBlockText] 归一化后做子串包含。
 */
@Serializable
data class ExtraBlockKeyword(val value: String)

/**
 * 额外屏蔽配置：用户 + 关键词两组，纯客户端规则，不落服务端、不调写接口。
 */
data class ExtraBlockConfig(
    val users: List<ExtraBlockUser> = emptyList(),
    val keywords: List<ExtraBlockKeyword> = emptyList(),
)

// ==================== 匹配（纯函数，JVM 可测） ====================

/**
 * 按 uid 精确命中屏蔽用户；uid <= 0（匿名 / 未登录）不命中。
 */
fun ExtraBlockConfig.userOf(uid: Long): ExtraBlockUser? {
    if (uid <= 0L) return null
    return users.firstOrNull { it.uid == uid }
}

/**
 * 按归一化后子串包含命中关键词；空关键词 / 空文本不命中。
 * 口径与 [matchesKeyword] 一致：两边都过归一化并去掉空白后比对。
 */
fun ExtraBlockConfig.keywordOf(text: String?): ExtraBlockKeyword? {
    val haystack = normalizeBlockText(text).replace(" ", "")
    if (haystack.isEmpty()) return null
    return keywords.firstOrNull {
        val kw = normalizeBlockText(it.value).replace(" ", "")
        kw.isNotEmpty() && haystack.contains(kw)
    }
}

// ==================== 摸鱼脚本 JSON 编解码 ====================

/** 脚本导出 DTO（对齐旧 App `MoyuConfigModel` / 「NGA优化摸鱼体验」脚本）。 */
@Serializable
private data class MoyuConfigDto(
    val name: String = "NGA-BBS-SCRIPT",
    val ver: String = "4.5.2",
    val timestamp: String? = null,
    @SerialName("keywords_list")
    val keywords: List<String?>? = null,
    @SerialName("ban_list")
    val banUsers: List<MoyuBanEntry>? = null,
)

/** 脚本 `ban_list` 单条：`uid` / `name` / `desc`。 */
@Serializable
private data class MoyuBanEntry(
    val uid: Long = 0L,
    val name: String? = null,
    val desc: String? = null,
)

/** 解码结果：[config] 解析出的配置；[error] 非空表示坏输入，不抛异常。 */
data class MoyuDecodeResult(
    val config: ExtraBlockConfig = ExtraBlockConfig(),
    val error: String? = null,
) {
    /** 是否解析成功（无错误文案）。 */
    val success: Boolean get() = error == null
}

/** 合并导入结果：[config] 合并后的整份配置；[addedUsers] / [addedKeywords] 为本轮新增条数。 */
data class ExtraBlockMergeResult(
    val config: ExtraBlockConfig,
    val addedUsers: Int = 0,
    val addedKeywords: Int = 0,
)

/** 宽松解析：忽略未知字段、缺失值给默认、容忍宽松写法。 */
private val moyuJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}

/** 配置导出为脚本 JSON 文本。 */
fun encodeMoyuConfig(config: ExtraBlockConfig): String {
    val dto = MoyuConfigDto(
        timestamp = java.time.Instant.now().toString(),
        keywords = config.keywords.map { it.value },
        banUsers = config.users.map {
            MoyuBanEntry(uid = it.uid, name = it.name, desc = it.remark)
        },
    )
    return moyuJson.encodeToString(MoyuConfigDto.serializer(), dto)
}

/** 配置导出为脚本 Base64（对齐旧 App 导出到剪贴板：JSON 先序列化再 Base64）。 */
fun encodeMoyuConfigBase64(config: ExtraBlockConfig): String =
    Base64.getEncoder().encodeToString(encodeMoyuConfig(config).toByteArray(Charsets.UTF_8))

/**
 * 解析脚本导入文本，兼容两种形态：
 * 1. 原始 JSON 文本（Trim 后直接解析）；
 * 2. Base64 编码的 JSON（直接解析失败再尝试 Base64 解码）。
 *
 * 忽略未知字段；坏输入不抛异常，返回带 [MoyuDecodeResult.error] 文案的空配置。
 */
fun decodeMoyuConfig(raw: String?): MoyuDecodeResult {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return MoyuDecodeResult(error = "配置内容为空")

    fromJson(text)?.let { return MoyuDecodeResult(config = it) }

    val decoded = runCatching {
        String(Base64.getDecoder().decode(text), Charsets.UTF_8)
    }.getOrNull()
    if (!decoded.isNullOrBlank()) {
        fromJson(decoded)?.let { return MoyuDecodeResult(config = it) }
    }

    return MoyuDecodeResult(error = "无法解析配置：不是有效的脚本 JSON 或 Base64")
}

/** 从 JSON 文本解析配置；非法结构返回 null（由调用方兜底成 error 文案）。 */
private fun fromJson(text: String): ExtraBlockConfig? = runCatching {
    val dto = moyuJson.decodeFromString(MoyuConfigDto.serializer(), text)
    val users = dto.banUsers.orEmpty()
        .filter { it.uid > 0L }
        .map { entry ->
            ExtraBlockUser(
                uid = entry.uid,
                name = entry.name?.trim()?.ifBlank { null },
                remark = entry.desc?.trim()?.ifBlank { null },
            )
        }
    val keywords = dto.keywords.orEmpty()
        .map { it?.trim().orEmpty() }
        .filter { it.isNotEmpty() }
        .distinctBy { normalizeBlockText(it) }
        .map { ExtraBlockKeyword(it) }
    ExtraBlockConfig(users = users, keywords = keywords)
}.getOrNull()

/**
 * 合并导入配置：按 uid / 归一化关键词去重，已有条目保留（不覆盖备注）。
 *
 * @return 合并后的整份配置 + 本轮新增用户数 / 关键词数，用于回执「已添加 N 个屏蔽词, M 个屏蔽用户」
 */
fun ExtraBlockConfig.merge(imported: ExtraBlockConfig): ExtraBlockMergeResult {
    val existingUids = users.map { it.uid }.toHashSet()
    val mergedUsers = users.toMutableList()
    var addedUsers = 0
    imported.users.forEach { user ->
        if (user.uid > 0L && existingUids.add(user.uid)) {
            mergedUsers += user
            addedUsers++
        }
    }

    val existingKws = keywords.map { normalizeBlockText(it.value).replace(" ", "") }.toHashSet()
    val mergedKws = keywords.toMutableList()
    var addedKeywords = 0
    imported.keywords.forEach { keyword ->
        val norm = normalizeBlockText(keyword.value).replace(" ", "")
        if (norm.isNotEmpty() && existingKws.add(norm)) {
            mergedKws += keyword
            addedKeywords++
        }
    }

    return ExtraBlockMergeResult(
        config = ExtraBlockConfig(users = mergedUsers, keywords = mergedKws),
        addedUsers = addedUsers,
        addedKeywords = addedKeywords,
    )
}
