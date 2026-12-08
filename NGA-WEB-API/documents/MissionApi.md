# MissionApi（任务）

> 对应 Kotlin 文件：`D:/work/source/kotlin/nga-web-api/src/main/kotlin/com/gin/nga/api/MissionApi.kt`（`MissionApi.kt:25-63`）
> 主要官方 JS 来源：`NGA-OFFICIAL-JS/data/commonSpec.js:1799-1802`；`NGA-OFFICIAL-JS/scripts.json:5`。已检查 `ucp.js`、`userItem.js`、`common.js`、`admin.js`、`aipi.js`、`bbscodeSpec.js`、`notification.js`、`armory.js`，未发现用户侧 `mission` 模块的请求；官方 JS 仅出现任务管理入口。
> 来源标记：`[权威]` 官方 JS；`[次要]` Kotlin；`[实测]` 本地只读请求；`[待确认]` 证据不足。**2026-12-07 已实测只读接口（#1/#4，UA=`NGA_WP_JW`）**；写操作（#2）**未执行实测**。
> 公共鉴权与错误形态见 `00-conventions.md:31-44,149-176,173-176`；`doRequestIfErr` 规则见 `lib.js:367-399`。

## 接口清单

| # | 接口 | 方法 | 路径 | 来源 | 契约状态 |
|---:|---|---|---|---|---|
| 1 | 任务列表 `list` | GET | `/nuke.php` | `[次要]` / `[待确认]` | 官方 JS 未发现用户侧请求 |
| 2 | 检查并完成任务 `check` | POST | `/nuke.php` | `[次要]` / `[待确认]` | 写操作，未执行实测 |
| 3 | 任务管理入口 `mission_manage` | 页面链接 | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 管理端页面，非 JSON 契约 |
| 4 | 任务管理脚本 `mission_manage2 ui_js` | GET | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | `__output=2` 已确认 |

---

## 1. 任务列表 `list` `[次要]` / `[待确认]`

**来源**：`[次要]` `MissionApi.kt:32-43`（`@GET(nuke.php)`，`__lib=mission&__act=get&available=1`，`event/type` query）；`QS.kt:24,34` 定义 `VALUE_MISSION="mission"`、`VALUE_GET="get"`。在官方 JS 中未检索到 `__lib=mission&__act=get` 请求；`commonSpec.js:1799,1801-1802` 仅有 `mission_manage`/`mission_manage2` 管理入口。
**请求**：`GET /nuke.php?__lib=mission&__act=get&available=1&event=<EVENT>&type=<TYPE>`。
**`__output`**：待确认；Kotlin 未显式指定，拦截器补 `11` 仅为客户端行为（`QueryParameterInterceptor.kt:20-23`），不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `mission` | — | 模块名 | `[次要]` `MissionApi.kt:35`；`QS.kt:24` | 待确认 |
| `__act` | string | 是 | query | `get` | — | 动作名 | `[次要]` `MissionApi.kt:36`；`QS.kt:34` | 待确认 |
| `available` | int | 是 | query | `1`（Kotlin 固定） | — | 只取可领取/可用任务；语义待确认 | `[次要]` `MissionApi.kt:37` | 待确认 |
| `event` | int | 是 | query | `[次要]` `MissionEvent.kt:17-32`：`1` 签到、`2` 主题分享、`3` 组队、`4` 未知 | — | Kotlin 注释称“理论上应使用 id 字段，不排除增加” | `[次要]` `MissionApi.kt:28,41`；`MissionEvent.kt:13-36` | 待确认 |
| `type` | int | 是 | query | `[次要]` `MissionType.kt:9-49` 的位掩码；签到任务选 `COUNTER`（`toBit()=1`） | — | 多类型时按位或 | `[次要]` `MissionApi.kt:29,42`；`MissionType.kt:53-66` | 待确认 |
| `__output` | string/int | 否 | query | 未确认 | — | Kotlin 补 `11` 非服务端契约 | `[次要]` `QueryParameterInterceptor.kt:20-23` | 待确认 |

