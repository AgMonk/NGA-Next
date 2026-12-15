# AccountApi（账号：签到、签名、屏蔽配置、个人设置）

> 对应 Kotlin 文件：`D:/work/source/kotlin/nga-web-api/src/main/kotlin/com/gin/nga/api/AccountApi.kt`（`AccountApi.kt:24-105`）
> 主要官方 JS 来源：`NGA-OFFICIAL-JS/data/common.js:293-301,527,7295-7326`；`NGA-OFFICIAL-JS/data/commonSpec.js:1806-1809`；`NGA-OFFICIAL-JS/data/ucp.js:793-828`；`NGA-OFFICIAL-JS/scripts.json:3,5`。已检查 `armory.js`、`aipi.js`、`bbscodeSpec.js`、`notification.js`，未发现本组其它 PHP 接口。
> 来源标记：`[权威]` 官方 JS；`[次要]` Kotlin；`[实测]` 本地只读请求；`[待确认]` 证据不足。**2026-12-07 已实测（UA=`NGA_WP_JW`）**：只读 #1/#4/#6/#8（9.7 节）；写操作 #2 `checkInPost`（9.8 节，已签到错误形态）；#3/5/7/10 与 #9 仍未实测。
> 公共鉴权与错误形态见 `00-conventions.md:31-44,149-176,173-176`；`doRequestIfErr` 规则见 `lib.js:367-399`（`error[1]` 优先，其次 `error[0]`，无 `data` 为 `no data`）。

## 接口清单

| # | 接口 | 方法 | 路径 | 来源 | 契约状态 |
|---:|---|---|---|---|---|
| 1 | 查询签到状态 `checkInGet` | GET | `/nuke.php` | `[次要]` | 官方 JS 未发现 `check_in` 请求 |
| 2 | 执行签到 `checkInPost` | POST | `/nuke.php` | `[次要]` / `[待确认]` | 已实测错误形态（9.8 节）；成功形态未测 |
| 3 | 修改签名 `signatureSet` | POST | `/nuke.php` | `[次要]` + `[权威]`（同名动作） | 参数位置两来源不同 |
| 4 | 查询签名 `getSign` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 静态推导 |
| 5 | 设置签名 `setSign` | POST | `/nuke.php` | `[权威]`（Kotlin 部分覆盖） | 写操作，未执行实测 |
| 6 | 查询屏蔽配置 `blockConfigGet` | POST | `/nuke.php` | `[权威]` + `[次要]` | `__output` 两来源不同 |
| 7 | 修改屏蔽配置 `blockConfigSet` | POST | `/nuke.php` | `[权威]` + `[次要]` | 写操作，未执行实测 |
| 8 | 获取个人验证码 `getPersonalChecksum` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 静态推导 |
| 9 | 获取个人版面背景列表 `getUcpBgList` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 静态推导 |
| 10 | 设置个人版面背景 `setUcpBg` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 写操作，未执行实测 |
| 11 | 网页登录表单页（WebView 登录入口） | GET | `/nuke.php?__lib=login&__act=account&login` | `[实测]`（旧 App `LoginActivity`） | 页面而非 JSON 接口；见 §11 |

---

## 1. 查询签到状态 `checkInGet` `[次要]` / `[待确认]`

**来源**：`[次要]` `AccountApi.kt:29-36`（`@GET(nuke.php)`，`__lib=check_in`、`__act=get_stat`）；`QS.kt:32` 定义 `VALUE_CHECK_IN = "check_in"`。在 `NGA-OFFICIAL-JS/data/*.js` 中未检索到 `check_in` / `get_stat` 请求（仅管理页 `mission_manage` 相关入口，见 `MissionApi.md`）。
**请求**：`GET /nuke.php?__lib=check_in&__act=get_stat`。
**`__output`**：待确认；Kotlin 未显式指定，拦截器补 `11` 仅为客户端行为（`QueryParameterInterceptor.kt:20-23`），不默认为服务端契约。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `check_in` | — | 模块名 | `[次要]` `AccountApi.kt:31`；`QS.kt:32` | 待确认 |
| `__act` | string | 是 | query | `get_stat` | — | 动作名 | `[次要]` `AccountApi.kt:32` | 待确认 |
| `__output` | string/int | 否 | query | 未确认 | — | 官方 JS 未出现该组合 | `[次要]` `QueryParameterInterceptor.kt:20-23` | 待确认 |

**请求示例（Kotlin 形态，静态推导，未执行实测）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=check_in&__act=get_stat'
```
**响应结构示意（`[实测]` 2026-12-07：需带 `__output=8`；**9.15 节**：`__output=11`（Kotlin 默认形态）亦有效，data 结构相同**）：裸 GET（无 `__output`）返回**站点首页 HTML**；加 `__output=8` 后成功，`data[0]` = 签到状态对象，实测字段 `uid/continued/sum/last_continued/last_continued_day/last_time/last_day/week/now_day/bak_continued`——与 Kotlin `CheckInStatus.kt:22-48` 别名**完全吻合**；`data[1]` = 签到信息（`uid/sum/money/money_n/have_common_exam`）；**`data[2]` = 每日随机文案**（两次请求分别 "银色黎明是守序中立阵营"/"Pikapi?"，9.8 节）。Kotlin 形态有效。
**`now_day` 语义（`[实测]` 2026-12-08，9.14 节）**：`now_day=20795` 为**天数纪元**（自 1970-01-01 起的天数），**非 yyyymmdd**；当日是否已签用 `now_day`（或 `last_continued_day`）与当天纪元天数比较（`Math.floor(Date.now()/86400000)`）。
**`__output=11` 完整样本（`[实测]` 2026-12-10，签到前，经 `/api-1` 转发端点）**：

```json
{ "data": [
    { "uid": 993945, "continued": 0, "sum": 146, "last_continued": 1, "last_continued_day": 19932,
      "last_time": 1722103006, "week": 64, "bak_continued": null, "last_day": 19932, "now_day": 20797 },
    { "uid": 993945, "money": 459121, "money_n": 0, "have_common_exam": 0 },
    [ "我们做朋友好吗?" ] ],
  "time": 1796882771 }
