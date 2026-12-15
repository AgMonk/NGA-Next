# AGENTS.md · Android 客户端开发约定

本目录（`NGA-ANDROID-JPC`）是单工作区开发：源码就在这个目录里，分支 `android/base`，**不 push 到远程**。任务由主会话下派、子智能体改代码、主会话真机验收，流程见仓库根 `SKILLS/主会话派活与验收.md`。

> 全局规则仍以仓库根 `AGENTS.md` 为准（取材优先级、写操作只能落在 `fid=-993945`、临时文件放 `.tmp/`、commit 前缀 `android-jpc:` 等）。本文只补 Android 专属做法。
>
> 旧的 git worktree 隔离（`tools/worktree.ps1 join/sync/merge/device-acquire`）与 `tools/board.ps1` 看板**已停用**：脚本文件可能还在，但不再作为流程要求。

## 1. 干活位置

- 直接在 `NGA-ANDROID-JPC/` 里改，**不要**再建 `worktrees/` 或 `agent/<名字>` 分支。
- 分支固定 `android/base`，不 push（`main` 只承载文档与上游代码）。
- 一个文件同一时刻只有一个执行方在改；共用文件的改动由主会话统一安排，避免并发覆盖。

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

- [ ] `git status` 里只有自己负责的文件；`git add` 逐文件加，禁 `git add .`
- [ ] `compileDebugKotlin` 通过，`testDebugUnitTest` 全绿，新增逻辑带用例
- [ ] 真机（无真机才模拟器）上点过主路径与空态，截图留证
- [ ] 试过一条失败路径（断网 / 空数据 / 未登录 / 无权限），文案能读、不崩
- [ ] 没目视到的路径写进交接说明，别当成已验
- [ ] commit 前缀 `android-jpc:`，按功能分组，不 push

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

- **`Unresolved reference` 但别的目录能编**：先确认自己在 `android/base` 最新提交上（`git log --oneline -1`），别在旧基线上改。
- **APK 装不上 / 应用被踢回登录页**：确认 `-r` 安装、别 `pm clear`；换了签名要卸载重装，会丢登录态。
- **不要 `git clean -fdx`**：会删掉 `local.properties` 与 `jks/`，两者不入库，删了要手工恢复。
- **同一时刻最多 2 个 Gradle 编译**：每个 daemon 约 2 GB 堆，再多会拖慢全场。
- **模拟器起不来**：先看 `adb devices` 是否只剩 `offline` 的旧实例，`adb kill-server` 再试，必要时 `-wipe-data`。