# NGA-WEB-VITE 部署指南

部署套件位于模块目录 `NGA-WEB-VITE/deploy`。三种方式产物相同：静态 SPA + nginx 反代。

| 方式 | 适用场景 | 需要 Node | 需要 Docker | 前端来源 |
| --- | --- | --- | --- | --- |
| 全手动 | 想完全控制目录、端口、nginx 配置 | 是 | 否 | 本地源码编译 |
| 自动批处理 | Windows 上快速起一套可运行的实例 | 否 | 否 | GitHub Release 包 |
| Docker | Linux / NAS / 云主机，环境隔离 | 否（镜像内构建） | 是 | 构建时从源码编译 |

> 文中 `$HOME\NGA-Next`、`$HOME\nginx` 只是占位路径，请替换成实际目录。默认端口 `20635`。

---

## 目录结构

```
NGA-WEB-VITE/
├─ .dockerignore                    Docker 构建上下文过滤（必须在模块根）
└─ deploy/
   ├─ README.md                     本指南
   ├─ .gitignore                    忽略自动部署产生的运行目录
   ├─ deploy-auto.ps1               Windows 自动部署
   ├─ deploy-auto.bat               双击入口
   ├─ deploy-stop.ps1               停止 nginx
   ├─ deploy-stop.bat               双击入口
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

- Windows 10/11 或 Windows Server 2019+；PowerShell 5.1 即可。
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

## 方式一：全手动部署（Windows）

### 1. 拉取仓库代码

```powershell
$RepoRoot = Join-Path $HOME 'NGA-Next'
git clone https://v4.gh-proxy.org/https://github.com/AgMonk/NGA-Next.git $RepoRoot
```

已有仓库更新：

```powershell
$RepoRoot = Join-Path $HOME 'NGA-Next'
git -C $RepoRoot remote set-url origin https://v4.gh-proxy.org/https://github.com/AgMonk/NGA-Next.git
git -C $RepoRoot pull --ff-only
```

GitHub 直连正常时，把地址换成 `https://github.com/AgMonk/NGA-Next.git` 即可。只拉取公开仓库，不要把带 Token 的私有地址交给第三方代理。

即使使用下面的 Release 方式，也需要仓库里的 `deploy/config` 配置模板，所以仍要拉取代码。

### 2. 获取前端文件（二选一）

#### 2A. 源码编译

```powershell
$RepoRoot = Join-Path $HOME 'NGA-Next'
$ModuleRoot = Join-Path $RepoRoot 'NGA-WEB-VITE'
Set-Location $ModuleRoot
npm ci
npm run build
$WebSource = Join-Path $ModuleRoot 'dist'
```

产物是 `$ModuleRoot\dist`，入口 `dist\index.html`。Node 版本用 22。

#### 2B. 下载 Release（不编译）

适合只部署现成前端。查询最新 `web-*` Release，下载资产并解压：

```powershell
$Proxy = 'https://v4.gh-proxy.org/'
$Api = $Proxy + 'https://api.github.com/repos/AgMonk/NGA-Next/releases?per_page=30'
$Headers = @{ 'User-Agent' = 'NGA-Next-Deploy' }

$Releases = Invoke-RestMethod -Uri $Api -Headers $Headers
$Release = $Releases | Where-Object { $_.tag_name -like 'web-*' -and -not $_.draft } | Select-Object -First 1
if (-not $Release) { throw '没有找到 web-* Release' }

$Asset = $Release.assets | Where-Object { $_.name -like 'NGA-Next-Web-*.zip' } | Select-Object -First 1
if (-not $Asset) { throw "Release $($Release.tag_name) 中没有 NGA-Next-Web-*.zip" }

$ReleaseZip = Join-Path $HOME $Asset.name
Invoke-WebRequest -Uri ($Proxy + $Asset.browser_download_url) -OutFile $ReleaseZip -UseBasicParsing

$ReleaseRoot = Join-Path $HOME 'nga-release'
Remove-Item $ReleaseRoot -Recurse -Force -ErrorAction SilentlyContinue
Expand-Archive -LiteralPath $ReleaseZip -DestinationPath $ReleaseRoot -Force

$WebSource = if (Test-Path (Join-Path $ReleaseRoot 'index.html')) { $ReleaseRoot } else { Join-Path $ReleaseRoot 'dist' }
if (-not (Test-Path (Join-Path $WebSource 'index.html'))) { throw 'Release 包中没有 index.html' }
```