```

- **今日是否已签 = `now_day === last_day`**（本例 20797 ≠ 19932，未签）；`last_day`/`now_day` 同为天数纪元，`19932` ↔ `last_time=1722103006`（2024-07-28），`20797` ↔ 2026-12-10，与 9.14 节一致。
- `data[1].money` 是**金币**、`money_n` 是 **N币**（本例 N币 0；完成「每日签到得N币」任务后变 1，见 `MissionApi.md` §5）。
- `data[2]` 始终是数组（可能多句），遍历拼接即可。
**错误**：按 `lib.js:367-399`；具体业务错误未确认。

---

## 2. 执行签到 `checkInPost` `[次要]` / `[待确认]`

**来源**：`[次要]` `AccountApi.kt:42-49`（`@POST(nuke.php)`，`__lib=check_in&__act=check_in`）。官方 JS 未发现对应请求。
**请求**：`POST /nuke.php?__lib=check_in&__act=check_in`。
**`__output`**：待确认；`[实测]` `__output=8` 可达且返回**裸 JSON**（非 script 包裹，9.8 节）；Kotlin 拦截器补 `11` 未单独实测。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `check_in` | — | 模块名 | `[次要]` `AccountApi.kt:44` | 待确认 |
| `__act` | string | 是 | query | `check_in` | — | 动作名 | `[次要]` `AccountApi.kt:45` | 待确认 |
| `__output` | string/int | 否 | query | 未确认 | — | 官方 JS 未出现 | `[次要]` `QueryParameterInterceptor.kt:20-23` | 待确认 |

**请求示例（Kotlin 形态；`[实测]` 2026-12-07 已签到错误形态）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=check_in&__act=check_in&__output=8'
```
**响应结构示意（`[实测]` 2026-12-07：账号当日已签到）**：POST `__lib=check_in&__act=check_in&__output=8` 返回**裸 JSON**（非 script 包裹）：`{ "error": { "0": "你今天已经签到了(以当前服务器时间 2026-12-07 16:29:21 计算)" }, "time": <ts> }`——已签到错误形态。注意请求须携带 `Content-Length`（空 body 会被 nginx 以 411 拒绝，9.8 节工程注意）。

**成功形态（`[实测]` 2026-12-10，`__output=11`，`now_day=20797 ≠ last_day=19932`）**：

```json
{ "data": [
    "签到成功 (任务进度更新)",
    { "uid": 993945, "continued": 1, "sum": 147, "last_continued": 1, "last_continued_day": 20797,
      "last_time": 1796882771, "week": 8, "bak_continued": "continued", "now_day": 20797, "last_day": 20797 } ],
  "time": 1796882771 }
```

- **`data` 只有两项**：`[0]` 回执文案（本例「签到成功 (任务进度更新)」，文案可变）、`[1]` 签到后的 `CheckInStatus`；**没有** `get_stat` 里的钱包段与随机文案（Kotlin `CheckInResultDeserializer` 也只读这两项）。
- **`bak_continued` 会从 `null` 变成字符串 `"continued"`**（签到后），不要当布尔用。
- 回执里的 `now_day === last_day` 即本次签到成功，可直接用于刷新 UI，不必再查 `get_stat`。
- `continued`/`sum` 同步 +1（本例 0→1、146→147），`week` 会变成「本周第几天」（8）。
- 已签到再 POST 走上面的 `error.0` 形态（HTTP 200）。

**错误**：按 `lib.js:367-399`；重复签到等业务错误未确认。

---

## 3. 修改签名 `signatureSet` `[次要]` `[实测]`

**来源**：`[次要]` `AccountApi.kt:57-68`（`__lib=set_sign&__act=set`、`@POST @FormUrlEncoded`、`uid` query、`sign` field）；`[权威]` `common.js:298-301` 使用同一 `__lib/__act` 组合，但 `uid/sign/disable/raw` 全部放进 `a` 对象，且带 `disable`、`raw=3`。
**请求**：读（get）**GET** `/nuke.php?__lib=set_sign&__act=get&uid=<UID>&opt=<槽位>&__output=3`；写（set）**POST** `/nuke.php?__lib=set_sign&__act=set&uid=<UID>&raw=3` body `sign=<BBCode>`（9.11 实测成功）。
**`[实测]`（9.17 节）**：**Kotlin 形态（uid 在 query + sign 在 field，无 raw）写入成功且即时生效**（bot 账号闭环，短测试文本读回 matches=true）——与 JS 全 body 形态双形态确认；无 `raw` 时响应为 HTML 框架页但写入仍执行（9.17 通用规律）。

