/*
 * 头像形状（16.4）纯函数单测：`avatarShapeOf` 的兜底回落与 key 命中、枚举 round-trip。
 *
 * 不碰 Compose 状态（`AvatarStyleState` 初始化读 MMKV，依赖 Android 环境），
 * 只覆盖 `avatarShapeOf` 这层纯解析；形状 → `Shape` 的映射在 `AvatarShape.toShape()`。
 */

package com.nga.next.ui.user

import org.junit.Assert.assertEquals
import org.junit.Test

class AvatarStyleTest {

    @Test
    fun `null key 回落圆形`() {
        assertEquals(AvatarShape.CIRCLE, avatarShapeOf(null))
    }

    @Test
    fun `空串回落圆形`() {
        assertEquals(AvatarShape.CIRCLE, avatarShapeOf(""))
    }

    @Test
    fun `空白串回落圆形`() {
        assertEquals(AvatarShape.CIRCLE, avatarShapeOf("   "))
    }

    @Test
    fun `未知 key 回落圆形`() {
        assertEquals(AvatarShape.CIRCLE, avatarShapeOf("hexagon"))
    }

    @Test
    fun `circle 命中圆形`() {
        assertEquals(AvatarShape.CIRCLE, avatarShapeOf("circle"))
    }

    @Test
    fun `square 命中方形原图`() {
        assertEquals(AvatarShape.SQUARE, avatarShapeOf("square"))
    }

    @Test
    fun `rounded 命中圆角方形`() {
        assertEquals(AvatarShape.ROUNDED, avatarShapeOf("rounded"))
    }

    @Test
    fun `key 两侧空白也能命中对应形状`() {
        assertEquals(AvatarShape.SQUARE, avatarShapeOf(" square "))
    }

    @Test
    fun `枚举 key round trip 还原自身`() {
        AvatarShape.entries.forEach { shape ->
            assertEquals(shape, avatarShapeOf(shape.key))
        }
    }
}
