package com.nga.next.ui.settings

import com.nga.next.ui.common.NgaBackButton

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nga.next.BuildConfig
import com.nga.next.app.AppContainer
import kotlinx.coroutines.launch

/**
 * 版本升级页（B7.4）。
 *
 * 状态机：加载中 → 已是最新 / 有新版本 / 失败（可重试）。
 *
 * 安全口径（验收 §1）：本页**不下载、不安装、不写文件**；「下载」只通过
 * [Intent.ACTION_VIEW] 把 APK 地址交给系统浏览器 / 下载器。远端 Release 没有附带
 * APK 资产时，下载按钮置灰并提示去浏览器打开 Release 页。
 *
 * 数据来源：GitHub `releases/latest`（owner/repo 见 [AppRelease] 文件头注释），
 * 网络复用 [AppContainer.clients] 的既有 OkHttp 客户端，不新增依赖。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppReleaseScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("版本升级") },
                navigationIcon = { NgaBackButton(onClick = onBack) },
            )
        },
    ) { padding ->
        AppReleaseContent(
            container = container,
            modifier = Modifier.padding(padding),
        )
    }
}

/**
 * 版本升级页的正文（B7.4）：不带 Scaffold / 顶栏，供两处复用——
 * 独立页 [AppReleaseScreen]，以及设置页的「版本升级」分页（`SettingsScreen` 的 tab 2）。
 *
 * 状态机：加载中 → 已是最新 / 有新版本 / 失败（可重试）。
 */
@Composable
fun AppReleaseContent(
    container: AppContainer,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // null = 加载中；非空即 checkRelease 的终态。
    var state by remember { mutableStateOf<ReleaseCheck?>(null) }

    val reload: () -> Unit = {
        state = null
        scope.launch {
            state = checkRelease(container.clients.thirdParty, BuildConfig.VERSION_NAME)
        }
    }

    LaunchedEffect(Unit) {
        state = checkRelease(container.clients.thirdParty, BuildConfig.VERSION_NAME)
    }

    when (val result = state) {
        null -> LoadingBlock(modifier)

        is ReleaseCheck.UpToDate -> UpToDateBlock(
            currentVersion = result.currentVersion,
            versionCode = BuildConfig.VERSION_CODE,
            onRetry = reload,
            modifier = modifier,
        )

        is ReleaseCheck.UpdateAvailable -> UpdateAvailableBlock(
            release = result.release,
            context = context,
            modifier = modifier,
        )

        ReleaseCheck.Failed -> FailedBlock(
            onRetry = reload,
            modifier = modifier,
        )
    }
}

@Composable
private fun LoadingBlock(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun UpToDateBlock(
    currentVersion: String,
    versionCode: Int,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(text = "已是最新版本", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "当前版本：$currentVersion（versionCode $versionCode）",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
            Text("重新检查")
        }
    }
}

@Composable
private fun UpdateAvailableBlock(
    release: GithubRelease,
    context: Context,
    modifier: Modifier = Modifier,
) {
    val apkUrl = release.apkAssetUrl
    val releaseUrl = release.htmlUrl

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = release.name?.takeIf { it.isNotBlank() } ?: release.tagName.orEmpty(),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                release.publishedAt?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = "发布时间：$it",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(text = "更新说明", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = release.body?.takeIf { it.isNotBlank() } ?: "（该版本未附带更新说明）",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        Button(
            onClick = { openUrl(context, apkUrl) },
            enabled = apkUrl != null,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (apkUrl != null) "下载 APK" else "下载 APK（未附带）") }

        if (apkUrl == null) {
            Text(
                text = "该版本未附带 APK，请在浏览器打开 Release 页查看。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        OutlinedButton(
            onClick = { openUrl(context, releaseUrl) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("在浏览器打开 Release 页") }
    }
}

@Composable
private fun FailedBlock(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(text = "检查更新失败", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "网络异常或 GitHub 暂时不可用，稍后可重试。本应用不会自动下载或安装更新。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        OutlinedButton(onClick = onRetry) { Text("重试") }
    }
}

/**
 * 拉起系统浏览器 / 下载器打开 URL；没有可处理的应用时只弹 Toast，不让页面崩。
 * 这里只做外部跳转，应用本身不下载、不安装。
 */
private fun openUrl(context: Context, url: String?) {
    if (url.isNullOrBlank()) return
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
    val opened = runCatching { context.startActivity(intent) }.isSuccess
    if (!opened) {
        Toast.makeText(context, "没有可打开该链接的应用", Toast.LENGTH_SHORT).show()
    }
}
