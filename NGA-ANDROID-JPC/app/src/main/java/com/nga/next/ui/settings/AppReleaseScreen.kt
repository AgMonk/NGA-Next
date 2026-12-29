package com.nga.next.ui.settings

import com.nga.next.ui.common.NgaBackButton

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.BuildConfig
import com.nga.next.app.AppContainer
import com.nga.next.database.GithubProxyEntity
import com.nga.next.ui.components.NgaIcons
import com.nga.next.ui.markdown.MarkdownContent
import com.nga.next.viewmodel.GithubProxyViewModel
import kotlinx.coroutines.launch

/**
 * 更新页（B7.4）。
 *
 * 顶部「正式版 / 开发版」通道切换：
 * - 正式版：GitHub `releases` 列表筛选最近最多 5 个 Android 正式版，逐个展示发布时间（换算为当前系统时区）、
 *   下载次数、更新说明与同一行「代理加速 / 原地址」两个下载按钮；当前为开发版时不推送更新提醒；
 * - 开发版：预发布列表，tag 形如 `android-jpc-dev-yyyyMMdd-HHmmss`，最近最多 5 个（`NGA-Next-dev.apk`），
 *   不做版本号比较，存在即可下载。
 *
 * 下载口径：本页不自行落盘、不自动安装；点「代理加速 / 原地址」时把 APK 地址交给
 * 系统下载服务（[android.app.DownloadManager]），由系统通知栏展示进度并保存到「下载」目录
 * （Android 9 及以下先申请存储权限）。「在浏览器打开 Release 页」仍通过
 * [Intent.ACTION_VIEW] 交给系统浏览器。远端 Release 没有附带 APK 资产时，下载按钮置灰并提示去浏览器打开 Release 页。
 *
 * 网络访问通过顶部「开发版」右侧的代理下拉选择代理地址（进入页面时按本地已有测速结果自动选最快的地址，
 * 不等本轮自动测速结束）；列表检查按「当前选中代理 → 其余可达代理 → 直连」逐个尝试，下载时「代理加速」
 * 按钮按当前选中的代理拼接地址，「原地址」走 GitHub 直连。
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
                title = { Text("更新") },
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

/** 更新通道：正式版（最近 5 个 Release）/ 开发版（最近 5 个预发布 Debug 包）。 */
private enum class ReleaseChannel(val label: String) {
    STABLE("正式版"),
    DEV("开发版"),
}

/** 等待旧系统存储权限授权的 APK 下载请求。 */
private data class PendingApkDownload(val url: String, val assetName: String?)

/** 下载按钮下拉所需的代理列表、测速状态与回调。 */
private data class ProxyMenuState(
    val proxies: List<GithubProxyEntity>,
    val testingPrefixes: Set<String>,
    val selectedPrefix: String?,
    val onSelect: (String) -> Unit,
    val onOpenConfig: () -> Unit,
)

/** 单个代理的测速状态文案：测速中优先，其次响应时间/不可达/未测速。 */
internal fun proxyLatencyText(entity: GithubProxyEntity, testing: Boolean): String = when {
    testing -> "测速中…"
    entity.latencyMs != null -> "${entity.latencyMs} ms"
    entity.testedAt != null -> "不可达"
    else -> "未测速"
}

/**
 * 更新页正文（B7.4）：不带 Scaffold / 顶栏，供两处复用——
 * 独立页 [AppReleaseScreen]，以及设置页的「更新」分页（`SettingsScreen` 的 tab 2）。
 */
