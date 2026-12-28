package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 一条回复的归属（`read.php?pid=` 的 `__T`；该楼不可见时也照常返回）。
 *
 * @property tid 主题 id；0 表示整帖已删（[ReplyDiagnosisApi.positionOf] 据此返回 null）
 * @property fid 版面 id（个人版面为负）
 */
data class ReplyPosition(
    val tid: Long,
    val fid: Long,
)

/**
 * 服务端给出的「这楼为什么看不见」原因。
 *
 * @property code 业务码：`58`=此回复被锁定、`23`=非作者/版主、`56`=版面不存在…；`null` = 服务端没报错
 * @property message 服务端原文（已剥掉 `code:` 前缀与 HTML 标签）
 * @property privilegeFid 403 信封里 `view_privilege&id=<fid>` 的版面 id，用于展示「所需权限」
 */
data class InvisibleReason(
    val code: Int?,
    val message: String,
    val privilegeFid: Long? = null,
)

/**
 * 回复「为什么不可见」诊断（功能追踪表 5.21；权威参考 `NGA-WEB-VITE/src/api/replyDiagnosis.ts`）。
 *
 * 场景：`read.php?pid=<pid>` 拿不到该楼（锚点定位失败、回复弹窗空白）时，客户端只知道
 * 「看不到」，不知道原因。这里对目标楼发一次 **`action=reply` 的只读 prepare**（只预填正文，
 * 不提交），失败信封里带 `58:此回复被锁定` 这类文案。
 *
 * ⚠️ **不能用 `action=modify` 诊断**：它先校验归属，非作者一律回
 * `23:只有作者或版主可以修改内容`，真实原因被盖住；`quote` 与 `reply` 等价。
 * ⚠️ prepare 受**发言冷却**（`39:你在N秒后方可发言`）影响，`39`/`2048`/`1` 属于
 * 「我方状态」而不是「这楼为什么看不见」，故 [explain] 会过滤成「问不出结论」。
 * ⚠️ 调用方必须只在失败路径调用一次并缓存结果，不要每次渲染都请求；本类函数本身无副作用、
 * 不做内部缓存。
 */
class ReplyDiagnosisApi(private val client: NgaClient) {

    /**
     * 取该楼的归属信息。
     *
     * 关键：**该楼不可见时 `read.php?pid=` 依然返回 `__T{tid,fid,subject}`**（`__R` 无行），
     * 所以这里不依赖楼层数据本身。
     *
     * @return 归属信息；`tid` 为 0/缺失（整帖已删）时返回 null
     */
    suspend fun positionOf(pid: Long): ReplyPosition? = withContext(Dispatchers.IO) {
        val raw = client.getRaw(
            PATH_READ,
            params = mapOf(
                "pid" to pid.toString(),
                "__output" to "11",
                "__inchst" to "UTF8",
            ),
            decode = DecodeMode.UTF8_STRICT_THEN_GB18030,
        )
        val data = runCatching { Envelope.parse(raw).data }.getOrNull() ?: return@withContext null
        val t = data["__T"] as? JsonObject ?: return@withContext null
        val tid = t.longAt("tid") ?: 0L
        val fid = t.longAt("fid") ?: 0L
        if (tid <= 0L) null else ReplyPosition(tid, fid)
    }

    /**
     * 对目标楼发一次 `action=reply` 只读 prepare，读出服务端给的原因。
     *
     * @return 不可见原因；prepare 没抛错 = 服务端允许回复（该楼其实可见），返回 null
     */
    suspend fun diagnose(pid: Long, tid: Long, fid: Long): InvisibleReason? = withContext(Dispatchers.IO) {
        return@withContext try {
            // 只读 prepare：只预填正文，不提交；复用 TopicReplyApi 的失败归一（requireOk 抛 ApiError）
            TopicReplyApi(client).prepare(TopicReplyApi.QuickAction.REPLY, fid, tid, pid)
            null
        } catch (e: NgaApiException.ApiError) {
            parseReason(head = headOf(e.code, e.detail), extra = e.detail)
        }
    }

