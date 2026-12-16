package com.nga.next.ui.user

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.nga.next.mmkv.SettingsStore

/**
 * 头像裁切形状（追踪表 16.4：头像显示（方形 / 完整））。
 *
 * 照旧 App 观感：旧 App 头像走 `RequestOptions().circleCrop()`，是圆形裁切，所以默认 [CIRCLE]；
 * 升级后老用户的头像观感不变。方形档不做裁切，原图按 `ContentScale.Crop` 铺满头像框。
 */
enum class AvatarShape(
    /** 落盘 key（写入 MMKV；未知值由 [avatarShapeOf] 兜底回默认档）。 */
    val key: String,
    /** 设置页选择器主文案。 */
    val label: String,
) {
    /** 圆形裁切（默认，照旧 App `circleCrop()`）。 */
    CIRCLE("circle", "圆形（裁切）"),

    /** 方形原图：不裁切，铺满头像框。 */
    SQUARE("square", "方形（原图）"),

    /** 圆角方形：介于圆形与方形之间的备用档。 */
    ROUNDED("rounded", "圆角方形"),
    ;
}

/**
 * 落盘 key → [AvatarShape]。
 *
 * null / 空串 / 空白串 / 未知 key 一律回落 [AvatarShape.CIRCLE]：老版本升级后 MMKV 里没有
 * 这个键，或将来 key 被清理，都保持现在的圆形观感，不会退化成方形。
 */
internal fun avatarShapeOf(key: String?): AvatarShape =
    AvatarShape.entries.firstOrNull { it.key == key?.trim() } ?: AvatarShape.CIRCLE

/**
 * 当前头像形状的可观察状态（写法同 [com.nga.next.ui.theme.ThemeState]）。
 *
 * 读取：首次从 [SettingsStore.avatarShape] 反序列化；写入：[select] 同时落 MMKV 与更新
 * Compose 状态。`UserAvatar` 默认取 [current]，6+ 处调用点不用逐个改，全局头像随设置一起换。
 */
object AvatarStyleState {

    /** 当前生效的头像形状；private set 只允许走 [select]，保证 MMKV 与状态不漂移。 */
    var current: AvatarShape by mutableStateOf(avatarShapeOf(SettingsStore.avatarShape))
        private set

    /** 选中新形状：写 MMKV，再更新可观察状态触发重组。 */
    fun select(shape: AvatarShape) {
        SettingsStore.avatarShape = shape.key
        current = shape
    }
}

/**
 * 头像形状 → Compose 裁切形状（纯函数，便于单独核对映射分支）。
 *
 * - [AvatarShape.CIRCLE] → [CircleShape]（照旧 App 圆形裁切）；
 * - [AvatarShape.SQUARE] → [RectangleShape]（不裁切，原图铺满）；
 * - [AvatarShape.ROUNDED] → [RoundedCornerShape]（8dp 圆角方形）。
 */
fun AvatarShape.toShape(): Shape = when (this) {
    AvatarShape.CIRCLE -> CircleShape
    AvatarShape.SQUARE -> RectangleShape
    AvatarShape.ROUNDED -> RoundedCornerShape(8.dp)
}
