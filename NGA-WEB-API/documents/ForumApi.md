# ForumApi（版面搜索/屏蔽/收藏）

> 对应 Kotlin 文件：`D:/work/source/kotlin/nga-web-api/src/main/kotlin/com/gin/nga/api/ForumApi.kt`（`ForumApi.kt:34-149`）
> 主要官方 JS 来源：`NGA-OFFICIAL-JS/data/common.js:8235-8238,8352`、`commonSpec.js:1251-1255`、`forum.js:888-894,936-949,1151-1164`；`scripts.json:4` 给出 `forum` 脚本入口。
> 来源标记：`[权威]` 官方 JS；`[次要]` Kotlin；`[实测]` 本地只读请求；`[待确认]` 证据不足。本文未执行任何网络请求，全部为静态推导；写操作**未执行实测**，不提供成功响应凭据。

## 接口清单

| # | 接口 | 方法 | 路径 | 来源 | 契约状态 |
|---:|---|---|---|---|---|
| 1 | 版面搜索 `search` | GET | `/forum.php` | `[权威]` + `[次要]` | `key` 已确认；`page` 仅 Kotlin |
| 2 | 子版面屏蔽列表 `blockSubForumList` | GET | `/nuke.php` | `[次要]`（JS 未确认） | 仅 Kotlin，待确认 |
| 3 | 添加子版面屏蔽 `blockSubForumAdd` | POST | `/nuke.php` | `[权威]` + `[次要]` | 未执行实测 |
| 4 | 移除子版面屏蔽 `blockSubForumDel` | POST | `/nuke.php` | `[权威]` + `[次要]` | 未执行实测 |
| 5 | 收藏版面列表 `favorList` | GET | `/nuke.php` | `[次要]`（JS 未确认） | 仅 Kotlin，待确认 |
| 6 | 添加收藏版面 `favorAdd` | POST | `/nuke.php` | `[权威]` + `[次要]` | `stid` 编码方式冲突；未执行实测 |
| 7 | 删除收藏版面 `favorDel` | POST | `/nuke.php` | `[权威]` + `[次要]` | `stid` 编码方式冲突；未执行实测 |
| 8 | 收藏同步 `favorSync` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 未执行实测 |
| 9 | 版面管理信息 `getModifyInfo` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 只读用途，静态推导 |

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
**响应结构示意（静态推导，未实测）**：Kotlin 以 `List<ForumInfo>` 解析；`ForumInfo` 继承 `ForumParent` → `TinyForum`，另有 `index`、`parent`、`relevance`、`stid`、`url`、`descrip` 等别名（`[次要]` `ForumInfo.kt:10-33`、`ForumParent.kt:9-15`）。JS 侧的解析逻辑未在本次阅读的 `forum.js` 中找到，字段语义待确认。
**错误**：按公共 `error` / 空 `data` 规则处理；未实测。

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
**响应结构示意（静态推导，未实测）**：Kotlin 声明 `NgaResponse<List<BlockedSubForum>>`，`block_tid` 经 `LongMapToListDeserializer` 转为 `List<Long>`（`[次要]` `BlockedSubForum.kt:12-15`）。是否为服务端原始契约待确认。
**错误**：按公共规则；未实测。

---

## 3. 添加子版面屏蔽 `blockSubForumAdd` `[权威]` `[次要]`（写操作，未执行实测）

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
**响应结构示意（静态推导，未实测；不代表成功）**：Kotlin 声明 `NgaResponse<List<String>>`；`commonui.ignoreTopic` 未读取响应（`[次要]` `ForumApi.kt:77`；`[权威]` `forum.js:889-894`）。
**错误**：按公共 `error` / 空 `data` 规则处理；未实测。

---

## 4. 移除子版面屏蔽 `blockSubForumDel` `[权威]` `[次要]`（写操作，未执行实测）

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
**响应结构示意（静态推导，未实测；不代表成功）**：Kotlin 声明 `NgaResponse<List<String>>`（`[次要]` `ForumApi.kt:94`）。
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
**响应结构示意（静态推导，未实测）**：Kotlin 声明 `NgaResponse<List<List<FavorForum>>>`；`FavorForum` 别名 `fid`、`id`、`info`、`name`、`stid`（`FavorForum.kt:12-41`）。是否为服务端原始契约待确认。
**错误**：按公共规则；未实测。

---

## 6. 添加收藏版面 `favorAdd` `[权威]` `[次要]`（写操作，未执行实测）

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
| `stid` | long | 否 | query（仅 Kotlin） | 合集 ID | — | Kotlin 独立参数；官方 JS 未确认该参数名 | `[次要]` `ForumApi.kt:126` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=forum_favor2&__act=forum_favor&__output=3&action=add&fid=<FID>'
```
**响应结构示意（静态推导，未实测；不代表成功）**：JS 取 `d.data[0]` 弹提示（`forum.js:941-942`）；Kotlin 声明 `NgaResponse<List<String>>`（`ForumApi.kt:127`）。
**错误**：`__NUKE.doRequestIfErr` 返回 `error` 时直接 `alert(e)`（`forum.js:941-942`）；未实测。

---

## 7. 删除收藏版面 `favorDel` `[权威]` `[次要]`（写操作，未执行实测）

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
| `stid` | long | 否 | query/body | 合集 ID | — | JS 在合集场景使用 `stid` 参数名 | `[权威]` `common.js:8237`；`[次要]` `ForumApi.kt:145` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=forum_favor2&__act=forum_favor&__output=3&action=del&fid=<FID>'
```
**响应结构示意（静态推导，未实测；不代表成功）**：JS 回调仅 `console.log(d)` 并播放提示音（`common.js:8230-8234`）；Kotlin 声明 `NgaResponse<List<String>>`（`ForumApi.kt:146`）。
**错误**：按公共规则；未实测。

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
**响应结构示意（静态推导，未实测）**：JS 缓存 `d.data[0]`，并读取 `owner_id` 等版面配置字段（`forum.js:1159,1173`）；字段全集待确认。
**错误**：`doRequestIfErr` 返回错误时 `alert`（`forum.js:1156-1158`）。

---

## 待确认项

- `search`：`page` 仅 Kotlin 声明，官方 JS 搜索表单未确认；`/forum.php` 的 `__output` 与响应字段未确认。
- `blockSubForumList`、`favorList`：仅 Kotlin 有，官方 JS 未发现对应读取调用；`__act=get` / `action=get` 是否为官方契约待确认。
- `blockSubForumAdd` / `blockSubForumDel`：`add`/`del` 的值在 JS 中来自版面上下文（`tid`），Kotlin 记为 `mirrorId`；语义等价性待确认。
- `favorAdd` / `favorDel`：合集参数在官方 JS 中同时出现 `fid=t<stid>`（`forum.js:939`）与 `stid=<stid>`（`common.js:8237`）两种写法；Kotlin 的独立 `stid` 参数未被 JS 确认。
- `favorSync`、`getModifyInfo`：响应字段未在官方 JS 中完整读取，结构待确认。
- 所有写操作（`blockSubForumAdd`、`blockSubForumDel`、`favorAdd`、`favorDel`、`favorSync`）**未执行实测**；`forum.php` 与上述 `nuke.php` 模块的输出模式集合未验证。
