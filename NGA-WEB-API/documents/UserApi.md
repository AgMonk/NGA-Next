# UserApi（用户信息）

> 对应 Kotlin 文件：`<本地源码>/kotlin/nga-web-api/src/main/kotlin/com/gin/nga/api/UserApi.kt`（`UserApi.kt:28-130`）
> 主要官方 JS 来源：`NGA-OFFICIAL-JS/data/common.js:192-204,283-291`；`NGA-OFFICIAL-JS/data/ucp.js:163-169,342-344,398-409,426-427,438-467,586-600`；`NGA-OFFICIAL-JS/data/bbscodeSpec.js:238-345`；`NGA-OFFICIAL-JS/data/bbscode.js:829,833,842`；`NGA-OFFICIAL-JS/data/notification.js:79`；`NGA-OFFICIAL-JS/scripts.json:3,6,27`。已检查 `armory.js`、`aipi.js`、`scripts.json` 所列其余脚本，未发现本组其它 NGA PHP 接口（`armory.js` 主要访问外部游戏 API）。
> 来源标记：`[权威]` 官方 JS；`[次要]` Kotlin；`[实测]` 本地只读请求；`[待确认]` 证据不足。**2026-12-07 已实测 `info`（#3，UA 对照实验）**；其余接口仍为静态推导，写操作**未执行实测**。
> 公共鉴权、Cookie 占位符与错误形态见 `00-conventions.md:31-44,149-176,173-176`；`doRequestIfErr` 规则见 `lib.js:367-399`。

## 接口清单

| # | 接口 | 方法 | 路径 | 来源 | 契约状态 |
|---:|---|---|---|---|---|
| 1 | 用户发布的主题 `listTopic` | GET | `/thread.php` | `[权威]`（仅链接）+ `[次要]` | 请求行为未在 JS 中直接发起 |
| 2 | 用户发布的回复 `listReply` | GET | `/thread.php` | `[权威]`（仅链接）+ `[次要]` | 请求行为未在 JS 中直接发起 |
| 3 | 用户信息 `info` | GET | `/nuke.php` | `[权威]` + `[次要]` | `lite`/`__output` 差异待确认 |
| 4 | 用户信息（HTML 模式）`infoHtml` | GET | `/nuke.php` | `[次要]`（`[权威]` 仅链接） | 解析依赖 Kotlin 拦截器 |
| 5 | 曾用名 `oldName` | GET | `/nuke.php` | `[权威]` + `[次要]` | `[实测]` 两位置皆可 |
| 6 | 最近主题 `recentTopic` | GET | `/nuke.php` | `[次要]` / `[待确认]` | JS 证据在注释块中 |
| 7 | 获取头像 `getAvatar` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 静态推导 |
| 8 | 设置头像 `setAvatar` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 写操作，未执行实测 |
| 9 | 用户声望查询 `userReputationGet` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 静态推导 |
| 10 | 获取用户备注 `remarkGet` | GET | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 静态推导；版主专属（bot 返回权限不够） |
| 11 | 添加用户备注 `remarkAdd` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 版主专属，bot 无权限 |
| 12 | 删除用户备注 `remarkDel` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 版主专属，bot 无权限 |
| 13 | 游戏资料 `getGameInfo` / `authYs4funGameInfo` | POST | `/nuke.php` | `[权威]`（Kotlin 已覆盖） | 静态推导；回包字段未实测 |
| 14 | 创建个人版面 `userForumCreate` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 写操作，未执行实测 |
| 15 | 最近访问记录 `userLogRecent` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 管理权限，静态推导 |

---

## 1. 用户发布的主题 `listTopic` `[次要]`（`[权威]` 仅链接证据）

**来源**：`[次要]` `UserApi.kt:38-44`（`@GET(thread.php)`，`authorid/fid/page/recommend`）；`[权威]` `ucp.js:426` 生成链接 `/thread.php?authorid=<UID>`，未发现官方 JS 用脚本直接请求。
**请求**：`GET /thread.php?authorid=<UID>[&fid=<FID>][&page=<PAGE>][&recommend=<0|1>]`。
**`__output`**：官方 JS 链接未带；Kotlin 拦截器补 `11` 仅为客户端行为（`QueryParameterInterceptor.kt:20-23`）。官方契约值待确认，不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `authorid` | long | 是 | query | 用户 ID | — | 作者筛选 | `[权威]` `ucp.js:426`；`[次要]` `UserApi.kt:40` | 静态推导 |
| `fid` | long | 否 | query | 版面 ID；负数含义未确认 | — | Kotlin 可空 | `[次要]` `UserApi.kt:41` | 待确认 |
| `page` | int | 否 | query | 正整数 | 页 | 未观察到 `pageSize` | `[次要]` `UserApi.kt:42` | 待确认 |
| `recommend` | int | 否 | query | Kotlin 注释称“只包括精华帖”，具体取值未确认 | — | 官方 JS 链接未传 | `[次要]` `UserApi.kt:35,43` | 待确认 |
| `__output` | string/int | 否 | query | 未确认 | — | Kotlin 补 `11` 非服务端契约 | `[次要]` `QueryParameterInterceptor.kt:20-23` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/thread.php?authorid=<UID>'
```
**响应结构示意（静态推导，未实测）**：`NgaResponse<TopicListBody>`（`UserApi.kt:44`）；`TopicListBody.kt:18-44` 列出 `__CU`、`__F`、`__ROWS`、`__T__ROWS_PAGE`、`__T`，`TopicInfoSimple.kt:18-59` 列出 `tid/fid/subject/type/authorid/postdate/quote_from`。`thread.php` 顶层 `data/time` 见 `00-conventions.md:113-141`。
**错误**：按 `lib.js:367-399`；本接口无 JS 直接请求分支。

---

## 2. 用户发布的回复 `listReply` `[次要]`（`[权威]` 仅链接证据）

**来源**：`[次要]` `UserApi.kt:53-59`（`@GET(thread.php)` + `searchpost=1`，`authorid/fid/page`）；`[权威]` `ucp.js:427` 生成链接 `/thread.php?searchpost=1&authorid=<UID>`。
**请求**：`GET /thread.php?searchpost=1&authorid=<UID>[&fid=<FID>][&page=<PAGE>]`。
**`__output`**：待确认；Kotlin 补 `11` 仅为客户端行为。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `searchpost` | int | 是 | query | `1` | — | 切换为回复搜索 | `[权威]` `ucp.js:427`；`[次要]` `UserApi.kt:54` | 静态推导 |
| `authorid` | long | 是 | query | 用户 ID | — | 作者筛选 | `[权威]` `ucp.js:427`；`[次要]` `UserApi.kt:56` | 静态推导 |
| `fid` | long | 否 | query | 版面 ID | — | Kotlin 可空 | `[次要]` `UserApi.kt:57` | 待确认 |
| `page` | int | 否 | query | 正整数 | 页 | Kotlin 可空 | `[次要]` `UserApi.kt:58` | 待确认 |
| `__output` | string/int | 否 | query | 未确认 | — | Kotlin 补 `11` 非服务端契约 | `[次要]` `QueryParameterInterceptor.kt:20-23` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/thread.php?searchpost=1&authorid=<UID>'
```
**响应结构示意（静态推导，未实测）**：Kotlin 声明 `NgaResponse<TopicListBody>`（`UserApi.kt:59`），但 `searchpost=1` 时 `data` 中回复相关键（如 `__R`）的具体结构未在 Kotlin 模型中展开，待确认。
**错误**：按 `lib.js:367-399`；本接口无 JS 直接请求分支。

