package com.nga.next.routes

import org.junit.Assert.assertEquals
import org.junit.Test

class Base64ConverterScreenTest {

    @Test
    fun `Base64转换器路由可返回来源屏`() {
        val screen = Screen.Base64Converter(Screen.Home)
        assertEquals(screen.from, screen.parent())
        assertEquals("base64-converter", screen.routeKey())
    }
}