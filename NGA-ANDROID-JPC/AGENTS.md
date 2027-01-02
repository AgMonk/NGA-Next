# AGENTS.md · Android 客户端开发约定

本目录（`NGA-ANDROID-JPC`）是 Android 源码；仓库根主工作区保持 `main`，Android 开发在 `worktrees/dev-android-{目标版本号}` 独立 worktree 中进行（见仓库根 `AGENTS.md` 分支模型）。任务由主会话下派、子智能体改代码、主会话真机验收，流程见仓库根 `SKILLS/主会话派活与验收.md`。

> 全局规则仍以仓库根 `AGENTS.md` 为准（取材优先级、写操作只能落在 `fid=-10000004`、临时文件放 `.tmp/`、commit 前缀 `android-jpc:` 等）。本文只补 Android 专属做法。
>
> 旧的 `tools/worktree.ps1` 自动化隔离（join/sync/merge/device-acquire）与 `tools/board.ps1` 看板**已停用**（脚本文件可能还在，但不再作为流程要求）；现在直接用原生 `git worktree` 手工管理，路径统一为仓库根下的 `worktrees/`。

## 1. 干活位置

- 仓库根主工作区**始终保持 `main` 分支**，不要切到开发分支；先在主工作区 `git checkout main && git pull --ff-only`，再从 `main` 创建当前版本的 worktree 与分支：`git worktree add worktrees/dev-android-0.1.6 -b dev-android-0.1.6 main`。之后所有修改、构建、提交、push 都在 `worktrees/dev-android-{目标版本号}` 目录内进行；不要建 `android/base` 或 `agent/<名字>` 分支。
- 分支固定为 **`dev-android-{目标版本号}`**，只放 Android 及其依赖的改动，不混入 Web 端提交；每完成一轮改动就直接 push（遵循全局 Git 使用规范），开发版打包由 `dev-android-*` 分支推送触发，发版合并 `main` 后删除 worktree 与临时分支。**同一时间只保留一个未合并的 Android 开发分支**，发版合并删除后再开下一版本（开发版巡检与标签比较按单活动分支设计）。
- **新 worktree 的本地文件初始化**：worktree 不会带上被忽略的本机文件。首次使用前把主工作区的 `NGA-ANDROID-JPC/local.properties` 复制到 worktree 对应目录（或设置 `ANDROID_HOME`）；需要本地构建正式版时同样复制 `NGA-ANDROID-JPC/jks/`（不入库）；`NGA-ANDROID-JPC/.tmp/` 在各 worktree 独立。
- 共用文件的改动由主会话统一安排，同一文件同一时刻只有一个执行方在改（任务由主会话下派、子智能体开发、主会话真机验收，完整流程见 `SKILLS/主会话派活与验收.md`）；若同一特性需要在 Web 端同步实现，由 Web 端在自己的 `worktrees/dev-web-{目标版本号}` 分支单独提交。

## 2. 设备：真机优先

1. **有真机就用真机**：`adb devices` 查串号，加 `-s <serial>` 指定。
2. **没有真机才起模拟器**：`emulator -avd <名字>`，之后统一用 `emulator-5554`。
3. 装包用 `adb install -r <apk>` 保登录态，**验收期间不重装清数据**（清了要重新登录，还会丢掉待验状态）。
4. 编译不需要设备；只有装机、截图、`androidTest` 才占用设备。

```powershell
& '<本机工具目录>\Android\sdk\platform-tools\adb.exe' devices
& '<本机工具目录>\Android\sdk\platform-tools\adb.exe' -s <serial> install -r <apk>
& '<本机工具目录>\Android\sdk\platform-tools\adb.exe' -s <serial> shell am start -W -n com.nga.next.debug/com.nga.next.app.MainActivity
```

取界面文本与坐标用 `uiautomator dump` 后拉回落地的 xml；截图用 `exec-out screencap -p`。

## 3. 任务从哪来

`功能追踪表.md` 是功能清单，`状态`/`负责` 两列**可以直接编辑**（不再走看板脚本）。状态流转：`⬜ 待领取 → 🚧 开发中 → 🧪 待测试 → ✅ 完成`，打回回 `🚧`。

改内容列（`web-vite`/`落点`/`上游说明`）时只改自己负责的行，不要顺手重排。

## 4. 构建与测试