Release 包的 `index.html` 在压缩包根层，脚本同时兼容 `dist\index.html`。代理不可用时，把 `$Proxy` 改为空字符串走直连。

### 3. 下载并解压 nginx

从 [nginx.org/download](https://nginx.org/download/) 下载 Windows 稳定版，例如：

```
https://nginx.org/download/nginx-1.28.0.zip
```

解压到占位目录 `$HOME\nginx`，确认存在：

```
$HOME\nginx\
├─ nginx.exe
├─ conf\
│  ├─ nginx.conf
│  ├─ mime.types          # 官方包自带，不要删
│  └─ ...
├─ logs\
└─ temp\
```

### 4. 放置前端文件

`$WebSource` 由 2A 或 2B 设置。若中途换过 PowerShell 窗口，先按所选方式重新设置：

```powershell
# 2A 源码编译
# $WebSource = Join-Path $HOME 'NGA-Next\NGA-WEB-VITE\dist'

# 2B Release
# $WebSource = Join-Path $HOME 'nga-release'
# 如果 Release 包内还有一层 dist，则改为：Join-Path $HOME 'nga-release\dist'
```

```powershell
$NginxHome = Join-Path $HOME 'nginx'
$Www = Join-Path $NginxHome 'www'

New-Item -ItemType Directory -Force $Www | Out-Null
Remove-Item (Join-Path $Www '*') -Recurse -Force -ErrorAction SilentlyContinue
Copy-Item -Path (Join-Path $WebSource '*') -Destination $Www -Recurse -Force
```

最终 `$Www\index.html` 必须存在。

### 5. 生成 nginx 配置

配置模板在 `$ModuleRoot\deploy\config`。下面脚本会写出**无 BOM 的 UTF-8**；nginx 不认 BOM。

```powershell
$RepoRoot = Join-Path $HOME 'NGA-Next'
$ModuleRoot = Join-Path $RepoRoot 'NGA-WEB-VITE'
$Deploy = Join-Path $ModuleRoot 'deploy'
$Config = Join-Path $Deploy 'config'
$NginxHome = Join-Path $HOME 'nginx'
$Conf = Join-Path $NginxHome 'conf'
$Www = Join-Path $NginxHome 'www'
$Port = 20635

$utf8 = New-Object System.Text.UTF8Encoding($false)
$webRoot = '"' + ($Www -replace '\\', '/') + '"'

$server = Get-Content (Join-Path $Config 'server.conf.template') -Raw -Encoding UTF8
$server = $server.Replace('__LISTEN_PORT__', "$Port").Replace('__WEB_ROOT__', $webRoot)
[IO.File]::WriteAllText((Join-Path $Conf 'server.conf.inc'), $server, $utf8)

$main = Get-Content (Join-Path $Config 'nginx.windows.conf.template') -Raw -Encoding UTF8
$main = $main.Replace('__UPSTREAM_INCLUDE__', 'upstreams.bypass.conf')
[IO.File]::WriteAllText((Join-Path $Conf 'nginx.conf'), $main, $utf8)

Copy-Item -Path (Join-Path $Config 'upstreams.*.conf'), (Join-Path $Config 'edge-ip-*.inc') `
    -Destination $Conf -Force
```

三个占位符：

| 占位符 | Windows 手动值 | Docker 值 |
| --- | --- | --- |
| `__LISTEN_PORT__` | `20635` | `80` |
| `__WEB_ROOT__` | `"<nginx目录>/www"`（绝对路径，正斜杠） | `/usr/share/nginx/html` |
| `__UPSTREAM_INCLUDE__` | `upstreams.bypass.conf` 或 `upstreams.direct.conf` | `/etc/nginx/upstreams.bypass.conf` |

### 6. 校验并启动

```powershell
$NginxHome = Join-Path $HOME 'nginx'
Set-Location $NginxHome
.\nginx.exe -t
Start-Process .\nginx.exe
```

`nginx -t` 输出 `syntax is ok` / `test is successful` 才算通过。`nginx.exe` 是控制台程序，PowerShell 直接 `.\nginx.exe` 会占住当前窗口；用 `Start-Process`，或在 cmd 里用 `start nginx`。

自检：

```powershell
Invoke-WebRequest http://127.0.0.1:20635/__nga_health -UseBasicParsing
# 期望：nga-web-vite proxy ok

Invoke-WebRequest 'http://127.0.0.1:20635/api/thread.php?fid=7&__output=8' -UseBasicParsing
# 期望：JSON，而不是 502 / 登录页
```

常用命令：

```powershell
$NginxHome = Join-Path $HOME 'nginx'
Set-Location $NginxHome
.\nginx.exe -s reload   # 改配置后平滑重载
.\nginx.exe -s quit     # 停止
```

### 7. 手动模式更新前端

```powershell
$RepoRoot = Join-Path $HOME 'NGA-Next'
$ModuleRoot = Join-Path $RepoRoot 'NGA-WEB-VITE'
$Www = Join-Path (Join-Path $HOME 'nginx') 'www'

git -C $RepoRoot pull --ff-only https://v4.gh-proxy.org/https://github.com/AgMonk/NGA-Next.git main
Set-Location $ModuleRoot
npm ci
npm run build

Remove-Item (Join-Path $Www '*') -Recurse -Force
Copy-Item -Path (Join-Path $ModuleRoot 'dist\*') -Destination $Www -Recurse -Force
```

静态文件替换不需要重启 nginx；`index.html` 被缓存时强制刷新一次。

只更新 Release 时，重复 2B，再执行第 4 步的复制命令即可，不需要 `npm ci` / `npm run build`。

---

## 方式二：自动批处理部署（Windows）

脚本会自动完成：下载 nginx → 查询并下载最新 `web-*` Release → 渲染配置 → 备份旧前端 → 启动 → 健康检查。

### 1. 一键运行

```powershell
$RepoRoot = Join-Path $HOME 'NGA-Next'
$ModuleRoot = Join-Path $RepoRoot 'NGA-WEB-VITE'
Set-Location (Join-Path $ModuleRoot 'deploy')
.\deploy-auto.bat
```

或者直接调用 PowerShell：

```powershell
powershell -ExecutionPolicy Bypass -File .\deploy-auto.ps1
```

不带参数运行时会依次询问：

- 安装目录，默认就是脚本所在目录 `NGA-WEB-VITE\deploy`
- 监听端口，默认 `20635`
- 上游模式：`bypass` 或 `direct`
- Release 版本，留空表示最新 `web-*`

安装完成后：

```
deploy\nginx\    nginx 程序与配置
deploy\www\      当前前端
deploy\tmp\      下载与解压临时目录
```

访问 `http://127.0.0.1:20635/`。

> 默认安装目录就是 `deploy` 本身，脚本会管理 `deploy\nginx` 和 `deploy\www`。如果把 `-InstallDir` 指到已有生产 nginx 前缀，脚本会替换该前缀下的 `conf\nginx.conf` 和 `www`；要接管现有实例，先备份，或按方式一手动改配置。

### 2. 常用参数

| 参数 | 默认值 | 说明 |
| --- | --- | --- |
| `-InstallDir` | 脚本所在目录 | 安装目录，下面创建 `nginx` / `www` / `tmp` |
| `-Port` | `20635` | 监听端口 |
| `-UpstreamMode` | `bypass` | `bypass` 或 `direct` |
| `-ReleaseVersion` | 空 | 固定版本，例如 `0.1.0`，自动补成 `web-0.1.0` |
| `-ReleaseAssetUrl` | 空 | 直接指定 Release zip 地址，绕过 GitHub API |
| `-NginxVersion` | `1.28.0` | 与 `-NginxUrl` 配合使用 |
| `-NginxUrl` | 空 | 自定义 nginx zip 地址；压缩包内目录必须是 `nginx-<NginxVersion>` |
| `-GitHubProxy` | `https://v4.gh-proxy.org/` | GitHub 代理前缀 |
| `-NoGitHubProxy` | 关 | 强制 GitHub 直连 |
| `-Force` | 关 | 强制重新下载 nginx，并备份旧目录 |
| `-NoStart` | 关 | 只安装和渲染配置，不启动 |
| `-NonInteractive` | 关 | 不弹出交互提问，全部使用参数或默认值 |

示例：

```powershell
# 换端口 + 纯 DNS 上游，不交互
.\deploy-auto.ps1 -Port 8080 -UpstreamMode direct -NonInteractive

# 固定前端版本，并强制重装 nginx
.\deploy-auto.ps1 -ReleaseVersion 0.1.0 -Force

# 代理不可用时强制直连
.\deploy-auto.ps1 -NoGitHubProxy

# 直接用 Release 资产地址
.\deploy-auto.ps1 -ReleaseAssetUrl 'https://v4.gh-proxy.org/https://github.com/AgMonk/NGA-Next/releases/download/web-0.1.0/NGA-Next-Web-0.1.0-202612102356.zip'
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
.\deploy-stop.ps1 -InstallDir .
```

### 5. 自动模式回滚

脚本每次替换前端都会留下 `www.bak-<时间戳>`：

```powershell
$RepoRoot = Join-Path $HOME 'NGA-Next'
$ModuleRoot = Join-Path $RepoRoot 'NGA-WEB-VITE'
Set-Location (Join-Path $ModuleRoot 'deploy')
.\deploy-stop.bat
Rename-Item .\www .\www.failed
Rename-Item .\www.bak-20261212223000 .\www
Set-Location .\nginx
Start-Process .\nginx.exe
```

---

## 方式三：Docker 部署

镜像内用 Node 22 编译前端，再把 `dist` 复制进 `nginx:alpine`。宿主机不需要 Node。

### 1. 准备

- Docker Desktop（Windows）或 Docker Engine + Compose v2（Linux）。
- `NGA-WEB-VITE/.dockerignore` 必须存在。构建上下文是模块根 `NGA-WEB-VITE`，不是仓库根，也不是 `deploy/docker`。

### 2. 启动

```powershell
$RepoRoot = Join-Path $HOME 'NGA-Next'
$ModuleRoot = Join-Path $RepoRoot 'NGA-WEB-VITE'
Set-Location (Join-Path $ModuleRoot 'deploy\docker')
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
$RepoRoot = Join-Path $HOME 'NGA-Next'
$ModuleRoot = Join-Path $RepoRoot 'NGA-WEB-VITE'
git -C $RepoRoot pull --ff-only https://v4.gh-proxy.org/https://github.com/AgMonk/NGA-Next.git main
Set-Location (Join-Path $ModuleRoot 'deploy\docker')
docker compose -f compose.yaml up -d --build
```

### 5. 切换上游模式

`UPSTREAM_MODE` 是**构建参数**，配置在镜像构建时写入，必须重新构建：

```powershell
# .env 改成 NGA_UPSTREAM_MODE=direct
docker compose -f compose.yaml up -d --build
```

### 6. 不用 compose 的手动方式

在模块根目录执行：

```powershell
$RepoRoot = Join-Path $HOME 'NGA-Next'
$ModuleRoot = Join-Path $RepoRoot 'NGA-WEB-VITE'
Set-Location $ModuleRoot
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
| 手动 | `<nginx目录>\logs\error-nga-web.log` | `<nginx目录>\logs\access-nga-web.log` |
| 自动 | `<安装目录>\nginx\logs\error-nga-web.log` | 同目录 `access-nga-web.log` |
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
| GitHub 下载 SSL 失败 / 超时 | 默认代理失败时脚本会回退直连；两边都不通时，用 `-ReleaseAssetUrl` 指向可访问的镜像。 |
| `docker compose` 命令不存在 | 安装 Docker Desktop / Compose v2；`docker compose version` 应能输出版本。 |
| Docker 构建很慢、上下文几百 MB | 确认 `NGA-WEB-VITE/.dockerignore` 存在；构建上下文必须是 `NGA-WEB-VITE`，不能是仓库根或 `deploy/docker`。 |
| Docker 容器 unhealthy | `docker compose logs` 看 nginx 错误；`docker compose exec web nginx -t` 可复查。`deploy/config` 必须存在。 |

---

## 配置来源与同步

- 主配置、server 块、上游池的原始版本在 `NGA-WEB-VITE/nginx/`，`deploy/config/` 是部署用副本。
- 上游 IP 清单更新后，同步一次：

```powershell
$RepoRoot = Join-Path $HOME 'NGA-Next'
$ModuleRoot = Join-Path $RepoRoot 'NGA-WEB-VITE'
$Src = Join-Path $ModuleRoot 'nginx'
$Dst = Join-Path $ModuleRoot 'deploy\config'
Copy-Item -Path (Join-Path $Src 'upstreams.*.conf'), (Join-Path $Src 'edge-ip-*.inc') `
    -Destination $Dst -Force
```

- 如果改过 `deploy/config/server.conf.template` 的路由或 Cookie 逻辑，Windows 和 Docker 两套主配置都只负责 include，不需要重复改。
