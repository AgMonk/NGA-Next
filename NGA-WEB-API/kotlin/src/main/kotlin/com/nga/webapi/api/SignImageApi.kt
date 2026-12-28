package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.JsLiteral
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.requireOk
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * 签名图片列表项（`ResourceApi.md` §11/§12，契约事实源 `AccountApi.md` 末尾「签名图片」）。
 *
 * @property url 完整展示地址（`data.base + 文件串`）
 * @property short 插入签名用的短名（`.u/<文件名>`，已去掉 `.t.jpg`）
 * @property name 服务端文件名（删除用，不含 `.t.jpg`）
 */
data class SignImage(
    val url: String,
    val short: String,
    val name: String,
)

/**
 * 签名图片编辑上下文（`set_sign get_edit` 响应）。
 *
 * @property checksum `data[1]` 上传校验码
 * @property uploadBase `data[2]` 动态图床地址（保留原始串，形如
 *   `https://img8.nga.cn/attach.php?checksum=<cs>&opt=`）
 */
data class SignImageContext(
    val checksum: String,
    val uploadBase: String,
)

/**
 * 签名图片接口（2.11）：上下文 / 列表 / 上传 / 删除。
 *
 * 与头像 `upload` 分支的差别（§12 实测口径）：
 * - 列表走 `func=uget`，上传走 `func=uupload`，**上传必须 x-www-form-urlencoded**，multipart 报 ec=6；
 * - 删除走 `func=uupload&opt=16`，**必须 multipart/form-data**，且 `del` 必须是 `.u/<短名>`；
 * - `opt` 必须同时出现在 URL 与 body；`get_edit opt=1` 返回的 uploadbase 里 `opt=` 为空：
 *   `uupload` 补成 `opt=1`、删除补 `opt=16`；**`uget` 列表必须保留原始空 `opt=`**
 *   （改写 opt=1 会被服务端判 checksum/opt 不匹配，返回 error_code=12 操作超时）。
 */
class SignImageApi(private val client: NgaClient) {

