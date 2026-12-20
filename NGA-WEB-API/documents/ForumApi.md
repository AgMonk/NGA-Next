# ForumApi（版面搜索/屏蔽/收藏）

> 对应 Kotlin 文件：`D:/work/source/kotlin/nga-web-api/src/main/kotlin/com/gin/nga/api/ForumApi.kt`（`ForumApi.kt:34-149`）
> 主要官方 JS 来源：`NGA-OFFICIAL-JS/data/common.js:8235-8238,8352`、`commonSpec.js:1251-1255`、`forum.js:888-894,936-949,1151-1164`；`scripts.json:4` 给出 `forum` 脚本入口。
> 来源标记：`[权威]` 官方 JS；`[次要]` Kotlin；`[实测]` 本地只读请求；`[待确认]` 证据不足。**2026-12-07 实测进度**：#1/#2 只读实测（9.1 节）；#3/#4 子版面屏蔽写闭环、#6/#7 收藏版面写闭环已实测（9.4 节）；#9 `getModifyInfo` 版主账号实测（9.3 节）；#8 `favorSync` 未实测。

## 接口清单

| # | 接口 | 方法 | 路径 | 来源 | 契约状态 |
|---:|---|---|---|---|---|
| 1 | 版面搜索 `search` | GET | `/forum.php` | `[权威]` + `[次要]` | `key` 已确认；`page` 仅 Kotlin |
| 2 | 子版面屏蔽列表 `blockSubForumList` | GET | `/nuke.php` | `[次要]`（JS 未确认） | 仅 Kotlin，待确认 |
| 3 | 添加子版面屏蔽 `blockSubForumAdd` | POST | `/nuke.php` | `[权威]` + `[次要]` | 已实测（9.4 节，版主账号 set 形态） |
| 4 | 移除子版面屏蔽 `blockSubForumDel` | POST | `/nuke.php` | `[权威]` + `[次要]` | 已实测（9.4 节，版主账号 set 形态） |
| 5 | 收藏版面列表 `favorList` | GET | `/nuke.php` | `[次要]`（JS 未确认） | 已实测（9.1 节）；**合集条目字段形态实测见 #5** |
| 6 | 添加收藏版面 `favorAdd` | POST | `/nuke.php` | `[权威]` + `[次要]` | 已实测（9.4 节）；`stid` 参数名实测有效（9.23 节） |
| 7 | 删除收藏版面 `favorDel` | POST | `/nuke.php` | `[权威]` + `[次要]` | 已实测（9.4 节）；`stid` 参数名实测有效（9.23 节） |
| 8 | 收藏同步 `favorSync` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 未执行实测 |
| 9 | 版面管理信息 `getModifyInfo` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 已实测（9.3 节，版主账号） |

公共鉴权：浏览器由 Cookie 自动携带；示例统一使用占位符 `ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>`（`00-conventions.md:31-44,173-176`）。

错误形态：官方 JS 先检查 `error[1]`，再回退 `error[0]`；无 `data` 显示 `no data` / `ERROR NO DATA`；加载失败显示 `ERROR REQUEST` / `SERVER_RETURN_<status>`（`[权威]` `lib.js:367-399,1121-1153`）。收藏/屏蔽写操作在 JS 中多直接 `alert(e ? e : d.data[0])`（`forum.js:939-944`）。

---

## 1. 版面搜索 `search` `[权威]` `[次要]`

**来源**：`[权威]` `commonSpec.js:1251-1255`（搜索表单 `fo.action = '/forum.php?'`、`foi.name='key'`）、`forum.js:234-236`（分类链接同样指向 `/thread.php?key=`，非本接口）；`[次要]` `ForumApi.kt:41-45`、`ForumInfo.kt:10-33`。
**请求**：`GET /forum.php?key=<keyword>`；Kotlin 为 `@GET(forum.php)` 并附加 `key`、`page`。
**`__output`**：JS 与 Kotlin 均未传；待确认（Kotlin 拦截器补 `11` 仅为客户端行为，`00-conventions.md:105`）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `key` | string | 是 | query | 关键词，由表单输入 | — | JS 表单字段名 `key` | `[权威]` `commonSpec.js:1252-1254`；`[次要]` `ForumApi.kt:43` | 静态推导 |
| `page` | int | 否 | query | 正整数 | 页 | 仅 Kotlin 声明；JS 搜索表单未确认 | `[次要]` `ForumApi.kt:44` | 待确认 |
| `__output` | int | 否 | query | 未确认 | — | 不默认 11 | — | 待确认 |

