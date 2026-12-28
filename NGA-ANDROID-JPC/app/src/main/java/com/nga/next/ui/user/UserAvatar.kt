package com.nga.next.ui.user

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nga.next.R
import com.nga.next.ui.image.LocalAttachBase
import com.nga.next.ui.image.NgaImageUrl

/** 旧 App `item_reply.xml` 的头像尺寸。 */
val FloorAvatarSize: Dp = 62.dp

/**
 * 楼层头像，对齐旧 App：默认**圆形裁剪**（旧 App 是 `RequestOptions().circleCrop()`）。
 *
 * 裁切形状由 [AvatarStyleState.current] 统一决定（16.4 设置页「头像显示」）：圆形 / 方形原图 /
 * 圆角方形；各页面调用点不用逐个传参，设置一改全局头像一起跟随。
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
    /** 头像裁切形状；默认读可观察状态 [AvatarStyleState.current]，全局跟随设置。 */
    shape: AvatarShape = AvatarStyleState.current,
) {
    val context = LocalContext.current
    val attachBase = LocalAttachBase.current
    val candidates = remember(avatar, attachBase) { NgaImageUrl.avatarUrls(avatar, attachBase) }
    val avatarShape = shape.toShape()
    val placeholder = Modifier
        .size(size)
        .clip(avatarShape)
        .background(MaterialTheme.colorScheme.surfaceVariant)

    if (hidden) {
        Box(modifier = placeholder.then(modifier))
        return
    }

    if (candidates.isEmpty()) {
        AvatarPlaceholder(text = placeholderText, size = size, shape = avatarShape, modifier = placeholder.then(modifier))
        return
    }

    var index by remember(candidates) { mutableIntStateOf(0) }
    SubcomposeAsyncImage(
        model = ImageRequest.Builder(context).data(candidates.getOrNull(index)).crossfade(true).build(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(avatarShape),
        loading = { AvatarPlaceholder(text = placeholderText, size = size, shape = avatarShape) },
        error = {
            // 有备用节点就静默换一个，全部失败才留占位
            if (index < candidates.lastIndex) {
                LaunchedEffect(index) { index += 1 }
            }
            AvatarPlaceholder(text = placeholderText, size = size, shape = avatarShape)
        },
    )
}

/**
 * 匿名楼层占位头像：间谍图标（礼帽 + 眼镜 + 领口），与 web-vite 的 `.avatar-spy` 同一套 SVG 造型。
 *
 * 匿名楼（`authorid < 0`）没有真实头像，也不可跳用户中心；裁切形状仍跟随全局头像设置，
 * 底色/图标色沿用普通头像占位，暗色模式下自动适配。
 */
@Composable
fun AnonymousSpyAvatar(
    modifier: Modifier = Modifier,
    size: Dp = FloorAvatarSize,
    shape: AvatarShape = AvatarStyleState.current,
) {
    val avatarShape = shape.toShape()
    Box(
        modifier = modifier
            .size(size)
            .clip(avatarShape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_anonymous_spy),
            contentDescription = "匿名",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(size * 0.6f),
        )
    }
}

@Composable
private fun AvatarPlaceholder(
    text: String?,
    size: Dp,
    shape: Shape,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text?.trim()?.take(1)?.takeIf { it.isNotEmpty() } ?: "?",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
