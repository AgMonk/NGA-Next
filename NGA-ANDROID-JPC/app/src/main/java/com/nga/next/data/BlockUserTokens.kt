package com.nga.next.data

/**
 * 屏蔽用户名单里的一个 token（App 侧展示模型）。
 *
 * 存量名单串里一个用户可能出现三种形态：
 * - 纯 UID：`12345` —— 只有 [uid]；
 * - 纯用户名：`某用户` —— 只有 [name]；
 * - 存量 `uid/用户名`：`12345/某用户` —— 两边都有（旧 App 落库口径）。
 *
 * 契约层 `BlockConfigCodec.normalizeUsers` 写回时会把 `12345/某用户` 归一成纯 UID，
 * 但读出来的历史串仍可能带用户名一段；这里只在 App 侧做解析与展示兼容，不改契约层归一规则。
 *
 * [raw] 保留原始 token 串：移出名单时按它回传，避免把解析出的 uid / name 重新拼回去，
 * 改变服务端落库口径。
 */
data class BlockUserToken(
    val raw: String,
    val uid: Long?,
    val name: String?,
) {
    /** 主标题：优先用户名，其次 UID 串，两边都拿不到时给占位文案。 */
    val title: String
        get() = name ?: uid?.toString() ?: "未知用户"

    /** 次行：用户名与 UID 都有时展示 `UID 12345`；否则为 null，UI 不渲染次行。 */
    val subtitle: String?
        get() = if (name != null && uid != null) "UID $uid" else null

    /**
     * 能否点进用户中心：只有拿到正数 UID 才可跳转。
     *
     * 纯用户名的存量 token（`某用户`）没有 UID，`UserApi` 也没有按名字查 UID 的公开契约端点，
     * 所以这类条目不跳转——UI 收到点击后提示「没有 UID，无法跳转」，而不是点了没反应。
     */
    val canOpenUserCenter: Boolean
        get() = (uid ?: 0L) > 0L
}

/**
 * 点击屏蔽用户条目后的去向（纯判定，UI 只负责按结果执行）。
 *
 * - [Direct]：token 里就有 UID，直接 `Screen.User(uid, from)`；
 * - [ByName]：只有用户名，走 `SearchApi.resolveUidByUsername` 反查后再跳（反查失败由 UI 提示）；
 * - [Unavailable]：两者都拿不到，UI 提示「没有 UID，无法跳转」，不留点了没反应的条目。
 */
sealed interface BlockUserClickTarget {
    data class Direct(val uid: Long) : BlockUserClickTarget
    data class ByName(val name: String) : BlockUserClickTarget
    data object Unavailable : BlockUserClickTarget
}

/** 按 token 现成的字段决定点击去向，不做网络请求。 */
val BlockUserToken.clickTarget: BlockUserClickTarget
    get() = when {
        canOpenUserCenter -> BlockUserClickTarget.Direct(uid!!)
        !name.isNullOrBlank() -> BlockUserClickTarget.ByName(name!!)
        else -> BlockUserClickTarget.Unavailable
    }

/**
 * 把屏蔽用户原始串（空格 / 制表 / 换行分隔）解析成 [BlockUserToken] 列表，按 [BlockUserToken.raw]
 * 去重并保持原始顺序。
 *
 * 单 token 解析规则：
 * - 含 `/` 且 `/` 左侧全是数字 → uid=左侧、name=右侧（右侧为空则 name=null）；
 * - 全数字 → uid=数字、name=null；
 * - 其余 → name=token 整体、uid=null。
 *
 * 为什么 App 侧先解一遍：存量串里的 `uid/用户名` 直接当纯文本展示看不出是谁，
 * 也没法在同时有 UID 时挂副标题；解析只服务展示与移出定位，写回仍由 VM 拼回原串。
 */
fun parseBlockUserTokens(raw: String): List<BlockUserToken> {
    val seen = LinkedHashSet<String>()
    return raw.split(' ', '\t', '\n')
        .filter { it.isNotBlank() }
        .filter { seen.add(it) }
        .map(::parseOneBlockUserToken)
}

/** 解析单个 token；分隔符之外的字符不做裁剪，原样留在 [BlockUserToken.raw]。 */
private fun parseOneBlockUserToken(token: String): BlockUserToken {
    val slash = token.indexOf('/')
    // 与契约层 `normalizeUsers` 口径一致：斜杠必须在首位之后，左侧才算 uid 段。
    if (slash > 0) {
        val uidPart = token.substring(0, slash)
        if (uidPart.all { it.isDigit() }) {
            val namePart = token.substring(slash + 1).ifBlank { null }
            return BlockUserToken(
                raw = token,
                uid = uidPart.toLongOrNull(),
                name = namePart,
            )
        }
    }
    val asUid = token.toLongOrNull()
    return if (asUid != null) {
        BlockUserToken(raw = token, uid = asUid, name = null)
    } else {
        BlockUserToken(raw = token, uid = null, name = token)
    }
}