---

## 3. 用户信息 `info` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:201-204`（`__API.userInfo`：`/nuke.php?__lib=ucp&__act=get&lite=js` + `uid`/`username`）；`[次要]` `UserApi.kt:68-79`（`__lib=ucp&__act=get&__output=8`，`uid`/`username`）。
**请求**：`GET /nuke.php?__lib=ucp&__act=get&lite=js[&uid=<UID>][&username=<NAME>]`（JS）；Kotlin 版本为 `GET /nuke.php?__lib=ucp&__act=get&__output=8[&uid=...][&username=...]`。
**`__output`**：`[权威]` JS 未传 `__output`，传 `lite=js`；`[次要]` Kotlin 固定 `8`。官方契约值待确认，不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `ucp` | — | 模块名 | `[权威]` `common.js:204`；`[次要]` `UserApi.kt:72` | 静态推导 |
| `__act` | string | 是 | query | `get` | — | 动作名 | `[权威]` `common.js:204`；`[次要]` `UserApi.kt:73` | 静态推导 |
| `lite` | string | 否（仅 JS） | query | `js` | — | Kotlin 未传；是否影响响应形态待确认 | `[权威]` `common.js:204` | 待确认 |
| `__output` | string/int | 否（仅 Kotlin 显式） | query | `8`（Kotlin） | — | 与 JS 的 `lite=js` 关系待确认 | `[次要]` `UserApi.kt:71` | 待确认 |
| `uid` | long | 否（二选一） | query | 用户 ID | — | 与 `username` 二选一；均非空时 Kotlin 注释称以 `uid` 为准 | `[权威]` `common.js:202,204`；`[次要]` `UserApi.kt:63,77` | 静态推导 |
| `username` | string | 否（二选一） | query | 用户名 | — | JS 以 `&username=` 拼接，未显式编码 | `[权威]` `common.js:203-204`；`[次要]` `UserApi.kt:78` | 编码方式待确认 |

