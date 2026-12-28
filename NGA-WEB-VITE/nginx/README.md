# NGA-WEB-VITE Nginx 反代配置

本项目生产部署用的一套 nginx 配置：**由本机 nginx 直连 NGA**，不使用任何第三方中转站或代理软件。
形态来自实测可用的 `pixiv-nginx/conf/nga-web.conf`，按本项目的路径约定（`/api`、`/upload`、
`/static/*`）与多账号模型（`X-Nga-Account`）重写。读写接口共用 `/api`：Cookie 一律由 nginx 注入，
写请求不再单列 `/nga-write` 前缀。

## 文件

```
nginx/
├── nginx.conf.example       主配置：http 块（Cookie 组装 map）+ server 块（四条路由 + SPA 托管）
├── upstreams.bypass.conf    上游池：阻塞环境（默认启用，IP 为主 + 域名 backup）
├── upstreams.direct.conf    上游池：非阻塞环境 / 海外（纯域名解析）
└── edge-ip-web.inc          web 家族边沿 IP 清单（nga_web / nga_upload 共用）
```

旧版单文件示例（njs 脚本注释在文件末尾、上游写死 `47.120.45.174:9081` 中转端点）已移除；
原先由 dev server 承担的 Cookie 组装、Host/SNI/UA/Referer 注入、上传与图床转发也全部并入
nginx（`X-Nga-Account` → Cookie 用 `map` 正则完成，**不再需要 njs 模块**）。

## 目录布局（Windows / pixiv-nginx 同款）

```
<nginx 前缀>/
├── nginx.exe
├── conf/
│   ├── nginx.conf          ← 由 nginx.conf.example 改名
│   ├── mime.types
│   ├── upstreams.bypass.conf
│   └── upstreams.direct.conf
├── logs/                   （nginx 自动创建）
└── temp/                   （nginx 自动创建）
```

- `include upstreams.bypass.conf;` 这类相对路径由 nginx 按 **conf 目录**解析（已在 `nginx -t` 验证）；
- 配置不再引用任何外部脚本文件，`conf` 目录只需主配置 + 两个上游池。

## 绕过机制

本网络在 TLS ClientHello 阶段按 SNI 域名拦截：命中 `*.nga.cn` 直接 RST，**但匹配区分大小写**。
因此 nginx 连上游时刻意发送大写 SNI，握手通过后再用真实 `Host` 取内容：

| 用途 | `Host` | `proxy_ssl_name` | 上游池 |
|---|---|---|---|
| 站点 / 接口（读） | `bbs.nga.cn` | `BBS.NGA.CN` | `nga_web` |
| 站点 / 接口（写 `post.php` 等） | `bbs.nga.cn` | `BBS.NGA.CN` | `nga_web` |
| 附件 / 头像上传（`attach.php`） | `img8.nga.cn` | `IMG8.NGA.CN` | `nga_upload` |
| 附件 / 头像（下载） | `img.nga.cn` | `IMG.NGA.CN` | `nga_attach` |
| 表情 / 勋章 / 版面静态 | `img4.nga.cn` | `IMG4.NGA.CN` | `nga_res` |

TLS 全部由本机 nginx 发起（上游只走 443；80 会被网关按 Host 拦到提示页），
`proxy_ssl_verify off` 只影响"本机 → CDN 节点"这一跳（节点与域名证书不一一对应）。

## 两种网络环境

| 环境 | 用哪个上游池 | 行为 |
|---|---|---|
| 阻塞（SNI 被 RST） | `upstreams.bypass.conf`（默认） | 优先连节点 IP，大写 SNI 直接通过 |
| 非阻塞 / 海外 | `upstreams.bypass.conf` 亦可；IP 不可达时自动落到域名 backup | 或改 `include upstreams.direct.conf;` 完全按 DNS 选节点 |
| 阻塞环境但 IP 池被 CDN 轮换 | 仍在默认池 | IP 全失败时由 `server bbs.nga.cn ... backup`（启动时解析）接管 |

