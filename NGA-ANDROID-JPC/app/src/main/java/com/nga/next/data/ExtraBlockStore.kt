package com.nga.next.data

/**
 * 额外屏蔽配置存取（A04）。
 *
 * 抽成接口只为一件事：VM / 单测不碰 MMKV（`MMKV.defaultMMKV()` 需要 Android）；
 * 生产实现见 [com.nga.next.mmkv.ExtraBlockPrefs]。纯客户端，不发服务端写接口。
 */
interface ExtraBlockStore {

    /** 当前全部额外屏蔽配置；空配置返回空列表。 */
    fun config(): ExtraBlockConfig

    /** 整份替换配置（调用方负责去重；空配置即清空）。 */
    fun replaceAll(config: ExtraBlockConfig)
}
