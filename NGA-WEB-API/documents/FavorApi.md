# FavorApi（收藏）

> 对应 Kotlin 文件：`D:/work/source/kotlin/nga-web-api/src/main/kotlin/com/gin/nga/api/FavorApi.kt`（`FavorApi.kt:27-139`）
> 主要官方 JS 来源：`NGA-OFFICIAL-JS/data/common.js:186-190,5907-5956,5990-6018,6048-6093,6144-6160`；`scripts.json` 中 `common` 脚本入口。
> 来源标记：`[权威]` 官方 JS；`[次要]` Kotlin；`[实测]` 本地只读请求；`[待确认]` 证据不足。**2026-12-07 已实测（可逆闭环）**：`list`（#1）、`add`（v2，#3）、`del`（v2，#5）、`folderList`（#6，9.4 节）、`folderModify`（#7，9.8/9.9 节）、`del_folder`（#8，清理残留夹 4739900 成功形态，9.9 节）；`folder=-1` 新建收藏夹可用（9.9 节修正，新夹直接成为默认夹）；旧版接口（#2/#4）未实测。

## 接口清单

| # | 接口 | 方法 | 路径 | 来源 | 契约状态 |
|---:|---|---|---|---|---|
| 1 | 收藏夹内容 `list` | GET | `/thread.php` | `[次要]` + `[权威]`（仅链接） | 请求行为未在 JS 中直接发起 |
| 2 | 旧版收藏主题 `favorTopic` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 未执行实测 |
| 3 | 添加到收藏夹 `add` | POST | `/nuke.php` | `[权威]` + `[次要]` | 已实测（9.4 节） |
| 4 | 旧版批量删除收藏 `del`（旧） | POST | `/nuke.php` | `[权威]` + `[次要]` | Kotlin 标记废弃；未执行实测 |
| 5 | 批量删除收藏 `del`（v2） | POST | `/nuke.php` | `[权威]` + `[次要]` | 已实测（9.4 节） |
| 6 | 收藏夹列表 `folderList` | POST | `/nuke.php` | `[权威]` + `[次要]` | 已实测（9.4 节）；`__output=3` 已确认 |
| 7 | 修改收藏夹 `folderModify` | POST | `/nuke.php` | `[权威]` + `[次要]` | 已实测（9.8 节）；`opt` 位掩码与 `type` 对应已确认 |
| 8 | 删除收藏夹 `del_folder` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 已实测（9.9 清理残留夹 4739900） |

公共鉴权：占位 Cookie 见 `00-conventions.md:31-44,173-176`。
错误形态：`doRequestIfErr` 先取 `error[1]`，否则 `error[0]`，无 `data` 返回 `no data`（`lib.js:367-399`）；`common.js:5907-5911,6053-6058` 在错误时调用 `commonui.alert(e)`。

---

## 1. 收藏夹内容 `list` `[次要]`（`[权威]` 仅链接证据）

**来源**：`[次要]` `FavorApi.kt:34-38`（`@GET(thread.php)`，`favor`、`page`）；`[权威]` `common.js:5927` 生成链接 `/thread.php?favor='+v.id`，未发现官方 JS 用脚本直接请求该接口。
**请求**：`GET /thread.php?favor=<FAVOR_ID>&page=<PAGE>`。
**`__output`**：官方 JS 链接未带 `__output`；Kotlin 拦截器补 `11`（客户端行为）。官方契约值待确认；不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `favor` | long | 是 | query | 收藏夹 ID；Kotlin 默认 `1` 表示自己的默认收藏夹 | — | 也可是他人公开收藏夹 ID | `[次要]` `FavorApi.kt:36,30`；`[权威]` 链接 `common.js:5927` | 静态推导；默认值仅 Kotlin 确认 |
| `page` | int | 否 | query | 正整数 | 页 | Kotlin 可空；JS 链接未含 page | `[次要]` `FavorApi.kt:37` | 待确认 |
| `__output` | string/int | 否 | query | 未确认 | — | Kotlin 补 `11`，非官方契约 | `[次要]` `FavorApi.kt:34` | 待确认 |