    /**
     * 取签名图片编辑上下文：`GET /nuke.php?__lib=set_sign&__act=get_edit&uid=<uid>&opt=<opt>&__output=3`。
     *
     * 受限账号（如普通 bot）返回 `{"error":{"0":"权限不够"}}`，[requireOk] 抛
     * [NgaApiException.ApiError]，上层据此降级为「无签名图片权限」，不阻塞正文编辑。
     *
     * @param opt `1`=上传/列表槽位；`16`=删除专用
     */
    suspend fun editContext(uid: Long, opt: Int = 1): SignImageContext {
        val raw = client.getRaw(
            path = "/nuke.php",
            params = mapOf(
                "__lib" to "set_sign",
                "__act" to "get_edit",
                "uid" to uid.toString(),
                "opt" to opt.toString(),
                "__output" to "3",
                "__inchst" to "UTF8",
            ),
            decode = DecodeMode.UTF8_STRICT_THEN_GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        val checksum = env.textAt(1).orEmpty()
        val uploadBase = env.textAt(2).orEmpty()
        if (checksum.isBlank() || uploadBase.isBlank()) {
            throw NgaApiException.ParseError("无法获取签名图片上传参数（可能不是本人账号或未登录）")
        }
        return SignImageContext(checksum = checksum, uploadBase = uploadBase)
    }

    /**
     * 文件串 → 展示地址 + 插入短名。
     *
     * 官方 `userfile2Short`：`.u/` + 路径末段并循环去掉 `.t.jpg`（`common.js:4093`）。
     */
    fun signImageOf(file: String, base: String): SignImage {
        val f = file.trim()
        val url = base + f
        val last = f.split('/').lastOrNull { it.isNotBlank() } ?: f
        val name = last.replace(Regex("\\.t\\.jpg$", RegexOption.IGNORE_CASE), "")
        return SignImage(url = url, short = ".u/$name", name = name)
    }

    /**
     * 列已有签名图片：`GET <upload_base>&func=uget&uid=<uid>&__output=1`。
     *
     * 响应是裸单引号 JS 字面量：`data.thumbs` 按制表符分隔（空串 → 空列表），
     * `data.base` 是展示基址；`error` 出现时抛可读 [NgaApiException.ApiError]。
     */
    suspend fun list(uid: Long, ctx: SignImageContext): List<SignImage> {
        // 对齐 web-vite `listSignImages`：保留 get_edit 返回的原始查询串（含 checksum 与空 opt），
// 不覆盖 opt（改写 opt=1 会被服务端判 checksum/opt 不匹配，报 error_code=12 操作超时）。
        val sep = if (ctx.uploadBase.contains("?")) "&" else "?"
        val url = ctx.uploadBase + sep + "func=uget&uid=$uid&__output=1"
        val raw = client.getUrlRaw(url, DecodeMode.UTF8)
        val root = JsLiteral.parseObject(raw)
        checkError(root)?.let { throw it }
        val data = root?.get("data") as? JsonObject
        val thumbs = data?.get("thumbs").textContent().orEmpty()
        val base = data?.get("base").textContent().orEmpty()
        if (thumbs.isBlank()) return emptyList()
        return thumbs.split('\t').map { it.trim() }.filter { it.isNotBlank() }
            .map { signImageOf(it, base) }
    }

    private fun kotlinx.serialization.json.JsonElement?.textContent(): String? =
        (this as? JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content

    /**
     * 上传一张签名图片（dataURL；官方单文件上限 15360K）。
     *
     * `POST <upload_base>&func=uupload&uid=<uid>&opt=1&__output=1`，
     * **x-www-form-urlencoded**；表单 `upload_file_base64_1=<dataUrl>`、`opt=1`、
     * `checksum`、`uid`、`__output=1`。
     *
     * @return 服务端消息文案；无文案时返回空串
     */
    suspend fun upload(uid: Long, ctx: SignImageContext, dataUrl: String): String {
        val url = buildUrl(
            ctx.uploadBase,
            opt = 1,
            extra = mapOf("func" to "uupload", "uid" to uid.toString(), "__output" to "1"),
        )
        val raw = client.postUrlFormRaw(
            url = url,
            form = mapOf(
                "upload_file_base64_1" to dataUrl,
                "opt" to "1",
                "checksum" to ctx.checksum,
                "uid" to uid.toString(),
                "__output" to "1",
            ),
            decode = DecodeMode.UTF8,
        )
        val root = JsLiteral.parseObject(raw)
        checkError(root)?.let { throw it }
        val msg = firstMessage(root)
        if (msg != null) throw NgaApiException.ApiError(httpCode = null, code = null, detail = msg)
        return msg.orEmpty()
    }

    /**
     * 删除一张签名图片（`opt=16`，fresh checksum）。
     *
     * 先 `editContext(uid, opt = 16)` 取删除专用 checksum；再
     * `POST <upload_base>&func=uupload&opt=16&uid=<uid>&__output=1`，
     * **multipart/form-data**：`del=.u/<短名>`、`checksum=<cs16>`、`__output=1`。
     *
     * 响应可能是空 / 非 JSON：无 `error` 即视为成功；`data[0].msg` 有文案时抛错。
     *
     * @param name 文件名（可带 `[img]`/`[/img]` 包裹或 `.t.jpg`，会先剥掉；纯文件名会补 `.u/` 前缀）
     * @throws IllegalArgumentException 剥掉包裹后为空、文件名不合法
     */
    suspend fun delete(uid: Long, name: String) {
        val ctx = editContext(uid, opt = 16)
        val del = normalizeDel(name)
        val url = buildUrl(
            ctx.uploadBase,
            opt = 16,
            extra = mapOf("func" to "uupload", "uid" to uid.toString(), "__output" to "1"),
        )
        val parts = listOf(
            okhttp3.MultipartBody.Part.createFormData("del", del),
            okhttp3.MultipartBody.Part.createFormData("checksum", ctx.checksum),
            okhttp3.MultipartBody.Part.createFormData("__output", "1"),
        )
        val raw = client.postMultipartRaw(url, parts, DecodeMode.UTF8)
        val root = JsLiteral.parseObject(raw) ?: return // 空 / 非 JSON：无 error 即成功
        checkError(root)?.let { throw it }
        firstMessage(root)?.let { throw NgaApiException.ApiError(httpCode = null, code = null, detail = it) }
    }

    /**
     * 剥掉 `[img]`/`[/img]` 包裹与 `.t.jpg` 后缀，归一成 `.u/<短名>`。
     * 完整相对路径与纯文件名服务端都报 ec=6，这里只保证前缀形态，路径合法性由服务端校验。
     */
    private fun normalizeDel(name: String): String {
        val stripped = name.trim()
            .removePrefix("[img]")
            .removeSuffix("[/img]")
            .replace(Regex("\\.t\\.jpg$", RegexOption.IGNORE_CASE), "")
        require(stripped.isNotBlank()) { "删除文件名不合法：$name" }
        return if (stripped.startsWith(".u/")) stripped else ".u/$stripped"
    }

    /**
     * 把 uploadBase 的查询串拆出来，统一覆盖 `opt`（契约 §12：opt 必须在 URL 与 body 同时出现；
     * get_edit opt=1 返回的 `opt=` 为空，这里补成 `opt=1`/`opt=16`），再追加 func/uid/__output。
     *
     * 保留原始路径与已有查询段（含 checksum），只重写 `opt` 键。
     */
    private fun buildUrl(uploadBase: String, opt: Int, extra: Map<String, String>): String {
        val head = uploadBase.substringBefore('?', uploadBase)
        val rawQs = if ('?' in uploadBase) uploadBase.substringAfter('?') else ""
        val qs = LinkedHashMap<String, String>()
        rawQs.split('&').filter { it.isNotBlank() }.forEach { kv ->
            qs[kv.substringBefore('=')] = kv.substringAfter('=', "")
        }
        qs["opt"] = opt.toString()
        extra.forEach { (k, v) -> qs[k] = v }
        if (qs.isEmpty()) return head
        return head + "?" + qs.entries.joinToString("&") { "${it.key}=${it.value}" }
    }

    /** 解析 `error` / `error_code`；无错误返回 null。`error_code=100` 是成功（契约 §12 实测，非 0）。 */
    private fun checkError(root: JsonObject?): NgaApiException.ApiError? {
        val errorEl = root?.get("error")
        val code = (root?.get("error_code") as? JsonPrimitive)?.content?.toIntOrNull()
        if (code == 0 || code == 100) return null
        val detail: String? = when (errorEl) {
            is JsonObject -> errorEl["0"]?.jsonPrimitive?.content ?: errorEl["message"]?.jsonPrimitive?.content
            is JsonPrimitive -> errorEl.content.takeIf { it != "0" }
            else -> null
        }
        if (errorEl != null || code != null) {
            return NgaApiException.ApiError(httpCode = null, code = code, detail = detail ?: "签名图片操作失败")
        }
        return null
    }

    /**
     * 取错误回执文案：`data[0].msg` 优先，兜底顶层 `msg`（契约 §12 删除分支读 `d.msg`）。
     * `error_code=0/100` 是成功码，不再把成功文案 `操作成功` 当错误。
     */
    private fun firstMessage(root: JsonObject?): String? {
        val code = (root?.get("error_code") as? JsonPrimitive)?.content?.toIntOrNull()
        if (code == 0 || code == 100) return null
        val data = root?.get("data") as? JsonObject
        val first = data?.get("0") as? JsonObject
        val nested = (first?.get("msg") as? JsonPrimitive)
            ?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content
        val top = (root?.get("msg") as? JsonPrimitive)
            ?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content
        val msg = nested?.takeIf { it.isNotBlank() } ?: top?.takeIf { it.isNotBlank() }
        return msg?.takeIf { !it.contains("成功") }
    }
}
