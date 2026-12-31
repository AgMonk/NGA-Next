# 00 全局约定

> 适用范围：NGA Web 端 PHP 接口（`thread.php` / `read.php` / `nuke.php` / `forum.php` / `post.php`）。  
> 来源标记：`[权威]` 官方 JS；`[次要]` Kotlin 实现；`[实测]` 本地只读请求；`[待确认]` 无足够证据。  
> 本文只描述全局约定，具体接口的路径、参数与响应结构见各 `*Api.md` 分篇。

## 1. 基址与路径

| 项       | 约定                                                   | 来源                                                                     |
| ------- | ---------------------------------------------------- | ---------------------------------------------------------------------- |
| 默认 Host | `bbs.nga.cn`                                         | `[权威]` `scripts.json` 中 `service` 为 `https://bbs.nga.cn/js_service.js` |
| 备用 Host | `ngabbs.com`、`nga.178.com`、`g.nga.cn`                | `[次要]` `NgaDomain.kt:8-28`；官方 JS 未明确列为 API 基址，使用前需确认                   |
| 接口路径    | 官方 JS 使用相对路径，如 `/nuke.php`、`/read.php`、`/thread.php` | `[权威]` `common.js:527`、`read.js:1579-1591`                             |
| 静态资源    | `https://img4.nga.cn/common_res/...` 等               | `[权威]` `scripts.json`                                                  |

文档中请求示例统一使用 `https://bbs.nga.cn` 作为完整 URL；接口表中仍保留官方 JS 的相对路径写法。

## 2. 请求方法与编码

| 项             | 约定                                           | 来源                                       |
| ------------- | -------------------------------------------- | ---------------------------------------- |
| GET           | URL 拼接参数；官方 JS 通过插入 `<script>` 发起 JSONP 风格请求 | `[权威]` `lib.js:1093-1109,1182-1189`      |
| POST          | 参数作为表单字段提交；XHR 模式下官方 JS 使用 `FormData`        | `[权威]` `lib.js:1192-1229`                |
| `doRequest2`  | `'u'` 后的地址作为 URL，其余成对参数进入 POST 参数对象          | `[权威]` `common.js:46-68`                 |
| `__API.toUri` | 第一个参数缺省时使用 `/nuke.php?`，后续成对参数写入参数对象         | `[权威]` `common.js:473-481,526-528`       |
| 输入字符集         | UTF-8 页面下官方 JS 自动补 `__inchst='UTF-8'`        | `[权威]` `lib.js:1195-1200`                |
| 客户端编码         | Kotlin 拦截器固定添加 `__inchst=UTF8`               | `[次要]` `QueryParameterInterceptor.kt:18` |

> `__inchst` 的 `UTF-8` 与 `UTF8` 两种写法均已观察到；示例优先使用 `UTF8`，不与 Kotlin 客户端行为冲突。两种写法是否完全等价属 `[待确认]`。

## 3. 鉴权与请求头

### 3.1 Cookie

| Cookie 字段                    | 语义          | 来源                          |
| ---------------------------- | ----------- | --------------------------- |
| `ngaPassportUid`             | 用户 ID       | `[次要]` `NgaCookie.kt:31,46` |
| `ngaPassportUrlencodedUname` | URL 编码后的用户名 | `[次要]` `NgaCookie.kt:36,51` |
| `ngaPassportCid`             | 登录令牌        | `[次要]` `NgaCookie.kt:41,56` |

- 官方 JS 运行在浏览器中，Cookie 由浏览器自动携带；未发现官方 JS 显式拼接上述三个字段。
- Kotlin 端对 `.php` 路径附加 Cookie，非 `.php` 路径附加空 Cookie；用户名按 `GB18030` 编码后写入 `[次要]` `HeaderInterceptor.kt:17-22`、`NgaCookie.kt:26,130-132`。
- 文档中 Cookie 一律写作占位符，不记录真实值。
- `[实测]` **2026-12-11：本地实测脚本走中转端点（`47.120.45.174:9081/api-1/`）时必须显式带 `Cookie` 头**。中转端点只透传 `Cookie`，不会把 `x-nga-account` 组装成 Cookie（那是生产 nginx 的 njs 行为）。只带 `x-nga-account` 时表现为「匿名」：`prepare` 回 `2048:你没有登录`、`del_attach` 回 `权限不够`，极易被误判为 cid 过期；补 `Cookie` + `User-Agent: NGA_WP_JW` + `Referer: https://bbs.nga.cn/` 后 `prepare` 正常返回 `__CU`。只读接口（`read.php`）不带 Cookie 也能出数据，不能用来验证登录态。

### 3.2 Header

| Header       | 约定                                       | 来源                               |
| ------------ | ---------------------------------------- | -------------------------------- |
| `Cookie`     | 登录态接口必传；占位示例见第 7 节                       | `[次要]` + `[实测]`                  |
| `Referer`    | Kotlin 固定为 `https://<host>`；官方 JS 由浏览器提供 | `[次要]` `HeaderInterceptor.kt:20` |
| `Host`       | Kotlin 固定为请求 host                        | `[次要]` `HeaderInterceptor.kt:19` |
| `User-Agent` | Kotlin 使用 `NGA_WP_JW`；官方 JS 使用浏览器默认 UA   | `[次要]` `HeaderInterceptor.kt:21` |



> **`[实测]` 2026-12-07 修正（UA 对照实验）**：`User-Agent` 对部分接口有实质影响，不再是无差别的客户端行为：
> - `__lib=ucp&__act=get`（UserApi userinfo）：浏览器 UA 下 `username` 被**匿名化为 `UID<uid>`** 且响应缺字段（约少 545 字节）；`NGA_WP_JW` 返回真实用户名与完整字段；无 UA/`curl` 直接 503。**客户端必须使用 `NGA_WP_JW`**（详见 `UserApi.md` #3）。
> - `thread.php`/`read.php`：浏览器 UA 下 `username`/`author` 正常返回，未观察到 UA 依赖。
> - **503 空响应是 `__lib=ucp` 的频率限制形态**（约 8 次连续请求触发，冷却约 90 秒），与 UA 无关，任何 UA 触发限流后均 503。

## 4. 公共参数

| 参数         | 位置         | 典型值                        | 说明                                  | 来源                                                  |
| ---------- | ---------- | -------------------------- | ----------------------------------- | --------------------------------------------------- |
| `__output` | query      | `3`、`11`                   | 输出模式；见第 5 节                         | `[权威]` + `[次要]` + `[实测]`                            |
| `__inchst` | query      | `UTF8`、`UTF-8`             | 输入字符集声明                             | `[权威]` + `[次要]`                                     |
| `__lib`    | query      | `nuke.php` 模块名             | `nuke.php` 的模块分发参数                  | `[权威]` `common.js:527` + `[次要]` `QS.kt:12`          |
| `__act`    | query      | 模块动作名                      | `nuke.php` 的动作参数                    | `[权威]` + `[次要]` `QS.kt:13`                          |
| `func`     | query      | `ucp`、`message` 等          | 旧式功能分发参数                            | `[权威]` `read.js:1428` + `[次要]` `QS.kt:11,29`        |
| `action`   | query/body | `reply`、`quote`、`modify` 等 | `post.php` 操作类型                     | `[权威]` `read.js:2896,2944,2991` + `[次要]` `QS.kt:15` |
| `info`     | query/body | 文本                         | 操作附言/说明                             | `[次要]` `QS.kt:16`                                   |
| `type`     | query/body | 依接口而定                      | 子类型，接口级定义                           | `[次要]` `QS.kt:22`                                   |
| `fid`      | query      | `-547859`                  | 版面 ID；负数含义未在通用层确认                   | `[实测]`                                              |
| `stid`     | query      | `29076636`                 | 合集/特殊版面 ID；实测 `thread.php?stid=` 可用 | `[实测]`                                              |
| `tid`      | query      | `37938704`                 | 主题 ID                               | `[权威]` `read.js:1579` + `[实测]`                      |
| `pid`      | query      | 从主题响应中选择                   | 回复 ID                               | `[权威]` `read.js:1581`                               |
| `uid`      | query      | 用户 ID                      | 用户标识                                | `[权威]` `read.js:1428`                               |
| `page`     | query      | `1`、`2`、…                  | 页码                                  | `[权威]` `common.js:5956`                             |

> 未观察到统一的 `pageSize` 参数；不要在文档中为分页接口补默认每页条数。

## 5. 输出模式 `__output`

`__output` 不是简单开关：1–14 在三个代表性只读端点上均返回了 HTTP 200 或 403，不能按“有效/无效”二分；支持集合与响应形态依端点而异。

| `__output` | `thread.php` | `read.php` | `nuke.php` | 说明 |
|---:|---|---|---|---|
| `1` | JS 变量赋值，`data`/`encode`/`time` | JS 变量赋值，需制表符转义 | JS 变量赋值，`data`/`time` | 官方 JS 可直接以 `<script>` 加载 |
| `2` | HTTP 200，空 body | HTTP 200，空 body | 文本 `Array` | 非 JSON |
| `3` | HTML + JS 变量包裹 | HTML + JS 变量包裹 | HTML + JS 变量包裹 | 官方 JS 最常用，加载器负责解包 |
| `4` | HTTP 200，空 body | HTTP 200，空 body | HTML 页面 | 非 JSON |
| `5` | 完整 HTML 页面 | 完整 HTML 页面 | HTML 页面 | 渲染态输出，不适合 JSON 解析 |
| `6` | HTTP 200，空 body | HTTP 200，空 body | HTTP 403，空 body | 端点差异明显 |
| `7` | HTTP 200，空 body | HTTP 200，空 body | HTML `alert("Array")` | 调试/异常形态 |
| `8` | 纯 JSON，`data`/`encode`/`time` | 纯 JSON，需制表符转义 | 纯 JSON，`data`/`time` | `Content-Type` 不稳定 |
| `9` | XML，根节点 `<root>` | XML，根节点 `<root>` | HTTP 403，空 body | XML 声明 `GB18030` |
| `10` | HTTP 200，空 body | XML，根节点 `<root>` | HTTP 403，空 body | 端点差异明显 |
| `11` | 纯 JSON，`data`/`time` | 纯 JSON，`data`/`time` | 纯 JSON，`data`/`time` | Kotlin 默认补充值，三个端点均可用 |
| `12` | 纯 JSON，`code`/`result` | HTTP 200，空 body | 纯 JSON，`code`/`result` | 新信封，实测 `code=0` |
| `13` | HTTP 200，空 body | HTTP 200，空 body | HTTP 403，空 body | — |
| `14` | 纯 JSON，`code`/`result` | HTTP 200，空 body | 纯 JSON，`code`/`result` | 与 `12` 类似 |

### 5.1 解析规则

- `1` / `3`：定位 `window.script_muti_get_var_store=`，解出变量后的 JSON；`1` 是纯脚本，`3` 外层多一层 HTML。
- `8`：已是纯 JSON，但 `thread.php` / `read.php` 响应含 `encode` 字段；`read.php` 中存在未转义制表符，解析前需将 `\t` 替换为 `\\t`，与 Kotlin `ResponseInterceptor.kt:40`、`ReadResponseInterceptor.kt:25` 的处理一致。
- `9` / `10`：XML，声明为 `GB18030`，根节点 `<root>`；按 XML 解析，不按 JSON 解析。
- `11`：纯 JSON；Kotlin 在未显式传 `__output` 且非 HTML 模式时自动补 `11` `[次要]` `QueryParameterInterceptor.kt:20-23`。
- `12` / `14`：顶层为 `code` + `result`，与 `11` 的 `data` + `time` 不同；`read.php` 上为空。
- `5` 及 `2/4/6/7/10/13` 的空/HTML/403 形态是端点观测结果，不上升为“全局无效”；各接口分篇需记录自身支持的输出值。

官方 JS 中 `1`、`2`、`3` 均有使用 `[权威]` `common.js:357,1210`、`commonSpec.js:1802-1804`；上述矩阵为 2026-12-07 本地只读实测结果。

## 6. 响应格式

### 6.1 JSON 系输出信封

| `__output` | 顶层 key | 端点支持 | 说明 |
|---:|---|---|---|
| `8` | `data`, `encode`, `time` | `thread.php`、`read.php`、`nuke.php` | `read.php` 需先做制表符转义 |
| `11` | `data`, `time` | 三个实测端点均支持 | Kotlin 默认值；错误时额外出现 `error` |
| `12` / `14` | `code`, `result` | `thread.php`、`nuke.php` | `read.php` 为空；实测 `code=0` |

```text
{
  "data": { ... },        // object 或 array-like object，按接口定义
  "time": <unix_seconds>, // 实测为 int 秒级时间戳
  "encode": "GBK",        // 见于 1/3/8，11 中未观察到
  "error": ...            // 可选；出错时出现
}
```

本地实测：

| 请求 | HTTP | 顶层 key |
|---|---:|---|
| `thread.php?fid=-547859&__output=11` | 200 | `data`, `time` |
| `thread.php?stid=29076636&__output=11` | 200 | `data`, `time` |
| `read.php?tid=37938704&__output=11` | 200 | `data`, `time` |
| `thread.php?fid=-547859&__output=8` | 200 | `data`, `encode`, `time` |
| `thread.php?fid=-547859&__output=12` | 200 | `code`, `result` |
| `nuke.php?__lib=nga_index&__act=get_all_forums&__output=14` | 200 | `code`, `result` |

`thread.php` 的 `data` 观察到 `__CU`、`__GLOBAL`、`__ROWS`、`__T`、`__T__ROWS`、`__T__ROWS_PAGE`、`__R__ROWS_PAGE`、`__F`；`read.php` 另观察到 `__U`、`__R`、`__PAGE`。这些字段属于接口分篇，不在通用层固定类型。

### 6.2 `__output=3` 解包

1. 去掉 HTML 包裹，定位 `window.script_muti_get_var_store=` 后的 JSON 文本。
2. JSON 内部结构同上。
3. Kotlin 侧由 `JsResponseInterceptor` 负责剥离前缀 `[次要]` `JsResponseInterceptor.kt:20-29`。

### 6.3 `error` 与 `__MESSAGE`

| 字段               | 形态                                         | 处理约定                                                                | 来源                                                                 |
| ---------------- | ------------------------------------------ | ------------------------------------------------------------------- | ------------------------------------------------------------------ |
| `error`          | 数组或字符串映射，常以 `error[0]` 为主消息，`error[1]` 为补充 | 官方 JS `doRequestIfErr` 先检查 `error[1]`，否则返回 `error[0]`               | `[权威]` `lib.js:367-399`                                            |
| `data.__MESSAGE` | 嵌套在 `data` 中的消息对象                          | 官方 JS 直接读取 `data.__MESSAGE[1]`；Kotlin 会提升到顶层 `message` 并将 `data` 置空 | `[权威]` `common.js:6713-6714`；`[次要]` `ResponseInterceptor.kt:68-91` |
| `message`        | Kotlin 归一化后的顶层字段                           | 仅在 Kotlin 客户端加工后的响应中出现，不应写成服务端原始字段                                  | `[次要]` `NgaResponse.kt:17`                                         |

`NgaMessage` 的数字键别名 `0..6` 分别映射 `errorCode`、`message`、`message2`、`code`、`message4`、`topicId`、`message6`，仅作为 Kotlin 侧解析约定 `[次要]` `NgaMessage.kt:10-30`。

## 7. 错误与状态码

| 类别           | 观察                                                       | 处理约定                                                | 来源                                             |
| ------------ | -------------------------------------------------------- | --------------------------------------------------- | ---------------------------------------------- |
| 业务错误         | 响应含 `error` 数组                                           | 以 `error[0]` 为主消息；`error[1]` 存在时一并展示                | `[权威]` `lib.js:367-377`                        |
| 空数据          | 无 `data` 或 `data` 为空数组/空对象                               | 官方 JS 返回 `no data`；默认回调使用 `ERROR NO DATA`           | `[权威]` `lib.js:378-391,1141`                   |
| 请求失败         | 加载器 `onerror` / 超时                                       | 官方 JS 返回 `ERROR REQUEST` / `SERVER_RETURN_<status>` | `[权威]` `lib.js:1151-1153,1209-1210`            |
| 数据过期         | `time` 与当前时间差超过 `tt` 或 `x.timeout`                       | `doRequestIfErr` 返回 `true` 表示超时                     | `[权威]` `lib.js:392-399`                        |
| HTTP 500 空响应 | `thread.php?fid=0&__output=11` 本地实测 200 字节为空             | Kotlin 将空 body 映射为 500 与提示“服务器错误, 请稍后重试”            | `[实测]` + `[次要]` `ResponseInterceptor.kt:27-33` |
| HTTP 302     | Kotlin 不跟随重定向并保留响应                                       | 官方 JS 行为 `[待确认]`                                    | `[次要]` `NgaApi.kt:47`                          |
| 接口特有错误       | 如 `aipi.js` 的 `4096:WAIT` / `4096:CACHE` / `4096:OUTPUT` | 写入对应接口分篇，不提升为全局错误码                                  | `[权威]` `aipi.js:242,251,279`                   |

> 官方 JS 未提供统一数字错误码表；本文不编造全局错误码。

## 8. 调用示例

> `<UID>`、`<URLENCODED_NAME>`、`<CID>` 为占位符；不要替换为真实 Cookie 后写入仓库。  
> Windows Schannel 环境若遇到证书吊销检查失败，可额外加 `--ssl-no-revoke`；这不是接口契约的一部分。

### 8.1 GET：读取版面主题列表

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/thread.php?fid=-547859&__output=11&__inchst=UTF8'
```

### 8.2 GET：读取主题（含回复）

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/read.php?tid=37938704&__output=11&__inchst=UTF8'
```

### 8.3 GET：官方 JS 默认输出模式

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  'https://bbs.nga.cn/thread.php?fid=-547859&__output=3'
```

响应需按第 6.2 节解包 `window.script_muti_get_var_store`。

### 8.4 POST：`nuke.php` 表单字段形式

```bash
curl -sS \
  -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__lib=<MODULE>' \
  --data-urlencode '__act=<ACTION>' \
  --data-urlencode '__output=11' \
  --data-urlencode '__inchst=UTF8' \
  'https://bbs.nga.cn/nuke.php'
```

`<MODULE>` / `<ACTION>` 仅作占位；具体组合必须在各接口分篇中按官方 JS 填写，不得在本通用示例里推定。

## 9. 本地只读验证记录

| 项         | 记录                                                                                                       |
| --------- | -------------------------------------------------------------------------------------------------------- |
| 时间        | 2026-12-07                                                                                               |
| Cookie 来源 | 主仓库根目录 `cookies.txt`，仅在本地使用，未输出值、未入仓                                                                     |
| 验证范围 | `thread.php?fid=-547859`、`read.php?tid=37938704`、`nuke.php?__lib=nga_index&__act=get_all_forums` 上穷举 `__output=1..14`；另测 `stid=29076636`、`fid=0` |
| 未验证 | 所有写操作、登录态失效分支、302 分支、分页边界；`post.php` 的输出模式集合 |
| 结论 | `1/3` 为脚本变量形态，`5` 为完整 HTML，`8/11/12/14` 为 JSON 但信封不同，`9/10` 为 XML；空 body 与 403 按端点/取值出现，不视为全局无效；`read.php` 在 `1/3/8` 需制表符转义 |

### 9.1 第二轮：P0 三模块只读实测（2026-12-07）

覆盖 `TopicListApi.md`、`TopicReadApi.md`、`ForumApi.md` 全部只读接口，共 33 个请求，全部本地执行、Cookie 未出本机。

| 项 | 记录 |
| --- | --- |
| 验证范围 | `thread.php`（11 个变体）、`read.php`（9 个变体）、`forum.php`（2 个变体）、`nuke.php`（view_privilege/edit_history/get_report_predef/modify_forum/forum_favor/user_option 共 9 个变体）；`toReply` 302 分支已覆盖 |
| 已实测 | `__output=8`（`read.php`，JSON + 顶层 `encode:"GBK"`）、`__output=11`（三端点均有效）、`page=e`（最新一页）、`authorid` 过滤、`searchpost=1`（含 `__P`/`modstat`）、`author=`与`authorid=`数字 UID 等价、`HTML_MODE=`（服务端忽略，响应字节一致）、`lite=js`（script 包裹）、`toReply` 302+Location、`get_report_predef` 成功返回制表符分隔理由、`forum_favor action=get` 双输出形态（POST+`3` script 包裹 / GET+`11` JSON `data[0]` 分组）、`view_privilege` 双形态（HTML 页面 / `data:["<HTML>"]`） |
| 错误形态新增 | ①`nuke.php` 未识别的 `__lib`/`__act` 组合返回 **HTTP 500 + 空 body**（`user_option&info=add_to_block_tids&__act=get`，与是否带 `__output` 无关）；②`nuke.php` 已识别但无输出的 GET 返回**站点首页 HTML**（`forum_favor&action=get` 不带 `__output`）；③`edit_history`/`modify_forum` 对普通账号返回 `error[0]="权限不够"` |
| 结构修正 | `read.php` 的 `__R` 为**数字键对象**（非数组）；`thread.php` data 含 `__GLOBAL`/`__T__ROWS`/`__R__ROWS_PAGE`；`__output=11` 实际 Content-Type 为 `text/json;charset=UTF-8`（`view_privilege`/`forum_favor` 为 `application/json`）；`read.php` 响应顶层含 `encode:"GBK"` |
| 仍未验证 | 所有写操作、登录态失效分支、分页边界值、`post.php` 输出模式集合、`edit_history`/`get_modify_info` 的成功响应（当前账号权限不足）、`blockSubForumList` 的有效参数形态（实测 500） |

### 9.2 第三轮：编辑链路补测与写操作实测（2026-12-07）

用户授权两项：①用当前账号（uid 10000001）自己的主题/回复补测权限受限接口；②在指定主题 `tid=【已抹除】`（【已抹除】，fid=-【已抹除】）实测发布/编辑回复。共 14 个请求。

| 项 | 记录 |
| --- | --- |
| editHistory 成功形态 | 查自己主楼（`tid=【已抹除】&pid=0`）返回备份列表，`data["0"]` 数字键 `{0:backupId, 1:时间戳, 2:版本URL}` 与 Kotlin `EditHistory` 推导完全吻合；**GET（`__output=8`）与 POST（`__output=3`）返回数据完全相同，可互换** |
| editHistory 其他形态 | 查他人主题 `error[0]="权限不够"`（编辑历史仅作者/版主可查）；查无备份回复 `data.0` 为空对象；**备份产生条件两轮验证：发布约 5 分钟内编辑不产生备份（43 秒后编辑，0/45 秒复查均空）；超过约 5 分钟后编辑即时产生备份（10 分钟后）**；备份内容为编辑前版本，正文前缀 `[beforeeditby]<uid>`；精确阈值未测 |
| readHistory | 用真实 `backupId` 实测通过：`read.php?tid=&pid=0&view_edit_bakup=<ID>&__output=8` 返回 JSON（结构同 readTopic）；官方无参形态返回 HTML |
| getModifyInfo | 对自己主题/回复所在两个版面均返回"权限不够"——**确需版面管理权限，作者身份不豁免** |
| prepare（reply/modify） | `__output=3` 与 `__output=8` 均有效且结构相同（P1 冲突解决）；响应含 `auth`（上传校验码）、`attach_url`（实测 `img8.nga.cn/attach.php`）、`cost_info`；modify 动作额外返回 `content`（原文含尾部空格） |
| sendPost（reply） | 官方形态（参数全在 body、无 `__output`）**发帖成功**；成功提示在 `error[0]=":发贴完毕 ..."` **且** `data.__MESSAGE` 同时存在——`error` 并非总是错误；`__MESSAGE[6]` 跳转链接含新 `pid`（`page=e#pid<...>Anchor`） |
| sendPost（modify） | 编辑成功；`__MESSAGE[6]` 为 `pid=<PID>&to=1` 形态（与 reply 场景不同）；读回验证内容已更新 |
| 结论 | `post.php` 两种输出模式（3/8）与无参形态均返回 script 包裹 JSON；`encode` 顶层字段值 `post.php` 为小写 `"gbk"`、`read.php` 为 `"GBK"`；发帖/编辑无需验证码（普通账号、正常频率） |

### 9.3 第四轮：版主账号补测 getModifyInfo（2026-12-07）

使用仓库根目录 `cookes-【已抹除】.txt`（fid=-【已抹除】 的版主账号；Cookie 仅本地内存使用、未出仓）。2 个请求。

| 项 | 记录 |
| --- | --- |
| 版主查自己管理的版面 | `get_modify_info` 成功：`data[0]` 仅 `{fid, owner_id}`，`owner_id` 为版主账号 uid |
| 版主查非管理版面 | **不报错**：`data[0] = {fid, owner_id: 0}`——按 `owner_id=0` 表示无归属 |
| 语义修正 | 该接口返回「谁在管理该版面」而非版面配置全集；普通账号"权限不够"、版主账号任意版面可用；`owner_id` 之外的字段未出现 |
| 安全纪律 | 版主 Cookie 与普通 Cookie 同等对待：仅本地请求使用，不写入文档、示例、提交或日志 |

### 9.4 第五轮：可逆写操作闭环实测（2026-12-07）

用户授权可逆操作。3 组闭环共 13 个请求（含状态恢复），全程可回滚。

| 组 | 链路 | 结果 |
| --- | --- | --- |
| 收藏版面（普通账号） | `forum_favor2 action=add` → `favorList` → `action=del` → `favorList` | add 首次报"你已经收藏了这个版面"（**原收藏被识别，V 轮 del 移除后已 add 恢复原状态**）；del 返回 `data[0]="操作成功"`；列表字节级确认出入 |
| 收藏主题（普通账号） | `topic_favor_v2 list_folder` → `add` → `thread.php?favor=` → `del` → 列表 | 全部"操作成功"；`__ROWS` add +1 / del −1 即时反映；默认夹 `type=2, default:1`；实测 `folder` 误传字符串 `null` 仍"操作成功"（**校验宽松告警**，残留检查确认无遗留） |
| 子版面屏蔽（版主账号） | `user_option __act=set add=<tid>` → `del=<tid>` | 两次均 `data[0]="操作成功 请刷新页面"`——**写形态有效**（读取形态 500 的对比结论成立）；add→del 成对恢复 |

| 通用发现 | 记录 |
| --- | --- |
| `error[0]` 承载非致命提示 | 「你已经收藏了这个版面」（favorAdd 重复）与「发贴完毕」（sendPost 成功）均为 `error[0]`，**`error` 数组不能简单等同于错误**；解析须结合 `data` 是否为空/内容判断 |
| 成功响应形态 | 此类写操作成功统一为 `{"data":{"0":"操作成功"...}}`（或附加"请刷新页面"），与 Kotlin `NgaResponse<List<String>>` 声明吻合 |
| 状态恢复 | 版面收藏已恢复原状（重新 add 并确认列表）；主题收藏无残留（默认夹 ROWS=17 且不含测试 tid） |

### 9.5 第六轮：赞踩 toggle 与附件上传实测（2026-12-07）

用户说明「赞踩通过再次执行取消」并授权附件上传测试（桌面截图 PNG，419KB）。共 12 个请求。

| 项 | 记录 |
| --- | --- |
| 赞 toggle 闭环 | 对他人回复连续 `value=1`：第 1 次 `"你对这个帖子表示支持", +1`，第 2 次 `"你取消了对这个帖子的支持", -1`——**toggle 机制实测确认**；最终 recommend=0 状态干净 |
| 踩 toggle 闭环 | `value=-1`：`"你对这个帖子表示反对", -1` → `"你取消了对这个帖子的反对", +1`，同样 toggle |
| 自帖限制 | 对自己帖子赞/踩返回 `error[0]="不能支持或反对自己发布的帖子"`——服务端硬规则 |
| vote 响应字段 | `data[0]` 提示、`data[1]` 变化量（±1）、`data[2]` 观察值 4/17/8/18 语义未确认（非总赞数）；**`readReply.recommend` 字段不随赞状态变化**，不能作为赞状态判断依据 |
| attachUpload | 经 prepare 的 `auth` + `attach_url`（img8.nga.cn/attach.php）multipart 上传成功；`__output=1` 响应为**单引号 JS 对象字面量**（须 eval，非 JSON）；`attachments` 为 `~` 分隔键值串（aid/ext/size/name/w/h/isimg/thumb/tmp_file 等）；**PNG 自动转 JPG**（419KB→32KB，尺寸重算） |
| attachDel | 普通账号删游离附件报 `"超过修改时限，如需删除请联系版主"`；稍后再删报 `"无附件"`（临时附件 temp_attachments 被系统清理）；版主账号同样"无附件"——未取得删除成功形态 |
| 网络观察 | `read.php?pid=` 对某长回复连续返回固定 3515 字节截断响应（三种输出形态一致，疑服务端偶发），换 pid 后正常——实测脚本需带响应完整性校验 |

### 9.6 第七轮：附件登记删除闭环 + 截断穷举 + 字段语义修正（2026-12-07）

