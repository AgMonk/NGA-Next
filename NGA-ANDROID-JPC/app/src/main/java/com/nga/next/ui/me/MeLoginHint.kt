package com.nga.next.ui.me

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 「我的」各登录态页面的统一未登录空态。
 *
 * 对齐 nga-kot：旧 App 进页面后再提示登录，而不是点一下就跳账号页；这里给一句说明 +
 * 「去登录」按钮，回调外层路由（[com.nga.next.routes.MeScreen] 的 `onNeedLogin`）。
 */
@Composable
fun MeLoginHint(
    onNeedLogin: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "登录后可查看",
    detail: String = "登录账号后，这里会展示签到、任务、关注与屏蔽相关内容。",
) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = detail,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onNeedLogin) { Text("去登录") }
    }
}