切换只需在 `nginx.conf.example` 中改一行 include，其余配置不变（大写 SNI 在两种环境都可用）。

备份条目是 **静态 hostname**，只在启动 / `nginx -s reload` 时解析一次；因此：

- nginx 启动前系统 DNS 必须能解析这些域名（能解析、只是握手被拦，属于正常情况）；
- CDN 换 IP 后执行一次 `nginx -s reload` 即可刷新；
- 需要"运行时跟随 DNS"只能用 `proxy_pass` 变量 + `resolver`，代价是失去 upstream 的 keepalive
  与失败摘除，本项目未采用。

## 域名覆盖与等效性

结论先写：**边沿等效，服务不等效**。2026-12-11 对 13 个池 IP 逐条实测（大写 SNI + 各自 Host/路径）：

| 域名 | 边沿 | 实际服务 | 可当 `bbs` 的 backup？ |
|---|---|---|---|
| `bbs.nga.cn` | wswebcdn（122.228.26.x / 49.79.232.x） | 站点 + 全部 `*.php` 接口（`/index.php` 200） | ✓ 自身 |
| `ngabbs.com` | 同批节点 | 与 bbs 同站点（`/index.php` 200） | ✓ 实测可用 |
| `g.nga.cn` | 同批节点 | 302 重定向域 | ✗ 只跳转 |
| `app.nga.cn` | 同批节点 | App 落地页：`/` 200、`/index.php` 404 | ✗ 不是站点服务 |
| `file.nga.cn` | 同批节点 | 文件域：站点路径一律 404，只在具体文件路径出内容 | ✗ |
| `www.nga.cn` | 同批节点 | 门户首页（内容与 bbs 不同） | ✗ |
| `img8.nga.cn` | 同批节点 | 仅 `attach.php`（上传），`/index.php` 不存在 | ✗（独立上传池） |

「边沿等效」的实测含义：这 7 个域名当前都解析到同一对 IP（`122.228.26.54`、`49.79.232.197`），
且 13 个池 IP 对同一 Host + path 返回的响应体一致（长度差几字节来自随机广告位，正文 hash 相同）。
也就是说**任一边沿 IP 都能以正确 Host 服务 bbs / img8**；`img4` 也是 13 个 web 节点之外
那 11 个图床 IP 全通。但 `img` 不行：`171.108.209.45 / .80`、`171.108.214.15 / .24`
四个节点只服务 `img4`，对 `img.nga.cn` 的任意路径（含存在的老附件）都返回 NGA 的 404 页，
因此**图床必须按域名拆成两个池**（详见下节）。同时，不能因为
「app/file 与 bbs 同边沿」就拿它们的 DNS 当 bbs 的 failover 源——这些服务一旦迁出同一 CDN，
bbs 请求就会落到不服务 bbs 的节点。所以池按「Host 用途」拆开：

| 池 | 承载 Host / 路由 | DNS backup |
|---|---|---|
| `nga_web` | `bbs.nga.cn`（`/api`，读写共用） | `bbs.nga.cn`、`ngabbs.com` |
| `nga_upload` | `img8.nga.cn`（`/upload` → `attach.php`） | `img8.nga.cn` |
| `nga_attach` | `img.nga.cn`（`/static/attach/`，7 个节点） | `img.nga.cn` |
| `nga_res` | `img4.nga.cn`（`/static/res/`，11 个节点） | `img4.nga.cn` |

#### 图床两池为什么不能合并（2026-12-11 实测）

同一批 `171.108.x` 边沿上，两个图床域的服务范围并不一致。以真实附件路径
（`/attachments/mon_202608/17/…jpg`、`mon_202612/11/…jpeg`）与表情
（`/ngabbs/post/smile/pt42.png`）逐节点请求：

