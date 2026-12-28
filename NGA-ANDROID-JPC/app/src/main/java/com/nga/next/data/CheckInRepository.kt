package com.nga.next.data

import com.nga.webapi.api.AccountApi
import com.nga.webapi.api.MissionApi
import com.nga.webapi.model.CheckInOverview
import com.nga.webapi.model.CheckInResult
import com.nga.webapi.model.MissionCheckResult
import com.nga.webapi.model.MissionInfo

/** 一次「按账号自动签到」的结果（14.2）。 */
data class AutoCheckInResult(
    val uid: Long,
    /** 本次是否真的新签（原本已签就是 false）。 */
    val signed: Boolean,
    /** 本次做掉的任务数。 */
    val missionsDone: Int,
    /** 展示给用户的回执（服务端文案优先）。 */
    val message: String,
    /** 该账号失败（登录态缺失 / 接口报错）时为 true，[message] 是原因。 */
    val failed: Boolean = false,
)

/**
 * 签到与任务仓库（2.3 / 14.1 / 14.2）。
 *
 * 只负责把 [AccountApi] 与 [MissionApi] 拼成「页面需要的那几步」，不持有状态：
 * - 当前账号：直接用容器里那对单例 API（Cookie 来自当前登录态）；
 * - 其它账号：靠 [apisForAccount] 现造一对（Cookie 取自该账号自己的三元组），
 *   这是 14.2「对所有开启了自动签到的账号各执行一次」的前提。
 */
interface CheckInRepository {

    /** 签到状态 + 钱包 + 每日文案（2.3）。 */
    suspend fun status(): CheckInOverview

    /** 执行签到（2.3）；已签到会抛 `ApiError`，由 VM 转成提示。 */
    suspend fun checkIn(): CheckInResult

    /** 当前可做的签到任务（14.1）。 */
    suspend fun missions(): List<MissionInfo>

    /** 完成一个任务（14.1），返回服务端回执。 */
    suspend fun complete(mid: Long): MissionCheckResult

    /**
     * 指定账号跑一次自动流程（14.2）：查状态 → 未签就签 → 可选做任务。
     *
     * 顺序不能反：签到会推进任务计数（`MissionApi.md` §5 结论）。
     */
    suspend fun autoFor(uid: Long, doMissions: Boolean): AutoCheckInResult
}

class DefaultCheckInRepository(
    private val accountApi: AccountApi,
    private val missionApi: MissionApi,
    private val apisForAccount: suspend (Long) -> Pair<AccountApi, MissionApi>?,
) : CheckInRepository {

    override suspend fun status(): CheckInOverview = accountApi.checkInStatus()

    override suspend fun checkIn(): CheckInResult = accountApi.checkIn()

    override suspend fun missions(): List<MissionInfo> = missionApi.list()

    override suspend fun complete(mid: Long): MissionCheckResult = missionApi.check(mid)

    override suspend fun autoFor(uid: Long, doMissions: Boolean): AutoCheckInResult {
        val apis = apisForAccount(uid)
            ?: return AutoCheckInResult(uid, false, 0, "本地没有该账号的完整登录态", failed = true)
        val (account, mission) = apis

        val overview = account.checkInStatus()
        var signed = false
        val message: String
        if (overview.status.signedToday) {
            message = "今天已签到"
        } else {
            val result = account.checkIn()
            signed = true
            message = result.message.ifBlank { "签到成功" }
        }

        var done = 0
        if (doMissions) {
            // 只做「现在能做」的：raw_stat 说未完成的才点，避免必失败的写请求
            for (item in mission.list().filter { it.actionable }) {
                val r = mission.check(item.id)
                if (r.completed) done++
            }
        }
        return AutoCheckInResult(uid = uid, signed = signed, missionsDone = done, message = message)
    }
}
