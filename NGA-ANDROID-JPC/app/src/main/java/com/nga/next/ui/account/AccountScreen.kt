package com.nga.next.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import com.nga.next.app.AppContainer
import com.nga.next.data.UnameDecoder
import com.nga.next.ui.checkin.CheckInScreen
import com.nga.next.viewmodel.AccountViewModel

/**
 * 账号页：列表 + 切换 + 退出 + 两种登录方式（WebView 网页登录 / 粘贴 Cookie）。
 *
 * 两种方式走同一个入口 [AccountViewModel.onCookies]，都能拿到完整三元组才会入库；
 * 只存 `ngaPassport*` 三项，别的一律丢弃（Cookie 等同账号）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val vm: AccountViewModel = viewModel { AccountViewModel(container.accountRepository) }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    var showWebLogin by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var showCheckIn by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        vm.messages.collect { snackbar.showSnackbar(it) }
    }

    if (showWebLogin) {
        LoginWebViewScreen(
            onCookies = { header ->
                vm.onCookies(header)
                showWebLogin = false
            },
            onClose = { showWebLogin = false },
        )
        return
    }

    // 2.3 / 14.1 / 14.2 签到与任务：挂在账号页内层导航，不动首页那张共享路由表
    if (showCheckIn) {
        CheckInScreen(container = container, onBack = { showCheckIn = false })
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("账号") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).padding(16.dp).fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.accounts.isEmpty()) {
                Text(
                    text = "未登录。停留游客可浏览公开版面，收藏/私信/签到等需要登录。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.accounts, key = { it.uid }) { account ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = account.uid == state.activeUid,
                                    onClick = { vm.switchTo(account.uid) },
                                )
                                Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                                    Text(
                                        text = UnameDecoder.decode(account.uname).ifBlank { "UID ${account.uid}" },
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "UID ${account.uid} · cid ${account.cid.take(6)}…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = { vm.logout(account.uid) }) { Text("退出") }
                            }
                        }
                    }
                }
            }

            // 签到与任务必须有登录态（`check_in` 两接口都要 Cookie），游客态不出现这个入口
            if (state.accounts.isNotEmpty()) {
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { showCheckIn = true },
                ) { Text("签到与任务") }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = { showWebLogin = true },
                ) { Text("网页登录") }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = { showImport = true },
                ) { Text("粘贴 Cookie") }
            }

            Text(
                text = "Cookie 等同于账号：只保存在本机数据库，不会上传；公用设备用完请退出。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showImport) {
        AlertDialog(
            onDismissRequest = { showImport = false },
            title = { Text("粘贴 Cookie") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "在浏览器登录 bbs.nga.cn 后，从请求头或 Cookies 面板复制整串 " +
                            "Cookie 值（含 ngaPassportUid / ngaPassportUrlencodedUname / " +
                            "ngaPassportCid 三项），多余字段会被忽略。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = importText,
                        onValueChange = { importText = it },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        minLines = 4,
                        maxLines = 8,
                        label = { Text("Cookie 字符串") },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.importCookie(importText)
                        importText = ""
                        showImport = false
                    },
                ) { Text("导入") }
            },
            dismissButton = { TextButton(onClick = { showImport = false }) { Text("取消") } },
        )
    }
}
