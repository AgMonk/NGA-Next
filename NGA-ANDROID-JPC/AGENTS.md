# AGENTS.md · Android 客户端开发约定

本目录（`NGA-ANDROID-JPC`）是单工作区开发：源码就在这个目录里。任务由主会话下派、子智能体改代码、主会话真机验收，流程见仓库根 `SKILLS/主会话派活与验收.md`。

> 全局规则仍以仓库根 `AGENTS.md` 为准（取材优先级、写操作只能落在 `fid=-993945`、临时文件放 `.tmp/`、commit 前缀 `android-jpc:`、整合提交等）。本文只补 Android 专属做法。
>
> 旧的 git worktree 隔离（`tools/worktree.ps1 join/sync/merge/device-acquire`）与 `tools/board.ps1` 看板**已停用**：脚本文件可能还在，但不再作为流程要求。

## 1. 干活位置

- 直接在 `NGA-ANDROID-JPC/` 里改，**不要**再建 `worktrees/`、`android/base` 或 `agent/<名字>` 分支。
- 共用文件的改动由主会话统一安排，避免并发覆盖。

## 2. 设备：真机优先

1. **有真机就用真机**：`adb devices` 查串号，加 `-s <serial>` 指定。
2. **没有真机才起模拟器**：`emulator -avd <名字>`，之后统一用 `emulator-5554`。
3. 装包用 `adb install -r <apk>` 保登录态，**验收期间不重装清数据**（清了要重新登录，还会丢掉待验状态）。
4. 编译不需要设备；只有装机、截图、`androidTest` 才占用设备。

```powershell
& 'D:\work\repo\Android\sdk\platform-tools\adb.exe' devices
& 'D:\work\repo\Android\sdk\platform-tools\adb.exe' -s <serial> install -r <apk>
& 'D:\work\repo\Android\sdk\platform-tools\adb.exe' -s <serial> shell am start -W -n com.nga.next.debug/com.nga.next.app.MainActivity
```

取界面文本与坐标用 `uiautomator dump` 后拉回落地的 xml；截图用 `exec-out screencap -p`。

## 3. 任务从哪来

`功能追踪表.md` 是功能清单，`状态`/`负责` 两列**可以直接编辑**（不再走看板脚本）。状态流转：`⬜ 待领取 → 🚧 开发中 → 🧪 待测试 → ✅ 完成`，打回回 `🚧`。

改内容列（`web-vite`/`落点`/`上游说明`）时只改自己负责的行，不要顺手重排。

## 4. 构建与测试

```powershell
$env:JAVA_HOME='C:\Users\hjg71\.jdks\ms-17.0.18'
$env:GRADLE_USER_HOME='D:\work\repo\gradle'    # 依赖缓存，离线可用

cd <repo>\NGA-ANDROID-JPC
& .\gradlew.bat --offline :app:compileDebugKotlin
& .\gradlew.bat --offline :app:testDebugUnitTest
& .\gradlew.bat --offline :app:assembleDebug
```

`NGA-WEB-API/kotlin` 与 `NGA-BBSCODE-TO-JSON/kotlin` 走 `includeBuild` 复合构建，改完 App 侧自动带上，不需要单独发布。

单测基线：App JVM **247 条 / 33 suite**，只增不减。

## 5. 交付前自检

- [ ] `compileDebugKotlin` 通过，`testDebugUnitTest` 全绿，新增逻辑带用例
- [ ] 真机（无真机才模拟器）上点过主路径与空态，截图留证
- [ ] 试过一条失败路径（断网 / 空数据 / 未登录 / 无权限），文案能读、不崩
- [ ] 没目视到的路径写进交接说明，别当成已验

## 6. 目录速览

```
NGA-ANDROID-JPC/
├── app/src/main/java/com/nga/next/   # Compose UI + ViewModel + Repository
├── app/src/test/                     # JVM 单测
├── app/src/androidTest/              # 设备测试（要真机或模拟器）
├── 功能追踪表.md                      # 功能清单与状态
├── 开发计划.md                        # 里程碑与决策记录
└── .tmp/                             # 临时产物（截图、抓包、临时脚本），不入库
```

## 7. 会踩的坑

