# NGA-WEB-VITE 部署指南

部署套件位于模块目录 `NGA-WEB-VITE/deploy`。三种部署方式产物相同：静态 SPA + nginx 反代；网页安装包是面向普通 Windows 用户的一键入口。

| 方式 | 适用场景 | 需要 Node | 需要 Docker | 前端来源 |
| --- | --- | --- | --- | --- |
| 网页安装包 | 普通 Windows 用户，下载脚本后双击安装 | 否 | 否 | 安装时下载最新 GitHub Release |
| 全手动 | 想完全控制目录、端口、nginx 配置 | 可选（源码编译时） | 否 | Release 包或本地源码编译 |
| 自动批处理 | Windows 上快速起一套可运行的实例 | 否 | 否 | GitHub Release 包 |
| Docker | Linux / NAS / 云主机，环境隔离 | 否（镜像内构建） | 是 | 构建时从源码编译 |

> 文中 `C:\NGA\NGA-Next`、`C:\NGA\nginx` 是示例路径，请替换成实际目录。默认端口 `20635`。

---

## 目录结构

```
NGA-WEB-VITE/
├─ .dockerignore                    Docker 构建上下文过滤（必须在模块根）
└─ deploy/
   ├─ README.md                     本指南
   ├─ .gitignore                    忽略自动部署产生的运行目录
   ├─ deploy-auto.bat               自动部署双击入口
   ├─ deploy-stop.bat               停止 nginx 双击入口
   ├─ installer/
   │  ├─ install.bat                下载安装包内的双击入口
   │  ├─ install.ps1.template       自包含安装器模板（构建时注入配置）
   │  └─ build-installer.ps1        生成 NGA-Next-Installer.zip
   ├─ config/
   │  ├─ nginx.windows.conf.template
   │  ├─ nginx.docker.conf.template
   │  ├─ server.conf.template
   │  ├─ upstreams.bypass.conf      默认上游池：IP 为主 + 域名 backup
   │  ├─ upstreams.direct.conf      纯 DNS 上游池
   │  ├─ edge-ip-web.inc
   │  ├─ edge-ip-img.inc
   │  └─ edge-ip-res.inc
   └─ docker/
      ├─ Dockerfile
      ├─ compose.yaml
      ├─ .env.example
      ├─ docker-up.bat
      └─ docker-down.bat
```

自动模式默认安装到脚本所在目录，即 `deploy/` 下：

```
deploy/
├─ nginx/           nginx 程序与配置（运行时生成）
├─ www/             前端静态文件（运行时生成）
├─ tmp/             下载与解压临时目录
└─ www.bak-*        旧前端备份
```

这些运行目录已在 `deploy/.gitignore` 中忽略。

> Docker 只读取构建上下文根部的 `.dockerignore`。Docker 构建上下文是 `NGA-WEB-VITE` 模块根，所以 `NGA-WEB-VITE/.dockerignore` 必须留在模块根；其余部署内容都在 `deploy/`。

---

## 共通前提

- Windows 10/11 或 Windows Server 2019+。
- 能访问 `v4.gh-proxy.org`、`github.com`、`api.github.com`、`nginx.org`，以及 NGA 上游。
- 端口 `20635` 未被占用。
- 对公网开放时，前面必须加 HTTPS 反向代理。

默认 GitHub 访问走 `https://v4.gh-proxy.org/`：

```
https://v4.gh-proxy.org/https://github.com/AgMonk/NGA-Next.git
https://v4.gh-proxy.org/https://github.com/AgMonk/NGA-Next/releases/download/...
https://v4.gh-proxy.org/https://api.github.com/repos/AgMonk/NGA-Next/releases
```

脚本下载 Release 和查询 API 都默认带这个前缀；代理失败会自动回退 GitHub 直连。需要强制直连时加 `-NoGitHubProxy`，或把 `-GitHubProxy` 设为空。