| 项 | 记录 |
| --- | --- |
| 附件完整链路 | 上传 → `sendPost modify` 带 `attachments`/`attachments_check` 登记到回复（"发贴完毕"，`__R[0].attachs` 出现）→ `attach_del` 删除成功（`data[0]="操作成功 图片缓存将在数分钟内删除"`）——**附件须登记到回复后才能由普通账号删除**（游离附件报"超过修改时限"） |
| attach_del 参数陷阱 | `aid` 必须传上传响应 **`name` 字段全名**（如 `-laxlQ60-bffsKwT1kShi-b9.jpg`）；传短 `aid`（`-laxlQ60-bffs`）报 `"无指定附件"` |
| 截断穷举 | 对 9.5 截断回复穷举 `__output`：**`1/3/8/11` 四种形态均完整**（5674–10476 字节）；无参 HTML 与 `5` 仍 19460 字节截断、`2/4/6/7/12/13/14` 空 body、`9/10` XML；对比 9.5 故障期连 `8` 也截断——**截断是服务端瞬时异常，与 `__output` 参数无关，故障期间换参数无法规避；恢复后 JSON 形态完整**。应对策略：完整性校验 + 重试 |
| 计数字段语义修正 | 参考 Kotlin `ReplyInfo.kt:106-127`：`score`=赞数（agreeCount）、`score_2`=踩数（disagreeCount，疑似仅版主可见）、`recommend`=推荐分（recommendScore）——**`recommend` 不是赞数**，与 9.5 实测"不随赞踩变化"一致 |
| 新错误形态 | modify 连续提交触发发言频率限制：`error[0]="39:你在9秒后方可发言"`、`__MESSAGE[0]=39`（数字前缀 + 冷却秒数） |
| 附件状态保留 | `modify` 不带 `attachments` 参数时不会自动移除已登记附件（attachs 保留）；删除附件后 `attachurl` 变 `.jp_` 缓存后缀，数分钟内清除 |

### 9.7 第八轮：剩余 7 分篇只读接口实测（UA=`NGA_WP_JW`，2026-12-07）

按新规则统一 UA=`NGA_WP_JW`，脚本与快照置于 `NGA-WEB-API/.tmp/batch11/`。27 个请求覆盖 Account/Follow/Item/Message/Mission/Notice/Resource 的只读接口。

| 分篇 | 实测结果 |
| --- | --- |
| AccountApi | `check_in get_stat` 裸 GET 回首页，**+`__output=8` 成功**（签到状态字段与 Kotlin `CheckInStatus` 别名完全吻合）；`set_sign get`（`raw=3` 裸 JSON，`data[0]`=签名 BBCode）、`get_block_word`（三行配置文本）、`get_personal_checksum`（checksum 串）均成功 |
| FollowApi | `get_push_list`/`get_follow` 官方 body `__output=3` 形态成功（动态/关注列表）；**旧版 `get_push` 返回 `error[0]="UPDATING ..."`——服务端证实停用** |
| ItemApi | `info`（`types=1,1` → `<type>_<sub_type>` 键）、`store`、`inventory` 成功；**`store_list`/`list_type` 普通账号"权限不够"（管理接口）** |
| MessageApi | `message act=list` 裸 GET 回首页，**+`__output=8` 成功**（11KB 会话列表，数字键对象）；`list_block`（`raw=1` 裸 JSON，无黑名单时空对象）成功 |
| MissionApi | `mission get` 裸 GET 回首页，+`__output=8` 可达但 `event=1&type=1` 组合空；`mission_manage2 ui_js` 普通账号返回**裸文本"权限不够"**（特殊错误形态，非 JSON） |
| NoticeApi | `noti get_all` 裸 GET 回首页，+`__output=8` 可达（当前无提醒返回空）；`noti if` `__output=8` 成功（`data[0]` 数字键 0–4 计数器） |
| ResourceApi | `bbs_index_data.js`（47KB 版面数据）、静态 JS（bbscode_core/commonui）可达；`url_conv bili_from_btv` 对测试 BV 返回 `data[0]=404`；`set_avatar get`（头像列表+checksum）、`set_sign get_edit`（checksum+动态上传地址 `img8.nga.cn/attach.php`）成功 |

| 通用发现 | 记录 |
| --- | --- |
| 裸 GET 回首页形态 | `nuke.php` 多个 `__lib` 组合（check_in/noti/message/mission）在不带 `__output` 时返回站点首页 HTML——**Kotlin 拦截器补 `__output=11/8` 是必要行为**，非可省略项 |
| 管理接口权限 | `store_list`/`list_type`（item）、`mission_manage2 ui_js` 对普通账号返回"权限不够"；`mission_manage2` 为裸文本错误（非 JSON） |

### 9.8 第九轮：P0 写操作闭环实测（UA=`NGA_WP_JW`，2026-12-07）

账号：主账号（uid 10000001）、版主 【已抹除】、bot 10000002（Cookie 中途失效，经用户修正后补测）。脚本与快照 `NGA-WEB-API/.tmp/p0/`，约 40 请求。对应补测计划 `write-ops-test-plan.md` P0 批次。

| 闭环 | 结果 |
| --- | --- |
| follow/unfollow（主→bot） | `follow_v2 follow type=1/8`（query `raw=3`，body `id`）均"操作成功"；`get_follow`（POST `__output=3`）列表即时增删，条目 `uid/username/groupid/bit_data/avatar` 吻合 9.7 |
| 收藏夹 opt 位掩码切换（bot） | 默认夹 `type=2 + default:1`（名称为系统自动命名「未命名的收藏夹#890」）；`modify_folder opt=1` → `type=1`（默认标志消失）；`opt=2` → 恢复 `type=2 + default:1`。**实测改非默认后立即查询未见自动新增默认夹**（用户提示系统会自动新增，疑为 UI/懒触发行为，触发时机待确认） |
| folder=-1 新建分支 | 跨账号确认服务端存在但受限：bot（低声望）报 `帐号声望不足`、主账号报 `帖子不存在`；JS「新建收藏夹」选项（radio `_id=-1`）无名称输入。实测未取得成功形态 |
| del_folder | 未实测（无 empty 可牺牲夹）；JS 权威确认文案「删除收藏夹将失去收藏夹内的所有内容」 |
| noti enable | `set_post_tag`（query `__output=3`，body `no_hint/tid/pid`）：`no_hint=1`、`no_hint=0` 均"操作成功"（script 包裹） |
| noti get_all 首见有数据 | 版主回复触发（MOD REPLY pid=【已抹除】）：**响应为裸 JS 对象字面量（键名无引号，非 JSON）**，条目字段 `9:时间戳, 0:1(类型), 1:fid, 3:被提醒uid, 6:tid, 7:pid, 10:1, 12:0, 2:回复者名, 4:"UID:<uid>", 5:主题标题` + `unread:1, lasttime`；**get_all 拉取后 unread 1→0、lasttime 更新**（已读确认） |
| noti if 计数器矛盾 | `__act=if` 五计数器全 0 与 get_all `unread:1` 并存——if 的计数语义与未读数不同，待进一步确认 |
| check-in | `get_stat`（`__output=8`）：`data[0]` 字段 `uid/continued/sum/last_continued/last_continued_day/last_time/last_day/week/now_day/bak_continued` 吻合 Kotlin 别名、`data[1]` 含 `money`、**`data[2]` 为每日随机文案**（两次请求分别 "银色黎明是守序中立阵营"/"Pikapi?"）；`check_in`（POST `__output=8`）返回**裸 JSON**（非 script 包裹）：`{"error":{"0":"你今天已经签到了(以当前服务器时间 ... 计算)"},"time":...}`——已签到错误形态 |
| 黑名单（主→bot） | `message act=add_block/del_block`（`raw=3`，body `buids`）均"操作成功"；`list_block`（`raw=1`）即时反映：`data.0` 数字键 `{uid,username,avatar}` → 空 `{}` |
| 新错误形态 | `error[0]="31:你没有在这里发布回复的权限"`（bot 在 fid=-【已抹除】 无发帖权限）+ **`error[1]` 携带 HTML 附加信息**（`view_privilege` 权限说明链接）；`__MESSAGE[0]=31` 数字错误码（31=无发帖权限，39=发言频率限制，2048=未登录） |

| 工程注意 | 记录 |
| --- | --- |
| PowerShell 5.1 Cookie | `Invoke-WebRequest -Headers` 中自定义 `Cookie` 头被忽略——须用 `curl.exe` |
| curl 空参 | PowerShell 向原生命令传空字符串参数会丢失，导致后续参数错位、body 丢失——改用 curl `-K` 配置文件传参 |
| nginx 411 | 无 body 的 POST 需 `Content-Length: 0`（curl `-H 'Content-Length: 0'` 或至少一个 `--data-urlencode`） |

| 仍未验证 | `del_folder` 成功形态；「自动新增默认夹」触发时机；`noti if` 计数语义；bot 账号在受限版面的发帖权限分支 |

### 9.9 第十轮：P0 复核补测（收藏夹语义修正 + 道具 use，UA=`NGA_WP_JW`，2026-12-07）

用户复核三处结论后重测（v8–v10 脚本，同目录快照）。**事故记录：v8 解析缺陷把真实收藏夹 3095595「未命名的收藏夹#595」（8 条主题收藏）误判为测试夹执行 `del_folder`，数据丢失无法恢复，已向用户报告；教训：写操作前必须核对操作目标与预期夹 ID。**

| 项 | 结果 |
| --- | --- |
| `folder=-1` 新建收藏夹（修正 9.8 结论） | **可用**：fid=650 正常主题 `add folder=-1&tid&pid=0` → "操作成功"，新夹 `4739900` 直接 `type=2 + default:1` 并含该主题，系统自动命名「未命名的收藏夹#900」。9.8 轮报错（"帖子不存在"/"帐号声望不足"）源于测试主题不可收藏与声望门槛，非接口禁用 |
| `opt=2` 移动默认标记 | 对非默认夹 `opt=2` → 该夹 `type=2 + default:1`，**原默认夹变 `type=0`**；`type` 位掩码完整语义：`0`=非公开非默认、`1`=公开、`2`=默认（`default:1` 标志随位出现） |
| 默认夹改非默认 | 服务端**自动转移**默认标记到另一已有夹（对默认夹 `opt=1` → 立即 list 中另一夹自动 `type=2 + default:1`）；bot 单夹场景（v7）无转移目标则默认标志消失——与用户提示的"自动新增默认收藏夹"机制吻合（转移而非新增，"新增"仅发生在 `folder=-1` 建夹时） |
| 道具 use | `use id=2493979(3_7 变poi术)&arg=<uid>` → `"操作成功 少前涩图bot 的头像被变成poi 持续三天"`；**对人道道具 `arg`=uid 确认**；道具消耗后从 inventory 消失 |
| 使用后提醒 | 被使用者与使用者均收到 **`0:11` 系统消息**：`{"9":时间戳,"0":11,"1":0,"2":"#SYSTEM#","6":<数值>}`——与回复提醒（`0:1`）字段结构不同，无 fid/uid/标题字段 |
| 只买不用禁令 | **`buy` 对 type=3（对人）道具报 `"只能购买时当场使用"`**（裸 JSON error），Kotlin 注释（`ItemApi.kt:82`）证实；此类道具须 `buy_and_use`；本次 buy 未扣费，库存无变化 |
| `unread` 语义存疑 | 系统消息后 `unread` 显示 256（此前 1→0），非简单未读计数——语义待确认 |

### 9.10 第十一轮：多变头像 buff 页面取证（UA=`NGA_WP_JW`，2026-12-07）

问题：同一用户身上有多条变头像 buff 时实际显示哪个。方法：对 bot（已有 3_7 变POI buff）再施放 3_1 变羊术制造双 buff，从 `ucp get` 与 `read.php` 页面数据 + 官方 JS 渲染链取证。

**页面数据（bot `ucp get` buffs，双条并存）**：

```json
"buffs": {
  "0": { "0":769493,  "1":131, "2":10000001, "3":10000002, "4":1796636283, "5":1796895483, "6":1, "9":"变羊 (131) 持续至2026-12-10 17:38" },
  "1": { "0":1719416, "1":131, "2":10000001, "3":10000002, "4":1796633445, "5":1796892645, "6":7, "9":"变POI (131) 持续至2026-12-10 16:50" }
}
```

**官方 JS 渲染链**（`common.js`）：`avatar()` → `selectUserPortrait(avatar, buff, uid)`：`if(buff[131]) y = __IMGPATH+'/face/'+__AVATAR_LIST[buff[131].v0]`；归一化 `u.buffs[131] = ab[131].new`，而 `d()` 中 **`o.new` = 该组内记录 id（第 0 项）数值最大的条目**。

**结论**：多条变头像 buff 并存时，页面实际显示 **buff 记录 id 数值最大**的那条变身形象。本例 bot 显示 **变POI**（id 1719416 > 羊 769493）——注意 id 大小与施加顺序**无关**（羊后施加但 id 更小），「后使用的必然覆盖」不成立，由服务端分配的记录 id 决定。另：

- 对已有同 buff_id 目标再次施放变身术时，有一定几率**反射给施放者**（v11：施放咕哒给 bot → 反射到主账号；v13：施放羊给 bot 成功叠加）——道具 dscp 所述随机行为
- `ucp get` 的 buffs 为数字键数组形态（含人类可读 `9` 字段如「变POI (131) 持续至…」），`read.php __U` 的 buffs 为按 buff_id 分组对象——两接口形态不同
- 反射给主账号的咕哒 buff 同样出现在其 `__U.buffs["131"]`（id 1153980）
- `buy_and_use` 变叔叔术实测报 `"暂停销售 等待补货"`（该商品无货，未扣费）；库存驱散/禁制（3_2，buff_id=101）可消除法术状态，可用于清理变身 buff（「除版主外只能对自己使用」）

### 9.11 第十二轮：P1 补测（UA=`NGA_WP_JW`，2026-12-07，Cookie 必须带 `Referer: https://bbs.nga.cn/`）

> 重要教训：**`Referer` 头对 `func=item` 模块是硬性前置**（不带 Referer 时 `item list/store` 全返回"请求错误"，加后立即成功）；其他 `nuke.php` 接口（`ucp`/`noti`/`forum_favor2` 等）无此限制但加了也无妨——实测脚本统一加 `Referer: https://bbs.nga.cn/`。

#### 9.11.1 ItemApi stack + split 闭环（#12）

**前置**：主账号（uid 10000001）inventory 有 4 张独立 id 但 type=3/sub_type=1 的变羊术（id=2648834/2679769/2679770/2679879，每张 count=1）。

**请求形态**（POST /nuke.php?func=item&act=stack&raw=3，body 带 `Referer`）：

- `stack(id=2679879, count=0)` → `{"data":{"0":"操作成功"}}`
  - 合并后 inventory：原指定 id 保留 count=4（2679879→count=4），3 张被合并的从列表消失
  - **保留的是参数 `id` 指定的那张，不是 id 数值最大的**
- `stack(id=2679879, count=3)` → 拆出一张新 id=3358775 count=3，原 id=2679879 count=1
- `stack(id=3358775, count=1)` → 拆出一张新 id=3358776 count=1，原 count=2 不变
- `stack(id=3358775, count=1)` → 拆出 id=3358777 count=1，至此 **count=4 完全拆回 4 张 count=1 独立 id**

**结论**：
- `stack(count=0)` 合并同类为一张 count=N，保留参数 id 指定的那一张
- `stack(count=k)` 从一张 count=N 中拆出 k 张 count=1（N≥k≥1），拆分产生新独立 id（服务器分配，不可预测），原 id count 变为 N−k
- **同类守恒**：合并→拆分循环可完全恢复（只是独立 id 变化），无道具丢失
- 错误形态：`stack()` 不带 `id`/`count` 参数报"参数错误"

#### 9.11.2 AccountApi setSign 闭环（#2）

**前置**：主账号 uid=10000001，原始签名为带 collapse/url/img tag 的 BBCode（见实测快照 `p1/setsign_before.txt`）。

**请求形态**（必须 **GET**，带 `__output=3`）：

| 操作 | 形态 | 结果 |
|---|---|---|
| 读原文 | `GET /nuke.php?__lib=set_sign&__act=get&uid=10000001&opt=1&__output=3` | `{"data":{"0":"[url=..."]}}` 裸 JSON（无 script 包裹，与 `__output=3` 预期一致） |
| 写临时值 | `POST /nuke.php` body `__lib=set_sign&__act=set&uid=10000001&sign=[b]TEST_P1_RESTORE[b]...&raw=3` | `{"data":{"0":"操作成功 需等待缓存更新"}}` |
| 读回验证 | 同读原文 | `data[0]` 含临时值中文（注意 curl 中文编码需 UTF-8 与 GBK 正确转换） |
| 恢复原文 | POST 同写临时值，sign 恢复 BBCode | 读回与原文一致（签名功能闭环） |

**关键修正**：AccountApi 文档此前误写 `set_sign get` 为 POST 且漏 `uid`/`opt`——正确形态为 **GET + `uid=<UID>` + `opt=<槽位>` + `__output=3`**；`set_sign set` 才是 POST（`raw=3`）。Kotlin 参考实现（`AccountApi.kt:24-105`）两者都用 GET，写操作形态待确认（主账号已用 POST 实测成功）。

#### 9.11.3 ResourceApi userImage 探索（#12）

**前置**：主账号 uid=10000001，先调 `set_sign get_edit`（GET 形态同上）拿到 checksum=`b8d718734fb9271524fe506555f62aec`，动态 uploadbase=`https://img8.nga.cn/attach.php?checksum=...&opt=`。

**请求形态**（POST `<uploadbase>&func=uupload&uid=<UID>&__output=1`，body 带 checksum + base64 data URL + opt）：

| 参数 | 值 | 结果 |
|---|---|---|
| upload_file_base64_1 | `data:image/png;base64,<合法 1x1 PNG>` | error_code=17 "用户文件过多" |
| opt | 0–16 全量穷举 | 同 error_code=17（槽位满） |
| uget 列表 | func=uget & checksum | `{data:{base:'https://user-file.nga.cn',thumbs:'',nouse:''}}`（空列表） |

**结论**：
- upload 参数形态（base64 data URL + `upload_file_base64_1` + `checksum` + `opt`）**已确认正确**——错误来自槽位配额，非参数格式
- uget 列表返回 **thumbs 空串 + base URL**（空列表时 thumbs 为 ''，非数字键空对象）
- userImage 写闭环（upload→list→delete）需要槽位空的 bot 账号实测（主账号槽位满无法继续）
- `set_avatar get`（头像列表+checksum）返回 `{"data":{"0":""}}` 空头像列表——当前账号未设置自定义头像

#### 9.11.4 ItemApi buy_and_use 售罄形态（#15）

**前置**：主账号 money=90719，store 在售最便宜商品 id=1352607（type=5/sub_type=20，price=10330）≤ money。

| 操作 | 形态 | 结果 |
|---|---|---|
| buy_and_use 低价值商品 | `POST /nuke.php?func=item&act=buy_and_use&raw=3` body `id=1352607&count=1` | `{"error":{"0":"暂停销售 等待补货"}}`，未扣费 |
| item info 用 id 不是 types | `POST func=item&act=info&raw=3` body `ids=1352607` | "参数错误"——info 正确参数是 `types=5,20`（不是 ids） |

**结论**：store 返回在售≠实际可买——server 端有"暂停销售"状态，客户端 API 无法预判，必须 buy 实测。9.10 轮变叔叔术（price≈1000019）同错；9.11 轮 10330 最低价商品亦同错。

#### 9.11.5 综合发现

| 发现 | 说明 |
|---|---|
| Referer 硬性前置 | `func=item`（list/store/buy/use/stack）不带 Referer 全"请求错误"；其他 nuke.php 接口无此限制 |
| item info 参数 | 用 `types=5,20` 不是 `ids=...`（参数名易混淆） |
| buy 禁令 9.9 已证 | type=3（对人）报"只能购买时当场使用"，buy_and_use 是唯一可买途径 |
| buy_and_use 售罄 | server 端"暂停销售"状态无法通过客户端 API 预判，必须 buy 实测 |
| userImage 槽位 | error_code=17 "用户文件过多"是槽位配额限制，非参数错误 |

### 9.12 第十三轮：批次 A 复测与补全（UA=`NGA_WP_JW`，2026-12-08）

> 复测 9.11 各项并补全其未覆盖项（blockConfigSet、setUcpBg、setCount）。本轮经用户提供的 HTTP 中转代理执行（`http://<proxy>/api-{N}` → `https://bbs.nga.cn/`；原网络的行为管理设备对 NGA 域 TLS 握手重置，`img4/img8.nga.cn` 不在映射范围）。**工程注意：该链路为 HTTP 明文，Cookie 非端到端 TLS 传输**。快照存 `.tmp/a*.{js,txt}`。

| 项 | 结果 |
| --- | --- |
| 9.11.1 stack 结论复核 | **一致**：现场 4 张变羊术（2679879/3358775/3358776/3358777，即 9.11 拆分后的最终状态）`stack(id=3358776,count=0)` → 全部合并为 3358776 count=4（参数 id 保留）；3 次 `stack(id,count=1)` 拆分 → 恢复 4 张 count=1 独立 id（3358776/3358945/3358946/3358947），全程数量守恒，**原 id 不可复原** |
| **setCount 权限边界（9.11 未测）** | `set_count` 对**两种 id 形态均报 `"权限不够"`**（拆分产生的新 id 3358945、合并持有者 3358776）——普通账号不可用该接口（Kotlin 未覆盖，官方 JS `userItem.js:870-877` 的 `_get('set_count')` 调用方权限不明）；接口在文档中标注 `[实测]` 受限 |
| **blockConfigSet 闭环 PASS（新增）** | `get_block_word` 备份（三行：`1`/版面名/uid 串）→ `set_block_word` 追加测试关键词 → 读回含关键词（**读回即时可见，无缓存延迟**）→ 恢复原文 → 读回一致。**`data[1]` 为递增版本号**（首次写 2、恢复写 3），与官方 JS 读取 `data[1]` 作 etag 的行为吻合（`common.js:7322-7324`） |
| **setUcpBg 闭环 PASS（新增）** | `set_ucp_bg bgid=1` → `"操作成功"`；`bgid=''`（清空恢复默认）→ `"操作成功"`。**无当前 bgid 查询接口**：`get_ucp_bg_list` 仅返回 `baseurl` + bgid→名称映射（bgid 1–5），官方管理页下拉框也不回显当前值；用户确认原状态为未设置，闭环以 `bgid=''` 恢复 |
| **setSign 空窗现象（对 9.11.2 补充）** | 恢复含多 URL/collapse 的 652 字符签名后，`get`（POST `raw=3` 与 GET `opt=1&__output=3` 两种形态）**持续返回 `data[0]=""` 超 20 分钟**；9.11.2 当时写入的短测试文本即时读回成功——**含 URL/复杂 BBCode 的签名修改疑似进入审核/延迟生效期**，set 响应本身为 `"操作成功 需等待缓存更新"`。恢复请求已确认提交，原文快照留存，最终可见性待网页端复核。**（2026-12-10 复核修正：实为写入形态未落库，不是审核延迟，可用形态见 §9.46 第 4 条；主账号签名已恢复并读回一致）** |
| **buy_and_use 成功形态（9.11.4 仅售罄形态）** | `buy_and_use id=1794818(3_11 变咕哒术, price=1000077, stock=5056)&arg=<bot uid>` → `"操作成功 少前涩图bot 的头像被变成咕哒子 持续三天"`；**道具直接消耗不入库**（inventory 前后均无 3_11）——`buy_and_use` 绕过「只买不用」禁令的完整语义确认；bot 侧 `noti get_all` 出现 `"0":11,"2":"#SYSTEM#"` 系统消息（时间戳与请求精确吻合） |
| 商店价格基线 | store 全列表 146 项：type=5 系列（对贴动作类）最低 ≈10.25；type=3 对人系最低 3_11 ≈1000.08（price 单位：显示值 = price/1000） |

### 9.13 第十四轮：批次 B 实测（私信三方闭环 + give + remark，UA=`NGA_WP_JW`，2026-12-08）

> 经中转代理执行（同 9.12）。账号：主 10000001、bot 10000002、版主 demo_mod（uid **10000004**，组 gid=66 "Old God"）。快照 `.tmp/b*.{js,txt}`。B6 `setAvatar` 已在 9.11 实测闭环（跳过）；B8 `userForumCreate` 经用户确认跳过（创建不可逆）。

| 项 | 结果 |
| --- | --- |
| **MessageApi `new`（#3）** | 调用形态正确（POST body `subject/content/to`）；返回业务限制 **`"你每天只能发起1个新对话"`**——普通账号每日 1 个新对话配额（失败运行曾创建会话占用配额），**成功形态次日补测** |
| **MessageApi `reply`（#4）** | **成功**：bot 对会话 mid=5847788 回复 `"操作成功"`；主账号 `read`（`act=read&mid&page&__output=8`）读回内容验证一致 ✅ |
| **MessageApi `add`（#5）** | 受同一每日限制：主账号对已有会话添加版主也返回 `"你每天只能发起1个新对话"`（对被添加者即新对话） |
| **MessageApi `leave_topic`（#6）** | 版主对**未参与**的会话执行也返回 `"操作成功"`——**宽松语义**，是否真校验参与状态待确认 |
| **MessageApi `del_topic`（#10）** | **权限不够**：对 bit=0 普通会话（mid=5847788），**发送方与接收方均被拒**——普通账号无法通过 API 删除会话，测试会话残留需网页端手动清理；接口标记受限 |
| **MessageApi `list`（#1）结构** | `data["0"]` 页对象（数字键会话 + `currentPage`/`rowsPerPage`）；会话字段 `mid/last_modify/bit/subject/from/posts/all_user/from_username` 等确认。**`all_user` 值内含未转义真实制表符**（`read.php` 同病，JSON 解析需先转义 `\t`） |
| **ItemApi `give`（#14）** | `"不可赠与用户"`：**主→bot、主→版主、版主→主 三个组合均被拒**——目标用户服务端限制（bot 系统账号与 Old God 版主组均不可作为目标）；双方库存确认无变化；成功形态需其他可赠目标 |
| **UserApi remark（#10–#12）** | **版主（Old God 组）也不够**：`remarkGet` 返回 JSON `{"error":{"0":"权限不够"}}`；`remarkAdd` 返回站点 HTML 框架页（两种错误形态不同）——remark 权限层级高于版主组（疑似超管），当前持有账号均无法闭环 |
| 版主账号信息 | demo_mod 实际 uid=**10000004**（与个人版面 fid=-10000004 对应），gid=66 "Old God"——**修正此前"版主账号"语义**：该账号为 Old God 组而非普通版主组 |

### 9.14 第十五轮：批次 C 实测（投票/结算/举报/推荐 + 发帖形态，UA=`NGA_WP_JW`，2026-12-08）

> **纪律（用户指令）**：发帖类操作禁止在版主自建版面（fid=-10000004）以外进行；公开版面只允许非发帖类测试。快照 `.tmp/c*.{js,txt}`。

| 项 | 结果 |
| --- | --- |
| **sendPost `action=new` 成功形态** | 版主在 fid=-10000004 发投票帖成功：响应走 **`error` 信封（`__MESSAGE` 结构）`{"__MESSAGE":{"0":":发贴完毕 ...","1":"","2":<新tid>}}`——新 tid 在 `[2]`**，与 reply 的 `data` 信封不同；`newvote` 参数为**多行文本（每行一个选项）**，`newvote_type=0` 投票 / `1` 投注 / `2` 评分 |
| **发帖频率限制** | 连续发新主题返回 `{"__MESSAGE":{"0":39,"1":"你在214秒后方可发布主题","3":200}}`——**`39:` 前缀冷却**，新主题间隔实测 ≥214 秒 |
| **错误 51** | 新帖在审核期对他人返回 HTTP 403 `{"0":"51:帖子正等待审核","1":"…[查看所需的权限/条件]…"}`（附 `view_privilege` 链接）——fid=-10000004 新帖主账号不可读 |
| **TopicReadApi `vote`（#11）成功形态** | 版主对投票帖（tid=48062810，hidden）`vote voteid=<选项id>` → **`"操作成功 用力刷新查看结果"`**；读回统计 `_optid~人数,总投注额,1`（`1,0,1`=1 票 0 铜币）✅ |
| **改票语义** | 间隔数秒立即改投另一选项返回 **`"操作过快 请稍后重试"`**——频率限制形态（非改票禁止）；真实改票/禁止改票语义仍未验证 |
| **TopicReadApi `voteSettle`（#16）受限** | 版主对自建投票帖结算返回 `"权限不够"`（自建版面与公开版面投票帖均拒）。**官方 JS 显示条件**（`read.js:2670`）：`!atv（投票已截止）&& __GP.admincheck（管理认证）&& !done`——**双门槛**：Old God 组 admincheck 为空 + 进行中投票不可提前结算 |
| **TopicReadApi `report`（#8）成功形态** | 主账号对 hidden 帖（tid=48062810）举报 `report tid&pid=0&info&__output=3` → **`"操作成功"`**——工单已产生（版务端处理结果未跟踪） |
| **TopicReadApi `recommend`（#15）版面权限** | bot 与版主（Old God）在 fid=650 均返回 `"权限不够 你需要至少20威望并且可以在版面发布评论或是版面的版主"`——**版面级权限**（需版面评论权限或本版版主），非全站威望单项门槛 |
| **投注帖创建权限** | 版主（Old God）发 `newvote_type=1` 投注帖返回 `{"__MESSAGE":{"0":2048,"1":"你没有权限发布投注"}}`——**投注发帖需更高权限**；现有进行中投注帖（全站搜「菠菜」两候选）均已结算过期，**vote 投注成功形态仍未获得** |
| **AccountApi `now_day` 语义** | `checkInGet` 的 `now_day=20795` 为**天数纪元**（非 yyyymmdd）；当日已签（`continued=867`，money=82719），签到成功形态仍待次日 |

### 9.15 第十六轮：批次 K 只读实测（Kotlin 形态对照，UA=`NGA_WP_JW`，2026-12-08）

> 参考 `<本地源码>\kotlin\nga-web-api` 80 方法对账后执行（`prepareNew`/`prepareQuote`/`topicKey`/`__output=11` 对照/`dynamics` 8/`types @Join`）。快照 `.tmp/k*.js`。