- **`Unresolved reference` 但别的目录能编**：先确认自己在 `main` 最新提交上（`git log --oneline -1`），别在旧基线上改。
- **APK 装不上 / 应用被踢回登录页**：确认 `-r` 安装、别 `pm clear`；换了签名要卸载重装，会丢登录态。
- **不要 `git clean -fdx`**：会删掉 `local.properties` 与 `jks/`，两者不入库，删了要手工恢复。
- **同一时刻最多 2 个 Gradle 编译**：每个 daemon 约 2 GB 堆，再多会拖慢全场。
- **模拟器起不来**：先看 `adb devices` 是否只剩 `offline` 的旧实例，`adb kill-server` 再试，必要时 `-wipe-data`。

## 8. 开发版打包与发布（GitHub Actions 自动打包为主，本地脚本兜底）

触发词：「发开发版」「开发版发布」「打包开发版」（命中时直接执行，不要只给方案）。

**机制**（`.github/workflows/android-jpc-dev.yml`，push 即时触发 + 每小时巡检兜底 + 时间戳 tag 发布，保留最新 5 个）：

- 每次构建使用独立 tag `android-jpc-dev-<打包时间 yyyyMMdd-HHmmss>`（UTC+8），指向本次 `GITHUB_SHA`，创建预发布 Release（prerelease，`--latest=false`，不抢正式版 latest）；资产固定命名 `NGA-Next-dev.apk`，下载地址随 tag 变化。
- 发布成功后清理历史开发版：按时间戳从新到旧只保留最新 5 个 `android-jpc-dev-yyyyMMdd-HHmmss` 的 Release 与 tag，其余删除；迁移前的旧固定滚动标签 `android-jpc-dev` 也一并清理。
- 触发：
  - `push`：推送到 `main` 且改动命中 `NGA-ANDROID-JPC/**`、`NGA-WEB-API/kotlin/**`、`NGA-BBSCODE-TO-JSON/kotlin/**`、`.github/workflows/android-jpc-dev.yml` 时立即触发。
  - `schedule`：每小时第 05 分巡检兜底（GitHub 的 schedule 可能延迟甚至丢事件，不能作为唯一触发）。
  - 以上两种事件和 `workflow_dispatch` 都会先由 `check` job 找最新的 `android-jpc-dev-yyyyMMdd-HHmmss` tag：若它指向的提交与 `main` 最新提交 `HEAD` 相同则跳过，不同（或尚无时间戳 tag）才打包。
  - `workflow_dispatch`：手动触发，输入 `force=true` 可忽略最新开发版 tag 是否已指向最新提交，强制重打当前 `main`（生成新的时间戳 tag/Release）。
- `build` job 做什么：
  1. 按北京时间生成本次 tag `android-jpc-dev-yyyyMMdd-HHmmss`；校验仓库 Secret `ANDROID_DEBUG_KEYSTORE_BASE64`（`DESKTOP-2I9ES8H` 本机 `~/.android/debug.keystore` 的 base64）存在 → JDK 17 → 用 runner 自带 `sdkmanager` 补装 `platforms;android-37.1`、`build-tools;37.0.0`、`platform-tools`（不用 `android-actions/setup-android`）。
  2. `gradle/actions/setup-gradle` 缓存 `~/.gradle`；把 Secret 还原到 runner 的 `~/.android/debug.keystore`（校验能用默认密码 `android` 打开、别名 `androiddebugkey`），并通过环境变量 `ANDROID_DEBUG_KEYSTORE_FILE` 显式传给 `app/build.gradle.kts` 的 `debug` signingConfig（不依赖 AGP 默认偏好路径）；打包后用 `apksigner verify --print-certs` 校验 APK 证书 SHA-256 与该 keystore 导出一致，不一致直接失败。注意：Secret 来自 `DESKTOP-2I9ES8H` 的 `~/.android/debug.keystore`，与其它机器（如 `GIN-WORK`）本地 `~/.android/debug.keystore` 不是同一把 key，证书指纹不同。
  3. `chmod +x gradlew` → `./gradlew :app:assembleDebug --no-daemon --console=plain`；产物复制为 `NGA-Next-dev.apk` 并算 SHA-256 与体积。
  4. 生成 Release notes：构建时间（UTC+8）、提交短 SHA @ `main`、构建类型、产物与 SHA-256、自上次开发版（最新时间戳 tag 的 `<!-- dev-sha:... -->` 记录，首次迁移回退旧固定标签）以来 `NGA-ANDROID-JPC` / `NGA-WEB-API/kotlin` / `NGA-BBSCODE-TO-JSON/kotlin` 的提交（首次发布列最近 10 条）。
  5. 用本次时间戳 tag 创建预发布 Release（`--target "$GITHUB_SHA" --prerelease --latest=false`）→ 校验 Release 非草稿/预发布、资产 `NGA-Next-dev.apk` 存在、远端 tag 指向 `GITHUB_SHA`。
  6. 清理旧开发版 Release/远端 tag：只保留最新 5 个时间戳 tag（本次发布的双保险永不删）；旧固定标签 `android-jpc-dev` 的 Release 与 tag 也清理掉。
