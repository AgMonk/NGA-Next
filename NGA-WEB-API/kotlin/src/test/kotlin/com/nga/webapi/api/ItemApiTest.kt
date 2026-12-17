/*
 * ItemApi 单测：只读查询（ItemApi.md §2 store / §3 list 实测形态）+ 写操作请求形态
 * （§4 buy / §5 use / §15 buy_and_use）。
 * 写操作用例只校验请求参数落位与响应信封处理，不发真实网络请求。
 */

package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ItemApiTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: ItemApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = ItemApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    /** §2 实测形态：`data["0"]` 数字键对象（条目 + `itemInfo` 包 + `currentPage` / `morePage`）。 */
    private fun storeFixture() = """
        {"data":{
          "0":{
            "79506":{"id":79506,"type":5,"sub_type":10,"count":11,"price":10248,"trade_bit":1,"bit":9406},
            "79513":{"id":79513,"type":5,"sub_type":17,"count":9,"price":10247,"trade_bit":1,"bit":9398},
            "itemInfo":{
              "5_10":{"name":"便当","dscp":"一份可爱的便当","icon":"5_10.png","permission_buy_store":""},
              "5_17":{"name":"祖传DNA","dscp":"祖传的DNA","icon":"5_17.png"}
            },
            "currentPage":1,"morePage":1
          }
        },"time":1700002000}
    """.trimIndent()

    @Test
    fun `store list parses entries inline meta and price`() = runBlocking {
        server.respond(storeFixture())

        val page = api.store(page = 1)

        val req = server.last!!
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("func=item"))
        assertTrue(req.query, req.query.contains("act=store"))
        assertTrue(req.query, req.query.contains("__output=8"))
        assertEquals("1", req.form["page"])
        assertEquals("buy", req.form["actDscp"])

        assertEquals(1, page.currentPage)
        assertTrue(page.morePage)
        assertEquals(2, page.items.size)

        val first = page.items[0]
        assertEquals(79506L, first.id)
        assertEquals(5, first.type)
        assertEquals(10, first.subType)
        assertEquals(11, first.count)
        assertEquals(10248L, first.price)
        assertEquals(1, first.tradeBit)
        assertEquals("便当", first.meta?.name)
        assertEquals("一份可爱的便当", first.meta?.description)
        assertEquals("5_10.png", first.meta?.icon)
        assertEquals("/static/res/ngabbs/nga_classic/items/5_10.png", first.meta?.iconPath)
        assertEquals("10.25 N币", first.priceText)

        val second = page.items[1]
        assertEquals(79513L, second.id)
        assertEquals("祖传DNA", second.meta?.name)
        assertEquals(null, second.meta?.permission)
    }

    @Test
    fun `store list forwards type filter in form`() = runBlocking {
        server.respond("""{"data":{"0":{"currentPage":1}},"time":1}""")

        api.store(page = 2, type = 2)

        val req = server.last!!
        assertEquals("2", req.form["page"])
        assertEquals("2", req.form["type"])
    }

    @Test
    fun `inventory list parses count bit and meta`() = runBlocking {
        server.respond(
            """{"data":{
              "0":{
                "2501724":{"id":2501724,"type":3,"sub_type":2,"count":3,"bit":12423,"time":1700001000},
                "itemInfo":{"3_2":{"name":"驱散/禁制","dscp":"驱散敌方的增益","icon":"3_2.png"}},
                "currentPage":1
              }
            },"time":1700002000}""",
        )

        val page = api.inventory(page = 1)

        val req = server.last!!
        assertTrue(req.query, req.query.contains("act=list"))
        assertEquals("1", req.form["page"])
        assertEquals("list", req.form["actDscp"])

        assertFalse(page.morePage)
        assertEquals(1, page.items.size)
        val item = page.items[0]
        assertEquals(2501724L, item.id)
        assertEquals(3, item.type)
        assertEquals(2, item.subType)
        assertEquals(3, item.count)
        assertEquals(12423, item.bit)
        assertEquals(1700001000L, item.time)
        assertEquals("驱散/禁制", item.meta?.name)
        assertEquals("驱散敌方的增益", item.meta?.description)
        assertTrue(item.available)
        assertTrue(item.stateFlags.isEmpty())
    }

    @Test
    fun `empty bag yields empty items and no more page`() = runBlocking {
        server.respond("""{"data":{"0":{}},"time":1}""")

        val store = api.store()
        val inventory = api.inventory()

        assertTrue(store.items.isEmpty())
        assertFalse(store.morePage)
        assertTrue(inventory.items.isEmpty())
        assertFalse(inventory.morePage)
    }

    @Test
    fun `error envelope throws api error`() = runBlocking {
        server.respond("""{"error":{"0":"权限不够"},"time":1}""")

        val err = runCatching { api.store() }.exceptionOrNull()
        assertTrue(err is NgaApiException.ApiError)
        assertEquals("权限不够", (err as NgaApiException.ApiError).detail)
    }

    @Test
    fun `inventory locked item is marked unavailable`() = runBlocking {
        server.respond(
            """{"data":{
              "0":{
                "2760830":{"id":2760830,"type":2,"sub_type":260,"count":1,"bit":64,"time":1700000000},
                "itemInfo":{"2_260":{"name":"一周年","dscp":"徽章注释: 连续签到一年","icon":"260.gif"}}
              }
            },"time":1}""",
        )

        val page = api.inventory()
        val item = page.items[0]

        assertFalse(item.available)
        assertEquals(listOf("锁定"), item.stateFlags)
        assertEquals("一周年", item.meta?.name)
        assertEquals("连续签到一年", item.meta?.description)
        // 徽章图标走 medal/ 目录
        assertEquals("/static/res/ngabbs/medal/260.gif", item.meta?.iconPath)
    }

    @Test
    fun `store response without data 0 falls back to data object`() = runBlocking {
        // 个别条目形态直接把包挂在 data 上（web-vite 兜底同口径）
        server.respond(
            """{"data":{
              "80001":{"id":80001,"type":1,"sub_type":1,"count":5,"price":2000,"trade_bit":0,"bit":9},
              "itemInfo":{"1_1":{"name":"激活码/推荐码","dscp":"使用后不受限制","icon":"1_1.gif"}}
            },"time":1}""",
        )

        val page = api.store()
        assertEquals(1, page.items.size)
        val item = page.items[0]
        assertEquals(80001L, item.id)
        assertEquals("激活码/推荐码", item.meta?.name)
        assertEquals("/static/res/ngabbs/nga_classic/items/1_1.gif", item.meta?.iconPath)
        assertEquals("2 铜币", item.priceText)
    }


    @Test
    fun `buy posts id and count with act=buy`() = runBlocking {
        server.respond("""{"data":{"0":"购买成功"},"time":1}""")

        val msg = api.buy(id = 79506L, count = 3)

        val req = server.last!!
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("func=item"))
        assertTrue(req.query, req.query.contains("act=buy"))
        assertTrue(req.query, req.query.contains("raw=3"))
        assertEquals("79506", req.form["id"])
        assertEquals("3", req.form["count"])
        assertEquals("购买成功", msg)
    }

    @Test
    fun `use posts id and arg with act=use`() = runBlocking {
        server.respond("""{"data":{"0":"操作成功 头像被变成poi"},"time":1}""")

        val msg = api.use(id = 1724461L, arg = "63137267")

        val req = server.last!!
        assertTrue(req.query, req.query.contains("act=use"))
        assertEquals("1724461", req.form["id"])
        assertEquals("63137267", req.form["arg"])
        assertEquals("操作成功 头像被变成poi", msg)
    }

    @Test
    fun `buyAndUse posts store id and tab arg with act=buy_and_use`() = runBlocking {
        server.respond("""{"data":["操作成功"],"time":1}""")

        val msg = api.buyAndUse(id = 79506L, arg = "47523310\t0\t0")

        val req = server.last!!
        assertTrue(req.query, req.query.contains("act=buy_and_use"))
        assertEquals("79506", req.form["id"])
        assertEquals("47523310\t0\t0", req.form["arg"])
        assertEquals("操作成功", msg)
    }

    @Test
    fun `buy error envelope maps business message`() = runBlocking {
        server.respond("""{"error":{"0":"只能购买时当场使用"},"time":1}""")

        val err = runCatching { api.buy(1794818L, 1) }.exceptionOrNull()
        assertTrue(err is NgaApiException.ApiError)
        assertEquals("只能购买时当场使用", (err as NgaApiException.ApiError).detail)
    }

    @Test
    fun `write error envelope throws api error`() = runBlocking {
        server.respond("""{"error":{"0":"权限不够"},"time":1}""")

        val err = runCatching { api.buy(79506L, 1) }.exceptionOrNull()
        assertTrue(err is NgaApiException.ApiError)
        assertEquals("权限不够", (err as NgaApiException.ApiError).detail)
    }
}