**请求示例（静态推导，未执行实测；官方 JS 形态）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=ucp&__act=get&lite=js&uid=<UID>'
```
**响应结构示意（`[实测]` 2026-12-07：UA 对照实验，2 样本 × 4 UA × 2 形态）**：

**`User-Agent` 是本接口返回完整信息的必要条件**（见 `00-conventions.md` 3.2/D5 修正）：

| User-Agent | 结果（两个样本 uid 一致） |
|---|---|
| `NGA_WP_JW` | 200，`username`=**真实用户名**（`HetmesAskalana` / `沐雨易风`），约 1688 字节 / 39 字段 |
| 浏览器 Chrome UA | 200 但 `username`=**`UID<uid>` 匿名化**（如 `UID61051965`），约 1143 字节——**部分信息缺失** |
| 无 UA / `curl/*` | **503 空响应** |

- `lite=js`（JS 形态）与 `__output=8`（Kotlin 形态）均可用且数据相同；`lite=js` 与 `__output=8` 可叠加（未观察到冲突）。
- **503 是频率限制而非 UA 拒绝**：`__lib=ucp&__act=get` 连续请求（约 8 次/分钟级）触发 503 空响应，冷却约 90 秒恢复；UA 差异需在限流窗口外对照。**`[实测]` 2026-12-10 补充**：主题页逐楼查 `ipLoc` 时，600ms 与 1s 间隔都可能打出 503（限流窗口与请求内容无关）；客户端策略为「1s 一次 + 撞上 503 整队冷却 5s、该 uid 重试最多 3 次」，实测把前两次请求强制 503 后，重试间隔 5.7s / 5.0s，第 3 次成功即恢复 1s 节奏。实现见 web-vite `utils/ipLoc.ts`。
- 响应结构与静态推导一致：`NgaResponse<SingleData<UserDetail>>`，`data["0"]` 含 39 字段（`username/uid/more_info/userForum/reputation/...`）。
- **范围限定**：UA 匿名化目前仅在 `__lib=ucp&__act=get` 观察到；`thread.php`/`read.php` 的 `__T[].author`、`__U[].username` 在浏览器 UA 下实测返回真实用户名，不受影响。

**按 `username` 反查 uid（`[实测]` 2026-12-09，见 `00-conventions.md` 9.25.1）**：`__lib=ucp&__act=get&username=<URL编码用户名>` 可用——实测 `username=月弧` 返回 `uid=553117` 的用户对象，`__output=11` 与 `__output=8` 均有效（`__output=8` 为 GBK 字节直出，HTTP 层按 GB18030 解码）。⚠️ 返回的 `username` 字段被服务端**匿名化**为 `UID<uid>`（`"UID553117"`），故该途径**只能用于取 uid**，不能用于回显用户名。用途：官方 HTML 中的 `func=ucp&username=<NAME>` 形态链接可据此解析出 uid 再站内化（权限页实测不下发该形态，仅帖子正文 `[@名字]` 会）。

**`newpm` 字段语义（`[实测]` 2026-12-09，两账号多轮，见 `00-conventions.md` 9.19）**：`data["0"].newpm` **不是**未读私信条数，**也不是**当日可发起新私信的次数/标志。实测取值仅 `0`/`1`；仅查询自己时返回，他人查询（带 Cookie 查另一 uid）该字段缺失。与私信未读会话数（`bit & 2`）不相关：main `newpm=1` 而未读会话 0，bot `newpm=0` 而初始未读会话 2；读完全部未读会话后未读归零、`newpm` 仍为 1。与发起配额无关：`newpm=0`/`1` 账号均能成功 `act=new`，发起前后 `newpm` 不变。仅观察到「收到新私信后 `newpm` 由 0 变 1」的时间相关性。判定为 Discuz 系「是否有新私信」的 **0/1 提醒标志位**（与字段名一致），清零时机未确认（`act=read`/`act=list` 不清零）。客户端不得将其当作「未读私信数」展示。

**`money` 字段语义（`[实测]` 2026-12-09，两账号）**：单位为**铜币**（**不是** N 币、也不是「元」）。官方 JS `commonui.calc_money`（`commonSpec.js`，GBK 解码后原文）给出权威换算：

```js
commonui.calc_money = function (c){
  c = parseInt(c,10);
  var g = Math.floor(c / 10000), s = Math.floor(c / 100) - g * 100, h ='', t = ''
  c = c - g * 10000 - s * 100;
  if (g){ t+=g+'金币 '; ... }
  if (s){ t+=s+'银币 '; ... }
  if (c){ t+=c+'铜币 '; ... }
  return "<span title='"+t+"'>"+h+"</span>"
}
```

即 **金币 = floor(铜/10000)、银币 = floor(铜/100) - 金币×100、铜币 = 余数**（100 铜 = 1 银，100 银 = 1 金）。实测样本：main（uid 10000001）`money=82719` → `8 金币 27 银币 19 铜币`；测试用户乙（uid 10000003）`money=85778` → `8 金币 57 银币 78 铜币`。官方 `ucp.js:206` 以 `commonui.calc_money(_U.money)` 渲染该字段（标签「钱」）。**注意**：`N 币` 是**道具商店计价单位**（`func=item` 的 `trade_bit&1` 分支，与本字段无关），二者不可混用——前端此前把 `money` 标为「N 币」是**错误标签**。参考前端实现 `ts-nga-local/src/network/types/Money.ts`（`parseMoney`：`gold=floor/10000`、`silver=floor/100 % 100`、`copper=%100`），与官方换算等价。

**`medal` 字段语义（`[实测]` 2026-12-09，两账号 + read.php 交叉验证）**：**逗号分隔的徽章 sub_type ID 列表**（**不是**数字、**不是**徽章数量）。实测样本：main `medal=260`（字符串 `"260"`）；林恩_Lynnsky `medal="423,260"`；测试用户乙 `medal="362,234"`。与 `read.php` 的 `data.__U[uid].medal` 完全一致（同一字段）。徽章的**名称/说明/图标**需另查 `func=item&act=info`（见 `ItemApi.md` §1，`types=2,<subType>[,2,<subType>...]` **成对逗号分隔**），返回 `data["0"]["2_<subType>"] = {name, dscp, icon, permission_buy_store}`；`dscp` 形如「徽章注释: 连续签到一年」，前端展示时剥离「徽章注释:」前缀。`read.php` 的 `data.__U.__MEDALS` 也带徽章表（`{"260":{"0":"260.gif","1":"一周年","2":"连续签到一年","3":260}}`），但仅覆盖该帖出现过的用户，不能替代 `item info`。

**`ipLoc` 字段语义（`[实测]` 2026-12-09，uid=10000001 → `"广西"`）**：`data["0"].ipLoc` 为**IP 属地（省级）**字符串，官方客户端在用户卡中展示；字段缺失时表示无属地数据（如匿名/无记录）。Kotlin `UserDetail.kt:48` 有 `@JsonAlias("ipLoc") ipLocation` 别名。主题详情页逐楼展示 IP 属地时应注意 `ucp` 限流（约 8 连发/90s）：客户端需串行 + 内存缓存。
**`[实测]` 2026-12-10：去掉 `__output` 并不能规避 503**——`__lib=ucp&__act=get&uid=<UID>&__inchst=UTF8`（无 `__output`）与带 `__output=8` 的连发曲线完全一致：均前 4 次 200、第 5 次起 503，6 秒后的下一轮同样第 5 次起 503；且无 `__output` 返回的是 **HTML 外壳页（约 1899 字节、`text/html; charset=GBK`）**，`<body>` 内容只有一个裸 `Array`，既无 `script_muti_get_var_store` 包装也无 `ipLoc`/`uid` 字段，**无法用于取属地**。结论：限流只与 `__lib=ucp&__act=get` 端点有关，与 `__output` 无关。**要避开该限流应改用 `func=ucp` 的 HTML 形态**（见 §4 实测：30 次连发无 503 且带 `ipLoc`），web-vite 已切换。
**错误**：按 `lib.js:367-399`；`data.__MESSAGE` 提升为顶层 `message` 是 Kotlin 行为（`00-conventions.md:149-157`）。

---

## 4. 用户信息（HTML 模式）`infoHtml` `[次要]`（`[权威]` 仅链接证据）

**来源**：`[次要]` `UserApi.kt:87-97`（`@GET(nuke.php)` + `StaticQuery(func=ucp)`、`StaticQuery(HTML_MODE,"")`）；`QS.kt:18-21` 明确 `HTML_MODE` 是“非实际参数名”；`QueryParameterInterceptor.kt:20-23` 在存在 `HTML_MODE` 时不补 `__output`；`UserInfoResponseInterceptor.kt:24-41` 从 HTML 中用 `__UCPUSER =({...})` 提取 JSON。官方 JS 使用 `/nuke.php?func=ucp&uid=...` 作为页面链接（`bbscode.js:829,833,842`、`notification.js:79`），未发现脚本直接请求该 HTML 模式。
**请求**：`GET /nuke.php?func=ucp[&uid=<UID>][&username=<NAME>]`；Kotlin 侧另带内部标记 `HTML_MODE`（非服务端契约参数）。
**`__output`**：待确认；Kotlin 故意不补 `11`，服务端按 HTML 模式返回。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | query | `ucp` | — | 旧式功能分发 | `[权威]` 链接 `bbscode.js:842`；`[次要]` `UserApi.kt:90` | 静态推导 |
| `HTML_MODE` | string | 否 | query（Kotlin 内部标记） | `""` | — | QS 注释称非实际参数名 | `[次要]` `QS.kt:18-21`、`UserApi.kt:91` | 待确认 |
| `uid` | long | 否（二选一） | query | 用户 ID | — | 与 `username` 二选一 | `[权威]` 链接 `bbscode.js:829,842`；`[次要]` `UserApi.kt:95` | 静态推导 |
| `username` | string | 否（二选一） | query | 用户名 | — | JS 用户链接使用 `encodeURIComponent` | `[权威]` `bbscode.js:842`；`[次要]` `UserApi.kt:96` | 静态推导 |
| `__output` | string/int | 否 | query | 未确认 | — | Kotlin 拦截器 suppressing 默认值 | `[次要]` `QueryParameterInterceptor.kt:20-23` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?func=ucp&uid=<UID>'
```
**响应结构示意（静态推导，未实测）**：服务端返回 HTML；Kotlin 捕获 `__UCPUSER ={...}` 并包装为 `{"data":{"0":{...}},"time":<unix_seconds>}`（`UserInfoResponseInterceptor.kt:26-34`），再按 `SingleData<UserDetail>` 解析。原 HTML 与 JSON 字段未经官方 JS 请求验证。
**错误**：按 `lib.js:367-399`；HTML 模式解析失败时 Kotlin 注入 `"null"`（`UserInfoResponseInterceptor.kt:26`），这不是服务端响应。

**`[实测]` 2026-12-10：该形态不受 `ucp get` 的频率限制**（参考项目 `ts-nga-local/src/network/types/User.ts:174` 正是用 `var __UCPUSER =(.+);` 解析此形态）：
- **无限流**：`nuke.php?uid=<UID>&func=ucp` 30 次**无间隔**连发全部 200（单次约 210ms，总计 6.4s）；对照同端点 JSON 形态（`__lib=ucp&__act=get&__output=8`）连发第 5 次即 503，去掉 `__output` 亦为第 5 次起 503。
- **响应**：`text/html; charset=GBK`，约 11.5–13KB（同一 uid 的 JSON 形态仅 952B，约 12 倍）；正文含 `var __UCPUSER ={...};`（单行 JSON，可按花括号配平截取，不可用 `.+;` 正则，签名里含 `;`/`}`）。
- **字段**：该 JSON 含 `ipLoc`（实测 `uid=666120` → `"北京"`、`uid=65715782` → `"浙江省"`），与 JSON 形态同值；另含 `uid/username/group/memberid/bit/regdate/sign/...`。
- **客户端取舍**：web-vite 逐楼取 IP 属地改用此 HTML 形态（3 路并发，20 楼约 0.9s 填满、19 个请求全 200），失败时才回退 JSON 形态；实现见 `api/user.ts: fetchIpLoc` + `utils/ipLoc.ts`。

**`[实测]` 2026-12-14：Kotlin 侧同口径实现（`UserApi.ipLocation` + `core/UcpUserHtml.kt`）**：

- 请求 `GET /nuke.php?func=ucp&uid=<UID>`，**不传 `__output`**（该形态靠 HTML 判断，补上反而可能拿 JSON 信封）；响应按 GB18030 整包解码。
- 提取 `var __UCPUSER ={...};` 用**花括号配平**扫描（跳过字符串内的 `{`/`}`，处理 `\"` 转义），不能用 `.+;` 正则——签名里会出现 `;`、`}`。
- 取 `ipLoc` 字段；只有页面**缺 `__UCPUSER`**（异常页/游客化）或 HTML 请求失败时**回退** `ucp get`（`__lib=ucp&__act=get&__output=11`，吃 8 次/90s 限流），逐楼批量场景不应依赖兜底。`[实测]` 2026-12-17：页面已解析出 `__UCPUSER` 但无 `ipLoc`/为空串时代表该用户无属地，直接返回 `null`，**不再**回退 JSON——否则会对同一用户连续发两次查询并白耗限流窗口（web-vite `fetchIpLoc` 同口径）。
- 客户端策略：Android 正文页（7.7）按设置开关启用，**串行逐个查** + 持久缓存（`ip_trace` 3h 命中 / `cache_entry` scope=`user`）；实现见 `data/IpTraceRepository.kt` + `data/UserRepository.kt`。`[实测]` 2026-12-17：`__UCPUSER` 与 JSON `ucp get` 字段集一致（本次实测 `uid=41318649` 两者 33 个键完全相同，仅 `more_info` 对象/数组、`medal`/`userForum` 类型差异由 `UserDetail` 反序列化兜底），Android 的 `ipLocationCached` 因此直接以 `infoHtml` 一次请求同时写入 `ip` 与资料缓存——正文页查过属地的作者点进用户中心直接命中资料缓存，不再并发/重复发 `ucp get`，轨迹表也只留一条。
- **同一请求可顺带取用户名**（`[实测]` 2026-12-10）：`__UCPUSER.username` 即当前登录视角下该 uid 的用户名（例：`uid=67264989` → `DTPOfD`、`uid=666120` → `Vincero`），故「只有 uid 的站内页面」（如 `/user/:uid/topics`）用它回填面包屑，不必额外调 `ucp get`；游客视角该字段被匿名化为 `UID<uid>`/`UID:<uid>`，此类占位串应视为查询失败。实现见 `api/user.ts: fetchUcpUsername`（按 uid 进程内缓存 + 在途复用）。

---

## 5. 曾用名 `oldName` `[权威]` `[次要]`

**来源**：`[权威]` `ucp.js:163-169`（`__NUKE.doRequest2('u',__API._base+'__lib=ucp&__act=oldname&__output=3','uid',_U.uid)`）；`[次要]` `UserApi.kt:104-113`（`@GET(nuke.php)`，`__lib=ucp&__act=oldname`，`uid` query）。
**请求**：`[权威]` 官方 JS 经 `doRequest2` 生成 POST 表单（`common.js:55-68`、`lib.js:1235-1251`）：URL 含 `__lib=ucp&__act=oldname&__output=3`，`uid` 在表单；`[次要]` Kotlin 为 GET，全部在 query。
**`__output`**：`[权威]` JS 显式 `3`；Kotlin 未指定，拦截器补 `11` 仅为客户端行为。官方契约以 `3` 为准。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query（URL） | `ucp` | — | 模块名 | `[权威]` `ucp.js:167`；`[次要]` `UserApi.kt:107` | 静态推导 |
| `__act` | string | 是 | query（URL） | `oldname` | — | 动作名 | `[权威]` `ucp.js:167`；`[次要]` `UserApi.kt:108` | 静态推导 |
| `__output` | string/int | 是（JS） | query（URL） | `3` | — | JS 显式指定 | `[权威]` `ucp.js:167` | 静态推导 |
| `uid` | long | 是 | body（JS）/query（Kotlin） | 用户 ID | — | `[实测]` 2026-12-10：query 与表单两种位置都返回同一结构 | `[权威]` `ucp.js:168`；`[次要]` `UserApi.kt:112` | 已实测 |

**请求示例（静态推导，未执行实测；官方 JS 形态）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'uid=<UID>' \
  'https://bbs.nga.cn/nuke.php?__lib=ucp&__act=oldname&__output=3'
```
**响应结构示意（`[实测]` 2026-12-10，uid=17601424，经 `/api-1` 转发端点、`__output=11`）**：
```json
[[{"time": 1680179991, "username": "苗尚青"}]]
```
- **两层数组**：外层按 uid 分组（一次可查多个 uid，对应 Kotlin `List<List<OldName>>`），内层是该用户的曾用名列表；改名多次时内层多条。
- `time` = 该名字的**截止时间**（unix 秒，`1680179991` → `2023-03-30 20:39`），`username` = 曾用名。
- 未改过名的用户返回空数组（内层为空 / 外层为空），不报错。
- **入口可见性**：`ucp get` 用户对象的 `usernameChanged` 非 0 才代表该用户改过名（官方 `ucp.js:160` 用同一标记决定是否显示「改名」链接）；客户端据此决定是否发起本请求，避免给未改名用户多打一次 `ucp`（503 频率限制）。
- 实测链路：`nukeRequest('ucp','oldname',{uid})`（`__output=11` + `__inchst=UTF8`）可用；`uid` 放 query 亦可（`doRequest2` 官方形态是放表单），两种位置都返回同一结构。
- web-vite 实现：`src/api/user.ts: fetchOldNames()` + `UserInfo.usernameChanged`，界面在 `views/UserCenterView.vue` 的基本信息下方「曾用名（N）」区块，逐条展示「名字（至 YYYY-MM-DD HH:mm）」。失败（含 503）静默不展示，不影响用户中心主体。
**错误**：`error[0]` 由 `lib.js:367-377` 处理；JS 未做额外分支。

---

## 6. 最近主题 `recentTopic` `[实测]`（2026-12-11 确认接口形态；原 `[次要]` / `[待确认]`）

**来源**：`[次要]` `UserApi.kt:120-129`（`@GET(nuke.php)`，`__lib=load_topic&__act=load_topic_by_uid&uid`）；`[权威]` 证据位于注释块 `ucp.js:438-467`，其中 URL 为 `/nuke.php?__lib=load_topic&__act=load_topic_by_uid&uid=<UID>&raw=1` 且读取 `d.data[0]`；因整体被 `/* ... */` 注释，不能视为当前生效的官方契约。
**请求**：`GET /nuke.php?__lib=load_topic&__act=load_topic_by_uid&uid=<UID>&raw=1`（注释代码）；Kotlin 未带 `raw`。
**`__output`**：**必须显式传**（`[实测]` 2026-12-11）：`11` → UTF-8 JSON（推荐）、`8` → GBK JSON；**不传则返回整页 HTML**（NGA 登录/框架页，无法解析）。`raw=1`（注释块形态）返回 `window.script_muti_get_var_store={…}` 的 JSONP 壳，同样可用但需剥前缀。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `load_topic` | — | 模块名 | `[权威]` 注释 `ucp.js:443`；`[次要]` `UserApi.kt:123` | `[实测]` |
| `__act` | string | 是 | query | `load_topic_by_uid` | — | 动作名 | `[权威]` 注释 `ucp.js:443`；`[次要]` `UserApi.kt:124` | `[实测]` |
| `uid` | long | 是 | query | 用户 ID | — | 缺省回 `参数错误` | `[权威]` 注释 `ucp.js:443`；`[次要]` `UserApi.kt:128` | `[实测]` |
| `raw` | int | 否 | query | `1`（仅注释代码） | — | 旧式输出参数：`raw=1` 回 JSONP 壳 `window.script_muti_get_var_store={…}` | `[权威]` 注释 `ucp.js:443` | `[实测]` |
| `__output` | string/int | 是（实测） | query | `11`（UTF-8 JSON，推荐）/ `8`（GBK JSON）；不传记为 HTML | — | Kotlin 拦截器补 `11` 与实测一致 | `[次要]` `QueryParameterInterceptor.kt:20-23` | `[实测]` |

**请求示例（Kotlin 形态，静态推导，未执行实测）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=load_topic&__act=load_topic_by_uid&uid=<UID>'
```
**响应结构（`[实测]` 2026-12-11，uid=10000001 共 35 条）**：

