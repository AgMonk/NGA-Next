# AGENTS 协作铁律

## 参考来源优先级

实现与解析各模块数据时，按以下顺序取材：

1. **接口路径/参数/调用方式**：以官方 JS 实际拼接结果为准（`NGA-OFFICIAL-JS/data/*.js`）。
2. **数据的解析方式与语义（后端参考）**：在官方 JS 以外，**多参考 `D:\work\source\kotlin\nga-web-api`**（仓库地址：https://gitee.com/AgMonk/nga-web-api ）——模型定义（如 `TopicRow`/`ForumEntry`/`IndexForumsBody`）、状态位枚举（如 `TopicStatus`/`ReplyStatus`/`NoticeStatus`）、反序列化器（对象/数组双形态归一）与拦截器（编码剥离、JS 变量包裹剥离）是已验证的语义事实来源；官方 JS 未覆盖的字段语义（如 `type` 状态位、`bit` 位标志、GBK 编码端点）优先以 Kotlin 实现为准。
3. **数据的解析方式与语义（前端参考）**：`D:\work\source\vue\ts-nga-local`（仓库地址：https://gitee.com/AgMonk/ts-nga-local ）——Vue3+TS 客户端，用于参考模型构建与字段解析（如 `UserDetail` 的 `reputation` 字符串拆分、`userForum` 取 `[1]`、`AccountStatus` 的 `bit` 位映射与文案）。**注意编码差异**：该项目 HTTP 层未做整包 GB18030 解码，靠 `decodeGBK` 处理百分号编码字段；NGA-WEB-VITE 的 HTTP 层已按 Content-Type 整包解码（见 `00-conventions.md` 9.18.2），**不要照搬其 `decodeGBK` 二次解码**。
4. **功能落地与交互参考（最全的客户端实现）**：`D:\work\source\android\nga-kot`——Kotlin/Android 客户端，`README.md` 声明覆盖官方九成以上常用功能。其接口层直接依赖 `com.gin.nga:nga-web-api`（`gradle/libs.versions.toml` 的 `libs.nga.web.api`，即上面第 2 项），所以**它不提供新的接口契约**，价值在于「一个功能怎么做完整」：
   - 写操作全链路（发帖 `activity/PostActivity.kt` + `fragment/post/*`、私信 `activity/pm/*`、道具 `fragment/main/me/item/*`、投票 `VoteActivity`、举报、编辑历史 `EditHistoryProvider`、签到/任务）；
   - 列表与阅读的完整分支（`fragment/topiclist/*`、`fragment/replylist/*`，含 HTML 模板降级 `ReplyPageHtmlFragment`）；
   - 官方 BBCode 的另一种落地方式：`webview/BbsCodeWebView` 直接跑官方 `bbscode.js`，原生能力经 `JsAndroidInterface` 回传（可对照检查自研 bbscode 解析的缺项）；
   - 边界处理（不可见/审核中楼层、被屏蔽内容、单收藏夹直接收藏不弹窗等）。
   **它是只读参考**：接口参数仍以官方 JS 为准，Android 专属能力（通知栏、WorkManager、Room、WebView 渲染）不要往 Web 端硬搬。
5. **只读实测**：本地 Cookie 实测用于核对；与上述来源冲突时登记到 `NGA-WEB-API/documents/implementation-differences.md`，不擅自取舍。

## 写操作实测约束（强制）

- **发帖类写操作只能在 `fid=-993945`（本账号「松下村塾」个人版面）内进行**：新主题、回复、引用、评论（贴条）、编辑、投票等一律如此。
- **禁止在公共版面**（如 `fid=650` 原神等真实版面）**发布任何测试帖、测试回复或评论**，即使只是验证链路；公共版面只做只读请求（prepare 被频率限制拦下时同样不要重试提交）。
- 写操作受「发言间隔」限制（约 30~45s，`39:你在N秒后方可发言`），批量实测时逐个间隔执行，不要靠重试硬闯。
- 只读实测（`read.php`/`thread.php`/`nuke.php` 查询、`prepare` 准备）不受此限，但仍避免高频连发触发限流。

## Web 端测试浏览器优先级（强制）

进行 Web 端测试（打开页面、验证渲染/交互/登录态）时，按以下优先级选择浏览器：

1. **本应用自带浏览器**（首选项）。
2. **本机 headless chrome**（前一项不可用时）。
3. **本机带窗口 chrome**（前两项均不可用时）。

- 调用第 3 种（本机带窗口 chrome）**必须先获得用户授权**，未经授权不得启动。
- 前一项能满足测试目标时，不要越级使用后面的方式。

## 契约发现回灌（强制）

