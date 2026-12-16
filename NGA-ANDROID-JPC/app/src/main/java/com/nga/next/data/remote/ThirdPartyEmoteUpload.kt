package com.nga.next.data.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * 12.11 第三方表情包上传：上传侧纯函数（JSON 生成 / 路径拼接 / thumb 优先级）。
 *
 * 结构对齐 web-vite `api/thirdPartyEmote.ts`：分类 JSON 为
 * `{name, groups:[{author,name,data:[{img,name?}]}]}`，`img` 是 NGA 附件相对路径
 * （`./mon_xxx`，基于 `img.nga.cn/attachments/`）；表情名留空时整个 `name` 键省略，
 * 避免第三方加载器把空串当表情名。
 */

/** 上传页一条已选图片：img 相对路径 + 可空表情名（留空 = 不写 name 键）。 */
data class NewEmoteUploadItem(
    val img: String,
    val name: String? = null,
)

/**
 * 附件目录（`mon_202612/12`）+ 落盘文件名 → 规范相对路径 `./mon_202612/12/xxx.jpg`。
 * 目录缺省时只保留 `./<file>`。
 */
fun emoteImgPath(dir: String, file: String): String {
    val d = dir.trim().removePrefix("./").trimEnd('/')
    val f = file.trim().removePrefix("/")
    return if (d.isEmpty()) "./$f" else "./$d/$f"
}

/**
 * 上传响应 `url`（`path/name`）拆成目录与文件名；没有 `/` 时目录为空、文件名取整段。
 * 与 web-vite 分开保存 `path` / `name` 同口径（PostApi 只回 `url = path/name`）。
 */
fun splitAttachUrl(url: String): Pair<String, String> {
    val clean = url.trim()
    val idx = clean.lastIndexOf('/')
    return if (idx < 0) "" to clean else clean.substring(0, idx) to clean.substring(idx + 1)
}

/**
 * 表情包优先使用服务端缩略图，避免第三方加载器直接拉原图。
 *
 * 顺序（与 web-vite `thirdPartyEmotePreferredImgPath` 一致）：
 * `.thumb.jpg` → `.thumb_s.jpg` → `.thumb_ss.jpg` → `.medium.jpg` → 原图。
 * [thumb] 是上传响应里的 bitmask（官方 `post.js` `getDispThumb`）；没有对应位就顺延。
 */
fun preferredEmoteImgPath(url: String, name: String, thumb: String?): String {
    val (dir, file) = splitAttachUrl(url)
    val base = emoteImgPath(dir, file.ifBlank { name })
    val t = thumb?.trim()?.toIntOrNull() ?: 0
    return when {
        t and 32 != 0 || t == 1 -> "$base.thumb.jpg"
        t and 16 != 0 || t == 2 -> "$base.thumb_s.jpg"
        t and 8 != 0 || t == 3 -> "$base.thumb_ss.jpg"
        t and 64 != 0 -> "$base.medium.jpg"
        else -> base
    }
}

/** 分类名 + 分组名 + 至少一张已上传图片才允许生成 JSON。 */
fun canBuildEmoteCategory(categoryName: String, groupName: String, readyCount: Int): Boolean =
    categoryName.isNotBlank() && groupName.isNotBlank() && readyCount > 0

/**
 * 构造分类 JSON（单分组）。结构与 gitee 仓库 `nga-common-asset/emotes` 下的分类 JSON 一致：
 * `{name, groups:[{author,name,data:[{img,name?}]}]}`；`name` 留空则省略键。
 */
fun buildEmoteCategoryJson(
    categoryName: String,
    author: String,
    groupName: String,
    items: List<NewEmoteUploadItem>,
): JsonObject {
    val data = JsonArray(items.map { it ->
        val img = JsonPrimitive(it.img.trim())
        val name = it.name?.trim()
        if (name.isNullOrEmpty()) {
            buildJsonObject { put("img", img) }
        } else {
            buildJsonObject { put("img", img); put("name", JsonPrimitive(name)) }
        }
    })
    return buildJsonObject {
        put("name", JsonPrimitive(categoryName.trim()))
        put("groups", JsonArray(listOf(
            buildJsonObject {
                put("author", JsonPrimitive(author.trim()))
                put("name", JsonPrimitive(groupName.trim()))
                put("data", data)
            },
        )))
    }
}

/** 与 web-vite `JSON.stringify(..., null, 2)` 同档：2 空格缩进、宽松解析。 */
private val emoteReplyJson = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
}

/** 分类 JSON → 可直接作为回复正文的 `[code]` 块（JSON 内外不加首尾换行）。 */
fun buildEmoteReplyBody(
    categoryName: String,
    author: String,
    groupName: String,
    items: List<NewEmoteUploadItem>,
): String {
    val json = emoteReplyJson.encodeToString(
        JsonObject.serializer(),
        buildEmoteCategoryJson(categoryName, author, groupName, items),
    )
    return "[code]$json[/code]"
}