**请求示例（静态推导）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/forum.php?key=<KEYWORD>'
```
**响应结构示意（`[实测]` 2026-12-07，`key=NGA&__output=11`）**：Content-Type `text/json;charset=UTF-8`，`data` 为**数组**（100 项），每项实测字段：`fid, stid, name, topic_misc_var, index, relevance, descrip, url, parent`（`parent` 为嵌套版面对象）——与 Kotlin `ForumInfo` 别名（`fid/id/info/name/stid/url/descrip/relevance/index/parent`）高度吻合；实测未见 `id` 别名键（数据用 `fid`）。不带 `__output` 时返回完整 HTML 页面（49KB，200）。`page` 参数未复测。

**`[实测]` 2026-12-14（Android 客户端直连）：本接口需要登录态**——匿名请求（无 Cookie，UA `NGA_WP_JW`）返回 **HTTP 200 + 业务错误** `{"error":["2048:必须登录才能使用此功能",null,null],"data":{"__MESSAGE":{"0":2048,"1":"必须登录才能使用此功能","3":200}}}`（HTTP 状态码 200、业务码 2048，不是 403/410）。客户端判定：`error.0` 含「必须登录」→ 引导登录（needLogin），不当错误页展示。实测记录字段（返回给登录用户的行内没有版主/今日帖数字段，想要这两个信息需另查版面页）。
**错误**：按公共 `error` / 空 `data` 规则处理；未实测错误分支。

---

## 2. 子版面屏蔽列表 `blockSubForumList` `[次要]` `[待确认]`

**来源**：`[次要]` `ForumApi.kt:52-60`、`BlockedSubForum.kt:12-15`、`QS.kt:29,31,34`。官方 JS 仅出现 `__lib=user_option&__act=set` 的写入分支（`[权威]` `forum.js:888-894`、`common.js:5979`），未发现本列表读取调用。
**请求**：Kotlin `@GET(nuke.php)`，固定 `__lib=user_option`、`info=add_to_block_tids`、`__act=get`，附 `fid`。
**`__output`**：Kotlin 未显式传；官方 JS 未确认；待确认，不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `user_option` | — | 模块分发 | `[次要]` `ForumApi.kt:55`、`QS.kt:29` | 待确认 |
| `info` | string | 是 | query | `add_to_block_tids` | — | 屏蔽项标识 | `[次要]` `ForumApi.kt:56`、`QS.kt:31`；`[权威]` `forum.js:891` 仅确认 set 分支 | 待确认 |
| `__act` | string | 是 | query | `get`（Kotlin） | — | JS 只确认 `set` | `[次要]` `ForumApi.kt:57` | 待确认 |
| `fid` | long | 是 | query | 主版面 ID | — | — | `[次要]` `ForumApi.kt:60` | 待确认 |
| `__output` | int | 否 | query | 未确认 | — | 不默认 11 | — | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=user_option&info=add_to_block_tids&__act=get&fid=<FID>'
```
**响应结构示意（`[实测]` 2026-12-07：**HTTP 500 + 空响应体**）**：`__lib=user_option&info=add_to_block_tids&__act=get&fid=<FID>` 返回 **HTTP 500、Content-Type 空、body 0 字节**；追加 `__output=11` 后同样 500——**该 Kotlin 读取形态不是有效服务端契约**（与输出模式无关）。官方 JS 只确认 `set` 写入分支；`__act=get` 的读取方式（参数名/位置可能不同）需进一步确认。**Kotlin `blockSubForumList` 按当前参数在真实服务端不可用**。
**错误**：HTTP 500 空体是本组合的特征错误形态（`00-conventions.md` 9.1 新增记录①）。

