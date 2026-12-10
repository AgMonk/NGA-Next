# MessageApi（私信/短消息）

> 对应 Kotlin 文件：`D:/work/source/kotlin/nga-web-api/src/main/kotlin/com/gin/nga/api/MessageApi.kt`（`MessageApi.kt:29-195`）
> 主要官方 JS 来源：`NGA-OFFICIAL-JS/data/common.js:186-190,209-259`、`message.js:234-375,593-704,707-740,798-862`；`scripts.json` 给出 `message` 脚本入口。
> 来源标记：`[权威]` 官方 JS；`[次要]` Kotlin；`[实测]` 本地只读请求；`[待确认]` 证据不足。**2026-12-07 已实测（UA=`NGA_WP_JW`）**：只读 #1/#7（9.7 节）；写操作 #8/#9 黑名单增删闭环（9.8 节）。**2026-12-10 补齐 #3/4/5/6/10（9.14 节，bot 63137267 与会话 `mid=5848173/5848174`）**：`new`/`reply`/`add`/`leave_topic` 均 `操作成功`，`del_topic` 普通账号 `权限不够`。

## 接口清单

| # | 接口 | 方法 | 路径 | 来源 | 契约状态 |
|---:|---|---|---|---|---|
| 1 | 私信会话列表 `list` | GET | `/nuke.php` | `[权威]` + `[次要]` | 路径/参数已由 JS 确认；`__output` 依调用点不同 |
| 2 | 私信会话阅读 `read` | GET | `/nuke.php` | `[权威]` + `[次要]` | 路径/参数已确认；输出模式两来源不同 |
| 3 | 新建私信 `new` | POST | `/nuke.php` | `[权威]` + `[次要]` | 参数位置两来源不同；已实测（9.14 节） |
| 4 | 回复私信 `reply` | POST | `/nuke.php` | `[权威]` + `[次要]` | 已实测（9.14 节） |
| 5 | 添加参与者 `add` | POST | `/nuke.php` | `[权威]` + `[次要]` | 已实测（9.14 节） |
| 6 | 移除参与者 `kick` / `leave_topic` | POST | `/nuke.php` | `[权威]` + `[次要]` | 已实测（9.14 节） |
| 7 | 黑名单列表 `blockList` | GET | `/nuke.php` | `[权威]` + `[次要]` | `rand` 由 JS 补充 |
| 8 | 添加黑名单 `blockAdd` | POST | `/nuke.php` | `[权威]` + `[次要]` | 已实测（9.8 节） |
| 9 | 删除黑名单 `blockDel` | POST | `/nuke.php` | `[权威]` + `[次要]` | 已实测（9.8 节） |
| 10 | 删除私信会话 `del_topic` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 已实测（9.14 节）：普通账号「权限不够」 |

公共鉴权：浏览器由 Cookie 自动携带；示例统一使用占位符 `ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>`（`00-conventions.md:31-44,173-176`）。

错误形态：官方 JS 先检查 `error[1]`，再回退 `error[0]`（`lib.js:367-399`）；`message.js:748-763` 的 `_conv2old` 会取 `r.error` 的第一个键值。无 `data` 时返回 `no data` / `ERROR NO DATA`；加载失败为 `ERROR REQUEST` / `SERVER_RETURN_<status>`。

---

