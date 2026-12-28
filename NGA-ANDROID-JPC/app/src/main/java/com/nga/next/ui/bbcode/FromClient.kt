package com.nga.next.ui.bbcode

/**
 * `from_client` → 可读文案（7.10，对齐 web-vite `utils/fromClient.ts`）。
 *
 * 服务端原值是 `"8 小米 90964"` 这种「首段数字 = 客户端 type + 设备/版本」的串。直接展示
 * 原始串（旧实现 `clientText` 只去掉尾部 `/`）对用户没意义，`"101 /"` 更是纯噪音。
 *
 * 规则（与 web-vite 一致，注释里写明 Kotlin 侧原实现的行为）：
 * - type → 平台：`0`=PC、`8`=安卓、`7`=苹果、`31`=鸿蒙、`100`=特殊，其余**返回空串**（不展示）；
 * - 安卓 `^8 (.+) (\d+)$`：设备名含空格取首段为品牌；版本数字每 2 位一段（`90964` → `9.9.64`）；
 * - 苹果 `^7 (.+) ([0-9.]+)$`：品牌取逗号前，版本原样；
 * - 鸿蒙：`31` + 空白 + 版本号；
 * - 特殊：第二段含空格时取首段为品牌。
 */
object FromClient {

    private val ANDROID_RE = Regex("""^8 (.+) (\d+)$""")
    private val IOS_RE = Regex("""^7 (.+) ([0-9.]+)$""")
    private val HARMONY_RE = Regex("""^31\s+([0-9.]+)$""")

    /** 原始串 → 文案；无法映射（空串 / 未知 type / 纯数字）返回 null，调用方据此不显示。 */
    fun format(raw: String?): String? {
        val text = raw?.trim().orEmpty().removeSuffix("/").trim()
        if (text.isEmpty()) return null
        val space = text.indexOf(' ')
        val typeText = if (space > 0) text.substring(0, space) else text
        val type = typeText.toIntOrNull() ?: return null

        return when (type) {
            0 -> "PC"
            8 -> {
                val match = ANDROID_RE.find(text) ?: return "安卓"
                val device = match.groupValues[1]
                val brand = if (device.contains(' ')) device.substringBefore(' ') else null
                val version = versionOf(match.groupValues[2])
                "安卓" + (brand?.let { "($it)" } ?: "") + (version?.let { "v$it" } ?: "")
            }
            7 -> {
                val match = IOS_RE.find(text) ?: return "苹果"
                val device = match.groupValues[1]
                val brand = if (device.contains(',')) device.substringBefore(',') else null
                "苹果" + (brand?.let { "($it)" } ?: "") + "v" + match.groupValues[2]
            }
            31 -> {
                val version = HARMONY_RE.find(text)?.groupValues?.get(1)
                "鸿蒙" + (version?.let { "v$it" } ?: "")
            }
            100 -> {
                val rest = text.substringAfter(' ', "").trim()
                val brand = if (rest.contains(' ')) rest.substringBefore(' ') else null
                "特殊" + (brand?.let { "($it)" } ?: "")
            }
            else -> null
        }
    }

    /** 版本数字串 → 点分版本：两位一段、去前导零（`90964` → `9.9.64`）。非纯数字返回 null。 */
    fun versionOf(digits: String): String? {
        if (digits.isEmpty() || digits.any { !it.isDigit() }) return null
        val parts = ArrayList<String>()
        var end = digits.length
        while (end > 0) {
            val start = (end - 2).coerceAtLeast(0)
            parts.add(0, digits.substring(start, end).toInt().toString())
            end = start
        }
        return parts.joinToString(".")
    }
}
