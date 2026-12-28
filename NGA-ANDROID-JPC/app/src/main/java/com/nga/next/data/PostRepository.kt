package com.nga.next.data

import com.nga.webapi.api.PostApi
import com.nga.webapi.model.AttachItem

/** 发新主题（12.1/12.2/12.5）仓库。抽接口为了 VM 状态机可测。 */
interface PostRepository {

    /** 发帖准备（12.1）：`auth`/`cost_info`/版面名。 */
    suspend fun prepareNew(fid: Long): PostApi.PreparedNew

    /** 版面主题分类（12.5）：失败静默空列表（可选增强）。 */
    suspend fun topicKeys(fid: Long): List<PostApi.TopicKey>

    /**
     * 发新主题（12.2）：成功回新 tid；失败回服务端原文（39:/2048:）。
     * `attachmentsRaw`/`checkRaw` 非空时原样回传（12.4 上传响应，多附件 `\t` 拼接）。
     * `options` 为发帖开关（隐藏 / 匿名 / 单贴 / 同步动态），null 等价全关。
     */
    suspend fun sendNew(
        fid: Long,
        subject: String,
        content: String,
        attachmentsRaw: String? = null,
        checkRaw: String? = null,
        options: PostApi.PostOptions? = null,
    ): PostApi.SendNewResult

    /** 编辑准备（12.3）：正常编辑预填原文；超时楼回 modifyAppend（1=末尾/2=开头）+ contentOrg。 */
    suspend fun prepareModify(tid: Long, pid: Long): PostApi.PreparedModify

    /** 保存编辑（12.3）：`appendMode` 非 null 时 [content] 只带追加部分；attachments 是追加语义。 */
    suspend fun sendModify(
        tid: Long,
        pid: Long,
        fid: Long,
        subject: String,
        content: String,
        appendMode: Int?,
        attachmentsRaw: String? = null,
        checkRaw: String? = null,
        options: PostApi.PostOptions? = null,
    ): PostApi.SendModifyResult

    /** 上传附件（12.4）：multipart 到 [attachUrl]（prepare 给的绝对地址）。 */
    suspend fun uploadAttachment(attachUrl: String, auth: String, fid: Long, fileName: String, bytes: ByteArray, contentType: String): PostApi.UploadedAttachment

    /** 删除附件（12.4）：[name] 是落盘文件名全名；游离附件服务端拒绝原话透传。 */
    suspend fun deleteAttachment(name: String, tid: Long, pid: Long): String

    /**
     * 最近附件（12.6，`get_recent_attach`）：本主题内当前账号最近上传的附件，回复 / 编辑表单
     * 附件区懒加载复用。只读查询、无副作用；接口层失败静默返回空列表，调用方不阻塞表单。
     */
    suspend fun recentAttach(tid: Long): List<AttachItem>
}

class DefaultPostRepository(private val api: PostApi) : PostRepository {

    override suspend fun prepareNew(fid: Long): PostApi.PreparedNew = api.prepareNew(fid)

    override suspend fun topicKeys(fid: Long): List<PostApi.TopicKey> = api.topicKeys(fid)

    override suspend fun sendNew(
        fid: Long,
        subject: String,
        content: String,
        attachmentsRaw: String?,
        checkRaw: String?,
        options: PostApi.PostOptions?,
    ): PostApi.SendNewResult = api.sendNew(fid, subject, content, attachmentsRaw, checkRaw, options)

    override suspend fun prepareModify(tid: Long, pid: Long): PostApi.PreparedModify =
        api.prepareModify(tid, pid)

    override suspend fun sendModify(
        tid: Long,
        pid: Long,
        fid: Long,
        subject: String,
        content: String,
        appendMode: Int?,
        attachmentsRaw: String?,
        checkRaw: String?,
        options: PostApi.PostOptions?,
    ): PostApi.SendModifyResult = api.sendModify(
        tid, pid, fid, subject, content, appendMode, attachmentsRaw, checkRaw, options,
    )

    override suspend fun uploadAttachment(
        attachUrl: String,
        auth: String,
        fid: Long,
        fileName: String,
        bytes: ByteArray,
        contentType: String,
    ): PostApi.UploadedAttachment = api.uploadAttachment(attachUrl, auth, fid, fileName, bytes, contentType)

    override suspend fun deleteAttachment(name: String, tid: Long, pid: Long): String =
        api.deleteAttachment(name, tid, pid)

    override suspend fun recentAttach(tid: Long): List<AttachItem> = api.recentAttach(tid)
}
