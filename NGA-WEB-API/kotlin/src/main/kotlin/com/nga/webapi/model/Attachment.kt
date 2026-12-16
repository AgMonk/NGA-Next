package com.nga.webapi.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 一层的附件（`__R[pid].attachs` 的一项，字段见 `TopicReadApi.md` §5 实测要点⑥）。
 *
 * 服务端原始键名与语义（实测 2026-12-10，与 `PostApi.md` 的 `prepare.attachs` 同形）：
 * - `attachurl` / `url`：相对路径（`./mon_202612/10/xxx.jpg`），基址同正文 `[img]` 的相对基址；
 * - `size`：**KB**（不是字节）；
 * - `type`：`0` 图片、其余按文件处理（字段可能是数字也可能是字符串，见 [AttachListSerializer]）；
 * - `url_utf8_org_name`：原始文件名的**混合编码**（`%XX` 字节直拼，与普通百分号编码不同）；
 * - `name`：落盘文件名（如 `-laxlQ71-dpqgK3ToS6o-4g.jpg`），删附件时要传它（`PostApi.md` §4）。
 */
@Serializable
data class AttachItem(
    /** 取图/下载地址（相对路径原样保留，交给 `NgaImageUrl.direct` 拼基址）。 */
    val url: String = "",
    /** 服务端另一套同义键（`attachurl`），[url] 为空时用它。 */
    @SerialName("attachurl") val attachUrl: String = "",
    /** 文件大小，**KB**。 */
    val size: Int = 0,
    /** `0` = 图片；其余形态按扩展名判。 */
    val type: String = "",
    val subid: Int = 0,
    /** 原始文件名（混合编码，用 [displayName] 取值）。 */
    @SerialName("url_utf8_org_name") val urlUtf8OrgName: String = "",
    /** 附件说明（发帖时填的那一栏）。 */
    @SerialName("dscp") val description: String = "",
    val path: String = "",
    /** 落盘文件名（[com.nga.webapi.api.PostApi] 删附件要传它）。 */
    val name: String = "",
    val ext: String = "",
    val thumb: String = "",
    val hash: String = "",
) {
    /** 实际地址：优先 `url`，其次 `attachurl`。 */
    val source: String get() = url.ifBlank { attachUrl }

    /** 展示名：原始文件名 → 落盘名 → 路径末段。 */
    val displayName: String
        get() = decodeOrgName(urlUtf8OrgName)
            ?: name.takeIf { it.isNotBlank() }
            ?: source.substringAfterLast('/').takeIf { it.isNotBlank() }
            ?: "附件"

    /** 能否直接内嵌成图（官方 `type=0`；个别响应只给扩展名）。 */
    val isImage: Boolean
        get() {
            if (type == "0") return true
            val byExt = ext.ifBlank { source.substringAfterLast('.', "") }
            return byExt.lowercase() in IMAGE_EXTS
        }

    companion object {
        val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")

        /**
         * `url_utf8_org_name` 解码：`%XX` 是**字节**，未编码部分是普通字符。
         *
         * 例：`%E6%88%AA%E5%9B%BE.png` → `截图.png`；混着未编码 ASCII 时逐段写字节，
         * 不做二次百分号解码（与 web-vite `decodeAttachOrgName` 同口径）。
         */
        fun decodeOrgName(raw: String?): String? {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return null
            if (!text.contains('%')) return text
            val out = java.io.ByteArrayOutputStream(text.length)
            var i = 0
            while (i < text.length) {
                if (text[i] == '%' && i + 2 < text.length) {
                    val byte = text.substring(i + 1, i + 3).toIntOrNull(16)
                    if (byte != null) {
                        out.write(byte)
                        i += 3
                        continue
                    }
                }
                val next = text.indexOf('%', i + 1)
                val end = if (next < 0) text.length else next
                out.write(text.substring(i, end).toByteArray(Charsets.UTF_8))
                i = end
            }
            return String(out.toByteArray(), Charsets.UTF_8).ifBlank { null }
        }
    }
}

/**
 * `__R[pid].attachs` 的序列化器。
 *
 * 三形态兼容（理由同 [TopicPostListSerializer]）：
 * - `null` / 缺失 / **空对象 `{}`** → 空列表（没挂附件时服务端给的就是空对象）；
 * - 数字键对象 → 按**数值键**排序；
 * - 数组 → 原序。
 *
 * 单条解析用手工取值而不是 `decodeFromJsonElement`：`size`/`type`/`subid` 实测有
 * **数字与字符串两种给法**，强类型反序列化会为这点差异整条丢掉。缺 `url` 的条目直接跳过。
 */
object AttachListSerializer : KSerializer<List<AttachItem>> {

    private val delegate: KSerializer<List<AttachItem>> by lazy { ListSerializer(AttachItem.serializer()) }

    @OptIn(ExperimentalSerializationApi::class)
    override val descriptor: SerialDescriptor get() = delegate.descriptor

    override fun serialize(encoder: Encoder, value: List<AttachItem>) = delegate.serialize(encoder, value)

