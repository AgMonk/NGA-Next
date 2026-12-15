package com.nga.next.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.nga.next.app.AppContainer
import com.nga.next.data.UnameDecoder
import com.nga.next.ui.account.LoginWebViewScreen
import com.nga.next.ui.user.UserAvatar
import com.nga.next.viewmodel.AccountViewModel

/**
 * 「账号管理」分页（对齐 nga-kot `AccountManagerFragment`）：账号列表 + 切换 + 删除 + 添加。
 *
 * 复用说明：账号层（[AccountViewModel] / `AccountRepository`）与网页登录页
 * [LoginWebViewScreen] 都是现成的，这里只把列表与两种登录入口搬到设置容器内；
 * 不改 `ui/account/AccountScreen.kt`，需要的行内布局在本文件内复制一份，两边各自维护。
 *
 * 头像现状：账号表只存 Cookie 三元组与展示用户名，没有头像串；非当前账号的头像要逐个查
 * `ucp get` 才有，本轮先落用户名首字占位头像，真实头像待后续接入。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountManagerTab(container: AppContainer) {
    val vm: AccountViewModel = viewModel { AccountViewModel(container.accountRepository) }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    var showWebLogin by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        vm.messages.collect { snackbar.showSnackbar(it) }
    }

    // 网页登录是整屏替换：与账号页同一做法，进入即清掉旧会话 Cookie 再打开官方登录表单；
    // 这里只调用现有入口，不改其内部实现（主开发在收尾登录页灰屏回归）。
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

    // 不套内层 `Scaffold`：本页已经在 `SettingsScreen` 的 Scaffold 与 tab 行之内，
    // 再套一层会把系统栏 insets 再加一遍，tab 行与内容之间凭空多出一条空白（2026-12-15 验收反馈）。
    // Snackbar 用 `Box` 叠在底部，观感与 Scaffold 一致，但不引入 insets。
    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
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
                        AccountRow(
                            name = UnameDecoder.decode(account.uname).ifBlank { "UID ${account.uid}" },
                            uid = account.uid,
                            active = account.uid == state.activeUid,
                            onSwitch = { vm.switchTo(account.uid) },
                            onDelete = { vm.logout(account.uid) },
                        )
                    }
                }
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
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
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

/**
 * 一行账号：占位头像 + 用户名 + UID + 当前标记，右侧切换单选与删除。
 *
 * 次要行只显示裸 UID（2026-12-15 验收口径：不带「UID」前缀，也不再展示 cid 片段）。
 *
 * @param active 是否当前生效账号；旧 App 用对勾图标，这里用「当前」文字标记，语义一致。
 */
@Composable
private fun AccountRow(
    name: String,
    uid: Long,
    active: Boolean,
    onSwitch: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UserAvatar(
                avatar = null,
                size = 40.dp,
                placeholderText = name,
            )
            RadioButton(selected = active, onClick = onSwitch)
            Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (active) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "当前",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Text(
                    text = uid.toString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onDelete) { Text("删除") }
        }
    }
}
