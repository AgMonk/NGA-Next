package com.nga.next.data

/**
 * 本地屏蔽规则存取（B2.7）。
 *
 * 抽成接口只为一件事：VM / 单测不碰 MMKV（`MMKV.defaultMMKV()` 需要 Android）；
 * 生产实现见 [com.nga.next.mmkv.BlockPrefs]。纯客户端，不发服务端写接口。
 */
interface BlockStore {

    /** 当前全部规则（去重、保序）；空表返回空列表。 */
    fun rules(): List<BlockEntry>

    /** 整份替换规则列表（调用方负责去重；空表即清空）。 */
    fun replaceAll(entries: List<BlockEntry>)

    /** 默认展示方式：官方 / 额外屏蔽以及新增本地规则使用（已有本地规则保留各自 mode）。 */
    fun defaultMode(): BlockMode

    /** 写入默认展示方式。 */
    fun setDefaultMode(mode: BlockMode)
}

// ==================== 编解码（纯函数，JVM 可测） ====================

private const val FIELD_SEP = '\t'
private const val RECORD_SEP = '\n'

private fun escapeField(raw: String): String =
    raw.replace("\\", "\\\\").replace(FIELD_SEP.toString(), "\\t").replace(RECORD_SEP.toString(), "\\n")

private fun unescapeField(raw: String): String {
    val out = StringBuilder(raw.length)
    var i = 0
    while (i < raw.length) {
        val c = raw[i]
        if (c == '\\' && i + 1 < raw.length) {
            when (raw[i + 1]) {
                't' -> out.append(FIELD_SEP)
                'n' -> out.append(RECORD_SEP)
                '\\' -> out.append('\\')
                else -> {
                    out.append(c)
                    out.append(raw[i + 1])
                }
            }
            i += 2
        } else {
            out.append(c)
            i += 1
        }
    }
    return out.toString()
}

/** 规则列表编码成 TSV 文本（记录换行、字段制表）；空列表给空串。 */
fun encodeBlockEntries(entries: List<BlockEntry>): String =
    entries.joinToString(RECORD_SEP.toString()) { e ->
        listOf(
            e.type.name,
            e.mode.name,
            e.targetId.toString(),
            escapeField(e.targetName.orEmpty()),
            e.createdAt.toString(),
        ).joinToString(FIELD_SEP.toString())
    }

/** TSV 文本解码回规则列表；坏行跳过，不抛异常。 */
fun decodeBlockEntries(raw: String?): List<BlockEntry> {
    if (raw.isNullOrBlank()) return emptyList()
    val out = mutableListOf<BlockEntry>()
    raw.split(RECORD_SEP).forEach { line ->
        val parts = line.split(FIELD_SEP)
        if (parts.size < 5) return@forEach
        val type = runCatching { BlockTargetType.valueOf(unescapeField(parts[0])) }
            .getOrNull() ?: return@forEach
        val mode = BlockMode.fromKey(unescapeField(parts[1]))
        val id = parts[2].toLongOrNull() ?: 0L
        val name = unescapeField(parts[3]).ifBlank { null }
        val createdAt = parts[4].toLongOrNull() ?: 0L
        out += BlockEntry(type, id, name, mode, createdAt)
    }
    return out
}