> 9.11 关键修正：此前文档误写 get 为 POST 且漏 `uid`/`opt`——正确形态为 **GET + `uid` + `opt` + `__output=3`**；`__output=3` 返回裸 JSON（无 script 包裹）。Kotlin 参考实现两者都用 GET（`AccountApi.kt:24-105`），但主账号已用 POST 写 + GET 读实测闭环成功。
**`__output`**：官方 JS 未传 `__output`（传 `raw=3`），契约值待确认；Kotlin 未显式指定，拦截器补 `11` 仅为客户端行为。
**未执行实测**：写操作，未发起请求。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `set_sign` | — | 模块名 | `[权威]` `common.js:300`；`[次要]` `AccountApi.kt:59` | 静态推导 |
| `__act` | string | 是 | query | `set` | — | 动作名 | `[权威]` `common.js:300`；`[次要]` `AccountApi.kt:60` | 静态推导 |
| `uid` | long | 是（Kotlin）/ 是（JS 调用传入） | query（Kotlin）/ body（JS） | 用户 ID | — | JS 从调用参数传入 `_U.uid` | `[权威]` `common.js:298,300`；`[次要]` `AccountApi.kt:66` | 位置差异待确认 |
| `sign` | string | 是 | body | 签名正文 | — | JS 与 Kotlin 均传入 | `[权威]` `common.js:300`；`[次要]` `AccountApi.kt:67` | 静态推导 |
| `disable` | string | 否（仅 JS） | body | JS 传 `d?d:''` | — | Kotlin 未声明；语义待确认 | `[权威]` `common.js:298,300` | 待确认 |
| `raw` | int | 否（仅 JS） | body | `3` | — | 旧式输出参数，不等于已确认的 `__output` | `[权威]` `common.js:300` | 待确认 |
| `__output` | string/int | 否 | query | 未确认 | — | 两来源均未明确指定该参数 | `[次要]` `AccountApi.kt:57-68` | 待确认 |

**请求示例（静态推导，未执行实测；采用 Kotlin 形态）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'sign=<SIGNATURE_TEXT>' \
  'https://bbs.nga.cn/nuke.php?__lib=set_sign&__act=set&uid=<UID>'
```
**响应结构示意（静态推导，未实测；不代表成功）**：`NgaResponse<List<String>>`（`AccountApi.kt:68`）。官方 JS 回调未读取具体字段（`common.js:298-301` 仅返回请求描述）。
**错误**：按 `lib.js:367-399`；`disable` 与 `uid` 位置差异见 `implementation-differences.md`。

---

## 4. 查询签名 `getSign` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `common.js:293-297`（`__API.getSign`）；`common.js:527` 定义 `_base='/nuke.php?'`；`lib.js:1182,1235-1251` 表明 `u` 为字符串 + `a` 对象时走 POST 表单。
**请求**：`GET /nuke.php?__lib=set_sign&__act=get&uid=<UID>&opt=<槽位>&__output=3`（`[实测]` 9.11.2 修正：GET 形态有效；POST `raw=3` 形态亦可返回数据但疑似走缓存，见 9.12 节空窗现象）。
**`__output`**：JS 未传；传的是 `raw=3`。官方契约值待确认，不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | body | `set_sign` | — | 模块名 | `[权威]` `common.js:295` | 静态推导 |
| `__act` | string | 是 | body | `get` | — | 动作名 | `[权威]` `common.js:295` | 静态推导 |
| `uid` | long | 是 | body | 用户 ID | — | JS 由调用方传入 | `[权威]` `common.js:293,295` | 静态推导 |
| `raw` | int | 否 | body | `3` | — | 旧式输出参数 | `[权威]` `common.js:295` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__lib=set_sign' \
  --data-urlencode '__act=get' \
  --data-urlencode 'uid=<UID>' \
  --data-urlencode 'raw=3' \
  'https://bbs.nga.cn/nuke.php'
```
**响应结构示意（`[实测]` 2026-12-07/12-08：成功）**：script 包裹形态（`window.script_muti_get_var_store={"data":{"0":...}}`，与 `__output=3` 输出矩阵一致），`data[0]` = 签名 BBCode 原文（实测含 URL/`[collapse]`/`[img]` 标签）——签名正文位置确认。
**错误**：按 `lib.js:367-399`。

---

## 5. 设置签名 `setSign` `[权威]`（Kotlin 部分覆盖，见第 3 节）

**来源**：`[权威]` `common.js:298-301`；请求构造同第 4 节的 POST 表单规则（`lib.js:1182,1235-1251`）。
**请求**：`POST /nuke.php?`，表单字段 `__lib=set_sign`、`__act=set`、`uid`、`sign`、`disable`、`raw=3`。
**`__output`**：未传；`raw=3` 为旧式参数。官方契约值待确认。
**`[实测]`（2026-12-08，9.12 节）**：POST `__lib=set_sign&__act=set&uid=<UID>&raw=3` + body `sign` → `{"data":{"0":"操作成功 需等待缓存更新"}}`（script 包裹）。**签名缓存/审核现象**：写入短测试文本即时读回成功（9.11.2）；写入含多 URL/复杂 BBCode 的长签名后，`get` 两种形态（POST `raw=3`、GET `opt=1&__output=3`）持续返回 `data[0]=""` 超 20 分钟——疑似审核/延迟生效期，最终可见性待网页端复核。本次未传 `disable`，写入成功。

**`[实测]`（2026-12-10 复核，纠正上文「审核/延迟」推断）**：长签名读回为空**不是审核延迟，而是写入端没落库**。可用形态（已闭环）：写 `POST /nuke.php?__act=set&__output=3&__inchst=UTF8` + body `__lib=set_sign&__act=set&uid=<UID>&sign=<BBCode>&disable=&raw=3`（UTF-8 urlencoded）；读 `GET /nuke.php?__lib=set_sign&__act=get&uid=<UID>&opt=1&__output=3&__inchst=UTF8`。实测 627 字符签名（含 `url`/`collapse`/`img`/`pid`）提交后 **+4s 读回与原文逐字一致**（`MATCH`），无审核空窗。主账号 39841854 的签名已按此形态恢复。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | body | `set_sign` | — | 模块名 | `[权威]` `common.js:300` | 静态推导 |
| `__act` | string | 是 | body | `set` | — | 动作名 | `[权威]` `common.js:300` | 静态推导 |
| `uid` | long | 是 | body | 用户 ID | — | JS 调用传入 | `[权威]` `common.js:298,300` | 静态推导 |
| `sign` | string | 是 | body | 签名正文 | — | — | `[权威]` `common.js:300` | 静态推导 |
| `disable` | string | 否 | body | 调用方传入，假值转 `''` | — | 语义待确认 | `[权威]` `common.js:298,300` | 待确认 |
| `raw` | int | 否 | body | `3` | — | 旧式输出参数 | `[权威]` `common.js:300` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__lib=set_sign' \
  --data-urlencode '__act=set' \
  --data-urlencode 'uid=<UID>' \
  --data-urlencode 'sign=<SIGNATURE_TEXT>' \
  --data-urlencode 'raw=3' \
  'https://bbs.nga.cn/nuke.php'
