package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.GbkSafe
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.requireOk
import com.nga.webapi.model.AttachItem
import com.nga.webapi.model.AttachListSerializer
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

    companion object {
        /**
         * `post_opt` 位：同步动态并通知我（`_OPT_REPLY_FOLLOW_PUSH`，官方 `post.js:56`）。
         */
        private const val OPT_REPLY_FOLLOW_PUSH = 8192

        /**
         * `tpic_misc_bit1` 位：回复仅一次 / 单贴回复（`2^30`，官方 `post.js:50,1666`、旧 App
         * `TopicStatus.kt:38`、PostApi.md「回复仅一次」口径；2026-12-16 裁决废弃 `reply_once`）。
         * 仅新主题发送。
         */
        private const val TPIC_MISC_BIT1_REPLY_ONCE = 1073741824

        /**
         * 官方 `post.js:3564-3579`：`[@xxx]` 内用户名长度 2~30（`.` 不匹配换行），最多取 5 个。
         * 这里用 `[^\]\r\n]` 代替 `.`：官方 `.` 会把中间的 `]` 吞进去，导致正文里多个
         * `[@甲] … [@乙]` 被并成一个跨段匹配；单条 `[@xxx]` 结果与官方一致。
         */
        private val MENTION_REGEX = Regex("""\[@([^\]\r\n]{2,30}?)\]""")
        private const val MENTION_MAX = 5

        /**
         * 从正文提取 `mention` 字段（官方 `post.js:3564-3579`）：
         * 匹配 `[@用户名]`（2~30 字符），去首尾空白、按首次出现顺序去重，最多 5 个，
         * 以 `\t` 拼接；无有效项返回 null（调用方不下发该字段）。
         *
         * 发新主题 / 回复 / 引用 / 编辑 / 贴条都会携带（官方 `argmap.mention` 对所有动作生效）。
         */
        fun mentionOf(content: String): String? {
            val names = LinkedHashSet<String>()
            for (m in MENTION_REGEX.findAll(content)) {
                val name = m.groupValues[1].trim { it.isWhitespace() }
                if (name.isNotEmpty()) names.add(name)
                if (names.size >= MENTION_MAX) break
            }
            return names.takeIf { it.isNotEmpty() }?.joinToString("\t")
        }
    }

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
        /**
         * 当前是否处于隐藏状态（编辑回显用）。`[实测]` 2026-12-31 `pid=892203652`：
         * 隐藏时 prepare 回 `if_hidden="1"` 且 `post_type & 2` 置位；未隐藏时 `if_hidden` 缺失。
         * 注意 `post_type` 还含审核位等（实测编辑后为 512），不能按 `post_type == 0` 判未隐藏。
         */
        val hidden: Boolean = false,
    )

    /** 编辑结果；成功时 [newPid] 从 `__MESSAGE[6]`（`…&pid=<PID>&to=1`）解析。 */
    data class SendModifyResult(
        val success: Boolean,
        val message: String,
        val newPid: Long?,
    )

    /** 回复/引用提交结果；`success=false` 时 [message] 是服务端原文（如 39: 发言间隔）。 */
    data class SendReplyResult(
        val success: Boolean,
        val message: String,
        /** 回复场景解析出的新楼层 pid（`#pid<PID>Anchor`）；解析不到为 null。 */
        val newPid: Long?,
    )

    /**
     * 回复准备（12.11 第三方表情包上传）：`action=reply` 的只读 prepare，保留附件上传链路
     * 需要的 `auth` / `attach_url` / 版面 fid（普通 [TopicReplyApi.prepare] 只回预填正文）。
     */
    data class PreparedReplyAttach(
        val fid: Long,
        val tid: Long,
        val pid: Long,
        /** 上传校验码（附件上传用）。 */
        val auth: String,
        /** 附件上传端点（如 `https://img8.nga.cn/attach.php`）。 */
        val attachUrl: String,
        /** 服务端预填正文（reply 脚手架；表情包上传页不用，保留备查）。 */
        val content: String,
    )

    /**
     * 发帖 / 回复选项（接口层自有模型，不依赖 App 层枚举）。对应 web-vite `SendPostParams`
     * 的开关子集（`NGA-WEB-VITE/src/api/post.ts`）。
     *
     * @property hidden 隐藏（仅版主可见）提交三态（官方 `post.js` 表单 `hidden` 字段 / 实测 2026-12-31）：
     *   [PostHidden.NOT_CHANGE]=不改变（不下发）、[PostHidden.HIDDEN]=`1` 隐藏、[PostHidden.CANCEL]=`2` 取消隐藏；
     *   new / reply / quote / modify 均适用（贴条 comment=1 除外）。
     * - [anonymous] 编辑态（modify）禁用，丢弃不下发；
     * - [replyOnce] 仅新主题（「每个用户只可回复一次」），折进 `tpic_misc_bit1` 位 `2^30`；
     *   回复 / 引用 / 编辑丢弃（旧字段 `reply_once` 已废弃，不再发送）；
     * - [followPush] 仅回复 / 引用（「同步动态并通知我」），并入 `post_opt` 位，新主题丢弃。
     */
    data class PostOptions(
        val hidden: PostHidden = PostHidden.NOT_CHANGE,
        val anonymous: Boolean = false,
        val replyOnce: Boolean = false,
        val followPush: Boolean = false,
    ) {
        companion object {
            /** 全关（既有调用点不传选项时的默认形态）。 */
            val NONE = PostOptions()
        }
    }

    /** 「隐藏」提交三态（官方 `genForm` 的 `_nochange / checked` 语义，`hidden` 字段值）。 */
    enum class PostHidden(val value: Int) {
        /** 不改变（不下发，等同 `hidden=0`）。 */
        NOT_CHANGE(0),

        /** 隐藏内容，仅版主可见（`hidden=1`）。 */
        HIDDEN(1),

        /** 取消隐藏（`hidden=2`）。 */
        CANCEL(2),
    }

    /**
     * 把 [PostOptions] 折算成 `post_opt` 位掩码；没有需要下发的位时返回 null（调用方不发
     * `post_opt` 字段）。
     *
     * [isNewTopic]=true 新主题；false 回复 / 引用。`followPush`（同步动态）只在回复 / 引用生效，
     * 新主题即使置位也丢弃（官方 `post.js:1936-1937` 仅 REPLY/QUOTE 建该 checkbox）。
     *
     * 位值：`_OPT_REPLY_FOLLOW_PUSH = 8192`（官方 `post.js:56`；旧 App `PostOption.OPT_REPLY_FOLLOW_PUSH`）。
     * 投票可见性位（2048/4096）属于投票创建，不在本模型内。
     */
    fun postOptValue(options: PostOptions, isNewTopic: Boolean): Int? {
        var opt = 0
        if (!isNewTopic && options.followPush) opt = opt or OPT_REPLY_FOLLOW_PUSH
        return opt.takeIf { it != 0 }
    }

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
            hidden = parseHidden(data),
        )
    }

    /**
     * prepare 回包的隐藏态：`if_hidden == "1"`（`[实测]` 隐藏时下发、未隐藏缺失）或
     * `post_type & 2`（官方 `_POST_IF_HIDDEN = 2` 位；`post_type` 另含审核位等，不能按 ==0 判）。
     */
    private fun parseHidden(data: JsonObject): Boolean =
        data.str("if_hidden") == "1" || ((data.str("post_type")?.toIntOrNull() ?: 0) and 2) != 0

    /**
     * 回复准备（12.11 第三方表情包上传）：`action=reply` 只读 prepare，取附件上传所需的
     * `auth` / `attach_url` / 版面 fid。契约同 [TopicReplyApi.prepare]：`step` 不出现在
     * query，动作与 fid/tid/pid 放 body，`__output=8&__inchst=UTF8` 放 query。
     */
    suspend fun prepareReplyAttach(tid: Long, fid: Long, pid: Long): PreparedReplyAttach = withContext(Dispatchers.IO) {
        val raw = client.postRaw(
            "/post.php",
            params = mapOf("__output" to "8", "__inchst" to "UTF8"),
            form = mapOf(
                "action" to "reply",
                "fid" to fid.toString(),
                "tid" to tid.toString(),
                "pid" to pid.toString(),
                "__output" to "8",
            ),
            decode = DecodeMode.GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        val data = env.element as? JsonObject ?: throw NgaApiException.ParseError("prepare reply data：${raw.take(120)}")
        PreparedReplyAttach(
            fid = data.str("fid")?.toLongOrNull() ?: fid,
            tid = data.str("tid")?.toLongOrNull() ?: tid,
            pid = data.str("pid")?.toLongOrNull() ?: pid,
            auth = data.str("auth") ?: "",
            attachUrl = data.str("attach_url") ?: "",
            content = data.str("content") ?: "",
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
        options: PostOptions? = null,
    ): SendModifyResult = withContext(Dispatchers.IO) {
        val form = buildMap {
            put("post_subject", subject)
            put("post_content", GbkSafe.encodeNotGbk(content))
            // @提及：从原始正文提取 [@用户名]，tab 分隔（官方 post.js:3564-3579,3638）
            mentionOf(content)?.let { put("mention", it) }
            put("nojump", "1")
            put("lite", "htmljs")
            // 编辑页 attachments 是**追加语义**：只回传本次新增，不带也不会移除已有附件（§实测补充 2026-12-10 夜 2）
            attachmentsRaw?.let { put("attachments", it) }
            checkRaw?.let { put("attachments_check", it) }
            appendMode?.let { put("modify_append", it.toString()) }
            // 编辑态：匿名 / 回复仅一次 / 同步动态均丢弃（官方编辑表单无这些勾选）
            putOptions(options, isNewTopic = false, isModify = true)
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
     * 最近附件（12.6，`get_recent_attach`，`PostApi.md` §6）：本主题内当前账号最近上传的图片，
     * 回复 / 引用 / 编辑表单里懒加载这一行，点缩略图按尺寸插入正文。
     *
     * `POST /nuke.php?__lib=attachment&__act=get_recent_attach&__output=3`，`tid` 放 body。
     * 响应是**两层数字键对象**：外层信封 `data["0"]` 才是附件表，表内再以 `"0"/"1"…` 为键；
     * 无附件时该表为 `{}`（不是数组、不是 null）。单项字段与 `attachs` 同族，复用 [AttachItem]，
     * 缺 `url` 的坏行跳过、不抛异常。
     *
     * 失败（未登录 / 版面无权 / 接口变更）静默返回空列表——辅助信息，不阻塞发帖（与 web-vite 同口径）。
     */
    suspend fun recentAttach(tid: Long): List<AttachItem> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = client.postRaw(
                "/nuke.php",
                params = mapOf(
                    "__lib" to "attachment",
                    "__act" to "get_recent_attach",
                    "__output" to "3",
                    "__inchst" to "UTF8",
                ),
                form = mapOf("tid" to tid.toString()),
                decode = DecodeMode.UTF8_STRICT_THEN_GB18030,
            )
            val env = Envelope.parse(raw).requireOk(raw)
            // 两层数字键对象：`data["0"]` 是附件表；个别端点直接把表挂在 data 上，兜底取 data 自身。
            val inner = env.objectAt(0) ?: env.data
            AttachListSerializer.parse(inner)
        }.getOrNull().orEmpty()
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
     * 发帖提示（12.7，`get_post_hint`，PostApi.md §8）：仅版面 bit 含 `if_hint`（65536，
     * 官方 `post.js:17`）时生效，发帖前拉取提示规则表；命中后前端弹「提示信息：… 是否继续？」。
     *
     * `GET /nuke.php?__lib=log_post&__act=get_post_hint&__output=8&fid=<fid>`
     * （官方 JS 用 `raw=1`，Kotlin 同其他端点归一为 `__output=8`；`__lib` 以官方 `post.js:3530`
     * 为准是 `log_post`，不是 `post`）。回包 `data[0]` 是缓存文本：首行过期时间戳（unix 秒），
     * 其后成对出现——奇数行匹配模式、下一行为提示文案。无 `data` / 缺字段 / 请求失败一律静默
     * 返回空串：辅助提示，不阻塞发帖（与 [recentAttach] / [topicKeys] 同口径）。
     *
     * 验证码 `per_check` / `per_check_code` 在官方 `post.js:3366-3441` 整段被 `/* … */` 注释，
     * 属死代码，本层不提供对应接口。
     */
    suspend fun getPostHint(fid: Long): String = withContext(Dispatchers.IO) {
        runCatching {
            val raw = client.getRaw(
                "/nuke.php",
                params = mapOf(
                    "__lib" to "log_post",
                    "__act" to "get_post_hint",
                    "__output" to "8",
                    "__inchst" to "UTF8",
                    "fid" to fid.toString(),
                ),
                decode = DecodeMode.UTF8_STRICT_THEN_GB18030,
            )
            Envelope.parse(raw).textAt(0)
        }.getOrNull().orEmpty()
    }

    /**
     * 发新主题（12.2）。`subject` 由调用方拼好分类前缀（本层不做拼接）；
     * `attachmentsRaw`/`checkRaw` 非空时原样回传（12.4 上传响应）。
     * 失败（发言间隔 39:/内容 2048:）返回 `success=false` + 服务端原文。
     *
     * [options] 可选发帖开关；默认 null 等价全关，既有调用点无需改动。新主题生效：
     * [PostOptions.hidden] / [PostOptions.anonymous] / [PostOptions.replyOnce]；
     * [PostOptions.followPush] 仅回复生效，新主题丢弃。
     */
    suspend fun sendNew(
        fid: Long,
        subject: String,
        content: String,
        attachmentsRaw: String? = null,
        checkRaw: String? = null,
        options: PostOptions? = null,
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
                    put("post_content", GbkSafe.encodeNotGbk(content))
                    // @提及：从原始正文提取 [@用户名]，tab 分隔（官方 post.js:3564-3579,3638）
                    mentionOf(content)?.let { put("mention", it) }
                    put("nojump", "1")
                    put("lite", "htmljs")
                    attachmentsRaw?.let { put("attachments", it) }
                    checkRaw?.let { put("attachments_check", it) }
                    putOptions(options, isNewTopic = true, isModify = false)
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

    /**
     * 提交回复（12.2，`action=reply`）。成功判定同 [sendNew]：`data.__MESSAGE[0]` 为空 = 成功，
     * `[1]` 文案、`[6]` 跳转链接（`#pid<PID>Anchor`）解析新 pid。
     *
     * [options] 可选回复开关；默认 null 等价全关。回复/引用生效：[PostOptions.anonymous] /
     * [PostOptions.followPush]（`post_opt` 位）/ [PostOptions.hidden]（三态，贴条 comment=1 不下发）；
     * [PostOptions.replyOnce] 仅新主题，回复丢弃。[comment] 贴条（comment=1）。
     */
    suspend fun sendReply(
        fid: Long,
        tid: Long,
        pid: Long,
        content: String,
        comment: Boolean = false,
        options: PostOptions? = null,
        /** 附件串（12.11 表情包上传：多附件 `\t` 拼接），原样回传；null 不下发。 */
        attachmentsRaw: String? = null,
        /** 附件校验串（`attachments_check`），与 [attachmentsRaw] 配对。 */
        checkRaw: String? = null,
    ): SendReplyResult = withContext(Dispatchers.IO) {
        val query = buildMap {
            put("action", "reply")
            put("fid", fid.toString())
            put("tid", tid.toString())
            if (pid > 0) put("pid", pid.toString())
            if (comment) put("comment", "1")
            put("step", "2")
            put("__output", "8")
        }
        val body = buildMap {
            put("post_content", GbkSafe.encodeNotGbk(content))
            // @提及：从原始正文提取 [@用户名]，tab 分隔（官方 post.js:3564-3579,3638）
            mentionOf(content)?.let { put("mention", it) }
            put("nojump", "1")
            put("lite", "htmljs")
            attachmentsRaw?.let { put("attachments", it) }
            checkRaw?.let { put("attachments_check", it) }
            putOptions(options, isNewTopic = false, isModify = false, allowHidden = !comment)
            put("__inchst", "UTF8")
        }
        val raw = client.postRaw("/post.php", query, body, DecodeMode.GB18030)
        val env = Envelope.parse(raw)
        val messageBlock = (env.element as? JsonObject)?.obj("__MESSAGE")
        val message0 = messageBlock?.str("0")
        val text = messageBlock?.str("1") ?: ""
        val jump = messageBlock?.str("6")

        val success = message0.isNullOrEmpty()
        if (!success && text.isBlank()) {
            throw NgaApiException.ApiError(
                httpCode = null,
                code = null,
                detail = (env.element as? JsonObject)?.obj("error")?.str("0") ?: message0,
            )
        }
        SendReplyResult(
            success = success,
            message = text.ifBlank { message0 ?: "" },
            newPid = jump?.let { Regex("""#pid(\d+)Anchor""").find(it)?.groupValues?.get(1)?.toLongOrNull() },
        )
    }

    /**
     * 按作用域把 [options] 折进表单；[isNewTopic] / [isModify] 控制各开关是否生效。
     * 全关 / null 时不写任何选项字段。
     *
     * 回复仅一次走 `tpic_misc_bit1=1073741824`（2026-12-16 PostApi.md 裁决对齐官方 JS 与旧 App）。
     */
    private fun MutableMap<String, String>.putOptions(
        options: PostOptions?,
        isNewTopic: Boolean,
        isModify: Boolean,
        allowHidden: Boolean = true,
    ) {
        options ?: return
        // 隐藏：三态（0 不改变不下发 / 1 隐藏 / 2 取消隐藏）；new / reply / quote / modify 均适用，
        // 贴条（comment=1）由调用方以 allowHidden=false 排除。
        if (allowHidden && options.hidden != PostHidden.NOT_CHANGE) put("hidden", options.hidden.value.toString())
        // 匿名：编辑态官方禁用（`post.js:1923` 的 `mode!=__MODIFY` 分支），丢弃不下发
        if (options.anonymous && !isModify) put("anony", "1")
        // 回复仅一次：官方/旧 App 口径，把 2^30 位写进 tpic_misc_bit1；仅新主题，旧字段 reply_once 不再发送
        if (options.replyOnce && isNewTopic) {
            put("tpic_misc_bit1", TPIC_MISC_BIT1_REPLY_ONCE.toString())
        }
        // 同步动态：`post_opt` 位，仅回复 / 引用；编辑态也不发
        if (!isModify) postOptValue(options, isNewTopic)?.let { put("post_opt", it.toString()) }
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
