package com.nga.next.data

import com.nga.webapi.api.ForumApi

/**
 * 收藏同步（3.5，`ForumApi.favorSync` 封装）：跨端收藏状态不一致时，以服务端为准对齐本地收藏夹。
 *
 * 薄封装一层：生产装配持有 [ForumApi]，VM 测试接缝只依赖一个 suspend lambda（[toSyncAction]）。
 * manager 不存状态；状态机 / 防重入 / 错误文案归一由 VM 负责。
 *
 * 契约（ForumApi.md §8，静态推导、未实测）：`POST nuke.php?__lib=forum_favor2&__act=forum_favor&action=sync`，
 * 成功回执由 `writeFavor` 归一为服务端文案；拿不到文案时回空串，由 VM 回落默认提示。
 */
class FavorSyncManager(private val api: ForumApi) {

    /** 触发一次收藏同步；返回服务端文案（可能为空串）。 */
    suspend fun sync(): String = api.favorSync()

    /** 给 VM 注入的可调用接缝：闭包持有本 manager，不把 [ForumApi] 暴露到 VM 层。 */
    fun toSyncAction(): suspend () -> String = { sync() }
}