---

## 3. 添加子版面屏蔽 `blockSubForumAdd` `[权威]` `[次要]`（写操作，已实测 9.4 节）

**来源**：`[权威]` `forum.js:888-894`（`commonui.ignoreTopic`，`ignore=true` 时 URL 拼 `add=<tid>`，body 带 `fid/type/info`）；`[次要]` `ForumApi.kt:68-77`、`QS.kt:29,31,35`。
**请求**：`POST /nuke.php?__lib=user_option&__act=set&raw=3&add=<mirrorId>`，body 为 `fid`、`type=1`、`info=add_to_block_tids`。Kotlin 以 `@StaticQuery` 传 `type`/`info`，`add` 用 `@Query`。
**`__output`**：`[权威]` JS 使用 `raw=3`，未传 `__output`；Kotlin 未指定；待确认，不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `user_option` | — | 模块分发 | `[权威]` `forum.js:890`；`[次要]` `ForumApi.kt:71` | 静态推导 |
| `__act` | string | 是 | query | `set` | — | 动作 | `[权威]` `forum.js:890`；`[次要]` `ForumApi.kt:73` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `forum.js:890` | 静态推导 |
| `add` | long | 是 | query | 镜像帖 ID / `mirrorId` | — | JS 拼在 URL；可来自 `SubForum.mirrorId` 或 `TopicInfo.topicId` | `[权威]` `forum.js:890`；`[次要]` `ForumApi.kt:77`、`SubForum.kt:19` | 静态推导 |
| `fid` | long | 是 | body（JS）/query（Kotlin） | 主版面 ID | — | — | `[权威]` `forum.js:891`；`[次要]` `ForumApi.kt:77` | 静态推导 |
| `type` | int | 是 | body（JS）/query（Kotlin） | `1` | — | JS/Kotlin 均固定 | `[权威]` `forum.js:891`；`[次要]` `ForumApi.kt:74` | 静态推导 |
| `info` | string | 是 | body（JS）/query（Kotlin） | `add_to_block_tids` | — | 屏蔽项标识 | `[权威]` `forum.js:891`；`[次要]` `ForumApi.kt:75` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=user_option&__act=set&raw=3&add=<MIRROR_ID>' \
  --data-urlencode 'fid=<FID>' \
  --data-urlencode 'type=1' \
  --data-urlencode 'info=add_to_block_tids'