## 1. 私信会话列表 `list` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:257-258`（`raw=1&page=&rand=`）、`message.js:593-598,612-614`；`[权威]` 另一调用点 `message.js:798-862` 使用 `__output=3` 且可按 `asuid` 查他人信箱；`[次要]` `MessageApi.kt:35-43`。
**请求**：`GET /nuke.php?__lib=message&__act=message&act=list`；Kotlin 为 `@GET(nuke.php)`。
**`__output`**：`[权威]` `message.js:859` 明确 `__output=3`；`message.js:598` 走 `raw=1` 未传 `__output`。`[次要]` Kotlin 未显式传，拦截器补 `11`（客户端行为）。官方契约值：`3` 在一处调用点已确认，其余待确认；不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `message` | — | 模块分发 | `[权威]` `common.js:257`；`[次要]` `MessageApi.kt:38` | 静态推导 |
| `__act` | string | 是 | query | `message` | — | 动作分发 | `[权威]` `common.js:257`；`[次要]` `MessageApi.kt:39` | 静态推导 |
| `act` | string | 是 | query | `list` | — | 子动作 | `[权威]` `common.js:257`；`[次要]` `MessageApi.kt:40` | 静态推导 |
| `page` | int | 否 | query | 正整数 | 页 | JS 总是显式传；Kotlin 默认 `1` | `[权威]` `common.js:257`；`[次要]` `MessageApi.kt:43` | 静态推导 |
| `rand` | int | 否 | query | `Math.floor(Date.now()/3000)` | 3 秒桶 | JS 拼接用于绕过缓存；Kotlin 未传 | `[权威]` `common.js:257` | 静态推导 |
| `asuid` | uid | 否 | query | 用户 ID | — | 查看指定用户信箱；JS 在 `uid != __CURRENT_UID` 时传 | `[权威]` `message.js:860` | 静态推导 |
| `__output` | string/int | 否 | query | `3`（JS 调用点之一） | — | 见上 | `[权威]` `message.js:859` | 静态推导 |

**请求示例（静态推导，官方 JS 调用点之一）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=message&__act=message&act=list&__output=3&page=1'
```
**响应结构示意（`[实测]` 2026-12-07：需带 `__output=8`）**：裸 GET（无 `__output`）返回**站点首页 HTML**；加 `__output=8` 后成功（约 11KB），`data["0"]` 为**页对象**（数字键会话 + `currentPage`/`rowsPerPage`，9.13 节确认双层结构），每项实测字段 `mid/last_modify/bit/subject/from/time/posts/sbit/from_username/last_from_username/all_user` 等——**`all_user` 值内含未转义真实制表符**（`uid\t用户名\t...`，与 `read.php` 已知问题一致，JSON 解析前需转义 `\t`，9.13 节）——Kotlin `PriMessageList` 解析约定与实测吻合（`[次要]` `PriMessageList.kt:13-29`、`PriMessageListDeserializer.kt:20-33`）。`__output=3` 形态需先解包 `window.script_muti_get_var_store`（`00-conventions.md:143-147`）。
**错误**：`error` 出现时按公共规则处理；`data` 为空时 JS 显示“无数据”（`message.js:612-614`）。

---

## 2. 私信会话阅读 `read` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:254-255`、`message.js:378-410`；`[次要]` `MessageApi.kt:52-64`。
**请求**：`GET /nuke.php?__lib=message&__act=message&act=read`。
**`__output`**：`[权威]` `raw=1`，未传 `__output`；`[次要]` Kotlin 显式 `__output=8`（`MessageApi.kt:58`）。两者不同，官方契约值待确认；不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `message` | — | 模块分发 | `[权威]` `common.js:255`；`[次要]` `MessageApi.kt:55` | 静态推导 |
| `__act` | string | 是 | query | `message` | — | 动作分发 | `[权威]` `common.js:255`；`[次要]` `MessageApi.kt:56` | 静态推导 |
| `act` | string | 是 | query | `read` | — | 子动作 | `[权威]` `common.js:255`；`[次要]` `MessageApi.kt:57` | 静态推导 |
| `mid` | long | 是 | query | 会话 ID | — | 会话标识 | `[权威]` `common.js:255`；`[次要]` `MessageApi.kt:62` | 静态推导 |
| `page` | int | 否 | query | 正整数 | 页 | JS 默认 1；Kotlin 默认 1 | `[权威]` `message.js:380`；`[次要]` `MessageApi.kt:63` | 静态推导 |
| `rand` | int | 否 | query | `Math.floor(Date.now()/3)` | 3 毫秒桶 | JS 防缓存参数；Kotlin 未传 | `[权威]` `common.js:255` | 静态推导 |
| `asuid` | uid | 否 | query | 用户 ID | — | 代理身份参数 | `[权威]` `common.js:255` | 静态推导 |
| `__output` | string/int | 否 | query | `8`（仅 Kotlin） | — | 官方 JS 未传 | `[次要]` `MessageApi.kt:58` | 待确认 |

