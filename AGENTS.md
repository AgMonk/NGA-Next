# AGENTS 协作铁律

## 模块专属规则（先读对应模块 AGENTS.md）

本文只写全仓库通用规则；改动对应模块前必须先读该模块的 `AGENTS.md`：

- **Android 客户端（`NGA-ANDROID-JPC/`）**：开发与验收流程、设备（真机优先）、构建与单测、目录结构、开发版/正式版发布等见 **`NGA-ANDROID-JPC/AGENTS.md`**。
- **Web 客户端（`NGA-WEB-VITE/`）**：测试浏览器优先级、构建与部署、发布等见 **`NGA-WEB-VITE/AGENTS.md`**。
- 其他模块（`NGA-WEB-API`、`NGA-OFFICIAL-JS`、`NGA-BBSCODE-TO-JSON`、`NGA-BBSCODE-SMILES`）当前没有独立 `AGENTS.md`，遵循本文；若新增模块专属规则，写到该模块目录的 `AGENTS.md` 并在此登记。

## 参考来源优先级

实现与解析各模块数据时，按以下顺序取材：

1. **接口路径/参数/调用方式**：以官方 JS 实际拼接结果为准（`NGA-OFFICIAL-JS/data/*.js`）。
2. **数据的解析方式与语义（后端参考）**：在官方 JS 以外，**多参考 `<本地源码>\kotlin\nga-web-api`**（仓库地址：https://gitee.com/AgMonk/nga-web-api ）——模型定义（如 `TopicRow`/`ForumEntry`/`IndexForumsBody`）、状态位枚举（如 `TopicStatus`/`ReplyStatus`/`NoticeStatus`）、反序列化器（对象/数组双形态归一）与拦截器（编码剥离、JS 变量包裹剥离）是已验证的语义事实来源；官方 JS 未覆盖的字段语义（如 `type` 状态位、`bit` 位标志、GBK 编码端点）优先以 Kotlin 实现为准。
3. **数据的解析方式与语义（前端参考）**：`<本地源码>\vue\ts-nga-local`（仓库地址：https://gitee.com/AgMonk/ts-nga-local ）——Vue3+TS 客户端，用于参考模型构建与字段解析（如 `UserDetail` 的 `reputation` 字符串拆分、`userForum` 取 `[1]`、`AccountStatus` 的 `bit` 位映射与文案）。**注意编码差异**：该项目 HTTP 层未做整包 GB18030 解码，靠 `decodeGBK` 处理百分号编码字段；NGA-WEB-VITE 的 HTTP 层已按 Content-Type 整包解码（见 `00-conventions.md` 9.18.2），**不要照搬其 `decodeGBK` 二次解码**。
4. **功能落地与交互参考（最全的客户端实现）**：`<本地源码>\android\nga-kot`——Kotlin/Android 客户端，`README.md` 声明覆盖官方九成以上常用功能。其接口层直接依赖 `com.gin.nga:nga-web-api`（`gradle/libs.versions.toml` 的 `libs.nga.web.api`，即上面第 2 项），所以**它不提供新的接口契约**，价值在于「一个功能怎么做完整」：
   - 写操作全链路（发帖 `activity/PostActivity.kt` + `fragment/post/*`、私信 `activity/pm/*`、道具 `fragment/main/me/item/*`、投票 `VoteActivity`、举报、编辑历史 `EditHistoryProvider`、签到/任务）；
   - 列表与阅读的完整分支（`fragment/topiclist/*`、`fragment/replylist/*`，含 HTML 模板降级 `ReplyPageHtmlFragment`）；
   - 官方 BBCode 的另一种落地方式：`webview/BbsCodeWebView` 直接跑官方 `bbscode.js`，原生能力经 `JsAndroidInterface` 回传（可对照检查自研 bbscode 解析的缺项）；
   - 边界处理（不可见/审核中楼层、被屏蔽内容、单收藏夹直接收藏不弹窗等）。
   **它是只读参考**：接口参数仍以官方 JS 为准，Android 专属能力（通知栏、WorkManager、Room、WebView 渲染）不要往 Web 端硬搬。
5. **只读实测**：本地 Cookie 实测用于核对；与上述来源冲突时登记到 `NGA-WEB-API/documents/implementation-differences.md`，不擅自取舍。

## 写操作实测约束（强制）

