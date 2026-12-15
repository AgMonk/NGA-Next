package com.nga.webapi.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * NGA 的时间戳字段**不是永远**是数字。
 *
 * 实测（`read.php` 2026-12-14，tid=47389174）：某一层楼的 `postdate` 直接给了
 * `"2026-08-17 16:26"` 这样的本地时间串，其余楼层是 unix 秒。整行 decode 会因此报
 * `Failed to parse literal '"2026-08-17 16:26"' as a long`，而这个楼层就被悄悄丢掉。
 *
 * 这里的解析顺序：数字 → unix 秒；`yyyy-MM-dd HH:mm[:ss]` → 按 **Asia/Shanghai** 当作
 * 服务器本地时间换算；其余一律 0（由 [TopicPost.postdateTimestamp] 兜底）。
 */
object NgaEpochSerializer : KSerializer<Long> {

    override val descriptor =
        PrimitiveSerialDescriptor("com.nga.webapi.model.NgaEpoch", PrimitiveKind.LONG)

    private val ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    private val FORMATS = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd"),
    )

    override fun deserialize(decoder: Decoder): Long {
        val input = decoder as? JsonDecoder ?: return decoder.decodeLong()
        val text = (input.decodeJsonElement() as? JsonPrimitive)?.content ?: return 0
        text.toLongOrNull()?.let { return it }
        FORMATS.forEach { f ->
            runCatching {
                LocalDateTime.parse(text, f).atZone(ZONE).toEpochSecond()
            }.onSuccess { return it }
        }
        return 0
    }

    override fun serialize(encoder: Encoder, value: Long) = encoder.encodeLong(value)
}