| 项 | 结果 |
| --- | --- |
| **prepare `action=new`（K1）** | `POST post.php?action=new&fid=-10000004&__output=8` ✅ 响应结构与 reply/modify 一致（`action/__T/fid/auth/if_moderator/cost_info/tid/__CU`），`cost_info` 含「投票10银币 版主免费」——#1 的 action 枚举 4 值全部实测覆盖 |
| **prepare `action=quote`（K2）** | `action=quote&tid&pid=0&__output=8` ✅ 结构一致，`content` 为空串（主楼 quote 未预填引用文本——引用渲染由前端完成） |
| **`topicKey`（K3）** | `nuke.php?__lib=topic_key&__act=get&__output=8&fid=650` ✅ **有效契约**：返回版面主题分类数组（`[{0:"[同人创作]",1:1,2:4097,3:...,4:...},…]`）——PostApi 待确认项解决（`__output=8` 形态可用） |
| **`__output=11` 对照（K6）** | `checkInGet`/`msg list`/`msg read`/`msg list_block`/`UserApi info` 五接口 **`__output=11` 均有效**（Kotlin 默认形态可用；**2026-12-09 修正**：`msg list_block` 的 `data` 容器由 8 的数字键对象变为 11 的数组套数组，条目字段相同，详见 `MessageApi.md` §7） |
| **⚠️ FollowApi `list` 的 11 形态无效（K6）** | `follow_v2&__act=get_follow&__output=11` 返回 **`["请求错误"]`**——Kotlin 默认补 11 的拦截器行为在 FollowApi list 上**实际不可用**（JS 用 `__output=3` 或缺省）；Kotlin 客户端该接口存在形态缺陷 |
| **FollowApi `dynamics` 8 形态（K7）** | `get_push_list&__output=8` ✅ 有效（51KB）——FollowApi 待确认 #1 解决：`3`（JS）与 `8`（Kotlin）均支持，`11` 需避开 |
| **ItemApi `info` 形态（K8）** | `func=item&act=info&types=3,11&__output=11` ✅ `@Join` 逗号分隔确认；**新响应形态**：返回 `/*$js$*/{ "3_11":{…} }` 前缀的 JS 对象字面量（非 `script_muti_get_var_store` 包裹）——解析器需按 `/*$js$*/` 前缀识别 |
| **prepare 通用变体（K13）** | `prepareReply`（Kotlin 通用 prepare 的 reply 形态）✅ 与专用变体响应一致 |

### 9.16 第十七轮：批次 D 静态确认（纯源码证据核查，无请求，2026-12-08）

> 对 D1–D4 四个「语义不明，先静态确认再决定」项做官方 JS + Kotlin 源码双向核查（grep 全库），不发任何请求。

| 项 | 静态结论 |
| --- | --- |
| **D1 `favorSync`（ForumApi #8）** | 官方 JS **零调用**（`favorSync`/`favor_sync` 全库 grep 无结果）——Kotlin 独有接口且无任何 JS 调用上下文，"批量覆盖收藏"风险无法评估。**结论：静态封存不测**（P3 级），文档保留静态条目 |
| **D2 `blockSubForumList`（ForumApi #2）** | 官方 JS **零读取调用**；`common.js:5940-5978` 的 `sub_forums` DOM 容器实为**收藏夹选择器**（数据源 `topic_favor_v2&__act=list_folder`），与子版面屏蔽无关——排除一个错误假设。`__act=get` 500 无效已证（9.7）。**结论：子版面屏蔽列表无独立 JSON 读取接口，数据仅可能内嵌 forum.php 页面；静态封存** |
| **D3 NoticeApi `status`（`__act=if`）** | 官方 JS `notice` 模块**零调用**（实际在用的是 `noti` 模块）；Kotlin `status()` 标注 **`@Deprecated("不推荐使用, 直接使用list查询")`**——**官方 JS 零证据 + Kotlin 自身已废弃**，静态结项不测。**意外收获**：`time_limit` 语义确认——它是 `list` 的 **offset 偏移量参数**（`list(@Query("time_limit") offset: Long = 0)`），非 status 专属（NoticeApi 待确认 #2 部分解决） |
| **D4 MissionApi `list`/`check`** | 用户侧 `__lib=mission` 官方 JS 零调用维持；管理侧入口确认（`mission_manage`/`mission_manage2&__act=ui_js`，仅 `__GP.ubStaff`，9.7 已实测普通账号裸文本「权限不够」）。**Kotlin 注释补充语义指引**：`list` 的 `event`=任务触发类型（`MissionEvent.id`，签到任务选 `SIGN_IN`）、`type`=任务类型位或（`MissionType.toBit`，签到选 `COUNTER`）——**后续实测应尝试 `event=<SIGN_IN_id>&type=<COUNTER_bit>` 组合**（9.7 的 `event=1&type=1` 组合为空可能即因组合错误）；`check` 的 `__act=checkin_count_add`（签到计数累加）+ `mid` + `no_complete=1` 维持静态 |

### 9.17 第十八轮：批次 K 写操作实测（signatureSet 形态 + @Query 位置对照，UA=`NGA_WP_JW`，2026-12-08）

> K4/K5 幂等写执行。K4 用 bot 账号闭环（避免主账号签名审核干扰）；K5 发现两次形态误判后精确重测（修正 raw 缺失与"自己帖子禁止赞踩"）。

| 项 | 结果 |
| --- | --- |
| **K4 `signatureSet` Kotlin 形态 PASS** | bot 账号：`POST /nuke.php?__lib=set_sign&__act=set&uid=<query>` + body `sign` → **写入成功且即时生效**（getSign 读回 matches=true；bot 原签名为空，恢复空串闭环）✅——uid 在 query 的 Kotlin 形态与 JS 全 body 形态均可用 |
| **通用规律：无 `raw/__output` 的 nuke.php 写请求** | 返回 **HTML 框架页（1900~1924B）**，但**操作可能已执行**（K4 signatureSet 写入成功、K5 agree 无 raw toggle 生效推论证实）——**响应 JSON 化必须带 `raw=3` 或 `__output`**；客户端不能以响应形态判断成败，须读回验证 |
| **K5 `agree`/`disagree` `@Query`+raw 有效** | 版主对主账号帖 47928797：`topic_recommend&__act=add&value=1&tid&pid&raw=3`（全 query）→ `"你对这个帖子表示支持","1":1,"2":4` ✅ toggle 后 `"你取消了对这个帖子的支持","1":-1,"2":17`——**query 位置 + raw=3 完全有效**（与 body+raw 等价） |
| **K5 纯 query 无 raw 的 agree** | 返回 HTML 但 **toggle 实际生效**（k5r-03 加赞 → k5r-04 无 raw 取消 → k5r-05 又加赞的链路推论证实）——Kotlin 原始形态（无 raw）**功能可用、响应不可解析** |
| **⚠️ hidden 帖不能赞踩** | 主账号对 hidden 帖 48062810 agree → **`"不能支持或反对这个帖子"`**（新错误形态）——report 可对 hidden 帖执行但赞踩被禁 |
| **⚠️ 改票禁止确认** | vote `query+raw=3` 对已投票主题改选 → **`"你已经投过了"`**（新错误形态）——服务端正确解析了 query 位置参数（9.14 的 `"操作过快"` 为频率限制，与改票禁止是两个不同形态）；vote 纯 query 无 raw 返回 HTML 且统计未变（未生效） |
| **K5 `report` `@Query` 有效** | 主账号 query 形态重复举报 48062810 → `"操作成功"`——**重复举报不去重**（第二工单产生） |
| **实测方法论教训** | ①nuke.php 赞踩**不能对自己帖子**（9.5 已录）且 hidden 帖全体禁赞踩——测 agree/disagree 需选非 self、非 hidden 的目标；②agree 状态读回不能靠 read 字段（`recommend` 不变化），真实证据只在写响应的 `data[1]`（变化量） |

## 10. 来源索引

- `NGA-OFFICIAL-JS/data/common.js:46-68,118-128,357,473-481,526-528,6713-6714,1210`
- `NGA-OFFICIAL-JS/data/lib.js:367-399,1093-1109,1121-1153,1182-1229`
- `NGA-OFFICIAL-JS/data/message.js:99-105`
- `NGA-OFFICIAL-JS/data/post.js:934,959`
- `NGA-OFFICIAL-JS/data/read.js:1428,1579-1591`
- `kotlin/nga-web-api/.../HeaderInterceptor.kt:17-22`
- `kotlin/nga-web-api/.../QueryParameterInterceptor.kt:18-23`
- `kotlin/nga-web-api/.../ResponseInterceptor.kt:23-41,68-91`
- `kotlin/nga-web-api/.../JsResponseInterceptor.kt:20-29`
- `kotlin/nga-web-api/.../NgaResponse.kt:13-20`
- `kotlin/nga-web-api/.../NgaMessage.kt:10-30`
- `kotlin/nga-web-api/.../NgaCookie.kt:30-41,130-132`
- `kotlin/nga-web-api/.../NgaDomain.kt:8-28`
- `kotlin/nga-web-api/.../QS.kt:10-43`

---

## 9.18 vite 客户端实测：__output 编码行为差异与 GB18030 解码策略（2026-12-08）

来源：NGA-WEB-VITE（Vite+Vue3 客户端）实现期间的实测与运行验证（浏览器 fetch + 转发端点 + 本地 nginx）。

### 9.18.1 同一端点跨 __output 的编码行为不一致（thread.php 实测）

以 thread.php fid=320 某含旧编码数据的行（tid=47854077，author 服务端库内为 GBK 字节）为样本：

| __output | Content-Type | 字节形态 | 解码结果 |
|---|---|---|---|
| 11 | 	ext/json;charset=UTF-8 | **GBK 字节被服务端错转为 mojibake 字符的 \uXXXX 转义** | ❌ 乱码固化（数据在服务端已坏） |
| 8 | **无 Content-Type** | GBK 字节直出 | ✅ 按 GB18030 解码还原正确中文（「暗月部落」） |
| 1 / 3 | charset=GBK/GB（x-javascript/html） | GBK 字节直出 | ✅ 同上 |
| 9 | pplication/xml | GBK 字节直出 | ✅ 同上 |

**结论**：NGA 服务端仅 __output=11 路径存在「GBK 字节误按 UTF-8 转义」缺陷（mojibake 固化进转义序列，任何客户端均无法还原）；1/3/8/9 为原生字节直出。**涉及旧数据（用户版面/合集条目）的读取应避开 11，改用 8 + GB18030 解码**。

### 9.18.2 各端点 Content-Type charset 实测汇总

| 端点 | __output | Content-Type | 解码 |
|---|---|---|---|
| thread.php | 11 | 	ext/json;charset=UTF-8 | utf-8（正常数据行 OK；旧数据行见 9.18.1） |
| thread.php | 8 | 无声明 | **gb18030** |
| nuke.php（ucp __act=get） | 8 | 	ext/javascript; charset=GBK | gb18030 |
| nuke.php（nga_index get_all_forums） | 1 | 	ext/javascript; charset=GBK | gb18030 |
| nuke.php（forum_favor2 11） | 11 | 未记录 | 实测 \uXXXX 转义正确（utf-8 解码正常显示） |

**客户端策略（与 Kotlin okhttp ody.string() 对齐）**：按 Content-Type charset 解码；无声明时**按 gb18030**（__output=8 实测必须）。不做 U+FFFD 启发式整包回退——GBK 字节混入 UTF-8 响应会触发误判反向乱码。

### 9.18.3 形态差异补充（__output=8 vs 11）

- thread.php __T：11 为数组；**8 为对象键形态** {"0":{row},...}（客户端需归一）
- __F.sub_forums：11 值为数组 [id,name,?,mirrorId,bit]；**8 值为对象键** {"0":id,"1":name,"2":"","3":mirrorId,"4":bit}
- JSON 内裸制表符：Kotlin ResponseInterceptor 在 parse 前统一 \t → \\t，客户端需同款处理

### 9.18.4 请求链路经验（转发端点 + nginx 分域代理）

- **API 二级转发**：/api-N/ → 47.120.45.174:9081（上游 bbs.nga.cn）——GET/POST 均**正确透传 Cookie**（POST 写操作 user_option set 实测成功）；UA/Referer 需注入
- **img4/img 域**：转发端点仅代理 bbs 域（proxy/cache_attach/bbs_index_data.js、icon 图片 404）；静态资源需本地 nginx 直连 img4 并注入 Referer=https://img4.nga.cn + UA（浏览器跨域直连被 RST）
- **新版面数据接口（vite 实测新增）**：
uke.php?__lib=nga_index&__act=get_all_forums&__output=1（官方 JS commonSpec.js:357 注释行保留；约 42KB，data["0"].all 分类分组，条目 id/name/info/nameS/bit，bit&16=合集）——**img4 域 proxy/cache_attach/bbs_index_data.js 的等价服务端接口，bbs 域可达**

---

## 9.19 `ucp.info` 的 `newpm` 字段语义证伪（`[实测]` 2026-12-09，两账号，UA=`NGA_WP_JW`）

> 触发：NGA-WEB-VITE「用户中心-基本信息」把 `newpm` 映射为「未读私信」，怀疑实为「当日可发起新私信次数/标志」。账号：主 10000001、bot 10000002。脚本与快照 `.tmp/newpm-*.js`、`.tmp/{n,x,r}-*.txt`。常量：消息未读位 `bit & 2`（`message.js:26,629`、`PriMessageStatus.kt:18`）。

| 验证项 | 结果 | 结论 |
|---|---|---|
| 取值域 | 两账号多轮采样均仅 `0`/`1` | 布尔标志位，非计数 |
| 可见性 | 查自己返回 `newpm`；A 带 Cookie 查 B 的 uid 时**无该字段** | 私有状态（非公开配额） |
| vs 未读私信会话数 | main `newpm=1` 而未读会话 `0`；bot `newpm=0` 而初始未读会话 `2` | **不是未读私信数** |
| 读完全部未读后 | bot 未读会话 `3→0`（逐条 `act=read`），`newpm` 仍为 `1` | 非实时未读数，非未读会话标志 |
| vs 发起新私信配额 | `newpm=0`（bot）与 `newpm=1`（main）均 `act=new` **成功**；发起前后 `newpm` 不变 | **不是当日可发起标志/次数** |
| 收到新私信后 | main 向 bot 发新会话后，bot `newpm` 由 `0→1` | 与「有新私信到达」时间相关 |

**判定**：`newpm` 是 Discuz 系「是否有新私信」的 **0/1 提醒标志位**（命名 `new` pm 一致），置位时机与收到新私信相关；清零时机未确认（`act=read`/`act=list` 均不清零，可能需网页端特定动作或服务端定时任务）。**客户端不得把它当作「未读私信数」展示**。真正的未读私信数应取 `MessageApi.list` 中 `bit & 2` 的会话计数，或 `NoticeApi.status` 的数字键 `3`（`unreadPm`，实测 main=0/bot=2 与未读会话吻合，但该接口 9.8 节记有延迟同步问题，选取需再评估）。
**副作用备注**：本轮对两账号各发起 1 条新私信（会话 `5848174`/`5848173`，标题 `NGA-NEWPM-VERIFY-*`），并读取 bot 的 3 个未读会话使其变已读；测试会话残留未删除（`del_topic` 普通账号受限，见 `MessageApi.md#10`）。

---

## 9.20 货币单位、徽章字段与裸 JS 字面量响应（`[实测]` 2026-12-09，四账号，UA=`NGA_WP_JW`）

> 触发：NGA-WEB-VITE「用户中心-基本信息」的 `money` 原显示为「N 币」，且 `medal` 字段未渲染；另需实现「提醒消息」功能。账号：主 10000001、测试用户乙 10000003、bot 10000002、demo_mod 10000004。临时脚本置于 `NGA-WEB-VITE/.tmp/p1..p26`（不入仓）。

### 9.20.1 `ucp.info` 的 `money` 单位 = **铜币**（非 N 币）

官方 JS `commonui.calc_money`（`commonSpec.js`，GBK 解码）给出权威换算：**金币 = floor(铜/10000)、银币 = floor(铜/100) − 金币×100、铜币 = 余数**（100 铜 = 1 银，100 银 = 1 金）。官方 `ucp.js:206` 以该函数渲染 `money`。

| 账号 | `money` 原值 | 换算 |
|---|---|---|
| 10000001 | 82719 | 8 金币 27 银币 19 铜币 |
| 10000003 | 85778 | 8 金币 57 银币 78 铜币 |

**⚠️ 与「N 币」严格区分**：N 币是**道具商店计价单位**（`func=item` 的 `trade_bit&1` 分支，`userItem.js:227`），与 `ucp userinfo.money`（铜币）**不是同一货币**。前端把该字段标为「N 币」是错误标签，已修正为「货币」并按金/银/铜展示。

### 9.20.2 `ucp.info` 的 `medal` = **逗号分隔的徽章 sub_type ID 列表**

实测：主 `260`；测试用户乙 `362,234`；林恩_Lynnsky `423,260`（与 `read.php` 的 `__U[uid].medal` 一致）。**不是数字、不是数量**。徽章名称/图标须另查 `func=item&act=info`（`types=2,<subType>[,2,<subType>...]`，**成对逗号分隔**——奇数个报「参数错误」），返回 `data["0"]["2_<subType>"] = {name,dscp,icon,permission_buy_store}`，`icon` 为文件名（`260.gif`），实际路径 `img4.nga.cn/ngabbs/medal/<icon>`（徽章在 `medal/` 目录，非徽章道具在 `nga_classic/items/`）。

### 9.20.3 `func=item` 的 `__output=8` 为纯 JSON

`func=item&act=*` 三种输出形态实测（2026-12-09）：

| 形态 | 响应 | 可直接 `JSON.parse` |
|---|---|---|
| `__output=8` | 纯 JSON（`text/javascript; charset=GBK`） | ✅ |
| `__output=11` | `data` 为数组，元素带 `/*$js$*/` 前缀字符串 | ❌ |
| `raw=3` | HTML 包裹 `window.script_muti_get_var_store=...` | ❌（需解包） |

### 9.20.4 `noti get_all` 响应含**裸 JS 对象字面量**（键名无引号）

`__output=8` 返回 `{"data":{"0":{"0":[{ 9: 1796632090 ,0:1,1:10000004,...}]}}}`——**数组元素对象的键名无引号**，严格 `JSON.parse` 报 `Unexpected non-whitespace character`；而 `__output=11` 则是 `data` 数组内含 `/*$js$*/` 前缀字符串。**两种形态都不是合法 JSON**，客户端必须做兼容处理（web-vite 实现见 `src/api/http.ts` 的 `parseLooseJson`：先严格解析，失败则仅在「键位置」给裸标识符补引号，且跳过字符串字面量内部以免破坏含冒号的中文文案）。

分组结构：**`data["0"]` 的数字键是分组位**（对应官方 `notification.js` 的 `_BIT_REPLY=0` / `_BIT_MSG=1` / `_BIT_SYS=2`），同层另有 `unread` / `lasttime` 两个**非分组键**（遍历时须按「值为数组」过滤）。官方分栏还有一条易漏规则：私信组（1）中的类型 10/11/12 会并入 tab 0（`notification.js:238`）。

### 9.20.5 帖子礼物赠送闭环与 `0:15` 提醒

官方 JS「送礼物」按钮链路（`read.js` `commonui.atItemBuyUse` → `_ITEM.storeBuyAndUse(1, 5, subTypes, useArg, title)`）实测确认：

1. `func=item&act=store` 带 `type=5`、`sub_type=9,10,...,20`、`useArg=<tid>\t<pid>\t0` → 返回可售礼物条目（含 `itemInfo`）；
2. `func=item&act=buy_and_use` 带 `id=<商店条目ID>`、`arg=<tid>\t<pid>\t0` → 赠送成功（`{"data":{"0":"操作成功"}}`）；
3. **收礼方** `noti get_all` 的分组 `"0"` 立即出现 `0:15` 条目（`1`/`2`=赠送者 uid/名，`3`=收礼方 uid，`6`/`7`=tid/pid）。

**⚠️ 商店列表内条目并非全部可购**：同批 9 个条目中 `id=1352607`（红包）与 `id=79512`（祝福）报「暂停销售 等待补货」（两轮复核一致，服务端按条目维护在售状态），`id=79513`（祖传DNA）首次赠送成功。**⚠️ 同一帖不可重复赠送**：首次成功后再次对同一 tid/pid 赠送（即便换 `id`）报「你不能对此贴使用更多道具了」——两种错误须区分：前者是**商品未在售**，后者是**该帖已收过道具**。价格 `price` 单位为 1/1000 铜币（官方 `_get_price`=`floor(price/1000)`），`trade_bit&1` 表示以 N 币计价（与 9.20.1 的铜币 `money` 不同源）。

### 9.20.6 `view_privilege` HTML 的用户中心链接形态

权限页 HTML 中的版主/副版主名单是用户中心链接，href 为 **`/nuke.php?func=ucp&uid=<UID>`**（**不是** `__lib=ucp`、**不是** `__act=get`）。实测 fid=7 返回 13 条链接（`月弧`→`uid=553117` 等）。该形态与官方 JS `notification.js:79` 的 `_U` 模板一致。SPA 客户端渲染这段 HTML 时应拦截此类链接改为站内路由到 `/user/:uid`。

### 9.20.7 `forum_favor2` 收藏增删的输出形态

`__lib=forum_favor2&__act=forum_favor&action=add|del&fid=<FID>`：`__output=11`（不带 `raw`）返回 `{"data":["操作成功"],"time":<ts>}`，`__output=11&raw=3` 同形态，`__output=8` 返回 `{"data":{"0":"操作成功"},"time":<ts>}`——**三种形态均有效**。实测连续 3 轮 add→del 闭环，收藏列表每次都正确增删（主账号 fid=7 可反复收藏/取消）。**注意**：列表读取（`action=get`）与写操作在同一秒内连续调用时，写操作的响应 `time` 可能与前一次相同——**判断成败应以响应文案与随后的列表复查为准，不能只看时间戳**。

---

## 9.21 提醒消息的未读语义、回复定位与赞通知聚合（`[实测]` 2026-12-09，四账号，UA=`NGA_WP_JW`）

> 触发：NGA-WEB-VITE 提醒消息功能迭代——后台轮询 + 本地未读 + 抽屉呈现 + 回复跳转 + type 17 文案修正。账号：主 10000001、测试用户乙 10000003、bot 10000002、demo_mod 10000004。

### 9.21.1 服务端未读不可用，`time_limit` 无增量过滤

- `noti get_all` **拉取即已读**：响应里的 `unread` 拉完即归零、`lasttime` 同步刷新为当前时间戳。
- **`time_limit=lastgettime` 与 `time_limit=1` 返回完全相同的条目集合**（实测各账号均为 `0:3 + 1:15 + 2:1`），**服务端并未按 lastgettime 过滤**——官方 JS 用该参数区分「自动弹窗 vs 主动打开」，但服务端行为是全量返回。
- **判定**：客户端**不能**依赖服务端未读数或 `time_limit` 做增量；「未读」必须由客户端用**已读 key 集合与服务端条目做差集**得出（key 需稳定：服务端条目无 id，须用 `bit+type+time+tid+pid+fromUid` 组合）。

### 9.21.2 type 17 的真实语义 = 「累积又获得了 10 个赞」

官方文案「获得了支持或反对」具误导性。**服务端每累计满 10 个赞才推一条 type 17**（写操作闭环实测）：

| 楼层 | 赞数 `score` 前 → 后 | type 17 通知 |
|---|---|---|
| `pid=884136912` | 9 → 10 | ✅ 新增 1 条 |
| `pid=890303056` | 11 → 12 | ❌ 不新增 |

**客户端应呈现为「（累积又）获得了 10 个赞」。**

### 9.21.3 回复类条目的 pid 归属（逐个 pid 核对作者确认）

| 类型 | `7`（`_ABOUT_ID_2`） | `8`（`_ABOUT_ID_3`） |
|---|---|---|
| `1` 回复主题 | **对方**的回复楼层 | — |
| `2` 回复楼层 | **对方**的回复楼层 | **我**的被回复楼层 |
| `15`/`17` | **我**被评价/被赞的楼层 | — |
样本：type 2 条目 `{"0":2,"1":67285828,"2":"虚_幻","3":10000001,"6":48061168,"7":890243880,"8":890234408}` → `pid=890243880` 作者 67285828（对方），`pid=890234408` 作者 10000001（我）。**故「查看对方回复」用 `7`、「查看我的回复」用 `8`。**

### 9.21.3.1 type 17 的主楼 / 楼层判据：`field 7` 是否存在

`[权威]` 官方 JS `notification.js:67-74` 的 `_TYPE_UPVOTE` 模板**本身就分两套文案**，判据是 `field 7`（`_ABOUT_ID_2`）有无：

| 场景 | field 7 | field 10 | 官方文案 | 应呈现为 |
|---|---|---|---|---|
| **楼层**被赞 | 有（楼层 pid） | 该楼层所在页码 | 「你在主题 X 中的 Y 获得了支持或反对」 | 「你在主题《X》中的发言累积又获得了 10 个赞」 |
| **主楼**被赞 | 缺失 | `0` | 「你的主题 X 获得了支持或反对」 | 「你的主题《X》累积又获得了 10 个赞」 |

**⚠️ 主题未必是当前账号发的**：main 的两条 type 17 都指向 `tid=37938704`（作者 61051965 HetmesAskalana），main 只是该主题的**回复者**——故楼层场景**不能说「你的主题」**。

补充实测：`read.php` 中**主楼的 `pid=0`**（`tid=47928797` 首页首条 `pid=0 lou=0`），楼层才有真实 pid；`read.php?pid=X` 返回的 `lou` 是相对值（恒为 0），**不可作为楼层号使用**。`field 10` 是页码（实测 11301 对应该主题 226012 楼中的实际页码，二分定位一致）。

### 9.21.4 私信回复会即时产生新提醒

`__lib=message&__act=message&act=reply&mid=<MID>&content=<TEXT>`（bot → main 的既有会话 `mid=5848173`）返回 `{"data":{"0":"操作成功"}}`，**收礼/收信方 noti 立刻新增一条 type 11**（实测 type10/11 由 15 条增至 16 条）。可用于验证「后台轮询 → 新消息 → 未读数递增」链路。
**副作用备注**：该次操作在 main 的 `NGA-NEWPM-VERIFY-20261209` 会话中留下 1 条测试私信（会话 `posts` 由 1 增至 2），会话未删除（`del_topic` 普通账号受限，见 `MessageApi.md#10`）。

---

## 9.22 官方主题配色体系（`[实测]` 2026-12-09，四账号）

> 触发：NGA-WEB-VITE 增加 UI 主题选择功能（用官方配色，默认绿色款）。

### 9.22.1 主题表与「绿色款」的对应

官方「界面色调」共 4 档（`common.js` 设置面板），色板由服务端随页面注入的 `__STYLE` 表指定：

| 档位 | 官方标签 | 样式 CSS | 色板 JS | `border0`（主色） | `bg0`（底色） |
|---|---|---|---|---|---|
| 0 | 默认 | `css_default.css` | `js_color.js` | `#591804` | `#fffcee`（米黄） |
| 1 | 青 | `css_default1.css` | `js_color1.js` | `#274349` | `#f5faf9`（**淡绿**） |
| 2 | 紫 | `css_default2.css` | `js_color2.js` | `#4a2731` | `#f9f3f4`（淡紫） |
| 3 | 黑 | `css_default3.css` | `js_color3.js` | `#ba9d95` | `#1a1a1a`（暗底） |

**「绿色款」= 官方第 1 档「青」**：`bg0:#f5faf9` 淡绿基调，是 **nga.178.com 域名下的默认配色**（社区俗称「绿色版」；`bbs.nga.cn` 默认仍是第 0 档黄色）。故**默认主题取第 1 档**。

### 9.22.2 取色板的方法

`__COLOR` 由服务端下发，**不在官方 JS 仓库内**，需从页面注入处取：

1. 取任意页面的 `<script>` 段 → 得 `__IMG_STYLE`（实测 `http://img4.nga.cn/ngabbs/nga_classic`）与 `__STYLE` 表（含各档 CSS/JS 文件名）；
2. `GET <__IMG_STYLE>/js_color*.js` → 内容为 `var __COLOR={ bg0:'#…', border0:'#…', … }`（每套 60–63 个 token）。

**⚠️ 转发端点（`47.120.45.174:9081`）只代理 bbs 域，不代理 img4 静态资源**；但 `img4.nga.cn` 在部分网络环境可直连（本次实测可达）。

### 9.22.3 黑色档的语义反转（换肤关键）

前三套是**浅底深字**，黑色档是**暗底浅字**：`gbg*` 在前三套为深色渐变（`#27231c`→`#dfd6cb`），黑色档变为浅色渐变（`#bfbfbf`→`#404040`）；`inverttxt*` 同理。**客户端换肤必须按「主底色 + 主文本」成对映射**，不能把一套 token 原样套到所有档位。

### 9.22.4 客户端实现约定

- 结构变量（`--nga-bg0`/`--nga-txt0`/`--el-color-primary` 等）由原始色板**派生**，不直接写死；
- 各档原始色值放在 `[data-theme='<key>']` 作用域，切换只需改 `<html data-theme>`；
- 选择持久化在 localStorage，跨标签页用 `storage` 事件同步；
- Element Plus 的 `--el-*` 变量需随主题一并覆盖（否则按钮/表格仍是默认蓝）。

**参考实现**：`NGA-WEB-VITE/src/styles/themes.ts`（色板常量）、`src/styles/theme.css`（变量作用域）、`src/stores/theme.ts`（选择与持久化）、`src/components/ThemeSwitcher.vue`（选择器）。

## 9.23 合集定位契约与合集条目字段形态（`[实测]` 2026-12-09，四账号，UA=`NGA_WP_JW`）

> 起因：客户端「收藏版面」「全部版面」页点击版面卡片无反应。根因是**合集 id 被当作 fid 传给 thread.php**。
> 本节记录三处互相印证的契约：请求参数、条目字段形态、官方 JS 依据。

### 9.23.1 合集必须用独立的 `stid=` 参数定位

实测矩阵（`thread.php`，账号 uid=10000001，合集 stid=35925536）：

