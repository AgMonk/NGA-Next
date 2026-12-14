# FollowApi（关注）

> 对应 Kotlin 文件：`D:/work/source/kotlin/nga-web-api/src/main/kotlin/com/gin/nga/api/FollowApi.kt`（`FollowApi.kt:25-101`）
> 主要官方 JS 来源：`NGA-OFFICIAL-JS/data/common.js:3675-3694`、`ucp.js:956-1096`、`commonSpec.js:2069-2114`；`scripts.json` 中 `ucp`、`commonSpec` 脚本入口。
> 来源标记：`[权威]` 官方 JS；`[次要]` Kotlin；`[实测]` 本地只读请求；`[待确认]` 证据不足。**2026-12-07 已实测（UA=`NGA_WP_JW`）**：只读 #1/#5/#6（9.7 节）；写操作 #2/#3/#4 关注/取关闭环（9.8 节）。

## 接口清单

| # | 接口 | 方法 | 路径 | 来源 | 契约状态 |
|---:|---|---|---|---|---|
| 1 | 关注动态 `dynamics` | POST | `/nuke.php` | `[权威]` + `[次要]` | 路径已确认；`__output` 两来源不同 |
| 2 | 关注操作（通用）`post` | POST | `/nuke.php` | `[权威]` + `[次要]` | `type` 位掩码已确认；`type=1/8` 已实测（9.8 节） |
| 3 | 关注用户 `follow` | POST | `/nuke.php` | `[权威]` + `[次要]` | `type=1` 已实测（9.8 节） |
| 4 | 取消关注用户 `unfollow` | POST | `/nuke.php` | `[权威]` + `[次要]` | `type=8` 已实测（9.8 节） |
| 5 | 关注列表 `list` | POST | `/nuke.php` | `[权威]` + `[次要]` | `__output=3` 已确认 |
| 6 | 旧版关注推送 `get_push` | GET | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 官方 JS 中存在但 UI 路径疑似停用 |

公共鉴权：占位 Cookie 见 `00-conventions.md:31-44,173-176`。
错误形态：`ucp.js:965-967,1017-1019` 使用 `__NUKE.doRequestIfErr`，按 `error[1]` → `error[0]` → `no data` 顺序处理（`lib.js:367-399`）。

---

## 1. 关注动态 `dynamics` `[权威]` `[次要]`

**来源**：`[权威]` `ucp.js:1009-1091`（`__lib=follow_v2&__act=get_push_list&page=`，`__output=3`）；`[次要]` `FollowApi.kt:30-38`。
**请求**：`POST /nuke.php?__lib=follow_v2&__act=get_push_list&page=<PAGE>`；官方 JS 将 `__output=3` 作为 POST 表单字段（`ucp.js:1089-1090`），Kotlin 用 `@StaticQuery` 指定 `__output=8`（`FollowApi.kt:33`）。
**`__output`**：`[权威]` JS 显式 `3`；`[次要]` Kotlin 显式 `8`。官方契约值以 JS 的 `3` 为准，`8` 为次要差异；不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `follow_v2` | — | 模块分发 | `[权威]` `ucp.js:1089`；`[次要]` `FollowApi.kt:34` | 静态推导 |
| `__act` | string | 是 | query | `get_push_list` | — | 动作名 | `[权威]` `ucp.js:1089`；`[次要]` `FollowApi.kt:35` | 静态推导 |
| `page` | int | 否 | query | 正整数 | 页 | JS 默认 `1`；Kotlin 可空 | `[权威]` `ucp.js:1014,1089`；`[次要]` `FollowApi.kt:38` | 静态推导 |
| `__output` | string/int | 否 | query/body | `3`（JS）；`8`（Kotlin） | — | 两来源不同 | `[权威]` `ucp.js:1090`；`[次要]` `FollowApi.kt:33` | 静态推导；差异待确认 |

**请求示例（静态推导）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__output=3' \
  'https://bbs.nga.cn/nuke.php?__lib=follow_v2&__act=get_push_list&page=1'