- `concurrency: android-jpc-dev`（不取消进行中的运行），同一时刻只有一轮打包；开发版 channel 在设置-更新页展示最近最多 5 个 `android-jpc-dev-*` 预发布（缓存 `release:dev:v3`，6 小时，TTL 同正式版）。

**执行步骤**（发开发版默认走 Actions）：

1. 确认要发的改动已提交并推送 `main`（workflow 从 `main` 构建；本地未提交/未推送的改动不会进包）。
2. 影响 Android 构建的改动推送到 `main` 后会自动触发，无需等整点；只有文档等未命中 paths 的改动不会触发。要立刻重打当前提交或推送未触发时再手动 dispatch（`force=true` 用于同一提交强制重打）：

   ```powershell
   $out = "protocol=https`nhost=github.com`n`n" | git credential fill 2>$null
   $tok = (($out | Where-Object { $_ -like 'password=*' }) -replace '^password=','').Trim()
   $h = @{ Authorization = "Bearer $tok"; Accept = 'application/vnd.github+json'; 'User-Agent'='nga-next-setup' }
   Invoke-RestMethod -Method Post -Uri 'https://api.github.com/repos/AgMonk/NGA-Next/actions/workflows/android-jpc-dev.yml/dispatches' -Headers $h -ContentType 'application/json' -Body '{"ref":"main"}'
   # 强制重打当前 main：-Body '{"ref":"main","inputs":{"force":true}}'
   ```

3. 轮询该 workflow run 直到 `completed`，核对 `conclusion=success`；失败时下载 job log 定位（常规检查：Secret 是否存在、keystore 能否打开、SDK 组件、`gradlew` 可执行位、资产/标签校验）。
4. 核验：`GET /repos/AgMonk/NGA-Next/releases?per_page=30` 中最新 `android-jpc-dev-yyyyMMdd-HHmmss` 应为非 draft、`prerelease=true`，资产含 `NGA-Next-dev.apk`，且 `git ls-remote --tags --refs origin refs/tags/<该 tag>` 指向本次 `main` 提交；开发版时间戳 tag 总数不超过 5。用户要下载地址时给**完整 URL**（`https://github.com/AgMonk/NGA-Next/releases/download/<tag>/NGA-Next-dev.apk`，代理地址同加 `https://v4.gh-proxy.org/` 前缀），不要给短链（用户明确反感短链预览）。

**本地脚本兜底**（`tools/publish-dev.ps1`，需 PowerShell 7+）：用于不 push 就想在真机验证本地改动、或 Actions 不可用时临时出包。

```powershell
pwsh NGA-ANDROID-JPC/tools/publish-dev.ps1
```