**请求示例（静态推导）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=message&__act=message&act=read&raw=1&mid=<MID>&page=1'
```
**响应结构示意（静态推导，未实测）**：`data` 含 `allmsgs`、`starterUid`、`userInfo`、`nextPage`、`subjectBit` 等别名（`[次要]` `PriMsgReplyData.kt:17-74`）；JS 读取 `r.data.userInfo` 与消息列表（`message.js:408-412`）。
**错误**：`error` / 空 `data` 按公共规则；JS 在无数据时显示“无数据”（`message.js:398-401`）。

---

## 3. 新建私信 `new` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:209-213`、`message.js:241-261`；`[次要]` `MessageApi.kt:73-85`。
**请求**：`POST /nuke.php?__lib=message&__act=message&act=new&raw=3`；官方 JS 将 `subject/content/to` 放 POST 表单，Kotlin `@POST` 用 `@Query` 放在 query（`MessageApi.kt:82-84`）。
**`__output`**：`[权威]` JS 未传，使用 `raw=3`；Kotlin 未显式传，拦截器补 `11`。官方契约值待确认；不默认 11。**`[实测]`（2026-12-08，9.13 节）**：调用形态正确（POST body `subject/content/to`），返回业务限制 **`"你每天只能发起1个新对话"`**——普通账号每日 1 个新对话配额；成功形态次日补测。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `message` | — | 模块分发 | `[权威]` `common.js:211`；`[次要]` `MessageApi.kt:76` | 静态推导 |
| `__act` | string | 是 | query | `message` | — | 动作分发 | `[权威]` `common.js:211`；`[次要]` `MessageApi.kt:77` | 静态推导 |
| `act` | string | 是 | query | `new` | — | 子动作 | `[权威]` `common.js:211`；`[次要]` `MessageApi.kt:78` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `common.js:211` | 静态推导 |
| `subject` | string | 是 | body（JS）/query（Kotlin） | 去首尾空白，长度 1–65 | 字符 | JS 前端校验 | `[权威]` `common.js:212`、`message.js:236,242-243`；`[次要]` `MessageApi.kt:82` | 静态推导 |
| `content` | string | 是 | body（JS）/query（Kotlin） | 去首尾空白；普通用户上限 20000 | 字符 | JS 前端校验 | `[权威]` `common.js:212`、`message.js:237,244-245`；`[次要]` `MessageApi.kt:83` | 静态推导 |
| `to` | string/list | 是 | body（JS）/query（Kotlin） | 逗号分隔 UID 或用户名 | — | JS 归一化逗号；Kotlin 用 `@Join` 列表 | `[权威]` `common.js:212`、`message.js:238,246`；`[次要]` `MessageApi.kt:84` | 静态推导 |
| `asuid` | uid | 否 | query | 用户 ID | — | JS 代理身份参数 | `[权威]` `common.js:211` | 静态推导 |
| `isolate` | int | 否 | query | `1` | — | JS 勾选隔离时传 | `[权威]` `common.js:211`、`message.js:249` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=message&__act=message&act=new&raw=3' \
  --data-urlencode 'subject=<SUBJECT>' \
  --data-urlencode 'content=<CONTENT>' \
  --data-urlencode 'to=<TO_UID_OR_NAME>'
