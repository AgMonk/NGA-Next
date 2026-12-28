package com.nga.next.network

/**
 * NGA 域名 → 大写 SNI + 边沿 IP 池。
 *
 * 来源：`NGA-WEB-VITE/nginx/upstreams.bypass.conf` 与 `edge-ip-*.inc`（2026-12-11 实测剔除失效节点）。
 * 本网络在 ClientHello 阶段按 SNI 拦截、且**区分大小写**，所以握手时送大写 SNI，
 * 而 URL 与 `Host` 头仍是真实小写域名（见 开发计划 §5.9）。
 *
 * 池子**按服务拆开**，不能混用：img8 只提供 `attach.php` 上传，img / img4 只服务静态资源，
 * 把它们的 IP 当 bbs 的 backup 会把请求打到不服务站点内容的节点。
 */
object NgaHosts {

    const val WEB = "bbs.nga.cn"
    const val UPLOAD = "img8.nga.cn"
    const val ATTACH = "img.nga.cn"
    const val RES = "img4.nga.cn"

    /** 域名 → 握手用 SNI（大写）。未列出的域名保持默认（小写真实域名）。 */
    val SNI_OVERRIDE: Map<String, String> = mapOf(
        WEB to "BBS.NGA.CN",
        SLAVE_BBS to "NGABBS.COM",
        UPLOAD to "IMG8.NGA.CN",
        ATTACH to "IMG.NGA.CN",
        RES to "IMG4.NGA.CN",
    )

    /**
     * 备用站点主域（与 [CANDIDATE_DOMAINS] 对应，SNI / 池共用）。
     *
     * 只收实测与 bbs 同站点的域名：`ngabbs.com` 接口响应一致；
     * `g.nga.cn` 只 302 跳 bbs、`app.nga.cn` 是 App 落地页（`*.php` 全 404），均不复用 WEB_POOL。
     */
    const val SLAVE_BBS = "ngabbs.com"

    /** 站点内容域（读 + 写，Host 固定 bbs.nga.cn）。 */
    val WEB_POOL: List<String> = listOf(
        "122.228.26.16", "122.228.26.45", "122.228.26.54", "122.228.26.85",
        "122.228.26.104", "122.228.26.131", "122.228.26.173", "122.228.26.202",
        "49.79.232.3", "49.79.232.87", "49.79.232.197", "49.79.232.249",
        "124.225.186.221",
    )

    /** 附件 / 头像域（Host 固定 img.nga.cn），7 个实测可用节点。 */
    val ATTACH_POOL: List<String> = listOf(
        "171.108.209.18", "171.108.209.133", "171.108.213.42", "171.108.213.92",
        "171.108.214.56", "171.108.214.190", "171.108.214.225",
    )

    /** 表情 / 勋章 / 版面静态域（Host 固定 img4.nga.cn），11 个节点全通。 */
    val RES_POOL: List<String> = listOf(
        "171.108.209.18", "171.108.209.45", "171.108.209.80", "171.108.209.133",
        "171.108.213.42", "171.108.213.92", "171.108.214.15", "171.108.214.24",
        "171.108.214.56", "171.108.214.190", "171.108.214.225",
    )

    /** 上传域与站点共用同一批边沿 IP（实测 13/13 返回 attach.php 200）。 */
    val UPLOAD_POOL: List<String> get() = WEB_POOL

    fun poolFor(host: String): List<String> = when (host) {
        WEB, SLAVE_BBS -> WEB_POOL
        UPLOAD -> UPLOAD_POOL
        ATTACH -> ATTACH_POOL
        RES -> RES_POOL
        else -> emptyList()
    }

    fun sniFor(host: String): String? = SNI_OVERRIDE[host.lowercase()]

    /** 用户可在设置里切换的候选域名（A16 域名切换，M5）；仅保留实测与主站等效的域名。 */
    val CANDIDATE_DOMAINS: List<String> = listOf(WEB, SLAVE_BBS)
}