```
**响应结构示意（`[实测]` 2026-12-07：成功，约 60KB）**：官方 JS 形态（query `__lib=follow_v2&__act=get_push_list&page=1` + body `__output=3`）有效；`data["0"]` 为数字键动态对象（实测含 `summary` 字段，如「你关注的 [uid=...]xxx[/uid] 发布了主题 [tid=...]xxx[/tid]」），静态推导的 `d.data[0..4]` 结构大体吻合。别名 `0`–`4` 对应这些字段（`[次要]` `FollowStatusData.kt:13-47`）。
**错误**：`error` / 空 `data` 时 `alert(e)`；无更多页时 JS 提示“没有更多页了”（`ucp.js:1017-1019,1072-1074`）。

---

## 2. 关注操作（通用）`post` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:3675-3694`（`commonui.follow(x,id)`，`__lib=follow_v2&__act=follow&type=x`）；`[次要]` `FollowApi.kt:46-56`。
**请求**：`POST /nuke.php?__lib=follow_v2&__act=follow`；官方 JS 参数走 POST 表单，Kotlin `@Query` 放 query。
**`__output`**：JS 传 `raw=3`，未传 `__output`；Kotlin 拦截器补 `11`。`[实测]` JS 形态（`raw=3`）有效（9.8 节）；Kotlin 补 `11` 未单独实测。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `follow_v2` | — | 模块分发 | `[权威]` `common.js:3691`；`[次要]` `FollowApi.kt:49` | 静态推导 |
| `__act` | string | 是 | query | `follow` | — | 动作名 | `[权威]` `common.js:3691`；`[次要]` `FollowApi.kt:50` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `common.js:3691` | 静态推导 |
| `id` | long | 是 | body（JS）/query（Kotlin） | 用户/主题/回复 ID，取决于 `type` | — | 操作目标 | `[权威]` `common.js:3691`；`[次要]` `FollowApi.kt:54` | 静态推导 |
| `type` | int | 是 | body（JS）/query（Kotlin） | `1` 关注用户、`2` 关注主题、`4` 关注回复、`8` 取消关注用户、`16` 取消关注主题、`32` 取消关注回复、`64` 关注用户回复、`128` 取消关注用户回复 | — | 位掩码；JS 注释与 Kotlin `FollowType` 一致 | `[权威]` `common.js:3675-3683,3691`；`[次要]` `FollowType.kt:12-54` | 静态推导 |

**请求示例（JS 形态；`[实测]` 2026-12-07 闭环成功）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'id=<TARGET_ID>' \
  --data-urlencode 'type=2' \
  'https://bbs.nga.cn/nuke.php?__lib=follow_v2&__act=follow&raw=3'
```
**响应结构示意（`[实测]` 2026-12-07）**：`data` 为提示文本（`data[0]="操作成功"`，script 包裹）；Kotlin 声明 `NgaResponse<List<String>>`（`FollowApi.kt:56`）与实测吻合。JS 使用默认 `doRequest` 回调展示 `data` 或 `error`（`lib.js:1131-1150`）。
**错误**：`error` / 无 `data` 按 `lib.js:367-399,1131-1150`；未登录时 JS 先 `alert('你没有登录')`（`common.js:3685-3686`）。

---

## 3. 关注用户 `follow` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:3675-3694` 中 `x=1` 分支、`ucp.js:159`；`[次要]` `FollowApi.kt:63-71`（`type=1` 固化）。
**请求**：`POST /nuke.php?__lib=follow_v2&__act=follow&type=1`。
**`__output`**：JS 未传（`raw=3`）；Kotlin 拦截器补 `11`。`[实测]` JS 形态有效（9.8 节）；Kotlin 补 `11` 未单独实测。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `follow_v2` | — | 模块分发 | `[权威]` `common.js:3691`；`[次要]` `FollowApi.kt:66` | 静态推导 |
| `__act` | string | 是 | query | `follow` | — | 动作名 | `[权威]` `common.js:3691`；`[次要]` `FollowApi.kt:67` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `common.js:3691` | 静态推导 |
| `id` | long | 是 | body（JS）/query（Kotlin） | 用户 ID | — | 被关注用户 | `[权威]` `common.js:3691`；`[次要]` `FollowApi.kt:71` | 静态推导 |
| `type` | int | 是 | query | `1` | — | 关注用户；JS 由 `commonui.follow(1,uid)` 传入 | `[权威]` `common.js:3676,3691`；`[次要]` `FollowApi.kt:68` | 静态推导 |