- 做什么：探测 `JAVA_HOME`（回退 `~/.jdks/ms-17*`）与 `ANDROID_HOME`（回退 `local.properties` 的 `sdk.dir`）→ `gradlew.bat --offline :app:assembleDebug --console=plain`（产物 `app/build/outputs/apk/debug/NGA-Next-debug-<yyyyMMdd-HHmm>.apk`）→ 生成 notes（构建时间、本地提交与分支、是否有影响 APK 的未提交改动、自上次开发版以来的提交、`<!-- dev-sha:... -->`）→ 创建时间戳 tag `android-jpc-dev-yyyyMMdd-HHmmss` 的预发布 Release，上传 `NGA-Next-dev.apk` 并校验远端字节数与本地一致 → 清理最旧开发版 Release/tag 只保留最新 5 个（并清理旧固定标签 `android-jpc-dev`）。
- 参数：`-SkipBuild`（复用现有最新 debug APK 只发布）、`-Online`（新增依赖时去掉 `--offline`）、`-DryRun`（只构建并打印 notes，不写 GitHub）、`-Token`；`-Tag` 留空自动按当前时间生成，`-AssetName` 一般不改。
- Token 顺序：`-Token` → `GH_TOKEN` → `GITHUB_TOKEN` → `gh auth token` → `git credential fill`（本机 Windows 凭据管理器）。
- 与 Actions 机制的差异（重要）：
  - 本地脚本现在与 Actions 一样每次创建独立时间戳 tag 的预发布 Release，并只保留最新 5 个；它不会移动旧 tag，也不会触发 Actions。
  - 本地构建不受 tag 比较约束，也不经 Actions；工作区若有影响 APK 的未提交源码改动，notes 会标明「未提交改动：是」，发版前先确认。
  - 若希望本地版本不被每小时巡检淘汰：先把改动提交并推送 `main`（走正常 Actions 发布），或临时用自定义 `-Tag` / `-AssetName` 发到别的 Release。
- 脚本依赖 `pwsh`、Gradle 依赖缓存（`GRADLE_USER_HOME`）与可用的 Android SDK；若当前在云主机环境，需切回本机（`DESKTOP-2I9ES8H`）再执行。

**注意**：

- 签名一致性：Actions 开发版统一用 Secret `ANDROID_DEBUG_KEYSTORE_BASE64`（当前证书 SHA-256 `c8603f16f5bc119617a1fa37945d1ed32796b4a8b3567237df433e85a340c756`，即 `DESKTOP-2I9ES8H` 本机 `~/.android/debug.keystore`）；本地脚本用当前机器 `~/.android/debug.keystore`（`GIN-WORK` 上证书 SHA-256 `2743402a01287613e625287ad1a5aa22ca696b5521158d02817b8219999bf9fe`）。两者签名不同，**不能互相覆盖安装**；只有在本机 keystore 与 Secret 是同一份（如 `DESKTOP-2I9ES8H`）时才一致。同一通道内覆盖安装可保留登录态；跨签名安装需先卸载 `com.nga.next.debug`（会丢登录态与本地数据）。正式版仍走 GitHub Actions（tag `android-jpc-v*`，见 `.github/workflows/android-jpc-release.yml` 与 §9），两者通道互不冲突。
- 发版只构建/上传，**不会自动提交**：没 push 到 `main` 的代码不会被 Actions 打进开发版。
- 旧版本 App 的更新检查若本身有 bug，重发开发版后仍需用户手动装一次新版才恢复。

## 9. 正式版发布流程（GitHub Actions）

用户说「发正式版」「正式版发布」「打包正式版」时，按以下流程直接执行，不要只给方案。

**机制**（与 Web 的 `web-vite-release.yml` 对齐，定时巡检 tag + 版本号单一来源）：