**请求示例（Kotlin 形态，静态推导，未执行实测）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=mission&__act=get&available=1&event=1&type=1'
```
**响应结构示意（`[实测]` 2026-12-07：请求可达但组合为空）**：裸 GET（无 `__output`）返回**站点首页 HTML**；加 `__output=8` 后请求可达，但 `available=1&event=1&type=1` 组合返回 `{ "data": { "0": {} }, "time": <ts> }`（空对象）——该参数组合当前无任务数据；有效 event/type 组合待进一步确认。Kotlin 侧声明 `NgaResponse<List<List<MissionInfo>>>`（`MissionApi.kt:43`），`MissionInfo.kt:17-54` 的别名为 `id/name/info/detail/stat/raw_detail/raw_stat`；`MissionDetail.kt:17-70` 使用数字键 `1/4/5/6/9/10/11/12/13/14/15/20/21/22` 映射任务字段；`MissionStatus.kt:16-50` 使用 `1/2/3/4/5/7` 映射计数与完成时间。这些均为 `[次要]` 解析约定，官方 JS 未验证。
**错误**：按 `lib.js:367-399`；任务特有业务错误未确认。

---

## 2. 检查并完成任务 `check` `[次要]` / `[待确认]`

**来源**：`[次要]` `MissionApi.kt:52-62`（`@POST(nuke.php)`，`__lib=mission&__act=checkin_count_add`，`mid/no_complete` query）。官方 JS 未发现该请求；`commonSpec.js:1799-1802` 的管理入口动作不同。
**请求**：`POST /nuke.php?__lib=mission&__act=checkin_count_add[&mid=<MISSION_ID>][&no_complete=1]`。
**`__output`**：待确认；Kotlin 未显式指定，拦截器补 `11` 仅为客户端行为。
**未执行实测**：写操作，未发起请求；下方响应仅为结构示意，不代表任务完成或奖励发放。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `mission` | — | 模块名 | `[次要]` `MissionApi.kt:55` | 待确认 |
| `__act` | string | 是 | query | `checkin_count_add` | — | 动作名 | `[次要]` `MissionApi.kt:56` | 待确认 |
| `mid` | int | 是 | query | 任务 ID | — | — | `[次要]` `MissionApi.kt:60` | 待确认 |
| `no_complete` | int | 否 | query | `1` = 不要自动提交；不传时的默认行为未确认 | — | Kotlin 注释见 `MissionApi.kt:48` | `[次要]` `MissionApi.kt:48,61` | 待确认 |
| `__output` | string/int | 否 | query | 未确认 | — | Kotlin 补 `11` 非服务端契约 | `[次要]` `QueryParameterInterceptor.kt:20-23` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=mission&__act=checkin_count_add&mid=<MISSION_ID>'
```
**响应结构示意（静态推导，未实测；不代表成功）**：Kotlin 声明 `NgaResponse<MissionCheckBody>`（`MissionApi.kt:62`）；`MissionCheckBodyDeserializer.kt:20-42` 读取 `data[0]` 中首个字段值等于 `"7"` 视为完成，`data[1][0]` 解析为 `MissionInfo` 映射，`data[1][2]` 取首个字段作为奖励消息。`MissionCheckBody.kt:16-26` 定义 `completed/missionInfo/message`。该解析规则仅为 `[次要]` 推导。
**错误**：按 `lib.js:367-399`；重复完成、条件未达成等业务错误未确认。

---