- `__output=11`：`{"data":[[{…},{…}]], "time": <unix 秒>}` —— `data[0]` 是**数组**；条目字段实测为 `tid`、`fid`（可为负，个人版面 `-10000004`）、`subject`、`type`（观测值 `0/2/4/32/64/544/8192`）、`postdate`（unix 秒）、`quote_from`（0 = 非引用）、`authorid`、`recommend`（观测 `"recommend"`）。
- `__output=8`：`{"data":{"0":{"0":{…},"1":{…}}}, "time": …}` —— `data` 是「分组 → 索引 → 条目」两层 map，`data[0]` 为索引 map（`for…in` 两种形态都成立，与 `ucp.js:451` 一致）；subject 为 GBK 原文，需按 §1.3 解码。
- 顺序：严格按 `postdate` 降序；**无分页**（追加 `page=2` 返回与首页字节数相同的同一批 35 条，`page` 被忽略）。
- 截断：`ucp.js:457` 的 `if(i++>10)break` 只展示前 11 条，属于**前端截断**，不是接口上限（接口给全量）。
- 缺 `tid` 的条目（注释块 `else` 分支只显示 `subject` 灰字）本次未出现，保留原判断待后续观察。
**错误**：缺 `uid` → `{"error":["参数错误"], "time": …}`；**匿名（不带登录态 Cookie）不报错，返回空 `{"data":[[]]}`** —— 使用方必须区分「登录态失效」与「该用户确实没有主题」（二者的 JSON 形态相同）。
**与 Kotlin 的差异**：`List<LinkedHashMap<Int, TopicInfoSimple>>`（`UserApi.kt:129`）对应 `__output=11` 的 `data`（外层数组、内层 `data[0]`），字段别名与 `TopicInfoSimple.kt:18-59` 一致。