- **发帖类写操作只能在 `fid=-10000004`（本账号「示例版面」个人版面）内进行**：新主题、回复、引用、评论（贴条）、编辑、投票等一律如此。
- **禁止在公共版面**（如 `fid=650` 原神等真实版面）**发布任何测试帖、测试回复或评论**，即使只是验证链路；公共版面只做只读请求（prepare 被频率限制拦下时同样不要重试提交）。
- 写操作受「发言间隔」限制（约 30~45s，`39:你在N秒后方可发言`），批量实测时逐个间隔执行，不要靠重试硬闯。
- 只读实测（`read.php`/`thread.php`/`nuke.php` 查询、`prepare` 准备）不受此限，但仍避免高频连发触发限流。

## 契约发现回灌（强制）

各客户端模块（NGA-WEB-VITE 等）在实现与实测中获得的**新契约发现**（接口形态、编码行为、字段语义、错误形态、可用/不可用的参数组合），必须**随时同步回 `NGA-WEB-API/documents`** 对应分篇与 `00-conventions.md`（追加实测小节），并在提交前检查无未同步项——文档是唯一契约事实源，客户端实现不得私藏实测结论。

- **落点**：在发现方所属客户端对应的 worktree / 临时分支（Android 发现落 `worktrees/dev-android-{目标版本号}` 的 `dev-android-{目标版本号}` 分支，Web 发现落 `worktrees/dev-web-{目标版本号}` 的 `dev-web-{目标版本号}` 分支）上单独做一个 `web-api:` 提交，与发现它的客户端提交同批 push；不混入 `web-vite:` / `android-jpc:` 提交，也不要把另一端客户端的改动带进同一分支，不直接进 `main`。纯文档提交不会触发任何打包工作流；若同时改动 `NGA-WEB-API/kotlin/**` 则按 Android 路径触发构建。若当前没有进行中的版本分支，先按分支模型从 `main` 创建对应模块下一个目标版本的 worktree / 临时分支再提交。
- **进 `main`**：随所属模块的临时分支 → `main` 发布合并整支带入；不单独 cherry-pick 到 `main`。
- **编号与并发**：`NGA-WEB-API/documents/00-conventions.md` 只在文件尾追加；节号在编辑当下重读文件尾取最大号 +1，不预占；**改前和合回 `main` 前都先在对应 worktree 执行 `git fetch origin && git merge origin/main` 同步最新 `main`**，再重读文件尾取号（各模块分支各自 push 成功不代表编号不冲突，冲突会在合并时暴露）；合并若仍有冲突，按最新 `main` 尾号重排本分支新增小节并检查无重号；同一契约发现只回灌一次（落在发现方所属客户端的分支），另一端不重复追加，等合并后引用；已有小节不改写，纠错标「（YYYY-MM-DD 更正）」或另起新节。
- **可追溯**：提交信息加 `Contract-Backfill: 00-conventions.md §9.NN[, XxxApi.md §N]`，无新契约写 `Contract-Backfill: none`；客户端提交只引用节号，不重复抄契约正文。

## 分支模型（main + 按模块拆分的 dev-{模块}-{目标版本号} 临时分支）

- **`main`：正式发布分支**。只接收从临时开发分支合并过来的发布提交；以下仓库级内容不属于某个客户端版本，可直接在 `main` 提交（不触发正式版发布）：根 `AGENTS.md`、`SKILLS/**`、`.github/workflows/**`；自动化同步工作流（`NGA-OFFICIAL-JS - 官方脚本同步`、`NGA-BBSCODE-SMILES - 表情数据同步`、`NGA-WEB-API - 版面声望门槛同步`）直接向 `main` 提交同步数据也属例外。其他代码与模块内文档不要直接提交到 `main`。
- **不常驻 `dev` 分支**。Android 与 Web 各自使用独立的临时分支，**一个开发分支里不得混杂 Android 与 Web 两端的提交**：
  - Android：`dev-android-{目标版本号}`（如 `dev-android-0.1.6`），只放 `NGA-ANDROID-JPC` 及其依赖（`NGA-WEB-API/kotlin`、`NGA-BBSCODE-TO-JSON`、`NGA-WEB-API/documents` 契约回灌等）的改动；
  - Web：`dev-web-{目标版本号}`（如 `dev-web-0.1.5`），只放 `NGA-WEB-VITE` 及其依赖（`NGA-WEB-API/documents` 契约回灌等）的改动；
  - 每个临时分支都从 `main` 创建，功能、修复、文档（含契约回灌）全部在对应模块的 worktree / 分支中提交并直接 push。