```
**响应结构示意（`[实测]` 2026-12-07，版主账号可逆验证）**：`add=<tid>` + body `fid/type=1/info=add_to_block_tids` 返回 `{ "data": { "0": "操作成功 请刷新页面" }, "time": <ts> }`（script 包裹）——**Kotlin 的 `__lib=user_option&__act=set` 写形态有效**（与 #2 读取形态 500 形成对比）。`commonui.ignoreTopic` 未读取响应（`[次要]` `ForumApi.kt:77`；`[权威]` `forum.js:889-894`）。
**错误**：按公共 `error` / 空 `data` 规则处理；未实测。

---

## 4. 移除子版面屏蔽 `blockSubForumDel` `[权威]` `[次要]`（写操作，已实测 9.4 节）

**来源**：`[权威]` `forum.js:888-894`（`ignore=false` 时 URL 拼 `del=<tid>`）；`[次要]` `ForumApi.kt:85-94`、`QS.kt:37`。
**请求**：`POST /nuke.php?__lib=user_option&__act=set&raw=3&del=<mirrorId>`，body 同上。
**`__output`**：`[权威]` `raw=3`，未传 `__output`；Kotlin 未指定；待确认。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `user_option` | — | 模块分发 | `[权威]` `forum.js:890`；`[次要]` `ForumApi.kt:88` | 静态推导 |
| `__act` | string | 是 | query | `set` | — | 动作 | `[权威]` `forum.js:890`；`[次要]` `ForumApi.kt:90` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `forum.js:890` | 静态推导 |
| `del` | long | 是 | query | 镜像帖 ID / `mirrorId` | — | — | `[权威]` `forum.js:890`；`[次要]` `ForumApi.kt:94` | 静态推导 |
| `fid` | long | 是 | body（JS）/query（Kotlin） | 主版面 ID | — | — | `[权威]` `forum.js:891`；`[次要]` `ForumApi.kt:94` | 静态推导 |
| `type` | int | 是 | body（JS）/query（Kotlin） | `1` | — | JS/Kotlin 均固定 | `[权威]` `forum.js:891`；`[次要]` `ForumApi.kt:91` | 静态推导 |
| `info` | string | 是 | body（JS）/query（Kotlin） | `add_to_block_tids` | — | 屏蔽项标识 | `[权威]` `forum.js:891`；`[次要]` `ForumApi.kt:92` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=user_option&__act=set&raw=3&del=<MIRROR_ID>' \
  --data-urlencode 'fid=<FID>' \
  --data-urlencode 'type=1' \
  --data-urlencode 'info=add_to_block_tids'
```
**响应结构示意（`[实测]` 2026-12-07，版主账号可逆验证）**：`del=<tid>` 同 body 返回 `{ "data": { "0": "操作成功 请刷新页面" }, "time": <ts> }`——add→del 成对执行完成恢复，写入生效。

**勾选语义（`[权威]` `common.js:5847-5854` + `[实测]` 2026-12-13，fid=-195362）**：`add_to_block_tids` 是**屏蔽列表**，因此

| 用户操作 | 调用 | 列表项 `bit` 变化 |
|---|---|---|
| 勾选「合并显示」 | `del=<mirrorId>` | `-4 / -256`（实测 2858 → 2606） |
| 取消勾选「屏蔽」 | `add=<mirrorId>` | `-4 / +256`（实测 2606 → 2858） |

勾选态只看 `bit & 4`（官方 `checked` 取 `f[4]&4`）；`bit & 256` 为已屏蔽。可配置判据 `bit&2 || (bit&768)==768 || (bit&1280)==1280`（`common.js:5836`）。`__output=11` 时响应 `data` 为**数组** `["操作成功 请刷新页面"]`，不是对象键形态。
**错误**：按公共规则；未实测。

---

## 5. 收藏版面列表 `favorList` `[次要]` `[待确认]`