### 6.1 双形态实测补充（2026-12-14，Kotlin 已实现 `UserApi.recentTopics`）

同一端点 `__output=11` 在**同一天、同一账号、同一 Cookie** 下返回过两种 `data` 形态，客户端必须都吃：

| 形态 | 原文片段 | `Envelope.data`（JsonObject?） |
|---|---|---|
| A 对象 | `{"data":{"0":{…},"1":{…}},"time":…}` | 非空，直接是数字键 map |
| B 数组包 map | `{"data":[{"1":{…},"2":{…}}],"time":…}` | **null**（element 是 JsonArray），首个元素才是数字键 map |

- B 形态的键**可能从 `1` 起**（没有 `0`），任何「取 `data[0]`」的写法都会拿不到条目；
- 只判 A 形态的实现在 B 下会**静默返回空列表**（真机现象：用户中心「最近」tab 空白，而 curl 有 6 条）；
- 取值口径：`env.data ?: (env.array?.firstOrNull() as? JsonObject)`，再 `values` 逐条映射；
- `recommend` 是**字符串** `"recommend"`（不是数字/布尔）→ 用 `TopicSummary` 严格反序列化会抛，必须逐字段取值；
- 条目**无作者名**（只有 `authorid`）→ `author` 填 `UID<uid>` 兜底，否则列表行作者列为空。

---

## 7. 获取头像 `getAvatar` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `common.js:283-287`（`__API.getAvatar`：`{u:this._base,a:{__lib:'set_avatar',__act:'get',uid,raw:3}}`）；`u` 为字符串 + `a` 对象时走 POST 表单（`lib.js:1182,1235-1251`）。
**请求**：`POST /nuke.php?`，表单字段 `__lib=set_avatar`、`__act=get`、`uid`、`raw=3`。
**`__output`**：未传；`raw=3` 不能视为 `__output` 契约。官方契约值待确认。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | body | `set_avatar` | — | 模块名 | `[权威]` `common.js:285` | 静态推导 |
| `__act` | string | 是 | body | `get` | — | 动作名 | `[权威]` `common.js:285` | 静态推导 |
| `uid` | long | 是 | body | 用户 ID | — | — | `[权威]` `common.js:283,285` | 静态推导 |
| `raw` | int | 否 | body | `3` | — | 旧式输出参数 | `[权威]` `common.js:285` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__lib=set_avatar' \
  --data-urlencode '__act=get' \
  --data-urlencode 'uid=<UID>' \
  --data-urlencode 'raw=3' \
  'https://bbs.nga.cn/nuke.php'
```
**响应结构示意（静态推导，未实测）**：官方 JS 未解析字段；头像地址可见于用户信息的 `avatar` 字段（`SimpleUserInfo.kt:14-39`，`[次要]`），该接口的具体 `data` 结构待确认。
**错误**：按 `lib.js:367-399`。

---

## 8. 设置头像 `setAvatar` `[权威]`（Kotlin 未覆盖，**已实测 9.12**）

**来源**：`[权威]` `common.js:288-291`（`__lib=set_avatar&__act=set&uid&avatar&disable&raw=3`）；调用方 `imgEdit.js:1420-1428`（上传头像后的持久化步骤）。
**请求**：`POST /nuke.php`，表单字段如下（x-www-form-urlencoded，通过 iframe form submit 发送）。
**`__output`**：未传；`raw=3` 为旧式输出参数。
**bot uid 10000002 实测成功**：与 `uploadbase func=upload`（`ResourceApi.md#12`）配合完成完整闭环（上传→持久化→验证→avatar="" 清空恢复）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | body | `set_avatar` | — | 模块名 | `[权威]` `common.js:290` | 已实测 |
| `__act` | string | 是 | body | `set` | — | 动作名 | `[权威]` `common.js:290` | 已实测 |
| `uid` | long | 是 | body | 用户 ID | — | — | `[权威]` `common.js:288,290` | 已实测 |
| `avatar` | string | 是 | body | 头像值 | — | 来自 uploadbase 返回的 `data.url`（如 `|.a/10000002_0.jpg?n`，带开头 `|` 也可）；清空传空字符串 | `[权威]` `common.js:288,290` | 已实测 |
| `disable` | string | 否 | body | 假值转 `''` | — | 管理员设他人头像时传入禁止重设天数（如 `3`/`7`/`15`/`30`/`60`），普通设置传 `''` | `[权威]` `common.js:288` | 已实测（空值） |
| `raw` | int | 否 | body | `3` | — | 旧式输出参数 | `[权威]` `common.js:290` | 已实测 |

