package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.LooseJson
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.requireOk
import com.nga.webapi.model.BlockConfig
import com.nga.webapi.model.BlockConfigCodec
import com.nga.webapi.model.CheckInOverview
import com.nga.webapi.model.CheckInResult
import com.nga.webapi.model.CheckInStatus
import com.nga.webapi.model.CheckInWallet
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * 账号相关接口（`AccountApi.md` §1–§7）。
 *
 * 只放「一个请求一个方法」的薄封装，缓存、限流退避、多账号切换都在上层
 * （App 的 `AccountRepository` / `ApiQueue`），这里保持无状态。
 */
class AccountApi(private val client: NgaClient) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // ---------------------------------------------------------------- 签到

    /** 查询签到状态：`GET nuke.php?__lib=check_in&__act=get_stat&__output=11`。 */
    suspend fun checkInStatus(): CheckInOverview {
        val raw = client.getRaw(PATH, params = mapOf(
            "__lib" to "check_in",
            "__act" to "get_stat",
            "__output" to "11",
        ))
        val env = Envelope.parse(raw).requireOk(raw)
        val status = env.objectAt(0)?.let { decode(it.toString(), CheckInStatus.serializer()) }
            ?: throw NgaApiException.ParseError("check_in.get_stat data[0]")
        val wallet = env.objectAt(1)?.let { decode(it.toString(), CheckInWallet.serializer()) }
        val messages = env.array?.getOrNull(2)?.let { arr ->
            (arr as? kotlinx.serialization.json.JsonArray)?.mapNotNull {
                (it as? kotlinx.serialization.json.JsonPrimitive)?.content
            }
        }.orEmpty()
        return CheckInOverview(status = status, wallet = wallet, messages = messages)
    }

    /**
     * 执行签到：`POST nuke.php?__lib=check_in&__act=check_in&__output=11`，**空表单**。
     * 已签到时服务端回 `error:{"0":"你今天已经签到了…"}`（HTTP 200），会抛
     * [NgaApiException.ApiError]，UI 按「已签到」处理即可。
     */
    suspend fun checkIn(): CheckInResult {
        val raw = client.postRaw(PATH, params = mapOf(
            "__lib" to "check_in",
            "__act" to "check_in",
            "__output" to "11",
        ))
        val env = Envelope.parse(raw).requireOk(raw)
        val message = env.textAt(0).orEmpty()
        val status = env.objectAt(1)?.let { decode(it.toString(), CheckInStatus.serializer()) }
        return CheckInResult(message = message, status = status)
    }

    // ---------------------------------------------------------------- 签名

    /**
     * 读签名：`GET nuke.php?__lib=set_sign&__act=get&uid=&opt=1&__output=3&__inchst=UTF8`
     * （9.11.2 / 2026-12-10 复核的有效读形态）。返回 BBCode 原文，空串表示未设置。
     */
    suspend fun getSignature(uid: Long, opt: Int = 1): String {
        val raw = client.getRaw(PATH, params = mapOf(
            "__lib" to "set_sign",
            "__act" to "get",
            "uid" to uid.toString(),
            "opt" to opt.toString(),
            "__output" to "3",
            "__inchst" to "UTF8",
        ))
        return Envelope.parse(raw).requireOk(raw).textAt(0).orEmpty()
    }

    /**
     * 写签名：`POST nuke.php?__act=set&__output=3&__inchst=UTF8`
     * body `__lib=set_sign&__act=set&uid=&sign=&disable=&raw=3`。
     *
     * 这是 **2026-12-10 实测唯一能落库的形态**（旧形态写入后读回为空，见 `AccountApi.md` §5）；
     * 参数分布在 query/body 两处看着别扭，但不要「整理」到一起。
     *
     * @param signature BBCode 正文
     */
    suspend fun setSignature(uid: Long, signature: String): String {
        val raw = client.postRaw(
            path = PATH,
            params = mapOf(
                "__act" to "set",
                "__output" to "3",
                "__inchst" to "UTF8",
            ),
            form = mapOf(
                "__lib" to "set_sign",
                "__act" to "set",
                "uid" to uid.toString(),
                "sign" to signature,
                "disable" to "",
                "raw" to "3",
            ),
        )
        return Envelope.parse(raw).requireOk(raw).textAt(0).orEmpty()
    }

    // ---------------------------------------------------------------- 屏蔽配置

    /**
     * 读屏蔽配置：`POST nuke.php?__lib=ucp&__act=get_block_word&__output=8`，表单 `uid`。
     *
     * 必须用 [DecodeMode.UTF8_STRICT_THEN_GB18030]：配置串历史上有 UTF-8 / GBK 两种落盘，
     * 还有混编码的脏数据（§9.50）。`uid` 不传则取当前账号（官方 JS 行为）。
     */
    suspend fun getBlockConfig(uid: Long? = null): BlockConfig {
        val form = buildMap { uid?.let { put("uid", it.toString()) } }
        val raw = client.postRaw(
            path = PATH,
            params = mapOf(
                "__lib" to "ucp",
                "__act" to "get_block_word",
                "__output" to "8",
            ),
            form = form,
            decode = DecodeMode.UTF8_STRICT_THEN_GB18030,
        )
        return BlockConfigCodec.parse(readConfigText(raw))
    }

    /**
     * 写屏蔽配置：`POST nuke.php?__lib=ucp&__act=set_block_word&__output=8&__inchst=UTF8`。
     *
     * **`__inchst=UTF8` 必带**——不带会让服务端把关键词按 UTF-8、把补出来的用户名按 GBK 存，
     * 造出一条任何解码都救不回的混编码串（§9.50 第 1/2 条）。
     *
     * @return 服务端返回的版本号（`data[1]`，可作为乐观锁 etag 用）
     */
    suspend fun setBlockConfig(config: BlockConfig): Long {
        val raw = client.postRaw(
            path = PATH,
            params = mapOf(
                "__lib" to "ucp",
                "__act" to "set_block_word",
                "__output" to "8",
                "__inchst" to "UTF8",
            ),
            form = mapOf("data" to config.toPayload()),
            decode = DecodeMode.UTF8_STRICT_THEN_GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        if (env.textAt(0).isNullOrBlank()) {
            throw NgaApiException.ParseError("set_block_word data[0]")
        }
        return env.textAt(1)?.toLongOrNull() ?: -1
    }

    /**
     * 改名单的完整流程：**先整份重读 → 只换目标行 → 整份写回**。
     *
     * 拉黑场景只动第三行，第二行关键词是只读的；拿本地副本覆盖会丢关键词（§9.50 第 7 条）。
     */
    suspend fun updateBlockUsers(uid: Long, transform: (String) -> String): BlockConfig {
        val base = getBlockConfig(uid)
        val next = BlockConfigCodec.merge(base, users = transform(base.users))
        setBlockConfig(next)
        return next
    }

    /**
     * 追加/取消一个用户。传 UID 最佳（改名不失效）；只有用户名时条目会被归一成原样保留。
     */
    suspend fun toggleBlockUser(uid: Long, targetUid: Long, block: Boolean): BlockConfig =
        updateBlockUsers(uid) { users ->
            val tokens = users.split(' ').filter { it.isNotBlank() }.toMutableList()
            val key = targetUid.toString()
            val existing = tokens.indexOfFirst { it == key || it.startsWith("$key/") }
            if (block && existing < 0) tokens += key
            if (!block && existing >= 0) tokens.removeAt(existing)
            tokens.joinToString(" ")
        }

    /** 配置串可能含**真实制表符**，严格 JSON 非法，解析前转义（§9.50 第 8 条）。 */
    private fun readConfigText(raw: String): String {
        val escaped = raw.replace("\t", "\\t")
        val env = Envelope.parse(escaped).requireOk(raw)
        return env.textAt(0).orEmpty()
    }

    private fun <T> decode(text: String, serializer: kotlinx.serialization.KSerializer<T>): T =
        json.decodeFromString(serializer, text)

    companion object {
        private const val PATH = "/nuke.php"

        /** 供测试复用：把裸字面量归一后再解析（与 [LooseJson] 保持同一入口）。 */
        internal fun normalize(raw: String): String = LooseJson.normalize(raw)
    }
}