@Composable
fun AppReleaseContent(
    container: AppContainer,
    modifier: Modifier = Modifier,
    onOpenProxyConfig: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val proxyVm: GithubProxyViewModel = viewModel {
        GithubProxyViewModel(
            repository = container.githubProxyRepository,
            client = container.clients.thirdParty,
        )
    }
    val proxies by proxyVm.proxies.collectAsStateWithLifecycle()
    val testingPrefixes by proxyVm.testingPrefixes.collectAsStateWithLifecycle()
    val selectedStored by proxyVm.selectedPrefix.collectAsStateWithLifecycle()
    val effectiveSelected = resolveSelectedProxyPrefix(proxies, selectedStored)
    val proxyMenu = ProxyMenuState(
        proxies = proxies,
        testingPrefixes = testingPrefixes,
        selectedPrefix = effectiveSelected,
        onSelect = { prefix -> proxyVm.selectProxy(prefix) },
        onOpenConfig = onOpenProxyConfig,
    )
    var selectionReady by remember { mutableStateOf(false) }
    // 进入更新页时立即按本地已有测速结果选最快的代理（不等本轮自动测速结果），
    // 之后的检查/刷新/代理下载都以顶部下拉选择的代理为准。
    LaunchedEffect(Unit) {
        val loaded = container.githubProxyRepository.all()
        val fastest = resolveSelectedProxyPrefix(loaded, null)
        if (fastest != null) proxyVm.selectProxy(fastest)
        selectionReady = true
    }
    // 进入更新页自动测速：每个地址按自己的最近测速时间做 1 小时间隔判断。
    LaunchedEffect(Unit) { proxyVm.autoTestStale() }

    var channel by remember { mutableStateOf(ReleaseChannel.STABLE) }
    // null = 加载中；非空即对应通道检查的终态。
    var stableState by remember { mutableStateOf<ReleaseCheck?>(null) }
    var devState by remember { mutableStateOf<DevReleaseCheck?>(null) }
    var pendingDownload by remember { mutableStateOf<PendingApkDownload?>(null) }
    val storagePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val pending = pendingDownload
        pendingDownload = null
        when {
            pending == null -> Unit
            granted -> startApkDownload(context, pending.url, pending.assetName)
            else -> Toast.makeText(context, "未授予存储权限，无法调用系统下载", Toast.LENGTH_SHORT).show()
        }
    }
    val downloadApk: (String, String?) -> Unit = { url, assetName ->
        if (needsLegacyStoragePermission(context)) {
            pendingDownload = PendingApkDownload(url, assetName)
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            startApkDownload(context, url, assetName)
        }
    }

    val reloadStable: () -> Unit = {
        stableState = null
        scope.launch {
            val loaded = container.githubProxyRepository.all()
            val selected = resolveSelectedProxyPrefix(loaded, proxyVm.selectedPrefix.value)
            // 手动刷新一律 force：不吃 6 小时缓存，结果照常回写缓存。
            stableState = checkRelease(
                client = container.clients.thirdParty,
                currentVersion = BuildConfig.VERSION_NAME,
                cache = container.cacheRepository,
                force = true,
                proxies = loaded,
                selectedProxyPrefix = selected,
            )
        }
    }
    val reloadDev: () -> Unit = {
        devState = null
        scope.launch {
            val loaded = container.githubProxyRepository.all()
            val selected = resolveSelectedProxyPrefix(loaded, proxyVm.selectedPrefix.value)
            devState = checkDevRelease(
                client = container.clients.thirdParty,
                cache = container.cacheRepository,
                force = true,
                proxies = loaded,
                selectedProxyPrefix = selected,
            )
        }
    }

    LaunchedEffect(channel, selectionReady) {
        if (!selectionReady) return@LaunchedEffect
        when (channel) {
            ReleaseChannel.STABLE -> if (stableState == null) {
                val loaded = container.githubProxyRepository.all()
                val selected = resolveSelectedProxyPrefix(loaded, proxyVm.selectedPrefix.value)
                stableState = checkRelease(
                    client = container.clients.thirdParty,
                    currentVersion = BuildConfig.VERSION_NAME,
                    cache = container.cacheRepository,
                    proxies = loaded,
                    selectedProxyPrefix = selected,
                )
            }
            ReleaseChannel.DEV -> if (devState == null) {
                val loaded = container.githubProxyRepository.all()
                val selected = resolveSelectedProxyPrefix(loaded, proxyVm.selectedPrefix.value)
                devState = checkDevRelease(
                    client = container.clients.thirdParty,
                    cache = container.cacheRepository,
                    proxies = loaded,
                    selectedProxyPrefix = selected,
                )
            }
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = channel == ReleaseChannel.STABLE,
                    onClick = { channel = ReleaseChannel.STABLE },
                    label = { Text(ReleaseChannel.STABLE.label) },
                )
                FilterChip(
                    selected = channel == ReleaseChannel.DEV,
                    onClick = { channel = ReleaseChannel.DEV },
                    label = { Text(ReleaseChannel.DEV.label) },
                )
                // 「开发版」右侧的代理选择下拉：更新页的列表检查、刷新与代理下载都以它选中的地址为准。
                ProxySelectorDropdown(
                    proxyMenu = proxyMenu,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .widthIn(max = 140.dp),
                )
            }
            // 手动刷新：忽略 6 小时缓存重新打接口（正式版 / 开发版都按当前通道走）。
            IconButton(
                onClick = {
                    when (channel) {
                        ReleaseChannel.STABLE -> reloadStable()
                        ReleaseChannel.DEV -> reloadDev()
                    }
                },
            ) {
                Icon(NgaIcons.Refresh, contentDescription = "刷新（忽略缓存）")
            }
        }

        Text(
            text = "检查结果缓存 6 小时；要立刻重查，点右上角刷新。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        when (channel) {
            ReleaseChannel.STABLE -> when (val result = stableState) {
                null -> LoadingBlock()

                is ReleaseCheck.Releases -> StableReleasesBlock(
                    currentVersion = result.currentVersion,
                    versionCode = BuildConfig.VERSION_CODE,
                    releases = result.releases,
                    context = context,
                    onDownload = downloadApk,
                    proxyMenu = proxyMenu,
                )

                ReleaseCheck.Failed -> FailedBlock(onRetry = reloadStable)
            }

            ReleaseChannel.DEV -> when (val result = devState) {
                null -> LoadingBlock()

                is DevReleaseCheck.Releases -> DevReleasesBlock(
                    releases = result.releases,
                    context = context,
                    onDownload = downloadApk,
                    proxyMenu = proxyMenu,
                )

                DevReleaseCheck.NotFound -> DevMissingBlock()

                DevReleaseCheck.Failed -> FailedBlock(onRetry = reloadDev)
            }
        }
    }
}