## 3. 任务管理入口 `mission_manage` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `commonSpec.js:1799`（菜单项 `href:'/nuke.php?__lib=mission_manage&__act=mission_manage'`，仅对 staff 显示，见同文件 1799 行的 `check:function(){if(__GP.ubStaff)return true}`）。这是页面链接，不是脚本发起的 JSON 请求。
**请求**：`GET /nuke.php?__lib=mission_manage&__act=mission_manage`（作为浏览器导航）。
**`__output`**：待确认；官方 JS 链接未带该参数。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `mission_manage` | — | 管理模块名 | `[权威]` `commonSpec.js:1799` | 静态推导 |
| `__act` | string | 是 | query | `mission_manage` | — | 动作名 | `[权威]` `commonSpec.js:1799` | 静态推导 |
| `__output` | string/int | 否 | query | 未确认 | — | 链接未带 | `[权威]` `commonSpec.js:1799` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=mission_manage&__act=mission_manage'
```
**响应结构示意（静态推导，未实测）**：官方 JS 未读取响应内容；应为管理页面 HTML，是否支持 JSON 输出待确认。
**错误**：官方 JS 未定义该链接的错误处理；`lib.js:367-399` 适用于脚本请求，不适用于此处导航。

---

## 4. 任务管理脚本 `mission_manage2 ui_js` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `commonSpec.js:1801-1802`（`__SCRIPTS.load('/nuke.php?__lib=mission_manage2&__act=ui_js&__output=2',function(){missionManage.list()})`，仅 staff 可见）。
**请求**：`GET /nuke.php?__lib=mission_manage2&__act=ui_js&__output=2`（由脚本加载器以 `<script>` 方式获取）。
**`__output`**：`[权威]` 显式 `2`；`00-conventions.md:83-98` 中 `nuke.php` 的 `__output=2` 观测为文本 `Array`，不应按 JSON 解析。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `mission_manage2` | — | 管理模块名 | `[权威]` `commonSpec.js:1802` | 静态推导 |
| `__act` | string | 是 | query | `ui_js` | — | 动作名 | `[权威]` `commonSpec.js:1802` | 静态推导 |
| `__output` | string/int | 是 | query | `2` | — | JS 显式指定；脚本加载场景 | `[权威]` `commonSpec.js:1802` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=mission_manage2&__act=ui_js&__output=2'
```
**响应结构示意（`[实测]` 2026-12-07：普通账号无权限）**：GET `__lib=mission_manage2&__act=ui_js&__output=2` 返回 **12 字节纯文本 `权限不够`**（非 JSON/script 包裹——本接口错误形态特殊，为裸文本）。任务管理脚本需版面/全局管理权限；`commonSpec.js:1802` 加载后调用 `missionManage.list()`。
**错误**：脚本加载失败由页面加载器处理；官方 JS 未展示 `error` 分支。

---

## 待确认项

1. 用户侧 `mission` 模块在官方 JS 中完全未出现；`list`/`check` 的 `__lib`、`__act`、`available=1`、`event/type/mid` 均仅有 `[次要]` Kotlin 证据。**`[静态确认]`（9.16 节）维持**，且 Kotlin 注释补充语义指引：`event`=任务触发类型（`MissionEvent.id`，签到任务选 `SIGN_IN`）、`type`=任务类型位或（`MissionType.toBit`，签到选 `COUNTER`）——**后续实测应优先尝试 `event=<SIGN_IN_id>&type=<COUNTER_bit>` 组合**（9.7 的 `event=1&type=1` 组合为空可能即因组合错误）。
2. `MissionEvent` 与 `MissionType` 的取值和位掩码语义来自 Kotlin 枚举（`MissionEvent.kt:17-32`、`MissionType.kt:9-66`）；服务端是否仍支持这些值、是否扩展待确认。
3. `check` 的 `no_complete=1` 在 Kotlin 注释中称“不要自动提交”，服务端默认行为与返回值未确认。
4. `MissionCheckBodyDeserializer.kt:26` 用 `"7"` 判定完成；该数字含义未确认。
5. 官方 JS 中仅有 staff 可见的任务管理入口（`commonSpec.js:1799-1802`）；其后续接口（如 `missionManage.list()` 内部请求）未在所提供脚本中定义，待确认。
6. `check` 为写操作，未执行实测；成功响应、奖励发放与业务错误码未验证。
7. `AccountApi.md` 中的 `check_in` 签到模块与本文 `mission` 模块的关联（签到是否触发任务）未确认。