各客户端模块（NGA-WEB-VITE 等）在实现与实测中获得的**新契约发现**（接口形态、编码行为、字段语义、错误形态、可用/不可用的参数组合），必须**随时同步回 `NGA-WEB-API/documents`** 对应分篇与 `00-conventions.md`（追加实测小节），并在提交前检查无未同步项——文档是唯一契约事实源，客户端实现不得私藏实测结论。

## 多会话协作

工作区中**可能存在多个 AI 会话同时工作**（不同会话各自负责不同模块或任务）：

- 工作区中出现的其他文件改动，若**与本会话工作无关，一律无视**，不做任何处理（不还原、不提交、不评论）。
- 若需要修改的文件**与本会话工作有关**（且可能同时被其他会话改动），修改前先重新读取最新内容，基于最新版本做增量修改，**注意不要相互覆盖**。
- **提交 commit 时，只提交本会话修改的内容**：逐文件 `git add` 本会话实际改动的文件，**禁止** `git add .` / `git add -A` / `git commit -a` 等会把无关改动一并带入的命令。

### Android 客户端（`NGA-ANDROID-JPC`）的开发与验收

**单工作区**，不再做多 worktree 隔离：

- 直接在仓库根、`main` 分支开发，每完成一轮改动就直接 push（遵循全局 Git 使用规范）。
- 任务由主会话下派、子智能体开发、主会话真机验收，完整流程见 **`SKILLS/主会话派活与验收.md`**。同一文件同一时刻只有一个执行方在改。
- 任务状态直接编辑 `功能追踪表.md`（`状态`/`负责` 两列由主会话维护即可）。旧的 `tools/board.ps1` 看板与 `tools/worktree.ps1` 的 create/sync/merge/device-acquire 机制**已停用**，模块内的 `NGA-ANDROID-JPC/AGENTS.md` 已同步改写。
- 设备**真机优先**，没有真机才起模拟器（细节见 `NGA-ANDROID-JPC/AGENTS.md` §2）；装包用 `adb install -r` 保留登录态，验收期间不重装清数据。
- 每轮改动先过 `:app:compileDebugKotlin` 与 `:app:testDebugUnitTest`（新增逻辑带用例），再把「待目视路径」写进交接说明。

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

## 整合提交（仅用户明确要求时）

触发词：「整合提交」。按以下规则执行：

- 将整合范围内的提交**按修改的模块分组，每个分组一个提交**，然后**强制 push**。
- 未指定范围时，以**当天的所有提交**作为整合范围。
- 若整合范围内遇到**含有 release tag 的提交**，则该提交及其之前的提交都排除在整合范围外。
- 整合前先用 `git log` / `git tag --contains` 核对范围，只处理本会话相关改动，不带上工作区里的无关改动。

## Web 端构建与部署（强制）

`NGA-WEB-VITE` **每完成一轮 push 后**，必须紧接着构建并部署，不能只推源码：

1. `cd NGA-WEB-VITE && npm run build`（`vue-tsc` + `vite build`，产物在 `dist/`）；
2. 将 `dist/` **全量覆盖**到本机 pixiv-nginx 的静态目录（`<pixiv-nginx>\nga_next_vite`）；
3. 核对部署后的 `index.html` 与主 chunk 已引用新构建，再告知用户刷新 `http://127.0.0.1:20635` 验证。

本机 pixiv-nginx 的位置缓存在 **`NGA-WEB-VITE/.tmp/pixiv-nginx-dir.txt`**（一行绝对路径，如 `D:\Working\pixiv-nginx`）。该目录已被 `.gitignore` 排除，且属于需长期保留的缓存，不按普通临时文件清理。

- 部署前先读该缓存；文件缺失时，从运行中的 nginx 进程定位安装目录（`Get-CimInstance Win32_Process -Filter "name='nginx.exe'"` 的 `CommandLine`），确认 `conf/` 与 `nga_next_vite/` 存在后写回缓存，再执行部署。
- 只覆盖复制，不删除该目录中的其他内容：
  `Copy-Item -Path NGA-WEB-VITE\dist\* -Destination <pixiv-nginx>\nga_next_vite -Recurse -Force`
- 端口/静态目录以 nginx 配置中的 `listen` / `root` 为准；当前为 `20635` 与 `nga_next_vite`。`dist/` 不入仓，不要提交。

## 临时文件规则

实测脚本、响应快照、临时工具等中间产物**一律放在当前项目目录下的 `.tmp/` 中**（如 `NGA-WEB-API/.tmp/`）。

- **禁止**写入系统临时目录（`$env:TEMP`、`/tmp`、`AppData/Local/Temp`）或桌面等工作区外的任何路径——工作区外的写操作会频繁触发授权请求，打断协作。
- `.tmp/` 目录不入仓：首次创建时确认其已被本地 exclude 或 `.gitignore` 排除。
- 临时文件用完即删，不留存 Cookie 等凭据内容；确需保留的实测记录写入 `documents/` 正式文档。