@Composable
private fun LoadingBlock(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth().padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator()
    }
}

/** 正式版通道：当前版本信息 + 最近最多 5 个 Android 正式版列表。 */
@Composable
private fun StableReleasesBlock(
    currentVersion: String,
    versionCode: Int,
    releases: List<GithubRelease>,
    context: Context,
    onDownload: (url: String, assetName: String?) -> Unit,
    proxyMenu: ProxyMenuState,
    modifier: Modifier = Modifier,
) {
    val isDev = isDevVersion(currentVersion)
    val latest = releases.firstOrNull()
    val hasUpdate = !isDev && latest?.let { isNewer(it.tagName.orEmpty(), currentVersion) } == true
    val statusText = when {
        isDev -> "当前为开发版，不推送正式版更新提醒；下方可直接查看或下载正式版。"
        hasUpdate -> "发现新版本：${latest.tagName.orEmpty()}"
        else -> "已是最新正式版"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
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
                    text = if (isDev) "当前版本（开发版）" else "当前版本",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "$currentVersion（versionCode $versionCode）",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hasUpdate) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Text(text = "最近正式版（最多 $STABLE_RELEASE_LIMIT 个）", style = MaterialTheme.typography.titleSmall)

        if (releases.isEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "仓库里还没有 Android 正式版 Release。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            releases.forEach { release ->
                StableReleaseCard(
                    release = release,
                    context = context,
                    onDownload = onDownload,
                    proxyMenu = proxyMenu,
                )
            }
        }

        Text(
            text = "下载调用系统下载服务（「代理加速」按顶部下拉当前选中的代理地址下载）；完成后在通知栏点击安装。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 单个正式版：标题、发布时间、更新说明、同一行双下载按钮（代理加速（跟顶部代理下拉） / 原地址）。 */
@Composable
private fun StableReleaseCard(
    release: GithubRelease,
    context: Context,
    onDownload: (url: String, assetName: String?) -> Unit,
    proxyMenu: ProxyMenuState,
    modifier: Modifier = Modifier,
) {
    val apkUrl = release.apkAssetUrl
    val releaseUrl = release.htmlUrl

    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = release.name?.takeIf { it.isNotBlank() } ?: release.tagName.orEmpty(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            release.tagName?.takeIf { it.isNotBlank() }?.let { tag ->
                Text(
                    text = "tag：$tag",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            formatReleaseTime(release.publishedAt)?.let { time ->
                Text(
                    text = "发布时间：$time",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            release.apkDownloadCount?.let { count ->
                Text(
                    text = "下载次数：$count",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

            Text(text = "更新说明", style = MaterialTheme.typography.titleSmall)
            ReleaseBodyText(body = release.body, emptyText = "（该版本未附带更新说明）", context = context)

            if (apkUrl != null) {
                DownloadButtonsRow(
                    apkUrl = apkUrl,
                    assetName = release.apkAsset?.name,
                    onDownload = onDownload,
                    proxyMenu = proxyMenu,
                )
            } else {
                Text(
                    text = "该版本未附带 APK，请在浏览器打开 Release 页查看。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!releaseUrl.isNullOrBlank()) {
                TextButton(
                    onClick = { openUrl(context, releaseUrl) },
                    modifier = Modifier.align(Alignment.End),
                ) { Text("在浏览器打开 Release 页") }
            }
        }
    }
}

/**
 * Release 更新说明：GitHub API 返回的是 Markdown，按 Markdown 渲染；空说明展示占位文案。
 * 说明里的外链仍走系统浏览器（[openUrl]），不走内嵌 WebView。
 */
@Composable
private fun ReleaseBodyText(
    body: String?,
    emptyText: String,
    context: Context,
    modifier: Modifier = Modifier,
) {
    val markdown = body?.takeIf { it.isNotBlank() }
    if (markdown == null) {
        Text(
            text = emptyText,
            style = MaterialTheme.typography.bodyMedium,
            modifier = modifier,
        )
    } else {
        MarkdownContent(
            markdown = markdown,
            onOpenUrl = { url -> openUrl(context, url) },
            modifier = modifier,
        )
    }
}

/** 更新页顶部代理选择下拉：展示响应时间并按升序排列，末项进入代理配置页。 */
@Composable
private fun ProxySelectorDropdown(
    proxyMenu: ProxyMenuState,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val sorted = remember(proxyMenu.proxies) { sortGithubProxiesForDisplay(proxyMenu.proxies) }
    val selected = sorted.firstOrNull {
        proxyMenu.selectedPrefix != null && it.prefix.equals(proxyMenu.selectedPrefix, ignoreCase = true)
    }
    Box(modifier = modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = (selected?.label ?: "选择代理") + " ▾",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            sorted.forEach { proxy ->
                val isTesting = proxy.prefix in proxyMenu.testingPrefixes
                val isSelected = proxy.prefix.equals(proxyMenu.selectedPrefix, ignoreCase = true)
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                text = (if (isSelected) "✓ " else "") + proxy.label,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = "${proxy.prefix} · ${proxyLatencyText(proxy, isTesting)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    onClick = {
                        expanded = false
                        proxyMenu.onSelect(proxy.prefix)
                    },
                )
            }
            if (sorted.isNotEmpty()) {
                HorizontalDivider()
            }
            DropdownMenuItem(
                text = { Text("配置代理地址列表…") },
                onClick = {
                    expanded = false
                    proxyMenu.onOpenConfig()
                },
            )
        }
    }
}

/** 同一行两个下载按钮：左「代理加速」（按顶部下拉选中的代理下载）、右「原地址」。 */
@Composable
private fun DownloadButtonsRow(
    apkUrl: String,
    assetName: String?,
    onDownload: (url: String, assetName: String?) -> Unit,
    proxyMenu: ProxyMenuState,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = {
                val prefix = proxyMenu.selectedPrefix
                if (!prefix.isNullOrBlank()) {
                    onDownload(buildGithubProxyUrl(prefix, apkUrl), assetName)
                }
            },
            enabled = !proxyMenu.selectedPrefix.isNullOrBlank(),
            modifier = Modifier.weight(1f),
        ) { Text("代理加速") }
        OutlinedButton(
            onClick = { onDownload(apkUrl, assetName) },
            modifier = Modifier.weight(1f),
        ) { Text("原地址") }
    }
}

/** 开发版通道：最近最多 5 个预发布 Debug 包，逐个展示下载入口（同样代理优先）。 */
@Composable
private fun DevReleasesBlock(
    releases: List<GithubRelease>,
    context: Context,
    onDownload: (url: String, assetName: String?) -> Unit,
    proxyMenu: ProxyMenuState,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = "最近开发版（最多 $DEV_RELEASE_LIMIT 个）", style = MaterialTheme.typography.titleSmall)

        if (releases.isEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "仓库里还没有符合条件的 Android 开发版 Release。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            releases.forEach { release ->
                DevReleaseCard(
                    release = release,
                    context = context,
                    onDownload = onDownload,
                    proxyMenu = proxyMenu,
                )
            }
        }

        Text(
            text = "下载调用系统下载服务（「代理加速」按顶部下拉当前选中的代理地址下载）；完成后在通知栏点击安装。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 单个开发版：标题、tag、构建时间、更新说明、同一行双下载按钮（代理加速（跟顶部代理下拉） / 原地址）。 */
@Composable
private fun DevReleaseCard(
    release: GithubRelease,
    context: Context,
    onDownload: (url: String, assetName: String?) -> Unit,
    proxyMenu: ProxyMenuState,
    modifier: Modifier = Modifier,
) {
    val apkUrl = release.apkAssetUrl
    val releaseUrl = release.htmlUrl

    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = release.name?.takeIf { it.isNotBlank() } ?: release.tagName.orEmpty(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "开发版 · 预发布（tag：${release.tagName.orEmpty()}）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            formatReleaseTime(release.publishedAt)?.let { time ->
                Text(
                    text = "构建时间：$time",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            release.apkDownloadCount?.let { count ->
                Text(
                    text = "下载次数：$count",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

            Text(text = "更新说明", style = MaterialTheme.typography.titleSmall)
            ReleaseBodyText(body = release.body, emptyText = "（该开发版未附带更新说明）", context = context)

            if (apkUrl != null) {
                DownloadButtonsRow(
                    apkUrl = apkUrl,
                    assetName = release.apkAsset?.name,
                    onDownload = onDownload,
                    proxyMenu = proxyMenu,
                )
            } else {
                Text(
                    text = "该开发版未附带 APK，请在浏览器打开 Release 页查看。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!releaseUrl.isNullOrBlank()) {
                TextButton(
                    onClick = { openUrl(context, releaseUrl) },
                    modifier = Modifier.align(Alignment.End),
                ) { Text("在浏览器打开 Release 页") }
            }
        }
    }
}

/** 开发版通道：仓库还没有发布过开发版。 */
@Composable
private fun DevMissingBlock(
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(text = "暂无开发版", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "仓库里还没有发布过开发版（预发布 tag：${DEV_RELEASE_TAG_PREFIX}yyyyMMdd-HHmmss）。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun FailedBlock(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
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

/** Android 9 及以下写公共「下载」目录需要运行时存储权限；Android 10+ 不需要。 */
private fun needsLegacyStoragePermission(context: Context): Boolean =
    Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) != PackageManager.PERMISSION_GRANTED

/** 调用系统下载服务入队 APK，并用 Toast 反馈结果（不启动浏览器、不在应用内直接下载）。 */
private fun startApkDownload(context: Context, url: String, assetName: String?) {
    val fileName = apkDownloadFileName(assetName)
    val result = enqueueApkDownload(context, url, fileName)
    val message = if (result.isSuccess) {
        "已交给系统下载，完成后在通知栏点击安装"
    } else {
        "调用系统下载失败"
    }
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}

/**
 * 拉起系统浏览器打开 Release 页等普通链接；没有可处理的应用时只弹 Toast，不让页面崩。
 * APK 下载按钮不走这里，而是交给系统下载服务。
 */
private fun openUrl(context: Context, url: String?) {
    if (url.isNullOrBlank()) return
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
    val opened = runCatching { context.startActivity(intent) }.isSuccess
    if (!opened) {
        Toast.makeText(context, "没有可打开该链接的应用", Toast.LENGTH_SHORT).show()
    }
}