**来源**：`[次要]` `ForumApi.kt:100-108`、`FavorForum.kt:12-53`、`QS.kt:27-28,34-35`。官方 JS 只发现 `action=add/del/sync`（`common.js:8235-8238,8352`、`forum.js:939`），未发现 `action=get` 的读取调用。
**请求**：Kotlin `@GET(nuke.php)`，固定 `__lib=forum_favor2`、`__act=forum_favor`、`action=get`。
**`__output`**：Kotlin 未显式传；官方 JS 未确认；待确认，不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `forum_favor2` | — | 模块分发 | `[次要]` `ForumApi.kt:103`、`QS.kt:27` | 待确认 |
| `__act` | string | 是 | query | `forum_favor` | — | 动作 | `[次要]` `ForumApi.kt:104`、`QS.kt:28` | 待确认 |
| `action` | string | 是 | query | `get`（仅 Kotlin） | — | JS 确认 `add`/`del`/`sync`，未确认 `get` | `[次要]` `ForumApi.kt:105` | 待确认 |
| `__output` | int | 否 | query | 未确认 | — | 不默认 11 | — | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=forum_favor2&__act=forum_favor&action=get'
```
**响应结构示意（`[实测]` 2026-12-07，三种形态对照）**：
- GET `action=get` **不带** `__output`：返回站点首页 HTML（1.9KB，200）——服务端未输出数据（`00-conventions.md` 9.1 记录②）。
- GET `action=get&__output=11`：返回 `application/json`，`data` 为 `[[{...}]]`（分组数组的数组）——与 Kotlin `NgaResponse<List<List<FavorForum>>>` 声明**完全吻合**。
- POST + body `__output=3`：返回 script 包裹 JSON，`data` 为 `{"0": {"0": {...}, "1": {...}}}`（数字键分组对象）。
- 每个收藏项实测字段：`id, fid, name, info`（收藏普通版面时 `info` 为空/null）。
- **`[实测]` 2026-12-09 合集收藏条目的字段形态**（bot 账号 uid=63137267 实测 `action=add&stid=35925536` → `action=get` 读回）：

  | 条目类型 | 实测字段 | 说明 |
  |---|---|---|
  | 普通版面 | `{id, fid, name, info}` | 例：`{id:-547859, fid:-547859, name:"少女前线-16LAB研究院", info:null}` |
  | **合集** | `{id, stid, name}` | ⚠️ **`fid` 字段缺失**、`id`=合集 id、`stid`=合集 id、`info` 也缺失 |

  官方 JS 对合集条目的解读同款（`common.js:8303-8306`）：
  ```js
  if(y.fid) z={fid:y.fid, stid:0, name:y.name, lock:2}        // 版面
  else if(y.id!=y.fid) z={fid:0, stid:y.id, name:y.name, lock:2} // 合集：fid 为空，stid = id
  ```
  **客户端实现要点**：合集收藏条目的 `fid` 不存在，不能用「`fid` 存在即为版面」判定；
  判据是 `stid` 存在。用 `String(f.fid)` 参与比较会得到 `"undefined"` 而误命中。
  合集收藏项的 `stid` 即合集 id，须走 `stid` 通道定位（见 `TopicListApi.md` §4.1）。

**结论修正**：`action=get` 是有效服务端契约，Kotlin 形态可用；此前"仅 Kotlin、待确认"升级为**已实测确认**，但**必须带 `__output`**。
**错误**：按公共规则；未实测错误分支。

---

## 6. 添加收藏版面 `favorAdd` `[权威]` `[次要]`（写操作，已实测 9.4 节）

**来源**：`[权威]` `forum.js:936-945`、`common.js:8230-8238`；`[次要]` `ForumApi.kt:116-127`、`FavorForum.kt:12-41`。
**请求**：`POST /nuke.php?__lib=forum_favor2&__act=forum_favor&__output=3&action=add&fid=<FID>`；JS 在合集场景将 `stid` 编码为 `fid=t<stid>`（`forum.js:939`），Kotlin 用独立的 `fid` / `stid` 参数（`ForumApi.kt:125-126`），两者冲突，不能互换而不确认。
**`__output`**：`[权威]` `3`；Kotlin 未指定；待确认（Kotlin 默认值 11 不写入官方契约）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `forum_favor2` | — | 模块分发 | `[权威]` `forum.js:939`；`[次要]` `ForumApi.kt:119` | 静态推导 |
| `__act` | string | 是 | query | `forum_favor` | — | 动作 | `[权威]` `forum.js:939`；`[次要]` `ForumApi.kt:120` | 静态推导 |
| `__output` | int | 是 | query | `3` | — | JS 固定 | `[权威]` `forum.js:939`；`[次要]` `ForumApi.kt:118` 未传 | 静态推导 |
| `action` | string | 是 | query | `add` | — | 子动作 | `[权威]` `forum.js:939`；`[次要]` `ForumApi.kt:121` | 静态推导 |
| `fid` | long/string | 二选一必填 | query/body | 版面 ID，或 `t<stid>` | — | JS 合集场景前缀 `t`；Kotlin 用独立 `stid` | `[权威]` `forum.js:939`、`common.js:8237`；`[次要]` `ForumApi.kt:125-126` | 静态推导 |
| `stid` | long | 否 | query（仅 Kotlin） | 合集 ID | — | Kotlin 独立参数；官方 JS 未确认该参数名 | `[次要]` `ForumApi.kt:126` | **`[实测]` 2026-12-09 有效**（bot 账号 `action=add&stid=35925536` → 「操作成功」，`action=get` 读回合集条目；见 #5） |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=forum_favor2&__act=forum_favor&__output=3&action=add&fid=<FID>'
```
**响应结构示意（`[实测]` 2026-12-07，可逆闭环验证）**：
- `action=add` 成功：`{ "data": { "0": "操作成功" }, "time": <ts> }`（script 包裹）——与静态推导「JS 取 `d.data[0]` 弹提示」吻合（`forum.js:941-942`）。
- **重复收藏同一版面**：`{ "error": { "0": " 你已经收藏了这个版面" }, "time": <ts> }`——非致命提示挂在 `error[0]`（与 sendPost 成功提示同形态，解析时须区分错误与提示）。
- 收藏后 `favorList`（#5）**即时反映**新增项。
**错误**：`__NUKE.doRequestIfErr` 返回 `error` 时直接 `alert(e)`（`forum.js:941-942`）；未实测。