**请求示例（bot 实测成功，UA=`NGA_WP_JW`，2026-12-08）**：
```bash
# 持久化刚上传的头像（avatar 值来自 uploadbase func=upload 返回的 data.url）
curl -sS -X POST \
  -H 'User-Agent: NGA_WP_JW' \
  -H 'Referer: https://bbs.nga.cn' \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  --data-urlencode '__lib=set_avatar' \
  --data-urlencode '__act=set' \
  --data-urlencode 'uid=<UID>' \
  --data-urlencode 'avatar=|.a/10000002_0.jpg?n' \
  --data-urlencode 'disable=' \
  --data-urlencode 'raw=3' \
  'https://bbs.nga.cn/nuke.php'
# → <script>window.script_muti_get_var_store={"data":{"0":"操作成功 需等待缓存更新"},"time":<ts>}</script>

# 清空头像恢复
curl -sS -X POST \
  -H 'User-Agent: NGA_WP_JW' -H 'Referer: https://bbs.nga.cn' \
  -H 'Cookie: ngaPassportUid=<UID>; ...' \
  --data-urlencode '__lib=set_avatar' --data-urlencode '__act=set' \
  --data-urlencode 'uid=<UID>' --data-urlencode 'avatar=' \
  --data-urlencode 'disable=' --data-urlencode 'raw=3' \
  'https://bbs.nga.cn/nuke.php'
```

**响应结构示意（`[实测]`）**：HTML 包裹的 JSON `{"data":{"0":"操作成功 需等待缓存更新"},"time":<ts>}`。**需要等 2-3 秒缓存更新后**，再调用 `setAvatarGet edit=1`（`ResourceApi.md#10`）才能看到头像列表变化。

**关键约束**：**本接口本身不处理图片上传**，只持久化 uploadbase 已上传好的相对路径。完整流程见 `ResourceApi.md#12` 两节闭环说明。`avatar` 参数接受 `uploadbase` 返回的原始值（含开头 `|`、结尾 `?n` 占位），服务端自行解析。

**错误**：按 `lib.js:367-399` 公共规则；bot 实测未触发业务错误。

---

## 9. 用户声望查询 `userReputationGet` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `ucp.js:342-344`（`doRequest2` 传 `__lib=user_reputation&__act=get&uid=<UID>&user=<INPUT>&raw=3`）；回调读取 `d.data[0]`，错误时读 `d.error[0]`。
**请求**：`POST /nuke.php?`，表单字段 `__lib/user_reputation`、`__act=get`、`uid`、`user`、`raw=3`。
**`__output`**：未传；官方契约值待确认。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | body | `user_reputation` | — | 模块名 | `[权威]` `ucp.js:344` | 静态推导 |
| `__act` | string | 是 | body | `get` | — | 动作名 | `[权威]` `ucp.js:344` | 静态推导 |
| `uid` | long | 是 | body | 用户 ID | — | 查询对象 | `[权威]` `ucp.js:344` | 静态推导 |
| `user` | string | 是 | body | 用户名或用户 ID | — | 输入框内容；与 `uid` 的关系（查询对象/来源）待确认 | `[权威]` `ucp.js:339,344` | 待确认 |
| `raw` | int | 否 | body | `3` | — | 旧式输出参数 | `[权威]` `ucp.js:344` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__lib=user_reputation' \
  --data-urlencode '__act=get' \
  --data-urlencode 'uid=<UID>' \
  --data-urlencode 'user=<USER_NAME_OR_ID>' \
  --data-urlencode 'raw=3' \
  'https://bbs.nga.cn/nuke.php'
```
**响应结构示意（静态推导，未实测）**：`d.data[0]` 为可展示的声望数据（`ucp.js:343`），具体类型未确认；Kotlin 的 `Reputation.kt`、`ReputationMap.kt` 是用户信息解析模型，不能直接当作本接口响应契约。
**错误**：`d.error[0]` 优先展示（`ucp.js:343`），与 `lib.js:367-377` 一致。

---

## 10. 获取用户备注 `remarkGet` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `common.js:198-200`（`__API.remarkGet`：`/nuke.php?__lib=user_remark&__act=get&raw=1&uid=<UID>`，`u` 为字符串 → GET 脚本请求）。
**请求**：`GET /nuke.php?__lib=user_remark&__act=get&raw=1&uid=<UID>`。
**`__output`**：未传；`raw=1` 不能视为 `__output` 契约。官方契约值待确认。
**实测受限（2026-12-08）**：`user_remark` 为**版主专属**能力；bot 普通账号返回 `{"error":{"0":"权限不够"}}`，普通账号无法闭环。**9.13 节补充**：版主账号（demo_mod，uid 10000004，**Old God 组** gid=66）`remarkGet` 同样返回 `{"error":{"0":"权限不够"}}`——**权限层级高于版主组（疑似超管）**，当前持有账号均无法闭环。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `user_remark` | — | 模块名 | `[权威]` `common.js:199` | 静态推导 |
| `__act` | string | 是 | query | `get` | — | 动作名 | `[权威]` `common.js:199` | 静态推导 |
| `raw` | int | 否 | query | `1` | — | 旧式输出参数 | `[权威]` `common.js:199` | 待确认 |
| `uid` | long | 是 | query | 用户 ID | — | 被备注用户 | `[权威]` `common.js:198,199` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=user_remark&__act=get&raw=1&uid=<UID>'
```
**响应结构示意（静态推导，未实测）**：官方 JS 未逐字段解析；Kotlin 的 `UserRemarkDeserializer.kt` / `UserRemark.kt` 用于用户信息内的 `remark` 字段解析，不能确认是本接口结构。
**错误**：按 `lib.js:367-399`。

---

