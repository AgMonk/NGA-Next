package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.StorageRepository
import com.nga.next.data.formatBytes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 设置页状态：一份占用快照 + 缓存清单 + 操作提示。 */
data class SettingsUiState(
    val loading: Boolean = true,
    val usage: StorageRepository.Usage = StorageRepository.Usage(),
    val stores: List<StorageRepository.StoreRow> = emptyList(),
    val clearing: Boolean = false,
    /** 正在单独清理的缓存项 location；null = 无。 */
    val clearingStore: String? = null,
    /** 上一次操作的提示文案（清理完成/失败），消费后置 null。 */
    val message: String? = null,
)

/**
 * 设置页（任务 11）：缓存占用显示 + 清空缓存。
 *
 * 不做设置项托管：现在没有需要持久化的开关（图片直连/站内等还没开工），
 * 凭空造一层 `SettingsRepository` 只会多一个没人读的空壳，到真要加时再开。
 */
class SettingsViewModel(private val storage: StorageRepository) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loading = true)
            val stores = runCatching { storage.stores() }.getOrElse { emptyList() }
            _uiState.value = _uiState.value.copy(
                loading = false,
                stores = stores,
                usage = runCatching { storage.usage() }.getOrElse { StorageRepository.Usage() },
            )
        }
    }

    fun clearCache() {
        if (_uiState.value.clearing || _uiState.value.clearingStore != null) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(clearing = true)
            val result = runCatching { storage.clearAll() }
            val stores = runCatching { storage.stores() }.getOrElse { emptyList() }
            _uiState.value = _uiState.value.copy(
                clearing = false,
                stores = stores,
                usage = runCatching { storage.usage() }.getOrElse { StorageRepository.Usage() },
                message = result.fold(
                    onSuccess = { freed -> "已清空缓存，释放 ${formatBytes(freed)}" },
                    onFailure = { e -> "清空失败：${e.message ?: e::class.simpleName}" },
                ),
            )
        }
    }

    /** 单独清空缓存清单中的某一项（含 IP 属地数据），不影响其它项与账号。 */
    fun clearStore(location: String) {
        if (_uiState.value.clearing || _uiState.value.clearingStore != null) return
        val label = _uiState.value.stores.firstOrNull { it.location == location }?.label ?: "该项数据"
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(clearingStore = location)
            val result = runCatching { storage.clearStore(location) }
            val stores = runCatching { storage.stores() }.getOrElse { emptyList() }
            _uiState.value = _uiState.value.copy(
                clearingStore = null,
                stores = stores,
                usage = runCatching { storage.usage() }.getOrElse { StorageRepository.Usage() },
                message = result.fold(
                    onSuccess = { freed -> "已清空${label}，释放 ${formatBytes(freed)}" },
                    onFailure = { e -> "清空${label}失败：${e.message ?: e::class.simpleName}" },
                ),
            )
        }
    }

    fun consumeMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }
}