```
**响应结构示意（静态推导，未实测；不代表成功）**：`data` 常为提示文本；JS 取 `_conv2old(x).data` 并 `alert`（`message.js:252-258`）。
**错误**：`error` 经 `_conv2old` 取首键后展示；无 `data` 时 `error 1`/`error 2` 分支（`message.js:258`）。

---

## 4. 回复私信 `reply` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:215-219`、`message.js:263-280`；`[次要]` `MessageApi.kt:94-106`。
**请求**：`POST /nuke.php?__lib=message&__act=message&act=reply&raw=3`；JS body，Kotlin query（`MessageApi.kt:103-105`）。
**`__output`**：JS 未传（`raw=3`）；Kotlin 拦截器补 `11`。`[实测]` JS 形态有效（9.8 节）；Kotlin 补 `11` 未单独实测。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `message` | — | 模块分发 | `[权威]` `common.js:217`；`[次要]` `MessageApi.kt:97` | 静态推导 |
| `__act` | string | 是 | query | `message` | — | 动作分发 | `[权威]` `common.js:217`；`[次要]` `MessageApi.kt:98` | 静态推导 |
| `act` | string | 是 | query | `reply` | — | 子动作 | `[权威]` `common.js:217`；`[次要]` `MessageApi.kt:99` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `common.js:217` | 静态推导 |
| `mid` | long | 是 | body（JS）/query（Kotlin） | 会话 ID | — | 会话标识 | `[权威]` `common.js:218`、`message.js:268`；`[次要]` `MessageApi.kt:103` | 静态推导 |
| `subject` | string | 否 | body（JS）/query（Kotlin） | 标题 | 字符 | JS 允许空标题回复 | `[权威]` `common.js:218`、`message.js:264-265`；`[次要]` `MessageApi.kt:104` | 静态推导 |
| `content` | string | 是 | body（JS）/query（Kotlin） | 1–20000 字符 | 字符 | JS 前端校验 | `[权威]` `common.js:218`、`message.js:264-265`；`[次要]` `MessageApi.kt:105` | 静态推导 |
| `asuid` | uid | 否 | query | 用户 ID | — | JS 代理身份参数 | `[权威]` `common.js:217` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=message&__act=message&act=reply&raw=3' \
  --data-urlencode 'mid=<MID>' \
  --data-urlencode 'subject=<SUBJECT>' \
  --data-urlencode 'content=<CONTENT>'
```
**响应结构示意（`[实测]` 2026-12-08，9.13 节：成功）**：`data[0]="操作成功"`；主账号 `read`（`act=read&mid&page&__output=8`）读回 bot 回复内容验证一致（闭环）。JS 成功后刷新会话（`message.js:271-276`）。
**错误**：同 `new`，按 `error` / 空 `data` 分支处理。

---

## 5. 添加参与者 `add` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:221-225`、`message.js:282-299`；`[次要]` `MessageApi.kt:114-125`。
**请求**：`POST /nuke.php?__lib=message&__act=message&act=add&raw=3`；JS body，Kotlin query。
**`__output`**：JS 未传（`raw=3`）；Kotlin 拦截器补 `11`。`[实测]` JS 形态有效（9.8 节）；Kotlin 补 `11` 未单独实测。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `message` | — | 模块分发 | `[权威]` `common.js:223`；`[次要]` `MessageApi.kt:117` | 静态推导 |
| `__act` | string | 是 | query | `message` | — | 动作分发 | `[权威]` `common.js:223`；`[次要]` `MessageApi.kt:118` | 静态推导 |
| `act` | string | 是 | query | `add` | — | 子动作 | `[权威]` `common.js:223`；`[次要]` `MessageApi.kt:119` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `common.js:223` | 静态推导 |
| `mid` | long | 是 | body（JS）/query（Kotlin） | 会话 ID | — | 会话标识 | `[权威]` `common.js:224`、`message.js:286`；`[次要]` `MessageApi.kt:123` | 静态推导 |
| `to` | string/list | 是 | body（JS）/query（Kotlin） | 逗号分隔 UID 或用户名 | — | 待添加参与者 | `[权威]` `common.js:224`、`message.js:283`；`[次要]` `MessageApi.kt:124` | 静态推导 |
| `asuid` | uid | 否 | query | 用户 ID | — | JS 代理身份参数 | `[权威]` `common.js:223` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=message&__act=message&act=add&raw=3' \
  --data-urlencode 'mid=<MID>' \
  --data-urlencode 'to=<TO_UID_OR_NAME>'