    /**
     * 面向 UI 的一站式诊断：解析归属 → 只读 prepare → 过滤「我方状态」错误。
     *
     * @return 有意义的不可见原因；`null` 表示「问不出结论」（未登录、冷却、网络失败、
     *         或服务端其实允许回复），调用方此时应回退到通用提示。
     *         任何网络/解析异常都吞掉返回 null——诊断失败不该把页面的错误态搞坏。
     */
    suspend fun explain(pid: Long, tid: Long? = null, fid: Long? = null): InvisibleReason? = withContext(Dispatchers.IO) {
        if (pid <= 0L) return@withContext null
        return@withContext try {
            var ctxTid = tid
            var ctxFid = fid
            if (ctxTid == null || ctxTid <= 0L || ctxFid == null || ctxFid == 0L) {
                val pos = positionOf(pid) ?: return@withContext null
                ctxTid = pos.tid
                ctxFid = pos.fid
            }
            val reason = diagnose(pid, ctxTid, ctxFid) ?: return@withContext null
            if (isIgnoredCode(reason.code)) return@withContext null
            reason
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        const val PATH_READ = "/read.php"

        /**
         * 把 [NgaApiException.ApiError] 的码号与文案拼回 `58:此回复被锁定` 形态的首行，
         * 交给 [parseReason] 统一解析。
         */
        internal fun headOf(code: Int?, detail: String?): String {
            val text = detail?.trim().orEmpty()
            return when {
                code == null || code <= 0 -> text
                text.isEmpty() -> "$code:"
                else -> "$code:$text"
            }
        }

        internal fun JsonObject.longAt(key: String): Long? =
            (this[key] as? JsonPrimitive)
                ?.takeIf { it !is JsonNull }
                ?.content
                ?.toLongOrNull()

        /**
         * 从 `error`/`__MESSAGE` 首行 + 附带文案里提取不可见原因（纯函数，不打网络）。
         *
         * @param head 首行文案，形如 `58:此回复被锁定`；数组形态取 `error[0]`，对象形态取 `error.0`
         * @param extra 附带文案（`__MESSAGE[2]` / `error[1..2]`），可能带 `view_privilege` 链接
         */
        fun parseReason(head: String?, extra: String?): InvisibleReason {
            val rawHead = head?.trim().orEmpty()
            val m = HEAD_REGEX.matchEntire(rawHead)
            val code = m?.groupValues?.get(1)?.toIntOrNull()
            val afterColon = m?.groupValues?.get(2)?.trim().orEmpty()
            val message = when {
                afterColon.isNotEmpty() -> afterColon
                code != null -> "服务端错误码 $code"
                else -> rawHead
            }
            val privilegeFid = extra?.takeIf { it.isNotBlank() }?.let { privilegeFidOf(it) }
            return InvisibleReason(code = code, message = message, privilegeFid = privilegeFid)
        }

        /**
         * 从 `view_privilege&…&id=<fid>` 链接里取所需权限版面 id；取不到返回 null。
         * 版面 id 可能为负（个人版面）。
         */
        fun privilegeFidOf(text: String): Long? {
            val m = PRIVILEGE_REGEX.find(text) ?: return null
            return m.groupValues[1].toLongOrNull()
        }

        /**
         * 39=发言冷却、2048=参数/未登录、1=未登录：都是「我方状态」，问不出这楼为什么看不见。
         */
        fun isIgnoredCode(code: Int?): Boolean = code == 39 || code == 2048 || code == 1

        private val HEAD_REGEX = Regex("""^\s*(\d+)\s*:\s*([\s\S]*)$""")
        private val PRIVILEGE_REGEX = Regex(
            """view_privilege[^'"<>]*?[?&]id=(-?\d+)""",
            RegexOption.IGNORE_CASE,
        )
    }
}