| 节点 | `img.nga.cn`（IMG.NGA.CN） | `img4.nga.cn`（IMG4.NGA.CN） |
|---|---|---|
| `171.108.209.18`、`.133`、`171.108.213.42`、`.92`、`171.108.214.56`、`.190`、`.225` | 200 | 200 |
| `171.108.209.45`、`.80`、`171.108.214.15`、`.24` | **404**（NGA 404 页 1698B） | 200 |

所以：`nga_attach` 只收 7 个（`edge-ip-img.inc`），`nga_res` 收全 11 个（`edge-ip-res.inc`，
是前者的超集），backup 各用本域域名。另外 `/static/attach/` 上加了
`proxy_next_upstream … http_404` + `tries 3`：真缺失的图仍很快返回 404（实测 0.2s），
偶发节点差异靠换节点抹平。

`nga_web` 与 `nga_upload` 共用 `edge-ip-web.inc` 里的 13 个边沿 IP（同一批节点），
只是 backup 域名不同；换 IP 时改一处。

其余域名：

| 域名 | 处理 | 说明 |
|---|---|---|
| `nga.178.com` | 不建池 | 实测只 301 到 `bbs.nga.cn`；`171.109.103.x` 拒绝 `bbs.nga.cn` 的 SNI |
| `img.nga.178.com` / `img4.nga.178.com` / `bbs.nga.178.com` | 不建池 | 已无 DNS 记录，不再是现用域名 |
| `bbs.ngacn.cc` / `img4.ngacn.cc` | 不建池 | `8.210.162.180` 连接超时，老域名停用 |
| `tools.nga.cn` | 不建池 | 本机 hosts 指向 `127.0.0.1`，开发用映射 |
| `app.nga.cn` / `file.nga.cn` / `g.nga.cn` / `www.nga.cn` | 不路由 | 服务不同且前端不请求；若将来接入，按各自 Host 单独建池 |

## IP 池

`upstreams.bypass.conf` 现含 **站点/上传共用 13 个**（`edge-ip-web.inc`，参考配置为 2 个）
+ **`img` 附件 7 个**（`edge-ip-img.inc`）+ **`img4` 静态 11 个**（`edge-ip-res.inc`，
含 `img` 那 7 个），覆盖 `122.228.26.0/24`、`49.79.232.0/24`、
`124.225.186.221`、`171.108.209/213/214.0/24`。
全部经 2026-12-11 实测：TLS 大写 SNI 握手成功，且 Host 正确时返回 NGA 内容；
站点/上传那 13 个逐条验证了对 `bbs.nga.cn` 与 `img8.nga.cn` 两个 Host 均可用，
图床则**按域分别**验证（`img` 有 4 个节点不服务，见上节）。

每台节点：`max_fails=2 fail_timeout=20s`，配合 `proxy_next_upstream` 默认（error/timeout）
自动摘除；恢复后自动回池。`keepalive 32` 复用连接，降低 TLS 握手开销。

### 维护（CDN 换 IP 后）

1. 解析同组域名，得到新节点：
   ```bash
   python -c "import socket;[print(d,sorted({a[4][0] for a in socket.getaddrinfo(d,443)})) for d in ['bbs.nga.cn','img.nga.cn','img4.nga.cn','img8.nga.cn']]"
   ```