- 版本号唯一来源：`NGA-ANDROID-JPC/version.properties` 的 `versionName=X.Y.Z`；`app/build.gradle.kts` 读取它并推导 `versionCode = major*10000 + minor*100 + patch`（如 `0.1.2` → `102`），也可用 `-PngaVersionName` 临时覆盖。
- tag 规则：`android-jpc-v<versionName>`（如 `android-jpc-v0.1.2`），由 workflow 发布 Release 时自动创建，同时作为幂等标记（tag 已存在 = 该版本已发布过）。
- workflow：`.github/workflows/android-jpc-release.yml`
  - 触发：每天 UTC 14:00（北京时间 22:00）cron 巡检；`workflow_dispatch` 手动触发（输入 `force=true` 可覆盖同名 Release）；push `android-jpc-v*` tag 时校验 tag 与 `version.properties` 一致，不一致直接失败。
  - `check` job：读 `version.properties` → 推导 tag → `git ls-remote --tags --refs origin refs/tags/<tag>` 判断是否已存在；已存在且非 force 则跳过构建。
  - `build` job：校验 4 个签名 Secrets 非空（`ANDROID_KEYSTORE_BASE64` / `ANDROID_STORE_PASSWORD` / `ANDROID_KEY_ALIAS` / `ANDROID_KEY_PASSWORD`，取自 `jks/release.jks` + `jks/props.properties`）→ JDK 17 → 用 runner 自带 `$ANDROID_HOME` 的 `sdkmanager` 补装 `platforms;android-37.1`、`build-tools;37.0.0`、`platform-tools`（不用 `android-actions/setup-android`，Ubuntu 26.04 上会失败）→ 还原 keystore → `./gradlew :app:assembleRelease -PngaVersionName="$VERSION" --no-daemon` → `apksigner verify` 并校验证书 SHA-256 与 keystore 导出一致（`awk -F': ' '/SHA-256 digest/ {print $NF; exit}'`）→ 产物重命名为 `NGA-Next-<version>.apk` 并生成 SHA-256 → 生成 Release notes（自上一个 `android-jpc-v*` tag 以来的提交 + 安装说明）→ `gh release create "<tag>" ... --target "$GITHUB_SHA"` → 校验 Release 资产存在。
  - CI 环境（`CI` 非空）下 `settings.gradle.kts` 会跳过 aliyun / mavenLocal 镜像，直接走 Google / Maven Central / Gradle Plugin Portal（aliyun 偶发 502 会导致插件解析直接失败）。
- 注意仓库同时有 `web-*` 正式 Release，App 内正式版检查是拉 `/releases` 列表并筛选 tag 为 `android-jpc-v*` 的非草稿非预发布条目，不用 `releases/latest`。

**执行步骤**：

1. 改版本号：编辑 `NGA-ANDROID-JPC/version.properties` 的 `versionName`（只升不降，三段数字）。
2. 提交并推送 `main`（commit 前缀 `android-jpc:`，如 `android-jpc: 版本号升至 0.1.3`；注意 workflow 从 `main` 读取代码与版本号，不 push 不会生效）。
3. 手动触发（或等每日 cron）：在 GitHub Actions 页面运行 `Android JPC Release` 工作流，或调用 API：

   ```powershell
   $out = "protocol=https`nhost=github.com`n`n" | git credential fill 2>$null
   $tok = (($out | Where-Object { $_ -like 'password=*' }) -replace '^password=','').Trim()
   $h = @{ Authorization = "Bearer $tok"; Accept = 'application/vnd.github+json'; 'User-Agent'='nga-next-setup' }
   Invoke-RestMethod -Method Post -Uri 'https://api.github.com/repos/AgMonk/NGA-Next/actions/workflows/android-jpc-release.yml/dispatches' -Headers $h -ContentType 'application/json' -Body '{"ref":"main"}'
   ```

4. 轮询 run 状态直到 `completed`，核对 `conclusion=success`；失败时下载该 run 的 job log 定位后再修（常规检查：Secrets 是否存在、Gradle 依赖源、`gradlew` 可执行位、证书校验脚本）。
5. 核验 Release 与资产：`GET /repos/AgMonk/NGA-Next/releases/tags/android-jpc-v<version>` 应返回非 draft、非 prerelease，资产名 `NGA-Next-<version>.apk`；下载链接：
   - 原地址：`https://github.com/AgMonk/NGA-Next/releases/download/android-jpc-v<version>/NGA-Next-<version>.apk`
   - 加速：`https://v4.gh-proxy.org/https://github.com/AgMonk/NGA-Next/releases/download/android-jpc-v<version>/NGA-Next-<version>.apk`
   - 用户要链接时给**完整 URL**，不要给短链。

**排障备忘**：

- 旧版本 App 的更新检查依赖已安装 APK 里的解析代码；如果修复的是更新检查本身，旧 APK 仍可能有 bug，需要让用户手动装一次新版（或重发开发版）。
- 正式版构建失败且日志中 Gradle 插件解析报 aliyun 502：确认 `settings.gradle.kts` 的 `System.getenv("CI")` 分支生效。
- `gradlew` 报 `Permission denied`（exit 126）：检查 git 索引权限（`git ls-files -s NGA-ANDROID-JPC/gradlew` 应为 `100755`）。