```
**响应结构示意（`[实测]` 2026-12-08，9.13 节）**：主账号对已有会话添加版主返回 **`"你每天只能发起1个新对话"`**——添加参与者对被添加者即新对话，受同一每日配额限制（`message.js:289-294`）。
**错误**：同 `new`。

---

## 6. 移除参与者 `kick` / `leave_topic` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:245-249`、`message.js:719-728`；`[次要]` `MessageApi.kt:133-144`（方法名 `kick`）。
**请求**：`POST /nuke.php?__lib=message&__act=message&act=leave_topic&raw=3`；JS body，Kotlin query。
**`__output`**：JS 未传（`raw=3`）；Kotlin 拦截器补 `11`。`[实测]` JS 形态有效（9.8 节）；Kotlin 补 `11` 未单独实测。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `message` | — | 模块分发 | `[权威]` `common.js:247`；`[次要]` `MessageApi.kt:136` | 静态推导 |
| `__act` | string | 是 | query | `message` | — | 动作分发 | `[权威]` `common.js:247`；`[次要]` `MessageApi.kt:137` | 静态推导 |
| `act` | string | 是 | query | `leave_topic` | — | 子动作 | `[权威]` `common.js:247`；`[次要]` `MessageApi.kt:138` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `common.js:247` | 静态推导 |
| `mid` | long | 是 | body（JS）/query（Kotlin） | 会话 ID | — | 会话标识 | `[权威]` `common.js:248`；`[次要]` `MessageApi.kt:142` | 静态推导 |
| `luid` | long | 是 | body（JS）/query（Kotlin） | 用户 ID | — | 被移除用户 | `[权威]` `common.js:248`；`[次要]` `MessageApi.kt:143` | 静态推导 |
| `asuid` | uid | 否 | query | 用户 ID | — | JS 代理身份参数 | `[权威]` `common.js:247` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=message&__act=message&act=leave_topic&raw=3' \
  --data-urlencode 'mid=<MID>' \
  --data-urlencode 'luid=<TARGET_UID>'
```
**响应结构示意（`[实测]` 2026-12-08，9.13 节）**：版主对**未参与**的会话执行 `leave_topic` 也返回 `"操作成功"`——**宽松语义**，是否真校验参与状态待确认（`message.js:724-726`）。
**错误**：同 `new`。

---

## 7. 黑名单列表 `blockList` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:251-252`、`message.js:320-375`；`[次要]` `MessageApi.kt:150-158`。
**请求**：`GET /nuke.php?__lib=message&__act=message&act=list_block&raw=1`。
**`__output`**：`[权威]` JS 未传，使用 `raw=1`；Kotlin 拦截器补 `11`。官方契约值待确认；不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `message` | — | 模块分发 | `[权威]` `common.js:252`；`[次要]` `MessageApi.kt:153` | 静态推导 |
| `__act` | string | 是 | query | `message` | — | 动作分发 | `[权威]` `common.js:252`；`[次要]` `MessageApi.kt:154` | 静态推导 |
| `act` | string | 是 | query | `list_block` | — | 子动作 | `[权威]` `common.js:252`；`[次要]` `MessageApi.kt:155` | 静态推导 |
| `raw` | int | 否 | query | `1` | — | JS 旧式输出参数 | `[权威]` `common.js:252` | 静态推导 |
| `rand` | int | 否 | query | `Math.floor(Date.now()/3000)` | 3 秒桶 | JS 防缓存参数；Kotlin 未传 | `[权威]` `common.js:252` | 静态推导 |
| `asuid` | uid | 否 | query | 用户 ID | — | JS 代理身份参数 | `[权威]` `common.js:252` | 静态推导 |

