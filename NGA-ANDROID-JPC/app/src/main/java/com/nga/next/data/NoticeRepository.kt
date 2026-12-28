package com.nga.next.data

import com.nga.webapi.api.NoticeApi
import com.nga.webapi.model.NoticeBox

/** 提醒消息（9.1–9.3）仓库：拉取三分类信箱 + 清空远程。抽接口为了 VM 状态机可测。 */
interface NoticeRepository {

    /** 全量拉取（服务端无增量，§9.21.1）；已按官方 tab 规则归并成三分类。 */
    suspend fun getAll(): NoticeBox

    /**
     * 清空远程提醒（9.2「清空远程」档）：**不可逆**，成功响应未实测（P3）——
     * 只透传错误；调用方必须先完成本地水位推进。
     */
    suspend fun clearRemote(): String
}

class DefaultNoticeRepository(private val api: NoticeApi) : NoticeRepository {

    override suspend fun getAll(): NoticeBox = api.getAll()

    override suspend fun clearRemote(): String = api.clear()
}