| 请求形态 | 结果 |
|---|---|
| `thread.php?fid=7` | ✅ 200，`__F.name` = 「艾泽拉斯议事厅 - Hall of Azeroth」 |
| `thread.php?stid=35925536` | ✅ 200，`__F.name` = 「游戏专版/合集」 |
| `thread.php?fid=t35925536` | ❌ `{"0":"2048:参数错误 (fid)"}` |
| `thread.php?fid=35925536` | ❌ `{"0":"56:版面ID35925536不存在"}` |
| `thread.php?fid=414&stid=35925536` | ✅ 200，但 `__F.name` = 「游戏综合讨论」（= 父版面，**stid 被 fid 覆盖**） |

**结论**：`t` 前缀不是服务端契约（是客户端侧的历史约定）；合集 id 塞进 `fid=` 会得到「版面ID不存在」——
用户感知是「点了没反应」而非报错。

官方 JS 依据（`common.js:5835`）：
```js
f.herf = (f[4]&16) ? "/thread.php?stid="+f[0] : commonui.domainSelect(f[0])+"/thread.php?fid="+f[0]+"&ff="+ff
```

> **客户端实现要点**：合集入口（收藏版面 / 全部版面 / 版面搜索 / 子版面弹窗）必须单独走 `stid` 通道；
> 不得把 stid 当 fid 传。详见 `TopicListApi.md` §4.1。

### 9.23.2 `get_all_forums` 的合集条目：无 `bit`、`fid` 是父版面

实测 `nuke.php?__lib=nga_index&__act=get_all_forums&__output=11`（678 条，其中 284 条合集）：

| 条目类型 | 实测字段 | 说明 |
|---|---|---|
| 普通版面 | `{fid, name, info, nameS, bit}` | `bit` 实测取值 1/8/9 |
| **合集** | `{fid, name, stid}` | ⚠️ **`fid` 是父版面 id**（如 414）、**`stid` 才是合集 id**、**不带 `bit` 字段** |

另实测存在**只有 `stid` 没有 `fid`** 的合集条目（如 `{stid:29182350, name:"评测/安利"}`）。

**`bit & 16` 判定合集不成立**：284 条合集条目的 `bit` 全部缺失，`bit&16` 恒为 0。
官方 JS 的 `f[4]&16`（`common.js:5835`）作用于 `__ALL_FORUM_DATA` 内部**数组**形态的下标 4，
与本接口的 `bit` **对象字段**不是同一形态，不能混用。

> **客户端实现要点**：合集判据统一为 **`stid` 字段存在**；解析时不得因 `fid` 缺失而丢弃条目
> （否则静默丢失合集）。详见 `ResourceApi.md` §1.1。

### 9.23.3 `forum_favor2` 的合集收藏条目：`fid` 缺失

实测（bot 账号 uid=10000002）`action=add&stid=35925536` → `action=get` 读回：

| 条目类型 | 实测字段 |
|---|---|
| 普通版面 | `{id, fid, name, info}` |
| **合集** | `{id, stid, name}` — ⚠️ **`fid` 与 `info` 均缺失**，`id`=合集 id，`stid`=合集 id |

官方 JS 对合集条目的解读同款（`common.js:8303-8306`）：
```js
if(y.fid) z={fid:y.fid, stid:0, name:y.name, lock:2}
else if(y.id!=y.fid) z={fid:0, stid:y.id, name:y.name, lock:2}
```

> **客户端实现要点**：收藏项的「是否已收藏」判定要**分别比对 `fid` 与 `stid`**；
> 合集条目 `String(f.fid)` 会得到 `"undefined"`，直接参与等值比较会误命中。

## 9.24 客户端「清空提醒消息」的两段式语义：只清本地 / 清空远程（2026-12-09）

> 触发：NGA-WEB-VITE 新增「设置 → 行为」分区，其第一个设置项为「清空提醒消息方式」
> （默认**只清本地**）。本节记录该功能**依赖的接口契约与字段语义**（不新增接口）。

### 9.24.1 本地清空 = 条目时间戳（field 9）水位过滤

服务端 `noti get_all` **恒返回全量**（`time_limit=lastgettime` 与 `1` 集合相同，
`lasttime` 每次刷新；见 `NoticeApi.md` §1 与 9.21 节），**没有任何"只保留新消息"的
服务端能力**。因此「只清本地」只能由客户端承担，做法是**时间戳水位（watermark）过滤**：

| 环节 | 契约依据 |
|---|---|
| 水位取值 | 条目 field `9`（`_TIME`）= **unix 秒时间戳**（实测样例 `1796632090`）；`noticeKey` 与已读权重同样取该字段 |
| 水位记录 | 清空瞬间，**当前已有消息的最大时间戳**（`max(item.time)`） |
| 过滤规则 | 后续每次拉取后，丢弃 `time <= 水位` 的条目（`time > 水位` 才展示） |
| 有效性 | 服务端时间戳单调递增，故新消息 `time > 水位` 必然成立；旧消息 `time <= 水位` 被永久滤除 |
| 空列表边界 | 当前无消息可清时**水位保持原值**（不得归零，否则旧消息会重新冒出） |

> ⚠️ **服务端不提供"删除单条/全部提醒"的只读语义**：`noti del` 是**不可逆写操作**
> （`NoticeApi.md` §3，维持 **P3 不测**），故客户端默认不调用它。

### 9.24.2 「清空远程」= 本地清空 + `noti del`

选择「清空远程」时，客户端在**本地清空（9.24.1）** 之上额外发起
`POST /nuke.php?__lib=noti&__act=del`（客户端实现走 `__output=8`）。
**该接口的成功响应形态与副作用仍未实测**（P3），客户端只按"发请求 + 报错透传"处理，
**不以响应内容判定服务端是否真的清空**。

### 9.24.3 客户端实现要点

- 设置项持久化在 `localStorage`（`nga-web-vite:settings`），默认 `noticeClearMode='local'`；
- 水位按账号隔离持久化（`nga-web-vite:notices-cleared:<uid>`），随账号删除一并清除；
- **水位过滤发生在展示层**（`items` computed），因此**未读数、角标、分组计数同步生效**；
- 跨标签页通过 `storage` 事件同步水位与设置（其他标签页清空后本页立即一致）；
- 参考实现：`NGA-WEB-VITE/src/stores/settings.ts`、`src/stores/notices.ts`
  （`clearLocal` / `clearRemote`）、`src/components/NoticesDrawer.vue`。


---

## 9.25 权限页用户中心链接的站内化与错误状态码修正（`[实测]` 2026-12-09，UA=`NGA_WP_JW`）

> 触发：NGA-WEB-VITE「权限信息」弹窗里的用户中心链接需跳转到本项目内用户中心页。
> 账号：主 10000001。临时脚本置于 `NGA-WEB-VITE/.tmp/priv-*.mjs`（不入仓）。

### 9.25.1 权限页用户中心链接形态复测（10 个版面）

权限页 HTML（`view_privilege`）中的 href **只有一种形态**：`/nuke.php?func=ucp&uid=<UID>`。
扫描 fid = `7`/`463`/`321`/`-61285727`/`2`/`-10000004`/`857`/`5`/`1031`/`-1` 共 10 个版面：

| fid | 链接条数 | 形态 |
|---|---:|---|
| `7` | 13 | `/nuke.php?func=ucp&uid=<UID>` |
| `463` | 7 | 同上 |
| `321` | 6 | 同上 |
| `-61285727` | 2 | 同上 |
| `2`/`-10000004`/`857`/`5` | 0 | 无版主名单，故无链接 |

补充三点此前未记录的细节：

1. **href 用单引号**：`href='/nuke.php?func=ucp&uid=553117'`，**不带** `target="_blank"`
   （与官方 JS `notification.js:79` 的 `_U` 模板不同——那一处带 `target` 与 `class="b"`）。
   客户端做字符串/DOM 改写须兼容单引号。
2. **不下发 `username` 形态**：`func=ucp&username=<NAME>`（官方 JS `bbscode.js:842` 的 `[@名字]`）
   只出现在帖子正文，权限页的版主/副版主一律给 uid。
3. **`ucp get` 可按 username 反查 uid**：`__lib=ucp&__act=get&username=<URL编码用户名>`
   返回该用户对象且 `uid` 正确（实测 `username=月弧` → `uid=553117`），`__output=11`/`8` 均有效。
   ⚠️ 返回的 `username` 字段被服务端**匿名化**为 `UID<uid>`（`"UID553117"`），
   故该途径只能用于取 uid，不能用于回显用户名。

### 9.25.2 客户端改写方式：改 href，而非只拦点击

SPA 内渲染这段 HTML 时，若只做「点击拦截」，链接的 href 仍是站外地址，则
「复制链接地址 / 在新标签页打开 / 右键→在新标签页打开」拿到的仍是 `nuke.php` 地址，
且中键/修饰键点击会整页跳到 bbs.nga.cn。

**正确做法**：渲染前把这类 `<a>` 的 href **改写为站内路由** `/user/:uid`，
再用事件委托把普通左键交给 vue-router（无整页刷新），带修饰键的点击交还浏览器
（此时地址已是站内地址，行为符合预期）。参考实现：
`NGA-WEB-VITE/src/utils/userLinks.ts`（`ucpUidOf` / `rewriteUserCenterLinks`）
与 `src/components/PrivilegeDialog.vue`。

判定用户中心链接时必须要求 **`func=ucp`**：同族的 `__lib=ucp&__act=get` 是 **API 形态**
（不是页面链接），不能误判为用户中心页。

### 9.25.3 错误形态修正：版面不存在是 **HTTP 404**（非 200）

`view_privilege` 的错误状态码此前记为 200，本轮实测为：

| 情形 | HTTP 状态 | 响应体（`__output=11`） |
|---|---:|---|
| fid 不存在（如 `999999999`/`1031`/`-1`） | **404** | `{"error":["56:版面ID<fid>不存在",null,null],"data":{"__MESSAGE":[56,"版面ID<fid>不存在",null,404]},"time":<ts>}` |
| fid 不存在（`__output=8`） | **404** | `{"error":{"0":"56:版面ID<fid>不存在","1":"","2":""},...,"encode":"gbk",...}` |
| **缺 `fid` 参数** | **200** | `{"error":["参数错误"],"time":<ts>}` |
| 缺 `fid`（`__output=8`） | **200** | `{"error":{"0":"参数错误"},"time":<ts>}` |
| 正常 fid | 200 | `{"data":["<HTML>"],"time":<ts>}` |

**客户端要点**：**不可依赖 HTTP 状态码区分两类错误**——「缺参数」是 200 +「参数错误」，
「版面不存在」是 404 +「56:版面ID\<fid\>不存在」；两者真正的错误文案都在响应体的
`error[0]`（数组形态）或 `error.0`（对象形态）里。NGA-WEB-VITE 的 `parseEnvelope`
已按响应体取文案，故错误提示仍正确。详见 `TopicListApi.md` §7 与 `implementation-differences.md` T6。

> 附带实测（与本次改动无关，但为免误记）：连续高频请求 `view_privilege` 会触发
> **HTTP 410 +「56:服务器忙,请稍后刷新」**（响应体 `error[0]`），冷却后恢复。
> 该限流是请求频率触发，与 fid 是否存在无关。

## 9.26 多账号的标签页作用域与默认账号（客户端实现约定，2026-12-09）

> 本节记录**客户端侧**的账号作用域约定（不涉及 NGA 服务端契约，服务端始终只认
> 请求携带的那一套 Cookie）。适用实现：`NGA-WEB-VITE`。

### 9.26.1 账号状态按作用域分三层

同一浏览器需要「不同标签页用不同账号」，故账号相关状态不能只存一份。按**作用域**拆分：

| 数据 | 存储 | 作用域 | 键名 |
|---|---|---|---|
| 账号凭据列表（uid/uname/cid） | `localStorage` | 跨标签页**共享** | `nga-web-vite:accounts` |
| 默认账号 uid | `localStorage` | 跨标签页**共享** | `nga-web-vite:default-uid` |
| 本标签页显式选择的账号 uid | **`sessionStorage`** | **按标签页隔离** | `nga-web-vite:active-uid` |

**生效账号解析顺序**：本标签页显式选择 → 默认账号 → 账号列表首个。

- `sessionStorage` 按「源 + 顶层浏览上下文（标签页）」分区，故不同标签页可各自绑定
  不同账号而互不干扰；标签页内刷新后仍然保持（`localStorage` 则会被其他标签页串改）。
- 「默认账号」只作用于**尚未在本标签页手动切换过**的标签页；手动切换过的标签页
  继续使用自己的显式选择，直到用户「恢复跟随默认账号」。

**客户端要点**：切号**只写 `sessionStorage`**，不得写 `localStorage` 的活跃账号键——
否则会退化成「全局单账号」，切号时其他标签页被串改。

### 9.26.2 旧版全局活跃账号键的迁移

旧实现把「全局活跃账号」存在 `localStorage` 的同名键 `nga-web-vite:active-uid`。
新语义下该键改为 `sessionStorage`（本标签页账号），故**首次加载需迁移一次**：

把旧键的值搬进 `sessionStorage` 并删除 `localStorage` 旧键。

> ⚠️ 必须删除旧键：否则新开的标签页会从 `localStorage` 捡起旧账号，绕过「默认账号」。
> 多个标签页同时打开时，先到先迁（读到即删），其余标签页走「默认账号」。

### 9.26.3 路由跳转不得造成账号切换

**账号与路由解耦**：生效账号**不参与路由解析**，路由参数不参与账号解析。
特别是 `/user/:uid` 的 `uid` 是「**正在查看的用户**」，而请求用的 Cookie 来自
**生效账号**——访问他人主页**不会**切换生效账号。二者必须分开看待。

**客户端要点**（参考实现 `NGA-WEB-VITE/src/stores/accounts.ts` + `src/router/index.ts`）：

- 账号切换 API 需区分**来源**：用户手势（`'user'`）放行；程序化调用（`'auto'`）在
  **路由跳转期间一律拒绝**——从源头杜绝「点个链接就换号」并用错账号发请求；
- 跳转窗口用**布尔**标记而非深度计数：vue-router 重定向时 `beforeEach` 可能触发多次
  而 `afterEach` 只触发一次，计数会错位；
- 导航**抛错**时 `afterEach` 不触发（走 `triggerError`），须额外用 `onError` 关闭窗口，
  否则窗口永久打开、程序化切换一直被拒；
- 兜底：跳转结束后比对绑定快照，若绑定被非用户手势改动则回滚。

### 9.26.4 跨标签页的数据清理

凭据列表与默认账号在 `localStorage`，故**任一标签页删除账号，其他标签页需同步清理**
该账号的本地数据（提醒已读记录、收藏缓存等），否则账号被重新导入时会读回旧的
已读标记。清理以「账号列表中已消失的 uid」为判据。
---

## 9.27 服务端文本字段的 HTML 实体转义与客户端反转义（`[实测]` 2026-12-09，UA=`NGA_WP_JW`）

> 触发：NGA-WEB-VITE 主题列表标题出现 `&#39;` / `&amp;` 字面量（用户报 `fid=-61285727` 可见）。
> 探针与快照：`NGA-WEB-VITE/.tmp/e1..e7`（不入仓）。

### 9.27.1 现象与实测分布

服务端对 `thread.php` 列表行的**文本字段做 HTML 实体转义**后下发，客户端原样渲染即出现
`&amp;` `&#39;` `&lt;` `&quot;` 字面量。

广扫实测（153 个版面/合集，`__output=8` + GB18030 解码，账号 10000001）：

| 字段 | 命中 | 样例 |
|---|---|---|
| `__T[].subject`（标题） | **59** | `蓝贴&amp;内容更新专区`、`[新瓜] 鸣潮入阵，TGA 2026&#39;玩家之声奖&#39;第三轮提名名单` |
| `__T[].parent[2]`（合集名） | **9** | `蓝贴&amp;内容更新专区` |
| `__T[].author` / `lastposter` | 0（本轮未命中） | — |
| `__F.name` / `__F.set_topic_subject` | 0（本轮未命中） | — |

出现的实体形态：`&amp;` `&#39;` `&lt;` `&gt;` `&quot;` `&nbsp;`，以及**二次转义**
`&amp;#8203;`（原文本含零宽空格 U+200B，服务端先转义为 `&#8203;` 再转义 `&`）。

**注意**：`author` / `lastposter` / `__F.name` 本轮未命中，但同属服务端文本字段、
同一转义通道，不排除后续出现；客户端应统一按文本字段处理，不按字段名挑拣。

### 9.27.2 官方 JS 为何「看不出问题」

官方 `common.js:7509` 用 `$('/a',...)._.add(T.subject)` 渲染标题，而 `lib.js:513` 的
`add()` 对字符串走 `document.createTextNode(a[i].toString())`——**不解析 HTML 实体**。
但官方列表页本身是服务端直出 HTML（浏览器解析实体），JSON 路径仅用于局部刷新，
故官方网页端观感正常。**官方 JS 未提供客户端反转义的事实，不能据此判定"服务端不下发实体"。**

### 9.27.3 反转义语义（两遍）

两处参考实现语义等价，且均为**两段式**：

| 参考实现 | 组成 |
|---|---|
| Kotlin `StrUtils.decode`（`utils/StrUtils.kt:50`） | `unescapeHtml4`（HTML4 实体集）→ `decodeUnicode`（`&#(\d+);` 十进制） |
| 前端 ts-nga-local `decode`（`src/network/utils/StrUtils.ts:52`） | `unEscape`（DOM `innerHTML`，HTML5 实体集）→ `decodeUnicode`（`&#(\d+);` 十进制） |

**第二遍不是多余的**：`&amp;#8203;` 一遍解码只能得到字面量 `&#8203;`，
两遍才能还原为真正的零宽空格 U+200B。故客户端须做「命名+数字实体 → 数字实体」两遍解码。

**客户端实现要点**（参考实现 `NGA-WEB-VITE/src/utils/html.ts` + `src/api/topicList.ts`）：

- 解码放在**数据层**（行归一函数 `normalizeTopicRows`），而非模板层——标题之外，
  合集名、版面名、jdata 名等派生展示同样受影响，数据层一次处理可覆盖全部消费方；
- 反转义后**必须仍以文本方式渲染**（Vue 模板插值天然转义），不得改用 `v-html`，
  否则 `<` `&` 会变成真实标签引入 XSS；
- 只做**单次**实体解码，不递归处理；非法码点（`&#0;`、代理区 `&#xD800;`）原样保留；
- 未知命名实体原样保留（不吞、不报错）。

### 9.27.4 与既有结论的关系

本节与 9.18（GB18030 解码策略）**正交**：9.18 解决字节层编码，9.27 解决字符层实体转义，
两者都要做，顺序为「先按 charset 解码字节 → 再反转义实体」。

### 9.26.5 账号下拉的展开方式：hover，不绑定跳转

账号切换器下拉用 **hover 展开**（Element Plus `el-dropdown` 的 `trigger="hover"`，
亦是该组件的默认值），**不用点击展开**。

**起因**：原实现是 `trigger="click"`，而触发器上同时挂着「进入我的用户中心」的
`@click`。于是「展开账号列表」与「跳用户中心」被**强制绑定**——想看一眼账号列表，
就必须先跳走。

**客户端要点**（参考实现 `NGA-WEB-VITE/src/components/AccountSwitcher.vue`）：

- 展开下拉靠 **hover**，故「展开」不再是点击的副作用，点击可专用于「进入用户中心」；
- 触发器点击时**显式收起面板**（`el-dropdown` 实例的 `handleClose()`）——hover 状态下
  面板会留在新页面上；
- 下拉内容 `teleported`（挂到 `body`），故点击菜单项**不冒泡**到触发器，不会误跳转；
  菜单项内的 ⭐/🗑 图标另需 `@click.stop` 阻断冒泡与「切换账号」命令；
- `enterable` 默认 `true`，鼠标移入面板不会关闭面板，可从容点选；
- 面板底部放一行**只读作用域说明**（`disabled` 的 `el-dropdown-item`），
  说明「切换仅作用于当前标签页」——原触发器的 `title` 提示在 hover 展开时会与面板重叠。

---

## 9.28 主题/回复搜索的 content 位义与合集范围限制（`[实测]` 2026-12-09，UA=`NGA_WP_JW`）

> 触发：NGA-WEB-VITE 新增主题/回复搜索功能，需确认官方 `content` 位标志与合集作为搜索范围的实际行为。
> 账号 uid=10000001；合集 `stid=35925536`（游戏专版/合集）；关键词取合集内主题标题片段「独立游」；`__output=8`。
> 临时探针置于 `NGA-WEB-VITE/.tmp/probe-collection-*.mjs`（已删除，不入仓）。

### 9.28.1 content 位标志（官方口径）

`commonSpec.js:1204-1249` 的 `sop` 累加与 Kotlin `SearchContent` 对齐如下：

| 位 | 含义 | 官方按钮 / 分支 |
|---:|---|---|
| `1` | 主楼正文检索 | `stc` 分支，`sop \|= 1`；Kotlin `TOPIC_CONTENT(1)` |
| `4` | 主题标题检索 | `st` / `stc` 分支非回复路径 `sop \|= 4` |
| `8` | 回复正文检索 | `sr` 分支 `sop \|= 8`；Kotlin `REPLY_CONTENT(8)` |
| `32` | 仅精华 | `re` 复选框同时传 `recommend=1` 且 `sop \|= 32` |

三个官方按钮实际值：**标题 `4`**、**标题+正文 `1|4=5`**、**回复 `8`**；合集精华区 `content=36`（`32|4`）与之自洽。
实测同一关键词下 `content=1` 与 `content=5` 返回 tid 完全一致，`content=4` 返回更少（仅标题命中），
`content=8` 返回行带 `__P`（回复摘要）。

### 9.28.2 合集作为搜索范围的限制

| 请求 | 结果 |
|---|---|
| `stid=<STID>&key=&content=5` | ✅ `__ROWS=716`，行 `fid`=541、`parent[2]`=合集名 |
| `fid=<FID>&key=&content=5`（父版面） | ✅ `__ROWS=772`，`parent[2]` 含多个合集名 → 合集范围是**子集** |
| `fid=<STID>&key=&content=5` | ✅ 返回与 `stid=<STID>` 完全一致的 tid；但**无 `key` 的纯列表仍报 56** |
| `stid=<STID>&fid=<FID>&key=&content=5` | ⚠️ `__ROWS=772`，与仅传 `fid` 一致 → **`stid` 被静默忽略** |
| `fid=<FID>,<STID>&key=&content=5` | ⚠️ 同上，`stid` 被忽略 |
| `fid=<STID>,<FID>` / `fid=<STID>,<STID2>` | ❌ `56:版面ID<STID>不存在`（合集 id 排首位） |
| 仅 `key=&content=5`（无范围） | ✅ 全站 `__ROWS=10524`，行无 `parent` |

**限制归纳**：

1. 合集只能作为**单个、独占**的搜索范围，必须走独立 `stid=`；
2. 不可与 `fid` 混用——同时出现时 `stid` 静默失效，用户会误以为在合集内搜索；
3. 合集 id 不能塞进 `fid` 列表（首位报错、非首位静默忽略）；
4. 合集搜索只返回该合集内的主题（子集），且无匹配时返回 `2048:没有符合条件的结果` 错误而非空列表；
5. 回复搜索与精华限定在合集下均可用：`content=8` → `__ROWS=26` 且每行带 `__P`；`content=36` → `__ROWS=9`。

> **客户端要点**：范围二选一——多选 `fid`（≤5）**或**单选 `stid`，二者互斥；
> 实现见 `NGA-WEB-VITE/src/api/search.ts`。本实测只修正「搜索上下文」的结论，
> §9.23 关于**纯列表**必须用独立 `stid=` 的结论不变。

### 9.28.3 搜索无结果是 HTTP 410 + 业务错误，不是空列表

六种范围形态（普通版面 `content=4/5/8`、合集 `content=4/8`、无范围）用不可能命中的关键词实测，
响应完全一致：

| 项 | 值 |
|---|---|
| HTTP 状态 | **410** |
| `error`（`__output=8` 对象形态） | `{"0":"2048:没有符合条件的结果","1":"","2":""}` |
| `data.__MESSAGE` | `{"0":2048,"1":"没有符合条件的结果","2":"","3":410}` |
| `data.__ROWS` | `null`；`__T` 为空；**无 `__F`** |

**客户端要点**：

1. 非 2xx **不能提前抛「HTTP 410」丢弃响应体**——NGA 把业务错误放在 4xx 响应体内；
   先解析，再由 `parseEnvelope` 取官方文案。
2. `__output=8` 的 `error` 对象**没有 `__MESSAGE` 字段**，必须读 `error.0`
   （`2048:没有符合条件的结果`，带错误码）；`data.__MESSAGE.1` 是不带码的同一文案。
   直接 `JSON.stringify(error)` 会把整个对象当作错误文案展示，属于错误行为。
3. 无错误体的非 2xx 响应才回退到 `HTTP <status>` 文案；非 JSON 响应同理。
4. 实现见 `NGA-WEB-VITE/src/api/http.ts`（`rawRequest` 的 `hasErrorPayload` +
   `parseEnvelope` 的 `error.0` 分支）。与 9.25.3「不可依赖状态码区分错误」一致。

### 9.29 合集列表 `__F` 的父版面语义（`[实测]` 2026-12-09）

`thread.php?stid=<STID>` 的 `__F.fid` / `__F.name` 为**父版面** id/名，
`__F.set_topic_subject` / `__F.set_topic_tid` 才是**合集**名/id；普通版面列表的 `__F.name` 则是版面名。
实测 stid=35925536 → `541 / 游戏专版/合集 / 独立游戏`，stid=39827852 → `781 / 合集事务 / 考研讨论`，
与官方 HTML 导航（版面 → 合集）一致。详见 `TopicListApi.md` §4.2；
客户端需要「版面 + 合集」两级面包屑时按此取值，实现见 `NGA-WEB-VITE/src/views/TopicListView.vue`。


### 9.30 正文表情 BBCode 形态与官方映射表（`[实测]` 2026-12-09）

正文（`read.php` `__R[].content`、thread 搜索摘要等）中的表情以**分组命名**形态为主，如 `[s:a2:干杯]`、`[s:a2:干杯2]`；默认分组为 `[s::<key>]`（如 `[s::1]`）。**不是**旧数字 `em<N>.png` 形态——客户端渲染不能按 `[s:N]` 拼 `post/smile/emN.png`。

- **code → 图片 URL 映射表**由官方 `bbscode.js` 表驱动；提取版：`NGA-BBSCODE-SMILES/data/groups.json`（`scripts/parse_smiles.py` 生成，GitHub Actions 随上游 `bbscode.js` 变更同步）。字段：`code`（编辑器输出的完整 UBB）、`url`（基址硬编码 `https://img4.nga.cn/ngabbs/...`）、`note`。
- 图片域：`img4.nga.cn/ngabbs/post/smile/<file>`（站内代理形态 `/static/res/ngabbs/post/smile/<file>`）。
- web-vite 实现：`src/utils/smiles.ts` 查 `smiles-data.ts`（映射快照）→ `/static/res/` 代理；未命中的新表情降级为占位文本。

### 9.31 楼层定位一律走 `to=1`，不信任自带的 `page`（`[实测]` 2026-12-09）

BBCode `[pid=<pid>,<tid>,<page>]`、提醒消息条目（`nuke.php?__lib=noti` 的 `_ABOUT_ID_4` 等）里出现的页码都是**生成链接时的页码快照**，楼层增删后即失效；服务端 `read.php?pid=<pid>&to=1` 才是权威定位（302 → `location: /read.php?tid=<TID>&page=<N>#pid<PID>Anchor`，中转链路转成 200 JSON，见 9.30 与 `TopicReadApi.md` §7）。

- `[实测]` `?pid=748810782`（快照 `page=3034`）→ `page=3034#P748810782`；`?pid=719419482` → `page=1#P719419482`。
- web-vite 结论：`BbsCodeRender` 的 `[pid]` 分支、`utils/ngaLink.ts` 的 `read.php?pid` 分支、`NoticesDrawer` 的楼层跳转**全部只传 `pid`**，由详情页 `fetchReplyLocation` 换算真实页码后 `router.replace` 成 `?page=<N>#P<pid>`。

### 9.32 账号状态位（`__U[uid].bit` / `bit_data`）的判定顺序（`[实测]` 2026-12-09）

`bit_data` 与 `nuke.php?__lib=ucp&__act=get` 返回的 `bit` 完全一致（uid 64830256 → 38806016、62576158 → 173289989），位语义按 ts-nga-local `AccountStatus`：位 24=已注销、22=NUKED、22|23=锁定(注)、21|23=锁定(广)、23=锁定(安)、21|22=锁定(安)、20=已激活、29=关联。

- **判定顺序**：位 24 优先 → 再对 `0xE00000`（位 21/22/23）做**精确组合**匹配。参考实现 `buildAccountStatus` 用 `find((it & bitData) === it)` 顺序匹配，`NUKE(1<<22)` 在 `LOCK(22|23)` 之前命中，会把「锁定(注)」误判为 NUKED，客户端不照搬。
- web-vite 实现：`src/utils/accountStatus.ts`（楼层徽章）与 `src/api/user.ts: accountStatusOf`（用户中心）同序，两处文案一致。详见 `implementation-differences.md` A7。

### 9.33 收藏夹：`__output` 形态差异与 `thread.php?favor` 的列表结构（`[实测]` 2026-12-10，UA=`NGA_WP_JW`，经 `/api-1` 转发端点只读）

web-vite 实现收藏夹管理页（`/favor-topics`）时补测的读取形态，写入侧沿用 FavorApi 9.4/9.8/9.9 既有结论，未新增写请求。