**请求示例（静态推导）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=message&__act=message&act=list_block&raw=1'
```
**响应结构示意（`[实测]` 2026-12-07：有黑名单时）**：`raw=1` 返回裸 JSON（无 script 包裹），`{ "data": { "0": { "0": { "uid": <UID>, "username": "<用户名>", "avatar": "" } }, "time": <ts> } }`——数字键对象；无黑名单时 `data["0"]` 为空 `{}`。Kotlin 以 `List<List<SimpleUserInfo>>` 解析（`MessageApi.kt:158`），JS 对字符串/对象分别渲染（`message.js:335-339`）。

**`[实测]` 2026-12-09 补充：`__output` 影响 `data` 容器形态（语义相同、类型不同）**：
- `__output=8`：`data` 为**数字键对象**，`data["0"]` 内仍为数字键对象（`{"0":{"uid":...,"username":...},"1":{...}}`）——与上示一致。
- `__output=11`：`data` 为**数组套数组**，`data[0]` 是用户对象数组（`{"data":[[{"uid":...,"username":...},...]],"time":...}`），即 Kotlin `List<List<SimpleUserInfo>>` 的原始形态。
- 两者条目字段完全相同（`uid/username/avatar`），仅容器类型不同；客户端须按 `__output` 分别归一，不可假定 `data["0"]` 恒为对象。web-vite 读取固定用 `__output=8`。
**错误**：`r.error` / 无 `data` 分别显示 `r.error` / “无数据”（`message.js:331-337`）。

---

## 8. 添加黑名单 `blockAdd` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:227-231`、`message.js:300-317`；`[次要]` `MessageApi.kt:165-175`。
**请求**：`POST /nuke.php?__lib=message&__act=message&act=add_block&raw=3`；JS body，Kotlin query。
**`__output`**：JS 未传（`raw=3`）；Kotlin 拦截器补 `11`。`[实测]` JS 形态有效（9.8 节）；Kotlin 补 `11` 未单独实测。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `message` | — | 模块分发 | `[权威]` `common.js:229`；`[次要]` `MessageApi.kt:168` | 静态推导 |
| `__act` | string | 是 | query | `message` | — | 动作分发 | `[权威]` `common.js:229`；`[次要]` `MessageApi.kt:169` | 静态推导 |
| `act` | string | 是 | query | `add_block` | — | 子动作 | `[权威]` `common.js:229`；`[次要]` `MessageApi.kt:170` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `common.js:229` | 静态推导 |
| `buids` | string/list | 是 | body（JS）/query（Kotlin） | 用户 ID 或逗号列表 | — | 被加入黑名单的用户 | `[权威]` `common.js:230`、`message.js:304`；`[次要]` `MessageApi.kt:174` | 静态推导 |
| `asuid` | uid | 否 | query | 用户 ID | — | JS 代理身份参数 | `[权威]` `common.js:229` | 静态推导 |

**请求示例（JS 形态；`[实测]` 2026-12-07 闭环成功）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=message&__act=message&act=add_block&raw=3' \
  --data-urlencode 'buids=<TARGET_UID>'
```
**响应结构示意（`[实测]` 2026-12-07：add/del 均闭环成功）**：`data[0]="操作成功"`（script 包裹）；`list_block`（#7，`raw=1`）即时反映：添加后 `data.0` 为数字键对象 `{uid,username,avatar}`，删除后为空 `{}`。
**错误**：同 `new`。

---

## 9. 删除黑名单 `blockDel` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:239-243`、`message.js:707-717`；`[次要]` `MessageApi.kt:182-192`。
**请求**：`POST /nuke.php?__lib=message&__act=message&act=del_block&raw=3`；JS body，Kotlin query。
**`__output`**：JS 未传（`raw=3`）；Kotlin 拦截器补 `11`。`[实测]` JS 形态有效（9.8 节）；Kotlin 补 `11` 未单独实测。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `message` | — | 模块分发 | `[权威]` `common.js:241`；`[次要]` `MessageApi.kt:185` | 静态推导 |
| `__act` | string | 是 | query | `message` | — | 动作分发 | `[权威]` `common.js:241`；`[次要]` `MessageApi.kt:186` | 静态推导 |
| `act` | string | 是 | query | `del_block` | — | 子动作 | `[权威]` `common.js:241`；`[次要]` `MessageApi.kt:187` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `common.js:241` | 静态推导 |
| `buids` | string/list | 是 | body（JS）/query（Kotlin） | 用户 ID 或逗号列表 | — | 被移除黑名单的用户 | `[权威]` `common.js:242`、`message.js:710`；`[次要]` `MessageApi.kt:191` | 静态推导 |
| `asuid` | uid | 否 | query | 用户 ID | — | JS 代理身份参数 | `[权威]` `common.js:241` | 静态推导 |

