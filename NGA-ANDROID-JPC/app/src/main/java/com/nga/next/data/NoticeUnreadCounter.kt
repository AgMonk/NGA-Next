package com.nga.next.data

import com.nga.next.mmkv.MmkvNoticeCache
import com.nga.next.mmkv.MmkvNoticeReadStore
import com.nga.next.mmkv.MmkvNoticeWatermark
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 顶栏提醒按钮的数字角标数据源（当前登录账号的本地未读条数）。
 *
 * 口径与提醒页一致：合并缓存按清空水位过滤、再排除本地已读 key。
 * 刷新时机：顶栏进入页面、账号切换、提醒页查询/标已读/全部已读/清空、后台轮询合并后。
 */
object NoticeUnreadCounter {

    private val _count = MutableStateFlow(0)
    val count: StateFlow<Int> = _count.asStateFlow()

    fun refresh(uid: Long?) {
        if (uid == null || uid <= 0L) {
            _count.value = 0
            return
        }
        val box = MmkvNoticeCache.load(uid)
        val watermark = MmkvNoticeWatermark.get(uid)
        val readKeys = MmkvNoticeReadStore.load(uid).keys
        _count.value = unreadNoticeItems(box, watermark, readKeys).size
    }
}