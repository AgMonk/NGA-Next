package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.requireOk
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 发新主题（12.1 prepare / 12.2 sendPost / 12.5 topicKey），契约见 `PostApi.md` §1/§2/§5。
 *
 * 与 [TopicReplyApi]（快速回复三态）分工：这里只管 `action=new`。
 *
 * 契约要点（均为实测）：
 * - **prepare**（9.15 K1）：`POST /post.php`，query `action=new&fid=&__output=8&__inchst=UTF8`；
 *   响应结构与 reply/modify 一致（`auth` 上传校验码 / `cost_info` 计费说明 / `__F.name` 版面名），
 *   new 场景无 `content`/`subject` 预填；
 * - **sendPost**（9.14）：query `action=new&fid=&step=2&__output=8`，body
 *   `post_subject/post_content/nojump=1/lite=htmljs/__inchst=UTF8`；成功判定 `__MESSAGE[0]`
 *   为空、`[1]` 文案、**`[2]` 是新 tid（new 场景与 reply 的 `[6]` 跳转链接不同）**；
 *   失败 `[0]` 非空（`39:` 发言间隔冷却 / `2048:` 内容长度）；
 * - **topicKey**（9.15 K3）：`GET /nuke.php?__lib=topic_key&__act=get&__output=8&fid=`
 *   → `data["0"]` 数字键对象（条目 `{0:分类名, 1:灰底, 2:bit}`）；**官方把分类做成标题前缀
 *   `[名称]` 拼在 `post_subject` 前，灰底分类为强制**（post.js:3156-3168）；接口无权限/版面
 *   没开分类时报 error——**调用方静默降级为空列表，不阻塞发帖**；
 * - 正文按 **GBK 字节**校验 6~65530（`2048:内容过短或过长`），emoji 等 GBK 外字符会触发
 *   服务端 2048 误报（2026-12-12 实测）——客户端 UI 层预校验长度即可，编码转换不在本层做。
 */
class PostApi(private val client: NgaClient) {

    /** 版面主题分类项（`0`=分类名、`1`=灰底强制、`2`=bit 附加）。 */
    data class TopicKey(
        val name: String,
        /** 灰底 = 该版面强制分类，发帖必须选一个。 */
        val gray: Boolean,
        val bit: Long?,
    )

    /** prepare 结果：`auth`/`attachUrl` 留给附件上传（12.4），new 场景无正文预填。 */
    data class PreparedNew(
        val fid: Long,
        /** 上传校验码（附件上传用）。 */
        val auth: String,
        /** 官方不渲染的计费说明（匿名 50 银币 等），SPA 自行展示。 */
        val costInfo: String,
        /** 官方红字（warning）。 */
        val warning: String,
        /** 版面名（`__F.name`），UI 顶栏展示。 */
        val forumName: String,
        val attachUrl: String,
    )

    /** 发帖结果；`success=false` 时 [message] 是服务端原文（如 `39:你在N秒后方可发布主题`）。 */
    data class SendNewResult(
        val success: Boolean,
        val message: String,
        /** 新主题 tid（`__MESSAGE[2]`，new 场景专属）；解析不到为 null。 */
        val newTid: Long?,
    )

    /**
     * 编辑准备（12.3，`action=modify`）：正常编辑时 [content]/[subject] 是原文预填；
     * **超时楼（服务端裁决）** [modifyAppend] 非 null（1=末尾/2=开头）、[content] 为空串
     * （正文框只填追加部分）、[contentOrg] 是原文 BBCode（官方 JS 未用，给客户端只读预览）。
     *
     * [existing] 是**已随帖发布的附件**（`attachs` 数字键对象解析 + 墓碑过滤，
     * §实测补充 2026-12-10 夜）；编辑页 attachments 是追加语义，只回传本次新增。
     */
    data class PreparedModify(
        val fid: Long,
        val tid: Long,
        val pid: Long,
        val subject: String,
        val content: String,
        /** 超时楼的原文 BBCode（只读预览用）；正常编辑为空串。 */
        val contentOrg: String,
        /** null=正常编辑；1=追加到末尾、2=追加到开头（`modify_append`，§实测补充 2026-12-10）。 */
        val modifyAppend: Int?,
        val existing: List<ExistingAttachment> = emptyList(),
        /** 上传校验码（12.4 新增附件用）。 */
        val auth: String = "",
        val attachUrl: String = "",
    )