- **主工作区保持在 `main`，开发分支各自用 worktree（强制）**：仓库根主工作区始终停在 `main` 分支，不要 checkout 开发分支；每个开发分支使用独立的 git worktree，统一放在项目根目录下的 `worktrees/`（已在 `.gitignore` 中）。创建前先在主工作区 `git checkout main && git pull --ff-only`：
  - Android：`git worktree add worktrees/dev-android-{目标版本号} -b dev-android-{目标版本号} main`
  - Web：`git worktree add worktrees/dev-web-{目标版本号} -b dev-web-{目标版本号} main`
  - 所有修改、构建、提交、push 都在对应 worktree 目录中进行；主工作区只用于同步 `main`、合并发版和清理 worktree / 分支。
  - **同一模块同一时间只保留一个未合并的开发分支 / worktree**（发版合并并删除后再开下一版本），避免开发版巡检和发布说明在多个 `dev-android-*` 分支间漂移；Android 与 Web 的 worktree 可同时存在。
  - **新 worktree 不继承被忽略的本机文件**（`local.properties`、`jks/`、`node_modules`、`.tmp/` 缓存等）；首次使用按各模块 `AGENTS.md` 的初始化说明补齐。
  - **同一特性需要在两端实现时分别提交**：Android 与 Web 各自在自己的 worktree / 分支里提交（`android-jpc:` 与 `web-vite:` 各成提交组），不要跨分支 cherry-pick，不要把一个特性混进同一分支或同一提交。
- 从 `main` 创建分支后先修改对应模块版本号，并在模块目录下创建 `changelog/{目标版本号}.md` 描述本版本修改内容；changelog 固定按「新增」「优化」「修正」三个维度分节（`## 新增` / `## 优化` / `## 修正`）总结本版本变化：
  - Android：`NGA-ANDROID-JPC/version.properties` 的 `versionName=X.Y.Z`，changelog 为 `NGA-ANDROID-JPC/changelog/<versionName>.md`；
  - Web：`NGA-WEB-VITE/package.json` 的 `version`，changelog 为 `NGA-WEB-VITE/changelog/<version>.md`。
  - 版本号只能升不能降；Android 的 `versionCode` 由 `versionName` 推导。
- **changelog 写作要求（强制，Release notes 直接取原文）**：
  - **读者是非开发者的普通用户**：只写用户在界面上看得到、用得上的变化，一句话一条，简洁直白，不铺垫背景、不解释实现。
  - **不写技术细节**：类名/函数名、接口与字段名、数据库版本与迁移、状态保存方式、依赖与构建配置、提交号、文件路径等一律不出现；用户感知不到的内部重构不写。
  - **「新增」只写本版本新出现的功能**，按该功能最终的形态描述；开发过程中对它的反复微调、改文案、改交互都并入这一条，不单独另起条目。
  - **「优化」只写此前版本已有功能的改进**，不写本版本新增功能在开发期间的微调。
  - **「修正」只写用户遇到过的错误现象已修好**；同一件事只出现在一个分节里，不跨节重复。