**请求示例（JS 形态；`[实测]` 2026-12-07 闭环成功）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=message&__act=message&act=del_block&raw=3' \
  --data-urlencode 'buids=<TARGET_UID>'
```
**响应结构示意（`[实测]` 2026-12-07：删除成功）**：`data[0]="操作成功"`（script 包裹）；`list_block` 即时恢复空对象（`message.js:712-714`）。
**错误**：同 `new`。

---

## 10. 删除私信会话 `del_topic` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `common.js:233-237`、`message.js:731-740`（`_delTopic`）。`MessageApi.kt` 未声明该方法。
**请求**：`POST /nuke.php?__lib=message&__act=message&act=del_topic&raw=3`。
**`__output`**：JS 未传（`raw=3`）；官方契约值待确认；不默认 11。**`[实测]`（2026-12-08，9.13 节）**：对 bit=0 普通会话，发送方与接收方均返回 `"权限不够"`——接口对普通账号受限。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `message` | — | 模块分发 | `[权威]` `common.js:235` | 静态推导 |
| `__act` | string | 是 | query | `message` | — | 动作分发 | `[权威]` `common.js:235` | 静态推导 |
| `act` | string | 是 | query | `del_topic` | — | 子动作 | `[权威]` `common.js:235` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `common.js:235` | 静态推导 |
| `mid` | long/string | 是 | body | 会话 ID 或逗号分隔会话 ID | — | JS 批量勾选后拼成逗号串 | `[权威]` `common.js:236`、`message.js:696,734` | 静态推导 |
| `asuid` | uid | 否 | query | 用户 ID | — | JS 代理身份参数 | `[权威]` `common.js:235` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=message&__act=message&act=del_topic&raw=3' \
  --data-urlencode 'mid=<MID>'
```
**响应结构示意（`[实测]` 2026-12-08，9.13 节）**：`{"data":{"0":"权限不够"}}`——对 bit=0 普通会话，**发送方与接收方均被拒**（调用形态与官方 JS `messageDel` 一致）——普通账号无法通过 API 删除会话，接口标记受限（`message.js:736-738`）。
**错误**：同 `new`。

---

## 待确认项

1. `raw=1`/`raw=3` 与 `__output` 的精确等价关系；本文只记录 JS 实际拼接值，不把它们改写成 `__output=11`。
2. `list`/`read`/`list_block` 的 Kotlin 显式 `__output=8`/默认补 `11` 与官方 JS `raw=1`/`__output=3` 的差异；~~服务端支持集合未实测~~ **`[实测]`（9.15 节，2026-12-08）**：三接口的 `__output=11`（Kotlin 默认形态）**均有效**，data 结构与 8 相同。
3. `asuid`、`isolate`、`rand` 是否属于官方长期契约，还是前端兼容参数；`asuid` 的含义未在 JS 注释中明确。
4. ~~所有写操作（新建/回复/添加/移除/黑名单增删/删除会话）均未执行实测~~。`[实测]` 黑名单 `add_block`/`del_block` 已闭环（9.8 节）；**`reply` 成功闭环（9.13 节：bot 回复 + 主账号读回一致）**；`new`/`add` 实测遇 **`"你每天只能发起1个新对话"`** 每日配额限制（9.13 节，成功形态次日补测）；`leave_topic` 宽松语义（对未参与会话也"操作成功"）；**`del_topic` 对普通账号返回"权限不够"（发送方/接收方均被拒，接口受限）**。
5. `message.js:910-927` 的 `tmp_message` 调试函数包含硬编码 UID/文案，仅证明 `act=new` 调用形态，不作为示例数据来源。

