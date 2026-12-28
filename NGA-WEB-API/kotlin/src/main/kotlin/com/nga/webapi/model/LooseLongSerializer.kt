package com.nga.webapi.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive

/**
 * 宽容整数：NGA 同一个字段在不同接口里可能给数字、给数字串、给空串、给 null。
 *
 * 严格 `Long` 反序列化遇到 `"135266816"` 会直接抛异常，把整页楼层带崩，
 * 所以凡是「官方文档没保证类型」的整数字段（`bit` / `bit_data` 等）都走这里：
 * 认不出来就当 0，绝不抛。
 */
object LooseLongSerializer : KSerializer<Long> {

    override val descriptor =
        PrimitiveSerialDescriptor("com.nga.webapi.model.LooseLong", PrimitiveKind.LONG)

    override fun deserialize(decoder: Decoder): Long {
        val input = decoder as? JsonDecoder ?: return runCatching { decoder.decodeLong() }.getOrDefault(0)
        val element = input.decodeJsonElement()
        val text = (element as? JsonPrimitive)?.content ?: return 0
        return text.trim().toLongOrNull() ?: 0
    }

    override fun serialize(encoder: Encoder, value: Long) = encoder.encodeLong(value)
}
