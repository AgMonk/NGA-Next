package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.AddGithubProxyResult
import com.nga.next.data.GithubProxyRepository
import com.nga.next.database.GithubProxyEntity
import com.nga.next.mmkv.SettingsStore
import com.nga.next.ui.settings.measureGithubProxyLatency
import com.nga.next.ui.settings.needsAutoTest
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * 更新页 GitHub 代理地址配置与测速状态。
 *
 * - 列表来自 Room `github_proxy` 表；
 * - 自动测速（进入更新页）按每个地址各自的 `tested_at` 做 1 小时间隔判断；
 * - 手动测速（配置页单项/全部重测）与新增地址后的测速不受间隔限制；
 * - 选中的代理前缀存 MMKV，进入更新页时先按本地已有测速结果自动选最快项（不等新测速结果），
 *   列表中没有时由界面按 [resolveSelectedProxyPrefix] 兜底。
 */
class GithubProxyViewModel(
    private val repository: GithubProxyRepository,
    private val client: OkHttpClient,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val probe: suspend (OkHttpClient, String) -> Long? = { c, prefix ->
        measureGithubProxyLatency(c, prefix)
    },
) : ViewModel() {

    val proxies: StateFlow<List<GithubProxyEntity>> =
        repository.proxies.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _testingPrefixes = MutableStateFlow<Set<String>>(emptySet())
    val testingPrefixes: StateFlow<Set<String>> = _testingPrefixes.asStateFlow()

    private val _selectedPrefix = MutableStateFlow(SettingsStore.githubProxyPrefix)
    val selectedPrefix: StateFlow<String> = _selectedPrefix.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val testingJobs = mutableMapOf<String, Job>()

    fun consumeMessage() {
        _message.value = null
    }

    /** 进入更新页时调用：只测从未测速或距上次测速满 1 小时的地址（各自判断）。 */
    fun autoTestStale() {
        viewModelScope.launch {
            val nowMs = now()
            repository.all()
                .filter { it.needsAutoTest(nowMs) }
                .forEach { startTest(it.prefix) }
        }
    }

    /** 手动测速单个地址（忽略 1 小时间隔）。 */
    fun testProxy(prefix: String) {
        startTest(prefix)
    }

    /** 手动测速全部已配置地址（忽略 1 小时间隔）。 */
    fun testAll() {
        viewModelScope.launch {
            repository.all().forEach { startTest(it.prefix) }
        }
    }

    private fun startTest(prefix: String) {
        if (testingJobs[prefix]?.isActive == true) return
        testingJobs[prefix] = viewModelScope.launch {
            _testingPrefixes.update { it + prefix }
            try {
                val entity = repository.all().firstOrNull { it.prefix.equals(prefix, ignoreCase = true) }
                    ?: return@launch
                val latency = probe(client, entity.prefix)
                repository.updateTestResult(entity.id, latency, now())
            } finally {
                _testingPrefixes.update { it - prefix }
                testingJobs.remove(prefix)
            }
        }
    }

    /** 新增地址：校验/去重入库成功后立即测速该地址；[onResult] 回传是否成功（用于关闭输入弹窗）。 */
    fun addProxy(rawLabel: String, rawPrefix: String, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            when (val result = repository.add(rawLabel, rawPrefix, now())) {
                is AddGithubProxyResult.Added -> {
                    _message.value = "已添加代理：${result.entity.label}"
                    onResult(true)
                    startTest(result.entity.prefix)
                }
                AddGithubProxyResult.Duplicate -> {
                    _message.value = "该代理地址已存在"
                    onResult(false)
                }
                AddGithubProxyResult.Invalid -> {
                    _message.value = "代理地址格式无效"
                    onResult(false)
                }
            }
        }
    }

    fun deleteProxy(entity: GithubProxyEntity) {
        viewModelScope.launch {
            repository.delete(entity.id)
            if (_selectedPrefix.value.equals(entity.prefix, ignoreCase = true)) {
                _selectedPrefix.value = ""
                SettingsStore.githubProxyPrefix = ""
            }
        }
    }

    fun selectProxy(prefix: String) {
        _selectedPrefix.value = prefix
        SettingsStore.githubProxyPrefix = prefix
    }
}