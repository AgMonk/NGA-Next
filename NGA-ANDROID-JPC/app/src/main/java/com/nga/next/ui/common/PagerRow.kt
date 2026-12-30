package com.nga.next.ui.common

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 显式翻页条（「上一页 / 第 N 页 / 下一页」）。
 *
 * 原挂在 `ui/user/UserTopicList.kt`（随用户主题列表行的简化实现一起下线），
 * 现在独立放在 `ui/common`：TA 的主题/回复页与后续列表页共用同一套翻页按钮，
 * 不再各页抄一份。
 */
@Composable
internal fun PagerRow(
    page: Int,
    hasPrev: Boolean,
    hasNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(onClick = onPrev, enabled = hasPrev) { Text("上一页") }
        Text("第 $page 页", modifier = Modifier.padding(horizontal = 12.dp))
        OutlinedButton(onClick = onNext, enabled = hasNext) { Text("下一页") }
    }
}