---

## 7. 删除收藏版面 `favorDel` `[权威]` `[次要]`（写操作，已实测 9.4 节）

**来源**：`[权威]` `common.js:8215-8239`（`delRemote` 分支）；`[次要]` `ForumApi.kt:135-146`。
**请求**：`POST /nuke.php?__lib=forum_favor2&__act=forum_favor&__output=3&action=del&fid=<FID>`；合集场景同 `favorAdd`，JS 使用 `stid=<stid>` 参数名（`common.js:8237`），与 `forum.js:939` 的 `t<stid>` 写法并存，待确认。
**`__output`**：`[权威]` `3`；Kotlin 未指定；待确认。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `forum_favor2` | — | 模块分发 | `[权威]` `common.js:8235`；`[次要]` `ForumApi.kt:138` | 静态推导 |
| `__act` | string | 是 | query | `forum_favor` | — | 动作 | `[权威]` `common.js:8235`；`[次要]` `ForumApi.kt:139` | 静态推导 |
| `__output` | int | 是 | query | `3` | — | JS 固定 | `[权威]` `common.js:8235` | 静态推导 |
| `action` | string | 是 | query | `del` | — | 子动作 | `[权威]` `common.js:8236`；`[次要]` `ForumApi.kt:140` | 静态推导 |
| `fid` | long | 二选一必填 | query/body | 版面 ID | — | 无 `stid` 时传 | `[权威]` `common.js:8237`；`[次要]` `ForumApi.kt:144` | 静态推导 |
| `stid` | long | 否 | query/body | 合集 ID | — | JS 在合集场景使用 `stid` 参数名 | `[权威]` `common.js:8237`；`[次要]` `ForumApi.kt:145` | **`[实测]` 2026-12-09 有效**（bot 账号 `action=del&stid=35925536` → 「操作成功」，读回确认移除；见 #5） |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=forum_favor2&__act=forum_favor&__output=3&action=del&fid=<FID>'
```
**响应结构示意（`[实测]` 2026-12-07）**：`action=del` 成功返回 `{ "data": { "0": "操作成功" }, "time": <ts> }`（script 包裹）；删除后 `favorList`（#5）**即时反映**移除。
**错误**：按公共规则；实测未发现其他错误分支。

---

## 8. 收藏同步 `favorSync` `[权威]`（Kotlin 未覆盖，写操作未执行实测）

**来源**：`[权威]` `common.js:8249-8352`（`clearAndSync`）。
**请求**：`POST /nuke.php?__lib=forum_favor2&__act=forum_favor&__output=3&action=sync`。
**`__output`**：`[权威]` `3`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `forum_favor2` | — | 模块分发 | `[权威]` `common.js:8352` | 静态推导 |
| `__act` | string | 是 | query | `forum_favor` | — | 动作 | `[权威]` `common.js:8352` | 静态推导 |
| `__output` | int | 是 | query | `3` | — | JS 固定 | `[权威]` `common.js:8352` | 静态推导 |
| `action` | string | 是 | query | `sync` | — | 子动作 | `[权威]` `common.js:8352` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=forum_favor2&__act=forum_favor&__output=3&action=sync'
```
**响应结构示意（静态推导，未实测；不代表成功）**：JS 回调在本地合并历史记录后继续（`common.js:8339-8350`）；服务端响应字段未在 JS 中读取，待确认。
**错误**：按公共规则；未实测。