**请求示例（Kotlin 形态，静态推导，未执行实测）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/thread.php?favor=1'
```
**响应结构示意（`[实测]` 2026-12-07，`favor=<默认夹ID>&__output=11`）**：200 JSON（`text/json;charset=UTF-8`），结构与 TopicListApi #1 相同（`__CU/__GLOBAL/__ROWS/__T/__T__ROWS/__T__ROWS_PAGE/__R__ROWS_PAGE/__F`），`__T` 为收藏的主题数组，`__ROWS` 为收藏总数。add/del 后列表**即时反映**（实测 add 后 `__ROWS` +1、del 后 −1）。
**响应结构示意（`[实测]` 2026-12-10，`favor=246565&page=1&__output=8`，经 `/api-1` 转发端点）**：`Content-Type` 未声明，GB18030 字节直出，`{"data":{…},"encode":"GBK","time":…}`；`data.__T` 为**对象键**形态（`"0".."n"`）、单页 32 行（`__T__ROWS_PAGE`=35、`__R__ROWS_PAGE`=20），`__ROWS`=516 与夹内 `length` 一致。行字段与版面列表同构（`tid/fid/quote_from/topic_misc/author/authorid/subject/type/postdate/lastpost/replies/parent`），另带 `tpcurl` = `/read.php?tid=<tid>&fav=:F<HASH>`（`fav` 标记即「本主题已被收藏」）。**访问受限的收藏行**带 `denied:"1"` + `error:"帐号权限不足"`（`subject` 同文案、`authorid=0`、`postdate=0`），客户端须按不可点行渲染。
**错误**：官方 JS 无直接请求分支；错误形态待确认。

---

## 2. 旧版收藏主题 `favorTopic` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `common.js:186-187`（`__API.favorTopic`）、`common.js:6121-6135`（`commonui.favor1` 调用）。Kotlin `FavorApi.kt` 仅覆盖旧版删除，未覆盖旧版添加。
**请求**：`POST /nuke.php?__lib=topic_favor&__act=topic_favor&action=add|addopen_g&raw=3&tid=<TID>[&pid=<PID>]`。
**`__output`**：JS 未传（`raw=3`）；官方契约值待确认；不默认 11。**未执行实测**。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `topic_favor` | — | 旧版模块名 | `[权威]` `common.js:187` | 静态推导 |
| `__act` | string | 是 | query | `topic_favor` | — | 动作名 | `[权威]` `common.js:187` | 静态推导 |
| `action` | string | 是 | query | `add`（个人收藏）、`addopen_g`（公开收藏） | — | JS 第三参数 `act` 为真时取 `addopen_g` | `[权威]` `common.js:187,6130` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `common.js:187` | 静态推导 |
| `tid` | long | 是 | query | 主题 ID | — | 被收藏主题 | `[权威]` `common.js:187` | 静态推导 |
| `pid` | long | 否 | query | 回复 ID；主楼不传 | — | 收藏具体回复时传 | `[权威]` `common.js:187` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=topic_favor&__act=topic_favor&action=add&raw=3&tid=<TID>&pid=0'
```
**响应结构示意（静态推导，未实测；不代表成功）**：JS 仅用 `f` 回调确认完成（`common.js:6121-6126`），未解析字段。
**错误**：`__NUKE.doPost` 走默认回调；`error` 优先展示（`lib.js:1131-1149`）。

---

## 3. 添加到收藏夹 `add` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:6084`（`__lib=topic_favor_v2&__act=add&__output=3`、`folder/tid/pid`）；`[次要]` `FavorApi.kt:47-59`（`__lib=topic_favor_v2&__act=add&action=add`）。
**请求**：`POST /nuke.php?__lib=topic_favor_v2&__act=add`；Kotlin 额外固定 `action=add`，官方 JS 未传 `action`。
**`__output`**：`[权威]` JS 显式 `3`；Kotlin 拦截器补 `11`。官方契约值以 JS 的 `3` 为准；不默认 11。`[实测]` 已闭环实测成功（9.4 节）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `topic_favor_v2` | — | 模块分发 | `[权威]` `common.js:6084`；`[次要]` `FavorApi.kt:50` | 静态推导 |
| `__act` | string | 是 | query | `add` | — | 动作名 | `[权威]` `common.js:6084`；`[次要]` `FavorApi.kt:51` | 静态推导 |
| `action` | string | 否 | query | `add`（仅 Kotlin） | — | JS 未传；差异待确认 | `[次要]` `FavorApi.kt:52` | 待确认 |
| `__output` | string/int | 否 | query | `3`（JS） | — | JS 显式指定 | `[权威]` `common.js:6084` | 静态推导 |
| `folder` | long | 是 | body（JS）/query（Kotlin） | 收藏夹 ID；JS 新建收藏夹传 `-1` | — | JS 从单选框 `_id` 读取并 `|0`；`[实测]`（9.9 节）`folder=-1` 新建收藏夹**可用**：新夹自动命名「未命名的收藏夹#NNN」并**直接成为默认夹**（`type=2 + default:1`），原默认夹变 `type=0`；此前报错（"帖子不存在"/"帐号声望不足"）源于测试主题不可收藏与声望门槛 | `[权威]` `common.js:6073,6084`；`[次要]` `FavorApi.kt:56`；`[实测]` 9.9 节 | 实测确认 |
| `tid` | long | 是 | body（JS）/query（Kotlin） | 主题 ID | — | JS `tid|0` | `[权威]` `common.js:6084`；`[次要]` `FavorApi.kt:57` | 静态推导 |
| `pid` | long | 否 | body（JS）/query（Kotlin） | 回复 ID；主楼 JS 传 `0` | — | `[实测]` 2026-12-10：`pid` 指向「本 tid 下的一条回复」即收藏该楼层；`pid=0` 收藏主楼。**去重键是 `(tid,pid)` 而不是 tid**（详见下方实测） | `[权威]` `common.js:6084`；`[次要]` `FavorApi.kt:58` | 实测确认 |