## 11. 添加用户备注 `remarkAdd` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `common.js:192-193`（`__API.remarkAdd`：`u:this._base`，`a:{__lib:'user_remark',__act:'add',uid,remark,pub}`）。
**请求**：`POST /nuke.php?`，表单字段同上。
**`__output`**：未传；官方契约值待确认。
**权限实测（9.14）**：`user_remark` 为**版主专属功能**（UI 标注"版主可见,用户信息备忘"）。bot 普通账号 uid 10000002 调用 add/get 均返回 `{"error":{"0":"权限不够"}}`，无法用普通账号完成写闭环；错误形态与 `common.js` 一致（`error` 信封）。**9.13 节补充**：版主（Old God 组）`remarkAdd` 返回**站点 HTML 框架页**（区别于 get 的 JSON 权限错误）——权限层级高于版主组。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | body | `user_remark` | — | 模块名 | `[权威]` `common.js:193` | 静态推导 |
| `__act` | string | 是 | body | `add` | — | 动作名 | `[权威]` `common.js:193` | 静态推导 |
| `uid` | long | 是 | body | 用户 ID | — | 被备注用户 | `[权威]` `common.js:192,193` | 静态推导 |
| `remark` | string | 是 | body | 备注文本 | — | — | `[权威]` `common.js:193` | 静态推导 |
| `pub` | int/string | 否 | body | 真值传 `1`，否则 `''` | — | JS 用 `pub?1:''` | `[权威]` `common.js:192,193` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__lib=user_remark' \
  --data-urlencode '__act=add' \
  --data-urlencode 'uid=<UID>' \
  --data-urlencode 'remark=<REMARK_TEXT>' \
  --data-urlencode 'pub=1' \
  'https://bbs.nga.cn/nuke.php'
```
**响应结构示意（静态推导，未实测；不代表成功）**：官方 JS 未解析返回字段；成功结构未确认。
**错误**：按 `lib.js:367-399`。

---

## 12. 删除用户备注 `remarkDel` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `common.js:195-196`（`__API.remarkDel`：`__lib=user_remark&__act=del&uid&rid`）。
**请求**：`POST /nuke.php?`，表单字段同上。
**`__output`**：未传；官方契约值待确认。
**权限实测（9.14）**：同 `remarkAdd`，`user_remark` 为版主专属；bot 普通账号调用返回 `{"error":{"0":"权限不够"}}`，无法完成写闭环。**9.13 节补充**：版主（Old God 组）同样无权限，`rid` 参数（备注 ID）无法实测取得。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | body | `user_remark` | — | 模块名 | `[权威]` `common.js:196` | 静态推导 |
| `__act` | string | 是 | body | `del` | — | 动作名 | `[权威]` `common.js:196` | 静态推导 |
| `uid` | long | 是 | body | 用户 ID | — | 被备注用户 | `[权威]` `common.js:195,196` | 静态推导 |
| `rid` | long | 是 | body | 备注 ID | — | JS 参数名为 `id` | `[权威]` `common.js:195,196` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__lib=user_remark' \
  --data-urlencode '__act=del' \
  --data-urlencode 'uid=<UID>' \
  --data-urlencode 'rid=<REMARK_ID>' \
  'https://bbs.nga.cn/nuke.php'
```
**响应结构示意（静态推导，未实测；不代表成功）**：官方 JS 未解析返回字段；成功结构未确认。
**错误**：按 `lib.js:367-399`。

---

## 13. 游戏资料 `getGameInfo` / `authYs4funGameInfo` `[权威]`（Kotlin 已覆盖）

**来源**：`[权威]` `bbscodeSpec.js:230-245,341-345`（`ubbcode.skzyArmory.get`：`__NUKE.doRequest2('u','nuke.php?__lib=auth_ys4fun&__act=get_game_info&__output=3','uid',uid,'key',key,'game_id',128)`）；回调取 `d.data[0]` 中的 `current_hero_info_list`。
**请求**：`POST /nuke.php?__lib=auth_ys4fun&__act=get_game_info&__output=3`，表单字段 `uid`、`key`、`game_id`。
**`__output`**：`[权威]` 显式 `3`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query（URL） | `auth_ys4fun` | — | 模块名 | `[权威]` `bbscodeSpec.js:341` | 静态推导 |
| `__act` | string | 是 | query（URL） | `get_game_info` | — | 动作名 | `[权威]` `bbscodeSpec.js:341` | 静态推导 |
| `__output` | string/int | 是 | body（doRequest2 参数） | `3` | — | JS 显式指定 | `[权威]` `bbscodeSpec.js:341` | 静态推导 |
| `uid` | long | 是 | body | 用户 ID | — | JS 先做 `uid|0`，为 0 时不发请求 | `[权威]` `bbscodeSpec.js:232-234,342` | 静态推导 |
| `key` | string | 是 | body | 调用方传入的 key | — | 为空时不发请求 | `[权威]` `bbscodeSpec.js:233-234,343` | 待确认 |
| `game_id` | int | 是 | body | `128` | — | JS 固定值；其它取值待确认 | `[权威]` `bbscodeSpec.js:344` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__output=3' \
  --data-urlencode 'uid=<UID>' \
  --data-urlencode 'key=<KEY>' \
  --data-urlencode 'game_id=128' \
  'https://bbs.nga.cn/nuke.php?__lib=auth_ys4fun&__act=get_game_info'
```
**响应结构示意（静态推导，未实测）**：`data[0]` 为资料对象，包含 `current_hero_info_list`（`bbscodeSpec.js:242-250`）；列表元素字段未完整展开，待确认。
**错误**：JS 用 `try/catch` 包住 `d.data[0]` 读取并 `console.log`（`bbscodeSpec.js:239-246`），未显式调用 `doRequestIfErr`；通用 `error` 形态仍按 `lib.js:367-377`。

**Kotlin 实现（15.6）**：
- 方法：`UserApi.authYs4funGameInfo(uid: Long, key: String, gameId: Int = 128): GameInfo`；请求 `/nuke.php?__lib=auth_ys4fun&__act=get_game_info&__output=3`，表单字段 `uid` / `key` / `game_id`（`__lib`/`__act`/`__output` 在 query，与 JS URL 串一致）。
- 模型：`model/GameInfo.kt`（`GameInfo` + `GameHero`）；已知字段具名承载，`data[0]` 原始 JSON 保留在 `raw`，缺字段 / 多键 / 坏角色条目容错不崩。
- 测试：`api/GameInfoApiTest.kt` 5 条——query 与表单字段断言、数组与数字键对象两种角色列表、错误信封抛 `ApiError`、缺 `data[0]` 抛 `ParseError`、缺字段 / 坏条目容错。
- 未实测风险：成功回包字段全集、`key` 来源、`game_id` 其它取值；真机闭环前按静态推导口径使用。

---

## 14. 创建个人版面 `userForumCreate` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `ucp.js:398-409`（`__NUKE.doRequest({u:{u:__API._base+'__output=3',a:{__lib:'user_forum',__act:'create'}},...})`）。
**请求**：`POST /nuke.php?__output=3`，表单字段 `__lib=user_forum`、`__act=create`。
**`__output`**：`[权威]` URL 中显式 `3`。
**未执行实测**：写操作，未发起请求。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | body | `user_forum` | — | 模块名 | `[权威]` `ucp.js:402` | 静态推导 |
| `__act` | string | 是 | body | `create` | — | 动作名 | `[权威]` `ucp.js:402` | 静态推导 |
| `__output` | string/int | 是 | query（URL） | `3` | — | JS 显式指定 | `[权威]` `ucp.js:402` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__lib=user_forum' \
  --data-urlencode '__act=create' \
  'https://bbs.nga.cn/nuke.php?__output=3'
```
**响应结构示意（静态推导，未实测；不代表成功）**：`data[0]` 是 JS 函数定义字符串，前端 `eval` 后调用（`ucp.js:403-407`）；不应把该字符串当作普通 JSON 对象。
**错误**：`d.error[0]` 直接告警（`ucp.js:408-409`），与 `lib.js:367-377` 一致。