| 项 | 结论 |
| --- | --- |
| `list_folder` 的 `__output` | `11` → `application/json;charset=UTF-8`，`{"data":[[{id,type,name,bytes,length,default}],0],"time":…}`，**`data[0]` 是数组**、`data[1]`=「更多夹」标志；`3` → `text/html;charset=GBK` 的 **`<html><script>window.script_muti_get_var_store=…</script></body></html>`**（官方 JS 在浏览器里执行脚本取值），不可直接 JSON 解析。**客户端一律用 `__output=11`** |
| `thread.php?favor=` 的 `__output` | `8` 可用：`Content-Type` 未声明、GB18030 直出，`{"data":{…},"encode":"GBK"}`；`__T` 为**对象键**形态、`__T__ROWS_PAGE`=35、`__R__ROWS_PAGE`=20、`__ROWS`=夹内收藏数（与 `list_folder.length` 一致）。结构与 TopicListApi #1 完全同构，客户端复用 `normalizeTopicRows` |
| 行内收藏标记 | `tpcurl` = `/read.php?tid=<tid>&fav=:F<HASH>`，`fav` 参数即「该主题已在本夹收藏」 |
| 受限收藏行 | 账号无权访问的主题返回 `denied:"1"` + `error:"帐号权限不足"`（`subject` 同文案、`authorid=0`、`postdate=0`），页面须渲染为不可点/不可勾选行 |
| 新建收藏夹 | 无独立接口：只有 `add` 传 `folder=-1` 时随收藏建夹（9.9），故 UI 的「新建」入口只能挂在「收藏主题」弹窗上 |

- web-vite 实现：`src/api/favor.ts`（读+写）、`src/stores/favorFolders.ts`（按 uid 缓存夹列表）、`src/views/FavorTopicsView.vue`（夹管理 + 夹内主题 + 批量移出）、`src/components/FavorTopicDialog.vue`（收藏主题/新建夹）。

### 9.34 BUFF 换脸头像：`__AVATAR_LIST` 与 `selectUserPortrait`（`[实测]` 2026-12-10，UA=`NGA_WP_JW`，经 `/api-1` 转发端点只读）

web-vite 实现「按 BUFF 修改头像」时补测/补读的细节。官方实现：`commonui.selectUserPortrait`（`common.js:3842-3874`）、buff 归一 `commonui.userInfo.setAll`（`common.js:4331-4379`）、换脸表 `__AVATAR_LIST`（`common.js:3905-3953`）、`__IMGPATH`（`bbscode.js:2`）。

| 项 | 结论 |
| --- | --- |
| buff 记录的两种紧凑形态（`transbuff`） | form B（存在下标 `6`）：`0=id,1=bid,2=from,3=to,4=start,5=end,6=v0,7=v1,8=name,9=extra`；form A（无 `6`）：`0=from,1=end,2=bid,3=v0,4=v1,5=id`。判别条件就是「有没有下标 6」 |
| 两种容器形态 | `read.php` 的 `__U[uid].buffs` **按 bid 分组**（`{"131":{"0":{…}}}`）；`ucp get` 的 `buffs` **扁平记录表**（`{"0":{…}}`）。判别：组的 `[0]` 是对象 → 分组 |
| 生效规则 | 丢弃 `end < now` 的过期记录；同 bid 取 `id` **最大**者（最近一次施加） |
| bid=131（换脸） | `v0` 为 `__AVATAR_LIST` 键（**47 项**：`1/4/7/11/12/15/17` + `19–46` + `47–58`，缺 `2/3/5/6/8/9/10/13/14/16/18`），头像替换为 `__IMGPATH/face/<file>`；`__IMGPATH`=`img4.ngacn.cc/ngabbs`，等价域 `img4.nga.cn`。实测 `/static/res/ngabbs/face/a_sheep_c.png` **200（22176B）**，直连 `https://img4.nga.cn/...` 在本机被 reset（仍需站内代理/失败回退）。未收录的 `v0` 不替换 |
| bid=111（隐藏头像） | 头像整体清空，**优先级高于 131**（官方先 131 后 111） |
| bid=131 的「小尾巴」（`append`） | `__AVATAR_LIST` 中仅 **4 项**带 `append`：`1→咩`（`a_sheep.png`）、`4→咕`（`a_sheep_b.png`）、`7→poi`（`a_sheep_c.png`）、`12→待机中`（`bronya1.png`）。官方 `commonui.getAvatarMagicInfo(buffs)`（`common.js:3955-3963`）返回 `{avatarBg, append}`，`read.js:668-675` 在**正文 element 末尾**追加 `' [color=silver]……'+append+'~[/color]'`，即银灰「……咩~」「……poi~」。尾巴与头像**互相独立**：同时带 111 时头像清空、尾巴照旧；楼中楼评论分支（`comment()`）无此逻辑，不追加 |
| bid=120（头像特效） | 官方为 canvas/CSS 动效（火焰/雨/老电视/圆环…，`__AVATAR_EFFECT_LIST` 26 项），web-vite **不还原动效**，`v1&1` 的「仅 VIP 可见」分支忽略 |
| v0=42 | `a_awak1.webp` 官方带 `func:avatarAwaken` 觉醒动画，web-vite 按静态图处理 |
| 实测样本 | `/topic/48058224`（20 楼、21 主题帖）：6 个账号带 `buffs.131.v0=7` → `a_sheep_c.png`（即「变 POI」），其余账号原头像；用户中心 `/user/39695801` 同款换脸 |

- web-vite 实现：`src/utils/buffAvatar.ts`（归一 + 换脸表 `FACE_AVATARS` + 尾巴表 `FACE_APPENDS` + `resolvePortrait`）、`api/topicRead.ts`（`__U` 每用户算展示头像，`TopicUser.avatarFaceBuffed` / `avatarBuffAppend`）、`api/user.ts`（`ucp get` 主头像 `avatarDisplay` / `avatarHidden`）、`TopicReplyItem.vue` + `UserCenterView.vue`（渲染）。尾巴在 `TopicReplyItem.vue` 里以 `.buff-tail` 接在 `<BbsCodeRender>` 之后（同 `reply-content` 内、行内流式），实测 `/topic/48058224` 6 个变 POI 账号各显示「……poi~」。
- ⚠️ `el-avatar` 的 `src` 加载失败时只会回退成插槽文案，不走站内降级；用户中心因此接管 `@error` → `reportImageError`，否则直连被墙时头像会“消失”（实测踩到）。

### 9.35 楼层操作记录：`alterinfo` 的 L/U/A 段（`[实测]` 2026-12-10，`/topic/35183539`）

web-vite 实现「操作记录」（处罚 / 评分…）时核对的分段格式。段以 `\t` 分隔，形如 `[<类型><空格分隔的数据>]`；官方解析 `commonui.loadAlterInfo`（`read.js:1370-1452`），字段语义以 Kotlin `AlterInfo/RewardLog/PunishmentLog/CanceledLog` 与 ts-nga-local `buildAlterInfo` 为准。

| 类型 | 格式 | 语义 |
| --- | --- | --- |
| `E` 编辑 | `[E<时间戳> <uid> <用户名>]` | 最后编辑；**不计入操作记录**（web-vite 仍按「编辑于 …」展示在发布时间旁） |
| `L` 处罚 | `[L<禁言天数> <版面fid> <金钱G> <扣除声望> <扣除威望×10> <理由>]` | 实测 `[L6 0 0 300 20 不合适的内容]` = 禁言 6 天、扣 300 声望、扣 2 威望；`fid=0` 表示不限版面 |
| `A` 评分 | `[A<声望±> <威望> <金钱G> <操作人uid> <理由>]` | 实测 `[A-300 0 0 45684785 要点脸吧]` = 扣 300 声望；声望正负决定「加分/扣分/评分」；`data[3]` 是操作人 uid（两份参考实现都不展示，web-vite 同样忽略） |
| `U` 取消处罚 | `[U<声望> <威望×10> <金钱> <备注>]` | 数值段口径在 Kotlin（不换算）与 ts-nga-local（×10000）之间不一致，web-vite 只展示备注 |
| 其他 | `[X…]` / 无方括号的 `edit …` | 保留原文或忽略，不猜语义 |
| `post_misc_var["16"]` | 主题级「有用户在此帖内被处罚」（`common.js:3461`：`2048,'处罚','处罚','#909090','有用户在此帖内被处罚'`）。**两种形态**：单人主题是**数字 uid**（`/topic/35183539` → `63919389`），多人主题是**逗号分隔字符串**。只判字符串会漏掉单人主题（实测踩坑，已修为两形态都收） |

- ⚠️ 官方 `loadAlterInfo` 对 `A` 段的渲染（把 `data[0]` 当时间、`data[1]` 当 uid）**已与服务端字段错位**，不要照搬；以 Kotlin 为准。
- **处罚的两级语义**（官方 `bbscode.js:1392-1421` `ubbcode.lesserNuke`，各自配色即官方「显著度」排序）：
  - `[lessernuke]` / `[lessernuke1]` → `crimson`「用户**因此帖中的发言**被处罚」= 本楼被处罚，**强**
  - `[lessernuke2]` → `sienna`「用户**在主题中**被处罚」= 主题级，**弱**
  - `[lessernuke3]` → `crimson`「被锁定账号发布的内容无法查看」（NUKED 账号）
  - 官方都是「默认折叠 + 点击查看」的分块；`alterinfo` 的 `L`/`A` 段是另一条线索（记录挂在**楼层自身**），可据此判断「本楼被处罚」而不依赖内容里有没有 `[lessernuke]`。
- **撤销的配对规则**（实测 `/topic/26639977` 2 楼：`\t[L2 0 0 0 0 不友善内容]\t[U0 0 0 UB105]`）：`U` 段**不携带被撤销记录的标识**——`[U0 0 0 UB105]` 的三个数值位都是 0，`data[3]` 是撤销事由代号（官方仅在等于 `UM` 时判「解除禁言」，见 `read.js:1416`），Kotlin `CanceledLog` 也只存 remark。因此只能按**出现顺序**配对：每条 `U` 撤销它之前**最近一条尚未撤销**的处罚/扣分记录（LIFO），一次只抵消一条；多条处罚多次撤销时各撤各的。撤销后记录仍展示（官方也是记录只增不改），但**不再参与楼层高亮**。
- web-vite 实现：`api/topicRead.ts: parseAlterInfo()`（返回 `lastEdit` + `logs`，`ReplyItem.alterLogs`，内部 `applyCancellations()` 做上述 LIFO 配对并给记录打 `canceled`）、`penaltyLevelOf()`（`L` → 2「本楼被处罚」、`A` 段为负 → 1「本楼被扣分」、其余 0；**跳过 `canceled`**）、`TopicReplyItem.vue`（操作记录渲染在**楼中楼评论上方**，✗ 红 / ✓ 绿 / ↺ 灰；被撤销那行置灰划线 + 绿字「（已撤销）」）。
- **楼层高亮约定**（web-vite）：`penalty-2` 实心红徽章 + 左侧 4px 红竖条 + 红底（`.07`）；`penalty-1` 同结构但橙色；主题级的 `punished`（`post_misc_var["16"]`）只留 `sienna` 描边弱徽章 + 极淡底色（`.045`），确保「本楼被处罚」明显强于「主题内被处罚」。**Android 端（`NGA-ANDROID-JPC` 的 `ui/floor/PenaltyHighlight.kt`）按同一口径实现**：等级 2 红（`#D32F2F`）/ 1 橙（`#D9822B`），整层淡色底（主色 7% 透明）+ 左侧 4dp 实心竖条 + 头部徽标「本楼被处罚 / 本楼被扣分」；被 `U` 段撤销的记录不参与判定，撤销后自动取消高亮。主题级弱提示（`post_misc_var["16"]`，两形态：数字 uid / 逗号分隔串）**尚未接入**。
- 实测：`/topic/35183539` 主楼 `alterinfo` = `\t[L6 0 0 300 20 不合适的内容]\t[A-300 0 0 45684785 要点脸吧]`，页面渲染为「✗ 处罚 禁言 6 天 · 扣除声望 300 · 扣除威望 2 · 理由：不合适的内容」「✗ 扣分 -300 声望 · 理由：要点脸吧」；6 楼 `[E1674808860 0 0]` 只显示「编辑于 2023-01-27 16:41:00」。
- **两段的威望单位不同（2026-12-15 核对官方 JS + Kotlin 语义 + web-vite）**：`L` 段的威望服务端按 **×10** 给（`[L… 20 …]` = 2 威望，落地 **÷10**）；`A` 段的威望**直接给真实值**，**不换算**——官方 `read.js:1433` 原样输出 `$2[1]`，web-vite `parseAlterInfo` 同样不换算。两段不可套用同一换算（此前按统一 ÷10 实现是错的，已改）。
- **官方 `loadAlterInfo` 的 `L` 段把第 3 个数值位当「范围标志」**（`read.js:1396-1400`：`$2[1]==='00'`→「在同声望版面中」、`$2[2]!='0'`→「在主题中」、`$2[1]!='0'`→「在版面中」），与上表「金钱G」**口径冲突**：实测样本该位恒为 0，两者暂不可区分。本仓库按 Kotlin 语义记为**金钱**（×10000 换算铜币），官方那三个范围前缀**暂不实现**；等出现该位非 0 的样本再定归属。
- **记录徽标与配色（web-vite 口径，Android 端已对齐）**：处罚 `✗` 红、取消处罚 `↺` 灰、加分 `✓` 绿、扣分 `✗` 红、评分 `✓` 绿、未识别 `·` 灰；徽标文案「处罚 / 取消处罚 / 加分 / 扣分 / 评分 / 操作」。数值片段：处罚为「版面 N」「禁言 N 天」「扣除声望 N」「扣除威望 N」「扣除 N G」（金钱按铜币 ÷10000 还原成 G），评分为「+N 声望」「+N 威望」「+N G」，理由统一前缀「理由：」；**分段之间用「·」分隔**（web-vite 是 `.alter-seg + .alter-seg::before` 的 CSS 分隔，不出现在第一个片段前）。

### 9.36 表情只认 `[s:…]`：未知 `[]` 不可被短别名吞成表情（`[实测]` 2026-12-10，`/topic/48071974`）

官方表情解析只接受冒号形态：`bbscode.js:780` `arg.txt.replace(/\[s:(.{1,10}?)\]/gi, …)`，即 `[s:<1~10 字符>]`，**没有**「标签名后直接跟参数」的表情写法。

- 踩坑：客户端 BBSCode 解析器的标签正则是「已知标签名 + 可选任意参数」（`^\[(\/)?(<names>)([^\]]{0,200})?\]`，为容纳官方 `[img-1]`、`[tid123]`、`[td colspan2]` 这类无分隔符参数），于是**别名 `s`（smile）/ `i`（italic）会吞掉以它们开头的未知标签**：`[spoiler]` → 标签 `s` + 参数 `poiler` → 渲染成 `[表情:poiler]`，`[ispoiler]` 同理命中 `i`。
- `[实测]` `/topic/48071974` 主楼（正文本身在讨论剧透标签，含 `[spoiler]`/`[ispoiler]` 字面）：修复前渲染为「[表情:poiler]希望隐藏的剧透内容[/spoiler]」，修复后原样输出 `[spoiler]`。
- web-vite 修法（`src/utils/bbscode/parser.ts`，两条例外都退化为普通文本）：① 参数紧跟标签名且**以字母起头**（`^[A-Za-z]`）→ 判定为更长的未知标签，不当标签解析；② `smile` 的参数必须以 `:` 或 `=` 起头（`[s]`/`[s123]` 不算表情；`=` 形态来自预处理把 `[s:ac:干杯]` 归一成 `[smile=ac:干杯]`）。
- 回归口径：`[s:ac:哭笑]`/`[s::1]` 仍出图；`[img-1]`、`[pid=1,2]`、`[td colspan2]`、`[size=150%]`、`[l]…[/l]`、`[b]…[/b]` 解析不变。

### 9.37 评论（楼中楼）开头的引用模板形态（`[实测]` 2026-12-10，`/topic/35183539`、`/topic/48072949`）

`__R[].comment`（楼中楼）/`hotreply` 的 `content` **开头会带一段「引用主题帖」脚手架**，形态：

```
[b]Reply to [tid=35183539]Topic[/tid] Post by [uid=63919389]Vuxbom[/uid] (2023-01-27 16:38)[/b]<br/><br/>实际评论内容
```

- `[tid=…]Topic[/tid]` 是链接形态（`Topic` 为链接文字）；引用的是**楼层**时链接文字为 `Reply`、标签为 `[pid=…]Reply[/pid]`；`[b]` 与 `Post by` 前的 `[b]` 都可能缺省（官方 `bbscode.js:657` 的 `(?:\[b\])?`）。
- 官方在评论上下文（`arg.isComment`）**不把这段转成 quote 块**，只在 `bbscode.js:677` 把 `[uid]`/`(时间)` 处理成「作者 + 灰色时间」的纯文本（即官方评论里看到的那行小灰字）。
- web-vite 处理：评论/热评子项渲染时**整段剥离**（`BbsCodeRender` 的 `stripReplyTo` prop，正则见 `REPLY_TO_TEMPLATE`，连带尾部 `<br/>`），因为作者与时间已在评论头行展示；正文楼层里的 `[b]Reply to …[/b]` 仍按既定约定转成 quote 块（见 9.30 / ts-nga-local 同款）。
- `[实测]` `/topic/35183539` 主楼首条评论剥离前渲染出「Reply to Topic Post by Vuxbom (2023-01-27 16:38)」，剥离后只剩「虽然支持用爱发电，也……」（`/topic/48072949` 评论同理）。

### 9.38 收藏的去重键是 `(tid, pid)`，不是 tid（`[实测]` 2026-12-10，临时夹内完整闭环后删除）

收藏接口 `topic_favor_v2&__act=add`（`folder/tid/pid`）与 `del`（`tidarray/folder/page`）的键语义：

- **服务端不按 tid 去重**：夹内已有该主题主楼收藏（`pid=0`）时，再收藏同一 tid 的某楼层 → "操作成功"，`thread.php?favor=` 出现**两行同 tid**。
- **去重键是 `(tid, pid)`**：重复收藏同一组合才回 `已经收藏了这个帖子, 操作成功`。
- `pid` 必须是同 `tid` 下的真实回复；跨主题 pid → `error:["帖子不存在"]`。
- **行内区分**：楼层收藏行多一个 `__P` 对象 `{tid,pid,authorid,type,postdate,subject,content}`（`content` 为正文 BBCode，开头引用块已剥掉，见 9.39）；主楼收藏行没有 `__P`。两行的 `tpcurl`（`fav=:F…`）完全相同，**不能**用该标记区分。
- **删除**：`tidarray=<tid>` 只删主楼那条，`<tid>_<pid>` 只删楼层那条；键不匹配仍回"操作成功"但不生效 —— 客户端必须按行携带正确的键（`favorRowKey()`）。
- `folder=-1`（随收藏建夹）两次实测不一致：一次新夹 `type=2 + default:1` 抢默认、一次 `type=0` 不抢 → 不要依赖新建夹的默认标记。

> 官方 UI 侧对应：`commonui.favor(e,o,tid,pid)` 在 `pid>0` 时标题为「收藏回复到」，主楼为「收藏主题到」；楼层「更多」菜单里的「收藏」就是这条入口。




### 9.39 收藏列表里 `__P.content` 剥掉了开头引用块（`[实测]` 2026-12-10，`/topic/35183539`）

楼层收藏行 `__P.content` **不是**该楼原始 BBCode：服务端把正文**开头的 `[quote]…[/quote]` 整块删掉**再放进来，其余原样保留（`<br/>`、`[s:…]`、`[b]` 都在，**无截断**）。

- `pid=669214317`：`read.php` 正文 = `[quote][pid=669210656…]…[/quote]` + `你id都臭了还搁这跳呢`；`__P.content` 只剩后一句。
- `pid=669218593`：正文 262 字（引用块 ≈90 字 + 正文 ≈170 字），`__P.content` 78 字，与引用块之后的尾部**逐字一致** → 只剥引用、不截断。

因此列表若要展示含引用的完整正文，必须按 pid 单独取（`read.php?pid=<pid>&__output=11`，前端 `fetchReplyByPid`）；`__P.content` 可当"无引用正文"直接渲染，但要走 BBCode 渲染器（否则露出 `[s:a2:…]`）。

### 9.42 `[flash]` / `[media]` / `[iframe]` 的形态与按后缀分派（`[权威]` 官方 JS + 本地合成用例验证，2026-12-10）

**官方契约**（`bbscode.js:3577-3647` `ubbcode.parseFlash`）：

```
\[(flash|media)(?:=(video|audio))?\](.{1,512}?)\[\/\1\]
```

- **参数位是类型提示**（`=video` / `=audio`），`[flash=URL]` 这种"参数即地址"的老写法在官方正则里**没有**——地址恒在标签内部，最长 512 字符；
- 地址以 `./` 开头时按附件处理（`commonui.getAttachBase(u)+'/'+u.substr(2)`），附件类型取自 `attach.check`：`video` → `<video>`（`gif.mp4` 循环播放、`mp.mp4` 走另一分支、其余按 `tvb=8`），`audio` → `<video>` 同款播放器，`other` → 链接；扩展名判定与标签名无关。
- `[iframe]` 官方 `parseFlash` 不处理，走通用 iframe 分支；参考实现 `ts-nga-local`（`ContentRender.vue:74-85`）的做法是：`http(s)` 开头且能认出 bilibili 视频 → `player.bilibili.com/player.html?bvid=`；`http(s)` 其他站点 → 只给链接；相对路径（`./xxx`）→ `/static/attach/attachments/xxx` 内嵌且 `sandbox="allow-same-origin"`。

**web-vite 落地**（`src/utils/media.ts` + `BbsCodeRender.vue: renderMedia`）：

1. `img` / `flash` / `media` 三个标签共用一条渲染链路，**先取地址、再看后缀**：`value` 是 `W,H`（`[img=300,200]`）或 `video`/`audio`（类型提示）时地址取 children 文本，否则 `value || children`。
2. 后缀分派：图片（jpg/jpeg/gif/png/webp/bmp/avif/svg…）→ el-image（保留 `[img=W,H]` 尺寸、参与楼层内左右翻页预览）；`mp4/m4v/webm/mov/…` → 正文只出「首帧缩略片 + ▶」，点击弹全局播放窗（`stores/videoPlayer` + `components/VideoPlayerDialog.vue`，`destroy-on-close` 保证关闭即停）；`mp3/m4a/wav/…` → `<audio controls>`。
3. 后缀不认识时回退到**标签本意**：`[img]` 仍按图片渲染（老附件路径可能无扩展名），`[flash]`/`[media]` 降级为链接（老 `.swf` 落这里）。
4. `[iframe]`：相对路径 → `/static/attach/attachments/…`（`sandbox="allow-same-origin"`）；bilibili 视频页 → 官方播放器 iframe；其它外链 → 普通链接（不内嵌任意站点）。
5. 验证：合成 BBCode 用例覆盖 `[flash]./a.mp4`、`[media=video]https://…/flower.mp4`、`[media]./a.mp3`、`[flash]./a.swf`、`[iframe]./a.html`、`[iframe]bilibili`、`[iframe]https://example.com`，弹窗实测 `readyState=4`、`duration=5.05s`、播放中（`paused=false`），关闭后 `<video>` 已卸载。

### 9.41 关注三接口的 `__output=8` 形态与响应结构（`[实测]` 2026-12-10，UA=`NGA_WP_JW`，经 `/api-1` 转发端点）

`follow_v2` 的读写三个入口（`get_push_list` / `get_follow` / `follow`）**统一可用 `__output=8`**：GBK 字节直出、纯 JSON（`{"data":…,"time":…}`），比官方 JS 的 `__output=3`/`raw=3` 少一层 `<html><script>window.script_muti_get_var_store=…</script></body></html>` 包裹。客户端内核默认补 `11` 的接口里，**`get_follow` 必须避开 `11`**（K6：返回 `["请求错误"]`）。

**① 关注动态 `__lib=follow_v2&__act=get_push_list&page=N`（POST body `__output=8`）**

`data` 为 5 段数字键对象：

| 段 | 内容 | 实测形态 |
|---|---|---|
| `data[0]` | 动态条目，**35 条/页** | `{"0":{"0":动态id,"1":type,"2":uid,"3":tid,"4":pid,"5":target,"6":时间戳,…,"summary":"你关注的 [uid=…]…[/uid] 发布了主题 [tid=…]…[/tid]"},"1":{…}}` |
| `data[1]` | 用户表 `uid → BaseUserInfo` | `{uid,username,avatar,groupid,bit_data,credit,postnum,rvrc,…}` |
| `data[2]` | 总页数 | 数字（示例账号 115） |
| `data[3]` | 当前页 | 数字 |
| `data[4]` | 主题表 `tid → TopicInfo` | `{tid,fid,author,authorid,subject,replies,postdate,lastpost,…}`（`subject` 经 HTML 实体转义，见 9.27） |

- `type`：`1`=关注用户发布主题、`2`=发布回复（`pid` 非 0）、`3`=收藏主题/回复（此时 `field 2` 是收藏者 uid、`field 5` 是被收藏主题的作者 uid）。
- **无关注时**各段为空：`{"0":{},"1":"","2":"","3":"","4":""}` —— `data[1]`/`data[4]` 必须按「可能不是对象」处理。
- 条目自带的 `summary` 已含 `[uid]`/`[tid]` BBCode，用户表/主题表查不到对应 id 时可原样当兜底文案渲染。

**② 关注列表 `__lib=follow_v2&__act=get_follow&page=N`（POST body `__output=8`）**

- `data[0]` 为数字键对象，条目 `uid` / `username` / `groupid` / `bit_data` / `avatar`（与 9.7 节一致）。
- **不返回总数、不返回页码上限**：超出末页时 `data[0]` 是空对象（`{"0":{}}`，无 `data[1]`）→ 客户端翻页只能「请求下一页，空则提示没有更多」。
- 实测该账号 3 人一页装下；新增关注后条目顺序变为「最新关注在前」。

**③ 关注 / 取关 `__lib=follow_v2&__act=follow`（POST body `id`/`type`/`__output=8`）**

- 回执 `{"data":{"0":"操作成功"}}`（`__output=11` 为 `{"data":["操作成功"]}`，双形态见 `parseEnvelope`/`replyText`）。
- `id` 与 `type` 放在 POST 表单即可（官方 JS 是 `type` 拼 query、`id` 放表单，两种位置服务端都接受）。
- 对**不存在关注关系**的 uid 执行 `type=8` 同样回「操作成功」（幂等，不报错）；`type=1` 重复关注亦然。

**④ 头像域名**：关注列表 `avatar` 仍大量写 `http://img.nga.178.com/avatars/…`（老版附件基域，与 `img.nga.cn` 同一后端）。
**注意 2026-12-14 起 `img*.nga.178.com` 全系连不上**（见 9.57），所以两种客户端各走一条：
站点侧 `toProxyUrl` 把它映射到 `/static/attach/`（nginx 后端还是 `img.nga.cn`，能出图）；
直连侧（Android）直接**换域名**成 `https://img.nga.cn/avatars/…`，路径不动。

**⑤ `ucp get` 的 `follow` 字段 = 「当前登录者是否关注了该用户」**（`[实测]` 2026-12-10，四账号交叉）：已关注的用户返回 `follow:1`，未关注返回 `follow:0`，查看自己时**字段缺失**。它与 `follow_num`（本人「关注了多少人」）不是一回事：`ucp get` 只对本人返回 `follow_num`，看别人时只有 `follow_by_num`（被关注数）。客户端据此在用户中心渲染「已关注 / 关注」按钮，写入仍走 `follow_v2&__act=follow`（`type=1/8`）。

### 9.40 道具商店 / 库存 / 使用（`[实测]` 2026-12-10，账号 uid=10000004，经 `/api-1` 转发）

**库存** `POST nuke.php?func=item&act=list&raw=3&__output=8`，表单 `page=1&actDscp=list`：`data["0"]` 为数字键对象 + `itemInfo`，一页 **14 条**，无 `morePage`（缺省即无下一页），`currentPage=1`。

**商店** `POST nuke.php?func=item&act=store&raw=3&__output=8`，表单 `page/actDscp=buy`：一页 **51 条**，`currentPage`/`morePage` 都在（第 1、2 页 `morePage=1`，第 3 页缺省），每项 `id/t_index/uid/count/price/time/trade_bit/bit/type/sub_type`。

- **商店条目的 `bit` 不含 `if_buy`**：徽章 `1543`、对人 `13447`、对贴 `9398`，都没有 `8`。故**不能**用 `bit&if_buy` 判断能否购买；可买性按大类 + `if_buy_and_use_only` 判断（徽章/激活码走 `buy`，对人/对贴走 `buy_and_use`）。
- **价格**：`price` 单位 1/1000 铜币；`trade_bit&1` 表示 **N 币**计价（礼物类 5/10…5/20 全部 N 币，`price≈10247` → 10.25 N币）。
- **`buy_and_use` 的失败文案**（裸 `error`，无 `data`）：
  - `版主才能购买` —— id=1932466（5/26 播放视频/JS沙盒，铜币 100.14）
  - `暂停销售 等待补货` —— id=1352607（5/20 红包，`count=9` 但已停售）
  - `你的资金不足` —— id=79506（5/10 便当，N币 余额 0）
  - `三个月内必须有1威望或以上的加分` —— id=1385287（5/21 高亮主题，对非本人主题使用）
- **`use`（库存）对人成功**：`id=1724461`（3/1 变羊术，`count=1`）+ `arg=10000002` → 成功并**消耗该道具**（库存 14 → 13 条，该 id 消失）；文案形态同 9.9（`操作成功 … 的头像被变成poi 持续三天`）。
- **结论**：`对贴` 的成功路径需**非楼作者**账号 + N 币余额；`arg` 按官方 JS `tid\tpid\trecommend` 实现。
- **`[实测]` 2026-12-10 补测（账号 uid=10000003，N币 659）**：`act=store&type=5&useArg=47523310\t890141583\t0&actDscp=buyanduse` 返回 11 条；`buy_and_use id=79506`（5/10 便当，10.25 N币）对 `arg=47523310\t0\t0`（整帖）与 `arg=47523310\t890141583\t0`（1 楼）**均返回 `操作成功`**，`money_n` 659 → 649 → 638.75（每次扣 10.25，商品不错库）。对贴商品 `bit=9398/9406` 同时含 `16`（对主题）与 `32`（对回复），两种目标都可选。
- **新错误形态**：`不能对自己使用` —— 以楼作者本人账号对自己的帖子使用对贴道具时返回（自帖不能自用），故「对贴」验证必须换非作者账号。