**请求示例（JS 形态；`[实测]` 2026-12-07 闭环成功）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'folder=<FOLDER_ID>' \
  --data-urlencode 'tid=<TID>' \
  --data-urlencode 'pid=0' \
  'https://bbs.nga.cn/nuke.php?__lib=topic_favor_v2&__act=add&__output=3'
```
**响应结构示意（`[实测]` 2026-12-07：可逆闭环验证）**：成功返回 `{ "data": { "0": "操作成功" }, "time": <ts> }`（script 包裹），与 Kotlin `NgaResponse<List<String>>` 声明吻合（`FavorApi.kt:59`）。`thread.php?favor=<夹ID>` 列表即时出现该主题。
**`[实测]` 观察与告警**：实测时 `folder` 误传字符串 `null`，服务端仍返回"操作成功"且主题被收藏——**`folder` 参数校验宽松**，客户端必须自行保证 `folder` 为真实收藏夹 ID（可先用 `list_folder`（#6）获取），否则收藏将落入未知归属。

**`[实测]` 楼层收藏与去重规则（2026-12-10，经 `/api-1` 转发、`__output=11`，临时夹内做完整闭环后删除）**：

1. **服务端不按 tid 去重**：夹内已有该主题主楼收藏（`pid=0`）时，再 `add` 同一 tid 的某个楼层 `pid` → 返回"操作成功"，`thread.php?favor=` 变成**两行同 tid**（`__ROWS` 从 1 变 2）。
2. **去重键是 `(tid, pid)`**：重复收藏同一 `(tid, pid)` 才返回 `{"0":"已经收藏了这个帖子, 操作成功"}`（主楼重复、同一楼层重复都是这条文案）。
3. `pid` 必须是该 `tid` 下的真实回复：传了不匹配的 pid（用别的主题的楼层 pid）→ `error:["帖子不存在"]`。
4. **列表区分方式**：楼层收藏行的 `__T` 里多一个 `__P` 对象 —— `{tid, pid, authorid, type, postdate, subject, content}`（`content` 是该楼正文的 BBCode，**开头引用块被剥掉**，见第 7 条）；主楼收藏行**没有 `__P`**。两行的 `tpcurl`（`fav=:F…`）**完全相同**，该标记按 tid 生成，不能用来区分主楼/楼层。
5. **`del` 键与 add 同构**：`tidarray=<tid>` 只删主楼那条；`tidarray=<tid>_<pid>` 只删楼层那条；两者互不影响，删除不匹配的键返回"操作成功"但不生效。
6. `folder=-1`（随收藏新建夹）两次实测表现不一致：一次新夹 `type=2 + default:1` 抢走默认标记，一次 `type=0` 未抢。**客户端不应依赖新建夹的默认标记**，需要默认夹时用 `modify_folder`（#7）显式设置。
7. **`__P.content` 是"去掉引用块"的正文，不是完整 BBCode（2026-12-10 实测）**：服务端把该楼正文**开头的 `[quote]…[/quote]` 整块剥掉**再放进来，其余原样保留（`<br/>`、`[s:…]` 表情、`[b]` 等都在，**不截断**）。
   - `pid=669214317`：`read.php` 正文是「`[quote][pid=669210656…]…[/quote]` + 你id都臭了还搁这跳呢」，`__P.content` 只剩 `你id都臭了还搁这跳呢`。
   - `pid=669218593`：正文 262 字（引用块 ~90 字 + 正文 ~170 字），`__P.content` 78 字 —— 与正文引用块之后的尾部**逐字一致**，说明只剥引用、无截断。
   - 因此列表里要看到**含引用的完整正文**必须走 `read.php?pid=<pid>`（`__output=11`，前端 `fetchReplyByPid`）；`__P.content` 可直接当「无引用的正文」渲染，但要渲染 BBCode（否则露出 `[s:a2:…]`）。

**错误**：`error` / 空 `data` 按 `lib.js:367-399`。

---

## 4. 旧版批量删除收藏 `del`（旧）`[权威]` `[次要]`

**来源**：`[权威]` `common.js:189-190`（`__API.favorTopicDel`）；`[次要]` `FavorApi.kt:67-79`（`@Deprecated`，`topic_favor` + `action=del`）。
**请求**：`POST /nuke.php?__lib=topic_favor&__act=topic_favor&raw=3`；`action/tidarray/page` 走 POST 表单（Kotlin 均放 query）。
**`__output`**：JS 未传（`raw=3`）；Kotlin 拦截器补 `11`。官方契约值待确认；不默认 11。**未执行实测**。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `topic_favor` | — | 旧版模块名 | `[权威]` `common.js:190`；`[次要]` `FavorApi.kt:70` | 静态推导 |
| `__act` | string | 是 | query | `topic_favor` | — | 动作名 | `[权威]` `common.js:190`；`[次要]` `FavorApi.kt:71` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `common.js:190` | 静态推导 |
| `action` | string | 是 | body（JS）/query（Kotlin） | `del` | — | 子动作 | `[权威]` `common.js:190`；`[次要]` `FavorApi.kt:72` | 静态推导 |
| `tidarray` | string/list | 是 | body（JS）/query（Kotlin） | 主题 `tid` 或 `{tid}_{pid}` 的逗号串 | — | JS 注释 `tid=tid,tid_pid,...` | `[权威]` `common.js:189-190`；`[次要]` `FavorApi.kt:64,77` | 静态推导 |
| `page` | int | 是 | body（JS）/query（Kotlin） | 正整数 | 页 | Kotlin 必填；JS 由调用方传入 | `[权威]` `common.js:190`；`[次要]` `FavorApi.kt:78` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'action=del' \
  --data-urlencode 'tidarray=<TID_OR_TID_PID_LIST>' \
  --data-urlencode 'page=1' \
  'https://bbs.nga.cn/nuke.php?__lib=topic_favor&__act=topic_favor&raw=3'
```
**响应结构示意（静态推导，未实测；不代表成功）**：Kotlin 声明 `NgaResponse<List<String>>`（`FavorApi.kt:79`）。
**错误**：按 `lib.js:367-399`；Kotlin 已标记废弃，服务端是否仍支持待确认。