```powershell
$env:JAVA_HOME="$env:USERPROFILE\.jdks\ms-17.0.18"
$env:GRADLE_USER_HOME='<本机工具目录>\gradle'    # 依赖缓存，离线可用

cd <worktree>\NGA-ANDROID-JPC    # <worktree> = <repo>\worktrees\dev-android-{目标版本号}；不要在 main 主工作区构建
& .\gradlew.bat --offline :app:compileDebugKotlin
& .\gradlew.bat --offline :app:testDebugUnitTest
& .\gradlew.bat --offline :app:assembleDebug
```

`NGA-WEB-API/kotlin` 与 `NGA-BBSCODE-TO-JSON/kotlin` 走 `includeBuild` 复合构建，改完 App 侧自动带上，不需要单独发布。

单测基线：App JVM **247 条 / 33 suite**，只增不减。

每轮改动先过 `:app:compileDebugKotlin` 与 `:app:testDebugUnitTest`（新增逻辑带用例），再把「待目视路径」写进交接说明。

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
├── changelog/                        # 各版本更新说明 <versionName>.md（正式版 Release notes 来源）
└── .tmp/                             # 临时产物（截图、抓包、临时脚本），不入库
```

## 7. 会踩的坑

- **`Unresolved reference` 但别的目录能编**：先确认自己在当前 `dev-android-{目标版本号}` 分支最新提交上（`git log --oneline -1`），别在旧基线上改。
- **APK 装不上 / 应用被踢回登录页**：确认 `-r` 安装、别 `pm clear`；换了签名要卸载重装，会丢登录态。
- **不要 `git clean -fdx`**：会删掉 `local.properties` 与 `jks/`，两者不入库，删了要手工恢复。
- **同一时刻最多 2 个 Gradle 编译**：每个 daemon 约 2 GB 堆，再多会拖慢全场。
- **模拟器起不来**：先看 `adb devices` 是否只剩 `offline` 的旧实例，`adb kill-server` 再试，必要时 `-wipe-data`。

## 8. 开发版打包与发布（GitHub Actions 自动打包为主，本地脚本兜底）

触发词：「发开发版」「开发版发布」「打包开发版」（命中时直接执行，不要只给方案）。

**机制**（`.github/workflows/android-jpc-dev.yml`，push 即时触发 + 每小时巡检兜底 + 时间戳 tag 发布，保留最新 5 个）：

- 每次构建使用独立 tag `android-jpc-dev-<打包时间 yyyyMMdd-HHmmss>`（UTC+8），指向本次构建提交（推送事件为 `GITHUB_SHA`，巡检为解析出的目标分支提交），创建预发布 Release（prerelease，`--latest=false`，不抢正式版 latest）；资产固定命名 `NGA-Next-dev.apk`，下载地址随 tag 变化。
- 发布成功后清理历史开发版：按时间戳从新到旧只保留最新 5 个 `android-jpc-dev-yyyyMMdd-HHmmss` 的 Release 与 tag，其余删除；迁移前的旧固定滚动标签 `android-jpc-dev` 也一并清理。
- 触发：
  - `push`：推送到 `dev-android-*` 临时分支（如 `dev-android-0.1.6`）且改动命中 `NGA-ANDROID-JPC/**`（纯 `*.md` 文档除外）、`NGA-WEB-API/kotlin/**`、`NGA-BBSCODE-TO-JSON/kotlin/**`、`.github/workflows/android-jpc-dev.yml` 时立即触发。
  - `schedule`：每小时第 05 分巡检兜底（GitHub 的 schedule 可能延迟甚至丢事件，不能作为唯一触发）；巡检只取提交最新的 `dev-android-*` 远程分支作为目标提交，没有任何 `dev-android-*` 分支时跳过（不会打包 `main`）。
  - 以上两种事件和 `workflow_dispatch` 都会先由 `check` job 找最新的 `android-jpc-dev-yyyyMMdd-HHmmss` tag：若它指向的提交与目标提交相同则跳过，不同（或尚无时间戳 tag）才打包。
  - `workflow_dispatch`：手动触发（`ref` 选当前的 `dev-android-{目标版本号}` 分支），输入 `force=true` 可忽略最新开发版 tag 是否已指向目标提交，强制重打目标提交；非 `dev-android-*` 分支会被拒绝。
- `build` job 做什么：
  1. 按北京时间生成本次 tag `android-jpc-dev-yyyyMMdd-HHmmss`；校验仓库 Secret `ANDROID_DEBUG_KEYSTORE_BASE64`（`HOME-PC` 本机 `~/.android/debug.keystore` 的 base64）存在 → JDK 17 → 用 runner 自带 `sdkmanager` 补装 `platforms;android-37.1`、`build-tools;37.0.0`、`platform-tools`（不用 `android-actions/setup-android`）。
  2. `gradle/actions/setup-gradle` 缓存 `~/.gradle`；把 Secret 还原到 runner 的 `~/.android/debug.keystore`（校验能用默认密码 `android` 打开、别名 `androiddebugkey`），并通过环境变量 `ANDROID_DEBUG_KEYSTORE_FILE` 显式传给 `app/build.gradle.kts` 的 `debug` signingConfig（不依赖 AGP 默认偏好路径）；打包后用 `apksigner verify --print-certs` 校验 APK 证书 SHA-256 与该 keystore 导出一致，不一致直接失败。注意：Secret 来自 `HOME-PC` 的 `~/.android/debug.keystore`，与其它机器（如 `WORK-PC`）本地 `~/.android/debug.keystore` 不是同一把 key，证书指纹不同。
  3. `chmod +x gradlew` → `./gradlew :app:assembleDebug --no-daemon --console=plain`；产物复制为 `NGA-Next-dev.apk` 并算 SHA-256 与体积。
  4. 生成 Release notes：构建时间（UTC+8）、提交短 SHA @ 当前 `dev-android-*` 分支、构建类型、产物与 SHA-256、自上次开发版（最新时间戳 tag 指向的提交，首次迁移回退旧固定标签）以来 `NGA-ANDROID-JPC` / `NGA-WEB-API/kotlin` / `NGA-BBSCODE-TO-JSON/kotlin` 的提交（首次发布列最近 10 条）。
  5. 用本次时间戳 tag 创建预发布 Release（`--target "$TARGET_SHA" --prerelease --latest=false`）→ 校验 Release 非草稿/预发布、资产 `NGA-Next-dev.apk` 存在、远端 tag 指向目标提交。
  6. 清理旧开发版 Release/远端 tag：只保留最新 5 个时间戳 tag（本次发布的双保险永不删）；旧固定标签 `android-jpc-dev` 的 Release 与 tag 也清理掉。
- `concurrency: android-jpc-dev`（不取消进行中的运行），同一时刻只有一轮打包；开发版 channel 在设置-更新页展示最近最多 5 个 `android-jpc-dev-*` 预发布（缓存 `release:dev:v3`，6 小时，TTL 同正式版）。

**执行步骤**（发开发版默认走 Actions）：

1. 确认要发的改动已提交并推送当前 `dev-android-{目标版本号}` 分支（workflow 从该分支构建；本地未提交/未推送的改动不会进包）。
2. 影响 Android 构建的改动推送到 `dev-android-*` 分支后会自动触发，无需等整点；只有纯文档等未命中 paths 的改动不会触发。要立刻重打当前提交或推送未触发时再手动 dispatch（`force=true` 用于同一提交强制重打）：

   ```powershell
   $out = "protocol=https`nhost=github.com`n`n" | git credential fill 2>$null
   $tok = (($out | Where-Object { $_ -like 'password=*' }) -replace '^password=','').Trim()
   $h = @{ Authorization = "Bearer $tok"; Accept = 'application/vnd.github+json'; 'User-Agent'='nga-next-setup' }
   Invoke-RestMethod -Method Post -Uri 'https://api.github.com/repos/AgMonk/NGA-Next/actions/workflows/android-jpc-dev.yml/dispatches' -Headers $h -ContentType 'application/json' -Body '{"ref":"dev-android-0.1.6"}'
   # 强制重打当前 dev-android-{目标版本号}：-Body '{"ref":"dev-android-0.1.6","inputs":{"force":true}}'
   ```

3. 轮询该 workflow run 直到 `completed`，核对 `conclusion=success`；失败时下载 job log 定位（常规检查：Secret 是否存在、keystore 能否打开、SDK 组件、`gradlew` 可执行位、资产/标签校验）。
4. 核验：`GET /repos/AgMonk/NGA-Next/releases?per_page=30` 中最新 `android-jpc-dev-yyyyMMdd-HHmmss` 应为非 draft、`prerelease=true`，资产含 `NGA-Next-dev.apk`，且 `git ls-remote --tags --refs origin refs/tags/<该 tag>` 指向本次 `dev-android-{目标版本号}` 提交；开发版时间戳 tag 总数不超过 5。用户要下载地址时给**完整 URL**（`https://github.com/AgMonk/NGA-Next/releases/download/<tag>/NGA-Next-dev.apk`，代理地址同加 `https://v4.gh-proxy.org/` 前缀），不要给短链（用户明确反感短链预览）。

**本地脚本兜底**（`tools/publish-dev.ps1`，需 PowerShell 7+）：用于不 push 就想在真机验证本地改动、或 Actions 不可用时临时出包。

在对应 worktree 根目录执行（脚本以所在 worktree 为仓库根，不要在 `main` 主工作区跑）：

```powershell
cd <worktree>
pwsh NGA-ANDROID-JPC/tools/publish-dev.ps1
```

- 做什么：探测 `JAVA_HOME`（回退 `~/.jdks/ms-17*`）与 `ANDROID_HOME`（回退 `local.properties` 的 `sdk.dir`）→ `gradlew.bat --offline :app:assembleDebug --console=plain`（产物 `app/build/outputs/apk/debug/NGA-Next-debug-<yyyyMMdd-HHmm>.apk`）→ 生成 notes（构建时间、本地提交与分支、是否有影响 APK 的未提交改动、自上次开发版以来的提交、`<!-- dev-sha:... -->`）→ 创建时间戳 tag `android-jpc-dev-yyyyMMdd-HHmmss` 的预发布 Release，上传 `NGA-Next-dev.apk` 并校验远端字节数与本地一致 → 清理最旧开发版 Release/tag 只保留最新 5 个（并清理旧固定标签 `android-jpc-dev`）。
- 参数：`-SkipBuild`（复用现有最新 debug APK 只发布）、`-Online`（新增依赖时去掉 `--offline`）、`-DryRun`（只构建并打印 notes，不写 GitHub）、`-Token`；`-Tag` 留空自动按当前时间生成，`-AssetName` 一般不改。
- Token 顺序：`-Token` → `GH_TOKEN` → `GITHUB_TOKEN` → `gh auth token` → `git credential fill`（本机 Windows 凭据管理器）。
- 与 Actions 机制的差异（重要）：
  - 本地脚本现在与 Actions 一样每次创建独立时间戳 tag 的预发布 Release，并只保留最新 5 个；它不会移动旧 tag，也不会触发 Actions。
  - 本地构建不受 tag 比较约束，也不经 Actions；工作区若有影响 APK 的未提交源码改动，notes 会标明「未提交改动：是」，发版前先确认。
  - 若希望本地版本不被每小时巡检淘汰：先把改动提交并推送当前 `dev-android-*` 分支（走正常 Actions 发布），或临时用自定义 `-Tag` / `-AssetName` 发到别的 Release。
- 脚本依赖 `pwsh`、Gradle 依赖缓存（`GRADLE_USER_HOME`）与可用的 Android SDK；若当前在云主机环境，需切回本机（`HOME-PC`）再执行。

**注意**：

- 签名一致性：Actions 开发版统一用 Secret `ANDROID_DEBUG_KEYSTORE_BASE64`（当前证书 SHA-256 `c8603f16f5bc119617a1fa37945d1ed32796b4a8b3567237df433e85a340c756`，即 `HOME-PC` 本机 `~/.android/debug.keystore`）；本地脚本用当前机器 `~/.android/debug.keystore`（`WORK-PC` 上证书 SHA-256 `2743402a01287613e625287ad1a5aa22ca696b5521158d02817b8219999bf9fe`）。两者签名不同，**不能互相覆盖安装**；只有在本机 keystore 与 Secret 是同一份（如 `HOME-PC`）时才一致。同一通道内覆盖安装可保留登录态；跨签名安装需先卸载 `com.nga.next.debug`（会丢登录态与本地数据）。正式版仍走 GitHub Actions（tag `android-jpc-v*`，见 `.github/workflows/android-jpc-release.yml` 与 §9），两者通道互不冲突。
- 发版只构建/上传，**不会自动提交**：没 push 到 `dev-android-*` 临时分支的代码不会被 Actions 打进开发版。
- 旧版本 App 的更新检查若本身有 bug，重发开发版后仍需用户手动装一次新版才恢复。

## 9. 正式版发布流程（GitHub Actions）

用户说「发正式版」「正式版发布」「打包正式版」时，按以下流程直接执行，不要只给方案。

**机制**（与 Web 的 `web-vite-release.yml` 对齐：`main` 目录推送触发 + 版本号单一来源 + changelog 作为更新说明）：

- 版本号唯一来源：`NGA-ANDROID-JPC/version.properties` 的 `versionName=X.Y.Z`；`app/build.gradle.kts` 读取它并推导 `versionCode = major*10000 + minor*100 + patch`（如 `0.1.2` → `102`），也可用 `-PngaVersionName` 临时覆盖。
- 每个版本的更新说明：`NGA-ANDROID-JPC/changelog/<versionName>.md`（与 `versionName` 一致，如 `0.1.6.md`），在当前版本 worktree 的临时分支上创建，固定按「新增」「优化」「修正」三个维度分节（`## 新增` / `## 优化` / `## 修正`）总结本版本变化；**面向非开发者的普通用户、写得简洁、不带技术细节**，写作细则见仓库根 `AGENTS.md` 的「changelog 写作要求」（要点：本版本新增功能的开发期微调并入「新增」，不写进「优化」；「优化」只写此前已有功能的改进）；正式版 Release notes 直接取该文件原文；缺失或为空会被 workflow 的 `check` 直接判失败。
- tag 规则：`android-jpc-v<versionName>`（如 `android-jpc-v0.1.2`），由 workflow 发布 Release 时自动创建，同时作为幂等标记（tag 已存在 = 该版本已发布过）。
- workflow：`.github/workflows/android-jpc-release.yml`
  - 触发：`main` 分支上命中 `NGA-ANDROID-JPC/**`（纯 `*.md` 文档除外）、`NGA-WEB-API/kotlin/**`、`NGA-BBSCODE-TO-JSON/kotlin/**` 的 push（由 `dev-android-{目标版本号}` 临时分支合并而来）；另保留 `workflow_dispatch` 手动兜底（输入 `force=true` 可覆盖同名 Release）。**没有定时巡检**。
  - `check` job：读 `version.properties` → 校验 `changelog/<versionName>.md` 存在且非空 → 推导 tag → `git ls-remote --tags --refs origin refs/tags/<tag>` 判断是否已存在；push 时已存在即视为「版本号没提升」，直接失败并提示先升 `versionName`（手动触发时 `force=true` 才覆盖）。
  - `build` job：校验 4 个签名 Secrets 非空（`ANDROID_KEYSTORE_BASE64` / `ANDROID_STORE_PASSWORD` / `ANDROID_KEY_ALIAS` / `ANDROID_KEY_PASSWORD`，取自 `jks/release.jks` + `jks/props.properties`）→ JDK 17 → 用 runner 自带 `$ANDROID_HOME` 的 `sdkmanager` 补装 `platforms;android-37.1`、`build-tools;37.0.0`、`platform-tools`（不用 `android-actions/setup-android`，Ubuntu 26.04 上会失败）→ 还原 keystore → `./gradlew :app:assembleRelease -PngaVersionName="$VERSION" --no-daemon` → `apksigner verify` 并校验证书 SHA-256 与 keystore 导出一致（`awk -F': ' '/SHA-256 digest/ {print $NF; exit}'`）→ 产物重命名为 `NGA-Next-<version>.apk` 并生成 SHA-256 → 生成 Release notes（**取 `changelog/<versionName>.md` 原文，再追加安装包与安装说明**）→ `gh release create "<tag>" ... --target "$GITHUB_SHA"` → 校验 Release 资产存在。
  - CI 环境（`CI` 非空）下 `settings.gradle.kts` 会跳过 aliyun / mavenLocal 镜像，直接走 Google / Maven Central / Gradle Plugin Portal（aliyun 偶发 502 会导致插件解析直接失败）。
- 注意仓库同时有 `web-*` 正式 Release，App 内正式版检查是拉 `/releases` 列表并筛选 tag 为 `android-jpc-v*` 的非草稿非预发布条目，不用 `releases/latest`。

**执行步骤**：

1. 在仓库根主工作区（保持 `main`）先 `git checkout main && git pull --ff-only`，再创建当前版本的独立 worktree 与分支 `dev-android-{目标版本号}`：`git worktree add worktrees/dev-android-0.1.6 -b dev-android-0.1.6 main`。首次使用新 worktree 先按 §1 补齐 `local.properties` 等被忽略文件；开发阶段的修改、构建、提交、push 都在 `worktrees/dev-android-0.1.6` 内进行，确认开发版已真机验收。
2. 在该 worktree 内改版本号并写 changelog：编辑 `NGA-ANDROID-JPC/version.properties` 的 `versionName`（只升不降，三段数字），创建 `NGA-ANDROID-JPC/changelog/<versionName>.md`，按「新增」「优化」「修正」三个维度总结本版本修改内容；一起提交并 push（commit 前缀 `android-jpc:`，如 `android-jpc: 版本号升至 0.1.6 并补充 changelog`）。若创建 worktree 时已改好版本号与 changelog，可跳过此步，但发版前必须确认二者已在分支上。
3. 回到仓库根主工作区（`main`），先 `git checkout main && git fetch origin && git pull --ff-only`（若 `main` 已有其他模块新提交或同样改过共享文档，先在 worktree 执行 `git fetch origin && git merge origin/main` 解决冲突并重跑校验），再合并并 push：`git merge --no-ff --cleanup=verbatim -F NGA-ANDROID-JPC/changelog/0.1.6.md dev-android-0.1.6 && git push origin main`（合并提交信息直接使用该 changelog 文件内容，保留 `##` 标题）。**这一步推送就是发布动作**，一次推送对应一个版本；忘了升版本号、缺少或写空 changelog 都会被 workflow 的 `check` 直接判失败。
4. 合并成功后确认 worktree 无未提交保留内容，删除 worktree 与临时分支：`git worktree remove --force worktrees/dev-android-0.1.6 && git branch -d dev-android-0.1.6 && git push origin --delete dev-android-0.1.6`（构建产物等被忽略文件会让普通 `git worktree remove` 拒绝删除）。
5. 轮询推送触发的 run 直到 `completed`，核对 `conclusion=success`；失败时下载该 run 的 job log 定位后再修（常规检查：版本号是否提升、changelog 是否存在且非空、Secrets 是否存在、Gradle 依赖源、`gradlew` 可执行位、证书校验脚本）。
6. 核验 Release 与资产：`GET /repos/AgMonk/NGA-Next/releases/tags/android-jpc-v<version>` 应返回非 draft、非 prerelease，资产名 `NGA-Next-<version>.apk`；下载链接：
   - 原地址：`https://github.com/AgMonk/NGA-Next/releases/download/android-jpc-v<version>/NGA-Next-<version>.apk`
   - 加速：`https://v4.gh-proxy.org/https://github.com/AgMonk/NGA-Next/releases/download/android-jpc-v<version>/NGA-Next-<version>.apk`
   - 用户要链接时给**完整 URL**，不要给短链。

手动兜底（推送未触发、或要在同一版本上重发时）：在 Actions 页面运行 `Android JPC Release`，或调用 API（`force=true` 覆盖同名 Release）：

```powershell
$out = "protocol=https`nhost=github.com`n`n" | git credential fill 2>$null
$tok = (($out | Where-Object { $_ -like 'password=*' }) -replace '^password=','').Trim()
$h = @{ Authorization = "Bearer $tok"; Accept = 'application/vnd.github+json'; 'User-Agent'='nga-next-setup' }
Invoke-RestMethod -Method Post -Uri 'https://api.github.com/repos/AgMonk/NGA-Next/actions/workflows/android-jpc-release.yml/dispatches' -Headers $h -ContentType 'application/json' -Body '{"ref":"main"}'
```

**排障备忘**：

- 旧版本 App 的更新检查依赖已安装 APK 里的解析代码；如果修复的是更新检查本身，旧 APK 仍可能有 bug，需要让用户手动装一次新版（或重发开发版）。
- 正式版构建失败且日志中 Gradle 插件解析报 aliyun 502：确认 `settings.gradle.kts` 的 `System.getenv("CI")` 分支生效。
- `gradlew` 报 `Permission denied`（exit 126）：检查 git 索引权限（`git ls-files -s NGA-ANDROID-JPC/gradlew` 应为 `100755`）。