**请求示例（JS 形态；`[实测]` 2026-12-07 闭环成功）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'id=<TARGET_UID>' \
  'https://bbs.nga.cn/nuke.php?__lib=follow_v2&__act=follow&type=1&raw=3'
```
**响应结构示意（`[实测]` 2026-12-07）**：`data[0]="操作成功"`（script 包裹）；列表接口即时反映（`FollowApi.kt:71`）。
**错误**：同通用 `post`；取消关注由 `ucp.js:159` 调用 `commonui.follow(8, uid)`。

---

## 4. 取消关注用户 `unfollow` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:3679,3691`（`x=8`）、`ucp.js:159,977-979`（调用 `commonui.follow(8, uid)`）；`[次要]` `FollowApi.kt:78-86`。注意 `ucp.js:1094-1096` 的 `commonui.myfollow.unfollow` 是空实现，仅记录日志，不是实际请求。
**请求**：`POST /nuke.php?__lib=follow_v2&__act=follow&type=8`。
**`__output`**：JS 未传（`raw=3`）；Kotlin 拦截器补 `11`。`[实测]` JS 形态有效（9.8 节）；Kotlin 补 `11` 未单独实测。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `follow_v2` | — | 模块分发 | `[权威]` `common.js:3691`；`[次要]` `FollowApi.kt:81` | 静态推导 |
| `__act` | string | 是 | query | `follow` | — | 动作名 | `[权威]` `common.js:3691`；`[次要]` `FollowApi.kt:82` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `common.js:3691` | 静态推导 |
| `id` | long | 是 | body（JS）/query（Kotlin） | 用户 ID | — | 被取消关注用户 | `[权威]` `ucp.js:159,979`；`[次要]` `FollowApi.kt:86` | 静态推导 |
| `type` | int | 是 | query | `8` | — | 取消关注用户 | `[权威]` `common.js:3679`；`[次要]` `FollowApi.kt:83` | 静态推导 |

**请求示例（JS 形态；`[实测]` 2026-12-07 闭环成功）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'id=<TARGET_UID>' \
  'https://bbs.nga.cn/nuke.php?__lib=follow_v2&__act=follow&type=8&raw=3'