```
**响应结构示意（静态推导，未实测；不代表成功）**：官方 JS 未解析返回字段；Kotlin 同类方法声明 `NgaResponse<List<String>>`（`AccountApi.kt:68`），仅供参考。
**错误**：按 `lib.js:367-399`。

---

## 6. 查询屏蔽配置 `blockConfigGet` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:7298`（`__API.toUri('','__lib','ucp','__act','get_block_word','__output',3,'uid',uid)`）、`common.js:7331-7342`（读取 `d.data[0]` 配置串、`data[2]` 数量上限）；`[次要]` `AccountApi.kt:76-86`（`@POST`，`@StaticQueries(__output=8, __lib=ucp, __act=get_block_word)`，`uid` query）。
**请求**：`POST /nuke.php?__lib=ucp&__act=get_block_word&__output=3&uid=<UID>`；JS 把参数放入 `toUri` 的 `a` 对象，按 `lib.js:1235-1251` 以 POST 表单提交；Kotlin 仅放 query。
**`__output`**：`[权威]` JS 显式 `3`；`[次要]` Kotlin 固定 `8`。两者冲突，官方契约以 JS 的 `3` 为准；`__output=8` 是否可用待确认，不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | body（JS）/query（Kotlin） | `ucp` | — | 模块名 | `[权威]` `common.js:7298`；`[次要]` `AccountApi.kt:80` | 静态推导 |
| `__act` | string | 是 | body（JS）/query（Kotlin） | `get_block_word` | — | 动作名 | `[权威]` `common.js:7298`；`[次要]` `AccountApi.kt:81` | 静态推导 |
| `__output` | string/int | 是（JS） | body（JS）/query（Kotlin） | `3`（JS）、`8`（Kotlin） | — | 冲突见上文 | `[权威]` `common.js:7298`；`[次要]` `AccountApi.kt:79` | 静态推导 |
| `uid` | long | 否 | body（JS）/query（Kotlin） | 用户 ID；JS 缺省取 `__CURRENT_UID` | — | Kotlin 注释称高权限用户疑似可查他人 | `[权威]` `common.js:7286-7288,7298`；`[次要]` `AccountApi.kt:84-85` | 待确认 |

**请求示例（静态推导，未执行实测；官方 JS 形态）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__lib=ucp' \
  --data-urlencode '__act=get_block_word' \
  --data-urlencode '__output=3' \
  --data-urlencode 'uid=<UID>' \
  'https://bbs.nga.cn/nuke.php'
```
**响应结构示意（`[实测]` 2026-12-07：成功）**：`__output=3` 返回裸 JSON，`data[0]` = 配置文本（实测三行：`1`（版本标记）\n 版面名（`融合演习`）\n `uid/用户名` 空格串）——与静态推导的三行结构吻合；`data[1]`/`data[2]` 未观察到（可能无值时省略）。

**`[实测]` 2026-12-09 补充：`__output=3` 经当前转发链路返回整页 HTML 包装**（`<html>...<script>window.script_muti_get_var_store={...}</script>...`，非裸 JSON），通用 JSON 解析器无法直接读取；`__output=8` 返回纯 JSON `{"data":{"0":"<配置串>","1":80,"2":0},"time":...}`，无配置时 `data["0"]` 为空串。`__output=11` 亦可但 `data[0]` 为 `null`（空配置），不如 8 稳定。**客户端读取建议固定 `__output=8`**。
**`[实测]` 2026-12-14 补充（编码）**：`data[0]` 是**服务端原样吐出、不保证编码统一**的文本，历史上存在两种落盘形态（旧客户端写成 UTF-8 / 带 `__inchst=UTF8` 写成 GBK），且可能存在「关键词 UTF-8 + 用户名 GBK」的混编码串。解码规则：**UTF-8 严格解码优先，失败回退 GB18030**，`Content-Type: charset=GBK` 不可作判据。配置串内可能含**真实制表符**，解析 JSON 前须把 `\t` 转义为 `\\t`。首行首字符非 `1` 视为空配置（`common.js:7334-7340`）。详见 9.50。
**错误**：按 `lib.js:367-399`；JS 在配置为空时仍按默认文本处理（`common.js:7331-7342`），未展示错误分支。

---

## 7. 修改屏蔽配置 `blockConfigSet` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:7316-7325`（`__API.toUri('','__lib','ucp','__act','set_block_word','__output',3,'data',s)`，读取 `data[1]` 为 etag、`data[0]` 为消息）；`[次要]` `AccountApi.kt:93-102`（`@POST`，`data` 为 `BlockConfig` query 参数）。
**请求**：`POST /nuke.php?__lib=ucp&__act=set_block_word&__output=3`，`data` 放 POST 表单（JS）/query（Kotlin）。
**`__output`**：`[权威]` JS 显式 `3`；Kotlin 未指定，拦截器补 `11` 仅为客户端行为。官方契约以 `3` 为准。
**`[实测]`（2026-12-08，9.12 节）闭环 PASS**：POST 表单（`__lib=ucp&__act=set_block_word&__output=3&data=<三行文本>`）→ `{"data":{"0":"操作成功","1":<版本号>}}`——**`data[1]` 为递增版本号**（修改写 2、恢复写 3），与官方 JS 读取 `data[1]` 作 etag 吻合；**读回即时可见（无缓存延迟）**：写入追加关键词后首次 `get_block_word` 即含关键词，恢复原文后读回一致。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | body（JS）/query（Kotlin） | `ucp` | — | 模块名 | `[权威]` `common.js:7317`；`[次要]` `AccountApi.kt:96` | 静态推导 |
| `__act` | string | 是 | body（JS）/query（Kotlin） | `set_block_word` | — | 动作名 | `[权威]` `common.js:7317`；`[次要]` `AccountApi.kt:97` | 静态推导 |
| `__output` | string/int | 是（JS） | body（JS）/query（Kotlin） | `3` | — | JS 显式指定 | `[权威]` `common.js:7317` | 静态推导 |
| `data` | string | 是 | body（JS）/query（Kotlin） | 三行文本：`1\n<关键词空格串>\n<用户空格串>` | — | JS 由 `self._sf` 处理输入后拼接；Kotlin 由 `BlockConfig.getParameterValue()` 序列化 | `[权威]` `common.js:7312-7317`；`[次要]` `BlockConfig.kt:81-98` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__lib=ucp' \
  --data-urlencode '__act=set_block_word' \
  --data-urlencode '__output=3' \
  --data-urlencode $'data=1\n<KEYWORDS>\n<USERS>' \
  'https://bbs.nga.cn/nuke.php'
