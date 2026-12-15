package com.nga.next.ui.user

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nga.next.ui.image.LocalAttachBase
import com.nga.next.ui.image.NgaImageUrl

/** 旧 App `item_reply.xml` 的头像尺寸。 */
val FloorAvatarSize: Dp = 62.dp

/**
 * 楼层头像，对齐旧 App：**圆形裁剪**（旧 App 是 `RequestOptions().circleCrop()`）。
 *
 * - 头像串按 [NgaImageUrl.avatarUrls] 归一（多张取第一张、`|.a` 变体、http→https）；
 * - 站内图床首节点失败时换下一个（与正文图片同一套轮换）；
 * - 没有头像（游客视角 `avatar` 是空串，匿名用户也没头像）时显示用户名首字占位，
 *   **不补人形图标**：Material 图标库没进依赖，首字占位更接近旧 App 的「无头像」观感。
 */
@Composable
fun UserAvatar(
    avatar: String?,
    modifier: Modifier = Modifier,
    size: Dp = FloorAvatarSize,
    placeholderText: String? = null,
    /** `bid=111` 道具隐藏头像时为 true：只留一块空占位，保持左列宽度不跳动。 */
    hidden: Boolean = false,
) {
    val context = LocalContext.current
    val attachBase = LocalAttachBase.current
    val candidates = remember(avatar, attachBase) { NgaImageUrl.avatarUrls(avatar, attachBase) }
    val placeholder = Modifier
        .size(size)
        .clip(CircleShape)
        .background(MaterialTheme.colorScheme.surfaceVariant)

    if (hidden) {
        Box(modifier = placeholder.then(modifier))
        return
    }

    if (candidates.isEmpty()) {
        AvatarPlaceholder(text = placeholderText, size = size, modifier = placeholder.then(modifier))
        return
    }

    var index by remember(candidates) { mutableIntStateOf(0) }
    SubcomposeAsyncImage(
        model = ImageRequest.Builder(context).data(candidates.getOrNull(index)).crossfade(true).build(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(CircleShape),
        loading = { AvatarPlaceholder(text = placeholderText, size = size) },
        error = {
            // 有备用节点就静默换一个，全部失败才留占位
            if (index < candidates.lastIndex) {
                LaunchedEffect(index) { index += 1 }
            }
            AvatarPlaceholder(text = placeholderText, size = size)
        },
    )
}

@Composable
private fun AvatarPlaceholder(text: String?, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text?.trim()?.take(1)?.takeIf { it.isNotEmpty() } ?: "?",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