```
**响应结构示意（`[实测]` 2026-12-07）**：`data[0]="操作成功"`（script 包裹）；`get_follow` 列表即时移除该用户（`FollowApi.kt:86`）。
**错误**：同通用 `post`。

---

## 5. 关注列表 `list` `[权威]` `[次要]`

**来源**：`[权威]` `ucp.js:958-1004`（`__lib=follow_v2&__act=get_follow&page=`，`__output=3`）；`[次要]` `FollowApi.kt:93-100`。
**请求**：`POST /nuke.php?__lib=follow_v2&__act=get_follow&page=<PAGE>`；`__output=3` 为 POST 表单字段。
**`__output`**：`[权威]` JS 显式 `3`；Kotlin 未显式传，拦截器补 `11`。官方契约值以 JS 的 `3` 为准；不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `follow_v2` | — | 模块分发 | `[权威]` `ucp.js:1001`；`[次要]` `FollowApi.kt:96` | 静态推导 |
| `__act` | string | 是 | query | `get_follow` | — | 动作名 | `[权威]` `ucp.js:1001`；`[次要]` `FollowApi.kt:97` | 静态推导 |
| `page` | int | 否 | query | 正整数 | 页 | JS 默认 `1`；Kotlin 可空 | `[权威]` `ucp.js:962,1001`；`[次要]` `FollowApi.kt:100` | 静态推导 |
| `__output` | string/int | 否 | query/body | `3` | — | JS 显式指定；Kotlin 未指定 | `[权威]` `ucp.js:1002` | 静态推导 |

**请求示例（静态推导）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__output=3' \
  'https://bbs.nga.cn/nuke.php?__lib=follow_v2&__act=get_follow&page=1'
```
**响应结构示意（`[实测]` 2026-12-07：成功）**：官方 JS 形态（query `__lib=follow_v2&__act=get_follow&page=1` + body `__output=3`）有效；`data["0"]` 为**数字键对象**（非数组），每项实测字段 `uid/username/groupid/bit_data/avatar`——静态推导的 `uid`/`username` 得到确认，另实测多出 `groupid/bit_data/avatar`。
**错误**：`error` / 空数据 `alert(e)`；无更多页时提示“没有更多页了”（`ucp.js:965-967,984-986`）。

---

## 6. 旧版关注推送 `get_push` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `commonSpec.js:2079-2114`（`__API._base+"__lib=follow&__act=get_push&raw=3"`，`a:{raw:3,start:...}`）。`commonSpec.js:2069-2070` 的 `followBlock` 直接 `return ''`，该 UI 入口疑似停用；Kotlin `FollowApi.kt` 无对应方法。
**请求**：`POST /nuke.php?__lib=follow&__act=get_push&raw=3`。
**`__output`**：JS 未传（使用 `raw=3` 与 POST 字段 `raw=3`）；官方契约值待确认；不默认 11。本文未实测该接口是否仍可用。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `follow` | — | 旧版模块名，不同于 `follow_v2` | `[权威]` `commonSpec.js:2103` | 静态推导 |
| `__act` | string | 是 | query | `get_push` | — | 动作名 | `[权威]` `commonSpec.js:2103` | 静态推导 |
| `raw` | int | 否 | query/body | `3` | — | URL 与 POST 表单均出现 | `[权威]` `commonSpec.js:2103` | 静态推导 |
| `start` | int | 否 | body | `0` 或游标 | `[待确认]` | JS 传 `st?st:0`；游标含义待确认 | `[权威]` `commonSpec.js:2103` | 静态推导；单位待确认 |

**请求示例（静态推导；`[实测]` 9.7 节返回 `UPDATING ...`，服务端停用）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'raw=3' \
  --data-urlencode 'start=0' \
  'https://bbs.nga.cn/nuke.php?__lib=follow&__act=get_push&raw=3'