首页还列出 `gh-proxy.org`、`v6.gh-proxy.org`、`cdn.gh-proxy.org` 等节点，可用 `-GitHubProxy https://v6.gh-proxy.org/` 切换。

---

## 网页下载安装包（Windows 用户）

站点顶部导航的下载图标进入 `/install`，页面只提供安装脚本下载和步骤说明。

安装包固定发布在 GitHub Release：

```
NGA-Next-Installer.zip
├─ install.bat
└─ install.ps1
```

压缩包里**没有** nginx、前端 Release 或独立配置目录。`install.ps1` 已内嵌 nginx 配置模板，运行时再下载 nginx 和最新 `web-*` 前端包。

页面下载地址：

```
https://v4.gh-proxy.org/https://github.com/AgMonk/NGA-Next/releases/latest/download/NGA-Next-Installer.zip
```

用户解压后双击 `install.bat`，按提示确认安装目录、端口和上游模式即可。默认安装到 `%LOCALAPPDATA%\NGA-Next`，默认端口 `20635`，不需要管理员权限。

> 每个 `web-*` Release 都必须带 `NGA-Next-Installer.zip` 资产；发布工作流会在同一个 Release 中上传前端包和安装包。

---

## 方式一：全手动部署（Windows，图形界面）

适合不想运行部署脚本的人。示例目录统一用 `C:\NGA`，可以换成自己的目录；除“源码编译”外，全部用浏览器和资源管理器完成。

### 1. 下载仓库代码

1. 浏览器打开：
   `https://v4.gh-proxy.org/https://github.com/AgMonk/NGA-Next/archive/refs/heads/main.zip`
2. 下载后解压到 `C:\NGA`，把得到的 `NGA-Next-main` 重命名为 `NGA-Next`。
3. 也可以直连 GitHub 下载，或用 GitHub Desktop 克隆 `https://github.com/AgMonk/NGA-Next.git`。

即使只部署 Release，也需要仓库里的 `NGA-Next\NGA-WEB-VITE\deploy\config` 配置模板。

### 2. 获取前端文件（二选一）

#### 2A. 下载 Release（推荐，不需要 Node）

1. 浏览器打开：
   `https://gh-proxy.com/https://github.com/AgMonk/NGA-Next/releases`
2. 选择最新的 `web-*` 版本，下载 `NGA-Next-Web-*.zip`。
3. 解压到 `C:\NGA\release`。
4. 如果 `C:\NGA\release\index.html` 存在，前端目录就是 `C:\NGA\release`；如果只有 `C:\NGA\release\dist\index.html`，前端目录是 `C:\NGA\release\dist`。

#### 2B. 源码编译（只有改了源码才需要）

这一步必须用命令行，无法用图形界面完成。安装 Node.js 22 后，在资源管理器打开 `C:\NGA\NGA-Next\NGA-WEB-VITE`，在地址栏输入 `cmd` 回车，然后执行：

```bat
npm ci
npm run build
```

产物在 `dist`，前端目录就是 `C:\NGA\NGA-Next\NGA-WEB-VITE\dist`。

### 3. 下载并解压 nginx

1. 浏览器打开 `https://nginx.org/download/nginx-1.28.0.zip` 下载。
2. 解压到 `C:\NGA`，把目录 `nginx-1.28.0` 重命名为 `nginx`。
3. 确认存在 `C:\NGA\nginx\nginx.exe`。

### 4. 放置前端文件

1. 在 `C:\NGA\nginx` 下新建 `www` 文件夹。
2. 打开第 2 步得到的前端目录，全选（`Ctrl+A`）、复制（`Ctrl+C`）。
3. 粘贴到 `C:\NGA\nginx\www`。
4. 确认 `C:\NGA\nginx\www\index.html` 存在。

### 5. 配置 nginx