    /** 编辑结果；成功时 [newPid] 从 `__MESSAGE[6]`（`…&pid=<PID>&to=1`）解析。 */
    data class SendModifyResult(
        val success: Boolean,
        val message: String,
        val newPid: Long?,
    )

    /** prepare（12.3：编辑器打开时调用；超时/无权限/未登录失败原样上抛）。 */
    suspend fun prepareModify(tid: Long, pid: Long): PreparedModify = withContext(Dispatchers.IO) {
        val raw = client.postRaw(
            "/post.php",
            params = mapOf("action" to "modify", "tid" to tid.toString(), "pid" to pid.toString(), "__output" to "8", "__inchst" to "UTF8"),
            form = mapOf("__output" to "8"),
            decode = DecodeMode.GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        val data = env.element as? JsonObject ?: throw NgaApiException.ParseError("prepare data：${raw.take(120)}")
        PreparedModify(
            fid = data.str("fid")?.toLongOrNull() ?: 0L,
            tid = data.str("tid")?.toLongOrNull() ?: tid,
            pid = data.str("pid")?.toLongOrNull() ?: pid,
            subject = data.str("subject") ?: "",
            content = data.str("content") ?: "",
            contentOrg = data.str("content_org") ?: "",
            modifyAppend = data.str("modify_append")?.toIntOrNull(),
            existing = parseExistingAttachments(data["attachs"]),
            auth = data.str("auth") ?: "",
            attachUrl = data.str("attach_url") ?: "",
        )
    }

    /**
     * 保存编辑（12.3）。正常编辑 [appendMode] 传 null；超时续写传 1（末尾）或 2（开头），
     * 且 [content] **只带追加部分**——服务端会自动插 `===时间===` 分隔线，客户端自带会重复。
     */
    suspend fun sendModify(
        tid: Long,
        pid: Long,
        fid: Long,
        subject: String,
        content: String,
        appendMode: Int?,
        attachmentsRaw: String? = null,
        checkRaw: String? = null,
    ): SendModifyResult = withContext(Dispatchers.IO) {
        val form = buildMap {
            put("post_subject", subject)
            put("post_content", content)
            put("nojump", "1")
            put("lite", "htmljs")
            // 编辑页 attachments 是**追加语义**：只回传本次新增，不带也不会移除已有附件（§实测补充 2026-12-10 夜 2）
            attachmentsRaw?.let { put("attachments", it) }
            checkRaw?.let { put("attachments_check", it) }
            appendMode?.let { put("modify_append", it.toString()) }
            put("__inchst", "UTF8")
        }
        val raw = client.postRaw(
            "/post.php",
            params = mapOf(
                "action" to "modify",
                "fid" to fid.toString(),
                "tid" to tid.toString(),
                "pid" to pid.toString(),
                "step" to "2",
                "__output" to "8",
            ),
            form = form,
            decode = DecodeMode.GB18030,
        )
        val env = Envelope.parse(raw)
        val data = env.element as? JsonObject
        // HTTP 200 + 纯 error.0 无 data 的业务拒绝（与 sendNew 同形态）
        if (data == null && (!env.isOk || env.message != null)) {
            throw NgaApiException.ApiError(
                httpCode = null,
                code = env.code.takeIf { it > 0 },
                detail = env.message,
            )
        }
        val messageBlock = data?.obj("__MESSAGE")
        val message0 = messageBlock?.str("0")
        val text = messageBlock?.str("1") ?: ""
        val jump = messageBlock?.str("6")

        val success = message0.isNullOrEmpty()
        if (!success && text.isBlank()) {
            throw NgaApiException.ApiError(
                httpCode = null,
                code = env.code.takeIf { it > 0 },
                detail = env.message ?: message0,
            )
        }
        SendModifyResult(
            success = success,
            message = text.ifBlank { message0 ?: "" },
            newPid = jump?.let { Regex("pid=(\\d+)").find(it)?.groupValues?.get(1)?.toLongOrNull() },
        )
    }

    // ---------- 附件（12.4，§3/§4 + web-vite 实测补充） ----------

    /** 上传响应解析结果：`attachmentsRaw`/`checkRaw` 提交时**原样回传**。 */
    data class UploadedAttachment(
        val attachmentsRaw: String,
        val attachmentsCheck: String,
        /** 相对路径（`mon_xxx/xxx.jpg`）。 */
        val url: String,
        /** 落盘文件名（**删除时用它**，传短 aid 会报「无指定附件」，§4 实测）。 */
        val name: String,
        val aid: String,
        val ext: String,
        val size: Long,
        /** 服务端会转码（PNG→JPG），不能假设与原文件一致。 */
        val isImg: Boolean,
        val thumb: String?,
    )

    /** 编辑页已有附件（modify prepare 的 `attachs`，数字键对象）。 */
    data class ExistingAttachment(
        val name: String,
        val attachurl: String,
        val ext: String,
        val size: Long,
        val isImg: Boolean,
    )

    /**
     * 上传附件（12.4）：`multipart/form-data` 到 prepare 给的 [attachUrl]（绝对地址）。
     *
     * 响应是**带 `window.script_muti_get_var_store=` 前缀、键无引号、值单引号的 JS 字面量**
     * ——剥前缀 → 单引号换双引号 → LooseJson 补裸键 → JSON 解析。
     * 服务端会自动转码（PNG→JPG、重算 w/h），不能假设格式不变。
     */
    suspend fun uploadAttachment(
        attachUrl: String,
        auth: String,
        fid: Long,
        fileName: String,
        bytes: ByteArray,
        contentType: String = "application/octet-stream",
    ): UploadedAttachment = withContext(Dispatchers.IO) {
        val encodedName = URLEncoder.encode(fileName, "UTF-8").replace("+", "%20") // rawurlencode（RFC1738）
        val parts = buildList {
            add(MultipartBody.Part.createFormData("func", "upload"))
            add(MultipartBody.Part.createFormData("v2", "1"))
            add(MultipartBody.Part.createFormData("origin_domain", "bbs.nga.cn"))
            add(MultipartBody.Part.createFormData("auth", auth))
            add(MultipartBody.Part.createFormData("fid", fid.toString()))
            add(MultipartBody.Part.createFormData("__output", "1"))
            add(
                MultipartBody.Part.createFormData(
                    "attachment_file1",
                    fileName,
                    bytes.toRequestBody(contentType.toMediaType()),
                ),
            )
            add(MultipartBody.Part.createFormData("attachment_file1_url_utf8_name", encodedName))
        }
        val raw = client.postMultipartRaw(attachUrl, parts, DecodeMode.GB18030)
        val env = Envelope.parse(singleQuotedToDouble(raw)).requireOk(raw)
        val d = env.element as? JsonObject
            ?: throw NgaApiException.ParseError("upload data 不是对象：${raw.take(120)}")
        val rawAttachments = d.str("attachments")
            ?: throw NgaApiException.ParseError("upload 响应缺 attachments：${raw.take(120)}")
        val pairs = parseAttachmentPairs(rawAttachments)
        UploadedAttachment(
            attachmentsRaw = rawAttachments,
            attachmentsCheck = d.str("attachments_check") ?: "",
            url = d.str("url") ?: (pairs["path"] ?: "") + "/" + (pairs["name"] ?: ""),
            name = pairs["name"] ?: "",
            aid = pairs["aid"] ?: "",
            ext = pairs["ext"] ?: "",
            size = pairs["size"]?.toLongOrNull() ?: 0L,
            isImg = (d.str("isImg") ?: pairs["isimg"]) == "1",
            thumb = d.str("thumb") ?: pairs["thumb"],
        )
    }

    /** 删除附件（12.4）：`aid` 必须是落盘文件名（`name` 全名）；游离附件服务端拒绝、原话透传。 */
    suspend fun deleteAttachment(name: String, tid: Long, pid: Long): String = withContext(Dispatchers.IO) {
        val raw = client.postRaw(
            "/nuke.php",
            params = mapOf("__lib" to "del_attach", "__act" to "del_attach", "__output" to "3"),
            form = mapOf("aid" to name, "tid" to tid.toString(), "pid" to pid.toString()),
            decode = DecodeMode.GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        env.textAt(0) ?: "操作成功"
    }

    /**
     * 解析编辑页已有附件（modify prepare 的 `attachs`，数字键对象）。
     * **删除成功的行是「墓碑」而不是消失**：`attachurl` 扩展名末字符被替换成 `_`
     * （`.jpg`→`.jp_`）——必须过滤，否则编辑界面列出点不开的幽灵附件（§实测补充 2026-12-10 夜 3）。
     */
    fun parseExistingAttachments(attachs: kotlinx.serialization.json.JsonElement?): List<ExistingAttachment> {
        val obj = attachs as? JsonObject ?: return emptyList()
        return obj.values.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val attachurl = o.str("attachurl") ?: return@mapNotNull null
            if (attachurl.endsWith("_")) return@mapNotNull null // 墓碑行
            ExistingAttachment(
                name = o.str("name") ?: "",
                attachurl = attachurl,
                ext = o.str("ext") ?: "",
                size = o.str("size")?.toLongOrNull() ?: 0L,
                isImg = o.str("type") == "img",
            )
        }.sortedBy { it.name }
    }

    /** `~` 分隔键值串 → Map；**按成对下标取值**（`watermark~~` 空值形态，§实测补充 2）。 */
    fun parseAttachmentPairs(raw: String): Map<String, String> {
        val parts = raw.split('~')
        val map = LinkedHashMap<String, String>()
        var i = 0
        while (i + 1 < parts.size) {
            map[parts[i]] = parts[i + 1]
            i += 2
        }
        return map
    }

    /** prepare（12.1：进入编辑器时调用；未登录/发言间隔失败原样上抛）。 */
    suspend fun prepareNew(fid: Long): PreparedNew = withContext(Dispatchers.IO) {
        val raw = client.postRaw(
            "/post.php",
            params = mapOf("action" to "new", "fid" to fid.toString(), "__output" to "8", "__inchst" to "UTF8"),
            form = mapOf("__output" to "8"),
            decode = DecodeMode.GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        val data = env.element as? JsonObject ?: throw NgaApiException.ParseError("prepare data：${raw.take(120)}")
        PreparedNew(
            fid = data.str("fid")?.toLongOrNull() ?: fid,
            auth = data.str("auth") ?: "",
            costInfo = data.str("cost_info") ?: "",
            warning = data.str("warning") ?: "",
            forumName = (data.obj("__F"))?.str("name") ?: "",
            attachUrl = data.str("attach_url") ?: "",
        )
    }

    /**
     * 版面主题分类（12.5）。**失败返回空列表不抛**：分类是可选增强（web-vite 同口径），
     * 版面没开分类/接口报错时不阻塞发帖。
     */
    suspend fun topicKeys(fid: Long): List<TopicKey> = withContext(Dispatchers.IO) {
        val raw = runCatching {
            client.getRaw(
                "/nuke.php",
                params = mapOf(
                    "__lib" to "topic_key", "__act" to "get",
                    "__output" to "8", "__inchst" to "UTF8",
                    "fid" to fid.toString(),
                    // 防缓存小时桶（官方 JS 口径 Math.floor(__NOW/3600)）
                    "time" to (System.currentTimeMillis() / 3_600_000).toString(),
                ),
                decode = DecodeMode.GB18030,
            )
        }.getOrNull() ?: return@withContext emptyList()
        val env = runCatching { Envelope.parse(raw).requireOk(raw) }.getOrNull() ?: return@withContext emptyList()
        val box = env.element as? JsonObject ?: return@withContext emptyList()
        // data["0"] 数字键对象（K3 实测）；条目双形态（对象 / 纯字符串）兜底
        val entries = (box["0"] as? JsonObject)?.values
            ?: (box["0"] as? JsonArray)?.toList()
            ?: return@withContext emptyList()
        entries.mapNotNull { el ->
            when (el) {
                is JsonObject -> {
                    val name = el.str("0") ?: return@mapNotNull null
                    TopicKey(
                        name = name,
                        gray = (el.intAt("1") ?: 0) != 0,
                        bit = el.longAt("2"),
                    )
                }
                is JsonPrimitive -> TopicKey(name = el.content, gray = false, bit = null)
                else -> null
            }
        }
    }

    /**
     * 发新主题（12.2）。`subject` 由调用方拼好分类前缀（本层不做拼接）；
     * `attachmentsRaw`/`checkRaw` 非空时原样回传（12.4 上传响应）。
     * 失败（发言间隔 39:/内容 2048:）返回 `success=false` + 服务端原文。
     */
    suspend fun sendNew(
        fid: Long,
        subject: String,
        content: String,
        attachmentsRaw: String? = null,
        checkRaw: String? = null,
    ): SendNewResult =
        withContext(Dispatchers.IO) {
            val raw = client.postRaw(
                "/post.php",
                params = mapOf(
                    "action" to "new",
                    "fid" to fid.toString(),
                    "step" to "2",
                    "__output" to "8",
                ),
                form = buildMap {
                    put("post_subject", subject)
                    put("post_content", content)
                    put("nojump", "1")
                    put("lite", "htmljs")
                    attachmentsRaw?.let { put("attachments", it) }
                    checkRaw?.let { put("attachments_check", it) }
                    put("__inchst", "UTF8")
                },
                decode = DecodeMode.GB18030,
            )
            // 不能 requireOk：成功响应 error[0] 也可能有值（`:发贴完毕 …`，§2 ③）
            val env = Envelope.parse(raw)
            val data = env.element as? JsonObject
            // HTTP 200 + 纯 error.0 **无 data** 的业务拒绝（附加实测：合集不可回复等）——
            // message0 为 null 会误判成成功，必须在这里按错误处理
            if (data == null && (!env.isOk || env.message != null)) {
                throw NgaApiException.ApiError(
                    httpCode = null,
                    code = env.code.takeIf { it > 0 },
                    detail = env.message,
                )
            }
            val messageBlock = data?.obj("__MESSAGE")
            val message0 = messageBlock?.str("0")
            val text = messageBlock?.str("1") ?: ""

            val success = message0.isNullOrEmpty()
            if (!success && text.isBlank()) {
                // __MESSAGE[0] 非空且没有可读文案：透出原始错误（error 在信封顶层，Envelope.message 已归一）
                throw NgaApiException.ApiError(
                    httpCode = null,
                    code = env.code.takeIf { it > 0 },
                    detail = env.message ?: message0,
                )
            }
            SendNewResult(
                success = success,
                message = text.ifBlank { message0 ?: "" },
                newTid = messageBlock?.str("2")?.toLongOrNull(),
            )
        }

    private fun JsonObject.intAt(key: String): Int? =
        (this[key] as? JsonPrimitive)?.content?.toIntOrNull()

    private fun JsonObject.longAt(key: String): Long? =
        (this[key] as? JsonPrimitive)?.content?.toLongOrNull()

    private fun JsonObject.str(key: String): String? {
        val p = this[key] as? JsonPrimitive ?: return null
        // §5.3 空串归一：Envelope 把 `:""` 改写成 JSON null，JsonNull.content 是 "null" 字符串
        if (p is kotlinx.serialization.json.JsonNull) return null
        return p.content
    }

    private fun JsonObject.obj(key: String): JsonObject? =
        this[key] as? JsonObject

    /**
     * 单引号 JS 字符串 → 双引号（字符串外一字不动）。上传响应
     * `{data:{attachments:'…'}}` 不是 JSON（§3 实测），换完引号再交给 LooseJson 补裸键。
     * 内部 `\'` 还原成裸 `'`；内部裸 `"` 转义。
     */
    private fun singleQuotedToDouble(src: String): String {
        val out = StringBuilder(src.length)
        var i = 0
        while (i < src.length) {
            val c = src[i]
            if (c == '\'') {
                out.append('"')
                i++
                while (i < src.length) {
                    val cc = src[i]
                    when {
                        cc == '\\' && i + 1 < src.length -> {
                            if (src[i + 1] == '\'') out.append('\'') else out.append(cc).append(src[i + 1])
                            i += 2
                        }
                        cc == '\'' -> { out.append('"'); i++; break }
                        cc == '"' -> { out.append('\\').append('"'); i++ }
                        else -> { out.append(cc); i++ }
                    }
                }
                continue
            }
            out.append(c)
            i++
        }
        return out.toString()
    }
}
