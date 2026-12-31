package com.nga.webapi.model

/**
 * 声望种类名称与「发布主题声望门槛」的共享解析口径（契约见 `00-conventions.md` §9.69、`TopicListApi.md` §7）。
 *
 * - 已知种类名称兜底：`61 = N币`（人工确认）。
 * - `用户xxx(uid)的声望` 属于按 uid 派生的个人版面声望名，不入库、不缓存；展示时用 uid 查用户名按同格式拼回。
 * - `view_privilege` 的「满足以下条件可以发布主题」/「可以发布主题」段里，条件语法为：
 *   ``声望`名称(kind)`不少于门槛``；支持同段多条件（AND）、负数门槛；
 *   「大于 / 超过」门槛按 `门槛 + 1` 等同「不少于」。
 */

/** 人工确认的已知声望种类名称（作为种类名缓存兜底）。 */
val KNOWN_REPUTATION_KIND_NAMES: Map<Int, String> = mapOf(61 to "N币")

/** uid 派生个人声望名：`用户xxx(uid)的声望`。 */
private val UID_DERIVED_NAME_RE = Regex("""^用户.*\((\d+)\)的声望$""")

/** 名称末尾的 `(id)` 后缀，用于从 `` `名称(kind)` `` 中拆出 kind。 */
private val NAME_WITH_ID_RE = Regex("""^(.*)\((-?\d+)\)\s*$""")

/** 发布主题声望条件：``声望`名称(kind)`不少于门槛``。 */
private val REPUTATION_REQUIREMENT_RE =
    Regex("""`([^`]*)`\s*(不少于|不低于|大于等于|大于|超过|≥|>=)\s*(-?\d+)""")

/** 已知种类名称兜底查询（不含用户缓存）。 */
fun knownReputationKindName(kind: Int): String? = KNOWN_REPUTATION_KIND_NAMES[kind]

/** 负 kind 对应的 uid（uid 派生个人声望名）；非负或溢出返回 null。 */
fun uidDerivedReputationUid(kind: Int): Long? {
    if (kind >= 0) return null
    val value = -kind.toLong()
    return value.takeIf { it > 0L }
}

/** 判定 `kind -> name` 是否是 uid 派生个人声望名（kind<0 且名称里的 uid 等于 -kind）。 */
fun isUidDerivedReputationName(kind: Int, name: String): Boolean {
    val uid = uidDerivedReputationUid(kind) ?: return false
    val match = UID_DERIVED_NAME_RE.matchEntire(name.trim()) ?: return false
    return match.groupValues[1].toLongOrNull() == uid
}

/** 按 uid 派生格式拼接个人声望名：`用户{username}({uid})的声望`。 */
fun uidDerivedReputationName(kind: Int, username: String): String? {
    val uid = uidDerivedReputationUid(kind) ?: return null
    val name = username.trim()
    if (name.isEmpty()) return null
    return "用户$name($uid)的声望"
}

/** 发布主题所需的单条声望门槛。 */
data class ForumReputationRequirement(
    val kind: Int,
    /** 要求的最低声望值（「大于 / 超过 N」已归一为 N + 1）。 */
    val threshold: Int,
)

/** 从权限页提取出的声望门槛与顺带观察到的种类名称。 */
data class ForumReputationInfo(
    val requirements: List<ForumReputationRequirement>,
    /** 非 uid 派生的 `kind -> name`，可并入种类名缓存。 */
    val kindNames: Map<Int, String>,
)

/**
 * 解析 `view_privilege` 页面里的发布主题声望要求。
 *
 * 只读取标题包含「可以发布主题」的分段；同段多条条件全部保留（AND 关系，按出现顺序）。
 * 同时从整页所有条件里收集非派生种类名称，供种类名缓存使用。
 * 同名同门槛重复出现时按首次出现去重。
 */
fun PrivilegePage.forumReputationInfo(): ForumReputationInfo {
    val names = linkedMapOf<Int, String>()
    val requirements = mutableListOf<ForumReputationRequirement>()
    val seen = mutableSetOf<ForumReputationRequirement>()

    sections.forEach { section ->
        val matches = REPUTATION_REQUIREMENT_RE.findAll(section.body).toList()
        val isTopicSection = section.title.contains("可以发布主题")
        matches.forEach { match ->
            val parsed = parseRequirementMatch(match) ?: return@forEach
            val (kind, name, threshold) = parsed
            if (name != null && !isUidDerivedReputationName(kind, name)) {
                names.putIfAbsent(kind, name)
            }
            if (isTopicSection) {
                val req = ForumReputationRequirement(kind, threshold)
                if (seen.add(req)) requirements += req
            }
        }
    }
    return ForumReputationInfo(requirements = requirements, kindNames = names)
}

/** 从原始文本中解析发布主题声望要求（供权限页失效时演示 / 测试复用）。 */
fun parseForumReputationRequirements(sectionText: String): List<ForumReputationRequirement> {
    val result = mutableListOf<ForumReputationRequirement>()
    val seen = mutableSetOf<ForumReputationRequirement>()
    REPUTATION_REQUIREMENT_RE.findAll(sectionText).forEach { match ->
        val parsed = parseRequirementMatch(match) ?: return@forEach
        val req = ForumReputationRequirement(parsed.first, parsed.third)
        if (seen.add(req)) result += req
    }
    return result
}

/**
 * 把单条正则匹配解析为 `(kind, 名称或 null, 门槛)`。
 * 名称应形如 `脱非入欧(91)`；没有 `(id)` 后缀或 id 非法的条目无法定位种类，跳过。
 * 操作符是「大于 / 超过」时门槛 + 1。
 */
private fun parseRequirementMatch(match: MatchResult): Triple<Int, String?, Int>? {
    val rawName = match.groupValues[1].trim()
    val operator = match.groupValues[2]
    val idMatch = NAME_WITH_ID_RE.matchEntire(rawName) ?: return null
    val name = idMatch.groupValues[1].trim()
    val kind = idMatch.groupValues[2].toIntOrNull() ?: return null
    val thresholdRaw = match.groupValues[3].toIntOrNull() ?: return null
    val strict = operator == "大于" || operator == "超过"
    val threshold = if (strict) thresholdRaw + 1 else thresholdRaw
    return Triple(kind, name.ifEmpty { null }, threshold)
}