**`userForum` 字段语义与个人版面访问形态（`[实测]` 2026-12-09，见 `00-conventions.md` 9.19）**：`info` 响应的 `userForum` 为**数字键对象 `{0: fid, 1: 名称}`**（如 `{"0":-10000004,"1":"示例版面"}`，fid=-uid；无个人版面时为空字符串 `""`）。个人版面主题列表官方形态为 **`thread.php?fid=<负数 fid>`**（`ucp.js:385`）——**负 fid 属于 `fid=` 形态，不是合集 `stid=`**（通用层 `-547859` 的「负数含义未确认」就此定论）。`[实测]`（UA=`NGA_WP_JW`）`thread.php?fid=-10000004&__output=8&page=1&order_by=lastpostdesc` 返回 200，`__F.name="示例版面"`、`__T` 35 行/`__ROWS=112`——web-vite `fetchForumList` 现有 `fid=` 传参对个人版面直接可用；客户端收藏（`forum_favor2`）对负 fid 同样必须用 `fid=`，不得沿用合集的 `stid=` 编码。

---

## 15. 最近访问记录 `userLogRecent` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `ucp.js:586-600`（`__lib=admin_log_search&__act=user_log_recent&uid&raw=3`）；前端 `doRequestIfErr` 后 `eval('var y = '+d.data[0])`，再以 `y(uid,d.data[1])` 渲染。
**请求**：`POST /nuke.php?`，表单字段同上。界面条件 `ifS` 表明需要相应权限（`ucp.js:585-586`）。
**`__output`**：未传；`raw=3` 不等于已确认的 `__output`。官方契约值待确认。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | body | `admin_log_search` | — | 模块名 | `[权威]` `ucp.js:588` | 静态推导 |
| `__act` | string | 是 | body | `user_log_recent` | — | 动作名 | `[权威]` `ucp.js:589` | 静态推导 |
| `uid` | long | 是 | body | 用户 ID | — | 查询对象 | `[权威]` `ucp.js:590` | 静态推导 |
| `raw` | int | 否 | body | `3` | — | 旧式输出参数 | `[权威]` `ucp.js:591` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__lib=admin_log_search' \
  --data-urlencode '__act=user_log_recent' \
  --data-urlencode 'uid=<UID>' \
  --data-urlencode 'raw=3' \
  'https://bbs.nga.cn/nuke.php'
```
**响应结构示意（静态推导，未实测）**：`data[0]` 为 JS 代码字符串，`data[1]` 为渲染参数（`ucp.js:597-598`）；普通 JSON 字段未确认。
**错误**：`doRequestIfErr` 处理（`ucp.js:593-596` → `lib.js:367-399`）。

---

## 待确认项

1. `listTopic`/`listReply` 在官方 JS 中仅为页面链接，未作为脚本请求；`recommend`、`fid`、`page` 的实际语义与分页边界未确认。
2. `info` 中 JS 使用 `lite=js`、Kotlin 使用 `__output=8`；~~`lite` 是否影响响应结构以及 `__output=8` 是否为官方契约待确认~~。`[实测]`（2026-12-07）两种形态均可用且数据相同，可叠加；见 #3 UA 对照实验。**9.15 节补充**：`__output=11`（Kotlin 拦截器默认）亦有效。
3. `infoHtml` 的 `HTML_MODE` 是 Kotlin 内部标记（`QS.kt:18-21`），服务端是否接受该参数、以及 `__UCPUSER` HTML 结构待确认。
4. `oldName` 官方 JS 经 `doRequest2` 走 POST 表单，Kotlin 为 GET；服务端是否同时支持两种方法待确认。
5. `recentTopic` 的官方 JS 证据位于注释块（`ucp.js:438-467`），当前是否仍可用待确认；`raw=1` 与 `__output` 关系未定义。
6. `user`/`key`/`user_reputation` 等字段在官方 JS 中来自输入框或调用方，取值范围与编码方式未确认。
7. 多个官方 JS 接口使用 `raw=1/3` 而非 `__output`；本文未把 `raw` 推导为 `__output` 值。
8. 写操作（头像、备注、个人版面）均未闭环：备注族（#10/#11/#12）已确认版主专属，普通账号返回 `权限不够`；头像与个人版面仍未实测，成功响应与业务错误码未验证。
9. `ucp.js` 中的登录/绑定/解绑等 `login` 模块请求（`ucp.js:719-918`）属于认证模块，未纳入本文件。
10. **`User-Agent` 硬依赖**（`[实测]` 2026-12-07）：`info` 接口浏览器 UA 下 `username` 匿名化为 `UID<uid>` 且响应缺字段，无 UA/curl 直接 503——**客户端必须使用 `NGA_WP_JW`**；其他接口（thread/read）未观察到 UA 依赖。另注意 `__lib=ucp` 有频率限制（约 8 次连续请求后 503，冷却约 90 秒）。

> `[实测]` 2026-12-10（补充）：`ucp get` 的 `follow` 字段是**「当前登录者是否关注该用户」**（1/0，看自己时缺失），不是关注数；关注数用 `follow_num`（仅本人可见）。详见 `00-conventions.md` §9.41 ⑤。

**`__output=11` 的 `data` 是数组（`[实测]` 2026-12-14，Android 客户端直连 + 1440p 设备）**：`nuke.php?__lib=ucp&__act=get&uid=10000003&__output=11` 返回 `{"data":[{"uid":10000003,...}],"time":...}`——`data` 是**单元素数组**，不是 `data["0"]` 数字键对象（那是 `__output=8` 的形态）。按对象取 `data` 会直接抛 `ParseError`，真机用户中心整页显示「解析失败（ucp get data）」。客户端统一用「数组下标或数字键都能取第 0 个」的访问器；矩阵与两端口径见 `00-conventions.md` §9.59。另：`__output=11` 下用户信息比 `__output=8` 多 `group`（用户组名，如「助手」）字段，可直接展示。

**`username=` 反查同样是数组，且本次 `username` 未匿名化（`[实测]` 2026-12-14）**：`nuke.php?__lib=ucp&__act=get&username=Demonsist&__output=11&__inchst=UTF8`（UA `NGA_WP_JW`）返回

```json
{"data":[{"uid":42812857,"username":"Demonsist","gid":39,"group":"学徒","ipLoc":"江苏省","posts":102,"follow_by_num":1,...}],"time":1797253479}
```

三点差异要记住：

| 项 | 实测结论 | 影响 |
| --- | --- | --- |
| `data` 形态 | 单元素数组（与按 uid 取一致） | 按 `data` 当对象取 `uid` 会 `ParseError`，App 侧表现为「解析失败（ucp get user）」；必须兼容数组 |
| `username` 字段 | **原样回显**（本例即 `Demonsist`），未见 §6.1 中 2026-12-09「`username=月弧` → `UID553117`」的匿名化 | 反查可以顺带回显；但客户端仍只取 `uid`，不依赖该字段（防服务端回退） |
| 中文用户名 | 需 URL 编码 + `__inchst=UTF8` | 未编码会 503/乱码 |