1. 打开 `C:\NGA\NGA-Next\NGA-WEB-VITE\deploy\config`。
2. 把 `nginx.windows.conf.template` 复制到 `C:\NGA\nginx\conf`，重命名为 `nginx.conf`，覆盖原文件。
3. 把 `server.conf.template` 复制到 `conf`，重命名为 `server.conf.inc`。
4. 把 `upstreams.bypass.conf`、`upstreams.direct.conf` 和三个 `edge-ip-*.inc` 复制到 `conf`。
5. 用记事本打开 `conf\nginx.conf`，把 `__UPSTREAM_INCLUDE__` 替换为 `upstreams.bypass.conf`；海外或直连环境可改为 `upstreams.direct.conf`，保存。
6. 用记事本打开 `conf\server.conf.inc`，替换：
   - `__LISTEN_PORT__` → `20635`
   - `__WEB_ROOT__` → `"C:/NGA/nginx/www"`（保留双引号，使用正斜杠）
7. 两个文件都保存为 UTF-8（无 BOM）。如果 nginx 启动时报首行有不可见字符，用 VS Code 重新保存为“UTF-8 无 BOM”。

`20635` 被占用时，把 `server.conf.inc` 里的 `listen` 端口改成其他值，后面的自检地址也同步替换。

最终 `conf` 目录至少包含：

```
nginx.conf
server.conf.inc
upstreams.bypass.conf
edge-ip-web.inc
edge-ip-img.inc
edge-ip-res.inc
mime.types
```

### 6. 启动与自检

1. 在资源管理器进入 `C:\NGA\nginx`，双击 `nginx.exe`，保持弹出的窗口打开。
2. 浏览器打开 `http://127.0.0.1:20635/__nga_health`，应显示 `nga-web-vite proxy ok`。
3. 浏览器打开 `http://127.0.0.1:20635/api/thread.php?fid=7&__output=8`，应返回 JSON，而不是 502 或登录页。
4. 停止：关闭 nginx 窗口；或在任务管理器结束 `nginx.exe`。修改配置后，重新双击 `nginx.exe`。

如果启动失败，查看 `C:\NGA\nginx\logs\error-nga-web.log`。

### 7. 更新前端

1. 按 2A 下载并解压新的 Release；源码模式则按 2B 重新 `npm ci`、`npm run build`。
2. 清空 `C:\NGA\nginx\www` 里的旧文件（保留 `www` 文件夹）。
3. 把新前端目录里的文件全部复制进 `www`。
4. 浏览器 `Ctrl+F5` 强制刷新；替换静态文件不需要重启 nginx。

---

## 方式二：自动批处理部署（Windows）

脚本会自动完成：下载 nginx → 查询并下载最新 `web-*` Release → 渲染配置 → 备份旧前端 → 启动 → 健康检查。

### 1. 双击运行

1. 打开 `NGA-WEB-VITE\deploy` 文件夹。
2. 双击 `deploy-auto.bat`。
3. 按窗口提示输入安装目录、端口、上游模式和 Release 版本；直接回车使用默认值。

安装完成后：

```
deploy\nginx\    nginx 程序与配置
deploy\www\      当前前端
deploy\tmp\      下载与解压临时目录
```

访问 `http://127.0.0.1:20635/`。

> 默认安装目录就是 `deploy` 本身，脚本会管理 `deploy\nginx` 和 `deploy\www`。如果把安装目录指到已有生产 nginx 前缀，脚本会替换该前缀下的 `conf\nginx.conf` 和 `www`；要接管现有实例，先备份，或按方式一手动改配置。

### 2. 交互项

| 提示 | 直接回车 | 说明 |
| --- | --- | --- |
| 安装目录 | 脚本所在目录 | 下面创建 `nginx` / `www` / `tmp` |
| 监听端口 | `20635` | 被占用时换一个 |
| 上游模式 | `bypass` | `bypass` 为阻塞环境；`direct` 为直连/海外环境 |
| Release 版本 | 最新 `web-*` | 可输入 `0.1.0`，自动补成 `web-0.1.0` |

### 3. 自动模式如何选版本