---

## 5. 批量删除收藏 `del`（v2）`[权威]` `[次要]`

**来源**：`[权威]` `common.js:6154-6160`（`__lib=topic_favor_v2&__act=del&__output=3`，`tidarray/folder/page`）；`[次要]` `FavorApi.kt:87-98`。
**请求**：`POST /nuke.php?__lib=topic_favor_v2&__act=del`；Kotlin 额外固定 `action=del`，JS 传 `page`，Kotlin 未传 `page`。
**`__output`**：`[权威]` JS 显式 `3`；Kotlin 拦截器补 `11`。官方契约值以 JS 的 `3` 为准；不默认 11。`[实测]` 已闭环实测成功（9.4 节）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `topic_favor_v2` | — | 模块分发 | `[权威]` `common.js:6156`；`[次要]` `FavorApi.kt:90` | 静态推导 |
| `__act` | string | 是 | query | `del` | — | 动作名 | `[权威]` `common.js:6156`；`[次要]` `FavorApi.kt:91` | 静态推导 |
| `action` | string | 否 | query | `del`（仅 Kotlin） | — | JS 未传；差异待确认 | `[次要]` `FavorApi.kt:92` | 待确认 |
| `__output` | string/int | 否 | query | `3`（JS） | — | JS 显式指定 | `[权威]` `common.js:6156` | 静态推导 |
| `tidarray` | string/list | 是 | body（JS）/query（Kotlin） | 主题 `tid` 或 `{tid}_{pid}` 列表 | — | JS 来自勾选框集合 | `[权威]` `common.js:6145,6157`；`[次要]` `FavorApi.kt:84,97` | 静态推导 |
| `folder` | long/string | 否 | body（JS）/query（Kotlin） | 收藏夹 ID；JS 未匹配到时传 `''` | — | Kotlin 必填 | `[权威]` `common.js:6147-6151,6158`；`[次要]` `FavorApi.kt:96` | 静态推导 |
| `page` | int | 否 | body | 正整数 | 页 | JS 从 URL 读取；Kotlin 未声明 | `[权威]` `common.js:6145-6146,6159` | 静态推导 |