2. 验证候选节点（大写 SNI + 正确 Host）：
   ```bash
   python - <<'PY'
   import socket,ssl
   def get(ip,sni,host,path):
       c=ssl.create_default_context(); c.check_hostname=False; c.verify_mode=ssl.CERT_NONE
       with socket.create_connection((ip,443),timeout=5) as s:
           with c.wrap_socket(s,server_hostname=sni) as ss:
               ss.sendall(f"GET {path} HTTP/1.1\r\nHost: {host}\r\nUser-Agent: NGA_WP_JW\r\nConnection: close\r\n\r\n".encode())
               return ss.recv(200).split(b"\r\n")[0].decode()
   print(get("122.228.26.54","BBS.NGA.CN","bbs.nga.cn","/index.php"))          # 期望 200
   print(get("171.108.209.133","IMG.NGA.CN","img.nga.cn","/attachments/mon_202608/17/<真实文件名>"))  # 期望 200
   print(get("171.108.209.133","IMG4.NGA.CN","img4.nga.cn","/ngabbs/post/smile/pt42.png"))           # 期望 200/403/567
   PY
   ```
   判据：主站 `/index.php` 返回 `200`；`img4` 返回 `403` / `567`（有 NGA 响应体）为有效，
   返回 `418` 空响应或连接重置 / 超时的是无对应域名的边沿，不要写进池子。
   **`img` 必须拿真实附件路径探**：只服务 `img4` 的节点对 `img.nga.cn` 会回 200 的轮询握手、
   却在附件路径上稳定 404，只用表情路径探会把它们误收进附件池（本机就是这样踩的）。
3. 同网段内可批量探测：对 `/24` 逐 IP 跑上面的握手，保留主站 `200`、图床 `403/567` 的地址。
4. 改完执行 `nginx -t && nginx -s reload`。

## 多账号 Cookie（map 组装，无 njs 依赖）

前端每个请求带 `X-Nga-Account: {"uid":…,"uname":…,"cid":…}`；主配置 http 块用 `map` 正则捕获
三个字段并拼成 `ngaPassportUid=…; ngaPassportUrlencodedUname=…; ngaPassportCid=…`，
各路由以 `proxy_set_header Cookie $nga_cookie;` 注入。上游 `Set-Cookie` 一律
`proxy_hide_header`，凭据只在前端 `localStorage` 里，不落浏览器 cookie。

组装规则（已用真实配置片段 + 回声上游逐项验证，2026-12-11）：

| 输入 `X-Nga-Account` | 得到的 `Cookie` |
|---|---|
| `{"uid":"10000004","uname":"abc%20def","cid":"AbCdEf123456"}` | `ngaPassportUid=10000004; ngaPassportUrlencodedUname=abc%20def; ngaPassportCid=AbCdEf123456` |
| `{"uid":"10000004","cid":"AbCdEf123456"}`（无 uname） | `ngaPassportUid=10000004; ngaPassportCid=AbCdEf123456` |
| 字段顺序打乱 | 同上，按字段名捕获，与顺序无关 |
| 缺 `cid` / 非法 JSON / 无该头 | 不发 Cookie（未登录态） |

限制：`uid` 必须是数字串、`uname` 中不能含未转义的 `"`（前端本就存 URL 编码值），
否则该字段解析为空——按未登录处理，不会拼出半截 Cookie。

## to=1 与上游 3xx

`/api` 的上游 3xx 一律转成 `200 {"redirect":true,"location":"<上游 Location>"}`，
**不管是不是 to=1**——上游给的跳转目标不会丢：

| 请求 | 上游 | 本站返回 |
|---|---|---|
| `/api/read.php?pid=…&to=1`（含官方 JS 的裸 `&to`） | 302 + `/read.php?tid=…&page=N#pid…Anchor` | `200 {"redirect":true,"location":"/read.php?tid=…&page=N#pid…Anchor"}` |
| 其它接口被上游 302（登录态失效 / 要求重登 / 业务跳转） | 302 + 对应 Location | `200 {"redirect":true,"location":"<该 Location>"}` |

实现：`location @nga_handle_302` 直接回 `$upstream_http_location`（与旧中转
`error_page 302 =200 /handle_302` 形态一致），由 `error_page 301 302 303 307 308` 触发。
前端：`fetchReplyLocation` 取 `location` 换算页码；其它调用拿到该 payload 时无 `data`/`error`，
按其自身错误路径处理（不会再被之前的「登录态已失效」错误体顶掉）。
实测（2026-12-11，11472）：