```
**响应结构示意（静态推导，未实测；不代表成功）**：JS 读取 `data[1]` 作为新 etag、`data[0]` 作为提示消息（`common.js:7322-7324`）；Kotlin 声明 `NgaResponse<List<String>>`（`AccountApi.kt:102`）。

**`[实测]` 2026-12-09 补充**：`__output=8` + POST 表单 `data` 返回纯 JSON `{"data":{"0":"操作成功","1":<版本号>},"time":...}`（GBK 字节直出，需按 GB18030 解码）；与 9.12 节 `__output=3` 的 script 包装相比更适合通用客户端。不传 `data` 也会返回「操作成功」（`data[1]=0`），**调用方必须自行校验入参，服务端不会拒绝空配置**。

**`[实测]` 2026-12-14 补充（必带 `__inchst=UTF8`，否则写坏配置）**：`set_block_word` 是本站**唯一把提交字节原样落库**的写接口。**不带 `__inchst`** 时，关键词按提交的 UTF-8 字节存、而服务端自己由纯 UID 补出的用户名按 **GBK** 写 → 一条配置串混两种编码，任何一种解码都只能还原一半，读出来再写回就把乱码写死。**正确调用**：请求带 `__inchst=UTF8`（`POST /nuke.php?__lib=ucp&__act=set_block_word&__output=8&__inchst=UTF8`），服务端按 UTF-8 收入参、内部转 GBK 落库，整包统一 GBK。表单体**仍按 UTF-8 百分号编码**（发 GBK 字节被拒，返回「数据格式错误」，该方案已证伪）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__inchst` | string | **是**（2026-12-14 起） | query/body | `UTF8` | — | 不传会造出混编码配置串 | `[实测]` 2026-12-14，web-vite `1f1aa43` | 已实测 |

**名单归一（第三行）**：token 三形态 `12345/某用户`、`12345`、`某用户`；**有 UID 的一律只写 UID**（改名不失效、避开中文转码），纯用户名条目原样保留（否则等于删规则）。展示用的名字另存 `uid → 用户名` 本地映射，未命中回落 `UID 12345`。
**写回前置**：先 `get_block_word` 整份重读，只改目标行再整份写回；**禁止用本地残缺副本覆盖**——第二行关键词在「拉黑/取消拉黑」场景是只读的，覆盖即丢关键词。
**错误**：`error` 优先展示（`common.js:7319-7321` → `lib.js:367-399`）。详见 9.50。

---

## 8. 获取个人验证码 `getPersonalChecksum` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `commonSpec.js:1806-1809`（`__NUKE.doRequest2(...,'u','/nuke.php?__lib=ucp&__act=get_personal_checksum','__output',3)`）；`doRequest2` 会把 `'__output'` 之后的参数放入 POST 表单（`common.js:55-68`、`lib.js:1235-1251`）。
**请求**：`POST /nuke.php?__lib=ucp&__act=get_personal_checksum&__output=3`。
**`__output`**：`[权威]` 显式 `3`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query（URL 中） | `ucp` | — | 模块名 | `[权威]` `commonSpec.js:1809` | 静态推导 |
| `__act` | string | 是 | query（URL 中） | `get_personal_checksum` | — | 动作名 | `[权威]` `commonSpec.js:1809` | 静态推导 |
| `__output` | string/int | 是 | body（doRequest2 参数） | `3` | — | JS 显式指定 | `[权威]` `commonSpec.js:1809` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__output=3' \
  'https://bbs.nga.cn/nuke.php?__lib=ucp&__act=get_personal_checksum'