**请求示例（JS 形态；`[实测]` 2026-12-07 闭环成功）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'tidarray=<TID_OR_TID_PID_LIST>' \
  --data-urlencode 'folder=<FOLDER_ID>' \
  --data-urlencode 'page=1' \
  'https://bbs.nga.cn/nuke.php?__lib=topic_favor_v2&__act=del&__output=3'
```
**响应结构示意（`[实测]` 2026-12-07）**：成功返回 `{ "data": { "0": "操作成功" }, "time": <ts> }`（script 包裹）；`thread.php?favor=<夹ID>` 列表即时移除该主题（实测 `__ROWS` −1）。实测 `folder` 误传字符串 `null` 时同样"操作成功"——**`folder` 校验宽松**（同 #3 告警）。
**`[实测]` `tidarray` 的键语义（2026-12-10）**：与 `add` 的去重键 `(tid, pid)` 同构 —— 传裸 `tid` 只删该主题的**主楼收藏**，传 `{tid}_{pid}` 只删**该楼层收藏**；夹内两者并存时互不影响（`__ROWS` 各 −1）。传不匹配的键仍回"操作成功"但列表无变化，客户端必须按行携带正确的键（前端 `favorRowKey()`）。
**错误**：按 `lib.js:367-399`。

---

## 6. 收藏夹列表 `folderList` `[权威]` `[次要]`

> `[实测]` 2026-12-07（`__output=3` + body `page=1`）：返回 `data["0"]` 为数字键收藏夹对象（每项 `{id, type, name, bytes, length, default?}`），`data["1"]=0`。默认夹实测 `type=2` 且带 `default:1`，与 JS 位掩码 `2`=默认 吻合；其余夹 `type=1`。

**来源**：`[权威]` `common.js:5956`（`__lib=topic_favor_v2&__act=list_folder&__output=3&page=1&uid=`，`genFav`）、`common.js:6093`（`__output=3`，`commonui.favor` 弹窗前拉取）；`[次要]` `FavorApi.kt:107-117`。
**请求**：`POST /nuke.php?__lib=topic_favor_v2&__act=list_folder`；官方 JS 参数进入 POST 表单。
**`__output`**：`[权威]` JS 显式 `3`；Kotlin 拦截器补 `11`。官方契约值以 JS 的 `3` 为准；不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `topic_favor_v2` | — | 模块分发 | `[权威]` `common.js:5956,6093`；`[次要]` `FavorApi.kt:110` | 静态推导 |
| `__act` | string | 是 | query | `list_folder` | — | 动作名 | `[权威]` `common.js:5956,6093`；`[次要]` `FavorApi.kt:111` | 静态推导 |
| `__output` | string/int | 否 | query | `3` | — | JS 显式指定 | `[权威]` `common.js:5956,6093` | 静态推导 |
| `page` | int | 否 | body | `1`（`genFav` 固定）；`commonui.favor` 未传 | 页 | Kotlin 可空 | `[权威]` `common.js:5956`；`[次要]` `FavorApi.kt:115` | 静态推导 |
| `uid` | long | 否 | body | 用户 ID | — | 查询指定用户收藏夹；Kotlin 可空 | `[权威]` `common.js:5956,5930`；`[次要]` `FavorApi.kt:116` | 静态推导 |

**请求示例（静态推导）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__output=3' \
  --data-urlencode 'page=1' \
  --data-urlencode 'uid=<UID>' \
  'https://bbs.nga.cn/nuke.php?__lib=topic_favor_v2&__act=list_folder'
```
**响应结构示意（`[实测]` 2026-12-07 + 静态推导）**：JS 读取 `d.data[0]` 为收藏夹数组，使用 `id`、`name`、`default`、`type`（`common.js:5912-5930`）；`d.data[1]` 表示更多页（`common.js:5939-5945`）。Kotlin `FavorFolderBody` 取 `treeNode[0]` 为文件夹列表（`[次要]` `FavorFolderDeserializer.kt:16-21`）。实测 `data["0"]` 为数字键收藏夹对象（默认夹 `type=2, default:1`，其余 `type=1`），见本节顶部实测记录。
**响应结构示意（`[实测]` 2026-12-10，`__output=11`，body `page=1`，经 `/api-1` 转发端点）**：`application/json;charset=UTF-8`，`{"data":[[{"id":246565,"type":2,"name":"未命名的收藏夹#565","bytes":8256,"length":516,"default":1}],0],"time":…}` —— **`data[0]` 是数组**（非 `__output=3` 时的数字键对象），`data[1]`=「更多夹」标志（0/1）；夹条目字段与 9.4 节一致（`id/type/name/bytes/length/default`，`length` 即夹内收藏条数）。
**输出模式形态差异（`[实测]` 2026-12-10）**：同一请求 `__output=3` 返回的是 `Content-Type: text/html; charset=GBK` 的 `<html><body><script>window.script_muti_get_var_store={…}</script></body></html>`（浏览器端由官方 JS 执行脚本取值），**不是可直接 `JSON.parse` 的响应**；客户端（Kotlin / NGA-WEB-VITE）统一用 `__output=11` 取同一份 `data`。
**错误**：`error` / 空 `data` 时 `commonui.alert(e)` 或不渲染（`common.js:5909-5912`）。