```
**响应结构示意（`[实测]` 2026-12-07：接口存在但停用）**：GET `__lib=follow&__act=get_push&raw=3` 返回 `{ "error": { "0": "UPDATING ..." }, "time": <ts> }`——**服务端确认该旧版接口处于维护/停用状态**（静态推导"UI 路径疑似停用"得到服务端证实）。
**错误**：`__NUKE.doRequestIfErr` 处理 `error` / 无 `data`（`commonSpec.js:2104-2111`）。

---

## 待确认项

1. ~~`follow_v2` 动态/列表接口在官方 JS 中为 `__output=3`，Kotlin `dynamics` 为 `8`、`list` 为默认补 `11`；服务端支持集合未实测。~~ **`[实测]`（9.15 节，2026-12-08）**：`dynamics`（`get_push_list`）`__output=8` 有效；**`list`（`get_follow`）的 `__output=11` 返回 `["请求错误"]` 无效**——服务端支持 `3`/`8`/缺省，**`11` 需避开**；Kotlin 默认补 11 的拦截器行为在 `list` 上不可用（客户端形态缺陷）。
2. `commonui.myfollow.unfollow`（`ucp.js:1094-1096`）为空实现，实际取消关注走 `commonui.follow(8, uid)`；该空实现是否为遗留代码待确认。
3. ~~`commonSpec.js` 的 `__lib=follow&__act=get_push` 所在 UI 入口被 `return ''` 禁用，是否仍对服务端有效待确认。~~ `[实测]`（9.7 节）服务端返回 `UPDATING ...`，证实停用——可结项。
4. `get_push` 的 `start` 游标单位/递增规则未从 JS 片段确认。
5. ~~所有关注/取关写操作未执行实测~~。`[实测]`（9.8 节）`type=1` 关注、`type=8` 取关均闭环成功，`data[0]="操作成功"`，列表即时反映。

---

## 实测补充（`[实测]` 2026-12-10，UA=`NGA_WP_JW`，经 `/api-1` 转发端点；供 web-vite 接入）

> 详细结构与结论已并入 `00-conventions.md` §9.41，此处只列对本篇接口清单的修正。

1. **`__output=8` 三接口通吃**：#1 `get_push_list`、#5 `get_follow`、#2/#3/#4 `follow` 均可用 `__output=8`（GBK + 纯 JSON）。比官方 JS 的 `3`/`raw=3` 少一层 HTML `<script>` 包裹，客户端无需再做剥离。
2. **`get_follow` 的 `11` 确认不可用**（既有 K6 结论复现）：返回 `["请求错误"]`。本接口的客户端实现必须显式指定 `8`，不能沿用 `nukeRequest` 的默认 `11`。
3. **`get_follow` 无分页元数据**：`data[0]` 是关注条目（数字键对象），超出末页时为 `{"0":{}}`（`data[1]` 不存在）。「是否还有更多」只能靠「请求下一页看是否为空」判断。
4. **`follow` 写操作形态**：`id` 与 `type` 放 POST 表单（或 `type` 在 query）都有效，回执 `{"data":{"0":"操作成功"}}`；对不存在的关系/重复操作同样回「操作成功」，写操作幂等。
5. **`get_push_list` 分页**：35 条/页，`data[2]`=总页数、`data[3]`=当前页，可直接用于分页控件；`data[1]`（用户表）与 `data[4]`（主题表）用于把动态里的 `uid`/`tid` 补成用户名与标题。
6. **头像域名**：条目/用户表的 `avatar` 出现 `http://img.nga.178.com/avatars/…`，路径与 `img.nga.cn` 同后端，但**178 图片域名 2026-12-14 起已连不上**（00-conventions §9.57）。站点侧映射 `/static/attach/`、直连侧换域名成 `img.nga.cn`，见 §9.41 ④。

---

## 附加实测（2026-12-14，Android 客户端真机 + 1440p）

**`follow` 写操作要求账号已绑定手机**：`POST nuke.php?__lib=follow_v2&__act=follow`（body `id=<uid>&type=1|8&__output=8`）在**未绑定手机**的账号上返回

```json
{"error":{"0":"你必须绑定手机激活账号以进行此操作"},"time":1797256457}
```

即 HTTP 200 + 纯 `error.0`（无 `data`），与「关系已存在」「对方不存在」的 `{"data":{"0":"操作成功"}}` 形态完全不同。客户端要求：

| 场景 | 表现 | 要求 |
| --- | --- | --- |
| 未绑手机 | `error.0` = 你必须绑定手机… | 原样透出给用户（App 走 SnackBar），不要当网络错误重试 |
| 成功 | `data[0]` = 操作成功 | 幂等，重复关注/取关同样回成功 |
| 判态 | `ucp get` 的 `follow` 字段（1/0，看自己时缺失） | 按钮文案「关注 / 已关注」由它决定，写成功后再 `force` 重拉 |

**附带**：`get_follow` 空列表实测形态是 `{"data":{"0":{}},"time":…}`（不是 `data:[…]`），「空对象 = 到底」的判断成立；App 侧对应空态文案「还没有关注任何人」。