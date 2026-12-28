package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.requireOk
import com.nga.webapi.model.MissionCheckResult
import com.nga.webapi.model.MissionInfo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 任务接口（`MissionApi.md` §1/§2，2026-12-10 已实测签到任务闭环）。
 *
 * 只有两个动作：查可做任务、把某个任务标记完成。**顺序有语义**——签到会推进任务计数，
 * 所以调用方必须先 `check_in` 再查/做任务（§5 结论），这一层不替调用方排顺序。
 *
 * 解码用 [DecodeMode.UTF8_STRICT_THEN_GB18030]：这两个端点实测是 `__output=11` 的 JSON，
 * 但 nuke.php 对 charset 的声明不稳定（同一站点上 `set_block_word` 就是 GBK 直出），
 * 严格 UTF-8 优先、失败回退 GB18030 能同时吃下两种。
 */
class MissionApi(private val client: NgaClient) {

    /**
     * `coerceInputValues` 是必须的：[Envelope.parse] 会把**值位的空串**归一成 `null`
     * （`LooseJson` 的既定行为，见其注释），而任务体里 `info` / `detail` 实测就是 `""`。
     * 不开这个，整条任务会因 `null` 进不了 `String` 而被丢掉。
     */
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    /**
     * 查任务列表：`GET nuke.php?__lib=mission&__act=get&__output=11&available=1&event=&type=`。
     *
     * - [available]：`true` 只返回「现在可做」的任务；已做完的任务不再返回（§5 第 5 步），
     *   所以空列表 = 今天没事可做，**不是接口出错**；
     * - [event] / [type]：`1/1` 是签到任务组合（`event=1` 签到、`type` 位掩码 `1`=计数型）；
     *   `event=4&type=1` 是「客户端任务」（看视频免广告等），§1 实测有 25 条。
     */
    suspend fun list(
        event: Int = EVENT_CHECK_IN,
        type: Int = TYPE_COUNTER,
        available: Boolean = true,
    ): List<MissionInfo> {
        val params = buildMap {
            put("__lib", "mission")
            put("__act", "get")
            put("__output", "11")
            if (available) put("available", "1")
            put("event", event.toString())
            put("type", type.toString())
        }
        val raw = client.getRaw(PATH, params = params, decode = DECODE)
        val env = Envelope.parse(raw).requireOk(raw)
        return parseList(env.element)
    }

    /**
     * 完成任务：`POST nuke.php?__lib=mission&__act=checkin_count_add&__output=11&mid=`。
     *
     * 空表单 POST（`Content-Length: 0`，否则 nginx 411，§9.8）。
     * **完成判定不看 `data[0]`**：实测成功时 `data[0]` 是 `{"30":0}`（键是 mid，值是 0），
     * Kotlin 参考实现等 `"7"` 是错的（§5）。这里以 `data[1][1][mid].raw_stat[6]` 为准。
     *
     * @param noComplete `true` 时带 `no_complete=1`（Kotlin 注释称「不要自动提交」，服务端行为未实测）
     */
    suspend fun check(mid: Long, noComplete: Boolean = false): MissionCheckResult {
        val params = buildMap {
            put("__lib", "mission")
            put("__act", "checkin_count_add")
            put("__output", "11")
            put("mid", mid.toString())
            if (noComplete) put("no_complete", "1")
        }
        val raw = client.postRaw(PATH, params = params, decode = DECODE)
        val env = Envelope.parse(raw).requireOk(raw)
        return parseCheck(env.element, mid)
    }

    /**
     * `data` 的三形态归一：
     * - `[[mission, …]]`：实测形态（数组套数组）；
     * - `[]`：今天没任务；
     * - `{"0":{}}`：早期 `__output=8` 的数字键对象形态（空即「没任务」）。
     */
    internal fun parseList(data: JsonElement?): List<MissionInfo> {
        val containers: List<JsonElement> = when (data) {
            is JsonArray -> data.toList()
            is JsonObject -> data.values.toList()
            else -> return emptyList()
        }
        return containers
            .flatMap { container ->
                when (container) {
                    is JsonArray -> container.toList()
                    else -> listOf(container)
                }
            }
            .mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                if (obj.isEmpty()) return@mapNotNull null
                runCatching { json.decodeFromJsonElement(MissionInfo.serializer(), obj) }.getOrNull()
            }
            .filter { it.id > 0 }
    }

    /**
     * 回执解析（§5 实测成功形态）：
     * `data[0]` = `{"30":0}`（**不是**完成标志）、`data[1][0]` = `{}`、
     * `data[1][1][mid]` = 更新后的任务体、`data[1][2][mid]` = 奖励文案、`data[1][3]` = `{}`、`data[2]` = null。
     */
    internal fun parseCheck(data: JsonElement?, mid: Long): MissionCheckResult {
        val first = (data as? JsonArray)?.getOrNull(1) as? JsonArray
        val missionObj = (first?.getOrNull(1) as? JsonObject)?.get(mid.toString()) as? JsonObject
        val messageEl = (first?.getOrNull(2) as? JsonObject)?.get(mid.toString())
        val message = (messageEl as? JsonPrimitive)?.content.orEmpty()

        val mission = missionObj?.let {
            runCatching { json.decodeFromJsonElement(MissionInfo.serializer(), it) }.getOrNull()
        }
        val completed = mission?.doneThisCycle ?: message.isNotBlank()
        return MissionCheckResult(completed = completed, mission = mission, message = message)
    }

    companion object {
        private const val PATH = "/nuke.php"
        private val DECODE = DecodeMode.UTF8_STRICT_THEN_GB18030

        /** `event=1`：签到任务（§5）。 */
        const val EVENT_CHECK_IN = 1

        /** `type=1`：计数型任务（`MissionType.COUNTER`）。 */
        const val TYPE_COUNTER = 1
    }
}