---

## 7. 修改收藏夹 `folderModify` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:5990-6007`（`__lib=topic_favor_v2&__act=modify_folder&raw=3`，`name/opt/folder`）；`[次要]` `FavorApi.kt:126-137`。
**请求**：`POST /nuke.php?__lib=topic_favor_v2&__act=modify_folder&raw=3`；JS 参数进入 POST 表单，Kotlin `@Query` 放 query。
**`__output`**：JS 未传（`raw=3`）；Kotlin 拦截器补 `11`。`[实测]` JS 形态（`raw=3`）有效（9.8 节）；Kotlin 补 `11` 未单独实测。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `topic_favor_v2` | — | 模块分发 | `[权威]` `common.js:6002`；`[次要]` `FavorApi.kt:129` | 静态推导 |
| `__act` | string | 是 | query | `modify_folder` | — | 动作名 | `[权威]` `common.js:6002`；`[次要]` `FavorApi.kt:130` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `common.js:6002` | 静态推导 |
| `name` | string | 否 | body（JS）/query（Kotlin） | 未修改时 JS 传 `''` | 字符 | 收藏夹名称 | `[权威]` `common.js:6003`；`[次要]` `FavorApi.kt:134` | 静态推导 |
| `opt` | int | 是 | body（JS）/query（Kotlin） | JS 位掩码：`1` 公开、`2` 默认，可组合；Kotlin 注释仅 `1` 公开 / `0` 不公开 | — | 两来源取值不同，按 JS 位掩码优先；Kotlin 注释不完整 | `[权威]` `common.js:5997-5998,6004`；`[次要]` `FavorApi.kt:122,135`；`[次要]` `FavorFolderType.kt:12-27` | 静态推导；差异待确认 |
| `folder` | long | 是 | body（JS）/query（Kotlin） | 收藏夹 ID | — | 目标收藏夹 | `[权威]` `common.js:6005`；`[次要]` `FavorApi.kt:136` | 静态推导 |

**请求示例（JS 形态；`[实测]` 2026-12-07 opt 切换闭环成功）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'name=P0TEST2' \
  --data-urlencode 'opt=2' \
  --data-urlencode 'folder=<FOLDER_ID>' \
  'https://bbs.nga.cn/nuke.php?__lib=topic_favor_v2&__act=modify_folder&raw=3'
```
**响应结构示意（`[实测]` 2026-12-07：opt 位掩码切换闭环，bot 账号默认夹）**：`opt=1` → `data[0]="操作成功"`，`list_folder` 复查 `type` 由 `2` 变 `1`（`default:1` 标志消失）；`opt=2` → 恢复 `type=2 + default:1`。**`type` 字段即 opt 位掩码结果**：`1`=公开、`2`=默认（`name` 参数实测传空串保持原名不报错）。实测改非默认后立即查询未见自动新增默认夹（用户提示系统会自动新增，疑为 UI/懒触发行为，触发时机待确认）。
**错误**：按 `lib.js:367-399`。

---

## 8. 删除收藏夹 `del_folder` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `common.js:6015-6018`（`__lib=topic_favor_v2&__act=del_folder&raw=3&folder=`）。Kotlin `FavorApi.kt` 无对应方法。
**请求**：`POST /nuke.php?__lib=topic_favor_v2&__act=del_folder&raw=3`。
**`__output`**：JS 未传（`raw=3`）；官方契约值待确认；不默认 11。**未执行实测**。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `topic_favor_v2` | — | 模块分发 | `[权威]` `common.js:6016` | 静态推导 |
| `__act` | string | 是 | query | `del_folder` | — | 动作名 | `[权威]` `common.js:6016` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `common.js:6016` | 静态推导 |
| `folder` | long | 是 | body | 收藏夹 ID | — | JS 从“修改收藏夹”窗口传入 `lid` | `[权威]` `common.js:6017,5990` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'folder=<FOLDER_ID>' \
  'https://bbs.nga.cn/nuke.php?__lib=topic_favor_v2&__act=del_folder&raw=3'
```
**响应结构示意（静态推导，未实测；不代表成功）**：JS 未解析 `data`；成功响应字段未确认。
**错误**：按 `lib.js:367-399`；JS 在点击确认后直接发请求，无额外业务分支（`common.js:6011-6019`）。