- 只看 `web-*` 标签的 Release，忽略其他 tag。
- 取最新一个包含 `NGA-Next-Web-*.zip` 资产的非 draft Release。
- Release 包是 `dist` 的内容，解压后 `index.html` 直接在根层；脚本也兼容外面多包一层目录的 zip。
- 自动模式安装的是**已发布 Release**，可能比当前源码旧。要部署最新代码，用方式一源码编译，或先等 Release 工作流发布新版本。

### 4. 更新与停止

- 更新：重新双击 `deploy-auto.bat`。脚本会停止 nginx、备份旧 `www`、切换新包、再启动。
- 停止：双击 `deploy-stop.bat`。

### 5. 自动模式回滚

1. 双击 `deploy-stop.bat` 停止 nginx。
2. 在 `deploy` 目录下，把当前 `www` 重命名为 `www.failed`。
3. 找到最近的 `www.bak-<时间戳>` 文件夹，重命名为 `www`。
4. 进入 `nginx` 文件夹，双击 `nginx.exe`。

---

## 方式三：Docker 部署

镜像内用 Node 22 编译前端，再把 `dist` 复制进 `nginx:alpine`。宿主机不需要 Node。

### 1. 准备

- Docker Desktop（Windows）或 Docker Engine + Compose v2（Linux）。
- `NGA-WEB-VITE/.dockerignore` 必须存在。构建上下文是模块根 `NGA-WEB-VITE`，不是仓库根，也不是 `deploy/docker`。
- 打开 `NGA-WEB-VITE\deploy\docker`，把 `.env.example` 复制一份，重命名为 `.env`。

`.env` 默认内容：

```dotenv
NGA_WEB_PORT=20635
NGA_UPSTREAM_MODE=bypass
NGA_IMAGE_TAG=latest
```

### 2. 启动

双击 `docker-up.bat`。首次会构建镜像并启动容器。

默认映射 `20635:80`，访问 `http://127.0.0.1:20635/`。

如果窗口一闪而过，先打开 Docker Desktop，确认 Docker Engine 已启动，再双击一次。

### 3. 查看状态与日志

在 Docker Desktop 的 **Containers** 里查看 `nga-next-web`：

- 状态为 `running` / `healthy` 表示容器正常。
- 打开容器的 **Logs** 查看 nginx 日志。
- 健康检查请求容器内的 `/__nga_health`，返回 `proxy ok` 才算通过。

### 4. 更新

1. 用 GitHub Desktop 拉取最新代码，或重新下载仓库 ZIP 覆盖 `NGA-Next` 目录。
2. 打开 `deploy\docker`，双击 `docker-up.bat` 重新构建并启动。

### 5. 切换上游模式

1. 用记事本打开 `deploy\docker\.env`。
2. 把 `NGA_UPSTREAM_MODE=bypass` 改成 `NGA_UPSTREAM_MODE=direct`，或反向修改。
3. 双击 `docker-up.bat` 重新构建。这个值是构建参数，必须重建镜像。

### 6. 不用 compose 的手动方式

在 `NGA-WEB-VITE` 模块根目录打开命令提示符，执行：

```bat
cd /d C:\NGA\NGA-Next\NGA-WEB-VITE
docker build -f deploy/docker/Dockerfile --build-arg UPSTREAM_MODE=bypass -t nga-next-web:local .
docker run -d --name nga-next-web -p 20635:80 --restart unless-stopped nga-next-web:local
```

### 7. 停止

双击 `docker-down.bat`；或在 Docker Desktop 中停止 `nga-next-web` 容器。

---

## 运维

### 修改端口

- **手动**：用记事本打开 `server.conf.inc`，修改 `listen` 端口，重启 nginx。
- **自动**：双击 `deploy-auto.bat`，在端口提示处输入新值。
- **Docker**：用记事本修改 `.env` 的 `NGA_WEB_PORT`，双击 `docker-up.bat`。

### 切换上游池

`bypass` 适合中国大陆等对 NGA 直连不稳定的网络：优先用 `edge-ip-*.inc` 里的边沿 IP，域名作为 backup。`direct` 适合海外或直连正常的网络：只走 DNS，不做 IP 池。

