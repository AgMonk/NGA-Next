package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.JsLiteral
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.requireOk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * 头像上传 / 设置 / 删除（用户中心「编辑头像」，契约 `ResourceApi.md` §10 / §12、`UserApi.md` §7 / §8）。
 *
 * 完整两步闭环（`ResourceApi.md` §12 实测 9.12）：
 * 1. [editInfo] 取当前头像列表 + `checksum` + 动态 `uploadBase`；
 * 2. [uploadAvatar] 把「保留项（`keep` 小写）+ 新图 dataURL」一起 `x-www-form-urlencoded`
 *    提交到图床 `uploadBase`，拿到 `data.url`（多头像时是 `|` 分隔列表）；
 * 3. [setAvatar] 把上一步的 `url` 持久化；`avatar=""` 即清空全部头像。
 *
 * 注意：
 * - 请求按 web-vite `api/avatar.ts` 对齐：`editInfo` 带 `__output=3&__inchst=UTF8`，
 *   `upload` 表单带 `__output=1` 且查询串拼 `func=upload&avatar=1&uid=&lite=js&checksum=`，
 *   `setAvatar` 查询串带 `__output=3&__inchst=UTF8`；
 * - 保留项字段值必须是**小写** `keep`，大写 `KEEP` 会被服务端当非法 dataURL 解析，报 `error_code=6`；
 * - 图床响应是裸单引号 JS 字面量（键无引号、值单引号），用 [JsLiteral] 解析。
 */
class AvatarApi(private val client: NgaClient) {

    /**
     * 头像编辑上下文。
     *
     * @param avatars 当前头像地址（按 `|` 拆好，保留原 token 列表，不过度改写变体地址）
     * @param checksum 上传校验码（来自编辑信息 `data[1]`）
     * @param uploadBase 上传端点（已按官方 JS 去掉 `checksum=` 查询段，形如 `https://img8.nga.cn/attach.php?opt=`）
     */
    data class AvatarEditInfo(
        val avatars: List<String>,
        val checksum: String,
        val uploadBase: String,
    )

    /**
     * 保留项：站内头像带 slot 时回传 `keep`；slot 为空（绝对 / 站外旧条目）时原样回传绝对地址。
     *
     * @param slot 槽位序号（取自 `.a/<uid>_<n>.<ext>` 的 `<n>`）；空串表示无槽位条目
     * @param value `keep`（站内头像）或原绝对地址（老式 / 站外条目）
     */
    data class AvatarKeep(val slot: String, val value: String)