---

## 待确认项

1. `thread.php?favor=` 在官方 JS 中仅作为链接出现，未作为脚本请求证据；Kotlin 的 `page` 参数与 `__output=11` 均为次要行为。`[实测]`（2026-12-07）`favor=<夹ID>&__output=11` 有效，结构同 TopicListApi #1，add/del 即时反映。
2. `topic_favor_v2` 的 `add`/`del` 在 Kotlin 中固定 `action=add/del`，官方 JS 未传；该参数是否为服务端必需待确认。`[实测]` 未传 `action`（官方 JS 形态）成功——非必需。
3. ~~`folderModify` 的 `opt`：JS 使用位掩码（`1` 公开、`2` 默认），Kotlin 注释仅 `0/1`；完整取值集合待确认。~~ `[实测]`（9.8 节）`opt=1/2` 切换闭环成功，`type` 字段即 opt 位掩码结果（`1`=公开、`2`=默认）；Kotlin 注释不完整，按 JS 位掩码为准。
4. `del`（v2）中 JS 传 `page`、Kotlin 不传；`folder` 在 JS 可为 `''`，Kotlin 必填 `Long`，空值语义待确认。`[实测]` `folder` 传字符串 `null` 也"操作成功"——校验宽松，客户端必须自行传真实夹 ID。
5. ~~所有收藏写操作均未执行实测~~。`[实测]`（2026-12-07）`add`（v2）/`del`（v2）/`folderList`（9.4）、`folderModify`/`del_folder`（9.8/9.9）均已闭环；旧版 `favorTopic`/`del`（旧）仍未实测（P3）。
6. `forum_favor2` 相关接口（`common.js:8235,8352`）属于版面收藏，见 `ForumApi.md`（已实测闭环）。

**夹内列表的 `__F` / `__CU` 是空数组（`[实测]` 2026-12-14，Android 客户端直连 + 1440p 设备）**：`thread.php?favor=321433&page=1&__output=11` 的 `__T` 是数组、`__T__ROWS_PAGE=35`，但 `__F` 与 `__CU` 都是 `[]`。按对象取会抛 `JsonArray is not a JsonObject`（真机表现为收藏夹内容页整页报错）。另注意夹 id 是 6 位（`321433`），用显示名里的 `#433` 去请求会得 `2048:你没有权限查看这个收藏夹`。矩阵见 `00-conventions.md` §9.59。

---

## 9. Android 客户端实测补充（2026-12-14，1440p 真机链路）

### 9.1 写操作必须 `__output=11`（**硬约束**）

`add` / `del` / `modify_folder` / `del_folder` 四个动作，用官方 JS 的 `__output=3`（或 `raw=3`）会返回：

```
<html>…<script>window.script_muti_get_var_store={…}</script></body></html>
```

即 **GBK 编码的 script 壳**，直接 `JSONObject` 解析抛 `ParseError(envelope(len=213, head=<html>…))`——真机「收藏」按钮就是这么挂的。换成 `__output=11` 后返回纯 UTF-8 JSON：

```json
{"data":["操作成功"],"time":1797249583}
```

成功文案放在 `data` **数组**里（不是对象），客户端按 `Envelope` 取数组首元素即可。四个动作全部按 `__output=11` 实现并实测通过（App 侧 `FavoriteApi.write()` 统一走这一个私有方法）。

### 9.2 `opt` 组合位实测：`type` 可以是 `3`

`modify_folder` 传 `opt=3`（公开 + 默认）后，`list_folder` 复查得到 `type=3`，即 **`type` 是两位组合掩码而不是枚举**：

| `type` | 含义 |
|---|---|
| `0` | 私密、非默认 |
| `1` | 公开、非默认 |
| `2` | 私密、默认 |
| `3` | 公开、默认 |