### 9.43 发帖写入链路（prepare / sendPost / 评论贴条）（`[实测]` 2026-12-10，账号 uid=10000004，个人版面 `fid=-10000004` 与本人测试主题）

契约细节见 `PostApi.md`「实测补充（2026-12-10）」，客户端落地在 `web-vite/src/api/post.ts`。要点：

1. **prepare 不能带 `step`**：`step=2` 若落在 query 会被当成提交（`2048:内容过短或过长`）。参数（`action/fid/tid/pid/comment`）放 body、`__output=8&__inchst=UTF8` 放 query，返回**纯 JSON**（GBK 字节）。
2. **`content` 预填是服务端行为**：`reply`+具体 pid → `[b]Reply to …[/b]` 脚手架；`quote`+具体 pid → 完整 `[quote]…[/quote]` 块（曾观测到空串，**不稳定契约**，前端「有就用、无则不拼」）；`comment=1` 时为空，提交后服务端自动补前缀。
3. **sendPost 不能走 `parseEnvelope`**：成功响应里 `error.0` 也可能有值。判断统一看 `data.__MESSAGE[0]==''`（失败为非空码），新主题还可从 `error.__MESSAGE` 的 `0":"…"` + `2`=tid 判定；回复类 `__MESSAGE[5]` 可能为 **0**，tid/pid 从 `[6]` 的 `/read.php?tid=…&page=e#pid…Anchor` 解析。
4. **`cost_info` 官方 web 不渲染**（`post.js` 无引用，`genFormFromApiData` 不传），SPA 自行展示；`warning` 才是官方红字来源。
5. **发言间隔对 prepare 同样生效**（`39:你在N秒后方可发言`，约 30~45s），批量写实测必须串行等待。
6. **写操作实测只在 `fid=-10000004`（个人版面）做**（AGENTS.md 写操作实测约束）；公共版面只做只读。
7. 贴条落库：评论行 `type=1` + `reply_to`/`comment_to_id`，并额外生成一条 `subject="对回复(<pid>)发表了一条评论"` 的占位行（无 `type`/`content`），`__ROWS` 同步 +1。

### 9.44 主题投票 / 投注 / 帖子礼物的客户端解析契约（`[权威]` 官方 JS + Kotlin 模型 + 快照回放，2026-12-10，**未发写请求实测**）

本轮为 web-vite「主题详情页显示礼物 + 投票/投注」实现整理，读侧证据来自既有 `.tmp` 快照（`c2-check-48028922.txt` 投注帖、`c0/c1/k5` 投票帖），写侧形态沿用 §11 与 agree 的既有实测规律，未新增写请求：

1. **`vote` 字段位置**：`read.php?__output=8` 的 `__T.post_misc_var.vote` 与主楼 `__R[0].vote` 是**同一份字符串**（page 级都会下发，故任意页都能渲染投票块）；HTML 降级形态对应 `commonui.postArg.setDefault(...)` 的 **第 9 个实参（下标 8）**。
2. **`vote` 字符串 = `~` 分隔键值流**（官方 `__NUKE.scDe` 直接 pairs）：数字键 = 选项 id → 文本（`===` 为分组边界，仅 `tid>38056407` 生效）；`_<选项id>` = `票数,投注铜币,总人数`（总人数取各条最大值）；另有 `max_select/end/type/min/max/done/opt/priv`。`done` 为**逗号分隔的胜出 id 列表**（Kotlin 只按单值解析，客户端按列表处理更稳）。
3. **投票/投注提交同一接口**：`POST nuke.php?__lib=vote&__act=vote&tid=&voteid=&raw=3`，`voteid` 语义随 `type`：
   - 投票：选项 id 逗号串（受 `max_select` 限制）；
   - 投注：**`选项id,投注额` 成对**（官方 `submit` 对 `type==1` 先 push `name` 再 push `value`），如 `214988,500,214989,800`；金额须在 `min~max` 铜币内。
4. **写响应取纯 JSON**：与 `topic_recommend` 同款，`raw=3` 不带 `__output` 会回 HTML 框架页，显式 `__output=11` 才是纯 JSON（成功 `{"data":["操作成功 用力刷新查看结果"]}`）。**统计不会在响应里回传**，客户端须重新 `read.php` 取数。
5. **结算不做**：`voteSettle` 官方只在「已截止 + `__GP.admincheck`」显示，Old God 组亦「权限不够」（§9.14），客户端不提供入口，仅在 `done` 时展示胜出项。
6. **帖子礼物字段**：Kotlin `ReplyInfo`/`PostMiscVar` 的 `@JsonAlias("14")` + `GiftDeserializer` → 回复对象根部与主楼 `post_misc_var` 均可能出现 `"14"`，值为 **道具 sub_type → 数量** 的对象（也兼容 `[{id,count}]`）；HTML 降级形态是 `postArg.proc` 的 **第 16 个字符串实参 `atItem`**（`id,count,id,count…`，官方 `atItems._CREATE` 字符串分支）。图标统一 `ngabbs/nga_classic/items/5_<id>.png`（1/2 号为 `.gif`），名称取官方 `atItems._INFO` 表。⚠️ **尚未取得含礼物的 `read.php` 快照**（本机到 `bbs.nga.cn` 网络不通），字段名以 Kotlin 映射为准，首次联网时应补一次只读核对。
7. **投票解析以官方 `read.js` 为准，与 web-vite 有三处差异**（2026-12-14，Android 落地时逐行核对 `NGA-OFFICIAL-JS/data/read.js` 的 `commonui.vote` / `voteFormat` / `voteFormatGroup` / `voteDefault` / `voteBet`）：
   - **分组标记判定 = 选项文本以 `===` 开头**（官方 `x[k].til.substr(0,3)==='==='`，是**前缀**不是全等），且**只有 `tid > 38056407` 才切组**；老主题（`tid <= 38056407`）里该标记项是**普通选项**（照常渲染并计入本组票数）。web-vite 一律丢弃该标记项 → 与官方不一致，本项目按官方实现。
   - **选项 id 0 恒跳过**（官方 `if((k|0)==0) continue`），web-vite 未跳过。
   - **已截止判定是 `now > end`**（官方 `atv = !x.end || now <= x.end`）：边界秒仍算「未截止」；web-vite 的 `now >= end` 早一秒判结束。
8. **官方投票块的展示口径**（`voteFormatGroup` / `voteDefault` / `voteBet`）：
   - **占比是组内占比**（`voteNum / 本组票数和`），不是全局占比；全主题票数另算（`sums.voteSum`）。
   - **百分比文案是截断**：`commonui.votePercentString` = `((x/y*1000)|0)/10` → 2/3 显示 `66.6%`（不是四舍五入的 `66.7%`）。
   - **进度条宽度 = 百分比 × 倍率**，`mul = (mostrate < 0.75) ? (0.75 / mostrate) : 1`（`mostrate` = 本组最高项占比）——本组最高项至少占 75% 宽。⚠️ 官方对投注额那份的 `scoMost` 赋值写错了（`scoMost = scoMost` 恒等，最高项算不出来），客户端按票数同口径修正。
   - **胜出标记只有投注块有**（`voteBet` 里 `x.done.indexOf(','+k+',')` 命中就标「胜出」），`voteDefault`（普通投票）**不标**；本 App 按看板 5.10「含结算态胜出项」对所有类型都标。
   - **`done` 是逗号分隔的多项列表**：官方先 `x.done = ',' + x.done + ','` 再用 `indexOf(','+k+',')` 匹配（等价于按逗号切分后比对）。旧 Kotlin 实现只按单值解析，会漏标多胜出。
9. **Kotlin/Android 落地**：`NGA-WEB-API/kotlin/.../model/Vote.kt` 的 `VoteParser` 按上述官方口径实现（`VoteParserTest` 覆盖），`TopicPage.vote` 由 `__T.post_misc_var.vote` 解析、兜底主楼 `__R[0].vote`；HTML 降级形态取 `postArg.setDefault[8]`。App 侧 `ui/vote/VoteBlock.kt` 为**只读**展示（提交投票与结算都不做：结算是版务能力，§9.14「权限不够」）。

### 9.45 `read.php` 末页请求的 JSON 截断与 HTML `__PAGE` 的单引号值（`[实测]` 2026-12-10，tid=37938704，22.6 万回复/11306 页）

修复「`/topic/<tid>?page=e` 被跳回 page=1、翻页器只剩 1 页」时的两个契约发现：

1. **`page=e` 的 JSON 形态可被稳定固定字节截断**：`read.php?tid=37938704&page=e&__output=8` 连续 5 次均返回 **11779 字节截断响应**（`__ROWS`/`__PAGE` 位于响应尾部被咬掉，`JSON.parse` 失败）；同参数 HTML 形态 49295 字节完整。9.5 记的「偶发截断」在长主题末页上可**稳定复现**——客户端页码兜底只能靠 HTML 降级。
2. **HTML 的 `__PAGE` 是 JS 字面量且键 `0` 的值是单引号字符串**：`__PAGE = {0:'/read.php?tid=…',1:11306,2:11306,3:20};`。键 `1/2/3` 分别是**总页数/当前页/每页楼数**。`quoteBareKeys` 只补键引号、不动值的单引号，`JSON.parse` 对整体必失败（`Expected property name`）——解析必须按「键 → 数字」逐个提取，不能整体 parse。客户端落地：web-vite `parseTopicHtml` 的 `numOf('1'/'2'/'3')` 提取。
### 9.46 上传端点 `/upload` 反代、`__output=1` 的 JS 字面量解析与附件删除的文件名语义（`[实测]` 2026-12-10，主 10000001 / bot 10000002，经转发端点）

三件跨端点的事实，客户端必须统一按此实现：

1. **上传端点与 API 不同源**：`prepare.attach_url` / 头像 `upload_base` 给的是 `https://img8.nga.cn/attach.php`（本机直连该域 TLS 被重置，`bbs.nga.cn` 也直连不通）。统一走同源 `/upload` 反代：vite dev 中间件与 nginx 的 `location ^~ /upload` 都转发到**同一个转发端点**（它把 `/upload` 原样转给 attach.php），并注入 `Referer: https://bbs.nga.cn`、`UA: NGA_WP_JW`、账号 Cookie（多账号由 `X-Nga-Account` → `$nga_cookie` 组装）。实测 `POST /upload?...` multipart 完整可用。
   - ⚠️ connect 风格中间件挂载 `/upload` 会**剥掉前缀**（`req.url` 变 `/?opt=…`），拼上游时只能取查询串，否则得到 `/upload/` → 404。
2. **`__output=1` 不是 JSON**：响应形如 `window.script_muti_get_var_store={data:{attachments:'…',attachments_check:'…',url:'|.a/10000002_0.jpg?n',isImg:'jpg'}}`——带前缀、键无引号、值单引号。解析顺序：截首个 `{` 到末个 `}` → 单引号换双引号（按字符扫描，处理转义）→ `{key:` 补引号 → `JSON.parse`（web-vite：`src/api/jsLiteral.ts`）。
3. **头像「只新增一张」的返回带前导 `|`**：`url='|.a/10000002_0.jpg?n'`，直接交给 `set_avatar __act=set` 可用，成功后 `get&edit=1` 回读为 `https://img.nga.cn/avatars/…/10000002_0.jpg?<ts>`；清空（`avatar=` 空串）后回读为空串。上传/设置的成功文案都是「操作成功 需等待缓存更新」，**回读要等 2~3 秒**。
4. **`set_sign set` 的「空窗」是写入端没落库，不是审核延迟（修正 9.12 的推断）**：9.12 恢复 652 字符签名后读回持续为空，实际是写入形态不对。可用形态：写 `POST /nuke.php?__act=set&__output=3&__inchst=UTF8` + body `__lib=set_sign&__act=set&uid=<UID>&sign=<BBCode>&disable=&raw=3`（UTF-8 urlencoded）；读 `GET /nuke.php?__lib=set_sign&__act=get&uid=<UID>&opt=1&__output=3&__inchst=UTF8`。实测 627 字符签名（含 `url`/`collapse`/`img`/`pid`）**+4s 读回与原文逐字一致**。只读 `get` 若不带 `opt=1` 或换别的 `__output`，容易拿到空串，别据此判断「签名丢了」。
5. **`del_attach` 的 `aid` 传「落盘文件名」**：`attachments` 串里有两组名字——`aid`（如 `-laxlQ71-dpqg`，短 ID）与 `name`（如 `-laxlQ71-dpqgK3ToS6o-4g.jpg`，落盘名）；删除必须传 **`name`**（`read.php` 的 `attachs[].name` 同值），传 `aid` 或带路径的 `attachurl` 都回 `无指定附件`。详见 `PostApi.md` 实测补充。

### 9.47 `read.php` 筛选视图的 `__ROWS` / `__R__ROWS` 与绝对楼层号（`[实测]` 2026-12-11，匿名识破契约）

为 web-vite「匿名识破」功能补的只读实测。`[实测]` 2026-12-11 追加更正：**筛选视图的 `__ROWS` 随视图变化，并非恒为全帖楼层总数**——此前据 `tid=47523310` 三视图同为 4 得出的「恒等全帖」结论不成立（该主题恰好三视图相等）。

1. **`__ROWS` = 当前视图的总行数，`__R__ROWS` = 本页可见行数**。`tid=37938704`：无筛选 `__ROWS=226224`、`authorid=61051965` → `669`、`authorid=60328966` → `1273`、`authorid=64830256` → `22`、`pid=890503131&opt=512` → `163`，而 `__T.replies=226223` 在三视图中不变。小主题 `tid=47523310` 三视图 `__ROWS` 均为 4（恰好相等），`__R__ROWS` 分别为 4 / 3 / 1。判定式要求两侧 `__ROWS` 相等，正是利用「同一人时两视图总数恰好相等」这一条件；分母用任一侧的 `__ROWS`（判定时相等），不能用 `__R__ROWS`。
2. **筛选视图不重排楼层号**：`lou` 仍是主题内绝对槽位，`authorid` 视图取 `lou=[0,1,2]`、`opt=512` 视图取 `lou=[3]`（`tid=47523310`）；`tid=37938704` 的 `opt=512` 视图跨页 `lou` 连续到 39。比较两侧楼层集合时直接比 `lou`，不要按页内顺序重新编号。
3. **`pid+opt=512` 返回主题内全部匿名楼，而非单个匿名身份**：`pid` 只是入口锚点。`tid=37938704&pid=890503131` 第 1 页 19 条、`__R` 的 `authorid` 覆盖 `-1..-19`，第 2 页 20 条覆盖到 `-20`；`tid=48073226` 早期只见 1 条，是因该主题当时只有 1 个匿名楼。
4. **匿名识破判定式**（用户口径，客户端已落地 `src/api/anonymousReveal.ts`）：对同一 `tid` 分别抓完 `authorid=<uid>` 与 `pid=<anonPid>&opt=512` 的所有页，若两侧 `__ROWS` 相等、可见 `lou` 集合**无交集**、且并集数量 **≥ `__ROWS × 90%`**，则判定该实名用户与匿名楼为同一人。
5. **固定字节截断下 `__ROWS` 不可直接读，HTML 降级按视图形态还原**：`__output=8` 响应可能被服务端**确定性**截断（同一请求重复 6 次均得 11228 字节，`__ROWS`/`__R`/`__T` 全部丢失，重试无效，见 `tid=37938704&authorid=10000001`）。降级 HTML 页没有 `__ROWS` / `__R__ROWS` 变量，`__CURRENT_PAGE_POSTS` 是**本页行数**（多页主题为 20），不是总数；可用字段是 `__PAGE = {0:url, 1:<总页数>, 2:<当前页>, 3:<每页行数>}` 与 `commonui.postArg.setDefault(...)` 第 11 项（全帖回复数）。还原分两种形态（`[实测]` 2026-12-11 追加更正）：
   - **多页视图**（HTML 有 `__PAGE[1] > 1`）：`__ROWS = (总页数-1) × 每页行数 + 末页实际行数`。`tid=37938704` 只看匿名：总页数 9、每页 20、末页 4 → 164，与 JSON 一致。
   - **单页主题**（HTML 无 `__PAGE`，`总页数=1`）：此时 `__ROWS` 是**全帖楼层数**，等于 `setDefault[11] + 1`（`setDefault[11]` 是全帖回复数，三视图同值）。`tid=47523310` 三视图 `setDefault[11]=3` → `__ROWS=4`，与 JSON 一致。**不能套用末页公式**——单页时该式退化为「本页筛后可见行数」（只看作者 3、只看匿名 1），会让两侧误判为不等。此前对 47523310 的识破失败即此因。
   - 客户端 `parseTopicHtml` 单页用 `setDefault[11]+1`、多页用末页公式；`collectView` 仅多页套末页公式，单页直取 `detail.rows`。JSON 页两式均成立，不改变正常响应。

**B 站短链转换（15.5）现状**：`nuke.php?__lib=url_conv&__act=bili_from_btv&__output=3` 只认 `id=<b23 短码>`（不是 `code`，对应 `bbscode.js:3855-3877`）。`[实测]` 2026-12-10 对 `BV1Zb4y1q7j3`、`eVBgYQM`、完整短链三种入参**一律返回 `data[0]=404`**（个别入参 `data[2]` 返回 `https://www.bilibili.com/video/Array`，属服务端自身异常）——接口当前不可用，客户端按「未找到视频」降级为外链，不能把它当稳定能力。

**`[iframe]` 其它视频站**：`youku.com/v_show/id_<ID>.html` → `player.youku.com/embed/<ID>`、`v.qq.com/x/page/<VID>.html` → `v.qq.com/txp/iframe/player.html?vid=<VID>`（web-vite `BbsCodeRender.playerIframeOf`）；bilibili 支持 `BV/av/b23` 三种写法，`b23` 走上述不可用接口失败时降级为链接。

### 9.47 第三方表情资源（gitee：AgMonk/nga-common-asset）的 302 行为与同源代理约定（`[实测]` 2026-12-11，web-vite 自动补全落地）

第三方表情包数据不在 NGA 侧，托管于 `gitee.com/AgMonk/nga-common-asset`（ts-nga-local 同源）。**只有 JSON 需要跨站拉取，图片是 NGA 附件**，全链路约定如下：

1. **数据形态**：入口 `emotes/url.json` 是分类 JSON 的**绝对地址列表**；各分类 JSON 为 `{name, groups: [{author, name, data: [{img, name?}], source?, version?}]}`。`img` 是 NGA 附件相对路径（`./mon_2024xx/…`，基于 `img.nga.cn/attachments/`）——发帖以 `[img]./mon_xxx[/img]` **原样插入**（官方渲染端原生解析该形态，与附件 BBCode 相对路径语义一致，见 9.5/`imageUrl.ts`），站内展示按「设置 - 行为 - 图片加载」经 `displaySrc` 选直连/代理（代理形态即 `/static/attach/attachments/`），无需换算绝对地址。
2. **Gitee raw 一律 302 且不可浏览器直连**（`[实测]` `curl` 两跳头核对）：`gitee.com/<owner>/<repo>/raw/<branch>/<path>` → `302` → `raw.giteeusercontent.com/<同路径>?signature=<动态签名>`；302 响应带 `Access-Control-Allow-Credentials/Methods/Headers` 但**无 `Access-Control-Allow-Origin`**，200 跳同样没有——浏览器 fetch 直连必被 CORS 拦，且 signature 无法静态预知，**不能靠前端跟随**。
3. **`proxy_redirect` 改写成同源链不可行，会退回跨域**（`[实测]` 2026-12-11，已废弃方案）：`proxy_redirect https://raw.giteeusercontent.com/ /gitee-raw/;` 的**相对路径会被 nginx 补成绝对 URL** `$scheme://$host:$server_port/gitee-raw/…`。dev 下 vite `changeOrigin: true` 送出的 `Host` 是 `127.0.0.1:20635`（nginx 端口），页面却在 vite 端口，浏览器据此把这条 302 当**跨域跳转**去跟随（`302 → http://127.0.0.1:20635/gitee-raw/…`），跳转目标同样没有 CORS 头 → 仍被拦截。生产侧 Host/端口恰好一致才「看似可用」，不能依赖。
4. **现行方案：单跳直连 raw 主机（零 302、零跨域）**：public 仓库的 raw 文件**不带 signature 也返回 200**（`[实测]` `raw.giteeusercontent.com/<owner>/<repo>/raw/<branch>/<path>`，对 `emotes/url.json` 与各分类 JSON 均 200 `text/plain`），且路径与 gitee.com raw **同形**，故 nginx 只需一条 location：`location ^~ /gitee/ { proxy_pass https://raw.giteeusercontent.com/; }`（`proxy_set_header Host raw.giteeusercontent.com` + `proxy_ssl_name`，`proxy_hide_header Set-Cookie` 防凭据落地；公共站无需大写 SNI / IP 池）。`/gitee-raw/` 两条 location 与 `proxy_redirect` 一并删除；vite dev 仍只需 `server.proxy` 一条 `'/gitee'` 前缀转发到本机 nginx（20635）。**代价**：依赖 gitee 对 public 仓库不校验 signature——若哪天改为强制签名，需退回 `gitee.com` 直连并让浏览器跟随（届时只能靠 `add_header Access-Control-Allow-Origin` 放开两跳）。
4. **前端加载**（web-vite `api/thirdPartyEmote.ts`，参考 ts-nga-local `ResourceStore.thirdPartyEmoteCategory`）：`fetch` `/gitee/…/url.json` → 各分类地址把 `https://gitee.com` 替换为 `/gitee` 后并行拉取；**会话级缓存**（全站只拉一次，失败清缓存允许重试）；gitee 侧自带 `Cache-Control: max-age=60`。
5. **客户端接入**（web-vite）：补全触发符 `#`（`label=#组名+表情名`，无名表情退回序号），插入 `[img]./mon_xxx[/img]`。**取图一律走「设置 - 行为 - 图片加载」**：表情弹窗（官方组 + 第三方组）与补全候选的 info 预览都传原始地址、经 `utils/imageSource.ts` 的 `displaySrc` 现算（首选失败自动换另一种，两种都失败退回 `BrokenImage` 占位）——不要在图里写死 `toProxyUrl` / `attachProxyUrl`（`[实测]` 2026-12-11 修掉的表情选择器图片不跟随设置的问题）。gitee 加载失败仅少一组候选，不影响发帖主链路。

### 9.48 `post.php` 内容含非 GBK 字符（emoji）触发 2048 误报与提交前转义（`[实测]` 2026-12-12，web-vite）

**现象**：含 GBK 外字符（引用主题标题里的 😨，U+1F628）的 `post_content` 提交后报 `2048:内容过短或过长(6~65530 byte)`——内容 2956 字节远在限内。**服务端按 GBK 存储**，`__inchst=UTF-8` 的 UTF-8 输入转 GBK 失败后按转码结果判长，文案与真实长度无关；`2048` 的语义面再 +1：**GBK 转码失败**。官方 GBK 页面靠 HTML 表单提交规范（页面编码表示不了的字符自动转 `&#码点;`）天然规避。

**客户端契约**：UTF-8 客户端提交 `post_content` 前必须逐 code point 把非 GBK 字符转 `&#<十进制码点>;` 实体（服务端渲染还原）。Kotlin `StrUtils.encodeNotGbk`（仅 `post_content`）为已验证参考；web-vite 落地 `utils/gbkSafe.ts`（.NET 936 编码器往返验证生成 142 区间表、二分判定；实体例：😨 → `&#128552;`，转义后 GBK 编码往返完全无损）。详录见 `PostApi.md` 实测补充（2026-12-12）。

**待验证**：`post_subject` / 私信 content / `newvote` 选项等其它写入口是否同机制（Kotlin 未转义 subject，web-vite 暂与参考对齐不处理）。

### 9.49 版面版头排版标签 `[fixsize]` / `[style]` 的语义（`[权威]` 官方 JS + 线上对照，2026-12-13，tid=38789197）

**范围**：游戏版面「版头」帖（`[randomblock]` 包一整块）几乎必用这两个标签。它们不是普通样式标签，而是**一套绝对定位排版 DSL**，漏实现会让整块版头塌成流式（图片堆在左上、高度丢失）。

**官方实现**：`NGA-OFFICIAL-JS/data/bbscode.js:1467` `ubbcode.parseFix`；版头模板见 `admin.js:2499`（`[randomblock]\n[fixsize height … width 50 90]…[/style][/randomblock]`）。

1. **`[fixsize height H width W [MAXW] background B [B2]]`**：外层 `clear:both;overflow:hidden;height:Hem`（背景 B，缺省 `inset 0 0 15px -8px #000` + 主题底色），内层 `margin:auto;overflow:hidden;position:relative;z-index:0;height:Hem`，宽度：给 MAXW 时 `max-width:MAXWem;min-width:Wem`，否则 `width:Wem`。**仅当 `0<W<300 && 0<H<300`** 才渲染排版，否则官方显示「点击或复制」按钮。
2. **em 基准是正文 13px**（官方 `19.3em` ≈ 251px）。本站按 13px 换算成 px，避免字号不同导致整块尺寸漂移。
3. **`[fixsize]` 不写闭合标签**：parseFix 只匹配开标签，外框一直包到所在作用域末尾（`[randomblock]` 结尾）。解析器需按「包到作用域末尾」处理，否则整块被当普通文本。
4. **`[style k v k v …]`** → `display:inline-block` 的 `div`；`top/right/bottom/left` 数值为 em 且置 `position:absolute`；`width/height/border-radius/line-height` 为 em（带 `%` 保留百分比）；`margin/padding` 最多 4 个值；`font` 为「字号 em + 可选颜色 + 可选 serif」；`background/color` 只认 `#hex`；`aligntobottom` = `position:absolute;bottom:0`；`parentfitwidth` 仅在元素本身是图片时有意义（div 上无效）；`src` 把该 div 换成 `<img>`；`dybg s%;x%;y%;…;./附件.webp` = 背景图 + `background-size:s%` + `background-position:x% y%`（官方另带鼠标平移）。
5. **`[stripbr]` 要连后面的换行一起吞**：官方把 `<br>` 记作 `\x00` 占位符，`replace(/\[stripbr\][\x00\s]*/g,'')` 同时吃掉紧跟的换行；本站占位符是 `\x07`/未预处理的 `<br/>`，只删标签会把绝对定位子块整体挤下去（实测遮罩图 y=0 → 27px）。
6. **块内换行不可见**：parseFix 区域里的 `<br>` 在官方是 `\x00`（浏览器当空字符），渲染时不应产生 `<br>`。
7. **验证**：官方页 `https://bbs.nga.cn/read.php?tid=38789197` 与本站 `/topic/38789197` 逐块比对，`.fixblk` 内每个 `[style]` 子块的宽高/坐标已一致（差异仅来自内容列宽 1190 vs 1172）。
8. **窄窗口横向滚动（本站补充）**：官方外框 `overflow:hidden`，内框 `min-width:Wem`（版头 90em≈1170px）；当内容列窄于该值时官方直接裁掉右侧内容且不出现滚动条。本站改为外层 `overflow-x:auto;overflow-y:hidden`、定高框 `width:max-content;min-width:100%`：内容列足够宽时与官方一致（无滚动条），不足时在版头下方出现横向滚动条，右侧被裁的卡片/按钮可滚动查看。

**本站落点**：`NGA-WEB-VITE/src/components/BbsCodeRender.vue`（`fixsize`/`style` 分支、`dropBlankNodes`）、`src/utils/bbscode/parser.ts` 与 `NGA-BBSCODE-TO-JSON/typescript/src/parser.ts`（`SCOPE_TO_END_TAGS`、`stripbr` 正则）。

### 9.50 `ucp get/set_block_word` 的混编码成因、`__inchst=UTF8` 与读侧双解码（`[实测]` 2026-12-14，web-vite）

**这是本站第一条「服务端不做编码归一、把提交字节原样落库」的写接口**，与 9.18（按 `__output` 决定响应编码）是两类问题，客户端必须单独处理，否则一次错误的写回就会把用户配置永久写坏。