    override fun deserialize(decoder: Decoder): List<AttachItem> {
        val jsonDecoder = decoder as? JsonDecoder ?: return delegate.deserialize(decoder)
        return parse(jsonDecoder.decodeJsonElement())
    }

    /** 对象 / 数组 / null 三形态 → 列表；对外的唯一入口。 */
    fun parse(element: JsonElement?): List<AttachItem> = when {
        element == null || element is JsonNull -> emptyList()
        element is JsonObject -> element.entries
            .sortedBy { it.key.toIntOrNull() ?: Int.MAX_VALUE }
            .mapNotNull { (_, value) -> item(value) }
        element is JsonArray -> element.mapNotNull { item(it) }
        else -> throw SerializationException("attachs 字段既不是对象也不是数组：${element::class.simpleName}")
    }

    private fun item(element: JsonElement): AttachItem? {
        val o = element as? JsonObject ?: return null
        val url = o.text("url") ?: o.text("attachurl") ?: return null
        return AttachItem(
            url = url,
            attachUrl = o.text("attachurl") ?: "",
            size = o.text("size")?.toIntOrNull() ?: 0,
            type = o.text("type") ?: "",
            subid = o.text("subid")?.toIntOrNull() ?: 0,
            urlUtf8OrgName = o.text("url_utf8_org_name") ?: "",
            description = o.text("dscp") ?: "",
            path = o.text("path") ?: "",
            name = o.text("name") ?: "",
            ext = o.text("ext") ?: "",
            thumb = o.text("thumb") ?: "",
            hash = o.text("hash") ?: "",
        )
    }

    /** 取标量文本：数字/字符串都吃（`JsonPrimitive.content` 对两者都给原样文本）。 */
    private fun JsonObject.text(key: String): String? =
        (this[key] as? JsonPrimitive)
            ?.takeIf { it !is JsonNull }
            ?.content
            ?.takeIf { it.isNotBlank() }
}

/**
 * 附件插入正文用的纯函数（web-vite `PostForm.vue` 的 `existingAttachTarget` / `attachSizeOptions` /
 * `insertAttachment` 同口径）：把落盘路径转成可直接贴进编辑器的相对路径 / BBCode 片段。
 *
 * 不做基址拼接——`./mon_x/…` 相对路径的基址由展示层按 `__GLOBAL._ATTACH_BASE_VIEW` 补
 * （`00-conventions.md` §9.54 附注），本层只产出正文 BBCode 里原样使用的形态。
 */
object AttachSnippet {

    /** 一个可选的缩略图尺寸后缀（官方下拉选项）。 */
    data class AttachSuffix(
        /** 直接拼在原图地址后的后缀，如 `.thumb_s.jpg`。 */
        val suffix: String,
        /** 官方下拉文案（尺寸档位）。 */
        val label: String,
    )

    /**
     * 相对路径归一：`mon_x/a.jpg` / `./mon_x/a.jpg` / `/mon_x/a.jpg` → `./mon_x/a.jpg`；
     * 缺 `url`/`attachurl` 时退回 `path/name`（落盘路径拼接）。
     */
    fun relativeUrl(item: AttachItem): String {
        val raw = item.source.ifBlank {
            listOf(item.path, item.name).filter { it.isNotBlank() }.joinToString("/")
        }
        return "./" + raw.replace(Regex("^\\.?/"), "")
    }

    /**
     * `thumb` bitmask → 可用缩略图后缀，按大图到小图排序。
     * - 64 `.medium.jpg`（640x?）；32 或旧值 1 `.thumb.jpg`（320x240）；
     *   16 或旧值 2 `.thumb_s.jpg`（130x97）；8 或旧值 3 `.thumb_ss.jpg`（60x45）；
     * - `thumb` 为 0 / 空 / 非法 → 空列表（只有原图可用）。
     */
    fun thumbSuffixes(thumb: String?): List<AttachSuffix> {
        val t = thumb?.trim()?.toIntOrNull() ?: return emptyList()
        val out = mutableListOf<AttachSuffix>()
        if (t and 64 != 0) out += AttachSuffix(".medium.jpg", "640x?")
        if (t and 32 != 0 || t == 1) out += AttachSuffix(".thumb.jpg", "320x240")
        if (t and 16 != 0 || t == 2) out += AttachSuffix(".thumb_s.jpg", "130x97")
        if (t and 8 != 0 || t == 3) out += AttachSuffix(".thumb_ss.jpg", "60x45")
        return out
    }

    /**
     * 生成可直接插入正文的 BBCode：图片 `[img]…<suffix>[/img]`，非图片 `[attach]…[/attach]`；
     * [suffix] 为空表示原图（对应下拉「完整大小」）。尺寸后缀只对图片追加，非图片忽略 [suffix]。
     */
    fun bbCode(item: AttachItem, suffix: String = ""): String {
        val url = relativeUrl(item)
        return if (item.isImage) "[img]$url${suffix}[/img]" else "[attach]$url[/attach]"
    }
}
