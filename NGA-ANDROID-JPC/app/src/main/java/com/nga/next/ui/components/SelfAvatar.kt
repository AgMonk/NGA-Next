package com.nga.next.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nga.next.app.AppContainer
import com.nga.next.data.UnameDecoder
import com.nga.next.ui.user.UserAvatar
import com.nga.webapi.api.UserApi

/**
 * 当前账号头像缓存的头像串（`ucp get` 的 `avatar`）。
 *
 * 只放进程内存：头像换不换得看会员换脸，冷启动重取一次 `ucp` 就够，
 * 不值得落盘再多一处要失效的缓存。键是 uid，多账号切换各存各的。
 */
private val selfAvatarCache = java.util.concurrent.ConcurrentHashMap<Long, String>()

/**
 * 首屏左上角的「当前账号头像」入口（15.2）。
 *
 * 旧 App 那个位置的返回键点了只会 `finish()`（`AbstractBindingActivity` 里写死的
 * `toolbar.setNavigationOnClickListener { finish() }`），首屏按它等于退出 App；
 * 这里换成头像：点自己 → 用户中心，未登录 → 账号页去登录。
 *
 * 用户名先用本地账号表（[com.nga.next.data.AccountRepository.accounts]）里的 `uname` 占位，
 * 头像要等一次 `ucp get`；取不到就一直是用户名首字占位，不弹错。
 */
@Composable
fun SelfAvatar(
    container: AppContainer,
    onOpenSelf: (Long) -> Unit,
    onNeedLogin: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
) {
    // 冷启动先吃 MMKV 里的上次登录 uid，别等 Room 首帧（与 AccountRepository 的说明一致）
    val uid by container.accountRepository.activeUid
        .collectAsState(initial = container.accountRepository.cachedUid)
    val accounts by container.accountRepository.accounts.collectAsState(initial = emptyList())
    val uname = accounts.firstOrNull { it.uid == uid }
        ?.let { row -> UnameDecoder.decode(row.uname).ifBlank { "UID ${row.uid}" } }
    val avatar = rememberSelfAvatar(container, uid)

    Box(
        modifier = modifier
            .size(size + 12.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button) {
                val self = uid
                if (self != null && self > 0) onOpenSelf(self) else onNeedLogin()
            }
            .padding(6.dp),
    ) {
        UserAvatar(
            avatar = avatar,
            size = size,
            placeholderText = uname ?: "我",
        )
    }
}

/**
 * 一次进程内只取一次自己的头像：`ucp` 有限流，首页每次重组都发请求会被打成 403。
 * 失败就返回 null（占位头像），不做重试——下次冷启动再说。
 */
@Composable
private fun rememberSelfAvatar(container: AppContainer, uid: Long?): String? {
    var avatar by remember(uid) { mutableStateOf(uid?.let { selfAvatarCache[it] }) }
    LaunchedEffect(uid) {
        val self = uid ?: return@LaunchedEffect
        if (self <= 0 || selfAvatarCache.containsKey(self)) return@LaunchedEffect
        val detail = runCatching { UserApi(container.ngaClient).info(self) }.getOrNull()
            ?: return@LaunchedEffect
        selfAvatarCache[self] = detail.avatar
        avatar = detail.avatar
    }
    return avatar
}