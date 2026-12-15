package com.nga.webapi.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * `comment` / `hotreply` 的列表序列化器。
 *
 * 服务端这两处是**数字键对象**（`{"0":{…},"1":{…}}`，实测 2026-12-14 `tid=35183539`），
 * 不是 JSON 数组；但类型上要当列表用，所以这里兼容三形态：
 * - `null` / 缺失 → 空列表；
 * - 数组 → 逐项解析；
 * - 数字键对象 → 按**键的数值**排序后逐项解析（保证楼中楼顺序与服务端一致，不按字典序）。
 *
 * 序列化侧固定写成数组（缓存里的 payload 只在客户端自己读，不要求跟服务端同形）。
 * 单条解析失败只丢那一条，不让整页楼层挂掉——楼中楼是附加信息，缺一条比整页打不开好。
 */
object TopicPostListSerializer : KSerializer<List<TopicPost>> {

    private val delegate: KSerializer<List<TopicPost>> by lazy { ListSerializer(TopicPost.serializer()) }

    @OptIn(ExperimentalSerializationApi::class)
    override val descriptor: SerialDescriptor get() = delegate.descriptor

    override fun serialize(encoder: Encoder, value: List<TopicPost>) = delegate.serialize(encoder, value)

    override fun deserialize(decoder: Decoder): List<TopicPost> {
        val jsonDecoder = decoder as? JsonDecoder ?: return delegate.deserialize(decoder)
        return parse(jsonDecoder.json, jsonDecoder.decodeJsonElement())
    }

    /** 数字键对象 / 数组 / null 三形态 → 列表；对外的唯一入口。 */
    fun parse(json: Json, element: JsonElement?): List<TopicPost> = when {
        element == null || element is JsonNull -> emptyList()
        element is JsonObject -> element.entries
            .sortedBy { it.key.toIntOrNull() ?: Int.MAX_VALUE }
            .mapNotNull { (_, value) -> decode(json, value) }
        element is kotlinx.serialization.json.JsonArray -> element.mapNotNull { decode(json, it) }
        else -> throw SerializationException("comment 字段既不是对象也不是数组：${element::class.simpleName}")
    }

    private fun decode(json: Json, element: JsonElement): TopicPost? =
        runCatching { json.decodeFromJsonElement(TopicPost.serializer(), element) }.getOrNull()
}