```
GET /api/read.php?pid=878796110&to=1&__inchst=UTF8
→ 200 {"redirect":true,"location":"/read.php?tid=47389174&page=1#pid878796110Anchor"}
GET /api/read.php?pid=878796110            （无 to）
→ 200 text/html  ← read.php 默认 HTML 形态，走前端的“非 JSON 降级解析”
```

## dev 与生产走同一条链路

`vite.config.ts` 已不承担任何转发逻辑，只保留 4 条 vite proxy，原样转发给本机 nginx：

| dev 路径 | 转发目标 |
|---|---|
| `/api` | `http://127.0.0.1:20635`（nginx → `bbs.nga.cn`，读 + 写） |
| `/upload` | 同上（→ `img8.nga.cn/attach.php`） |
| `/static/res/` | 同上（→ `img4.nga.cn`） |
| `/static/attach/` | 同上（→ `img.nga.cn`） |

- 启动顺序：先起 nginx（默认入口 `http://127.0.0.1:20635`），再 `npm run dev`；
- nginx 端口改了时用 `VITE_NGA_NGINX=http://127.0.0.1:<port> npm run dev` 覆盖；
- 未起 nginx 时上述五类请求直接 500/ECONNREFUSED——这是预期行为，dev 不再有独立的中转/组装实现；
- dev 下 nginx 的 `root`（dist）不会被用到，SPA 与 HMR 仍由 vite 提供。

## 部署与自检

```bash
# 1) 放置：conf/nginx.conf（或 include 本配置）、conf/upstreams.*.conf、conf/mime.types
# 2) 构建产物放到 nginx 前缀下的 nga_next_vite（示例已按此约定写好 root）：
#      npm run build  &&  copy dist\* <nginx前缀>\nga_next_vite\  /  cp -r dist/* …
#    本机示例：D:/software/pixiv-nginx/nga_next_vite，入口 http://127.0.0.1:20635
#    root 也可写绝对路径；改 listen 时同步 VITE_NGA_NGINX（dev proxy 默认 20635）
# 3) 校验并启动
nginx -t
nginx -s reload        # 或首次直接启动 nginx
```

自检（本机已实测通过，端口 20635）：

```bash
curl -s http://127.0.0.1:20635/__nga_health                  # -> nga-web-vite proxy ok
curl -s -o /dev/null -w '%{http_code}\n' \
  'http://127.0.0.1:20635/api/thread.php?fid=7&__output=8' # -> 200（JSON）
curl -s -o /dev/null -w '%{http_code}\n' \
  'http://127.0.0.1:20635/static/res/ngabbs/post/smile/pt42.png'  # -> 200 image/png
curl -s -o /dev/null -w '%{http_code}\n' \
  'http://127.0.0.1:20635/static/res/proxy/cache_attach/bbs_index_data.js' # -> 200 js
```

端口与 vite dev 对齐：`vite.config.ts` 的四条前缀默认转发到 `http://127.0.0.1:20635`，
与示例配置的 `listen 20635` 一致；换端口需同时改 `listen` 与 `VITE_NGA_NGINX`。

## 已知行为

- **读写共用 `/api`**：Cookie 由 `X-Nga-Account` 统一注入（空则不发），写请求（`post.php` 等）
  不再需要单独前缀；前端只有 `BASE`，没有 `WRITE_BASE`。
- **上游 3xx**：统一转成 `{"redirect":true,"location":"<上游 Location>"}`（200），`location`
  原样保留（登录失效、要求重登、业务跳转、`to=1` 定位同一形态），不会把浏览器带到
  `bbs.nga.cn`，也不会落到本站 SPA 的 HTML 上。
- **静态资源不做本地缓存**：`Cache-Control` 交给上游（img4 自带长缓存）；需要本机缓存时，
  在 http 块加 `proxy_cache_path` 并解开两个静态 location 里的注释。
- **`567` / `403` 是上游正常响应**（如未登录访问版块 `fid=-7`），不是反代故障。
- 上游节点 TLS 证书不校验（`proxy_ssl_verify off`）；握手仍用 TLS1.2/1.3。