1. **成因**：`set_block_word` 的 `data` 是三行文本 `1\n<关键词空格串>\n<屏蔽用户空格串>`。**不带 `__inchst`** 时，服务端把关键词按**提交的原样字节**存（UTF-8 客户端即 UTF-8），却把第三行里**自己由纯 UID 补出来的 `UID/用户名`** 按 **GBK** 写。一条配置串因此混了两种编码：整包按 UTF-8 解码 → 用户名部分乱码（`铻嶅悎婕斾範`）；按 GB18030 解码 → 关键词部分乱码（`鐐嶅悎婕斾範`）。**任何单一解码都救不回来**，而且读出来再整份写回会把乱码写死。
2. **正确写法：写接口必须带 `__inchst=UTF8`**（`POST /nuke.php?__lib=ucp&__act=set_block_word&__output=8&__inchst=UTF8`）。服务端按 UTF-8 收入参、内部统一转 GBK 落库，整包统一 GBK，与响应头声明的 `charset=GBK` 自洽；这也是本站其余写接口的老约定（见 9.5、`PostApi.md`）。
3. **表单体仍按 UTF-8 百分号编码**：服务端会校验入参是合法 UTF-8，**真发 GBK 字节会被拒**（返回「数据格式错误」）。「先把表单体转成 GBK 再发」这条思路已实测证伪，客户端不要再保留该分支。
4. **读侧：UTF-8 严格解码优先、失败回退 GB18030**。历史上被旧客户端写成 UTF-8 的配置要能读对，带 `__inchst=UTF8` 写成 GBK 的也要读对：先按 UTF-8 **严格**（非法序列即失败）解码，失败再按 GB18030 解码。`Content-Type: charset=GBK` **不能作为判据**（`nuke.php` 对所有这类端点固定声明 GBK）。Java/Kotlin 侧即 `CharsetDecoder` 配 `CodingErrorAction.REPORT`，捕获 `CharacterCodingException` 后回退。
5. **混编码历史配置只能靠一次正确写入自愈**：读对之后按新规则整份写回（带 `__inchst=UTF8`），整包即统一为 GBK；不要试图在客户端做「半段 UTF-8 半段 GBK」的拼接修复。
6. **名单归一：有 UID 的只写 UID**。第三行 token 有三种形态：`12345/某用户`、`12345`、`某用户`。前两种写回时统一成 `12345`——改名不会让规则失效，也少一条中文走「UTF-8 → GBK」的服务端转码链路；纯用户名条目（无法反查 UID）必须原样保留，否则等于删规则。客户端若要展示名字，另存 `uid → 用户名` 本地映射，未命中回落 `UID 12345`。
7. **写回前必须先把整份配置重读一遍**（`get_block_word` 无缓存延迟，见 `AccountApi.md` §7）；只改自己要改的那一行/那一段再整份写回，**不能拿本地残缺副本覆盖**（第二行关键词在「拉黑/取消拉黑」场景里是只读的，覆盖即丢关键词）。
8. **读响应的形态坑**：`__output=8` 的配置串里可能含**真实制表符**，严格 JSON 非法，解析前需 `\t` → `\\t` 转义（同 9.4x 的宽松 JSON 预处理）；首行首字符非 `1` 视为空配置（官方 `common.js:7334-7340` 同款判据）。

**落点**：web-vite `src/api/http.ts`（`requestText` / `decodeAutoUtf8`）、`src/api/privacy.ts`（`fetchBlockConfig` / `setBlockConfig` / `normalizeBlockUsers`）。Android 侧对应 `com.nga.webapi.core.NgaCharset.decodeStrictUtf8ThenGb18030` 与 `AccountApi.blockConfigGet/Set`。

---

### 9.51 版面可见性三档与 `__output` JSON 的宽松解码（`[实测]` 2026-12-14，Android 客户端直连）

用仓库根目录两个账号（`cookies-10000001.txt` 形态的三元组）与游客身份直连 `bbs.nga.cn` 对比，确认三件事：**可见性分档**、**JSON 端点是真的 UTF-8**、**空串与字符串时间戳会把整行 decode 打断**。

1. **可见性三档**（同一端点 `GET /thread.php?fid=&page=&__output=11&__inchst=UTF8`）：
   - **公开版面**：游客 200，响应没有 `__CU`（游客没有身份），条目齐全。示例 `fid=7`（网事杂谈）。
   - **需登录版面**：游客 **403**，响应体仍是 JSON：`{"error":["1:未登录","<br/><a style=\"color:darkred\" href=\"\/nuke.php?__lib=login…\">[登录]</a> …"]}`。客户端要取 `error[0]` 前导码（`1`）并把文案里的 HTML 剥掉，归类为「未登录」而不是通用错误。
   - **需登录 + 需签到版面**（如 `fid=-7`）：带 Cookie 的两个账号实测均 200。**未签到账号的具体回执本次没有复现**（两个账号都已签到），客户端按「403/业务错误文案原样透出 + 引导登录/签到」处理，不做特判。
2. **`__output` 系列响应是真 UTF-8**：`Content-Type: text/json; charset=UTF-8`，按 GB18030 解码会得到 `娴嬭瘯鐗堥潰` 这类乱码。只有 `nuke.php` 的文本类接口才是 GB18030（9.18）。因此解码策略要按端点分档，不能全局 GB18030。
3. **`__T` 条数可以大于 `__T__ROWS_PAGE`**：实测 `fid=-7` 第一页 `__T` 39 条、`__T__ROWS_PAGE` 35。置顶帖、合集镜像帖会额外塞进来，**不能拿容量反推条数**，也不要用它算分页末尾。
4. **`topic_misc` 可能为 `null`，`topic_misc_var` 也可能整页缺席**：粉丝多的版面新响应里 34/39 行 `topic_misc` 是 `null`。模型把这类字段声明成非空 + 默认值时必须开 `coerceInputValues`，否则整行 decode 失败，而 `mapNotNull` 会把失败行**静默丢掉**（实测 39 行只剩 5 行）。
5. **合集识别主要靠 `parent`**：合集镜像行的 `parent` 只有 `{"0":fid,"2":"合集名"}`，**没有 `[1]` colTid**，且该行自身 `fid` 是**子版面 fid**（如 `-343809` 汽车俱乐部），不是当前浏览的版面。合集 id 的可靠来源仍是 `topic_misc` 字段 2 / `topic_misc_var[2]`，`parent` 只用来显示名字与跳转。
6. **`topic_misc` 是 base64（无 padding）、每 5 字节一组 = 1 字节字段号 + 4 字节大端值**：实测 `AgLQUfU` → 字段 2 = `47206901`；`AwAAAP8BAAAAIg` → 字段 3 = `255`、字段 1 = `34`（蓝 + 粗）。字段 1 是标题字体位（1 红 2 蓝 4 绿 8 橙 16 银 32 粗 64 斜 128 下划线）。
7. **值位置的 `""` 必须当 `null` 处理**：`read.php` 的 `__T.quote_to` 会给 `""`、`__U.mute_time` 给 `""`、`__T.jdata` 给字符串。数字字段收到 `""` 会让整行 decode 失败（`coerceInputValues` 只兜 `null` 不兜空串），解析前把 `:""` 归一成 `:null` 即可，默认值接住。
8. **`postdate` 可能是本地时间串**：实测某楼层 `postdate` 直接是 `"2026-08-17 16:26"`（其余楼层是 unix 秒），同一条还有 `postdatetimestamp: 1786955209` 兜底。时间字段解析要「数字优先 → `yyyy-MM-dd HH:mm[:ss]` 按 Asia/Shanghai 换算 → 0」，并以 `postdatetimestamp` 为准。
9. **`read.php` 游客可读公开主题**：`tid=47389174` 游客 200，16 楼齐全；`__U` 里除数字 uid 外还混着 `__GROUPS` / `__MEDALS` / `__REPUTATIONS` 三个非数字键，必须跳过而不是整表失败；游客视角 `username` 为 `UID:<uid>`、`avatar` 为空串。

**落点**：`NGA-WEB-API/kotlin` 的 `core/NgaClient.kt`（`DecodeMode.UTF8`、403 错误归一）、`core/LooseJson.kt`（`emptyStringToNull`）、`core/Envelope.kt`（`error` 数组形态、`JsonNull` 视为无值）、`model/NgaEpochSerializer.kt`、`model/TopicList.kt`（`TopicMisc`）。回归样本见 `kotlin/src/test/resources/nga/`。

### 9.52 版面列表的分页深度与末页判定

1. **`__ROWS` = 版面主题总数**：`thread.php` 的 `fid=7` 实测 `3770576`，一页仍只回 ~35 条；它不是可翻页条数，不能拿来做「还有几页」。
2. **行数少于 `__T__ROWS_PAGE` 不算末页**：`page=1..8` 实测行数 `48/40/35/35/35/34/35/34`，第 6 页 34 行、第 7 页又有 35 行。
3. **越界页给 `__T: null`**：`page=300` 的 `data.__T` 是 JSON `null`（`__ROWS` 不变）。当空页处理，别按解析失败报错。
4. **跨页有重复条目**（第 7 页 1 条与前页同 `tid`），客户端合并要按 `tid` 去重。
5. **末页信号只有「返回 0 行」**。

对应契约文档：`TopicListApi.md` §13。

### 9.53 `read.php?__output=8` 是 GBK，`__inchst=UTF8` 不生效

1. **响应头是 `Content-Type: text/javascript; charset=GBK`**，不是 9.51 里 `thread.php` / `forum.php` 的 `text/json; charset=UTF-8`。整包按 UTF-8 解会得到满屏 `\uFFFD`（实测一页 2542 个）。
2. **加 `__inchst=UTF8` 没有任何区别**（字节长度、替换字符数都一致），所以「`__inchst` 能统一服务端输出编码」只对 `nuke.php` 的写接口成立，读接口要按端点分档。
3. **解码档位**：UTF-8 严格优先 → 回退 GB18030（与屏蔽配置读侧 9.50 同一档），实现为 `DecodeMode.UTF8_STRICT_THEN_GB18030`。
4. **正文渲染的编码外细节**：换行是 `<br/>`、图片是相对路径 `[img]./mon_…[/img]`、表情是 `[s:a2:干杯]`（分类字母+序号）、正文里存在双层转义实体 `&amp;#160;`，渲染前要连解两轮实体。
5. **样本存储规则**：真实响应样本要存原始字节或显式注明「已转码为 UTF-8」，否则回归测试会掩盖真实编码（`read-47389174-p1.json` 就是这样埋的坑）。

对应契约文档：`TopicReadApi.md` §14。
### 9.54 「裸键补引号」必须按字符串内/外扫描（`[实测]` 2026-12-14，Android 客户端直连）

1. **坏样本**：`read.php?__output=8&tid=35183539` 在客户端稳定报 `ParseError`，但同一 URL 用 curl 直连返回 20895 字节**合法 JSON**。也就是说响应没问题，是客户端自己的「宽松 JSON」处理把响应改坏了。
2. **根因**：该响应里 `__F.custom_level` 是一个**字符串**，值本身是裸键字面量——`"[{r:100,n:\"临时盒饭\"},{r:500,n:\"跑龙套\"},…]"`（军衔档位表）。用整串正则给「`{`/`,` 后面的裸键」补引号，会连**字符串内部**的 `,n:` 一起改，往字符串里插裸 `"`，破坏引号配对，最终 `Unexpected JSON token at offset 20096: Expected end of object or comma`。
3. **正确做法**：`looseJson` 的单趟扫描器要带 `inString` / `\` 转义状态，**字符串内原样复制**，只有字符串外才补引号；「值位 `""` 归一成 `null`」同样只在字符串外判断（判定条件：`""` 之后跳过空白是 `,` `}` `]`）。正则做不到这件事，别再回退成正则版本。
4. **另一条同源事实**：`read.php` 的信封**可能没有 `error` 字段**，直接就是 `{"data":{…},"encode":"GBK","time":…}`。缺 `error` 一律按成功处理（`code=0`），不要当解析失败。
5. **回归样本**：`NGA-WEB-API/kotlin/src/test/resources/nga/read-35183539-p1.json`（已显式转码为 UTF-8，见 9.53 第 5 条），用例在 `TopicReadRealResponseTest`，`LooseJsonTest` 另有两条定点用例。
6. **顺带记录**：该贴主楼正文里出现的是**原生 emoji**（`U+1F44D`），不是 `[s:a2:…]`；提到「表情」时两种形态都要覆盖。
### 9.55 正文附件基址与表情 code 的归一（`[实测]` 2026-12-14，Android 客户端直连）

1. **附件基址**：`read.php` 的 `data.__GLOBAL._ATTACH_BASE_VIEW` 实测是 `img.nga.cn/attachments`（不带 scheme）。正文里 `[img]./mon_202612/10/x.jpg[/img]` 这类**相对路径**拼在它后面；字段缺失时用同一常量兜底（服务端目前没换过域名，但不保证）。
2. **~~图床节点同后端~~（已作废，见 9.57）**：原先 `img.nga.cn` / `img9.nga.cn` / `img.nga.178.com` 是同一附件服务，可「首个 404/超时换下一个」；2026-12-14 重测后**只剩 `img.nga.cn` 能出附件图**，轮换退化为单节点。
3. **表情 code 形态**：正文写 `[s:ac:愁]`（命名分组）或 `[s::1]`（默认分组），解析归一成 `[smile=…]` 后 **`rawParams` 带前导 `=`**：
   - `[s:ac:愁]` → `rawParams = "=ac:愁"`、`params["value"] = "ac:愁"`；
   - `[s::1]` → `rawParams = "::1"`（**两个**冒号，没有 `=`）；
   - 老形态 `[s:1]` → `rawParams = "=1"`。
   查表前要先去掉 `=`、把默认分组统一成 `:1`（`::1` → `:1`、`1` → `:1`），否则整页表情会全部降级成占位文本。
4. **表情表来源**：`NGA-BBSCODE-SMILES/data/groups.json`（265 条，`code → img4.nga.cn/ngabbs/...` 原始 URL）。web-vite 导出为 `src/utils/smiles-data.ts`，Android 侧编进 APK（`ui/bbcode/Smiles.kt`）；上游增删表情后重新导出两边。
5. **渲染侧**：`[s:*]` 是行内元素，走 `appendInlineContent` 占位 + 图片内容；未收录的表情降级成 `[表情]` 文本而不是丢弃（新版表情先落地为可见占位，避免正文缺字）。
### 9.56 版面索引的编码与层级（`nuke.php?__lib=nga_index&__act=get_all_forums`）（`[实测]` 2026-12-14，Android 客户端直连）

1. **编码是 GBK，不是 UTF-8**：这条走 `__output=1`，与 `__output=11` 系列（真 UTF-8）**不同档**。2026-12-14 游客抓包 43308 B，按 UTF-8 解出 5058 个替换字符；按 GB18030 解全部正常。客户端用「UTF-8 严格解失败再退 GB18030」的两段式（`DecodeMode.UTF8_STRICT_THEN_GB18030`）一次覆盖两类节点。
2. **整体被 `window.script_muti_get_var_store=` 包裹**，不是裸 JSON；剥壳交给 `LooseJson.normalize`（与 9.54 同一套扫壳逻辑），不要另写正则。
3. **层级三层，且每层的容器形态不定**：
   - 顶层：`data["0"].all`（也可能是 `data.all`），对象（键=分组 id）或数组；
   - 分组：`{id, name, content}`，`content` 是**子组**集合（同样对象/数组两形态）；
   - 子组：`{content}`，**通常没有 `name`**（有就显示，没有就直接铺版面项）；
   - 版面项：`{fid, name, info, nameS, bit}`，字段也可能落在数字键上（`0`=fid、`1`=name）。
4. **合集判定只能看 `stid`**：合集条目一定带 `stid`，其中一部分**没有 `fid`**、也不带 `bit`；但**也有同时带 `fid` 和 `stid` 的**——所以既不能拿「有没有 fid」判，也不能拿 `bit & 16` 判。回归用例 `ForumIndexApiTest` 已钉住「存在只有 stid 的条目」这一事实。
5. **回归样本**：`NGA-WEB-API/kotlin/src/test/resources/nga/forum_index.txt`（原始 GBK 响应**显式转成 UTF-8** 存盘，同 9.53 第 5 条的做法），用例在 `ForumIndexApiTest`（剥壳、分组/版面计数、合集形态、编码不裂、序列化往返）。
6. **客户端缓存口径**：索引放通用 `cache_entry`（`scope=forum`、`key=forum_index`），TTL 12 小时；首页显式刷新走 `force=true` 跳缓存（D20）。

### 9.57 178 域名与图床节点分工（`[实测]` 2026-12-14，Android 客户端直连）

1. **`img*.nga.178.com` 全系已失效**：`img.nga.178.com`、`img4.nga.178.com`、`img9.nga.178.com` 三个域名 curl 一律 `000`（连不上，不是 404）。附件与徽章/换脸的「178 老域名」写法必须改写，不能靠重试。
2. **网页域名的生死不一样**：`nga.178.com` 仍 301 → `https://bbs.nga.cn/`（apex 还活着）；`bbs.nga.178.com` 与 `ngabbs.com` 都是 `000`。所以「178 全死」只适用于图片与 bbs 子域，apex 仍可当跳板。
3. **附件**：只有 `img.nga.cn` 出图。同一张 `mon_202608/17/…jpg` 实测 `img.nga.cn` 200（79950 B）、`img8.nga.cn` 403、`img4.nga.cn` 404、`img9.nga.cn` 000、`img2/3/5/6/7/10/11.nga.cn` 全部 404（1698 B 错误页，是另一个后端）。
4. **静态资源（`/ngabbs/` 下）**：只有 `img4.nga.cn` 出图（`medal/260.gif` 200 `image/gif`、`face/a_sheep.png` 200 `image/png`、`post/smile/*.gif` 同域）；`img.nga.cn` / `img8.nga.cn` 对 `ngabbs/medal/…` 都是 404。
5. **客户端口径**（`ui/image/NgaImageUrl.kt`）：`NODE_HOSTS` 收敛成 `["img.nga.cn"]`；新增 `LEGACY_HOSTS` 做域名改写 —— `img.nga.178.com → img.nga.cn`、`img4.nga.178.com → img4.nga.cn`、`img9.nga.178.com → img.nga.cn`，**只换域名、路径与查询串原样保留**（历史事实：`img.nga.178.com` 与 `img.nga.cn` 本来就是同一附件后端，头像 `/avatars/…` 也走这条路）。回归用例 `NgaImageUrlTest` 已钉住三条改写与「候选只剩一个节点」。
6. **web-vite 不需要跟着改**：它把 `img.nga.178.com` 映射到 `/static/attach/`、`img4.nga.178.com` 映射到 `/static/res/`，而 nginx 后端本身就是 `img.nga.cn` / `img4.nga.cn`，所以页面上的徽章与头像仍能出图。这是「客户端直连」与「站点走代理」两条链路的根本差异：**直连必须自己换域名，代理只要映射路径**。

### 9.58 `read.php` 长响应截断与压缩无关，客户端只能「重试 + HTML 降级」（`[实测]` 2026-12-14，Android 客户端直连）

1. **不是压缩问题**：`read.php?tid=48101003&page=1&__output=8` 完整 **26788 B**，偶发只收到 **17859 B**（切在 JSON 中间，末字节非 `}`）。同一 URL 用 `Accept-Encoding: identity` 与 `Accept-Encoding: gzip` **两种都分别出现过完整与截断**，与 9.5/9.6 的「服务端瞬时异常」一致，属**概率性**截断，不是 identity/边沿节点特性。
2. **因此压缩保持开启**：不要为了规避截断而禁压缩（`Accept-Encoding: identity` 既解决不了问题，又白丢流量）。OkHttp 默认协商 gzip 并透明解压，`body.bytes()` 拿到的是解压后字节，GB18030 解码不受影响。
3. **节点无关**：`WEB_POOL` 13 个边沿 IP 逐个 `--resolve` 复现时，截断长度一致（17859 B），说明不是某一个坏节点，换 IP 重试不是解法。
4. **客户端口径（两端一致）**：完整性校验失败（JSON 解析不了 / 空 body）→ **退避重试** → 仍失败则**降级为无 `__output` 的 HTML 形态**自解析。web-vite 在 `api/topicRead.ts` 的 `requestTopic` 里做「非 JSON / HTTP 错误 / 空响应 → `fetchTopicFromHtml`」；Android 在 `TopicReadApi.readTopic` 里做「JSON 失败重试 3 次 → `TopicHtmlParser`」（结构与字段见 `TopicReadApi.md` §6 2026-12-14 补测）。业务错误（官方 `error` 文案、503、403）**不降级**，原样上抛。
5. **诊断**：失败文案带 `len=/head=/tail=`，能一眼区分「截断」与「打到了不返 JSON 的节点」。
6. **HTML 降级页同样可能被截断**：页面里没有 `postArg` / `__CURRENT_TID` 就当残缺包处理（Android 侧直接抛 ParseError），不要拿半个页面当「这页没楼」。
7. **HTML 降级页的评论/楼层补充数据**（`[实测]` 2026-12-21，`tid=37938704`、`tid=35183539`）：
   - 热评：主楼表格内 `#hightlight_for_0` 的每个 `.comment_c` 自带 `commonui.postArg.proc(...)`；楼中楼：`#comment_for_0` 的每个 `.comment_c` 同构（热评 `arg0=__<pid>`、楼中楼 `arg0=_<pid>`）。其 `signC` / `postBtnC` 实参是 `null` 而非 `$()`，不能按楼层过滤 `$()` 后的紧凑下标取，须按官方原始 arg 下标（`10=pid`、`11=type`、`13=pAid`、`14=postTime`、`15=recommend,score,score_2`、`22=atItem`）；正文/标题在 `#postcomment<arg0>` / `#postcommentsubject<arg0>`。Kotlin `TopicHtmlParser` 已解析进 `TopicPost.hotReplies` / `TopicPost.comments`（3 条热评与 JSON `hotreply`、3 条楼中楼与 JSON `comment` 对齐）；评论 proc 不提供 `from_client` / `comment_to_id` / `reply_to`。
   - 楼层 `alterinfo` 在 `#alertc<lou>` 相邻 `commonui.loadAlertInfo('<alterinfo>','alertc<lou>')`（保留首尾 `\t`）；附件在 `#postattach<lou>` 相邻 `ubbcode.attach.load('postattach<lou>','postcontent<lou>',[ {aid:'',url:'…',…} ],…)` 第 3 个实参，是**单引号 + 裸键 JS 数组**，需先把单引号字符串转 JSON 双引号字符串再调 `LooseJson.normalize`（直接 `normalize` 会把 `'` 留在值里），再交 `AttachListSerializer`；HTML 附件 `type='img'`、`url` 无 `./`。
   - 附件基址在页面变量 `__ATTACH_BASE_VIEW='img.nga.cn'`（不带 `/attachments`），补后缀后与 JSON `__GLOBAL._ATTACH_BASE_VIEW` 一致；主题头 `setDefault[1]=stid` 回填最小 `topicMisc`，`setDefault[11]=全帖回复数`、`setDefault[12]=lastpost`；楼层紧凑实参 9 是 `content_length`，时间同时回填 `postdateTimestamp`。
   - HTML 页仍不可还原：第 2 页起主题作者名 / 主题创建时间（用户表不含主题作者、该页无主楼）；`lastposter` / `lastmodify` / `digest` / `locked` / `recommend` / `quote_from` / `quote_to` / `this_visit_rows`。
8. **Android 端实现坑**：静态 `Regex` 里 `\{([^}]*)}` 在 JVM 能编，**Android ICU 直接抛 `PatternSyntaxException`**（类初始化即崩）。花括号两侧都要转义，新增正则按设备口径验一遍。

### 9.59 作者列的「注册时间」与「签名」（`[权威]` 官方 JS + web-vite 口径，2026-12-15)

- **`__U[uid].regdate`（unix 秒）**：官方 `commonui.dispUserInfo` 的 `basic()`（`read.js:2194-2201`）按 `__GP.admincheck` **二选一**——**非**管理认证用户看「注册: YY-MM-DD」（`regdate.substr(2,8)`，悬停 tip 给完整注册时间 + 最后登陆时间），管理认证用户看「发帖: N」（>9999 换 `numeric` 样式）。即**官方普通用户在楼层里看不到发帖数**。
  Android 端沿用旧 App 的「发帖 N」（7.2，<100 标红），并按 web-vite 口径**另加**「注册时长」：**不足 3 个月（90 天）才显示**，粗粒度描述「今天 / N 天 / N 个月」（web-vite `TopicReplyItem.vue` 的 `registerText`：不足 1 天 → 「今天」，不足 30 天 → 「N 天」，否则 `floor(N/30)` 「个月」；`days < 0 || days >= 90` 不显示）。
- **`__U[uid].signature`（BBCode 原文）**：官方 `commonui.postDispSign`（`read.js:1001-1060`）把签名渲染成楼层正文下方的独立容器 `postsignC`：**默认折叠**成一个「点击显示签名」按钮（双击标题也能展开），展开后 `maxHeight = 600px` 截断，超高再给「签名高度超过」按钮；签名 BBCode 用 `opt:128` + `isSig:true` 渲染；作者被 buff **113** 禁用签名时按钮显示「签名被禁用」。
  web-vite 改成「设置开关 `showSignature`（**默认关**）+ 直接展开」，位置仍是正文下方、**虚线分隔**（`.sig-sep`），非「只看」视角、非匿名楼层才显示。
  Android 端（7.9）按 web-vite：`SettingsStore.showSignature`（MMKV，默认关）+ 设置页「显示作者签名」开关；签名用轻量渲染器 `BbCodeLite`（图片/表情出占位，不走正文那套图片管线）。

### 9.60 不可见楼层的 `lou` 槽位语义（`[实测]` 2026-12-15，tid=48045991 第 3 页，Android 客户端直连）

1. **看不见的楼层整行不返回，但槽位保留**：实测 `read.php?tid=48045991&page=3&__output=8` 的 `__R` 只有 **19 行**，`lou` 为 `40..54` 与 `56..59`——**中间缺 55**；同页 `__R__ROWS_PAGE=20`、`__ROWS=1706`（总行数随时间涨，与 2026-12-10 记录的 1399 不是同一个值）。即**楼层号是固定槽位**：审核中 / 审核不通过 / 隐藏 / 已删的楼层不返回行，但槽位仍在，服务端总分页也按槽位算。
2. **本页槽位区间 = `[(page-1)*rowsPage, min(page*rowsPage-1, rows-1)]`**：第 3 页 → `40..59`（20 格），缺的 55 补占位即可。**`__ROWS` 含主楼**（主楼 `lou=0`，占第 0 格）——2026-12-10 实测的「`__ROWS=1399` 恰为最大 lou（1398）+1」与此一致。
3. **筛选视角同样按绝对 lou 槽位分页（`[实测]` 2026-12-17 更正）**：只看楼主 / 只看作者 / 只看某人（`authorid`）与匿名视角（`opt=512`）仍按主题内绝对 `lou` 槽位分页，页内缺失槽位包括被筛掉的其他用户楼层或真正不可见楼层，客户端应与全部楼层一样按槽位补占位。实测：`tid=37938704&authorid=61051965` page1 返回 `lou=0..5,7..13,15,16,18`（`__ROWS=669`、`__R__ROWS=16`），page2 返回 `lou=20..24,27..34,36..38`（`__R__ROWS=16`）；`tid=37938704&authorid=64830256` page1 `lou=0,2..19`（19 行）、page2 `lou=20,21`（2 行）、`__ROWS=22`；`tid=47523310&authorid=10000001` page1 `__ROWS=6`、`__R__ROWS=5`、`lou=0,1,2,4,5`（缺 3）、page2 仍回第 1 页。`__ROWS` 为该视角下主题槽位总数（最大 `lou`+1 口径），`__R__ROWS` 仅为当前页可见行数。web-vite `TopicReadView.vue` 的 `floorSlots` 仅非筛选视角补占位的旧逻辑与实测不符（待同步）。
4. **客户端实现**：契约层 `com.nga.webapi.model.floorSlots(posts, slotRange)` + `floorSlotRange(page, rowsPage, totalRows)`（`TopicPage.floorSlots()` 是便捷方法）；App 层 `ui/floor/FloorSlots.kt` 的 `uiFloorSlots(posts, slotRange)` 对所有视角统一按槽位补占位，配 `ui/floor/HiddenFloor.kt` 占位块（左侧 3dp 竖条 + 45° 斜纹 + 「该楼层当前不可见，可能状态为： 审核中、审核不通过、隐藏」，对齐 web-vite `.floor-hidden`）。回归样本 `nga/read-48045991-p3.json`（GB18030 整包解码后存 UTF-8），用例 `TopicReadHiddenFloorTest` + `FloorSlotTest` + `FloorSlotsTest`（含筛选视角补占位）；真机 `tid=47523310` 只看楼主 page1 2F 与 4F 之间显示 `#3 该楼层当前不可见` 占位。
### 9.61 分享 / 复制片段的 BBCode 口径（`[权威]` 官方 APP 行为 + web-vite 源码，2026-12-15）

客户端每个「页面级 / 楼层级」分享入口都要同时给「复制 BBCode」与「复制官方链接（+ 系统分享）」，五处的形态**不统一**，按下列口径拼：

| 位置 | BBCode | 官方链接 |
|---|---|---|
| 版面主题列表（fid 视图） | `[url=https://bbs.nga.cn/thread.php?fid=<fid>]<版面名>[/url]` | `thread.php?fid=<fid>` |
| 合集主题列表（stid 视图） | `[url=https://bbs.nga.cn/thread.php?stid=<stid>]<合集名>[/url]` | `thread.php?stid=<stid>` |
| 用户中心 | `[uid=<uid>]<用户名>[/uid]` | `nuke.php?func=ucp&uid=<uid>` |
| 主题（正文页页面级） | `[tid=<tid>]<主题标题>[/tid]` | `read.php?tid=<tid>` |
| 楼层（楼层 ⋯ 菜单） | `[pid=<pid>]<用户名> 在 <主题标题> 的回复 <pid>[/pid]`（可见楼层必有 `pid`，不存在回退形态） | `read.php?pid=<pid>`（或带 `to=1`） |

1. **版面 / 合集只能用 `[url=…]名称[/url]`，不能用 `[fid=]` / `[stid=]` 这类 id 标签**：官方 APP 与官方 BBCode 解析器**不支持** id 标签形式引用版面/合集（`[fid=]` 只在极旧的客户端里有残迹），粘出来在站内/官方客户端里都不会变成可点入口。以后不要再按 id 标签拼版面/合集代码。
2. **主题 / 用户 / 楼层反过来只能用 id 标签**：`[tid=]` / `[uid=]` / `[pid=]` 是官方解析器原生支持的引用形态（与 `read.php` 的 `__R[i].subject`、通知里的 `summary` 一致），不要退回 `[url=…]标题[/url]`——那样粘贴后丢了「可点引用」语义。
3. **对齐来源**：用户中心 `[uid=…]<用户名>[/uid]` 对齐 web-vite `UserCenterView.vue:193`；主题 `[tid=…]<标题>[/tid]` 对齐 `TopicReadView.vue:546`；楼层 `[pid=<pid>]<用户名> 在 <主题标题> 的回复 <pid>[/pid]` 对齐 `TopicReplyItem.vue`（与引用头 `[pid=<pid>,<tid>,<page>]` 同族，只取第一段 pid 即合法）。
4. **名称兜底**：标题/用户名/版面名为空时分别退化成 `主题 <tid>` / `UID:<uid>` / `版面 <fid>` / `合集 <stid>`，不要输出空标签。
5. **Android 落点**：全部收敛在 `NGA-ANDROID-JPC/app/src/main/java/com/nga/next/ui/common/ShareLinks.kt`（纯函数 + `ShareLinksTest` 覆盖形态断言），页面只调它，禁止各页自拼字符串。