客户端判据必须按位：`isPublic = type and 1 != 0`、`isDefault = default == 1 || type and 2 != 0`。写成 `type == 1` 会把「公开的默认夹」误判成私密夹（真机表现为：设了公开但卡片不显示「· 公开」；已修并补单测）。改夹时保留未改动的那一位用 `(if (isPublic) 1 else 0) or (if (isDefault) 2 else 0)`。

### 9.3 `del_folder` 实测闭环

`POST /nuke.php?__lib=topic_favor_v2&__act=del_folder&__output=11`，body `folder=<夹ID>`，返回 `{"data":["操作成功"]}`；`list_folder` 复查该夹消失、夹内收藏一并清除（实测删掉「未命名的收藏夹#444」，夹内 1 条收藏同时消失）。删除不可逆，客户端必须先弹确认。

### 9.4 夹内列表的楼层行：`__P.content` 可做摘要，`__P` 无楼号

收藏某**楼层**后，夹内列表里同 `tid` 会出现两行：一行是主楼（无 `__P`），一行是楼层（`__P.tid/pid/authorid/postdate/content`）。`__P` **没有楼号字段**，所以列表里区分楼层行只能用「有 `__P`」这个事实 + `__P.content` 摘要：

```json
"__P": {"tid":47389174,"pid":886330788,"authorid":61705696,"type":0,
        "postdate":1793376983,"subject":"","content":"最高1100的奖励…"}
```

`subject` 在 `__P` 里是空串，标题要取外层 `__T[i].subject`。取消收藏的键由行自行推导：`pid > 0 ? "<tid>_<pid>" : "<tid>"`（见 §5）；传错键服务端仍回「操作成功」但不生效。

### 9.5 `fav=` 标记只在收藏夹视角下发

`tpcurl` 里的 `fav=:F<HASH>` **只有** `thread.php?favor=` 的返回带；`thread.php?fid=`（版面列表）与 `thread.php?…&key=`（搜索结果）都不带（已分别 curl 抓 `fid=-7` 与搜索 `4090` 验证）。所以版面列表/搜索列表里的星标无法从响应判断，客户端只能用本地乐观标记（本屏有效，刷新回 ☆）。

### 9.6 `folder=-1` 建夹这次没有抢默认标记

同一账号两次 `folder=-1` 表现不同（§常见坑第 6 条）：本次实测新夹得到 `type=0`（未抢默认），此前一次得到 `type=2 + default:1`（抢默认）。结论不变：**不要依赖新建夹的默认标记**，需要默认夹时用 `modify_folder` 显式 `opt=2`。

## 10. 他人收藏夹（8.10 用户收藏夹，只读）`[实测]` 2026-12-14

### 10.1 夹列表带 `uid`

`POST /nuke.php?__lib=topic_favor_v2&__act=list_folder`，body `__output=11&page=1&uid=<被查看者 UID>`。

- 返回 `{"data":[[{"id":1298308,"type":1,"name":"上古记录","bytes":416,"length":26}],0],"time":…}`；
- 与查自己相比多一层尾部 `0`（自己的形态是 `[folders]`，他人的是 `[folders, 0]`），解析按「`data[0]` 是夹数组」即可两边通吃；
- 只返回**公开**夹（`type & 1 != 0`）；全私密的用户返回空数组，不报错；
- 不传 `uid` = 查自己。

### 10.2 他人夹内主题要带 `uid`

`GET /thread.php?favor=<夹 id>&uid=<被查看者 UID>&__output=11&page=1`。

- 缺 `uid` 会被当成自己的夹 id 去查，通常回空或错夹；
- 响应结构与自己夹内一致（`__T` / `__ROWS` / `__T__ROWS_PAGE`），`__CU` 仍是**自己**的 uid（登录态没变）；
- 实测 uid=39841854、夹 `1298308`：`__ROWS=26`，整页一次返回，`page` 有效；
- **`__act=list` 不存在**（回 `ACTION NOT FOUND __act_list lib_topic_favor_v2`），夹内列表只能用 `thread.php?favor=` 这条路径。

### 10.3 客户端实现口径（App）

- 只读：不挂长按菜单、不挂取消收藏、不挂改夹/删夹（服务端写操作只对自己的夹生效）；
- 两层导航用一个页内状态机（夹列表 ↔ 夹内分页），BACK 先回夹列表再回用户中心；
- 未登录引导去账号页，文案区分「未登录」与「该用户没有公开收藏夹」。