    /**
     * 取编辑上下文：`GET /nuke.php?__lib=set_avatar&__act=get&uid=&edit=1&raw=3`。
     *
     * 响应 `data[0]` = 头像列表串（`|` 分隔，无头像为空串）、`data[1]` = `checksum`、
     * `data[2]` = `uploadBase`（`https://img8.nga.cn/attach.php?checksum=<cs>&opt=`）。
     * `checksum` / `uploadBase` 任一为空（未登录 / 非本人账号）抛 [NgaApiException.ParseError]。
     */
    suspend fun editInfo(uid: Long): AvatarEditInfo = withContext(Dispatchers.IO) {
        val raw = client.getRaw(
            PATH,
            params = mapOf(
                "__lib" to "set_avatar",
                "__act" to "get",
                "uid" to uid.toString(),
                "edit" to "1",
                "raw" to "3",
                "__output" to "3",
                "__inchst" to "UTF8",
            ),
            decode = DecodeMode.UTF8_STRICT_THEN_GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        val avatarText = env.textAt(0).orEmpty()
        val checksum = env.textAt(1).orEmpty()
        val uploadRaw = env.textAt(2).orEmpty()
        if (checksum.isBlank() || uploadRaw.isBlank()) {
            throw NgaApiException.ParseError("无法获取头像上传参数（可能不是本人账号或未登录）")
        }
        // 官方 JS：`uploadBase.replace(/checksum=[a-z0-9]+&?/, '')`，checksum 只放 body 里
        val uploadBase = uploadRaw.replace(Regex("checksum=[a-z0-9]+&?", RegexOption.IGNORE_CASE), "")
        val avatars = parseAvatarUrls(avatarText)
        AvatarEditInfo(avatars = avatars, checksum = checksum, uploadBase = uploadBase)
    }

    /**
     * 从现有头像地址里取槽位序号：匹配 `.a/<uid>_<n>.<ext>` 或 `/avatars/.../<uid>_<n>.<ext>`。
     * 大小写不敏感；无法匹配返回 null。
     */
    fun avatarSlotOf(url: String, uid: Long): String? = slotOf(url, uid)

    /**
     * 上传头像（可同时保留 / 新增）。
     *
     * 表单字段：`func=upload`、`avatar=1`、`uid`、`lite=js`、`checksum`；
     * 每个保留项字段名 `n<uid>_<slot>`，值为小写 `keep`（无槽位的绝对条目回传原地址）；
     * 每张新图从 0 开始分配第一个未占用数字槽位（保留项槽位也算占用）。
     *
     * @param keep 要保留的现有头像（slot 为空时 `value` 为原绝对地址）
     * @param files 新增头像的 dataURL（png/jpeg/gif；官方上限 5 张、单文件 15MB，数量上限由调用方控制）
     * @return 上传后的头像串（给 [setAvatar] 用，多头像为 `|` 分隔列表）
     */
    suspend fun uploadAvatar(
        uid: Long,
        checksum: String,
        uploadBase: String,
        keep: List<AvatarKeep> = emptyList(),
        files: List<String> = emptyList(),
    ): String = withContext(Dispatchers.IO) {
        val form = mutableMapOf(
            "func" to "upload",
            "avatar" to "1",
            "uid" to uid.toString(),
            "lite" to "js",
            "checksum" to checksum,
            "__output" to "1",
        )
        val usedSlots = mutableSetOf<String>()
        keep.forEach { item ->
            if (item.slot.isNotEmpty()) usedSlots.add(item.slot)
            form["n${uid}_${item.slot}"] = item.value
        }
        files.forEach { dataUrl ->
            var slot = 0
            while (usedSlots.contains(slot.toString())) slot++
            usedSlots.add(slot.toString())
            form["n${uid}_$slot"] = dataUrl
        }

        val sep = if (uploadBase.contains("?")) "&" else "?"
        val uploadUrl = uploadBase + sep + "func=upload&avatar=1&uid=$uid&lite=js&checksum=" + java.net.URLEncoder.encode(checksum, "UTF-8")
        val raw = client.postUrlFormRaw(uploadUrl, form, DecodeMode.UTF8)
        val root = JsLiteral.parseObject(raw)
            ?: throw NgaApiException.ParseError("头像上传失败：服务端未返回可解析响应（${raw.take(80)}）")

        root["error"]?.let { err ->
            val msg = when (err) {
                is JsonObject -> err["0"]?.jsonPrimitive?.content
                is JsonPrimitive -> err.content
                else -> null
            } ?: "头像上传失败"
            val codeEl = root["error_code"]?.jsonPrimitive?.content?.toIntOrNull()
            val detail = if (codeEl != null) "$codeEl $msg" else msg
            throw NgaApiException.ApiError(httpCode = null, code = codeEl, detail = detail)
        }
        root["error_code"]?.let { codeEl ->
            val code = codeEl.jsonPrimitive.content.toIntOrNull()
            throw NgaApiException.ApiError(httpCode = null, code = code, detail = "头像上传失败（error_code=$code）")
        }

        val url = extractUrl(root)
            ?: throw NgaApiException.ParseError("头像上传失败：服务端未返回地址")
        url
    }

    /**
     * 设置头像（`avatar` 为空串即清空所有头像）。
     *
     * `POST /nuke.php`，表单 `__lib=set_avatar&__act=set&uid=&avatar=&disable=&raw=3`；
     * 响应 `data[0]` 为服务端文案，缺省返回「操作成功」。错误经 `requireOk` 抛 [NgaApiException.ApiError]。
     */
    suspend fun setAvatar(uid: Long, avatar: String, disable: String = ""): String = withContext(Dispatchers.IO) {
        val raw = client.postRaw(
            PATH,
            params = mapOf("__output" to "3", "__inchst" to "UTF8"),
            form = mapOf(
                "__lib" to "set_avatar",
                "__act" to "set",
                "uid" to uid.toString(),
                "avatar" to avatar,
                "disable" to disable,
                "raw" to "3",
            ),
            decode = DecodeMode.UTF8_STRICT_THEN_GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        env.textAt(0)?.takeIf { it.isNotBlank() } ?: "操作成功"
    }

    /** 从图床响应根对象取 `data.url`：兼容 `data:{url}` / `data[0].url` / `data[0]` 字符串 / `data` 数组首项。 */
    private fun extractUrl(root: JsonObject): String? {
        val data = root["data"] ?: return null
        val first: JsonElement? = when (data) {
            is JsonArray -> data.firstOrNull()
            is JsonObject -> data["url"] ?: data["0"]
            else -> null
        }
        return when (first) {
            is JsonPrimitive -> first.content.takeIf { it.isNotBlank() }
            is JsonObject -> first["url"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            else -> null
        }
    }

    companion object {
        const val PATH = "/nuke.php"

        /**
         * 头像列表串 → 完整地址列表（对齐 web-vite `avatarUrlsOf`）：
         * 首项是完整 URL，后续 `/avatars/.../uid_n.jpg` 变体以 `|.a` 拼接，
         * 需补上首项所在目录前缀才能加载；纯 `|` 分隔的完整地址原样拆分。
         */
        fun parseAvatarUrls(raw: String): List<String> {
            val text = raw.trim().trimStart('|')
            if (text.isEmpty()) return emptyList()
            val normalized = if (text.startsWith("http:", ignoreCase = true)) "https" + text.substring(4) else text
            if (normalized.contains("|.a")) {
                val parts = normalized.split("|.a")
                val first = parts.first()
                val prefix = first.substring(0, first.lastIndexOf('/').coerceAtLeast(0))
                return parts.map { p ->
                    if (p.startsWith(prefix)) p else prefix + p
                }.map { it.trim() }.filter { it.isNotEmpty() }
            }
            return normalized.split('|').map { it.trim() }.filter { it.isNotEmpty() }
        }

        /** 槽位序号提取（同 [avatarSlotOf]）；VM 保留项映射复用同一规则。 */
        fun slotOf(url: String, uid: Long): String? {
            val match = Regex("/${uid}_(\\d+)\\.[a-z.]+", RegexOption.IGNORE_CASE).find(url)
            return match?.groupValues?.getOrNull(1)
        }
    }
}
