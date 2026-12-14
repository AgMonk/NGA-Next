# AGENTS.md · Android 客户端并行开发接入

本目录（`NGA-ANDROID-JPC`）由**多个 Agent 并行开发**。你如果是新加入的 Agent，读完本文即可开工，不需要找人对接。

> 全局规则仍以仓库根 `AGENTS.md` 为准（取材优先级、写操作只能用 `fid=-993945`、临时文件放 `.tmp/`、commit 前缀 `android-jpc:` 等）。本文只补 Android 专属的并行接入方式。

## 1. 第一步：建自己的工作区

**不要直接在仓库根目录写代码。** 仓库根是 `main` 分支，只装文档；Android 源码在 `android/base` 分支。

```powershell
cd <repo>\NGA-ANDROID-JPC
pwsh tools/worktree.ps1 join <你的名字>
```

名字用小写字母/数字（2–20 位，如 `codearts`、`api1`）。命令会：

- 建分支 `agent/<你的名字>`（从 `android/base` 起，含全部源码）
- 建工作区 `<repo>\worktrees\NGA-Next-<你的名字>`
- 复制 `local.properties`（本地 SDK 路径，不入库）
- 打印你的路径与构建命令

之后**所有读写都在自己的工作区里**，仓库根只被 Git 用来合并。多个 Agent 同时 `join` 有文件锁保护，不会撞 `index.lock`。

## 2. 四条硬规则

1. **只 commit 到自己的分支。** 不要 commit/push 到 `main`，不要 push 任何分支（远程只收 main 的文档）。
2. **共享文件只登记、不直接改**：`HomeScreen.kt`、`AppContainer.kt`、`routes/` 的路由表、`libs.versions.toml`、`build.gradle.kts`。需要改动就写进任务单，由 main 统一改，否则合并必冲突。
3. **交付前自己合 base**：`pwsh tools/worktree.ps1 merge <你的名字>`，把自己的 `agent/<名字>` 合进 `android/base`。**谁交付谁合**，qa 只验合并后的 `android/base`；没合过就 `submit` 会被脚本直接拦下并提示这条命令。
4. **模拟器只有测试（qa）能操作。** 设备是独占资源，而且只能由 qa 碰——开发 Agent 装自己的 APK 会互相打断，也让验收结果不可复现。非 qa 执行 `device-acquire` 会被脚本直接拒绝，`adb install`/截图/`androidTest` 一律交给 qa 做。qa 用设备前租约、用完释放：

```powershell
pwsh tools/worktree.ps1 device-status
pwsh tools/worktree.ps1 device-acquire qa "验收哪些条目"
# … install / 截图 …
pwsh tools/worktree.ps1 device-release qa
```

租约 40 分钟，重新 `device-acquire` 即续租；不合规的旧租约（持有者不是 qa）会被忽略并由 qa 接管。**编译不需要租约**，只有设备操作需要。开发 Agent 自测靠单测 + 编译，界面留给 qa 目视，把「待目视的路径」写进交接说明。

## 3. 任务从哪来

`功能追踪表.md` 是共用看板，216 项功能各有 `状态`、`负责` 两列。

```powershell
pwsh tools/board.ps1 list waiting          # 待领取
pwsh tools/board.ps1 claim  7.17 <你的名字>  # 认领：⬜ → 🚧
pwsh tools/worktree.ps1 merge <你的名字>      # 交付：自己的分支合进 android/base（submit 会检查）
pwsh tools/board.ps1 submit 7.17 <你的名字>  # 交付：🚧 → 🧪
pwsh tools/board.ps1 note   7.17 "补了附件映射"
```

`⬜ 待领取 → 🚧 开发中 → 🧪 待测试 → ✅ 完成`，打回回 `🚧`。只有 `qa` 能 `pass`/`reject`。

`submit` 会先校验 `agent/<你的名字>` 是否已并入 `android/base`：没合就报错并让你去跑 `merge`——qa 只对合并后的 base 做验收，代码停在个人分支上等于没交付。

**不要用编辑器直接改状态列**——会绕过文件锁，把别人的更新冲掉。状态变更一律走 `board.ps1`（独占锁 + 行级替换）。

## 4. 构建与测试

```powershell
$env:JAVA_HOME='E:\repository\jdks\eclipse_adoptium-21-amd64-windows.2'
$env:GRADLE_USER_HOME='E:\repository'    # 所有工作区共享依赖缓存

cd <repo>\worktrees\NGA-Next-<你的名字>\NGA-ANDROID-JPC
& .\gradlew.bat --offline :app:testDebugUnitTest    # App 单测
& .\gradlew.bat --offline :app:assembleDebug        # 出 APK
```

`NGA-WEB-API/kotlin` 与 `NGA-BBSCODE-TO-JSON/kotlin` 走 `includeBuild` 复合构建，改完 App 侧自动带上，不需要单独发布。

装到模拟器（**只有 qa 做**，其他 Agent 交给 qa 目视）：

```powershell
& 'E:\repository\android-sdk\platform-tools\adb.exe' -s emulator-5554 install -r <apk>
& 'E:\repository\android-sdk\platform-tools\adb.exe' -s emulator-5554 shell am start -W -n com.nga.next.debug/com.nga.next.app.MainActivity
```

基线：App JVM 92 条、API 141 条、BBCode 84 条全绿。改完不要低于这个数。

## 5. 交付前自检

- [ ] `git status` 里只有自己负责的文件
- [ ] `:app:testDebugUnitTest` 绿，新增逻辑带用例
- [ ] 1440×3120（560dpi）看过主路径与空态
- [ ] 试过一条失败路径（断网 / 空数据 / 无权限），文案能读、不崩
- [ ] `board.ps1 submit` 已执行，末列写清「改了什么、验了什么、没验什么」

## 6. 目录速览

```
NGA-ANDROID-JPC/
├── app/src/main/java/com/nga/next/   # Compose UI + ViewModel + Repository
├── app/src/test/                     # JVM 单测
├── app/src/androidTest/              # 设备测试（要租模拟器）
├── tools/board.ps1                   # 任务看板（状态流转）
├── tools/worktree.ps1                # 工作区 + 设备租约
├── 功能追踪表.md                      # 216 项功能清单与看板
├── 开发计划.md                        # 里程碑与决策记录（D1–D25）
└── .tmp/                             # 临时产物，不入库
worktrees/                            # 各 Agent 工作区（已 gitignore）
```

## 7. 会踩的坑

- **`git worktree add` 报 index.lock**：另一个 Agent 在建工作区，等 10 秒重试；`join` 内部已加锁重试。
- **编译报 `Unresolved reference` 但别的目录能编**：你的工作区落后了，`pwsh tools/worktree.ps1 sync <你的名字>`。
- **APK 装不上 / 被踢下线**：模拟器被别人占着，先 `device-status`。
- **不要 `git clean -fdx`**：会删掉 `local.properties` 和 `jks/`，两者不入库，删了要手工恢复。
- **同一时刻最多 2 个 Agent 编译**：每个 Gradle daemon 2 GB 堆，再多会拖慢全场。