---

## 实测补充（2026-12-10，web-vite 私信模块落地）

> 账号：bot `63137267`（少前涩图bot）、主 `39841854`、`25020670`（银之石）。会话只用自建的两个：`mid=5848173`（bot↔主）、`mid=5848174`（主↔bot）；参数统一 `__lib=message&__act=message&act=<动作>&raw=3&__output=11&__inchst=UTF8`（URL query），表单字段放 body。

| 动作 | 请求 | 实测返回 |
|---|---|---|
| `reply` | `mid=5848173&subject=&content=…` | `{"data":["操作成功"]}`；随后 `act=read&mid=5848173&page=1&__output=8` 读回新消息（`allmsgs` 末项 content 一致，`data`={} 表示该条不再带参与者串） |
| `add` | `mid=5848173&to=25020670` | `{"data":["操作成功"]}`（bot 当天新对话配额尚未用尽） |
| `leave_topic` | `mid=5848173&luid=25020670`（以被添加者身份） | `{"data":["操作成功"]}`，宽松语义复现 |
| `new` | `subject=…&content=…&to=39841854` | `{"data":["操作成功"]}`（成功形态）；配额用尽时同 9.13 节「你每天只能发起1个新对话」 |
| `del_topic` | `mid=5848174` | `{"error":["权限不够"]}`——普通账号确认受限（与 9.13 节一致） |

补充事实：

1. **`__output=11` 的 `data` 是数组**（`["操作成功"]`），`__output=8` 是数字键对象；客户端的提示文案提取要同时兼容这两种（`MessageApi.md` §「写操作统一文案」）。
2. **`read` 的 `allmsgs` 只有首条消息带 `data["2"]`** 参与者串，后续回复 `data` 为 `{}`；参与者应从 `userInfo` / 列表 `all_user` 取，不能逐条读 `data["2"]`。
3. `act=reply` 的 `subject` 可传空串（对话标题不变），服务端不回显标题。

## 实测补充（2026-12-10，系统发起会话的识别与不可回复）

> 主账号 `39841854`，只读 `act=list` / `act=read`（`__output=8`）。系统会话样本 `mid=1231981`「你完成了任务 每日签到得N币」，普通会话对照 `mid=5848173`（bot↔主）。

| 观察点 | 系统会话（mid=1231981） | 普通会话（mid=5848173） |
|---|---|---|
| 列表项 `from` / `from_username` | `0` / `""` | `63137267` / `少前涩图bot` |
| 列表项 `all_user` | `""`（空串） | `39841854\t左牵黄右擒苍\t63137267\t少前涩图bot` |
| 列表项 `bit` / `sbit` | `8` / `8` | `1` / `1` |
| `read` 的 `userInfo` | 含 `"0": {uid:0, username:"#SYSTEM#", groupid:-1, memberid:39, honor:"系统账号"}` | 只含真人 uid 键 |
| `read` 的 `starterUid` | `""` | `""` |

结论：

1. **系统会话只能靠 `userInfo` 认**：`userInfo["0"]` 的 `uid=0` / `username="#SYSTEM#"` / `honor="系统账号"`。由系统发起的会话服务端不接受回复，客户端必须禁用回复入口（web-vite：`MessagesView.vue` 的 `systemLocked` + `message.ts` 的 `isSystemAccount`）。
2. **`groupid=-1`、`memberid=39` 不是系统标记**：普通用户（bot `63137267`）的 `userInfo` 同样是 `groupid:-1, memberid:39`（那是所属「学徒」组的元数据）。只按这两个位判断会把所有正常会话误锁。
3. **`read` 的 `starterUid` 恒为空串**（两种会话都空），不能当发起人依据；`allUsers` 同样为空串。发起人用列表项的 `from`（`0` = 系统）判断。
4. 系统会话 `posts` 很大（样本 1697 条，逐条任务通知），`nextPage` 正常分页，客户端不需要为它做特殊加载逻辑。
