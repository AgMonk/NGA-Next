package com.nga.next.network

import com.nga.next.mmkv.SettingsStore

/**
 * A16 站点域名切换：候选清单、当前域归一、baseUrl / SNI / IP 池映射、切换与一键恢复默认。
 *
 * 职责边界：
 * - 纯逻辑（除注入的 [read] / [write] 外不碰 Android runtime 与 MMKV），便于 JVM 单测覆盖；
 * - 网络层按「请求拦截器动态改写」生效：无需重建 [com.nga.webapi.core.NgaClient]，
 *   新请求进入 [DomainRewriteInterceptor] 时再读当前域（见 [NgaClients]）；
 * - 资源域（img / img4 / img8 / user-file 等）不在改写范围内，切换主域不影响图床请求；
 * - 失败兜底为人工手段：用户在设置页手动切回其他候选，或一键 [resetDefault] 回默认主域。
 */
object NgaDomain {

    /** 默认站点主域（与 [SettingsStore.DEFAULT_WEB_DOMAIN] 同一字面量）。 */
    const val DEFAULT: String = SettingsStore.DEFAULT_WEB_DOMAIN

    /** 可切换候选主域；顺序即设置页单选顺序（仅实测等效域名）。 */
    val CANDIDATES: List<String> = NgaHosts.CANDIDATE_DOMAINS

    /**
     * 是否站点主域（会被域名改写的请求 Host）：默认主域 + 候选本身。
     * 资源域、第三方域不在此列，原样放行。
     */
    fun isSiteHost(host: String?): Boolean {
        val h = host?.trim()?.lowercase().orEmpty()
        return h.isNotEmpty() && h in CANDIDATES
    }

    /** 资源域：img / img4 / img8 / user-file 等，域名切换时 Host 原样保留。 */
    fun isAssetHost(host: String?): Boolean {
        val h = host?.trim()?.lowercase().orEmpty()
        return h == NgaHosts.ATTACH || h == NgaHosts.RES ||
            h == NgaHosts.UPLOAD || h == "user-file.nga.cn"
    }

    /**
     * 归一化：去空白、转小写；null / 空白 / 不在候选内的脏值一律回落 [DEFAULT]。
     * 老版本升级后落盘的历史自定义域、空串不会把请求带到非法 Host。
     */
    fun normalize(raw: String?): String {
        val h = raw?.trim()?.lowercase().orEmpty()
        return if (h in CANDIDATES) h else DEFAULT
    }

    /** 当前生效域名（默认从 [SettingsStore.webDomain] 读；测试可注入 [read]）。 */
    fun current(read: () -> String = { SettingsStore.webDomain }): String = normalize(read())

    /** `https://<host>/` 形态 baseUrl；入参先归一化。 */
    fun baseUrl(host: String = current()): String = "https://${normalize(host)}/"

    /** 握手 SNI（大写）；候选主域返回大写名，其余域名返回 null（保持默认小写真实域名）。 */
    fun sniFor(host: String): String? = NgaHosts.sniFor(host)

    /** IP 池：站点主域走 WEB_POOL；其余回落到 [NgaHosts] 既有映射（资源域不混用）。 */
    fun poolFor(host: String): List<String> = NgaHosts.poolFor(host)

    /**
     * 切换到指定域名；非法值不原样落盘，归一后写默认。
     *
     * @return 实际生效域名（归一后）
     */
    fun select(raw: String?, write: (String) -> Unit = { SettingsStore.webDomain = it }): String {
        val target = normalize(raw)
        write(target)
        return target
    }

    /** 一键恢复默认域名（人工兜底）。 */
    fun resetDefault(write: (String) -> Unit = { SettingsStore.webDomain = it }): String {
        write(DEFAULT)
        return DEFAULT
    }
}
