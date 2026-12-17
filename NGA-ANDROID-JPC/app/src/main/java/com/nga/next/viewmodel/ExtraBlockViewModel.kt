package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import com.nga.next.data.ExtraBlockConfig
import com.nga.next.data.ExtraBlockKeyword
import com.nga.next.data.ExtraBlockStore
import com.nga.next.data.ExtraBlockUser
import com.nga.next.data.decodeMoyuConfig
import com.nga.next.data.encodeMoyuConfig
import com.nga.next.data.encodeMoyuConfigBase64
import com.nga.next.data.merge
import com.nga.next.data.normalizeBlockText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 额外屏蔽页状态（A04）。
 *
 * @property users 当前屏蔽用户（uid 精确）
 * @property keywords 当前屏蔽关键词（归一化子串）
 * @property error 一次性错误文案；null = 无待提示
 */
data class ExtraBlockUiState(
    val users: List<ExtraBlockUser> = emptyList(),
    val keywords: List<ExtraBlockKeyword> = emptyList(),
    val error: String? = null,
) {
    /** 列表是否为空（空态文案以此为准）。 */
    val empty: Boolean get() = users.isEmpty() && keywords.isEmpty()
}

/**
 * 额外屏蔽 VM：规则只存本地（[ExtraBlockStore]），不发服务端写接口、不改服务端状态。
 *
 * 状态机：init 重读 → 增 / 删 / 清空后整份回写并刷新；重复键忽略并给回执；
 * 导入走脚本 JSON / Base64 解码后按 uid / 关键词合并去重；
 * 清空必须由 UI 二次确认后调 [clearAll]，VM 自身不弹确认框。
 */
class ExtraBlockViewModel(
    private val store: ExtraBlockStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ExtraBlockUiState(
            users = store.config().users,
            keywords = store.config().keywords,
        ),
    )
    val uiState: StateFlow<ExtraBlockUiState> = _uiState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** 重新从本地存储加载配置（切页返回后兜底刷新）。 */
    fun reload() {
        val config = store.config()
        _uiState.value = _uiState.value.copy(users = config.users, keywords = config.keywords)
    }

    /**
     * 屏蔽用户：uid 必须为正；name / remark 可空。重复 uid 忽略。
     */
    fun addUser(uid: Long, name: String? = null, remark: String? = null) {
        if (uid <= 0L) {
            notify("用户 ID 不合法")
            return
        }
        val cur = _uiState.value.users
        if (cur.any { it.uid == uid }) {
            notify("该用户已在屏蔽名单中")
            return
        }
        persist(
            cur + ExtraBlockUser(
                uid = uid,
                name = name?.trim()?.ifBlank { null },
                remark = remark?.trim()?.ifBlank { null },
            ),
            _uiState.value.keywords,
        )
        notify("已屏蔽该用户")
    }

    /** 解除屏蔽用户：按 uid 定位。 */
    fun removeUser(uid: Long) {
        persist(
            _uiState.value.users.filterNot { it.uid == uid },
            _uiState.value.keywords,
        )
        notify("已解除屏蔽")
    }

    /** 屏蔽关键词：空白忽略；归一化后与已有词重复则忽略。 */
    fun addKeyword(value: String) {
        val kw = value.trim()
        if (kw.isEmpty()) {
            notify("关键词不能为空")
            return
        }
        val cur = _uiState.value.keywords
        val norm = normalizeBlockText(kw).replace(" ", "")
        if (cur.any { normalizeBlockText(it.value).replace(" ", "") == norm }) {
            notify("该关键词已在屏蔽名单中")
            return
        }
        persist(_uiState.value.users, cur + ExtraBlockKeyword(kw))
        notify("已添加屏蔽关键词")
    }

    /** 解除屏蔽关键词：按原文定位。 */
    fun removeKeyword(value: String) {
        persist(
            _uiState.value.users,
            _uiState.value.keywords.filterNot { it.value == value },
        )
        notify("已解除屏蔽")
    }

    /**
     * 从粘贴文本导入脚本配置：解码（JSON / Base64 双形态）→ 合并去重 → 落盘。
     * 失败把错误文案写进 [ExtraBlockUiState.error] 并给回执；成功回执新增条数。
     */
    fun importFromText(raw: String) {
        val decoded = decodeMoyuConfig(raw)
        decoded.error?.let { error ->
            _uiState.value = _uiState.value.copy(error = error)
            notify(error)
            return
        }
        val current = ExtraBlockConfig(_uiState.value.users, _uiState.value.keywords)
        val merged = current.merge(decoded.config)
        persist(merged.config.users, merged.config.keywords)
        notify("已添加 ${merged.addedKeywords} 个屏蔽词, ${merged.addedUsers} 个屏蔽用户")
    }

    /** 导出脚本 JSON 文本（供复制）。 */
    fun exportJson(): String = encodeMoyuConfig(
        ExtraBlockConfig(_uiState.value.users, _uiState.value.keywords),
    )

    /** 导出脚本 Base64（供复制，对齐旧 App 剪贴板格式）。 */
    fun exportBase64(): String = encodeMoyuConfigBase64(
        ExtraBlockConfig(_uiState.value.users, _uiState.value.keywords),
    )

    /** 一键清空（UI 已二次确认）。 */
    fun clearAll() {
        persist(emptyList(), emptyList())
        notify("已清空全部额外屏蔽")
    }

    /** 消费一次性回执文案（UI 弹完 Snackbar 后调）。 */
    fun consumeMessage() {
        _message.value = null
    }

    /** 消费一次性错误文案（导入弹窗关闭后调）。 */
    fun consumeError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    private fun persist(users: List<ExtraBlockUser>, keywords: List<ExtraBlockKeyword>) {
        store.replaceAll(ExtraBlockConfig(users = users, keywords = keywords))
        val config = store.config()
        _uiState.value = _uiState.value.copy(users = config.users, keywords = config.keywords)
    }

    private fun notify(text: String) {
        _message.value = text
    }
}
