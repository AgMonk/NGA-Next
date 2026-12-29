package com.nga.next.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.ui.common.NgaBackButton
import com.nga.next.viewmodel.GithubProxyViewModel

/**
 * 更新页代理地址配置独立路由（`Screen.ProxyConfig`）。
 *
 * - 列表展示本地数据库 `github_proxy` 中已配置的代理地址与各自测速结果；
 * - 单项「重测」/ 顶部「全部重测」立即测速（忽略 1 小时间隔）；
 * - 添加地址校验并保存到数据库后自动测速该地址；
 * - 删掉当前选中的代理时同时清空选中设置。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProxyConfigScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val vm: GithubProxyViewModel = viewModel {
        GithubProxyViewModel(
            repository = container.githubProxyRepository,
            client = container.clients.thirdParty,
        )
    }
    val proxies by vm.proxies.collectAsStateWithLifecycle()
    val testingPrefixes by vm.testingPrefixes.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var showAddDialog by remember { mutableStateOf(false) }
    val sorted = sortGithubProxiesForDisplay(proxies)

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("代理地址配置") },
                navigationIcon = { NgaBackButton(onClick = onBack) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(onClick = { showAddDialog = true }) { Text("添加地址") }
                OutlinedButton(
                    onClick = { vm.testAll() },
                    enabled = proxies.isNotEmpty(),
                ) { Text("全部重测") }
            }

            Text(
                text = "每次测速请求 4 次，至少 3 次成功算可达并取成功次数的平均响应时间；进入设置-更新页时对距上次测速满 1 小时的地址自动测速。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (sorted.isEmpty()) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "还没有配置代理地址，点击「添加地址」新增。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                sorted.forEach { proxy ->
                    val isTesting = proxy.prefix in testingPrefixes
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = proxy.label,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = proxy.prefix,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "响应时间：${proxyLatencyText(proxy, isTesting)}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                TextButton(
                                    onClick = { vm.deleteProxy(proxy) },
                                ) { Text("删除") }
                                TextButton(
                                    onClick = { vm.testProxy(proxy.prefix) },
                                    enabled = !isTesting,
                                ) { Text(if (isTesting) "测速中…" else "重测") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddProxyDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { label, prefix, onResult ->
                vm.addProxy(label, prefix) { ok ->
                    onResult(ok)
                    if (ok) showAddDialog = false
                }
            },
        )
    }
}

@Composable
private fun AddProxyDialog(
    onDismiss: () -> Unit,
    onConfirm: (label: String, prefix: String, onResult: (Boolean) -> Unit) -> Unit,
) {
    var label by remember { mutableStateOf("") }
    var prefix by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加代理地址") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("名称（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = prefix,
                    onValueChange = { prefix = it },
                    label = { Text("代理前缀") },
                    placeholder = { Text("https://example.com/") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "格式：前缀 + GitHub 完整地址；不写协议默认补 https://，末尾自动补 /。保存后自动测速。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(label, prefix) { /* 失败时保留弹窗，错误信息由页面提示 */ } },
                enabled = prefix.isNotBlank(),
            ) { Text("保存并测速") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}