```
**响应结构示意（`[实测]` 2026-12-07：成功）**：`data[0]` = checksum 字符串（如 `rNI4CuhsrLSegrFCcVqgcgAAAAACX/A+AAAAAGsWYGc`）——与 `commonSpec.js:1808` 读取 `d.data[0]` 的静态推导吻合。
**错误**：`commonSpec.js:1808` 直接读 `d.error[0]`，与 `lib.js:367-377` 一致。

---

## 9. 获取个人版面背景列表 `getUcpBgList` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `ucp.js:810-828`（`doRequest2` 传 `__lib=ucp&__act=get_ucp_bg_list&__output=3`）；回调遍历 `d.data[0]`，其中 `baseurl` 作为基础地址，其余键为背景名。
**请求**：`POST /nuke.php?`（`__API._base`）携带 `__lib/__act/__output` 表单字段。
**`__output`**：`[权威]` 显式 `3`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | body | `ucp` | — | 模块名 | `[权威]` `ucp.js:825` | 静态推导 |
| `__act` | string | 是 | body | `get_ucp_bg_list` | — | 动作名 | `[权威]` `ucp.js:826` | 静态推导 |
| `__output` | string/int | 是 | body | `3` | — | JS 显式指定 | `[权威]` `ucp.js:827` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__lib=ucp' \
  --data-urlencode '__act=get_ucp_bg_list' \
  --data-urlencode '__output=3' \
  'https://bbs.nga.cn/nuke.php'
```
**响应结构示意（静态推导，未实测）**：`data[0]` 为映射，键 `baseurl` 对应基础 URL，其它键为背景 ID（作为 `bgid`）到名称的映射（`ucp.js:815-823`）。
**错误**：按 `lib.js:367-399`；`ucp.js:812-814` 使用 `doRequestIfErr`。

---

## 10. 设置个人版面背景 `setUcpBg` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `ucp.js:793-800`（`doRequest2` 传 `__lib=ucp&__act=set_ucp_bg&__output=3&bgid=...`）。
**请求**：`POST /nuke.php?`，表单字段 `__lib=ucp`、`__act=set_ucp_bg`、`__output=3`、`bgid`。
**`__output`**：`[权威]` 显式 `3`。
**`[实测]`（2026-12-08，9.12 节）闭环 PASS**：`bgid=1` → `{"data":{"0":"操作成功"}}`；`bgid=''`（清空恢复默认）→ `{"data":{"0":"操作成功"}}`。**无当前 bgid 查询接口**：`get_ucp_bg_list` 仅返回 `baseurl` + bgid→名称映射（bgid 1–5），不回显当前值，官方管理页下拉框同样不回显——恢复依赖调用方自行记忆原状态。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | body | `ucp` | — | 模块名 | `[权威]` `ucp.js:796` | 静态推导 |
| `__act` | string | 是 | body | `set_ucp_bg` | — | 动作名 | `[权威]` `ucp.js:797` | 静态推导 |
| `__output` | string/int | 是 | body | `3` | — | JS 显式指定 | `[权威]` `ucp.js:798` | 静态推导 |
| `bgid` | string | 是 | body | 背景 ID；空串表示“不使用背景图” | — | 取自下拉框 `sl` 的选中值 | `[权威]` `ucp.js:789,799` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__lib=ucp' \
  --data-urlencode '__act=set_ucp_bg' \
  --data-urlencode '__output=3' \
  --data-urlencode 'bgid=<BG_ID>' \
  'https://bbs.nga.cn/nuke.php'
```
**响应结构示意（静态推导，未实测；不代表成功）**：官方 JS 未读取 `data` 字段（`ucp.js:793-800`），成功结构未确认。
**错误**：按 `lib.js:367-399`；无专门分支。

---

## 11. 网页登录入口（WebView 登录表单页）`[实测]`（Android 客户端回灌，2026-12-15）

**来源**：`[实测]` 旧 App `nga-kot/app/src/main/java/com/gin/kotlin/no_gay_alliance/activity/LoginActivity.kt:120`（`LOGIN_URL`），即「客户端在 WebView 里打开哪个页面完成网页登录」这一事实。**不是** JSON 接口：本页是官方登录表单，凭它拿到 Cookie 三元组，之后才进入各 JSON 接口。

| 项 | 实测 | 说明 |
|---|---|---|
| 登录页地址 | `GET https://bbs.nga.cn/nuke.php?__lib=login&__act=account&login` | 真正的登录表单页；**用站点首页 `https://bbs.nga.cn/` 打不开登录入口**（游客首页没有登录表单，用户找不到入口） |
| 登录成功信号 | 登录成功后页面执行 `confirm(...)` JS 弹窗 | 旧 App 在 `onJsConfirm` 里读 Cookie；无 WebChromeClient 时弹窗被自动丢弃，但页尾 `onPageFinished` 仍能读到 Cookie |
| 登录结果 | `bbs.nga.cn` 域下 `ngaPassportUid` / `ngaPassportUrlencodedUname` / `ngaPassportCid` 三元组 | 判登录只看这三项（`00-conventions.md` §9.26）；`getCookie` 返回的是**未解码**串，`ngaPassportUrlencodedUname` 需要时自行 URL 解码 |
| 会话残留 | 进入登录页前需清一次 Cookie | 不清的话上一次会话的 Cookie 会被服务端认成已登录，拿不到新账号的 cid（旧 App 在 `onPageStarted` 里 `removeAllCookies`） |

**请求示例（浏览器/WebView 直接打开）**：
```bash
curl -sS -c /tmp/nga.cookies 'https://bbs.nga.cn/nuke.php?__lib=login&__act=account&login'
```

**客户端实现要点**：用系统 WebView 打开该地址（需 `javaScriptEnabled` + `domStorageEnabled`），只在 `bbs.nga.cn` 域读 Cookie，只把三个 `ngaPassport*` 交给账号层；不要自己去拼登录表单 POST（验证码与安全校验在页面里）。Android 落地见 `NGA-ANDROID-JPC/.../ui/account/LoginWebView.kt`，web-vite 侧等价能力是「粘贴 Cookie」导入。

