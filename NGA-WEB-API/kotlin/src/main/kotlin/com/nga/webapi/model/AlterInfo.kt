package com.nga.webapi.model

/**
 * 楼层操作记录（`alterinfo` 的 L/U/A 段）与最后编辑（E 段）。
 *
 * 契约来源（按优先级）：官方 `NGA-OFFICIAL-JS/data/read.js` 的
 * `commonui.loadAlterInfo`（`read.js:1370-1452`）
 * > `00-conventions.md` §9.35（实测分段格式 + Kotlin 字段语义）
 * > web-vite `api/topicRead.ts` 的 `parseAlterInfo`。
 *
 * `alterinfo` 是**用制表符分隔的若干段**，每段形如 `[<类型><空格分隔的数据>]`：
 * - `E` 最后编辑：`[E<时间戳> <uid> <用户名>]`（**不计入操作记录**，单独展示「修改于 …」）；
 * - `L` 处罚：`[L<禁言天数> <版面fid> <金钱G> <扣除声望> <扣除威望×10> <理由>]`
 *   （实测 `[L6 0 0 300 20 不合适的内容]` = 禁言 6 天、扣 300 声望、扣 2 威望；fid=0 表示不限版面）；
 * - `A` 评分：`[A<声望±> <威望> <金钱G> <操作人uid> <理由>]`（**威望按原值**，不 ×10 换算，与 `L` 段不同）
 *   （实测 `[A-300 0 0 45684785 要点脸吧]` = 扣 300 声望；`data[3]` 是操作人 uid，两份参考实现都不展示）；
 * - `U` 取消处罚：`[U<声望> <威望×10> <金钱> <备注>]`（数值段口径各实现不一致，只展示备注）；
 * - 其他：`[X…]` 保留原文；无方括号的 `edit …`（旧编辑记录）忽略。
 *
 * ⚠️ 官方 `loadAlterInfo` 对 **A 段**的渲染已与服务端字段错位，不要照搬；字段语义以 §9.35 为准。
 * ⚠️ 官方 `loadAlterInfo` 的 **L 段**把第 3 个数值位当作「范围标志」（同声望版面/主题/版面）拼前缀，
 *    与 §9.35 的「金钱G」口径冲突；实测样本该位恒为 0，两者暂不可区分，本实现按 §9.35 记为金钱（见文档登记）。
 * ⚠️ 金钱服务端以「G」为单位，统一 ×10000 换算成铜币（10000 铜币 = 100 银币 = 1 金币）。
 * ⚠️ 威望服务端按 ×10 给，落地时 ÷10（`[L… 20 …]` = 2 威望）。
 */
enum class AlterLogType {
    /** `L` 段：处罚（禁言 / 扣声望 / 扣威望 / 扣金钱）。 */
    PUNISHMENT,

    /** `A` 段：评分（声望可正可负）。 */
    REWARD,

    /** `U` 段：取消处罚。 */
    CANCELED,

    /** 未识别类型（原文保留）。 */
    OTHER,
}

/** 一条操作记录。 */
data class AlterLog(
    val type: AlterLogType,
    /** `L` 段：禁言天数。 */
    val days: Int = 0,
    /** `L` 段：处罚版面 fid（0 = 不限版面，此时为 null）。 */
    val forumId: Int? = null,
    /** 声望变化：`L` 取负（扣除），`A` 为实际增减。 */
    val reputation: Int? = null,
    /** 威望变化（`L` 段服务端按 ×10 给，已 ÷10 换算并取负；`A` 段按原值，不换算）。 */
    val prestige: Double? = null,
    /** 金钱变化（铜币；服务端以「G」为单位，×10000 换算；`L` 取负）。 */
    val money: Long? = null,
    /** 理由（`L` / `A` 段，可能含空格）。 */
    val reason: String? = null,
    /** 备注（`U` 段）。 */
    val remark: String? = null,
    /** `A` 段：操作人 uid（参考实现都不展示，仅留档）。 */
    val operatorUid: Long? = null,
    /** 未识别类型的原文。 */
    val raw: String? = null,
    /**
     * 是否**已被撤销**（由后面的 `U` 段配对得出，见 [AlterInfoParser]）。
     * 撤销后不再参与楼层高亮；记录本身仍保留展示。
     */
    val canceled: Boolean = false,
)

/** 最后编辑记录（`E` 段）。 */
data class EditRecord(
    /** unix 秒。 */
    val timestamp: Long,
    /** 编辑者 uid（匿名为 0）。 */
    val uid: Long? = null,
    /** 编辑者用户名（匿名为 `#ANONYMOUS#`）。 */
    val username: String? = null,
)

/** 一个楼层的 `alterinfo` 解析结果。 */
data class AlterInfo(
    /** 最后编辑（`E` 段，多次出现取**最后一条**）。 */
    val lastEdit: EditRecord? = null,
    /** 处罚 / 取消处罚 / 评分等操作记录（保持服务端原始顺序）。 */
    val logs: List<AlterLog> = emptyList(),
)

/**
 * `alterinfo` → [AlterInfo]。
 *
 * 纯函数、无状态，便于单测。
 */
object AlterInfoParser {

