package com.nga.next.data

import com.nga.webapi.api.PostApi

/**
 * 12.11 第三方表情包上传仓库：复用既有发帖 / 附件链路。
 *
 * - 先 `prepareReply`（`action=reply` 只读 prepare）取附件上传所需 `auth` / `attach_url`；
 * - 逐张 `uploadAttachment`；
 * - 提交回复时把各附件 `attachments` / `attachments_check` 用 `\t` 拼接回传，
 *   正文是 `[code]` 包裹的分类 JSON。
 *
 * 抽接口为了 VM 状态机可测（与 [PostRepository] 同口径）。
 */
interface EmoteUploadRepository {

    /** 回复准备：取附件上传所需校验码 / 上传端点 / 版面 fid。 */
    suspend fun prepareReply(tid: Long, fid: Long, pid: Long): PostApi.PreparedReplyAttach

    /** 上传附件（12.4）：multipart 到 prepare 给的 [attachUrl]。 */
    suspend fun uploadAttachment(
        attachUrl: String,
        auth: String,
        fid: Long,
        fileName: String,
        bytes: ByteArray,
        contentType: String,
    ): PostApi.UploadedAttachment

    /** 发布回复（12.11）：[attachmentsRaw] / [checkRaw] 为多附件 `\t` 拼接的串。 */
    suspend fun sendReply(
        fid: Long,
        tid: Long,
        content: String,
        attachmentsRaw: String?,
        checkRaw: String?,
    ): PostApi.SendReplyResult
}

/** 默认实现：直接委托 [PostApi]。 */
class DefaultEmoteUploadRepository(private val api: PostApi) : EmoteUploadRepository {

    override suspend fun prepareReply(tid: Long, fid: Long, pid: Long) =
        api.prepareReplyAttach(tid = tid, fid = fid, pid = pid)

    override suspend fun uploadAttachment(
        attachUrl: String,
        auth: String,
        fid: Long,
        fileName: String,
        bytes: ByteArray,
        contentType: String,
    ): PostApi.UploadedAttachment =
        api.uploadAttachment(attachUrl, auth, fid, fileName, bytes, contentType)

    override suspend fun sendReply(
        fid: Long,
        tid: Long,
        content: String,
        attachmentsRaw: String?,
        checkRaw: String?,
    ): PostApi.SendReplyResult =
        api.sendReply(
            fid = fid,
            tid = tid,
            pid = 0L,
            content = content,
            attachmentsRaw = attachmentsRaw,
            checkRaw = checkRaw,
        )
}