---

## 9. 版面管理信息 `getModifyInfo` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `forum.js:1151-1164`。
**请求**：`POST /nuke.php?__lib=modify_forum&__act=get_modify_info`，`fid` 与 `__output=3` 由 `doRequest2` 放入 POST body。用途为读取版面管理配置，非写操作。
**`__output`**：`[权威]` `3`（body）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `modify_forum` | — | 模块分发 | `[权威]` `forum.js:1162` | 静态推导 |
| `__act` | string | 是 | query | `get_modify_info` | — | 动作 | `[权威]` `forum.js:1162` | 静态推导 |
| `fid` | long | 是 | body | 版面 ID | — | 支持 `stid` 回退为当前合集 | `[权威]` `forum.js:1163,1168` | 静态推导 |
| `__output` | int | 是 | body | `3` | — | JS 固定 | `[权威]` `forum.js:1163` | 静态推导 |

**请求示例（静态推导）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=modify_forum&__act=get_modify_info' \
  --data-urlencode 'fid=<FID>' \
  --data-urlencode '__output=3'
```
**响应结构示意（`[实测]` 2026-12-07，三形态对照）**：
- **普通账号**（两个不同版面）：script 包裹 `{"error":{"0":"权限不够"},"time":<ts>}`（HTTP 200）——普通用户不可用。
- **版主账号，自己管理的版面**：`{ "data": { "0": { "fid": <FID>, "owner_id": <版主uid> } }, "time": <ts> }`——`data[0]` 实测仅 `fid`、`owner_id` 两个字段，`owner_id` 为管理该版面的版主 uid。
- **版主账号，非自己管理的版面**：`{ "data": { "0": { "fid": <FID>, "owner_id": 0 } }, "time": <ts> }`——**不报错**，`owner_id=0` 表示无归属。

**语义修正**：该接口实际返回「谁在管理该版面」（`owner_id` 归属判定），而非版面配置全集；对版主账号查询任意版面均可用，按 `owner_id` 是否为 0 区分归属；静态推导所列 `owner_id` 之外的其他配置字段未出现（可能仅特定版面类型返回，或需要其他 `__act`）。
**错误**：普通账号 `error[0]="权限不够"`；版主账号无错误分支。

---

## 待确认项

> 2026-12-07 只读实测后更新：`search` 响应结构、`favorList` 契约已实测确认；`blockSubForumList` 实测为无效契约（重大修正）；写操作项维持未实测。

- ~~`search`：`page` 仅 Kotlin 声明，官方 JS 搜索表单未确认；`/forum.php` 的 `__output` 与响应字段未确认。~~ `[实测]` `__output=11` 有效、`data` 为数组（字段见 #1）；`page` 未复测。
- ~~`blockSubForumList`：仅 Kotlin 有，官方 JS 未发现对应读取调用；`__act=get` 是否为官方契约待确认。~~ `[实测]` **`__act=get` 形态返回 HTTP 500 空体，不是有效契约**（与 `__output` 无关）；正确的读取方式待官方 JS 复查或抓包确认。
- ~~`favorList`：仅 Kotlin 有，`action=get` 待确认。~~ `[实测]` **`action=get` 是有效契约**，但必须带 `__output`（GET+`11` 与 POST+`3` 双形态均返回收藏分组数据）；缺 `__output` 时服务端回退首页 HTML。
- `blockSubForumAdd` / `blockSubForumDel`：`add`/`del` 的值在 JS 中来自版面上下文（`tid`），Kotlin 记为 `mirrorId`；`[实测]`（2026-12-07）以主题 tid 作为 `add`/`del` 值在版主账号下均"操作成功"——tid 与 mirrorId 在该版面场景等效；mirrorId 与 tid 不同值时的行为未测。
- `favorAdd` / `favorDel`：合集参数在官方 JS 中同时出现 `fid=t<stid>`（`forum.js:939`）与 `stid=<stid>`（`common.js:8237`）两种写法；Kotlin 的独立 `stid` 参数未被 JS 确认。`[实测]` 普通版面（纯 fid）add/del 闭环可用。
- ~~`favorSync`：响应字段未在官方 JS 中完整读取，结构待确认。（写操作未实测）~~ **`[静态确认]`（9.16 节，2026-12-08）**：官方 JS **零调用**（`favorSync`/`favor_sync` 全库检索无结果）——Kotlin 独有接口且无任何 JS 调用上下文，语义无法评估，**静态封存不测**。
- ~~`getModifyInfo`：响应字段未在官方 JS 中完整读取，结构待确认。~~ `[实测]`（9.1/9.3 两轮）普通账号"权限不够"；版主账号任意版面可用，`data[0]` 仅 `{fid, owner_id}`（自管版面 `owner_id`=版主 uid，非管版面 `owner_id=0`）——接口语义为「版面管理归属查询」；`owner_id` 之外的字段未出现。
- 所有写操作（`blockSubForumAdd`、`blockSubForumDel`、`favorAdd`、`favorDel`、`favorSync`）**未执行实测**；`forum.php` 与上述 `nuke.php` 模块的输出模式集合未验证。

## 10. Android 客户端实测补充（2026-12-14，1440p 真机链路）

### 10.1 版面收藏**写操作必须 `__output=11`**

`forum_favor2&action=add` / `action=del` 原先按官方 JS 用 `__output=3`，真机点击「☆本版」后表现是**按钮毫无变化 + 底部 Snackbar 报解析失败**：

```
ParseError(envelope(len=201, head=<html><head><meta http-equiv='Content-Type' content='text/html; charset=GBK'…,
         tail=time":1797250377}</script></body></html>))
```

即 `__output=3` 返回的是 **GBK 的 `<html>…<script>window.script_muti_get_var_store={…}</script>` 壳**（和收藏夹写操作同一现象，见 `FavorApi.md` §9.1）。改成 `__output=11` 后返回纯 UTF-8 业务 JSON，写入正常。读接口 `action=get` 本来就是 `11`，不受影响。

### 10.2 客户端判据：收藏态必须按「登录态变化」重查

`action=get` 在 Cookie 尚未落到 `NgaClient` 时会走未登录分支，`favorList()` 抛异常。若按 `fid` 单键做 `LaunchedEffect`，冷启动第一次进版面拿到的是「全部未收藏」，之后即使登录态就绪也不会重查（真机表现为「明明已收藏却一直显示 ☆」）。客户端做法：`LaunchedEffect(favorKey, activeUid)`，`activeUid` 一就绪就重查一次；`favorKey = stid ?: fid`，合集与版面分开收藏。

### 10.3 `FavorForum` 的合集判据与跳转（`stid` 字段）

`forum_favor2` 合集收藏条目实测形态为 `{id, stid, name}`：**`fid` 缺失**、`id` 与 `stid` 均等于合集 id（见 `00-conventions.md` §9.23.3）。Kotlin `FavorForum` 必须保留可选字段 `stid: Long = 0`（缺省 0），`isCollection = stid > 0 || (id != 0 && id != fid)`。
- 列表展示 / 收藏态比较：`fid` 或 `stid` / `id` 均可参与判断；
- **点击跳转**：合集条目必须走 `thread.php?stid=<stid>` 通道（`fid` 不能当合集 id 用）；普通版面（含负 fid 个人版面）仍走 `fid`。Android 端由 `favorForumTarget` 统一解析，避免把缺失的 `fid=0` 当普通版面请求。