    /**
     * 解析 `alterinfo` 串；空串返回空结果。
     *
     * 段以制表符或换行分隔（官方 `info.split(/\t|\n/)`）；不带方括号的
     * `edit …`（旧编辑记录）按官方口径**不计入操作记录**。
     */
    fun parse(raw: String?): AlterInfo {
        val text = raw.orEmpty()
        if (text.isBlank()) return AlterInfo()

        var lastEdit: EditRecord? = null
        val logs = ArrayList<AlterLog>()

        for (segment in text.split('\t', '\n')) {
            val seg = segment.trim()
            if (seg.isEmpty()) continue
            // 旧格式的编辑记录：官方单独拼在前面，不计入操作记录
            if (seg.startsWith("edit ", ignoreCase = true)) continue
            if (!seg.startsWith("[") || !seg.endsWith("]")) continue

            val body = seg.substring(1, seg.length - 1)
            if (body.isEmpty()) continue
            val type = body[0]
            // 类型字母之后的空格分隔数据（理由等含空格的字段在后面整段拼回）
            val data = body.substring(1).split(' ')

            when (type) {
                'E' -> {
                    val ts = data.getOrNull(0)?.trim()?.toLongOrNull() ?: continue
                    lastEdit = EditRecord(
                        timestamp = ts,
                        uid = data.getOrNull(1)?.trim()?.toLongOrNull(),
                        username = data.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() },
                    )
                }

                'L' -> logs += AlterLog(
                    type = AlterLogType.PUNISHMENT,
                    days = data.getOrNull(0)?.trim()?.toIntOrNull() ?: 0,
                    forumId = data.getOrNull(1)?.trim()?.toIntOrNull()?.takeIf { it > 0 },
                    money = data.getOrNull(2)?.trim()?.toIntOrNull()
                        ?.takeIf { it != 0 }?.let { -it * 10000L },
                    reputation = data.getOrNull(3)?.trim()?.toIntOrNull()
                        ?.takeIf { it != 0 }?.let { -it },
                    prestige = data.getOrNull(4)?.trim()?.toIntOrNull()
                        ?.takeIf { it != 0 }?.let { -it / 10.0 },
                    reason = data.drop(5).joinToString(" ").trim().takeIf { it.isNotEmpty() },
                )

                'A' -> logs += AlterLog(
                    type = AlterLogType.REWARD,
                    reputation = data.getOrNull(0)?.trim()?.toIntOrNull()?.takeIf { it != 0 },
                    // A 段的威望服务端直接给真实值（官方 `read.js:1433` 也原样输出 `$2[1]`），不 ×10 换算
                    prestige = data.getOrNull(1)?.trim()?.toIntOrNull()
                        ?.takeIf { it != 0 }?.toDouble(),
                    money = data.getOrNull(2)?.trim()?.toIntOrNull()
                        ?.takeIf { it != 0 }?.let { it * 10000L },
                    operatorUid = data.getOrNull(3)?.trim()?.toLongOrNull(),
                    reason = data.drop(4).joinToString(" ").trim().takeIf { it.isNotEmpty() },
                )

                'U' -> logs += AlterLog(
                    type = AlterLogType.CANCELED,
                    // 数值段口径各实现不一致（Kotlin 不换算 / ts-nga-local ×10000），只留备注
                    remark = data.drop(3).joinToString(" ").trim().takeIf { it.isNotEmpty() },
                )

                else -> logs += AlterLog(type = AlterLogType.OTHER, raw = seg)
            }
        }

        return AlterInfo(lastEdit = lastEdit, logs = applyCancellations(logs))
    }

    /**
     * 把 `U` 段（取消处罚）与实际被撤销的处罚/扣分记录配对。
     *
     * `U` 段**不携带被撤销记录的标识**（实测 `[U0 0 0 UB105]`：三个数值位都是 0，
     * 第 4 项是撤销事由代号），因此只能按**出现顺序**配对：每条 `U` 撤销它之前**最近一条
     * 尚未撤销**的处罚或扣分记录（LIFO）。一次 `U` 只抵消一条，多条处罚对应多条 `U` 时各撤各的。
     *
     * 判定顺序即 `alterinfo` 的书写顺序（服务端按发生时间追加），不排序、不跨段合并。
     */
    private fun applyCancellations(logs: List<AlterLog>): List<AlterLog> {
        val out = logs.toMutableList()
        val pending = ArrayList<Int>()
        out.indices.forEach { i ->
            val log = out[i]
            val isPenalty = log.type == AlterLogType.PUNISHMENT ||
                (log.type == AlterLogType.REWARD &&
                    ((log.reputation ?: 0) < 0 || (log.prestige ?: 0.0) < 0.0))
            if (isPenalty) {
                pending += i
                return@forEach
            }
            if (log.type != AlterLogType.CANCELED) return@forEach
            val idx = pending.removeLastOrNull() ?: return@forEach
            out[idx] = out[idx].copy(canceled = true)
        }
        return out
    }

    /**
     * 本楼被处罚的程度（只看**仍生效**的记录）：
     * - `L` 段（处罚）→ **2**
     * - `A` 段数值为负（扣分）→ **1**
     * - 其余（加分、取消处罚、未识别）→ 0
     *
     * 已被 `U` 段撤销的记录不参与判定，因此「处罚后撤销」的楼层不再高亮；
     * 多次处罚 + 多次撤销时按配对结果算净效果。取「最高一次」，不累计。
     */
    fun penaltyLevelOf(logs: List<AlterLog>): Int {
        var level = 0
        for (log in logs) {
            if (log.canceled) continue
            if (log.type == AlterLogType.PUNISHMENT) {
                level = 2
            } else if (level < 1 &&
                ((log.reputation ?: 0) < 0 || (log.prestige ?: 0.0) < 0.0)
            ) {
                level = 1
            }
        }
        return level
    }
}