- **进 `main` 的每次 Android / Web 更新，必须在同一次推送里提升对应版本号并提供对应的 `changelog/<版本号>.md`**（否则正式版工作流会校验失败，不会重复发布同名版本）。
- 正式版打包由 **`main` 上对应目录的推送**触发：`android-jpc-release.yml`（`NGA-ANDROID-JPC/**`、`NGA-WEB-API/kotlin/**`、`NGA-BBSCODE-TO-JSON/kotlin/**`）与 `web-vite-release.yml`（`NGA-WEB-VITE/**`），Release 更新说明直接取对应模块的 `changelog/<版本号>.md`（缺失或为空会让工作流失败）。
- Android 开发版（Debug）由 **`dev-android-*` 临时分支的推送**触发打包（`android-jpc-dev.yml`）。
- GitHub Actions 工作流显示名称统一为 **`{模块名} - 流程名中文`**（如 `NGA-ANDROID-JPC - 正式版发布`、`NGA-WEB-VITE - 正式版发布`）。
- **合并与清理流程（按模块逐个完成，不同模块必须分次 push）**：
  1. 在对应 worktree 中完成改动，确认版本号与 `changelog/<版本号>.md` 已提交并 push；若 `main` 已有其他模块新提交或共享文档（尤其 `00-conventions.md`）也有改动，先在 worktree 执行 `git fetch origin && git merge origin/main` 处理冲突并重跑校验。
  2. 回到仓库根主工作区（`main`），先执行 `git fetch origin && git pull --ff-only`；每次只处理一个模块：`git merge --squash dev-xxx-{目标版本号}`，再以 `<模块前缀>: <版本号>` 为提交标题、该模块 `changelog/<版本号>.md` 原文为提交正文（保留 `##` 标题）进行整合提交；不同模块的改动不得混进同一提交，分支内若含 `web-api:` 契约回灌等独立模块提交，按模块拆分保留对应提交，不混入客户端模块提交。
  3. **立即单独执行 `git push origin main`**：每次推送的待推送区间内只能包含一个模块的提交，不得先把多个模块的整合提交都堆在本地再统一 push；多个模块需要发版时，按模块依次完成「整合提交 → 单独 push」（例如先合并并 push `android-jpc`，再合并并 push `web-vite`），确保各模块正式版工作流独立触发；一次推送对应一次正式版发布。
  4. 该模块推送成功后删除其 worktree 与临时分支：确认无未提交保留内容后执行 `git worktree remove --force worktrees/dev-xxx-{目标版本号}`——构建产物/依赖缓存等被忽略文件会让不带 `--force` 的 remove 失败；Windows 下若因长路径报错，清理残留目录后确认 `git worktree list`；随后执行 `git branch -d dev-xxx-{目标版本号}`、`git push origin --delete dev-xxx-{目标版本号}`。
- 模块目录内的纯文档改动（`*.md`）不触发正式版工作流，但仍先提交到对应模块 worktree 的临时分支（契约回灌跟随发现方所属客户端的分支），随该版本合并进 `main`；代码与模块内文档都不要直接往 `main` 提（仓库级协作文档/CI 配置见上）。

## 多会话协作

工作区中**可能存在多个 AI 会话同时工作**（不同会话各自负责不同模块或任务）：

- 工作区中出现的其他文件改动，若**与本会话工作无关，一律无视**，不做任何处理（不还原、不提交、不评论）。
- 若需要修改的文件**与本会话工作有关**（且可能同时被其他会话改动），修改前先重新读取最新内容，基于最新版本做增量修改，**注意不要相互覆盖**。
- **提交 commit 时，只提交本会话修改的内容**：逐文件 `git add` 本会话实际改动的文件，**禁止** `git add .` / `git add -A` / `git commit -a` 等会把无关改动一并带入的命令。

## Commit Message 格式

提交 commit 时，以自己模块名（不含 "NGA" 前缀）作为 commit message 前缀。

```
<模块简称>: <描述>

示例：
official-js: 新增官方 JS 文件归档
bbscode-to-json: 修复加粗标签解析逻辑
bbscode-smiles: 更新表情映射表
web-api: 新增帖子详情接口
android-jpc: 实现首页帖子列表
```

其中模块简称对应关系：

| 完整模块名 | Commit 前缀 |
|-----------|-------------|
| NGA-OFFICIAL-JS | official-js |
| NGA-BBSCODE-TO-JSON | bbscode-to-json |
| NGA-BBSCODE-SMILES | bbscode-smiles |
| NGA-WEB-API | web-api |
| NGA-WEB-VITE | web-vite |
| NGA-ANDROID-JPC | android-jpc |

## 临时文件规则

实测脚本、响应快照、临时工具等中间产物**一律放在当前项目目录下的 `.tmp/` 中**（如 `NGA-WEB-API/.tmp/`）。

- **禁止**写入系统临时目录（`$env:TEMP`、`/tmp`、`AppData/Local/Temp`）或桌面等工作区外的任何路径——工作区外的写操作会频繁触发授权请求，打断协作。
- `.tmp/` 目录不入仓：首次创建时确认其已被本地 exclude 或 `.gitignore` 排除。
- 临时文件用完即删，不留存 Cookie 等凭据内容；确需保留的实测记录写入 `documents/` 正式文档。
