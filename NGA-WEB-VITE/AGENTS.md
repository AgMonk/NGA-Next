# AGENTS.md · Web 客户端开发约定

本目录（`NGA-WEB-VITE`）的模块专属规则。全局规则以仓库根 `AGENTS.md` 为准（参考来源优先级、契约发现回灌、分支模型、commit 前缀 `web-vite:`、临时文件规则等）；改动 Web 端前先读本文。

> 分支与版本：仓库根主工作区始终保持 `main`；Web 版本开发使用从 `main` 创建的独立 worktree 与临时分支：`git worktree add worktrees/dev-web-0.1.5 -b dev-web-0.1.5 main`（对应目录 `worktrees/dev-web-{目标版本号}`、分支 `dev-web-{目标版本号}`，见仓库根 `AGENTS.md` 分支模型），所有修改、构建、提交、push 都在该 worktree 内进行。该分支只放 Web 端及其依赖改动，不混入 Android 提交；同一特性需要在两端实现时，Android 与 Web 各自在自己的 worktree / 分支分别提交。版本号在 `NGA-WEB-VITE/package.json`，本版本更新说明写在 `changelog/<version>.md`（固定按「新增」「优化」「修正」三个维度分节，**面向非开发者的普通用户、简洁、不带技术细节**；写作细则见仓库根 `AGENTS.md` 的「changelog 写作要求」，本版本新增功能的开发期微调并入「新增」，不写进「优化」）；合并 `main` 时合并提交信息直接使用该 changelog 文件内容；发布步骤见 `deploy/README.md` 的「发布新版本」。

## 1. Web 端测试浏览器优先级（强制）

进行 Web 端测试（打开页面、验证渲染/交互/登录态）时，按以下优先级选择浏览器：

1. **本应用自带浏览器**（首选项）。
2. **本机 headless chrome**（前一项不可用时）。
3. **本机带窗口 chrome**（前两项均不可用时）。

- 调用第 3 种（本机带窗口 chrome）**必须先获得用户授权**，未经授权不得启动。
- 前一项能满足测试目标时，不要越级使用后面的方式。

## 2. Web 端构建与部署（强制）

`NGA-WEB-VITE` **在当前 Web 开发 worktree 每完成一轮 push 后**，必须紧接着在**该 worktree** 构建并部署，不能只推源码（不要在仓库根主工作区 `main` 的旧副本上构建）：

1. 在 worktree 内 `cd NGA-WEB-VITE && npm ci`（仅新建 worktree 首次需要；`node_modules` 不入库、不会随 worktree 复制），再 `npm run build`（`vue-tsc` + `vite build`，产物在 `dist/`）；
2. 将 `dist/` **全量覆盖**到本机 pixiv-nginx 的静态目录（`<pixiv-nginx>\nga_next_vite`）；
3. 核对部署后的 `index.html` 与主 chunk 已引用新构建，再告知用户刷新 `http://127.0.0.1:20635` 验证。

本机 pixiv-nginx 的位置缓存在 **`NGA-WEB-VITE/.tmp/pixiv-nginx-dir.txt`**（一行绝对路径，如 `D:\Working\pixiv-nginx`）。该目录已被 `.gitignore` 排除，且属于需长期保留的缓存，不按普通临时文件清理；各 worktree 的 `.tmp/` 不共享，新 worktree 缺失时可直接读取或复制仓库根主工作区的同名缓存。

- 部署前先读该缓存；文件缺失时，从运行中的 nginx 进程定位安装目录（`Get-CimInstance Win32_Process -Filter "name='nginx.exe'"` 的 `CommandLine`），确认 `conf/` 与 `nga_next_vite/` 存在后写回当前 worktree 的缓存，再执行部署。
- 只覆盖复制，不删除该目录中的其他内容（命令在 worktree 根目录执行）：
  `Copy-Item -Path NGA-WEB-VITE\dist\* -Destination <pixiv-nginx>\nga_next_vite -Recurse -Force`
- 端口/静态目录以 nginx 配置中的 `listen` / `root` 为准；当前为 `20635` 与 `nga_next_vite`。`dist/` 与 `node_modules/` 不入仓，不要提交。