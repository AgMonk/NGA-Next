package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.GbkSafe
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.requireOk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * 快速回复 / 引用 / 评论贴条（7.18，`PostApi.md` #1/#2 + `00-conventions.md` §9.43）。
 *
 * 契约要点（均为实测）：
 * - **prepare 不能带 `step`**：`step=2` 落在 query 会被当成提交（`2048:内容过短或过长`）；
 *   `action/fid/tid/pid/comment` 放 **body**、`__output=8&__inchst=UTF8` 放 query，返回纯 JSON（GBK 字节）；
 * - **`content` 预填是服务端行为**：`reply`+pid → `[b]Reply to …[/b]` 脚手架；`quote`+pid → 完整
 *   `[quote]…[/quote]` 块（**不稳定契约**：曾观测到空串，客户端「有就用、无则不拼」）；`comment` 为空；
 * - **sendPost 不能走 `requireOk`**：成功响应里 `error.0` 也可能有值（`:发贴完毕 …`），
 *   成功判定统一看 `data.__MESSAGE[0] == ""`（失败为非空码）；`__MESSAGE[1]` 是提示文案、
 *   `__MESSAGE[6]` 是跳转链接（回复场景 `…page=e#pid<PID>Anchor`，从中解析新 pid）；
 * - **发言间隔对 prepare 同样生效**（`39:你在N秒后方可发言`，约 30~45s），失败文案原样透出；
 * - 贴条（comment=1）正文上限 420 字符（web-vite 同口径，客户端预校验放 UI 层）。
 */
class TopicReplyApi(private val client: NgaClient) {

    /** 发帖动作（本 API 只覆盖快速回复三态；新主题/编辑走完整 PostApi）。 */
    enum class QuickAction(val value: String) {
        REPLY("reply"),
        QUOTE("quote"),

        /**
         * 贴条（楼中楼评论）。
         *
         * **不是 `action=comment`**：实测 `action=comment` 一律回 `2048:未指定操作`（2026-12-15
         * 对 `tid=48111382` 直连复现）。官方 `commonui.comment` 走的是
         * `action=reply&comment=1`（`common.js:178740`、web-vite `CommentDialog.vue:102`），
         * 服务端靠 `comment=1` 区分贴条，与「回复」共用 `action=reply`。
         */
        COMMENT("reply"),
    }

    /**
     * prepare 的结果：`content` 是服务端预填（可能为空），UI 拿它当初始正文。
     *
     * [auth] / [attachUrl] / [existing] / [fid] 对齐旧 App `PostActivity` 的回复模式：
     * 回复页同样挂附件面板（本次上传 / 已有附件），上传校验码与上传端点取自 prepare。
     */
    data class PreparedReply(
        val action: String,
        /** 服务端预填正文（quote 的引用块 / reply 的脚手架）；空串=自己拼。 */
        val content: String,
        /** 官方不渲染的计费说明（贴条回复 1 银币 等），SPA 自行展示。 */
        val costInfo: String,
        /** 官方红字（warning）。 */
        val warning: String,
        /** 版面 id（prepare 回包优先，缺失回退请求值）。 */
        val fid: Long = 0L,
        /** 上传校验码（附件上传用）。 */
        val auth: String = "",
        /** 附件上传端点（如 `https://img8.nga.cn/attach.php`）。 */
        val attachUrl: String = "",
        /** 已有附件（prepare 的 `attachs`，墓碑行已过滤）。 */
        val existing: List<PostApi.ExistingAttachment> = emptyList(),
        /** 服务端预填标题（reply 场景通常为空）。 */
        val title: String = "",
    )

    /** sendPost 结果；`success=false` 时 [message] 是服务端原文（如 39: 发言间隔）。 */
    data class SendResult(
        val success: Boolean,
        val message: String,
        /** 回复场景解析出的新楼层 pid（`#pid<PID>Anchor`）；解析不到为 null。 */
        val newPid: Long?,
    )

    /** prepare（7.18 弹窗打开时调用；签名与发帖间隔失败原样上抛）。 */
    suspend fun prepare(
        action: QuickAction,
        fid: Long,
        tid: Long,
        pid: Long,
        comment: Boolean = false,
    ): PreparedReply = withContext(Dispatchers.IO) {
        val query = buildMap {
            put("__output", "8")
            put("__inchst", "UTF8")
        }
        val body = buildMap {
            put("action", action.value)
            put("fid", fid.toString())
            put("tid", tid.toString())
            put("pid", pid.toString())
            if (comment) put("comment", "1")
            put("__output", "8")
        }
        val raw = client.postRaw("/post.php", query, body, DecodeMode.GB18030)
        val env = Envelope.parse(raw).requireOk(raw)
        val d = env.element as? JsonObject ?: throw NgaApiException.ParseError("prepare data：$raw")
        PreparedReply(
            action = action.value,
            content = d.str("content") ?: "",
            costInfo = d.str("cost_info") ?: "",
            warning = d.str("warning") ?: "",
            fid = d.str("fid")?.toLongOrNull() ?: fid,
            auth = d.str("auth") ?: "",
            attachUrl = d.str("attach_url") ?: "",
            existing = PostApi(client).parseExistingAttachments(d["attachs"]),
            // 回复 prepare 通常不回 subject/title；两者都兼容，缺失为空串
            title = d.str("title") ?: d.str("subject") ?: "",
        )
    }