- **手动**：把 `conf\nginx.conf` 里的 `include upstreams.bypass.conf;` 改成 `include upstreams.direct.conf;`，重启 nginx。
- **自动**：双击 `deploy-auto.bat`，上游模式提示处输入 `direct`。
- **Docker**：修改 `.env` 的 `NGA_UPSTREAM_MODE=direct`，双击 `docker-up.bat`。

### 日志位置

| 部署方式 | 错误日志 | 访问日志 |
| --- | --- | --- |
| 手动 | `<nginx目录>\logs\error-nga-web.log` | `<nginx目录>\logs\access-nga-web.log` |
| 自动 | `<安装目录>\nginx\logs\error-nga-web.log` | 同目录 `access-nga-web.log` |
| Docker | Docker Desktop 容器 Logs（容器内 `/var/log/nginx/error.log`） | 同左 |

### 自检清单

在浏览器依次打开：

1. `http://127.0.0.1:20635/__nga_health`，应显示 `nga-web-vite proxy ok`。
2. `http://127.0.0.1:20635/api/thread.php?fid=7&__output=8`，应返回 JSON。
3. `http://127.0.0.1:20635/static/res/ngabbs/post/smile/pt42.png`，应显示表情图片。
4. `http://127.0.0.1:20635/static/res/proxy/cache_attach/bbs_index_data.js`，应返回 JS 数据。

`/__nga_health` 只证明 nginx 活着，不证明 NGA 上游可达；上游问题看第 2、3 项。

### 发布新版本

1. 在仓库根主工作区（保持 `main`）先 `git checkout main && git fetch origin && git pull --ff-only`，再创建独立 worktree 与当前版本的临时分支 `dev-web-{目标版本号}`：`git worktree add worktrees/dev-web-0.1.5 -b dev-web-0.1.5 main`；后续修改、构建、提交、push 和本机部署都在 `worktrees/dev-web-{目标版本号}` 目录内进行（新 worktree 首次构建先 `npm ci`，本地部署缓存/初始化见 `NGA-WEB-VITE/AGENTS.md`）。该分支只放 Web 端改动，不要混入 Android 端提交；同一特性需两端实现时两端分别提交。
2. 在 worktree 内修改 `NGA-WEB-VITE/package.json` 的 `version`（只升不降），并创建 `NGA-WEB-VITE/changelog/{目标版本号}.md` 描述本版本修改内容；changelog 固定按「新增」「优化」「修正」三个维度分节（`## 新增` / `## 优化` / `## 修正`）。
3. 回到仓库根主工作区（`main`），先 `git fetch origin && git pull --ff-only`（若 `main` 已有其他模块新提交或同样改过共享文档，先在 worktree 执行 `git fetch origin && git merge origin/main` 解决冲突并重跑校验），再合并并 push：`git merge --no-ff --cleanup=verbatim -F NGA-WEB-VITE/changelog/{目标版本号}.md dev-web-{目标版本号} && git push origin main`（合并提交信息直接使用该 changelog 文件内容，保留 `##` 标题）—— `main` 上 `NGA-WEB-VITE/**`（纯 `*.md` 除外）的推送会自动触发 `NGA-WEB-VITE - 正式版发布`，一次推送对应一个版本；忘了升版本号或缺少/写空 changelog 会被工作流直接判失败。
4. 工作流会创建 tag `web-<version>` 和资产 `NGA-Next-Web-<version>-<yyyyMMddHHmm>.zip`，更新说明取 `NGA-WEB-VITE/changelog/<version>.md` 的内容。
5. 合并成功后确认 worktree 无未提交保留内容，删除 worktree 与临时分支：`git worktree remove --force worktrees/dev-web-{目标版本号}`、`git branch -d dev-web-{目标版本号}`、远端 `git push origin --delete dev-web-{目标版本号}`（构建产物 / `node_modules` 等被忽略文件会让普通 `git worktree remove` 拒绝删除）。
6. Windows 自动模式重新双击 `deploy-auto.bat`；Docker 重新双击 `docker-up.bat`。

