# NGA-WEB-VITE 部署指南

本目录提供三种部署方式，产物都是同一套静态 SPA + nginx 反代配置：

| 方式 | 适用场景 | 需要 Node | 需要 Docker | 前端来源 |
| --- | --- | --- | --- | --- |
| 全手动 | 想完全控制目录、端口、nginx 配置 | 是 | 否 | 本地源码编译 |
| 自动批处理 | Windows 上快速起一套可运行的实例 | 否 | 否 | GitHub Release 包 |
| Docker | Linux / NAS / 云主机，环境隔离 | 否（镜像内构建） | 是 | 构建时从源码编译 |

三种方式都只部署**前端静态文件 + nginx 反代**，没有独立后端服务。nginx 把 `/api`、`/upload`、`/static/attach/`、`/static/res/`、`/gitee/` 转发到 NGA / Gitee 上游。

> 默认端口是 `20635`。文中的 `E:\source_code\mixed\NGA-Next` 只是示例仓库路径，请替换成实际路径。

---

## 目录结构

```
deploy/
├─ README.md                        本指南
├─ deploy-auto.ps1                  Windows 自动部署（下载 nginx + Release）
├─ deploy-auto.bat                  双击入口，调用 deploy-auto.ps1
├─ deploy-stop.ps1                  停止自动部署的 nginx
├─ deploy-stop.bat                  双击入口
├─ nginx/
│  ├─ nginx.windows.conf.template   Windows 主配置模板
│  ├─ nginx.docker.conf.template    Docker 主配置模板
│  ├─ server.conf.template          server 块模板（两种模式共用）
│  ├─ upstreams.bypass.conf         默认上游池：IP 为主 + 域名 backup
│  ├─ upstreams.direct.conf         纯 DNS 上游池（海外 / 非阻塞）
│  ├─ edge-ip-web.inc               站点、上传边沿 IP
│  ├─ edge-ip-img.inc               附件图床边沿 IP
│  └─ edge-ip-res.inc               静态图床边沿 IP
└─ docker/
   ├─ Dockerfile                    多阶段构建：Node 编译 + nginx 运行
   ├─ compose.yaml
   ├─ .env.example
   ├─ docker-up.bat
   └─ docker-down.bat
```

`deploy/nginx/upstreams.*.conf` 和 `edge-ip-*.inc` 是 `NGA-WEB-VITE/nginx/` 的副本。上游 IP 有更新时，以 `NGA-WEB-VITE/nginx/` 为准同步过来，避免两套配置漂移。

---

## 共通前提