**页面结构（2026-12-15 真机实测）**：该地址返回的是**外壳页**（约 1.7 KB，`<body style="...background:gray">`），真正的表单在 `document.write` 出来的 `<iframe id="iff" src="/nuke/account_copy.html?login">` 内，由 JS 渲染（空 `#main` → 约 4 s 内填充）。外壳用 `body{height:100%}` + `iframe{height:99.5%}` 的百分比链撑高，**这条链在 Android WebView 里算出 `0px`**，于是整屏只剩外壳的灰底——这就是「登录页灰屏」的根因，与 JS 是否启用无关（`__client=7428`，`#main` 已有 9.7 KB 内容，只是被 0 高度的 iframe 裁掉）。客户端必须在 `onPageFinished` 后显式给 iframe 设像素高度（`LoginWebView.kt` 的 `FIT_IFRAME_JS`，并在 600 ms 后补一次），不要依赖页面自身的百分比布局。

**UA 影响首屏（实测）**：表单页按 UA 计算 `__client`，普通浏览器 UA 只置 bit4，`__doAction('login')` 走 `_qrLoginUI()`（扫码 +「使用密码登录」按钮）；只有 UA 含 `Nga_Official/x.y.z` 才置 bit1|8 进 App 版式。旧 App `LoginActivity` 未改 UA，故二维码优先是基准行为，本项目保持一致。

---

## 12. ucp 的 `reputation` 字段：自己 vs 他人（`[实测]` 2026-12-15）

**请求形态**：`GET /nuke.php?__lib=ucp&__act=get&uid=<UID>&__output=11&__inchst=UTF8`（`UserApi.info` 路径；Cookie 三元组 + `User-Agent: NGA_WP_JW` + `Referer: https://bbs.nga.cn/`）。实测账号 uid `39841854`；他人样本：`66040506`（`Woody__chen`，read.php 中本版 `-7` 值 45）、`67355180`（没人会记得的，`-7` 值 -300）、`1544801`（八云 紫）。

**自己（uid 39841854）响应片段**（`__output=11`，UTF-8）：

```json
"reputation":[["N币",269,"用于N币商店兑换,作货币使用"],["格里芬G.K",240,"少女前线版面的声望"],["少前2：追放",45,"少前2：追放版面的声望"]]
```

- 形态是 **JSON 数组 of 三元组**：每项 `[0:声望名, 1:数值, 2:描述]`；值为普通整数，**无 `***` / 脱敏占位**。

**他人响应片段**（三个 uid 同形态，节选 `66040506`）：

```json
{"uid":66040506,"username":"Woody__chen",...,"rvrc":11,"posts":3860,"_admin":0,"_super":0,"_greater":0,"_lesser":0}
```

- 响应里**没有 `reputation` 键**：不是空对象 `{}`、不是空串 `""`，也不是 `***`/0；`rvrc`（威望）、`fame` 等字段仍在，但声望明细不下发。`67355180`、`1544801` 两个他人响应同样无 `reputation` 键；另用 `__output=8` 复测 `66040506`、`1544801`，仍无该键。

**响应形态随 `__output` 变化（自测，self o8）**：

```json
"reputation":{"0":{"0":"N币","1":269,"2":"…"},"1":{"0":"格里芬G.K","1":240,"2":"…"},"2":{"0":"少前2：追放","1":45,"2":"…"}}
```

- `__output=8`：**对象 of 对象**（外层下标 `0/1/2`，内层再用 `0→名 / 1→值 / 2→描述`）；`__output=11`：**数组 of 数组**。两种形态的字段语义一致，只是容器不同。

**判定**：

1. **ucp get 对他人不返回 `reputation` 声望明细**。可依赖推论：**客户端看他人时 `UserDetail.reputations`（同 `NgaUser.reputations` 口径）恒为空**。他人声望明细需从 `read.php` 的 `__U[uid].reputation` 串（`种类_值` 逗号串）取，见 `TopicReadApi.md` §18.5。
2. **未观察到他人把声望值脱敏成 `***`**——该键对他人根本不下发；本次未登录（guest）视角在本版被 403 拦截（见 `TopicReadApi.md` §18.5 卡点），脱敏分支未复现。`***` 是否在其它受限状态下出现，本次无快照佐证。
3. **解析口径核对**（`UserDetail.kt:64-74`，`0→name / 1→value / 2→description`）：
   - 他人：无 `reputation` 对象，口径不生效，`reputations` 为空——与上述推论一致。
   - 自己：`__output=8` 是对象-of-对象，与口径一致；**`__output=11` 是数组-of-数组**，现有 `reputation as? JsonObject` 会把数组 cast 成 null，o11 路径读不到 self 声望明细。字段语义 `0/1/2` 与官方三元组一致；本次只回灌契约事实，未改 `.kt`。

**金钱字段观察（`[实测]` 2026-12-15）**：

同一批 `__output=11` 响应，核对 `money`、`money_gold`、`money_silver`、`money_copper`、`gold`、`silver`、`copper` 及响应内所有键：

- **自己（uid 39841854）**：

```json
"posts":81729,"money":82619,"fame":18,"rvrc":18
```

- **他人（uid 63848616 `达芬奇莉莉`）**：

```json
{"uid":63848616,"username":"达芬奇莉莉",...,"money":0,"fame":10,"rvrc":10,"posts":10461}
```

- **他人（uid 66040506 `Woody__chen`）**：

```json
{"uid":66040506,"username":"Woody__chen",...,"money":0,"fame":11,"rvrc":11,"posts":3860}
```

判定：

