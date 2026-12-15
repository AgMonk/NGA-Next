package com.nga.webapi.core

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.charset.Charset

/**
 * 最小假服务端：只用 JDK 自带 `com.sun.net.httpserver`，不引 mockwebserver。
 *
 * 目的不是「测 OkHttp」，而是把请求**真正发出去**，断言路径/查询串/表单体和解码，
 * 这些正是 §9.50 那类「参数放错位置就静默写坏数据」的坑最容易翻车的地方。
 */
class FakeNgaServer {

    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private var handler: (HttpExchange) -> Pair<ByteArray, String> = { _ -> ByteArray(0) to "text/plain" }

    /** 最近一次请求的快照。 */
    data class Recorded(
        val method: String,
        val path: String,
        val query: String,
        val body: String,
        val contentType: String?,
    ) {
        /**
         * `application/x-www-form-urlencoded` 请求体解析好的键值（同名键取最后一个）。
         *
         * 断言表单字段比断言裸 body 稳：`folder=1&tid=2` 与 `tid=2&folder=1` 是同一个请求，
         * 用字符串包含断言会因为参数顺序变化而假红。
         */
        val form: Map<String, String>
            get() = body.split('&')
                .filter { it.isNotBlank() }
                .associate { pair ->
                    val k = pair.substringBefore('=', pair)
                    val v = pair.substringAfter('=', "")
                    java.net.URLDecoder.decode(k, "UTF-8") to java.net.URLDecoder.decode(v, "UTF-8")
                }
    }

    var last: Recorded? = null
        private set

    var requests: Int = 0
        private set

    val port: Int get() = server.address.port
    val baseUrl: String get() = "http://127.0.0.1:$port"

    fun start(): FakeNgaServer {
        server.createContext("/") { exchange ->
            val bodyBytes = exchange.requestBody.readBytes()
            requests++
            last = Recorded(
                method = exchange.requestMethod,
                path = exchange.requestURI.path,
                query = exchange.requestURI.rawQuery.orEmpty(),
                body = String(bodyBytes, Charsets.UTF_8),
                contentType = exchange.requestHeaders.getFirst("Content-Type"),
            )
            val (bytes, contentType) = handler(exchange)
            exchange.responseHeaders.add("Content-Type", contentType)
            exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) exchange.responseBody.use { it.write(bytes) } else exchange.close()
        }
        server.executor = null
        server.start()
        return this
    }

    fun stop() = server.stop(0)

    /** 响应 HTTP 状态码，默认 200。 */
    var status: Int = 200
        private set

    /** 设定响应：文本按 [charset] 编码成字节（默认 GB18030，模拟真实 NGA）。 */
    fun respond(text: String, charset: Charset = NgaCharset.GB18030) {
        respondBytes(text.toByteArray(charset), "text/html; charset=${charset.name()}")
    }

    /** NGA 的 JSON 端点（`__output` 系列）都是 UTF-8。 */
    fun respondJson(text: String) {
        respondBytes(text.toByteArray(Charsets.UTF_8), "text/json; charset=UTF-8")
    }

    /** 带状态码的响应，用于复现 403 / 503 / 410。 */
    fun respondStatus(code: Int, body: String, contentType: String = "text/json; charset=UTF-8") {
        status = code
        respondBytes(body.toByteArray(Charsets.UTF_8), contentType)
    }

    fun respondBytes(bytes: ByteArray, contentType: String) {
        handler = { _ -> bytes to contentType }
    }

    /**
     * 按请求动态决定响应（返回值 = 字节 + Content-Type）。
     *
     * 用于「同一路径按查询串分流」的场景（如 `read.php` 的 `__output=8` JSON vs 无 `__output` HTML），
     * 以及「前 N 次坏、之后好」的概率性截断重试。
     */
    fun respondBytesFn(fn: (HttpExchange) -> Pair<ByteArray, String>) {
        handler = fn
    }
}
