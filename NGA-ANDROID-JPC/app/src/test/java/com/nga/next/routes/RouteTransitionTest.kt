package com.nga.next.routes

import org.junit.Assert.assertEquals
import org.junit.Test

/** 路由转场方向判定：push 从右进、pop 向右退、同 key 不动。 */
class RouteTransitionTest {

    @Test
    fun `进入更深一级页面为 PUSH`() {
        assertEquals(RouteDirection.PUSH, routeDirection("home", "topic-read-1", 0, 1))
        assertEquals(RouteDirection.PUSH, routeDirection("topic-list-1-0", "topic-read-1", 1, 2))
    }

    @Test
    fun `返回更浅一级页面为 POP`() {
        assertEquals(RouteDirection.POP, routeDirection("topic-read-1", "home", 1, 0))
        assertEquals(RouteDirection.POP, routeDirection("reply-1-0", "topic-read-1", 2, 1))
    }

    @Test
    fun `切一级 tab 同深度按 PUSH 处理`() {
        assertEquals(RouteDirection.PUSH, routeDirection("home", "me", 0, 0))
        assertEquals(RouteDirection.PUSH, routeDirection("me", "settings", 0, 0))
    }

    @Test
    fun `相同路由 key 不触发转场`() {
        assertEquals(RouteDirection.NONE, routeDirection("settings", "settings", 0, 0))
        assertEquals(RouteDirection.NONE, routeDirection("topic-read-1", "topic-read-1", 1, 1))
    }
}