### 放到 HTTPS 后面

部署本身只监听 HTTP。对公网使用时，用 Caddy / nginx / 云负载均衡做 TLS 终止，并确保上传大小和超时足够：

Caddy 示例：

```caddyfile
nga.example.com {
    encode gzip
    reverse_proxy 127.0.0.1:20635
}
```

外层 nginx 示例的关键项：

```nginx
client_max_body_size 16m;
proxy_read_timeout   120s;
proxy_send_timeout   120s;
proxy_set_header     Host $host;
proxy_set_header     X-Real-IP $remote_addr;
proxy_set_header     X-Forwarded-For $proxy_add_x_forwarded_for;
proxy_set_header     X-Forwarded-Proto $scheme;
```

> 这套配置会把浏览器传来的 `X-Nga-Account` 组装成 NGA Cookie。不要把站点匿名暴露给不可信网络；需要时在外层加 Basic Auth / SSO / IP 白名单。

---

## 故障排查

| 现象 | 原因与处理 |
| --- | --- |
| `nginx: [emerg] unknown directive "..."` 或配置首行报错 | 配置文件带了 UTF-8 BOM。用 VS Code 另存为 UTF-8 无 BOM；或重新双击 `deploy-auto.bat` 让脚本生成配置。 |
| `bind() to 0.0.0.0:20635 failed` | 端口被占用。用任务管理器或资源监视器找到占用 20635 的程序并退出；或重新双击自动部署，在提示里换端口。 |
| `nginx: [emerg] host not found in upstream` | DNS 不可用，`upstreams.bypass.conf` 里的 backup 域名无法解析。换网络，或改用只含 IP 的上游配置。 |
| `/api` 返回 502 / `NGA upstream unavailable` | IP 池和 backup 域名都不通。切 `direct` 试试；仍不行说明当前网络到 NGA 被阻断。 |
| 页面能开但登录态异常、接口 403 | 浏览器里没有有效账号 Cookie，或 Cookie 已过期。重新登录；检查请求是否带 `X-Nga-Account`。 |
| 上传返回 413 | 文件超过 `client_max_body_size 16m`。这是按官方附件上限留的余量，不建议随意放大。 |
| 自动模式装完还是旧界面 | Release 包比源码旧。用方式一源码编译，或先发布新 Release。 |
| `api.github.com` 返回 403 rate limit | 未登录的 GitHub API 限额用完。换 `v4` / `v6` / `cdn` 节点，或按方式一手动下载 Release ZIP 替换 `www`。 |
| GitHub 下载 SSL 失败 / 超时 | 默认代理失败时脚本会回退直连；两边都不通时，换代理节点或按方式一手动下载。 |
| `docker compose` 命令不存在 | 安装 Docker Desktop / Compose v2；在 Docker Desktop 中确认 Compose 可用。 |
| Docker 构建很慢、上下文几百 MB | 确认 `NGA-WEB-VITE/.dockerignore` 存在；构建上下文必须是 `NGA-WEB-VITE`，不能是仓库根或 `deploy/docker`。 |
| Docker 容器 unhealthy | 在 Docker Desktop 查看容器 Logs；确认 `deploy/config` 存在，并在容器内复查 nginx 配置。 |

---

## 配置来源与同步

- 主配置、server 块、上游池的原始版本在 `NGA-WEB-VITE/nginx/`，`deploy/config/` 是部署用副本。
- 上游 IP 清单更新后，在资源管理器打开 `NGA-WEB-VITE\nginx`，复制 `upstreams.*.conf` 和 `edge-ip-*.inc` 到 `deploy\config`，覆盖同名文件。
- 如果改过 `deploy/config/server.conf.template` 的路由或 Cookie 逻辑，Windows 和 Docker 两套主配置都只负责 include，不需要重复改。