1. **服务端只下发单一金钱字段 `money`（铜币总额）**；`money_gold / money_silver / money_copper / gold / silver / copper` 等金银铜拆分键在**自己和他人响应里都不存在**（双方同一形态，非他人独有缺键）。金/银/铜展示由客户端按 `money` 换算（`UserDetail.kt:86-88`：金=`money/10000`、银=`money/100%100`、铜=`money%100`）；自测 `money=82619` → 8 金币 26 银币 19 铜币，与真机显示一致。
2. **对他人：`money` 键仍下发，但值为 `0`（有键值 0）**；自己 `money` 非 0。他人金钱行整行省略属正常：`money=0` → 换算出的金/银/铜全 0 → 客户端整行省略，**不是解析丢字段**（解析链路与自己完全一致）。
3. **边界**：本批两个他人样本都无财富记录，无法区分「本来就是 0」与「服务端对他人把财富抹成 0」；未取到已知富有他人的响应快照，该分支不下定论。guest 视角被 403 拦截，亦无受限视角对照。

**卡点与边界**：

- PC 直连 `bbs.nga.cn` TLS 握手被重置，走边缘节点 `124.225.186.221`（`curl --resolve bbs.nga.cn:443:<IP>`）取到响应；其余边缘 IP 握手被 RST。
- guest 视角被 403 拦截，脱敏 `***` 分支未复现；「`***` 为服务端脱敏」的判断缺脱敏态响应快照佐证。
- `__output=11` 与 `__output=8` 的 `reputation` 容器形态差异（数组 vs 对象）仅在 self 样本上核对；他人样本两种形态均缺键，未观察到差异。

---

## 待确认项

1. ~~`check_in` 模块在官方 JS 中完全未出现；签到状态与签到动作的 `__lib/__act` 组合、参数与响应仅来自 `[次要]` Kotlin。~~ Kotlin 形态经实测验证有效（`get_stat`/`check_in` 均 `__output=8` 可达，9.7/9.8 节）；**成功签到响应结构已实测**（2026-12-10，`__output=11`：`data[0]` 回执文案 + `data[1]` 签到后状态，无钱包段/随机文案，见 §2）。
2. `signatureSet` 与 `setSign` 的 `uid/sign/disable` 位置不同：Kotlin 用 query/body 混合，官方 JS 全部放 POST 表单；`disable` 语义与是否必需待确认。
3. ~~屏蔽配置查询的 `__output`：官方 JS 为 `3`，Kotlin 固定 `8`；两者响应形态是否一致待确认。~~ 已验证：`__output=8` 返回纯 JSON，`3` 经转发链路只剩整页 HTML 包装，**读侧固定用 8**（§6 实测补充）。
4. `raw=3` 与 `__output=3` 的关系未在官方 JS 中定义；本文未把 `raw=3` 当作 `__output` 契约。
5. ~~`blockConfigSet` 的 `data` 三行文本格式…第一行固定 `1` 的含义未确认。~~ 三行结构已由 9.12 闭环与 2026-12-14 实测确认（`1` / 关键词 / 名单），第一行作为版本标记原样回写即可；**写入必带 `__inchst=UTF8`**，否则混编码（9.50）。
6. ~~所有写操作（签到、签名、屏蔽配置、背景设置）均未执行实测~~。`[实测]` 签到 `checkInPost`（9.8 节已签到错误形态；**2026-12-10 成功形态已测**，见 §2）；**签名 `setSign`**（9.11.2/9.12 节，写通道闭环；含 URL/复杂 BBCode 的修改疑似进入审核/延迟生效期，见 9.12 节空窗现象）；**屏蔽配置 `blockConfigSet`**（9.12 节闭环 PASS，`data[1]` 递增版本号、无缓存延迟）；**背景设置 `setUcpBg`**（9.12 节闭环 PASS，无当前 bgid 查询接口）。
7. `ucp.js` 中的账号链接（注销、更换邮箱、`login` 模块等，`ucp.js:719-918`）在官方 JS 中是页面跳转或独立登录模块，未作为本文件 JSON 接口展开。

---

## 签名图片（`set_sign get_edit` + `uget` / `uupload`，2.11，`[权威]` 官方 JS，2026-12-11）

来源：`imgEdit.js:1470-1600`（`commonui.saveFile`）、`common.js:6313-6340`（签名弹窗以 `opt=1` 调用）。

1. **取上下文**：`GET nuke.php?__lib=set_sign&__act=get_edit&uid=<UID>&opt=1&__output=3`
   → `data[1]` = `checksum`；`data[2]` = `upload_base`（形如 `https://img8.nga.cn/attach.php?checksum=…&opt=`）。
   与头像 `set_avatar get&edit=1` 同构（9.10 节已实测可达）。
2. **列已有图片**：`GET <upload_base>&func=uget&uid=<UID>&__output=1`
   → `data.thumbs`（**制表符分隔**的文件串）+ `data.base`（基址）。
   展示地址 `base + 文件串`；插入签名的短名 `userfile2Short` = `.u/` + 路径末段并去掉 `.t.jpg`（`common.js:4093`）。
3. **上传**：`POST <upload_base>&func=uupload&uid=<UID>&__output=1`，multipart 字段
   `upload_file_base64_1=<data:image/…;base64,…>`、`opt=1`、`checksum`。单文件上限 **15360K**（`imgEdit.js:1543`）。
4. **删除**：`GET <upload_base>&func=uupload&opt=16&uid=<UID>&del=<文件名>`（文件名去 `.t.jpg` 与 `[img]` 包裹，`imgEdit.js:1494-1500`）。

**`[实测]` 2026-12-11**：bot 账号 63137267 调 `get_edit&opt=1&__output=3` 返回 `{"error":{"0":"权限不够"}}` —— 签名图片上传为**受限功能**（高于普通签名文本编辑），普通账号不可用；客户端需按「能力不可用」降级（图片区显示错误，不影响签名正文读写）。

**客户端落地**：`NGA-WEB-VITE/src/api/signImage.ts`（get_edit / uget / uupload / 删除）、`components/SignatureEditDialog.vue` 图片区；上传经 `/upload` 反代（与头像同一中间件）。
