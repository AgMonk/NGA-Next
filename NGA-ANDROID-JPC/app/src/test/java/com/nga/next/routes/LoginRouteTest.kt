package com.nga.next.routes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 未登录引导路由：所有「去登录」入口统一落到设置-账号分页（旧 `Screen.Account` 已废弃），
 * 并作为压栈页保留来源屏——返回（系统返回键 / 顶栏箭头）回到原来的页面。
 */
class LoginRouteTest {

    @Test
    fun `未登录引导统一落到设置账号分页并保留来源`() {
        val target = loginRoute(Screen.Home) as Screen.Settings
        assertEquals(1, target.tab)
        assertEquals(SETTINGS_TAB_ACCOUNT, target.tab)
        assertEquals(Screen.Home, target.from)
    }

    @Test
    fun `登录引导压栈 返回回到来源屏`() {
        val sources = listOf(
            Screen.Me,
            Screen.TopicList(fid = 7L, from = Screen.Home),
            Screen.TopicRead(tid = 42L, from = Screen.Home),
            Screen.Favorites(from = Screen.Home),
        )
        sources.forEach { source ->
            val target = loginRoute(source)
            assertEquals(source, target.parent())
            assertEquals(SETTINGS_TAB_ACCOUNT, (target as Screen.Settings).tab)
            assertEquals(source, target.from)
        }
    }

    @Test
    fun `底栏 tab 根页进入设置 返回交给系统`() {
        assertNull(Screen.Settings().parent())
        // 版本升级直达（启动检查）同样不是压栈页
        assertNull(Screen.Settings(tab = 2).parent())
    }
}