### 9.62 链接渲染的方括号口径与主题标签剥离（`[权威]` 官方 `bbscode.js`，2026-12-19）

官方 `bbscode.js` 的 `writelink` / `[uid]` 分支渲染链接时，锚内容两端各带一个 `span.apd` 包裹的方括号（页面显示为 `[链接文字]`）；本项目原先的渲染器只输出裸文字，现统一补齐：

1. **覆盖范围**：Android 原生 Compose 渲染器（`BbCodeContent.kt`）、WebView HTML 渲染器（`NGA-BBSCODE-TO-JSON` 的 `BbsCodeHtml.kt`）、web-vite 渲染器（`BbsCodeRender.vue`）中的 `url` / `bbslink` / `tid` / `pid` / `fid` / `stid` / `uid` 链接、裸 URL 自动链接、附件与媒体降级链接；画像报告导出 HTML（`ProfileExport.kt` / `profileExport.ts`）的版面 / 主题 / 用户链接同样显示为 `[文字]`。
2. **例外**：`@提及` 保持既有约定显示 `@名字`，不加方括号；匿名/无效 `uid`（`#anony_` 或负数）非可点链接，同样不包方括号；`[pid]` 无效时退化为纯文本，不包方括号。
3. **主题标签剥离（同轮改动）**：复制 / 导出的链接型 BBCode 里，主题标题统一经 `SubjectTags.strip`（Kotlin）/ `stripSubjectTags`（TypeScript）剥掉任意位置 1~24 字的 `[***]` 话题标签并合并连续空白；剥离后为空时标题兜底为「主题」（用户名仍兜底 `UID:<uid>`，版面/合集仍兜底 `版面 <fid>` / `合集 <stid>`）。

### 9.63 镜像主题行靠 `quote_from` 识别，不是 `type` 位（`[实测]` 2026-12-24，`fid=-61285727`）

1. **镜像行**：`thread.php?fid=-61285727` 第 1 页有 `tid=48127248`、`quote_from=48081424`、`subject="[银色黎明裁判所 - Judicatory of Argent Dawn][公告] ..."`、`type=134221824`、`tpcurl="/read.php?tid=48081424"`。行自身 `tid` 是镜像 id，`quote_from` 才是原帖 tid（点击/跳转用 `quote_from`）。
2. **`type` 里没有镜像位**：`134221824 = 134217728（位 27「内容」，admin 项）+ 4096（位 12）`，同页非镜像行也带位 27（`134217824`）；官方 `forum.js:446` 以 `if(quote_from)` 渲染「镜像」标签，**不要给 type 表加镜像位**。
3. **反向字段**：原帖 `read.php?tid=48081424` 的 `__T` 给出 `fid=10, quote_to=48127248`；镜像行 `read.php?tid=48127248` 为 `fid=-61285727, quote_from=48081424, quote_to=""`。列表行只有 `quote_from`，没有 `quote_to`。
4. **客户端口径**：web-vite `utils/topicMisc.ts` 的 `isMirrorRow` / `topicRowBadges` 在列表徽章里前置「镜像」标签（`kind=info`，悬停提示「镜像主题：原帖在其他版面，点击进入原帖」）；标题前缀 `[源版面名]` 由服务端下发，原样展示。Android 与 web-vite 同源：共享模型 `TopicSummary.isMirrorRow` / `openTid` 在 `statusBadges` 里前置 `TypeBadge("mirror", "镜像", "info")`（`NGA-WEB-API/kotlin`），`TopicListScreen` 的 `topicEntryTargetOf` 与长按翻页入口统一用 `openTid`（镜像行点开原帖 `quote_from`）。详见 `TopicListApi.md` §15。

### 9.64 审核中回复的 prepare 报错码 `59` 与 `to=1` 定位失败诊断（`[实测]` 2026-12-26，`pid=888079094`）

1. **审核中楼层对作者本人仍可见、对他人整行缺失**：`tid=47928797` 第 1 页，作者账号（uid=10000001）读 `__R` 含 `pid=888079094, lou=1, type=512`（位 9=审核中）；其他账号读同一页 `__R__ROWS=19`，`pid=888079094` 不在 `__R`。`read.php?pid=888079094&to=1` 仍 302 到 `tid=47928797&page=1#pid888079094Anchor`，因此客户端会落到第 1 页却找不到该楼。
2. **prepare 会给出原因 `59:此回复正等待审核`**：`read.php?pid=888079094&__output=11` 仍回 `__T{tid:47928797,fid:-10000004,subject:"bbscode渲染测试"}`；对其他账号用对应参数发 `POST post.php?__output=8&__inchst=UTF8`（body `action=reply&fid=-10000004&tid=47928797&pid=888079094`）返回 `{"error":{"0":"59:此回复正等待审核","1":"<…view_privilege…id=-10000004…>","2":""},"data":{"__MESSAGE":{"0":59,"1":"此回复正等待审核","3":403}},"encode":"gbk"}`。详见 `PostApi.md` 的「用 prepare 反查」节。
3. **客户端口径**：`to=1` 定位后目标 pid 不在返回页，或 `read.php?pid=` 反查不到 tid 时，不直接弹通用提示；先对目标楼发一次 `action=reply` 只读 prepare（带 `fid/tid/pid`），有服务端诊断结论就展示报错（如 `59:此回复正等待审核`、`58:此回复被锁定`），过滤 `39/2048/1` 等我方状态错误后仍无结论才回退「找不到对应楼层」。Android 已接在 `ReplyDiagnosisApi.explain` + `TopicReadViewModel.explainInvisible`，覆盖正文页 `pid + to=1` 定位与 `read.php?pid=` 路由反查失败路径；共享 `Envelope.of` 同时解析 `__MESSAGE` 的纯数字码 + 文案形态（数字键对象/数组），`ReplyDiagnosisApiTest` 覆盖 HTTP 403 与仅 `data.__MESSAGE` 形态。web-vite 同步对齐：`TopicReadView.scrollAndReport`、`to=1` 解析失败、正文 `[pid]`（`BbsCodeRender.jumpToPid`）与速览弹窗（`PidPeekDialog.goToReply`）都走 `explainInvisibleReply` → `floorLocationFailureText`，展示 `服务端：<code>:<message>`，无结论回退「找不到对应楼层」。

### 9.65 画像分析版面名：作者检索行 fid 可能不在版面索引，用 `thread.php?fid=` 的 `__F.name` 解析（`[实测]` 2026-12-27，uid=43156936 / 67176872）

1. **索引缺失的版面**：`thread.php?authorid=43156936&__output=8` 的主题行 `fid=510495`、`510552` 不在 `nuke.php?__lib=nga_index&__act=get_all_forums` 索引中（合集内子版面）；`thread.php?fid=510495` 实测 `__F={"fid":510495,"name":"国服"}`、`fid=510552` `__F.name="提问求助"`，`read.php?tid=47950944` 的 `__F.name` 同为「国服」。
2. **行内 `parent` 不等于版面名**：510495 行 `parent={"0":510495,"1":44042169,"2":"国服讨论合集"}`——`[2]` 是所属合集名，`[1]` 是合集 stid；67176872 的 `fid=-195362` 回复行 `parent` 为空串。不要用 `parent[2]` 代替版面名。
3. **负 fid 是版面，不是 stid**：`fid=-195362`（少前2：追放）、`-34587507`（明日方舟…）、`-60157311`（少前:云图计划）用 `thread.php?fid=-<N>` 可拿到真实 `__F.name`；而 `thread.php?stid=195362` 返回 `__F=null`（非合集）。旧版把负 fid 先按 `stid=-fid` 查会落到「个人版面 N」兜底。
4. **客户端口径**：版面名解析顺序 = `nga_index` 索引 → 索引缺失时按 `thread.php?fid=<fid>` 取 `__F.name`（正负 fid 一视同仁，结果缓存）→ 负 fid 仍失败再按 `stid=-fid` 查合集名 → 最后才用「版面 fid」/「个人版面 stid」兜底（兜底文案不缓存、不算已解析）。web-vite 在 `stores/forumNames.ts#fetchFidName` + `ProfileAnalysisView.vue`；Android 在 `NgaProfileForumNameProvider`（`TopicListApi.forumList(fid)` 取 `forumName`）+ `ProfileAnalysisViewModel.enrichForumNames`，旧报告里已写入的「版面 fid」/「个人版面 stid」兜底文案在加载时视为未解析并回填。

### 9.66 只看作者/只看匿名视图的 `__ROWS` 与 HTML 降级 `rows` 语义（`[实测]` 2026-12-30，`tid=37938704 / 47523310`）

1. **只看作者的 `lou` 是筛选后 0 起连续序列号**（不是全帖绝对楼层号；更正 `TopicReadApi.md` §17 第 3 条）：`tid=37938704&authorid=60871278` 单页 `__ROWS=7`、7 行 `lou=0..6`；`authorid=42140880` 3 页 `__ROWS=43`（页1 `0..19`、页2 `20..39`、页3 `40..42`）；`authorid=61489912` 55 页 `__ROWS=1090`；`tid=47523310&authorid=39841854` `__ROWS=12`、`lou=0,1,2,4..11`（缺 3）。
2. **只看匿名（`pid`+`opt=512`）** 为全部匿名楼的筛选视图：`tid=37938704&pid=890503131` `__ROWS=179`、9 页、`lou` 从 0 起；但 `tid=47523310&pid=890632744&opt=512` 单行 `lou=3` 而 `__ROWS=12`（该视图自身异常，总页数 1 不受影响）。`__T.replies` 三视图恒为全帖回复数（37938704 为 227110）。
3. **HTML 降级（无 `__ROWS`）的 `rows`**：单页筛选视图（无 `__PAGE`）取 `max(末槽 lou + 1, 本页行数)` = 筛选后层数（`37938704&authorid=60871278` → 7）；**不能用 `setDefault[11]+1`**（`setDefault[11]` 是全帖楼层数，该样本 227111；旧逻辑会导致只看作者单页把分页器显示成全帖 11356 页，Android `TopicHtmlParser` 与 web-vite `parseTopicHtml` 均已修）。多页筛选视图沿用 `max((总页数-1)×rowsPage+1, 末槽 lou+1)`。筛选标记只能由请求参数（`authorid` / `anonymPid`）传入：`setDefault[3]` 是主题作者 `__T.authorid`（样本 61051965），不是筛选条件。
4. **个人版面 `__REPUTATIONS` 兜底**（更正/补充 `TopicReadApi.md` §18.5）：`tid=47523310`（`fid=-993945`）JSON `__REPUTATIONS={"-993945":{"0":"用户hjg719(993945)的声望","39841854":1749}}`，作者 `reputation` 串 `"61_284,102_240,191_45"` 不含 kind `-993945`；HTML 形态为 `{"-993945":{"39841854":"1749","0":"…"}}`（值字符串、`"0"` 在尾）。口径：串优先 → `__REPUTATIONS[kind][uid]` 兜底 → 0；解析需兼容字符串值与任意键序（Kotlin `TopicUserMeta.reputationOf` 已有；web-vite 本轮补 `reputationValues` 回退，`TopicReplyItem.vue` 取值）。详见 `TopicReadApi.md` §25。

### 9.67 楼层声望取值对齐官方 `read.js#level` / `#r`（`[权威]` 官方 JS，2026-12-30 更正 §9.66 第 4 条）

1. **官方永远只取 `__U.__REPUTATIONS` 首个枚举键**：`common.js` 的 `commonui.userInfo.setAll` 把 `__REPUTATIONS` 原样存为 `reputations`；`read.js#level` 用 `for(var k in r){ cRv=r[k][uid]; if(!cRv)cRv=0; clamp ±21000; break }`，其中 `if(k==fid)` 被注释——**当前版面 fid 不参与选种类**，也不读 `__U[uid].reputation` 串。所以 `fid=428` 这类含多套声望/子版面联动的主题会显示首个枚举手键的声望（如「手游瓜事件」），而不是 428 本版声望。
2. **首个枚举键遵循 JS 属性枚举顺序**：规范十进制数组索引键（`0..2^32-2`）按数值升序排在前面，其余字符串键（含负 fid）按插入顺序。Web `Object.keys` 天然一致；Kotlin `JsonObject.entries.firstOrNull()` 只有解析顺序，必须显式挑最小数组索引键、无索引键才取解析顺序首键。
3. **值语义**：只取 `__REPUTATIONS[首键][uid]` 表；`0` / 缺失按 0 → 官方 `if(cRv)` 不成立，**不显示声望项**（只走级别/威望分支）；超出区间按 `[-21000, 21000]` 截断；自定义等级按截断后的值匹配。官方 `#r` 的声望条遍历全部非 0 种类，同样截断 ±21000。
4. **客户端落点**：web-vite `api/topicRead.ts#parseReputationKind`（首键）与 `TopicReplyItem.vue`（仅查 `reputationValues[uid]`、截断 ±21000、0 隐藏）；Android `TopicUserTables.reputation`（`firstJsEnumerationEntry` 按 JS 顺序取首键）与 `TopicUserMeta.reputationOf`（仅查首键值表、截断 ±21000、0/缺失返回 null）、`ui/floor/FloorReputation.kt`（0 不显示）。现有紧凑排版文案（`等级名 数值` / `声望：数值`）保持不变，不新增官方 `r()` 多声望条。回归：`TopicReputationTest`、`TopicUserMetaTest`、`FloorReputationTest`。

### 9.68 用户声望明细：`__U[uid].reputation` 逗号串与种类名本地缓存（`[实测 + 设计]` 2026-12-30）

1. **原始串含义**：`__U[uid].reputation` 是该用户**全部声望种类**的扁平串 `种类id_值,种类id_值,...`（实测形如 `61_284,102_240,191_45`），不是当前版面声望；可含负数/0，顺序无业务含义。`61=N币`、`102=格里芬G.K（少女前线）`、`191=少前2：追放`。解析口径：按 `,` 拆项，每项按第一个 `_` 拆成 kind 与原始值；保留原顺序、同 kind 重复取最后一项（保留首次位置）；负 kind / 负值合法；空串与非法片段跳过；`***` 保留占位，UI 显示「未公开」。
2. **种类 id → 名称来源**：主题详情 `__U.__REPUTATIONS` 的**全部外层键**（外层键 = 声望种类 id，对象内 `"0"` = 名称），JSON 与 HTML 降级同路径都收集，即使楼层官方显示仍只取首个枚举键（§9.67）。缓存结构 `kindId -> name`（JSON 字符串键）；名称 trim、忽略空名；写入前先读旧缓存合并，新观察值覆盖旧值，避免多标签页/并发覆盖。客户端落点：Web `localStorage['nga-next:reputation-kind-names']`、Android 独立 MMKV 文件 `reputation_kinds`。不依赖 `ucp get`（无 kindId，且他人响应无 `reputation` 键）；`view_privilege` 预热暂不做。
3. **点击入口与明细展示**：楼层作者声望数值沿用官方口径（§9.67）；有数值时该文案可点击；官方数值为 0/缺失但原始 `reputation` 串非空时额外显示轻量可点击「声望」入口（如瓜版大量用户），原始串为空不显示入口。点击弹层/对话框标题「用户名 的声望」，每行「种类名（ID）」+ 数值；缓存缺失显示「声望种类 #ID」；`***` 显示「未公开」；无有效条目显示空态。
4. **两端落点**：Web `utils/reputation.ts`（解析 + localStorage 合并缓存）、`api/topicRead.ts`（`parseReputationKind` 收集全键 names 并写入，`normalizeUserContext` 生成 `reputationRaw`/`reputation`）、`components/ReputationDetailDialog.vue` + `TopicReplyItem.vue`（入口与弹窗）。Android 共享层 `model/TopicRead.kt`（`ReputationEntry` + `parseReputationEntries`）、`api/TopicUserTables.kt`（`ReputationTable.names` / `reputationNames`）、`TopicReadApi.kt` 与 `TopicHtmlParser.kt`（写入 `TopicUserMeta.reputationNames`）；App 层 `mmkv/ReputationKindStore.kt`（MMKV 合并缓存）、`viewmodel/TopicReadViewModel.kt`（解析到页后 merge）、`ui/floor/ReputationDetail.kt` + `ReputationDetailDialog.kt` + `routes/TopicReadScreen.kt`（入口与弹窗）。回归：共享层 `TopicReputationTest`、`TopicUserMetaTest`、`TopicReadApiTest`、`TopicHtmlParserTest`；App 层 `ReputationDetailTest`、`ReputationKindStoreTest`。

### 9.69 版面声望门槛基线补充版面名并按声望种类反查版面（`[设计]` 2026-12-31）

1. **基线字段**：`NGA-WEB-API/data/forum-privilege.json` 新增可选字段 `forumNames: {fid: 版面名}`，仅收录 `forums` 中出现的版面（当前 335 个），`version` 仍为 1；`forum-privilege.json` 与 `forum-privilege-raw.csv` 的原有字段和 raw CSV 格式不变。
2. **扫描脚本**：`scripts/fetch_forum_privilege.py` 在扫描时从 `get_all_forums` 的 `(fid, 版面名)` 直接生成 `forumNames`；内容比较纳入 `forumNames`（无变化不更新 `generatedAt`）。首次补充字段可由现有 raw CSV 回填，后续由每周工作流同步。
3. **有效反查口径**：客户端按「基线 + 覆盖层」合并后的有效门槛建立 `kind -> [fid]` 反向索引（覆盖层优先，空数组同样覆盖基线）；同 kind 下 fid 去重并升序；版面名优先 `forumNames[fid]`，缺失或为空时兜底「版面 #fid」。覆盖层不新增版面名字段，避免扩大 localStorage / MMKV 体积。
4. **展示与跳转**：声望明细弹窗（Web `ReputationDetailDialog.vue`、Android `ReputationDetailDialog.kt`）在每种声望主行下方另起一行并缩进列出该 kind 关联的全部版面入口（可点击）；无关联版面不渲染第二行（如无门槛引用的 `N币` 61）。点击关闭弹窗并跳到对应版面主题列表（Web 路由 `topic-list` / `/forum/:fid`；Android 复用 `TopicReadScreen.onOpenForum`，可兼容负数 `fid`）。

### 9.70 版面声望门槛扫描与种类名缓存扩展（`[实测 + 设计]` 2026-12-31，更正 §9.68 名称缓存口径）

1. **`view_privilege` 发布主题声望条件**：只取权限页标题含「可以发布主题」的分段，语法为 ``声望`名称(kind)`不少于门槛``；同段多条为 AND 关系（实测 `fid=-61285727` 要求 `[[91,-500],[-61285727,0]]`），门槛可为负数；「大于 / 超过 N」归一为门槛 `N+1`；不同版面可共用同一声望种类 ID；无声望要求或该段缺失时门槛为空。全量实测 376 个有效版面（含负 fid 游戏版）：全部有该段，335 版有要求（340 条，其中 5 版多条件），仓库保存 242 个非派生种类 ID（要求中出现 265 个种类 ID，含 24 个 uid 派生个人声望种类）。
2. **uid 派生个人声望名不入库**：`kind < 0` 且名称匹配 `^用户.*\((\d+)\)的声望$` 且 uid 等于 `-kind`（如 `用户笨猫汤(61285727)的声望(-61285727)`）不写入种类名缓存（含旧缓存清理与历史 `__U.__REPUTATIONS` 解析），展示时按 `uid = -kind` 查询用户名拼回 `用户{username}({uid})的声望（{kind}）`，查不到回退「声望种类 #ID」。人工确认内置 `61 = N币`。
3. **仓库基线数据与每周同步**：脚本 `NGA-WEB-API/scripts/fetch_forum_privilege.py` 先 `get_all_forums` 再限流遍历 `view_privilege`（`__output=11&__inchst=UTF8`，匿名可用），输出 `NGA-WEB-API/data/forum-privilege.json`（`{version,generatedAt,counts,forumNames,kinds,forums}`，`forumNames` 见 §9.69，`forums[fid]` 为 `[kind,threshold]` 数组）与 `NGA-WEB-API/data/forum-privilege-raw.csv`（仅 `fid,forum_name,topic_section` 三列，原始文本留档）。GitHub Actions `NGA-WEB-API - 版面声望门槛同步`（`forum-privilege-sync.yml`）每周日 14:00 UTC（北京时间周日 22:00；2026-12-31 更正，原 20:00 UTC）自动扫描并提交入 main，内容不变不更新 `generatedAt`；该工作流例外直接提交 main。
4. **客户端存储口径（两端一致）**：权限页解析结果写本地覆盖层（同 fid 覆盖旧值，空列表也覆盖表示门槛取消），读取覆盖层优先、仓库基线兜底；种类名同时并入 §9.68 种类名缓存（过滤派生名）。Web 基线构建时 import JSON，覆盖层写 localStorage `nga-next:forum-reputation-cache` 并用 `CompressionStream('gzip')` + base64（`gz:` 前缀）压缩保存，不支持时退化 `raw:` 原文；Android 基线经 Gradle `syncForumPrivilegeAsset` 复制到生成 assets，启动时由 `ForumReputationStore.init` 读取并注入 `ReputationKindStore.setBaseline`，覆盖层写独立 MMKV `forum_reputation`。回归：共享层 `ForumReputationParseTest`、`TopicReputationTest`、`TopicHtmlParserTest`、`TopicReadApiTest`；Android `ReputationKindStoreTest`、`ForumReputationStoreTest`、`ReputationDetailTest`；Web `utils/forumPrivilege.ts` + `utils/reputation.ts`。

### 9.71 `read.php` HTML 降级 `__CUSTOM_LEVEL` 行尾无分号（`[实测]` 2026-12-31，更正 `TopicReadApi.md` §6）

1. **HTML 页的 `__CUSTOM_LEVEL=[…]` 行尾没有分号**：实测样本（`read-37938704-author-60871278-p1.html`、`read-37938704-author-42140880-p1.html` 第 271 行）该行写完 JSON 数组后直接换行接 `__AUTO_TRANS_FID`，不存在 `;`；解析须按行结束且分号可选，不能要求 `;`（否则 Android 共享层 `TopicHtmlParser.CUSTOM_LEVEL_RE` 无匹配，HTML 降级 `customLevels` 恒为空）。
2. **两端落点**：web-vite `parseTopicHtml` 用 `/__CUSTOM_LEVEL=(.+?);?\s*$/m` 本就能解析无分号行；Android 共享层 `TopicHtmlParser` 改为 `Regex("""__CUSTOM_LEVEL\s*=\s*(\[.*])[ \t]*;?[ \t]*$""", RegexOption.MULTILINE)`，并补 `TopicHtmlParserTest` 断言样本解析出 21 档（首档 `3000/智能AI(过去式)`，末档 `-21000/妹妹酱`）。

### 9.72 `get_all_forums` 漏版面：用 `thread.php` 的 `__F.sub_forums` 补齐声望门槛扫描目标（`[实测 + 设计]` 2026-12-31）

1. **问题与实测**：`get_all_forums`（`__output=11`）剔合集去重后 376 个版面，会漏掉部分子版面——`fid=-61285727`（手游瓜事件）在索引中，但其子版面 `fid=428`（手机 网页游戏综合讨论）不在；428 的 `view_privilege` 正常（要求 `[[91,-500],[-61285727,0]]`）。
2. **`thread.php` 的子版面形态**：`thread.php?fid=<fid>&__output=11&__inchst=UTF8` 响应 `data.__F.sub_forums` 为 dict（匿名可用、与 `view_privilege` 无关，不依赖 UA）；key 为 `t<stid>`（合集）或 `<fid>`（版面），value 为 `[id, name, desc|null, mirrorId, bit]`（`__output=8` 为数字键对象 `{"0".."4"}`）。**合集判据：key 以 `t` 开头 ⟺ `bit & 16`**（全量 376 个版面扫描 689 条合集两种判据完全一致；合集 bit 取值 542/2590/24，版面 bit 2606/40/4654/558）。合集条目没有独立权限页（`view_privilege` 返回 `56:版面ID不存在` 404），必须排除；不要按名称含「合集」判断（`541 游戏专版/合集`、`573 游戏评分合集` 等是真版面 fid）。版面名可能含 HTML 实体（如 `King&#39;s Raid`、`福袋提问&amp;…`），与 `get_all_forums` 同风格，原样入库。
3. **匿名扫描结果**：376 个索引版面逐个请求 `thread.php`，362 个 200、**14 个稳定 403 `1:未登录`**（`-60252908 -40530437 -7955747 -5944654 -4760591 -2371813 -2081117 -1513130 -373173 -103330 -7 678 843 847`，间隔 2s 重测仍 403；它们的 `view_privilege` 均 200）。200 版面共给出 570 条非合集子版面条目、去重 468 个 fid，其中 **298 个不在 `get_all_forums`**；对这 298 个再展开又得 9 个新 fid（`768 510356 510538 777 510581 510591 -63708427 510447 510454`），510447 再带出 510459（第 4 层，之后无新增），**匿名闭包共 684 个版面（376 + 308）**。新增 298 个版面的 `view_privilege` 全部 200、全部有「可以发布主题」段、264 个有声望要求，新增非派生种类名 10 个（55 洪门神功、81 魔兽世界电影、89 Pokemon Go、101 游戏评分、151 骑马与砍杀2: 霸主、8 猎人、210 美妆种草、241 玛娜希斯回响、288 LGUltraGear、296 金庸群侠传）。
4. **403 版面的 Cookie 兜底**：匿名 403 时带 Cookie 重试一次，均返回 200，且能发现匿名看不到的子版面（如实测 `-7` 网事杂谈 29 个（含 `-522474 体育综合讨论`、`-1742851 青玉巫婆的小屋` 等）、`843` 国际新闻 1 个（`510429 国际新闻杂谈`）、`-2081117` 游戏王 2 个（`765 游戏王:决斗链接`、`840 游戏王：大师决斗`）；`704 生活万象` 的子版面再含 `706 大时代`、`845 老贴存档`）。**Cookie 只在 thread.php 匿名 403 后使用，不用于全量请求**；仍 403 则放弃（仅计 `subforum_unauth`，不计失败）。工作流 `forum-privilege-sync.yml` 通过环境变量 `NGA_COOKIE` 读取并传入 `${{ secrets.NGA_COOKIE }}`（本地 nginx 反代可用 `--cookie-mode x-nga-account` 改发 `X-Nga-Account`）。
5. **脚本与输出变化**：`NGA-WEB-API/scripts/fetch_forum_privilege.py` 在 `get_all_forums` 后做 BFS 子版面展开（`--max-depth` 默认 6、`--no-subforums` 关闭、`--fid` 精确模式不展开），新增统计 `subforum_requests/subforum_ok/subforum_cookie_requests/subforum_cookie_ok/subforum_unauth/subforum_notfound/subforum_failed`；名称合并以 `get_all_forums` 优先、子版面名补缺（`forumNames` 覆盖新增 fid）；`counts` 增加 `subForums`（子版面补充数量），`version` 仍为 1；`forum-privilege-raw.csv` 格式不变。工作流 `timeout-minutes` 45 → 90（请求量约翻倍：约 684 次 thread.php + 684 次 view_privilege）。

### 9.73 发帖/编辑 `hidden` 三态与 prepare 隐藏态回显（`[实测]` 2026-12-31，更正 `PostApi.md`「发帖选项核准」旧口径）

1. **三态语义**：`hidden` 为纯整数 `0`=不改变 / `1`=隐藏（仅版主可见）/ `2`=取消隐藏；**不传等同不改变**，客户端「未改动不下发」。官方 `post.js` 的 `o_hidden` 勾选对 new/reply/quote/modify 四种表单都渲染；2026-12-31 产品口径为允许回复/引用勾选隐藏（贴条 `comment=1` 不透传）。
2. **实测（`pid=892203652`，`tid=48157607`、`fid=-993945`，`/api/post.php?__output=8&__inchst=UTF8`）**：初始 `post_type=0`、`if_hidden` 缺失；`hidden=1` → 成功，回读 `post_type=514(=512+2)` 且 `if_hidden="1"`，正文逐字节一致；不传 `hidden` → `post_type=514`、`if_hidden="1"` 保持原态；`hidden=2` → `post_type=512`、`if_hidden` 缺失。编辑后 `post_type` 停在 `512`（bit9 审核标记），**不能用 `post_type == 0` 判未隐藏**，回显取 `if_hidden == "1" || (post_type & 2) != 0`（优先 `if_hidden`）。`prepare` 与提交共用发言间隔限流（`39:你在N秒后方可发言`）。
3. **两端落点**：共享层 `PostApi.PostHidden(NOT_CHANGE=0/HIDDEN=1/CANCEL=2)`、`PostOptions.hidden` 改为枚举、`putOptions` 仅在非 `NOT_CHANGE` 且非贴条时下发、`PreparedModify.hidden` 回显、`TopicReplyApi.send` 对回复/引用透传 `hidden`；Web `src/api/post.ts` 新增 `hiddenParamOf(initiallyHidden, checked)`、`PrepareInfo.hidden`、`sendPost` 透传（删除未勾选也发 `hidden=2` 的旧逻辑），`PostForm.vue` 四种表单均显示「隐藏内容，仅版主可见」并按初始态回显；Android `ui/post/PostOptionsDialog.kt` 同款 `hiddenParamOf`、`EditViewModel.initiallyHidden` 回显并默认勾选、`PostViewModel`/`QuickReplyViewModel` 提交折算。回归：`PostApiTest`、`TopicReplyApiTest`、`PostOptionsTest`、`EditViewModelTest`、`PostViewModelTest`。新主题/新建回复带 `hidden=1` 的服务端回读尚未实测。