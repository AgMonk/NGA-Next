package com.nga.next.network

import java.net.InetAddress
import java.net.UnknownHostException
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import okhttp3.Dns

/**
 * 大写 SNI 绕过（开发计划 §5.9）：站点主域的握手 SNI 换成大写名（`bbs.nga.cn` → `BBS.NGA.CN`，
 * A16 候选 `ngabbs.com` 同理大写），URL 与 `Host` 头仍用小写真实域名。
 *
 * SNI 表与 IP 池映射来自 [NgaHosts]（经 [NgaDomain] 透出）；候选主域共用 WEB_POOL，
 * 资源域（img / img4 / img8）池子不混用。
 *
 * 为什么不用 `proxy_ssl_verify off`（nginx 的做法）：Android 上关闭校验会让整个 App
 * 暴露在中间人攻击下；SAN 匹配本来就忽略大小写，所以**保持默认校验**即可。
 */
class SniSocketFactory(
    private val delegate: SSLSocketFactory = SSLSocketFactory.getDefault() as SSLSocketFactory,
    private val sniFor: (String) -> String? = NgaHosts::sniFor,
) : SSLSocketFactory() {

    override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites

    override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

    override fun createSocket(s: java.net.Socket, host: String, port: Int, autoClose: Boolean) =
        configure(delegate.createSocket(s, host, port, autoClose) as SSLSocket, host)

    override fun createSocket(host: String, port: Int) =
        configure(delegate.createSocket(host, port) as SSLSocket, host)

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int) =
        configure(delegate.createSocket(host, port, localHost, localPort) as SSLSocket, host)

    override fun createSocket(host: InetAddress, port: Int) =
        configure(delegate.createSocket(host, port) as SSLSocket, host.hostName)

    override fun createSocket(
        address: InetAddress,
        port: Int,
        localAddress: InetAddress,
        localPort: Int,
    ) = configure(delegate.createSocket(address, port, localAddress, localPort) as SSLSocket, address.hostName)

    private fun configure(socket: SSLSocket, host: String?): SSLSocket {
        val sni = host?.let(sniFor)
        if (sni != null) {
            val params = socket.sslParameters
            params.serverNames = listOf(SNIHostName(sni))
            // 大写 SNI 只是握手名，证书校验仍按真实域名做（OkHttp 会传小写 host 进来）
            params.endpointIdentificationAlgorithm = "HTTPS"
            socket.sslParameters = params
        }
        return socket
    }
}

/**
 * IP 池 DNS：优先返回内置边沿节点，全部失败再回落系统 DNS。
 * 对应 nginx 的 `upstream + backup 域名`，目的是绕开 DNS 污染与失效节点。
 */
class NgaDns(
    private val poolFor: (String) -> List<String> = NgaHosts::poolFor,
    private val system: Dns = Dns.SYSTEM,
) : Dns {

    override fun lookup(hostname: String): List<InetAddress> {
        val pool = poolFor(hostname)
        if (pool.isEmpty()) return system.lookup(hostname)

        val addrs = pool.mapNotNull { ip ->
            runCatching { InetAddress.getByName(ip) }.getOrNull()
        }
        if (addrs.isNotEmpty()) return addrs

        // 池子全不可解析 → 系统 DNS 兜底（国内解析到 CDN 也能通，只是没有大小写 SNI 保护）
        return try {
            system.lookup(hostname)
        } catch (e: UnknownHostException) {
            throw e
        }
    }
}
