package com.nga.webapi.model

/**
 * `ucp get_block_word` 的三行配置（`00-conventions.md` §9.50 / `AccountApi.md` §6/§7）。
 *
 * 服务端把整串**原样落库**，所以这里做三件事：
 * 1. 按「`1` 标记 / 关键词行 / 名单行」切开，缺行按空处理；
 * 2. 名单归一 —— 有 UID 的只留 UID（改名不失效、少一条中文转码链路）；
 * 3. 写回时**保留**调用方没打算改的行（拉黑场景里关键词是只读的）。
 */
data class BlockConfig(
    /** 第一行版本标记，官方固定 `1`，重写时原样带回。 */
    val marker: String = "1",
    /** 第二行：屏蔽内容关键词，空格分隔。 */
    val keywords: String = "",
    /** 第三行：屏蔽用户名单，空格分隔，token 形如 `12345` 或 `某用户`。 */
    val users: String = "",
) {
    val isEmpty: Boolean get() = keywords.isBlank() && users.isBlank()

    /** 组装成可提交的三行文本；名单已归一。 */
    fun toPayload(): String =
        "$marker\n${keywords.trim()}\n${BlockConfigCodec.normalizeUsers(users)}"
}

object BlockConfigCodec {

    /**
     * 解析配置串。首行首字符不是 `1` 视为空配置（官方 `common.js:7334-7340` 同款判据）。
     * 行尾 `\r` 一并去掉（转发链路偶尔补 CRLF）。
     */
    fun parse(text: String): BlockConfig {
        if (text.isEmpty()) return BlockConfig()
        val lines = text.split('\n').map { it.trimEnd('\r') }
        if (lines.firstOrNull()?.firstOrNull() != '1') return BlockConfig()
        return BlockConfig(
            marker = lines[0],
            keywords = lines.getOrNull(1)?.trim().orEmpty(),
            users = lines.getOrNull(2)?.trim().orEmpty(),
        )
    }

    /**
     * 名单归一：`12345/某用户` 与 `12345` 都归成 `12345`，纯用户名 token 原样保留
     * （无法反查 UID 时若不保留，等于删规则），去重保持原顺序。
     */
    fun normalizeUsers(users: String): String {
        val out = LinkedHashSet<String>()
        users.split(' ', '\t', '\n').filter { it.isNotBlank() }.forEach { raw ->
            val slash = raw.indexOf('/')
            val uidPart = if (slash > 0) raw.substring(0, slash) else ""
            val token = if (uidPart.isNotEmpty() && uidPart.all { it.isDigit() }) uidPart else raw
            out += token
        }
        return out.joinToString(" ")
    }

    /**
     * 局部修改后整份写回：只替换传入的行，其余行保持 [base] 的值。
     *
     * 写入前应先 `get` 一次拿到 [base]（服务端无缓存延迟，见 §9.50 第 7 条），
     * 绝不能用本地残缺副本覆盖——那会丢掉另一行。
     */
    fun merge(
        base: BlockConfig,
        keywords: String? = null,
        users: String? = null,
    ): BlockConfig = base.copy(
        keywords = keywords ?: base.keywords,
        users = users ?: base.users,
    )
}