    /** sendPost（7.18 提交）。失败（含发言间隔/内容过短）返回 `success=false` + 服务端文案。 */
    suspend fun send(
        action: QuickAction,
        fid: Long,
        tid: Long,
        pid: Long,
        comment: Boolean = false,
        content: String,
        options: PostApi.PostOptions? = null,
        /** 标题（reply 旧 App 同样带 `post_subject`）；空串不下发。 */
        title: String = "",
        /** 本轮上传的附件串（多附件 `\t` 拼接），原样回传；null 不下发。 */
        attachmentsRaw: String? = null,
        /** 附件校验串（`attachments_check`），与 [attachmentsRaw] 配对。 */
        checkRaw: String? = null,
    ): SendResult = withContext(Dispatchers.IO) {
        val query = buildMap {
            put("action", action.value)
            put("fid", fid.toString())
            put("tid", tid.toString())
            if (pid > 0) put("pid", pid.toString())
            if (comment) put("comment", "1")
            put("step", "2")
            put("__output", "8")
        }
        val body = buildMap {
            if (title.isNotBlank()) put("post_subject", title)
            put("post_content", GbkSafe.encodeNotGbk(content))
            // @提及：从原始正文提取 [@用户名]，tab 分隔（官方 post.js:3564-3579,3638）
            PostApi.mentionOf(content)?.let { put("mention", it) }
            put("nojump", "1")
            put("lite", "htmljs")
            attachmentsRaw?.let { put("attachments", it) }
            checkRaw?.let { put("attachments_check", it) }
            // 回复作用域：匿名可下发；同步动态并入 post_opt 位；隐藏三态回复/引用可下发（贴条不带）；单贴回复仅新主题
            options?.let { opt ->
                if (opt.anonymous) put("anony", "1")
                if (!comment && opt.hidden != PostApi.PostHidden.NOT_CHANGE) {
                    put("hidden", opt.hidden.value.toString())
                }
                if (!comment && opt.followPush) put("post_opt", OPT_REPLY_FOLLOW_PUSH.toString())
            }
            put("__inchst", "UTF8")
        }
        val raw = client.postRaw("/post.php", query, body, DecodeMode.GB18030)
        // 不能 requireOk：成功响应里 error.0 也可能有值（`:发贴完毕 …`）
        val env = Envelope.parse(raw)
        // Envelope.parse 已剥 data 信封：element = data 内容（__MESSAGE 在顶层，dump 实测）
        val messageBlock = (env.element as? JsonObject)?.obj("__MESSAGE")
        val message0 = messageBlock?.str("0")
        val text = messageBlock?.str("1") ?: ""
        val jump = messageBlock?.str("6")

        val success = message0.isNullOrEmpty()
        if (!success && text.isBlank()) {
            // __MESSAGE[0] 非空且没有可读文案：透出原始错误（error.0 / __MESSAGE.0）
            throw NgaApiException.ApiError(
                httpCode = null,
                code = null,
                detail = (env.element as? JsonObject)?.obj("error")?.str("0") ?: message0,
            )
        }
        SendResult(
            success = success,
            message = text.ifBlank { message0 ?: "" },
            newPid = jump?.let { Regex("""#pid(\d+)Anchor""").find(it)?.groupValues?.get(1)?.toLongOrNull() },
        )
    }

    private companion object {
        /** `post_opt` 位：同步动态并通知我（与 [PostApi] 同口径，`_OPT_REPLY_FOLLOW_PUSH = 8192`）。 */
        const val OPT_REPLY_FOLLOW_PUSH = 8192

        private fun JsonObject.str(key: String): String? {
            val p = this[key] as? JsonPrimitive ?: return null
            // §5.3 空串归一：Envelope 把 `:""` 改写成 JSON null，JsonNull.content 是 "null" 字符串
            if (p is kotlinx.serialization.json.JsonNull) return null
            if (p.isString && p.content.isBlank()) return null
            return p.content
        }

        private fun JsonObject.obj(key: String): JsonObject? =
            this[key] as? JsonObject
    }
}
