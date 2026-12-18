package com.nga.next.ui.notice

import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nga.next.app.AppContainer
import com.nga.next.data.NoticeUnreadCounter
import com.nga.next.ui.components.NgaIcons

/**
 * 顶栏提醒消息按钮：有本地未读提醒时在图标右上角显示数字角标。
 * 进入页面/切换账号时从本地缓存重新计算一次，之后跟随 [NoticeUnreadCounter] 实时更新。
 */
@Composable
fun NoticeActionButton(
    container: AppContainer,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uid by container.accountRepository.activeUid.collectAsState(
        initial = container.accountRepository.cachedUid,
    )
    val unread by NoticeUnreadCounter.count.collectAsStateWithLifecycle()

    LaunchedEffect(uid) { NoticeUnreadCounter.refresh(uid) }

    IconButton(onClick = onClick, modifier = modifier) {
        BadgedBox(
            badge = {
                if (unread > 0) {
                    Badge { Text(if (unread > 99) "99+" else unread.toString()) }
                }
            },
        ) {
            Icon(NgaIcons.Notifications, contentDescription = "提醒")
        }
    }
}