- Windows 10/11 或 Windows Server 2019+；PowerShell 5.1 即可。
- 能访问 `github.com`、`api.github.com`、`nginx.org`，以及 NGA 上游。
- 端口 `20635` 未被占用。改端口见[修改端口](#修改端口)。
- 需要对公网开放时，前面必须加 HTTPS 反向代理，见[放到 HTTPS 后面](#放到-https-后面)。

---

## 方式一：全手动部署（Windows）

适合想自己控制 nginx 安装位置、端口和配置的情况。

### 1. 编译前端

```powershell
cd E:\source_code\mixed\NGA-Next\NGA-WEB-VITE
npm ci
npm run build
```

产物在 `NGA-WEB-VITE\dist`，入口是 `dist\index.html`。Node 版本用 22（与 Release 工作流一致）。

### 2. 下载并解压 nginx

从 [nginx.org/download](https://nginx.org/download/) 下载 Windows 稳定版，例如：

```
https://nginx.org/download/nginx-1.28.0.zip
```

解压到 `D:\NGA-Next\nginx`，确认存在：

```
D:\NGA-Next\nginx\
├─ nginx.exe
├─ conf\
│  ├─ nginx.conf
│  ├─ mime.types          # 官方包自带，不要删
│  └─ ...
├─ logs\
└─ temp\
```

### 3. 放置前端文件

```powershell
New-Item -ItemType Directory -Force D:\NGA-Next\nginx\www | Out-Null
Copy-Item E:\source_code\mixed\NGA-Next\NGA-WEB-VITE\dist\* D:\NGA-Next\nginx\www -Recurse -Force
```

最终 `D:\NGA-Next\nginx\www\index.html` 必须存在。

### 4. 生成 nginx 配置

把模板中的占位符替换成实际端口和前端目录。下面的脚本会写出**无 BOM 的 UTF-8**，不要用会写 BOM 的编辑器保存，nginx 不认 BOM。

```powershell
$deploy = 'E:\source_code\mixed\NGA-Next\deploy\nginx'
$conf   = 'D:\NGA-Next\nginx\conf'
$port   = 20635
$webRoot = '"D:/NGA-Next/nginx/www"'

$utf8 = New-Object System.Text.UTF8Encoding($false)

$server = (Get-Content "$deploy\server.conf.template" -Raw -Encoding UTF8)
$server = $server.Replace('__LISTEN_PORT__', "$port").Replace('__WEB_ROOT__', $webRoot)
[IO.File]::WriteAllText("$conf\server.conf.inc", $server, $utf8)

$main = (Get-Content "$deploy\nginx.windows.conf.template" -Raw -Encoding UTF8)
$main = $main.Replace('__UPSTREAM_INCLUDE__', 'upstreams.bypass.conf')
[IO.File]::WriteAllText("$conf\nginx.conf", $main, $utf8)

Copy-Item -Path "$deploy\upstreams.bypass.conf", "$deploy\upstreams.direct.conf",
    "$deploy\edge-ip-web.inc", "$deploy\edge-ip-img.inc", "$deploy\edge-ip-res.inc" `
    -Destination $conf -Force
```

三个占位符的含义：

| 占位符 | Windows 手动值 | Docker 值 |
| --- | --- | --- |
| `__LISTEN_PORT__` | `20635` | `80` |
| `__WEB_ROOT__` | `"D:/NGA-Next/nginx/www"`（绝对路径，正斜杠） | `/usr/share/nginx/html` |
| `__UPSTREAM_INCLUDE__` | `upstreams.bypass.conf` 或 `upstreams.direct.conf` | `/etc/nginx/upstreams.bypass.conf` |

> `root` 用绝对路径可以避免 nginx 的“相对路径相对于前缀目录”带来的歧义。路径有空格时保留双引号。

### 5. 校验并启动

```powershell
cd D:\NGA-Next\nginx
.\nginx.exe -t
Start-Process .\nginx.exe
```

`nginx -t` 输出 `syntax is ok` / `test is successful` 才算通过。`nginx.exe` 是控制台程序，PowerShell 直接 `.\nginx.exe` 会一直占住当前窗口；用 `Start-Process`，或在 cmd 里用 `start nginx`。

自检：

```powershell
Invoke-WebRequest http://127.0.0.1:20635/__nga_health -UseBasicParsing
# 期望：nga-web-vite proxy ok

Invoke-WebRequest 'http://127.0.0.1:20635/api/thread.php?fid=7&__output=8' -UseBasicParsing
# 期望：JSON，而不是 502 / 登录页
```

常用命令：

```powershell
cd D:\NGA-Next\nginx
.\nginx.exe -s reload   # 改配置后平滑重载
.\nginx.exe -s quit     # 停止
```

### 6. 手动模式更新前端

```powershell
cd E:\source_code\mixed\NGA-Next\NGA-WEB-VITE
npm ci
npm run build
Remove-Item D:\NGA-Next\nginx\www\* -Recurse -Force
Copy-Item .\dist\* D:\NGA-Next\nginx\www -Recurse -Force
```

静态文件替换不需要重启 nginx；如果 `index.html` 被浏览器缓存，强制刷新一次。

---

## 方式二：自动批处理部署（Windows）

脚本会自动完成：下载 nginx → 下载最新 `web-*` Release → 渲染配置 → 备份旧前端 → 启动 → 健康检查。

### 1. 一键运行

```powershell
cd E:\source_code\mixed\NGA-Next\deploy
.\deploy-auto.bat
```

或者直接调用 PowerShell：

```powershell
powershell -ExecutionPolicy Bypass -File .\deploy-auto.ps1
```

默认安装到 `deploy\runtime`：

```
deploy\runtime\
├─ nginx\                nginx 程序 + conf
├─ www\                  当前前端
├─ www.bak-20261212223000\   上一次前端（自动备份）
├─ nginx.bak-...\        上一次 nginx（-Force 时备份）
└─ tmp\                  下载与解压临时目录
```

完成后访问 `http://127.0.0.1:20635/`。

> `-InstallDir` 默认是 `deploy\runtime`，脚本会把它当成自己的目录管理。不要指向已有的生产 nginx 前缀——脚本会替换该前缀下的 `conf\nginx.conf` 和 `www`。要接管现有实例，先备份，或按方式一手动改配置。

### 2. 常用参数

| 参数 | 默认值 | 说明 |
| --- | --- | --- |
| `-InstallDir` | `deploy\runtime` | 安装目录，脚本会在此目录下创建 `nginx` / `www` / `tmp` |
| `-Port` | `20635` | 监听端口 |
| `-UpstreamMode` | `bypass` | `bypass`（IP 池 + 域名 backup）或 `direct`（纯 DNS） |
| `-ReleaseVersion` | 空 | 固定版本，例如 `0.1.0`，会自动补成 `web-0.1.0` |
| `-ReleaseAssetUrl` | 空 | 直接指定 Release zip 地址，绕过 GitHub API |
| `-NginxVersion` | `1.28.0` | 与 `-NginxUrl` 配合使用 |
| `-NginxUrl` | 空 | 自定义 nginx zip 地址；压缩包内目录必须是 `nginx-<NginxVersion>` |
| `-Force` | 关 | 强制重新下载 nginx，并备份旧目录 |
| `-NoStart` | 关 | 只安装和渲染配置，不启动 |

示例：

```powershell
# 换端口 + 纯 DNS 上游
.\deploy-auto.ps1 -Port 8080 -UpstreamMode direct

# 固定前端版本，并强制重装 nginx
.\deploy-auto.ps1 -ReleaseVersion 0.1.0 -Force

# GitHub API 被限流时，直接用 Release 资产地址
.\deploy-auto.ps1 -ReleaseAssetUrl 'https://github.com/AgMonk/NGA-Next/releases/download/web-0.1.0/NGA-Next-Web-0.1.0-202612102356.zip'
```

### 3. 自动模式如何选版本

- 只看 `web-*` 标签的 Release，忽略其他 tag。
- 取最新一个包含 `NGA-Next-Web-*.zip` 资产的非 draft Release。
- Release 包是 `dist` 的内容，解压后 `index.html` 直接在根层；脚本也兼容外面多包一层目录的 zip。
- 自动模式安装的是**已发布 Release**，可能比当前源码旧。要部署最新代码，用方式一源码编译，或先等 Release 工作流发布新版本。

### 4. 更新与停止

更新：重新运行 `deploy-auto.bat`。脚本会停止 nginx、备份旧 `www`、切换新包、再启动。

停止：

```powershell
.\deploy-stop.bat
# 或
.\deploy-stop.ps1 -InstallDir .\runtime
```

### 5. 自动模式回滚

脚本每次替换前端都会留下 `runtime\www.bak-<时间戳>`：

```powershell
cd E:\source_code\mixed\NGA-Next\deploy
.\deploy-stop.bat
Rename-Item .\runtime\www .\runtime\www.failed
Rename-Item .\runtime\www.bak-20261212223000 .\runtime\www
cd .\runtime\nginx
Start-Process .\nginx.exe
```

---

## 方式三：Docker 部署

镜像内用 Node 22 编译前端，再把 `dist` 复制进 `nginx:alpine`。运行时不依赖宿主机 Node。

### 1. 准备

- Docker Desktop（Windows）或 Docker Engine + Compose v2（Linux）。
- 仓库根目录的 `.dockerignore` 必须保留；它把 `node_modules`、`dist`、`.git` 等排除出构建上下文。

### 2. 启动

```powershell
cd E:\source_code\mixed\NGA-Next\deploy\docker
Copy-Item .env.example .env
.\docker-up.bat
```

等价的 compose 命令：

```powershell
docker compose -f compose.yaml up -d --build
```

默认映射 `20635:80`，访问 `http://127.0.0.1:20635/`。

`.env`：

```dotenv
NGA_WEB_PORT=20635
NGA_UPSTREAM_MODE=bypass
NGA_IMAGE_TAG=latest
```

### 3. 查看状态与日志

```powershell
docker compose -f compose.yaml ps
docker compose -f compose.yaml logs -f --tail 100
```

健康检查用容器内 `wget` 请求 `/__nga_health`，`healthy` 才代表 nginx 正常。

### 4. 更新

```powershell
cd E:\source_code\mixed\NGA-Next
git pull
cd deploy\docker
docker compose -f compose.yaml up -d --build
```

### 5. 切换上游模式

`UPSTREAM_MODE` 是**构建参数**，配置在镜像构建时写入，必须重新构建：

```powershell
# .env 改成 NGA_UPSTREAM_MODE=direct
docker compose -f compose.yaml up -d --build
```

### 6. 不用 compose 的手动方式

在仓库根目录执行：

```powershell
docker build -f deploy/docker/Dockerfile --build-arg UPSTREAM_MODE=bypass -t nga-next-web:local .
docker run -d --name nga-next-web -p 20635:80 --restart unless-stopped nga-next-web:local
```

### 7. 停止

```powershell
.\docker-down.bat
# 或
docker compose -f compose.yaml down
```

---

## 运维

### 修改端口

- **手动**：重新渲染 `server.conf.inc`，把 `__LISTEN_PORT__` 换成新端口，`nginx -t` 后 `nginx -s reload`。
- **自动**：`.\deploy-auto.ps1 -Port 8080`。脚本会重新下载 Release 并重启。
- **Docker**：改 `.env` 的 `NGA_WEB_PORT`，`docker compose up -d`（只改端口不需要 `--build`）。

### 切换上游池

`bypass` 适合中国大陆等对 NGA 直连不稳定的网络：优先用 `edge-ip-*.inc` 里的边沿 IP，域名作为 backup。`direct` 适合海外或直连正常的网络：只走 DNS，不做 IP 池。

- **手动**：把 `conf\nginx.conf` 里的 `include upstreams.bypass.conf;` 改成 `include upstreams.direct.conf;`，`nginx -t` 后 `reload`。
- **自动**：`.\deploy-auto.ps1 -UpstreamMode direct`。
- **Docker**：`.env` 改 `NGA_UPSTREAM_MODE=direct`，`docker compose up -d --build`。

### 日志位置

| 部署方式 | 错误日志 | 访问日志 |
| --- | --- | --- |
| 手动 | `D:\NGA-Next\nginx\logs\error-nga-web.log` | `D:\NGA-Next\nginx\logs\access-nga-web.log` |
| 自动 | `deploy\runtime\nginx\logs\error-nga-web.log` | 同目录 `access-nga-web.log` |
| Docker | `docker compose logs`（容器内 `/var/log/nginx/error.log`） | 同左 |

### 自检清单

```powershell
# 1. nginx 本身
Invoke-WebRequest http://127.0.0.1:20635/__nga_health -UseBasicParsing

# 2. 站点接口（返回 JSON 即通）
Invoke-WebRequest 'http://127.0.0.1:20635/api/thread.php?fid=7&__output=8' -UseBasicParsing

# 3. 静态表情图（img4 上游）
Invoke-WebRequest 'http://127.0.0.1:20635/static/res/ngabbs/post/smile/pt42.png' -UseBasicParsing

# 4. 版面静态数据
Invoke-WebRequest 'http://127.0.0.1:20635/static/res/proxy/cache_attach/bbs_index_data.js' -UseBasicParsing
```

`/__nga_health` 只证明 nginx 活着，不证明 NGA 上游可达；上游问题看第 2、3 项。

### 发布新版本

1. 修改 `NGA-WEB-VITE/package.json` 的 `version`。
2. 在 GitHub Actions 手动运行 `NGA Web Vite Release`，或等每天北京时间 22:00 的定时任务。
3. 工作流会创建 tag `web-<version>` 和资产 `NGA-Next-Web-<version>-<yyyyMMddHHmm>.zip`。
4. Windows 自动模式重新运行 `deploy-auto.bat`；Docker 重新 `up -d --build`。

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
| `nginx: [emerg] unknown directive "..."` 或配置首行报错 | 配置文件带了 UTF-8 BOM。用无 BOM UTF-8 重写，或直接用 `deploy-auto.ps1` 渲染。 |
| `bind() to 0.0.0.0:20635 failed` | 端口被占用。`netstat -ano \| findstr :20635` 找到 PID，停止占用进程或换 `-Port`。 |
| `nginx: [emerg] host not found in upstream` | DNS 不可用，`upstreams.bypass.conf` 里的 backup 域名无法解析。换网络，或改用只含 IP 的上游配置。 |
| `/api` 返回 502 / `NGA upstream unavailable` | IP 池和 backup 域名都不通。切 `direct` 试试；仍不行说明当前网络到 NGA 被阻断。 |
| 页面能开但登录态异常、接口 403 | 浏览器里没有有效账号 Cookie，或 Cookie 已过期。重新登录；检查请求是否带 `X-Nga-Account`。 |
| 上传返回 413 | 文件超过 `client_max_body_size 16m`。这是按官方附件上限留的余量，不建议随意放大。 |
| 自动模式装完还是旧界面 | Release 包比源码旧。用方式一源码编译，或先发布新 Release。 |
| `api.github.com` 返回 403 rate limit | 未登录的 GitHub API 限额用完。用 `-ReleaseAssetUrl` 直接给 zip 地址。 |
| GitHub Release 下载 SSL 失败 / 超时 | `github.com` 的资产直连不稳定。脚本会自动改走 `api.github.com` 的资产地址；仍失败就用 `-ReleaseAssetUrl` 指向可访问的镜像。 |
| `docker compose` 命令不存在 | 安装 Docker Desktop / Compose v2；`docker compose version` 应能输出版本。 |
| Docker 构建很慢、上下文几百 MB | 确认仓库根目录 `.dockerignore` 存在且没被删；构建上下文必须是仓库根，不能是 `deploy/docker`。 |
| Docker 容器 unhealthy | `docker compose logs` 看 nginx 错误；常见是配置模板渲染失败或上游 DNS 不通。`docker compose exec web nginx -t` 可复查。 |

---

## 配置来源与同步

- 主配置、server 块、上游池的原始版本在 `NGA-WEB-VITE/nginx/`，`deploy/nginx/` 是部署用副本。
- 上游 IP 清单更新后，同步一次：

```powershell
$src = 'E:\source_code\mixed\NGA-Next\NGA-WEB-VITE\nginx'
$dst = 'E:\source_code\mixed\NGA-Next\deploy\nginx'
Copy-Item "$src\upstreams.bypass.conf", "$src\upstreams.direct.conf",
          "$src\edge-ip-web.inc", "$src\edge-ip-img.inc", "$src\edge-ip-res.inc" `
          $dst -Force
```

- 如果你改过 `deploy/nginx/server.conf.template` 的路由或 Cookie 逻辑，记得 Windows 和 Docker 两套主配置都只负责 include，不需要重复改。
