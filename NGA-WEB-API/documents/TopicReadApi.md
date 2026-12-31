# TopicReadApi（主题阅读/回复列表）

> **对应 Kotlin 文件**：`<本地源码>/kotlin/nga-web-api/src/main/kotlin/com/gin/nga/api/TopicReadApi.kt`
> **主要官方 JS 来源**：`NGA-OFFICIAL-JS/data/read.js`、`common.js`、`lib.js`、`bbscode.js`、`loaderRead.js`、`iframeRead2.js`、`dsList.js`、`quoteTo.js`、`scripts.json`
> 来源标记沿用 `00-conventions.md`：`[权威]` 官方 JS；`[次要]` Kotlin 实现；`[实测]` 本地只读请求；`[待确认]` 证据不足。**2026-12-07 已完成只读实测**（见 `00-conventions.md` 9.1/9.2 节）；#9/#10 赞踩已实测 toggle 闭环（9.5 节）；#8/#11/#15/#16 写操作保持未实测；`editHistory`/`readHistory` 已用当前账号自己的内容补测成功。
> Cookie 示例只使用占位符：`<UID>`、`<URLENCODED_NAME>`、`<CID>`。

## 0. 公共说明

| 项 | 约定 | 来源 |
|---|---|---|
| Host | `https://bbs.nga.cn` | `[权威]` `scripts.json:30` |
| PHP 路径常量 | `read.php`、`nuke.php` | `[次要]` `NgaPhpApi.kt:18,23`；官方 JS 使用同名相对路径 |
| 请求语义 | `__NUKE.doRequest` 传字符串 URL 时用 `<script>` 发起 GET 风格请求；传 `{u,a}` 对象时以表单/XHR 发起 POST | `[权威]` `lib.js:1093-1109,1182-1231` |
| `__inchst` | Kotlin 拦截器自动补 `UTF8`；官方 JS 在 UTF-8 页面补 `UTF-8` | `[次要]` `QueryParameterInterceptor.kt:17-18`；`[权威]` `lib.js:1195-1200` |
| `__output` | Kotlin 未显式指定时自动补 `11`；`HTML_MODE` 存在时不补 | `[次要]` `QueryParameterInterceptor.kt:20-23`、`QS.kt:21` |
| `raw` | 官方 `nuke.php` 调用常用 `raw:3`；本文不把它直接等同于 `__output=3` | `[权威]` `common.js:262,266,7099,7132`；等价性 `[待确认]` |
| HTML 模式 | Kotlin 以伪参数 `HTML_MODE` 标记，并由 `ReadResponseInterceptor` 改走 HTML 解析；不是官方 JS 已确认参数 | `[次要]` `ReadResponseInterceptor.kt:23-44`；`[待确认]` |

### 0.1 官方错误形态（适用于本文所有接口）

- 业务错误：检查 `error`，有 `error[1]` 时保留完整 `error`，否则返回 `error[0]`；`[权威]` `lib.js:367-377`。
- 空数据：无 `data` 或 `data` 为空数组/空对象时返回 `no data`；`[权威]` `lib.js:378-391`。
- 数据过期：`time` 与当前时间差超过 `tt` 或 `timeout` 时返回 `true`；`[权威]` `lib.js:392-401`。
- 请求失败：默认回调输出 `ERROR NO DATA` / `ERROR REQUEST`；XHR 异常输出 `SERVER_RETURN_<status>`；`[权威]` `lib.js:1131-1153,1209-1210`。
- `data.__MESSAGE` 在官方 JS 中直接读取 `data.__MESSAGE[1]`；Kotlin 将其提升为顶层 `message`，不可写成服务端原始字段；`[权威]` `common.js:6713-6714` + `[次要]` `NgaResponse.kt:17`。
- **未发现统一数字错误码表**，本文不编造全局错误码。

### 0.2 接口总览

| # | 接口 | 方法 | 路径 | 状态 | 主要来源 |
|---:|---|---|---|---|---|
| 1 | `readReply` | GET | `/read.php` | `[权威]` 路径 + `[次要]` `__output` | `TopicReadApi.kt:39-41`；`read.js:1581,1589` |
| 2 | `readReplyHtml` | GET | `/read.php` | `[次要]` / `[待确认]` | `TopicReadApi.kt:48-50`；`read.js:1581` |
| 3 | `readHistory` | GET | `/read.php` | `[权威]` 参数 + `[次要]` `__output` | `TopicReadApi.kt:59-65`；`read.js:3146` |
| 4 | `readHistoryHtml` | GET | `/read.php` | `[次要]` / `[待确认]` | `TopicReadApi.kt:74-80` |
| 5 | `readTopic` | GET | `/read.php` | `[权威]` 路径/参数 + `[次要]` `__output` | `TopicReadApi.kt:89-95`；`common.js:4415,4751-4753` |
| 6 | `readTopicHtml` | GET | `/read.php` | `[次要]` / `[待确认]` | `TopicReadApi.kt:105-111` |
| 7 | `toReply` | GET | `/read.php` | `[权威]` | `TopicReadApi.kt:119-121`；`common.js:3714` |
| 8 | `report` | POST | `/nuke.php` | `[权威]` 组合 + 参数位置有差异 | `TopicReadApi.kt:131-142`；`common.js:7096-7102` |
| 9 | `agree` | POST | `/nuke.php` | `[权威]` 组合 + 参数位置有差异 | `TopicReadApi.kt:150-161`；`read.js:1082-1084` |
| 10 | `disagree` | POST | `/nuke.php` | `[权威]` 组合 + 参数位置有差异 | `TopicReadApi.kt:169-180`；`read.js:1081,1083` |
| 11 | `vote` | POST | `/nuke.php` | `[权威]` | `TopicReadApi.kt:188-198`；`common.js:260-263`、`read.js:2738` |
| 12 | `editHistory` | GET（Kotlin）/ POST（官方） | `/nuke.php` | `[权威]` POST + `[次要]` GET | `TopicReadApi.kt:207-219`；`read.js:3135-3136` |
| 13 | 快速浏览 `lite=js` | GET | `/read.php` | `[权威]`，Kotlin 无对应方法 | `bbscode.js:3211-3217` |
| 14 | 举报理由预定义 | GET | `/nuke.php` | `[权威]`，Kotlin 无对应方法 | `common.js:7107-7117` |
| 15 | 推荐此帖给工作人员 | POST | `/nuke.php` | `[权威]`，Kotlin 无对应方法 | `common.js:7129-7133`；bot 实测"权限不够"（需≥20威望或版主） |
| 16 | 投票结算 | POST | `/nuke.php` | `[权威]`，Kotlin 无对应方法 | `common.js:265-268`、`read.js:2692` |

---

## 1. `readReply` — 查询单个回复

- Kotlin：`@GET(read.php)`、`@StaticQuery(__output, "8")`、`@Query(pid)`；`TopicReadApi.kt:39-41`。
- 官方 JS：`/read.php?pid=<PID>` 链接；`read.js:1581,1589`、`bbscode.js:3191`、`quoteTo.js:335`。**未观察到官方显式传 `__output=8`**。
- 结论：路径和 `pid` `[权威]`；`__output=8` 为 `[次要]`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `pid` | integer / long | 是 | query | 回复 ID | — | 仅按回复 ID 定位 | `[权威]` `read.js:1581` | 静态推导 |
| `__output` | string | 否 | query | Kotlin 固定 `8` | — | 官方未确认该值 | `[次要]` `TopicReadApi.kt:40`；`[实测]` | **已实测**：`__output=8` 有效 |

请求示例（静态推导）：

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/read.php?pid=<PID>&__output=8&__inchst=UTF8'
```

响应示例（**`[实测]` 2026-12-07，`__output=8` 形态**；Content-Type `text/javascript; charset=GBK`，响应体为 JSON 而非 JS 代码；与 #5 相同的信封）：

```text
{
  "data": {
    "__CU": { "uid": <UID>, "group_bit": <BITS>, "admincheck": "", "rvrc": <N> },
    "__GLOBAL": { "_ATTACH_BASE_VIEW": "img.nga.cn/attachments" },
    "__U": { "<UID>": { "uid", "username", "credit", "medal", "reputation", "groupid", "memberid", "avatar", "yz", "site", "honor", "regdate", "mute_t", ... } },
    "__R": { "0": { "pid", "fid", "tid", "authorid", "type", "score", "score_2", "recommend",
                    "postdate", "subject", "alterinfo", "content", "lou", "content_length",
                    "from_client", "reply_to", "postdatetimestamp" } },
    "__T": { "tid": <TID>, "subject": "<...>", ... },
    "__F": { ... },
    "__R__ROWS": 1, "__R__ROWS_PAGE": 20, "__ROWS": <总回复数>, "__PAGE": 1
  },
  "encode": "GBK",
  "time": <unix_seconds>
}
```

`[实测]` 要点：①`__R` 是**数字键对象**（键 `"0"`），不是数组——静态推导示例需按此修正，Kotlin `ReplyListBody` 的数字键别名与实测吻合；②`alterinfo` 等字段值可能含**未转义制表符**（D3），JSON.parse 前必须转义；③响应顶层含 `encode:"GBK"` 字段（静态推导未记录）；④`postdate` 为格式化字符串、`postdatetimestamp` 为 unix 时间戳；⑤**计数字段语义**（Kotlin `ReplyInfo.kt:106-127`）：`score`=**赞数**（agreeCount）、`score_2`=**踩数**（disagreeCount，疑似仅版主可见）、`recommend`=**推荐分**（recommendScore，**不是赞数**，实测不随赞踩变化）；⑥附件登记后 `__R[0]` 出现 `attachs` 字段（对象：`attachurl/size/type/subid/url_utf8_org_name/dscp/path/name/ext/thumb/hash`）。

`[实测] 2026-12-17` 补充（贴条/评论 pid，样本 `tid=47523310` 的评论 `pid=890379335`）：

- `read.php?pid=<贴条pid>&__output=8&__inchst=UTF8` **能返回一行占位**：`pid` 为贴条 pid、`lou=0`、`subject="对主题发表了一条评论"`，但 **`content` 为空/缺失**（不能据此渲染贴条正文）；加 `tid=` 也一样。
- **无 `__output` 的 HTML 形态** `read.php?tid=<tid>&pid=<贴条pid>&__inchst=UTF8`（非 `to=1`）页面只有一行 `pid<贴条pid>Anchor`，`<p id='postcontent0'>` 里是贴条 BBCode 正文，`postArg.proc` 的第 11 参即该贴条 pid——贴条正文需要从该 HTML 形态补取并映射回占位行。
- 因此 `readReplyByPid` 必须在 JSON 成功但命中行 `content` 为空时再兜底请求一次无 `__output` HTML，否则贴条回填会被「JSON 成功但空正文」静默跳过。

**`attachs` 的客户端归一（`[实测]` 2026-12-14，Kotlin `model/Attachment.kt`）**：

- **三形态**：缺失 / `null` / **空对象 `{}`**（没挂附件时的常态）都当空列表；数字键对象按数值键排序；数组原序。
- **标量类型不稳**：`size`、`type`、`subid` 实测有**数字与字符串两种给法**，强类型反序列化会为这一点整条丢掉，所以按文本取值再转换（`size` 单位是 **KB**）。
- **地址双键**：有的响应给 `url`、有的给 `attachurl`（`prepare.attachs` 同形），取值顺序 `url` → `attachurl`；两者都是**相对路径**，基址与正文 `[img]` 一致（`__GLOBAL._ATTACH_BASE_VIEW` + `attachments/`，见上方附件基址实测）。
- **原始文件名是混合编码**：`url_utf8_org_name` 里 `%XX` 是**字节**、未编码部分是普通字符，逐段拼字节后按 UTF-8 解（`%E6%88%AA%E5%9B%BE.png` → `截图.png`），**不能**整串 `URLDecoder`；`name` 是落盘名，仅用于删除附件（`PostApi.md` §4）。
- **图片判定**：`type == "0"` 即图片；否则看 `ext`（缺省取路径扩展名）是否属于 `jpg/jpeg/png/gif/webp/bmp`（大小写不敏感）。

错误：按 0.1 节处理；本接口官方侧仅见页面链接，未见专用错误码。

**web-vite 用法与降级（`[实测]` 2026-12-10）**：`[pid]` 旁的「+」用它做「回复速览」，参数只带 `pid`（**不带 `to=1`**，`to=1` 只回 location，见 §7）。实测 `pid=890367100` 回 `__R__ROWS=1`、`__T.subject`/`__F`/`__U` 齐全，可直接渲染作者名与正文；该形态 `lou` 为相对值（恒 0），不可当楼层号。**截断降级**：`read.php` 偶发固定字节截断（`00-conventions.md` 9.5）会发生在同一 `pid` 上，JSON 解析失败时回落到 §2 的 HTML 形态（`read.php?pid=<PID>`，`text/html; charset=GBK`）——该页实测**不止一条**楼层（是包含该楼的那一页），客户端用与主题详情相同的 HTML 解析后**按 pid 挑楼层**；降级页若同样截断、挑不到该 pid，须报「响应被截断/重试」而不是「回复不存在」（客户端实现：`api/topicRead.ts: fetchReplyByPid / fetchReplyFromHtml`）。

---

## 2. `readReplyHtml` — 查询单个回复（HTML 模式）

- Kotlin：`@GET(read.php)` + 伪参数 `HTML_MODE`；`TopicReadApi.kt:48-50`、`QS.kt:21`、`ReadResponseInterceptor.kt:34-44`。
- 官方 JS：普通页面导航 `/read.php?pid=`；`read.js:1581`、`bbscode.js:3191`。**未发现 `HTML_MODE` 参数**。
- 结论：页面路径 `[权威]`；`HTML_MODE` 为 Kotlin 客户端标记 `[次要]` / `[待确认]`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `pid` | integer / long | 是 | query | 回复 ID | — | 仅按回复 ID 定位 | `[权威]` `read.js:1581` | 静态推导 |
| `HTML_MODE` | string | 否 | query | Kotlin 传空串 | — | 伪参数，服务端是否识别待确认 | `[次要]` `TopicReadApi.kt:49` | 待确认 |
| `__inchst` | string | 否 | query | `UTF8` / `UTF-8` | — | 见公共说明 | `[次要]` + `[权威]` | 已确认客户端行为 |

请求示例（静态推导）：

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  'https://bbs.nga.cn/read.php?pid=<PID>&HTML_MODE=&__inchst=UTF8'
```

响应示例（**`[实测]` 2026-12-07**）：`pid=<PID>&HTML_MODE=` 与不带 `HTML_MODE` 的普通页面响应**字节数完全一致**（均返回完整 HTML 页面，200）——服务端忽略该参数。**`HTML_MODE` 确认为 Kotlin 客户端标记，不是服务端契约参数**（待确认项 2 解决）。Kotlin 将 HTML 解析为 `data` 是纯客户端行为（`ReadResponseInterceptor.kt:36-44`）。

---

## 3. `readHistory` — 按备份 ID 查询回复历史版本

- Kotlin：`@GET(read.php)`、`__output=8`、`view_edit_bakup` 必填，`tid`/`pid` 可选；`TopicReadApi.kt:59-65`。
- 官方 JS：`./read.php?tid=<TID>&pid=<PID>&view_edit_bakup=<BACKUP_ID>`；`read.js:3146`。这是页面链接，未显式带 `__output`。
- 结论：`view_edit_bakup`/`tid`/`pid` 组合 `[权威]`；`__output=8` `[次要]`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `view_edit_bakup` | integer / long | 是 | query | 来自 `EditHistory.backupId` | — | 官方链接中与该版本对应 | `[权威]` `read.js:3146`；`[次要]` `EditHistory.kt:16-17` | 静态推导 |
| `tid` | integer / long | 条件必填 | query | 主题 ID | — | Kotlin 注：查询主楼时必填 | `[次要]` `TopicReadApi.kt:55,63`；`[权威]` `read.js:3146` | 待确认条件 |
| `pid` | integer / long | 条件必填 | query | 回复 ID | — | Kotlin 注：主楼留空或 0，否则必填 | `[次要]` `TopicReadApi.kt:56,64`；`[权威]` `read.js:3146` | 待确认条件 |
| `__output` | string | 否 | query | Kotlin 固定 `8` | — | 官方链接未确认 | `[次要]` `TopicReadApi.kt:60` | 待确认 |

请求示例（静态推导）：

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  'https://bbs.nga.cn/read.php?tid=<TID>&pid=<PID>&view_edit_bakup=<BACKUP_ID>&__output=8&__inchst=UTF8'
```

响应示例（**`[实测]` 2026-12-07：成功**）：

> 2026-12-07 补测：以当前账号自己的主题（`tid=【已抹除】&pid=0`）+ `editHistory` 返回的最新 `backupId=37167551` 实测通过。

- 官方链接形态（无 `__output`）：200 完整 HTML 页面。
- Kotlin 形态（`__output=8`）：200 JSON（`text/javascript; charset=GBK`），`data` 含 `__CU/__GLOBAL/__U/__R/...`，结构与 #5 `readTopic` 相同，`__R` 中为该备份版本的历史正文。

`tid`+`pid=0`（主楼）+ `view_edit_bakup` 组合实测有效；「主楼必填 `tid`」的 Kotlin 注释与实测一致。

```text
{
  "data": {
    "__R": { "0": { "pid": 0, "content": "<历史版本正文>", ... } },
    "__U": { ... }
  },
  "encode": "GBK",
  "time": <unix_seconds>
}
```

---

## 4. `readHistoryHtml` — 按备份 ID 查询回复历史版本（HTML 模式）

- Kotlin：`@GET(read.php)` + `HTML_MODE` + `view_edit_bakup`/`tid`/`pid`；`TopicReadApi.kt:74-80`。
- 官方 JS 仅确认同参数页面链接 `read.js:3146`，未确认 `HTML_MODE`。
- 状态：整体 `[次要]` / `[待确认]`；参数名 `view_edit_bakup` 本身 `[权威]`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `view_edit_bakup` | integer / long | 是 | query | 备份 ID | — | 同 #3 | `[权威]` `read.js:3146` | 静态推导 |
| `tid` | integer / long | 条件必填 | query | 主题 ID | — | 同 #3 | `[次要]` `TopicReadApi.kt:78` | 待确认 |
| `pid` | integer / long | 条件必填 | query | 回复 ID | — | 同 #3 | `[次要]` `TopicReadApi.kt:79` | 待确认 |
| `HTML_MODE` | string | 否 | query | Kotlin 传空串 | — | 非官方已确认参数 | `[次要]` `TopicReadApi.kt:75` | 待确认 |

请求示例（静态推导）：

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  'https://bbs.nga.cn/read.php?tid=<TID>&pid=<PID>&view_edit_bakup=<BACKUP_ID>&HTML_MODE=&__inchst=UTF8'
```

响应示例（**静态推导，非实测**）：同 #3，Kotlin 将 HTML 解析为 `data`（`ReadResponseInterceptor.kt:36-44`）。

---

## 5. `readTopic` — 查询主题回复列表

- Kotlin：`@GET(read.php)`、`__output=8`、`tid` 必填、`page`/`authorid`/`pidAnchor` 可选；`TopicReadApi.kt#readTopic`。
- 官方 JS：`/read.php?tid=<TID>`、`&page=<PAGE>`、`&authorid=<UID>`；`common.js:4415`、`common.js:4751-4753`、`read.js:3094`。`common.js:4415` 还出现 `opt`，Kotlin 未覆盖。
- 结论：路径与 `tid`/`page`/`authorid` `[权威]`；`__output=8` `[次要]`；`page='e'` 仅 Kotlin 注释 `[次要]` / `[待确认]`；`pidAnchor`（`pid`+`to=1` 定位）`[次要]` 接入、定位语义 `[权威]`（见 §7）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `tid` | integer / long | 是 | query | 主题 ID | — | 主题主 ID | `[权威]` `read.js:1579`、`common.js:4751` | 静态推导 |
| `page` | integer / string | 否 | query | 数字；Kotlin 注释称可为 `e` | 页 | `e` 表示最新一页仅 Kotlin 注释 | `[权威]` `common.js:4753`；`[次要]` `TopicReadApi.kt`；`[实测]` | 数字形式已确认；**`e` 已实测有效** |
| `authorid` | integer / long | 否 | query | 用户 ID | — | “只看 TA” / 只看作者 | `[权威]` `read.js:3094`；`[次要]` `TopicReadApi.kt`；`[实测]` | **已实测**：过滤生效 |
| `pid`（`pidAnchor`） | integer / long | 否 | query | 目标楼层 pid；`> 0` 才生效 | — | 楼层定位锚点：`pidAnchor != null && > 0` 时拼 `pid=<pid>&to=1`；`null`/`0`/负数视同不传。与匿名视图锚点 `anonymPid` 互斥 | `[权威]` `common.js:3714`、`read.js:2884`；`[次要]` `TopicReadApi.kt#readTopic` | 定位语义见 §7 |
| `to` | string | 否 | query | `1` | — | 仅在 `pidAnchor > 0` 时随 `pid` 一起拼出；**302 定位标记**，本层不跟随 | `[权威]` `common.js:3714`；`[次要]` `TopicReadApi.kt` | 见 §7 |
| `__output` | string | 否 | query | Kotlin 固定 `8` | — | 官方页面链接未显式带该值 | `[次要]` `TopicReadApi.kt`；`[实测]` | **已实测**：`__output=8` 有效 |

请求示例（静态推导）：

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  'https://bbs.nga.cn/read.php?tid=<TID>&page=<PAGE>&authorid=<AUTHOR_UID>&__output=8&__inchst=UTF8'
# 楼层定位（可选）：附加 &pid=<PID>&to=1 —— 302 定位，语义见 §7
```

> **`pidAnchor` 的正确用法（302 定位，`[次要]` 接入 / `[权威]` 语义）**：`to=1` 是 302 定位，服务端回
> `Location: read.php?tid=…&page=N#pid<PID>`；本层**不做跟随**（`followRedirects=false`，由 app 的
> `RedirectInterceptor` 抛 `Redirect(location, page, pid)`）。正确调用方式：调用方捕获重定向拿到 `page`
> 后，再按该 `page` 正常读一次；**不能拿定位 URL 里自带的 `page` 当准**——那是生成链接时的页码快照，
> 楼层增删后即失效（详见 §7 与 `00-conventions.md` §9.31）。

响应示例（**`[实测]` 2026-12-07，`__output=8` 形态**；Content-Type `text/javascript; charset=GBK`）：

```text
{
  "data": {
    "__CU": { "uid", "group_bit", "admincheck", "rvrc" },
    "__GLOBAL": { "_ATTACH_BASE_VIEW": "..." },
    "__T": { "tid": <TID>, "subject": "<...>", ... },
    "__R": { "0": { "pid", "fid", "tid", "authorid", "type", "score", "score_2", "recommend",
                    "postdate", "subject", "alterinfo", "content", "lou", "content_length",
                    "from_client", "reply_to", "postdatetimestamp" }, ... },
    "__U": { "<UID>": { ... } },
    "__F": { ... },
    "__R__ROWS": 20, "__R__ROWS_PAGE": 20, "__ROWS": <总回复数>, "__PAGE": <页码>
  },
  "encode": "GBK",
  "time": <unix_seconds>
}
```

`[实测]` 要点：
- `__R` 为**数字键对象**（非数组，见 #1 要点）；`alterinfo` 含未转义制表符（D3 实测确认）。
- `page=e` 返回最后一页（实测 `__PAGE=11292`，该页仅 4 条而 `__R__ROWS_PAGE=20`）——**`page='e'` 有效**（待确认项 6 解决）。
- `authorid=<UID>` 过滤生效（实测该作者 `__ROWS=667`，本页 `__R__ROWS=16`）。
- 主楼 `pid=0` 出现在 `__R` 中（待确认项 9 部分解决）。
- 不带 `__output` 时返回完整 HTML 页面（68.9KB，200）。

`[实测]` 2026-12-09 字段结构补充（web-vite 主题详情页实施时 dump）：
- `__T` 键全集：`fid/tid/topic_misc/subject/locked/recommend/quote_to/quote_from/type/replies/authorid/postdate/lastpost/jdata/author/lastposter/digest/lastmodify/tpid/topic_misc_var{1:bit}/post_misc_var{14,16:处罚uid串,17,content_length,fid}/this_visit_rows`；**无 `__ST` 键**——合集 id 需从 `topic_misc` 解包（`unpackTopicMisc.stid`，与 thread.php 同格式）。
- `__F` 仅 `custom_level`/`name` 两键，**无 `fid`**——版面 id 从 `__T.fid` 取，不能依赖 `__F.fid`。
- `__U` uid 条目键全集：`uid/username/credit/medal(逗号串=徽章子类型id)/reputation("种类_值"逗号串)/groupid/memberid/avatar/yz/site/honor/regdate/mute_time/postnum/rvrc/money/thisvisit/signature/nickname/bit_data`；`__GROUPS` 值 `{0:组名,1:bit,2:memberid}`（按 memberid 键）；`__MEDALS` 值 `{0:icon文件,1:名,2:描述,3:子类型id}`（icon 拼 `img4.nga.cn/ngabbs/medal/`，直连域名见 §18.4）；`__REPUTATIONS` 值 `{种类id: {0:种类名, uid:值}}`——**版面声望种类 = 首键**，用户声望值从 `reputation` 串按种类 id 取；负数 uid 键为匿名桶（username `#anony_<hex>` 转中文匿名名）。
- 主楼行 `score`（赞）/`score_2`（踩）/`recommend`（推荐分）语义已在 #1 要点确认；主楼亦有 `lou=0`。
- **附件与 `[img]` 相对路径基址（`[实测]` 2026-12-09）**：正文 BBCode `[img]./mon_201802/07/x.png` 与 `attachs[n].url` 的相对路径均基于 `img.nga.cn/attachments/`（官方 `bbscode.js:4512` 为 `__ATTACH_BASE_VIEW+'/attachments'`）——代理/改写时需补 `attachments/` 前缀（如站内 `/static/attach/attachments/mon_xxx` → 200，不加前缀 → 404）。`[img]` 实测样本：`./mon_201802/07/-bqqbQ5-avriK1gToS5k-77.png`。
- **表情 BBCode 形态（`[实测]` 2026-12-09）**：正文表情以**分组命名**为主（如 `[s:a2:干杯]`），并非旧数字形态；code → 图片 URL 映射由官方 `bbscode.js` 表驱动（提取版见 `NGA-BBSCODE-SMILES/data/groups.json`，url 基址 `img4.nga.cn/ngabbs/post/smile/...`）。
- **游客响应会对 `__U` 做匿名化（`[实测]` 2026-12-09）**：不带 Cookie（未登录）请求时 `__U` 照常返回、字段骨架完整，但 `username` 统一为 `UID:<uid>` 占位串、`avatar` 为空串（登录态返回真实用户名与头像路径），因此**"无头像"不能与"游客匿名化"混为一谈**：客户端渲染头像时应以 `avatar` 非空为唯一判据，不要把空 `avatar` 画成占位头像；匿名楼层（负 uid 桶）仍走 `#anony_` → 中文匿名名映射。
- **正文换行是 HTML 标签而非 BBCode（`[实测]` 2026-12-10）**：`__R[n].content` 里的换行统一写成 **`<br/>`**（HTML 空标签，NGA 渲染流程先转 HTML 再转 BBCode），并非 `[br]` 之类的 BBCode 语法；`[quote]`、`[img]`、`[s:…]` 等其他标签仍是 BBCode 原生形态。**任何"展示 BBCode 源码"的地方都要把 `<br\s*/?>` 还原成 `\n`**，否则用户会看到满屏 `<br/>` 字面量（web-vite 源码弹窗即按此处理，见 `TopicReplyItem.vue: sourceForDisplay()`）；正常渲染正文时由 BBCode 解析链在预处理阶段统一换行。
- **不可见楼层是"空槽位"，不占 `__R`（`[实测]` 2026-12-10）**：`tid=48045991` 第 3 页 `__R` 只有 19 条、`lou` 从 40 连续到 54 后直接跳到 56，而 `__ROWS=1399` 恰为最大 `lou`（1398）+1、`__PAGE={总页数 70, 当前页 3, 每页 20}` 仍按 20 槽位算。即：审核中/审核不通过/隐藏/已删的楼层**不返回行，但楼层号槽位保留**，`lou` 是主题内的绝对槽位（主楼 #0），不是本页序号；分页也按槽位推进。客户端按 `[(page-1)*rowsPage, min(page*rowsPage-1, __ROWS-1)]` 生成槽位、缺行补"不可见楼层"占位即可，无需再请求。注意 `authorid`/`opt=512` 等筛选视角的分页是**过滤后的偏移**，与 `lou` 槽位不对应，不能套用该规则（**2026-12-17 实测更正**：筛选视角仍按绝对 `lou` 槽位分页，页内缺行同样按槽位补占位；`tid=37938704&authorid=64830256` page1 lou 0,2..19、page2 lou 20,21、`__ROWS=22`；`tid=47523310&authorid=10000001` page1 `__ROWS=6`、缺 lou 3；详见 `00-conventions.md` §9.60）。**补充（2026-12-11）**：`read.php?pid=<不可见 pid>` 仍会返回 `__T`（tid/fid/标题）与 `__ROWS`，只是 `__R` 无行——可据此取到定位信息，再用 `post.php` 的 `action=reply` prepare 向服务端问「为什么不可见」（实测 `58:此回复被锁定`，方法见 `PostApi.md` 末节）。web-vite 已在**锚点定位失败**与 **`[pid]` 回复弹窗取不到回复**两处接入（`api/replyDiagnosis.ts`）；占位块本身只有 `lou`、没有 pid，不能在那里诊断。
- **回复 `type` 位 26 = 审核未通过（`[实测]` 2026-12-23）**：`tid=25209967` 的 `pid=487060184` 在 `__R` 中正常返回（有正文），`type=67108864`（`1<<26`）。Kotlin `ReplyStatus.NOT_VERIFIED(26, "审核不通过", "经过了人工审核，且被判定为不通过")`；官方 `common.js` 回复状态表同值映射为标签「审核」、说明「审核未通过」（颜色 `#404040`），`read.js` 对其另有「等待审核或审核未通过」提示。**主题 `type` 的位 26 是 `TopicStatus.SHOW_IMAGE`（带图）**，与回复同位置义不同，解析徽章时回复与主题必须分开处理（web-vite：`utils/topicMisc.ts` 的 `replyTypeBadges()` 仅用于楼层/贴条，主题仍用 `typeBadges()`）。

错误：官方读取页面加载器在 HTTP 非 200 或 `X-NGA-CONTENT-TYPE: short-message` 时解析 `<!--msginfostart-->...<!--msginfoend-->` 展示；`msgcodestart=15` 会写 `guestJs` 并重试一次；`[权威]` `loaderRead.js:705-732`。

---

## 6. `readTopicHtml` — 查询主题回复列表（HTML 模式）

- Kotlin：`@GET(read.php)` + `HTML_MODE` + `tid`/`page`/`authorid`；`TopicReadApi.kt:105-111`。
- 官方 JS：普通页面加载由 `loaderRead.js:697-747` 发起 GET 并解析 HTML；未确认 `HTML_MODE`。
- 状态：页面行为 `[权威]`；Kotlin 方法 `[次要]` / `[待确认]`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `tid` | integer / long | 是 | query | 主题 ID | — | 同 #5 | `[权威]` `common.js:4751` | 静态推导 |
| `page` | integer / string | 否 | query | 数字；`e` 待确认 | 页 | 同 #5 | `[权威]` `common.js:4753`；`[次要]` `TopicReadApi.kt:109` | 部分待确认 |
| `authorid` | integer / long | 否 | query | 用户 ID | — | 同 #5 | `[权威]` `read.js:3094` | 静态推导 |
| `HTML_MODE` | string | 否 | query | Kotlin 传空串 | — | 非官方已确认参数 | `[次要]` `TopicReadApi.kt:106` | 待确认 |

请求示例（静态推导）：

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  'https://bbs.nga.cn/read.php?tid=<TID>&page=<PAGE>&HTML_MODE=&__inchst=UTF8'
```

响应示例（**`[实测]` 2026-12-07**）：`tid&page=1&HTML_MODE=` 与 #5 官方形态响应**字节数完全一致**（68,934 字节，200）——与 #2 结论相同，`HTML_MODE` 为服务端忽略的 Kotlin 客户端标记；Kotlin 的 HTML 解析是客户端行为（`ReadResponseInterceptor.kt:34-44`）。

`[实测]` 2026-12-09（web-vite 截断降级解析依据，`text/html; charset=GBK`，Content-Type 明确 GBK）：无 `__output` 页面内含可解析的 JS 埋点，结构与 `__output=8` 的 `data` 一一对应——

- 主题级：`commonui.postArg.setDefault(<参数串>)` 参数序（0 起）：`0=fid、1=stid、2=tid、3=authorid、4=主题杂项bit（_BIT1 标题样式）、5=处罚uid列表串、10=type`；`__CURRENT_TID=<TID>`；`__PAGE = {0:'列表url', 1:总页数, 2:当前页, 3:每页楼层数}`（裸键 JS 字面量，解析前需补引号）；`__CUSTOM_LEVEL=<json>`。
- 楼层级：每个楼层为 `.forumbox.postbox` 表格，**相邻 `<script>`** 内 `commonui.postArg.proc(<参数串>)`（参数过滤 `$` 前缀后：`0=lou、3=pid、4=type、6=authorid、7=postdatetimestamp、8="recommend,score,score_2"串、12=from_client、15=gifts串`）；正文/标题/时间在 DOM `#postcontent<lou>` / `#postsubject<lou>` / `#postdate<lou>`（innerText/innerHTML，实体已由 DOM 解码）；`#alertc<lou>` 相邻脚本 `commonui.loadAlertInfo(<参数串>)` 即 `alterinfo`；`#postattach<lou>` 相邻脚本 `attach.load(...)` 数组即附件（单引号+裸键，需规范化后 JSON.parse）。
- 热评/楼中楼：楼层表格内 `#hightlight_for_<lou>`（官方页面拼写就是 `hightlight`，主楼实测 `hightlight_for_0`）与 `#comment_for_<lou>` 下的每个 `.comment_c` 是一条评论，内含 `commonui.postArg.proc(...)`。**评论 proc 的 `signC` / `postBtnC` 实参是 `null` 而非 `$()`，不能先过滤 `$()` 再套楼层的紧凑下标**；按官方 `postArg.arg` 原始插槽取：`0=i`（热评双下划线 `__<pid>`、楼中楼单下划线 `_<pid>`）、`10=pid`、`11=type`、`13=pAid`、`14=postTime`、`15="recommend,score,score_2"`、`16=cLength`、`22=atItem`；正文/标题在 `#postcomment<arg0>` / `#postcommentsubject<arg0>`（如 `#postcomment__748823801`、`#postcomment_669208374`）。实测 `tid=37938704` p1 3 条热评与 JSON `hotreply` 的 pid/authorid/type/score/content 对齐；`tid=35183539` p1 主楼 3 条楼中楼与 JSON `comment` 的 pid/authorid/type/score/postdate/content 对齐。评论 proc 不提供 `from_client` / `comment_to_id` / `reply_to`。
- `[实测]` 2026-12-21 降级完整性补充：
  - `postArg.proc` 过滤 `$()` 后的紧凑下标 9 是 `content_length`；时间实参同时回填 `postdate` 与 `postdateTimestamp`。
  - 楼层 `alterinfo` 从 `#alertc<lou>` 相邻 `commonui.loadAlertInfo('<alterinfo>','alertc<lou>')` 取（保留首尾制表符，`tid=35183539` 主楼含 `L/A` 两段）；附件从 `#postattach<lou>` 相邻 `ubbcode.attach.load('postattach<lou>','postcontent<lou>',[ {…} ],…)` 第 3 个实参取（单引号 + 裸键 JS 数组，先转 JSON 字符串再补键引号，交给 `AttachListSerializer`；HTML `type` 为 `img`，`url` 不带 `./`）。
  - 附件基址由页面变量 `__ATTACH_BASE_VIEW = 'img.nga.cn'` 拼 `/attachments` 得到（不是 `__GLOBAL._ATTACH_BASE_VIEW`）；主题头 `setDefault[1]=stid` 回填最小 `topicMisc`（`TopicMisc.encodeStid`），`setDefault[11]=全帖回复数`，`setDefault[12]=lastpost`。
  - 仍无法从 HTML 还原：第 2 页起主题作者名（用户表不含主题作者）、主题创建时间（该页无主楼，`header.postdate=0`）；主题头 `lastposter` / `lastmodify` / `digest` / `locked` / `recommend` / `quote_from` / `quote_to`；评论子项 `from_client` / `comment_to_id` / `reply_to`。
- 降级页**没有**的字段（客户端要按 null/默认值兜底）：`__ROWS`、`__GLOBAL._ATTACH_BASE_VIEW`、`__T.topic_misc`、`__T.locked`（回复/编辑入口只能靠上层状态判断）。
- 用户级：`commonui.userInfo.setAll(<json>)`——形态与 `__output=8` 的 `__U` 一致（含 `__GROUPS`/`__MEDALS`/`__REPUTATIONS`/匿名负 uid 桶），**JSON 内含真实制表符**，解析前需 `\t` → `\\t` 转义。
- 注意：HTML 模式正文**基本是 BBCode 源码**（`[img]./mon_…[/img]`、`[s:ac:偷笑]` 等原样保留），换行是 `<br/>` 而非 `[br]`，夹杂少量官方已渲染标签（`a`/`table`）；客户端去标签 + `<br>`→`\n` + 实体解码后即可交同一个 BBCode 渲染器（Android 侧 `TopicHtmlParser` 同口径）。~~早期记作「渲染后 HTML、不经 BBCode 解析」~~ —— `[实测]` 2026-12-14 更正。

`[实测]` 2026-12-14 补充（Android 客户端截断降级落地验证，`tid=48101003&page=1`，无 `__output`，`text/html; charset=GBK`，62,354 B，20 楼）：

- `postArg.setDefault` 实测参数串：`(-576177,0,48101003,67072949,0,"","",",36620487,…","",null,8192,52,1797232347,20)` → `0=fid(-576177 为负数子版)、1=stid(0)、2=tid、3=authorid、5=处罚 uid 串、8=vote(null)、10=type(8192)、11=全帖回复数(52)、13=每页行数(20)`。**降级页没有 `__ROWS`**，`setDefault[11]+1 = 53` 才是全帖楼层数（多页视图可用 `__PAGE[1]`/`[3]` 配合末页行数还原，作者筛选视图更保守）。
- `__PAGE = {0:'/read.php?tid=48101003',1:3,2:1,3:20}`：**键 0 的值是单引号字符串**，`quoteBareKeys` 只补键引号、不动单引号值，`JSON.parse` 必失败 → 按「键 → 数字」正则直接取值（`1=总页数 3、2=当前页、3=每页 20`）。
- 楼层 `postArg.proc` 过滤 `$('…')` 后的实测序（与上文一致，补一条真实值链）：`1, null, null, 890823507(pid), 0(type), null, '38855446'(authorid，**带引号**), 1797215936(postTime), '0,0,0'(recommend,score,score_2), '64'(cLength), '', '', '0 /'(from_client), '', null, 0(atItem)`。**作者 uid / pid 等数字位可能是字符串字面量**，取值前先剥引号。
- `userInfo.setAll({…})` 顶层是 `{"<uid>":{…}, "__GROUPS":…, "__MEDALS":…, "__REPUTATIONS":…}`，与 `__U` 同构；**签名/正文里含 `);` 序列，必须按括号深度 + 字符串状态提取**（朴素正则会被截断，导致用户表全空、全部显示 `UID:<uid>`）。
- 标题/版面名在 `#currentTopicName` / `#currentForumName`；`__CUSTOM_LEVEL=[{r:100,n:"临时盒饭"},…]` 与 `__F.custom_level` 同格式。**（2026-12-31 更正）该行末尾没有分号**，写完后直接换行接 `__AUTO_TRANS_FID`，正则匹配须按行结束并允许无 `;`（详见 `00-conventions.md` §9.71）。

---

## 7. `toReply` — 由回复 ID 定位到主题内位置

- Kotlin：`@GET(read.php)` + 固定 `to=1` + `pid`；`TopicReadApi.kt:119-121`。
- 官方 JS：`/read.php?pid={pid}&to`、`/read.php?tid=<TID>&pid=<PID>&to=1`；`read.js:2884`、`common.js:3714`、`bbscode.js:3185`、`commonSpec.js:2147`。
- 结论：`to`/`to=1` 与 `pid` `[权威]`；是否同时传 `tid` 官方两种写法均存在，`[待确认]`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `pid` | integer / long | 是 | query | 回复 ID | — | 目标回复 | `[权威]` `read.js:2884` | 静态推导 |
| `tid` | integer / long | 否 | query | 主题 ID | — | 官方部分链接带该值 | `[权威]` `common.js:3714` | 是否必需待确认 |
| `to` | string | 是 | query | `1`；官方亦见空值写法 `to` | — | 跳转定位标记 | `[权威]` `common.js:3714`、`read.js:2884` | 已确认两种写法 |

请求示例（静态推导）：

```bash
curl -sS -D - -o /dev/null \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  'https://bbs.nga.cn/read.php?tid=<TID>&pid=<PID>&to=1&__inchst=UTF8'
```

响应示例（**`[实测]` 2026-12-07**）：`read.php?tid=<TID>&pid=<PID>&to=1` 返回 **HTTP 302**（不跟随时的观察），`Location: /read.php?tid=<TID>&page=<目标页>#pid<PID>Anchor`——服务端根据 `pid` 计算目标页码并以锚点定位。`NgaLocation` 的 Kotlin 声明与实测吻合（待确认项 8 解决：`tid`+`pid`+`to=1` 组合有效，302 分支已覆盖）。`pid` 单独 + `to`（无 `tid`）的写法未复测。

`[实测]` 2026-12-09（web-vite 经中转链路，`47.120.45.174:9081` ← nginx `error_page 302 =200 /handle_302`）：**302 被中转转换为 HTTP 200 JSON**，`application/json`，带/不带 `__output`（8/11/缺省）与是否带 `tid` 均返回同一形态：

```text
{"redirect": true, "location": "/read.php?tid=<TID>&page=<N>#pid<PID>Anchor"}
```

- 与 Kotlin（`NgaLocation{redirect,location}`）和 ts-nga-local（`parseLocation(res.data.location)`）的**消费形态完全一致**——两者实际处理的正是该 JSON 形态。
- `location` 为站外相对路径（`/read.php?...`），客户端只能解析不能直接跟随；`pid=0`（主楼）同样返回 JSON（指向第一页）。
- **直连 `bbs.nga.cn`（不经中转）仍为真 302**（2026-12-07 观察）；客户端按 JSON `location` 实现即可，若需兼容直连 302 形态可用 fetch 自动跟随后的最终 URL 解析。详见 `implementation-differences.md` T9。

`[实测]` 2026-12-09（客户端链接策略）：BBCode `[pid=<pid>,<tid>,<page>]` 与提醒消息里附带的页码都是**发帖 / 生成通知时的页码快照**，楼层增删后不再可靠。实测 `?pid=748810782`（原文快照 `page=3034`）由 `to=1` 换算后落到 `page=3034#P748810782`，`?pid=719419482` 落到 `page=1#P719419482`，两者均正确定位到目标楼层。因此 web-vite 对**所有**带 `pid` 的链接一律只传 `pid`（to=1 语义），由客户端换算真实页码再写回 `?page=<N>#P<pid>`，不信任任何来源自带的 `page`。

---

## 8. `report` — 举报主题或回复

- Kotlin：`@POST(nuke.php)`，`__lib=log_post`、`__act=report` 为静态 query；`tid`/`pid`/`info` 用 `@Query`；`TopicReadApi.kt:131-142`。
- 官方 JS：`__API._base + '__lib=log_post&__act=report'` 作为 URL，`{tid,pid,info,__output:3}` 作为 POST 字段；`common.js:7096-7102`。
- **差异**：Kotlin 把 `tid/pid/info` 放在 query；官方 JS 放在 body。两者方法均为 POST。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `log_post` | — | 模块分发 | `[权威]` `common.js:7098`；`[次要]` `TopicReadApi.kt:134` | 已确认 |
| `__act` | string | 是 | query | `report` | — | 动作分发 | `[权威]` `common.js:7098`；`[次要]` `TopicReadApi.kt:135` | 已确认 |
| `tid` | integer / long | 是 | Kotlin: query；官方: body | 主题 ID | — | 官方 body 字段 | `[权威]` `common.js:7099` | 静态推导 |
| `pid` | integer / long | 否 | Kotlin: query；官方: body | 回复 ID；主楼 Kotlin 注为 0 或留空 | — | 官方总是传调用处值 | `[权威]` `common.js:7099`；`[次要]` `TopicReadApi.kt:140` | 主楼取值待确认 |
| `info` | string | 否 | Kotlin: query；官方: body | 举报理由；官方空串兜底 | — | 用户输入 | `[权威]` `common.js:7099` | 静态推导 |
| `__output` | string | 否 | body（官方） | `3` | — | Kotlin 未显式传，拦截器补 `11` | `[权威]` `common.js:7099`；`[次要]` `QueryParameterInterceptor.kt:20-23` | 已确认官方值 |

请求示例（按官方 JS 形态，静态推导）：

```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'tid=<TID>' \
  --data-urlencode 'pid=<PID>' \
  --data-urlencode 'info=<REASON>' \
  --data-urlencode '__output=3' \
  --data-urlencode '__inchst=UTF8' \
  'https://bbs.nga.cn/nuke.php?__lib=log_post&__act=report'
```

响应示例（**`[实测]` 2026-12-08，9.14 节：成功**；`NgaResponse.kt:13-20`）：

```text
{ "data": { "0": "操作成功" }, "time": <unix_seconds> }
```

`[实测]` 要点：主账号对 hidden（仅版主可见）帖举报也返回 `"操作成功"`——举报不需要帖子对举报者可见；工单已产生，版务端处理结果未跟踪。

错误：使用 `doRequestIfErr`；例见 `common.js:7096-7102` 的默认回调与 `lib.js:367-401`。

---

## 9. `agree` — 点赞

- Kotlin：`@POST(nuke.php)` 静态 query `__lib=topic_recommend`、`__act=add`、`value=1`；`tid`/`pid` 为 `@Query`；`TopicReadApi.kt:150-161`。
- 官方 JS：`{__lib:'topic_recommend',__act:'add',tid,pid,value:1,raw:3}` 作为 POST 字段，`u:__API._base`；`read.js:1081-1084`。
- **差异**：Kotlin 把全部参数放 query 且无 `raw`；官方把参数放 body 且用 `raw:3`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | Kotlin: query；官方: body | `topic_recommend` | — | 模块 | `[权威]` `read.js:1083`；`[次要]` `QS.kt:36` | 已确认 |
| `__act` | string | 是 | Kotlin: query；官方: body | `add` | — | 动作 | `[权威]` `read.js:1083`；`[次要]` `QS.kt:35` | 已确认 |
| `value` | integer | 是 | Kotlin: query；官方: body | `1` | — | 赞 | `[权威]` `read.js:1081,1083` | 已确认 |
| `tid` | integer / long | 是 | Kotlin: query；官方: body | 主题 ID | — | 同 Kotlin 声明 | `[权威]` `read.js:1083` | 静态推导 |
| `pid` | integer / long | 否 | Kotlin: query；官方: body | 回复 ID；主楼 Kotlin 注为 0 或留空 | — | 官方传调用处 `a.pid` | `[权威]` `read.js:1083`；`[次要]` `TopicReadApi.kt:160` | 待确认 |
| `raw` | integer | 否 | body（官方） | `3` | — | 官方输出控制；不等同 `__output` | `[权威]` `read.js:1083` | 等价性待确认 |

请求示例（按官方 JS 形态，静态推导）：

```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__lib=topic_recommend' \
  --data-urlencode '__act=add' \
  --data-urlencode 'tid=<TID>' \
  --data-urlencode 'pid=<PID>' \
  --data-urlencode 'value=1' \
  --data-urlencode 'raw=3' \
  --data-urlencode '__inchst=UTF8' \
  'https://bbs.nga.cn/nuke.php'
```

响应示例（**`[实测]` 2026-12-07：toggle 机制闭环验证**）。对他人回复（tid=37938704, pid=719892281）连续执行 `value=1`：

```text
第 1 次：{ "data": { "0": "你对这个帖子表示支持", "1": 1, "2": 4 }, "time": <ts> }
第 2 次：{ "data": { "0": "你取消了对这个帖子的支持", "1": -1, "2": 17 }, "time": <ts> }
```

`[实测]` 要点：
- **`__act=add` 是 toggle 语义**：再次执行即取消（与用户/官方行为一致，待确认项部分解决）；`data[1]` 为变化量（+1/-1）；`data[0]` 提示文案与静态推导吻合。
- `data[2]` 观察值 4/17/8/18（支持/取消/反对/取消反对），语义未确认（非总赞数，疑似冷却/状态值，待确认项 10 更新）。
- **`readReply` 的 `recommend` 字段实测不随点赞状态变化**（点赞前后均为 0）——不能用它判断赞状态，真实计数只在 vote 响应中。
- **不能对自己发布的帖子赞/踩**：`{ "error": { "0": "不能支持或反对自己发布的帖子" } }`（`error[0]` 又一非致命提示形态）。
- 官方 JS 形态（`__lib`/`__act` 与业务字段全在 body、`raw=3`）实测可用。
- **`[实测]`（9.17 节）**：**Kotlin `@Query` 位置 + `raw=3` 完全有效**（`topic_recommend&__act=add&value=1&tid&pid&raw=3` 全 query → `"你对这个帖子表示支持","1":1,"2":4`，toggle `"你取消了对这个帖子的支持","1":-1,"2":17`）；**纯 query 无 raw 返回 HTML 框架页但 toggle 实际生效**（功能可用、响应不可解析，见 9.17 通用规律）。
- **`[实测]`（9.17 节）**：**hidden 帖禁止赞踩**——`"不能支持或反对这个帖子"`（report 可执行但赞踩不行）。
- **`[实测]`（2026-12-10，web-vite 实施 `rateReply`）**：**带 `raw=3` 但不带 `__output` 时响应是 HTML 包裹形态**——`text/html; charset=GBK`，正文 `<html>…<script>window.script_muti_get_var_store={"error":{"0":"你必须先登录论坛"},"time":…}</script></body></html>`，通用 `stripJsVarStore`（要求 `;`/空白收尾）剥不掉尾部 `</script></body></html>` → 解析失败。**显式加 `__output=11` 后为纯 JSON**：`application/json;charset=UTF-8`，错误形态 `{"error":["你必须先登录论坛"]}`，成功形态 `{"data":{"0":…,"1":…,"2":…},"time":…}`。客户端固定 `raw=3` + `__output=11`（`__inchst=UTF8` 沿用公共约定）。
- **`[实测]`（2026-12-09，与 noti 联动）**：楼层赞数 `score`（= `readReply` 的 `score` 字段，Kotlin `ReplyInfo.agreeCount`）每被赞 1 次 +1；**被赞者的 noti 收到 `0:17`（UPVOTE）提醒，且服务端「每累计满 10 个赞」才推一条**——实测 `pid=884136912` 赞数 9→10 时新增 1 条 type 17，`pid=890303056` 赞数 11→12 时不新增。详见 `NoticeApi.md` §1 的 type 17 语义表。**客户端应把 type 17 呈现为「（累积又）获得了 10 个赞」。**

---

## 10. `disagree` — 点踩

- Kotlin：同 #9，但 `value=-1`；`TopicReadApi.kt:169-180`。
- 官方 JS：同一调用点用 `badgood ? -1 : 1`；`read.js:1081,1083`。
- 参数位置差异同 #9。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | Kotlin: query；官方: body | `topic_recommend` | — | 同 #9 | `[权威]` `read.js:1083` | 已确认 |
| `__act` | string | 是 | Kotlin: query；官方: body | `add` | — | 同 #9 | `[权威]` `read.js:1083` | 已确认 |
| `value` | integer | 是 | Kotlin: query；官方: body | `-1` | — | 踩 | `[权威]` `read.js:1081,1083`；`[次要]` `TopicReadApi.kt:174` | 已确认 |
| `tid` | integer / long | 是 | Kotlin: query；官方: body | 主题 ID | — | 同 #9 | `[权威]` `read.js:1083` | 静态推导 |
| `pid` | integer / long | 否 | Kotlin: query；官方: body | 回复 ID | — | 同 #9 | `[权威]` `read.js:1083` | 待确认 |
| `raw` | integer | 否 | body（官方） | `3` | — | 同 #9 | `[权威]` `read.js:1083` | 等价性待确认 |

请求示例（静态推导）：同 #9，将 `value=1` 改为 `value=-1`。

响应示例（**`[实测]` 2026-12-07**）：`value=-1` 连续执行同样 toggle：第 1 次 `{ "data": { "0": "你对这个帖子表示反对", "1": -1, "2": 8 }, "time": <ts> }`，第 2 次 `{ "data": { "0": "你取消了对这个帖子的反对", "1": 1, "2": 18 }, "time": <ts> }`——取消时 `data[1]` 回正。机制、规则同 #9（不能对自己帖子操作）。

---

## 11. `vote` — 投票

- Kotlin：`@POST(nuke.php)` 静态 query `__lib=vote`、`__act=vote`；`tid`、`voteid: List<Int>` 用 `@Join`；`TopicReadApi.kt:188-198`。
- 官方 JS：`__API.vote(tid, y.join(','))` 生成 `{__lib:'vote',__act:'vote',tid,voteid,raw:3}`，随后 `doRequest`；`common.js:260-263`、`read.js:2738`。
- 结论：路径、方法、参数名和多值逗号拼接 `[权威]`；Kotlin 的 query 位置为 `[次要]` 差异。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | Kotlin: query；官方: body | `vote` | — | 模块 | `[权威]` `common.js:262`；`[次要]` `QS.kt:40` | 已确认 |
| `__act` | string | 是 | Kotlin: query；官方: body | `vote` | — | 动作 | `[权威]` `common.js:262` | 已确认 |
| `tid` | integer / long | 是 | Kotlin: query；官方: body | 主题 ID | — | 投票所属主题 | `[权威]` `common.js:262` | 静态推导 |
| `voteid` | string / list | 是 | Kotlin: query（`@Join`）；官方: body | 多个选项 ID 以逗号连接 | — | 官方 `y.join(',')` | `[权威]` `read.js:2732,2738`；`[次要]` `TopicReadApi.kt:197` | 已确认拼接方式 |
| `raw` | integer | 否 | body（官方） | `3` | — | 官方输出控制 | `[权威]` `common.js:262` | 等价性待确认 |

请求示例（按官方 JS 形态，静态推导）：

```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__lib=vote' \
  --data-urlencode '__act=vote' \
  --data-urlencode 'tid=<TID>' \
  --data-urlencode 'voteid=<VOTE_ID_1>,<VOTE_ID_2>' \
  --data-urlencode 'raw=3' \
  --data-urlencode '__inchst=UTF8' \
  'https://bbs.nga.cn/nuke.php'
```

响应示例（**`[实测]` 2026-12-08，9.14 节：成功**；`read.js:2744` 读取 `x.data[0]`）：

```text
{ "data": [ "操作成功 用力刷新查看结果" ], "time": <unix_seconds> }
```

`[实测]` 要点：①投票后主题 `vote` 字段统计段更新为 `_optid~人数,总投注额,1`（如 `1,0,1`=1 票）；②**改票**：间隔数秒立即改投另一选项返回 `"操作过快 请稍后重试"`（频率限制形态，非改票禁止，真实改票语义未验证）；③投票数据结构：主题 `vote` 字段为 `~` 分隔键值流 `选项id~选项文本~…~max_select~n~end~时间戳~type~0|1|2~min~..~max~..~done~胜出id~_选项统计…`（投注型 `type~1` 含 `min/max` 投注额上下限）。

**读取位置（`[权威]` 官方 JS + 快照回放，2026-12-10）**：`vote` 字符串同时出现在 `__T.post_misc_var.vote` 与主楼 `__R[0].vote`（**page 级都会下发**，任意页都能渲染投票块）；HTML 降级形态对应 `commonui.postArg.setDefault(...)` 的第 9 个实参（下标 8）。键义与分组规则见 `00-conventions.md` §9.44；`done` 是**逗号分隔的胜出 id 列表**（Kotlin 只按单值解析）。

**投注提交形态（`[权威]` 官方 JS `read.js:2712-2738`）**：与投票同一接口，`voteid` 为 **`选项id,投注额` 成对**（`submit` 对 `type==1` 先 push `name` 再 push `value`），如 `214988,500,214989,800`；金额须落在 `min~max` 铜币内，项数受 `max_select` 限制。

**客户端实现（web-vite `api/topicRead.ts` `submitVote`）**：`__output=11` 取纯 JSON（同 agree，`raw=3` 不带 `__output` 会回 HTML 框架页）；**响应不回传统计**，投完须重读主题刷新。结算 `voteSettle` 仅「已截止 + admincheck」可用，客户端不提供入口。

**Kotlin/Android 落地（2026-12-14，5.10）**：`NGA-WEB-API/kotlin/.../model/Vote.kt` 新增 `VoteParser` / `VoteData` / `VoteOption`，`TopicPage.vote` 已接入：
- JSON 通道取 `__T.post_misc_var.vote`，**兜底**主楼 `__R[0].vote`（同一份字符串，page 级都会下发）；
- HTML 降级通道取 `commonui.postArg.setDefault(...)` 的**第 9 个实参（下标 8）**；
- `done` 按**逗号分隔的胜出 id 列表**解析（旧 Kotlin 实现只按单值，已按列表处理）；
- 分组标记按**官方口径**：选项文本**以 `===` 开头**（`substr(0,3)`，前缀非全等），且只有 `tid > 38056407` 才切组；老主题里该标记项是**普通选项**（详见 `00-conventions.md` §9.44 第 7 条）；
- 结算（`voteSettle`）是版务能力，客户端不提供入口，仅在 `done` 时展示胜出项。

错误：`doRequestIfErr`，`read.js:2740`。

---

## 12. `editHistory` — 查询回复编辑历史列表

- Kotlin：`@GET(nuke.php)`，`__output=8`、`__lib=edit_history`、`__act=edit_history`，`tid` 必填、`pid`/`page` 可选；`TopicReadApi.kt:207-219`。
- 官方 JS：`__NUKE.doRequest({u:{u:__API._base,a:{__lib:'edit_history',__act:'edit_history',__output:3,tid,pid,page}}})`；`read.js:3135-3136`。`doRequest` 传对象即 POST；`lib.js:1099,1192-1231`。
- **差异**：官方为 POST + `__output=3`；Kotlin 为 GET + `__output=8`。路径组合参数名 `[权威]`，方法与输出值冲突已登记。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | Kotlin: query；官方: body | `edit_history` | — | 模块 | `[权威]` `read.js:3136`；`[次要]` `QS.kt:41` | 已确认 |
| `__act` | string | 是 | Kotlin: query；官方: body | `edit_history` | — | 动作 | `[权威]` `read.js:3136` | 已确认 |
| `tid` | integer / long | 是 | Kotlin: query；官方: body | 主题 ID | — | — | `[权威]` `read.js:3136` | 静态推导 |
| `pid` | integer / long | 否 | Kotlin: query；官方: body | 回复 ID；主楼留空或 0 | — | Kotlin 注释 | `[权威]` `read.js:3136`；`[次要]` `TopicReadApi.kt:217` | 待确认 |
| `page` | integer | 否 | Kotlin: query；官方: body | 页码，官方从 1 递增 | 页 | 官方“下一页”调用 `pg+1` | `[权威]` `read.js:3136,3150` | 已确认 |
| `__output` | string | 是（官方） | body（官方） / query（Kotlin） | 官方 `3`；Kotlin `8` | — | 两者不同 | `[权威]` `read.js:3136`；`[次要]` `TopicReadApi.kt:210` | 冲突待确认 |

请求示例（按官方 JS 形态，静态推导）：

```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode '__lib=edit_history' \
  --data-urlencode '__act=edit_history' \
  --data-urlencode '__output=3' \
  --data-urlencode 'tid=<TID>' \
  --data-urlencode 'pid=<PID>' \
  --data-urlencode 'page=<PAGE>' \
  --data-urlencode '__inchst=UTF8' \
  'https://bbs.nga.cn/nuke.php'
```

响应示例（**`[实测]` 2026-12-07：成功（查自己主题）与权限拦截（查他人主题）两种形态**）：
- **成功形态**（当前账号查自己主楼 `tid=<自己的主题>&pid=0`，GET 与 POST 均返回相同数据）：

```text
{
  "data": {
    "0": {                                  // Kotlin SingleData 包装键
      "0": { "0": <BACKUP_ID>, "1": <unix_seconds>, "2": "./read.php?tid=<TID>&pid=0&view_edit_bakup=<BACKUP_ID>" },
      "1": { "0": ..., "1": ..., "2": ... },
      ...
    }
  },
  "encode": "gbk" | 无,
  "time": <unix_seconds>
}
```

  - `data["0"]` 下的数字键对象与静态推导（`EditHistory.kt:12-31` 数字键别名 `0=BACKUP_ID、1=时间戳、2=版本 URL`）**完全吻合**；`__output=3`（POST）与 `__output=8`（GET）数据相同，仅信封不同（script 包裹 vs 裸 JSON）。
- **权限拦截形态**（查无权限主题，如 `tid=37938704`）：`{"error":{"0":"权限不够"},"time":...}`——**编辑历史仅作者本人/版主可查**（自己主题、自己回复均可查）。
- **无备份形态**（查无编辑历史的回复）：`{"data":{"0":{}}}`——`data["0"]` 为空对象。
- **`[实测]` 观察（2026-12-07，两轮）**：备份产生条件为「距发布/上次编辑超过约 5 分钟」——发布后 43 秒的编辑无备份（0/45 秒复查均空），发布 10 分钟后的编辑**即时产生备份**；备份内容为**编辑前版本**，正文前缀 `[beforeeditby]<uid>`；`alterinfo` 形如 `[E<unix_seconds> 0 0]\t` 记录编辑时刻（含未转义制表符）。精确阈值未测。

---

## 13. 快速浏览主题/回复（`lite=js`）`[权威]`（Kotlin 已接入：`TopicReadApi.readTopicLite`）

- 官方 JS：`ubbcode.fastViewPost` 用 `__NUKE.doRequest({u:'/read.php?lite=js&tid='+tid+'&pid='+(pid?pid:0)+(opt?'&opt='+opt:'')})`；`bbscode.js:3211-3217`。字符串 URL 走 GET 风格脚本加载（`lib.js:1184-1189`）。
- Kotlin `TopicReadApi.kt` 无 `lite` 参数对应方法。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `lite` | string | 是 | query | `js` | — | 轻量 JS 输出 | `[权威]` `bbscode.js:3213` | 已确认 |
| `tid` | integer / long | 是（官方拼接） | query | 主题 ID | — | 官方总拼接该值 | `[权威]` `bbscode.js:3213` | 静态推导 |
| `pid` | integer / long | 是（官方拼接） | query | 回复 ID；官方无值时拼 `0` | — | 用于定位回复 | `[权威]` `bbscode.js:3213` | 已确认 |
| `opt` | integer | 否 | query | 调用方 bit 标志；示例由 `((more?16:0)|(pid?0:2))` 生成 | — | 控制浏览模式 | `[权威]` `bbscode.js:3206,3213` | 枚举含义待确认 |
| `__output` | — | — | — | 官方未传 | — | 不默认补 `11` | `[权威]` `bbscode.js:3213` | 已确认未传 |

请求示例（静态推导）：

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  'https://bbs.nga.cn/read.php?lite=js&tid=<TID>&pid=<PID>&opt=<OPT>&__inchst=UTF8'
```

响应示例（**`[实测]` 2026-12-07**）：`lite=js&tid=<TID>&pid=0` 返回 200（Content-Type `text/javascript; charset=GBK`），响应体为 `window.script_muti_get_var_store={...}` 包裹的 JSON（D2 形态），`data` 结构与 `__output=8` 完全一致（含 `__R`/`__U`/`__T`/`__R__ROWS=20` 等）——`lite=js` 与 `__output=8` 输出结构等价、信封不同（script 包裹）。`opt` 参数未复测。

错误：`doRequestIfErr`，`bbscode.js:3215`。

> **Kotlin 实现**（2026-12-15，只读）：`TopicReadApi.readTopicLite(tid, pid = 0, opt = null, page = null): TopicPage`。
> 请求不带 `__output`，`pid` 恒拼（缺省 `0`，对齐官方 `pid?pid:0`），解码 `UTF8_STRICT_THEN_GB18030`；
> 剥壳走 core 已有的 `LooseJson.stripWrapper` / `normalize`（`window.script_muti_get_var_store=` 前缀），
> 之后与 `__output=8` **共用同一套 `parsePageData`**，所以 `__R`/`__U`/`__T`/`__ROWS`/`__F.custom_level` 产物完全一致。
> 差异：lite 通道**不重试、不降级 HTML**，解不开直接 `ParseError`（快速浏览是一次性旁路查询，不需要重试兜底）。
> 纯函数 `parseLitePayload(raw): JsonObject` 可单独测（空响应 / 无前缀 / 包裹后非对象 三种失败）。

---

## 14. 举报理由预定义 `[权威]`（Kotlin 无对应方法）

- 官方 JS：`doRequest2('u', __API._base+'__lib=log_post&__act=get_report_predef&fid=...&stid=...', '__output', 3)`；`common.js:7107-7117`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `log_post` | — | 模块 | `[权威]` `common.js:7115` | 已确认 |
| `__act` | string | 是 | query | `get_report_predef` | — | 动作 | `[权威]` `common.js:7115` | 已确认 |
| `fid` | integer / long | 是（官方拼接） | query | 版面 ID；官方 `fid|0` | — | 无值时为 `0` | `[权威]` `common.js:7115` | 静态推导 |
| `stid` | integer / long | 是（官方拼接） | query | 合集 ID；官方 `stid|0` | — | 无值时为 `0` | `[权威]` `common.js:7115` | 静态推导 |
| `__output` | string | 是 | query/POST 参数 | `3` | — | `doRequest2` 的 `u` 之后参数进 POST 参数对象 | `[权威]` `common.js:7116`、`common.js:46-68` | 已确认 |

请求示例（官方 JS 形态，静态推导）：

```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  --data-urlencode '__output=3' \
  --data-urlencode '__inchst=UTF8' \
  'https://bbs.nga.cn/nuke.php?__lib=log_post&__act=get_report_predef&fid=<FID>&stid=<STID>'
```

响应示例（**`[实测]` 2026-12-07：成功**）：`fid=<FID>&stid=0` + body `__output=3` 返回 script 包裹 JSON，`data` 为对象（键 `"0"`）：

```text
{
  "data": { "0": { "common": "不友善的发言\t政治敏感内容\t违规广告\t无关/无意义的内容\t敏感/不合适的内容\t误导性的标题/内容\t未证实的内容" } },
  "time": <unix_seconds>
}
```

静态推导的「`data[0]` 键=分类名、值为制表符分隔理由」得到确认（默认分类名 `common`）；分类全集与 `stid` 非 0 时的行为未复测。注意理由串中的制表符是**字面分隔符**，属于业务数据而非 D3 的转义问题。

---

## 15. 推荐此帖给工作人员 `[权威]`（Kotlin 无对应方法）

- 官方 JS：`__API._base+'__lib=log_post&__act=recommend'`，POST 字段 `{tid,pid,raw:3}`；`common.js:7129-7133`。
- **实测受限（2026-12-08，9.14 节补充）**：bot 普通账号返回 `{"error":{"0":"权限不够 你需要至少20威望并且可以在版面发布评论或是版面的版主"}}`；**版主（Old God 组）在 fid=650 同样被拒**——错误提示含版面级条件（"可以在版面发布评论**或**是版面的版主"），为**版面级权限**而非全站威望单项门槛；带 `pid` 与不带 `pid` 结果一致。成功响应结构仍未验证。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `log_post` | — | 模块 | `[权威]` `common.js:7131` | 已确认 |
| `__act` | string | 是 | query | `recommend` | — | 动作 | `[权威]` `common.js:7131` | 已确认 |
| `tid` | integer / long | 是 | body | 主题 ID | — | — | `[权威]` `common.js:7132` | 静态推导 |
| `pid` | integer / long | 是 | body | 回复 ID | — | 官方直接传调用处 `pid` | `[权威]` `common.js:7132` | 主楼取值待确认 |
| `raw` | integer | 否 | body | `3` | — | 官方输出控制 | `[权威]` `common.js:7132` | 等价性待确认 |

请求示例（静态推导）：

```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  --data-urlencode 'tid=<TID>' \
  --data-urlencode 'pid=<PID>' \
  --data-urlencode 'raw=3' \
  --data-urlencode '__inchst=UTF8' \
  'https://bbs.nga.cn/nuke.php?__lib=log_post&__act=recommend'
```

响应示例（**静态推导，非实测**）：

```text
{
  "data": [ "<提示文本>" ],
  "time": <unix_seconds>
}
```

错误：官方调用未显式写 `doRequestIfErr`，按 0.1 节默认回调处理（`lib.js:1131-1153`）。

---

## 16. 投票结算 `[权威]`（Kotlin 无对应方法）

- 官方 JS：`__API.voteSettle(tid, y.join(','))` 生成 `{__lib:'vote',__act:'settle',tid,winid:y.join(','),raw:3}`；`common.js:265-268`、`read.js:2692`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | body | `vote` | — | 模块 | `[权威]` `common.js:266` | 已确认 |
| `__act` | string | 是 | body | `settle` | — | 动作 | `[权威]` `common.js:266` | 已确认 |
| `tid` | integer / long | 是 | body | 主题 ID | — | — | `[权威]` `common.js:266` | 静态推导 |
| `winid` | string / list | 是 | body | 胜出选项 ID，逗号连接 | — | 官方 `y.join(',')` | `[权威]` `read.js:2685-2692` | 已确认拼接方式 |
| `raw` | integer | 否 | body | `3` | — | 官方输出控制 | `[权威]` `common.js:266` | 等价性待确认 |

请求示例（静态推导）：

```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  --data-urlencode '__lib=vote' \
  --data-urlencode '__act=settle' \
  --data-urlencode 'tid=<TID>' \
  --data-urlencode 'winid=<WIN_ID_1>,<WIN_ID_2>' \
  --data-urlencode 'raw=3' \
  --data-urlencode '__inchst=UTF8' \
  'https://bbs.nga.cn/nuke.php'
```

响应示例（**`[实测]` 2026-12-08，9.14 节：受限**；`read.js:2698` 读取 `x.data[0]`）：

```text
{ "data": { "0": "权限不够" }, "time": <unix_seconds> }
```

`[实测]` 要点：版主（Old God 组）对自建投票帖（自建版面与公开版面）结算均返回 `"权限不够"`。**官方 JS 结算按钮显示条件**（`read.js:2670`）：`!atv（投票已截止）&& __GP.admincheck（管理认证标志）&& !x.done`——**双门槛**：需管理认证身份 + 投票截止后方可结算；进行中投票不可提前结算。

错误：`doRequestIfErr`，`read.js:2694`。

---

## 17. 只看匿名楼层 `pid + opt=512` `[实测]`（Kotlin 已接入：`TopicReadApi.readTopic(anonymPid=)`）

- 官方 JS：楼层操作菜单 23「只看作者」在**匿名楼**（`a.type & 262144`）把链接换成
  `/read.php?tid=<TID>&pid=<PID>&opt=512`；`read.js:3094-3107`。`opt` 的 512 位即 bbscode.js 的
  「允许内嵌富媒体」位，本接口借它区分「只读匿名」视图。
- 客户端：`NGA-WEB-VITE` 楼层「用户」下拉的「只看(匿名)」，对应 query `anonym=<pid>`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 说明 | 来源 |
|---|---|---|---|---|---|---|
| `tid` | integer | 是 | query | 主题 id | — | `read.js:3106` |
| `pid` | integer | 是 | query | 匿名楼回复 id | 作为「哪个匿名身份」的定位锚 | `read.js:3106` |
| `opt` | integer | 是 | query | `512` | 只读匿名标记位 | `read.js:3106` |
| `page` | integer / `e` | 否 | query | 页码 | 与普通读帖一致 | 通用 |

`[实测]` 2026-12-10 / 2026-12-11（`__output=8`，带登录 Cookie，经转发端点）：

```text
read.php?tid=47523310&pid=890632744&opt=512&page=1
→ __ROWS=4、__R__ROWS=1、__R 1 条：authorid=-1、lou=3

read.php?tid=37938704&pid=890503131&opt=512&page=1
→ __ROWS=163、__R__ROWS=19、__R 19 条：authorid=-1..-19、lou=[0..17,19]（18 为不可见槽位）
page=2 → __ROWS=163、__R__ROWS=20、lou=[20..39]、authorid=-1..-20
```

要点：

1. **`pid` 是进入「只看匿名」视图的锚点，不是按匿名身份过滤**：服务端返回**该主题内全部匿名楼层**，
   按 `__R__ROWS_PAGE` 分页。早期 `tid=48073226&pid=890415477` 只看到 1 条，是因该主题当时只有一个
   匿名楼（`__R__ROWS=1`），并非接口只回单条；早期记录「`__ROWS=1`=单条回复」实为把全帖楼层总数误当成
   筛选行数，已更正。
2. **`__ROWS` = 当前筛选视图的总行数，`__R__ROWS` = 本页可见行数**。`tid=37938704`：无筛选
   `__ROWS=226224`、`authorid=61051965` → `669`、`authorid=60328966` → `1273`、
   `authorid=64830256` → `22`、`pid+opt=512` → `163`；`__T.replies=226223` 三视图不变。
   `tid=47523310` 三视图 `__ROWS` 均为 4（该主题恰好相等），`__R__ROWS` 分别为 4 / 3 / 1。
   此前「恒为全帖楼层总数」的结论据小主题得出，已被 `37938704` 推翻；详见 `00-conventions.md` §9.47。
3. **筛选视图的 `lou` 保留全帖绝对楼层号，不按筛选结果重新编号**：`tid=47523310` 只看作者
   `lou=[0,1,2]`、只看匿名 `lou=[3]`；`tid=37938704` 只看匿名跨页连续到 39。客户端比较楼层集合时
   直接用 `lou`，不要换算成页内下标。
4. 仅传 `opt=512`（不带 `pid`）→ `__ROWS` 缺失、`__R` 为空，该参数必须与 `pid` 组合。
5. `authorid=-1` 不能筛出匿名楼（返回整页正常楼层），匿名只能靠 `pid` 进入该视图。
6. **`[实测]` 2026-12-11 HTML 降级下 `__ROWS` 的还原要按视图形态分两种**（`__output=8` 固定字节截断时客户端降级到无 `__output` 的 HTML 页，该页无 `__ROWS` 变量）：
   - **多页视图**（HTML 有 `__PAGE = {0:url,1:总页数,2:当前页,3:每页行数}`）：`__ROWS = (总页数-1)×每页行数 + 末页可见行数`。`pid+opt=512` 视图实测总页数 9、每页 20、末页 4 → 164，与 JSON `__ROWS=164` 一致（`__CURRENT_PAGE_POSTS` 是本页行数，不是总数）。
   - **单页主题**（HTML 无 `__PAGE`）：`__ROWS` 是全帖楼层数 = `commonui.postArg.setDefault(...)` 第 11 项（全帖回复数）+ 1。`tid=47523310` 三视图该值均为 3 → `__ROWS=4`，与 JSON 一致。此时**不能套末页公式**（会退化为筛后可见行数：作者 3、匿名 1，导致两侧误判不等）。详见 `00-conventions.md` §9.47 第 5 条。
7. 匿名楼在 `__U` 中的键为负 uid，每个匿名身份一个桶（实测 `-1`、`-2`…），其 `username` 为
   `#anony_<hex>`，客户端换算成中文匿名名。
   **换算取位规则**（与 `ts-nga-local/src/network/utils/AnonymousUtils.ts` 一致）：指针从前缀末尾下标（`#anony_` 长度 7 → 下标 6 的 `_`）起步，共 6 位、每位指针前进 2；**第 1、4 位只取 1 个 hex 字符**查天干地支表（`甲乙丙丁…戌亥`，21 字），**第 2、3、5、6 位取 2 个 hex 字符**查姓氏表（255 字）。实测锚点：`#anony_d336230eb421f412160655e58c448a62` → `卯卢莫甲沙夏`（`fid=-7` 的 `tid=48071901`，列表 `__T.author` 与详情 `__U` 得到同一个名字）。常见错误：把指针当递增不漏，或第 1/4 位也取 2 字符（会得到 `卢莫辰沙夏` 之类的错名）。

错误：同 §5（`error.0` 官方文案）。

> **Kotlin 接入口**（2026-12-15）：`TopicReadApi.readTopic(tid, page, authorId, anonymPid)`，仅 `anonymPid > 0` 时拼 `pid`+`opt=512`；`authorId` 与 `anonymPid` 互斥，同时给会被服务端按 `authorid` 处理，故调用侧必须把 `authorId` 置 null（App 的 `TopicReadFilter.ANON` 与 `cacheAuthorId=0` 已如此约定）。

---

## 待确认项

> 2026-12-07 只读实测后更新：原 11 条中第 2、6、8 条已解决，第 1/4/5/9/10 条有部分实测证据，第 11 条已覆盖（只读部分）。

1. `raw=3` 与 `__output=3` / Kotlin 默认 `__output=11` 是否等价。`[实测]` 间接证据：`get_report_predef` 用 `__output=3` 成功返回 script 包裹形态；`lite=js` 与 `__output=8` 结构等价、信封不同。`raw=3` 本身未单独实测。
2. ~~`HTML_MODE` 是否是服务端参数~~。**已实测解决**：服务端忽略该参数（带与不带的响应字节数一致），确认为 Kotlin 客户端标记。
3. `read.php` 上 `__output=8` 是否为官方契约。`[实测]` `__output=8` 有效（返回 JSON 形态，Content-Type 标为 `text/javascript`）；"官方契约"仍指官方 JS 未显式使用，Kotlin 形态可用。
4. Kotlin 对 `report`/`agree`/`disagree`/`vote`/`editHistory` 使用 `@Query`，而官方 JS 把多数业务字段放进 POST body；服务端是否同时接受两种位置未验证。**`[实测]` `editHistory` GET query 与 POST body 返回完全相同数据；`agree`/`disagree` 官方 body 形态实测可用**；其余未测。
5. `editHistory` 官方为 POST、Kotlin 为 GET；**已实测解决**：GET 与 POST 返回数据完全相同，可互换。
6. ~~`page='e'`（最新一页）仅见 Kotlin 注释~~。**已实测解决**：`page=e` 返回最后一页（`__PAGE` 为实际末页页码）。
7. `readHistory` 查询主楼时 `tid`/`pid` 的确切必填组合。**已实测（部分解决）**：`tid`+`pid=0`（主楼）+ `view_edit_bakup` 组合有效；仅 `tid` 或仅 `pid` 的组合未测。
8. ~~`toReply` 是否必须同时传 `tid`~~。**已实测（部分解决）**：`tid`+`pid`+`to=1` 返回 302 + `Location`（`page=<目标页>#pid<PID>Anchor`）；仅 `pid`+`to` 的写法未复测。
9. `readReply`/`readTopic` 的 `pid=0`、主楼语义及 `opt` bit 取值含义。`[实测]` 主楼 `pid=0` 出现在 `__R` 中确认；`opt` 未复测。
10. 官方-only 接口 #13–#16 的完整响应字段、权限分支与错误形态。`[实测]` #13 `lite=js`、#14 `get_report_predef`、**#9/#10 赞踩 toggle** 已实测；`vote` 响应 `data[2]` 的语义（观察值 4/17/8/18，疑似冷却/状态值）仍待确认；#11/#15/#16 为写操作未测。
11. ~~本文未做网络请求~~。**`[实测]` 2026-12-07 已覆盖 #1/#2/#3/#5/#6/#7/#9/#10/#12/#13/#14；#8/#11/#15/#16 写操作保持未实测**。

---

## 13. 2026-12-14 实测补充（Android 客户端直连，游客）

样本：`tid=47389174&page=1&__output=8`（公开主题，游客即可读）。要点：

1. **游客可读公开主题**：HTTP 200，16 楼齐全，`__T__ROWS`/`__ROWS=16`、`__PAGE=1`（数字）。
2. **`__U` 有非数字键**：除 uid 外还有 `__GROUPS` / `__MEDALS` / `__REPUTATIONS`，遍历时要 `key.toLongOrNull() ?: skip`，否则整表解析失败。
3. **`__T.quote_to` 可能是空串 `""`**、`__U.mute_time` 是 `""`、`__T.jdata` 是**字符串**。数字字段收到 `""` 会让整行 decode 抛 `Failed to parse literal ... as a long`，解析前把 `:""` 归一成 `:null`（见 §9.51 第 7 条）。
4. **`postdate` 可能是本地时间串**：某层楼 `"2026-08-17 16:26"`，同条带 `postdatetimestamp: 1786955209`。客户端按「数字优先 → `yyyy-MM-dd HH:mm[:ss]` @Asia/Shanghai → 0」，并以 `postdatetimestamp` 为准。
5. **楼层体量**：主楼 `content` 1895 字符，换行是 `<br/>`；`__R` 是数字键对象，按插入顺序取值。
---

## 14. 2026-12-14 实测补充：`__output=8` **不是 UTF-8**

Android 客户端按 `thread.php` 的经验用 UTF-8 解码正文，结果整页标题和楼层全是 `\uFFFD`（实测一页 2542 个替换字符），**这是本节最重要的一条**：

1. **响应头**：`Content-Type: text/javascript; charset=GBK`。不是 `text/json`，charset 是 **GBK**。
2. **带不带 `__inchst=UTF8` 结果完全一样**：两次抓取字节长度都是 17205、替换字符都是 2542 —— 也就是说 `__inchst=UTF8` 对 `read.php` **不生效**，`thread.php` / `forum.php` 那套「`__inchst` 让服务端转 UTF-8」在这里不成立。
3. **正确的解码档位**：UTF-8 严格优先、失败回退 GB18030（与屏蔽配置读侧同档）。纯 UTF-8 会静默出替换字符，纯 GB18030 又会在服务端哪天真给 UTF-8 时出乱码。
4. **样本文件的陷阱**：`kotlin/src/test/resources/nga/read-47389174-p1.json` 是**抓下来后转成 UTF-8 存的**，所以回归测试一直绿，掩盖了真实响应是 GBK 这件事。以后存样本要么存原始字节，要么在断言里注明已转码。

同一轮顺带确认（正文渲染相关，非接口契约）：楼层正文里的换行是 `<br/>`；图片是 `[img]./mon_202612/…jpg[/img]`（相对路径，要走附件基址）；表情是 `[s:a2:干杯]` 这种「分类字母+序号」形式，不是纯数字；正文里还会出现**双层转义**的 HTML 实体 `&amp;#160;`（原文应是 `&#160;`）。

**落点**：`TopicReadApi.readTopic` 改用 `DecodeMode.UTF8_STRICT_THEN_GB18030`，并补一条按 GBK 编码响应体的回归用例。
---

## 15. 2026-12-14 实测补充：信封可以没有 `error`，且 `__F.custom_level` 是「字符串里的裸键字面量」

针对「客户端报解析失败、curl 直连却是合法 JSON」的排查结论（细节见 `00-conventions.md` §9.54）：

1. **信封缺 `error` 是合法形态**：`tid=35183539&page=1&__output=8` 的顶层是 `{"data":{…},"encode":"GBK","time":1797226288}`，没有 `error` 字段。缺 `error` 一律按成功、`code=0`。
2. **`__F.custom_level` 是字符串**，内容形如 `[{r:100,n:"临时盒饭"},{r:500,n:"跑龙套"},…]`（军衔档位）。它不是 JSON 子结构，**不要二次解析**；同时「宽松 JSON」补裸键引号时必须跳过字符串内部，否则会把合法响应改成非法。
3. **同贴正文里的表情是原生 emoji**（`U+1F44D`），不是 `[s:a2:…]`：一条贴内两种形态都可能出现。
4. **回归样本**：`kotlin/src/test/resources/nga/read-35183539-p1.json`（UTF-8 转码），用例 `TopicReadRealResponseTest."真实响应 无error字段的data信封可解析"`。

---

## 18. 2026-12-14 实测补充：`__U` 的三张字典表、`__F.custom_level` 与 `buffs`

Android 客户端做「楼层信息区对齐旧 App」时把这三张表和 buff 全部接上了，结构和口径记录在此（实现：`TopicReadApi.parseGroups/parseMedals/parseReputationKind/parseCustomLevels`，模型 `TopicUserMeta`）。

### 18.1 `__U` 里混着三张字典表

`__U` 不是纯 `uid → 用户` 映射，还混着三个以 `__` 开头的键。遍历用户时必须 `key.toLongOrNull() ?: skip`，但**不要丢掉它们**——楼层要显示的组名/徽章/声望全在这三张表里，`read.php` 不会另开字段：

| 键 | 形态 | 取值 |
|---|---|---|
| `__GROUPS` | `{"42":{"0":"警告等级1","1":98528,"2":42}, …}` | 键是 memberid；`[0]`=组名、`[1]`=权限 bit、`[2]`=memberid |
| `__MEDALS` | `{"260":{"0":"260.gif","1":"一周年","2":"连续签到一年","3":260}, …}` | 键是徽章子类型 id；`[0]`=图标文件名、`[1]`=名称、`[2]`=描述、`[3]`=id |
| `__REPUTATIONS` | `{"75":{"63919389":-600,"0":"圈内人", …}}` | **第一个键就是本版声望种类 id**；该对象里 `"0"` 是种类名，其余键是 `uid → 数值` |

用户侧的对应字段：`__U[uid].memberid` 查 `__GROUPS`；`__U[uid].medal` 是**逗号分隔的徽章子类型 id**（`"423,260"`，空串或 `"0"` 表示没有）；`__U[uid].reputation` 是 **`种类id_值` 逗号串**（`"61_0,157_30,-7_-525,75_-600"`，负数种类 id 也存在）。

**两条路都有声望值**：`__U[uid].reputation` 串里带全部种类，`__REPUTATIONS[kind][uid]` 也能直接读。实测两者偶尔不同步，客户端先用串、缺了再查表兜底（`TopicPage.reputationOf`）。

### 18.2 `__F.custom_level`：字符串里的裸键数组，升序

`__F.custom_level` 是**字符串**，内容 `[{r:100,n:"临时盒饭"},{r:500,n:"跑龙套"},…,{r:21000,n:"大独裁者"}]`：

1. 解析要 `LooseJson.quoteBareKeys`（`r`/`n` 是裸键），**不能整串正则补引号**（会破坏字符串内部，见 §15 第 2 条）；
2. 存储是 **rank 升序**，展示要**降序**后再「从高往低找第一个 `value >= rank`」；
3. 够不到最低档（例如声望 0 而最低档 rank=100）时**不给等级名**，只显示数值——web-vite `levelNameOf` 同款，不要兜底成最低档名。

### 18.3 `__U[uid].buffs`：按 bid 分组，记录两种下标形态

`buffs` 是**按 bid 分组**的对象（`{"131":{"0":{…}}}`，组内还是「下标 → 记录」）；`ucp get` 的 `buffs` 则是扁平行表（`{"0":{…}}`）。单条紧凑记录有两种下标含义，靠「有没有下标 `6`」区分：

- form B（有 `6`）：`0=id, 1=bid, 2=from, 3=to, 4=start, 5=end, 6=v0, 7=v1, 8=name, 9=extra`
- form A（无 `6`）：`0=from, 1=end, 2=bid, 3=v0, 4=v1, 5=id`

归一规则：先丢 `end < now` 的过期记录，同 bid 取 **`id` 最大**者（`id` 是服务端分配序号，**与施加顺序无关**）。语义：`bid=131` 换脸（`v0` 是官方 `__AVATAR_LIST` 键，命中换成 `img4.nga.cn/ngabbs/face/<file>`，其中 4 项还带正文小尾巴 `append`：「咩」「咕」「poi」「待机中」）；`bid=111` 隐藏头像（优先级高于 131，但**小尾巴照旧追加**）；`bid=120` 头像特效不还原动效。

### 18.4 徽章图标的**直连**域名

web-vite 用 `img4.nga.178.com/ngabbs/medal/<file>`，那是走站内 nginx 代理（后端仍是 `img4.nga.cn`），域名写法无所谓。客户端直连实测（2026-12-14）：

| 地址 | 结果 |
|---|---|
| `https://img4.nga.178.com/ngabbs/medal/260.gif` | 连接失败（curl `000`，178 图片域名全系失效） |
| `https://img4.nga.cn/ngabbs/medal/260.gif` | `200 image/gif` |
| `https://img4.nga.cn/ngabbs/face/a_sheep.png` | `200 image/png` |

所以徽章和换脸图都固定用 `img4.nga.cn`，不要再跟 web-vite 抄 `178`；正文附件另有一域（`img.nga.cn`），两者不可互换，节点分工与全套实测见 `00-conventions.md` §9.57。

**回归**：`TopicReadRealResponseTest` 新增 3 条（组/徽章字典、声望种类+两条取值路径、自定义等级降序与边界），API 用例 71 → 74；样本 `read-35183539-p1.json`（该样本三张表齐全，`__REPUTATIONS` 种类 75 =「圈内人」，`custom_level` 10 档）。

### 18.5 声望名与值的实测结构（2026-12-15）

> 实测环境：真机 serial `4f18fad9`，App `com.nga.next.debug`，登录账号 uid `10000001`（`__CU`：`group_bit=98528`、`admincheck=false`、`rvrc=18`）。只读 `GET read.php?tid=<tid>&__output=11`，带 Cookie 与 `User-Agent: NGA_WP_JW`、`Referer: https://bbs.nga.cn/`。PC 直连 `bbs.nga.cn` TLS 握手被重置，改走边缘节点 `124.225.186.221`（`curl --resolve bbs.nga.cn:443:<IP>`）取到响应。

**样本主题**：`tid=48108732`，`fid=-7`（网事杂谈），标题《[无聊水一个]为啥高山上的高人都仙风道骨的？》。

**真机 UI 取证**（`uiautomator dump` 落 `/sdcard/ui.xml` 后 `adb pull`，文本为 dump 原文）：

- 主楼：`pid=0`，楼层作者 `uid=1544801`（username `八云 紫`），postdate `2026-12-15 13:17`；资料行片段：
  - `学徒(39)`（`__GROUPS[39]` 组名）
  - `威望 0.2`（`rvrc=2`，`rvrc/10` 一位小数）
  - `用户the_great_sea(7)的声望 镜花水月(0)`（声望名 + 等级名(值)，当日由 `TopicReadScreen` 的 `${reputationName ?: "声望"} $reputationLabel` 渲染；**该格已于同日按用户要求整格移除**，见功能追踪表 7.1，客户端不再展示这一项）
- 1楼：`pid=890948646`，作者 `uid=66040506`（`Woody__chen`），postdate `2026-12-15 13:19`；响应 `__REPUTATIONS["-7"][66040506]=45`，落在等级 `镜花水月(45)`。

**接口侧原始片段**（`read.php?tid=48108732&__output=11`）：

`__U` 数字键：`1544801 / 66040506 / 36665885 / 60120441 / 65724410 / 66801990 / 21208174`，外加 `__GROUPS / __MEDALS / __REPUTATIONS`。

`__F`：

```json
"custom_level": "[{r:-21000,n:\"泡沫\"},{r:-501,n:\"蒸汽\"},{r:0,n:\"镜花水月\"},{r:100,n:\"清渠活水\"},{r:1000,n:\"小溪潺潺\"},{r:3000,n:\"江河滔滔\"},{r:5000,n:\"五湖四海\"},{r:10000,n:\"疑·小漩涡\"},{r:15000,n:\"真·大漩涡\"},{r:20000,n:\"四海八荒\"}]",
"name": "网事杂谈"
```

`__U.__REPUTATIONS`（完整骨架，本版只有一个 kind `-7`）：

```json
"-7": {
  "1544801": 0,
  "66040506": 45,
  "36665885": -15,
  "60120441": 15,
  "65724410": 0,
  "66801990": 0,
  "21208174": -310,
  "0": "用户the_great_sea(7)的声望"
}
```

对照作者字段（`rvrc` / `reputation` 串，`种类_值` 逗号串）：

| uid | username | memberid | rvrc | reputation 串 |
|---|---|---|---|---|
| 1544801 | 八云 紫 | 39 | 2 | `13_-300,16_-782,6_225,48_30,246_-200,68_926,82_15,128_2115,61_137,102_90,91_30,114_15` |
| 66040506 | Woody__chen | 39 | 11 | `157_1245,259_15,65_75,53_30,139_31,204_15,-7_45,94_-300` |
| 36665885 | Pr0t0n | 39 | 5 | `75_15,53_-300,134_45,25_-300,20_-300,152_-300,198_13,128_10,205_20,197_10,47_30,22_40,199_20,91_20,130_30,46_10,218_30,196_30,-7_-15,147_30,58_10,61_169,71_30` |
| 60120441 | 4日常 | 42 | -10 | `61_577,-7_15,75_-300` |
| 65724410 | 发帖的小马甲 | 39 | 10 | `61_0` |
| 66801990 | 黄金蜗牛壳 | 39 | 10 | `61_299` |
| 21208174 | 菲菲菲非常美丽的巨喵32587 | 43 | -68 | `246_595,-7_-310,9_30,16_-285,7_-300,134_60,78_30,157_150,61_43,130_170,65_-501,211_-240,94_-600,19_45,231_135,75_-300,139_31` |

注意：主楼作者 `1544801` 的 `reputation` 串里**没有** `-7` 项，`__REPUTATIONS["-7"][1544801]=0` 是靠兜底表补出来的（对应 §18.1「两条路」）。

**判断结论**：

1. **「用户…」开头这一截就是 kind 自定义声望名，不是客户端拼接**。本版 kind `-7` 的 `"0"` 由版面配置下发为字符串 `用户the_great_sea(7)的声望`（内嵌子标识 `the_great_sea(7)`）；客户端只在该声望名后追加 `等级名(值)`。本页 `__REPUTATIONS` 里除此之外没有第二个 kind 键。
2. **`***` 是服务端按视角/权限脱敏下发的占位，不是版面把声望文案本身写成 `***`**。本次登录态下，本版 7 个 uid 在 `__REPUTATIONS["-7"]` 下的值全部是普通整数（`0/45/-15/15/0/0/-310`），其它 kind 串内的值也都是整数，**未观察到任何 `***`**。未登录（guest）请求 `read.php?tid=48108732&__output=11` 被服务端拒绝（HTTP 403，`error: 1:未登录`，并带 fid `-7` 的权限说明链接），脱敏分支本次未能在真机复现。结合既有记录（§18.1：值可能为 `***`，登录权限/游客/被限制时服务端不给具体值），**`***` 表示服务端未下发具体值**；脱敏态的真实响应形态本次未取到，此处结论为结合契约记录与本次对照数据的推断。

**当前实现会显示成什么 / UI 建议**：

- 当前实现固定渲染「声望名 + 等级(值)」；一旦服务端把值脱敏成 `***`，楼层会把占位符号暴露出来，例如 `用户the_great_sea(7)的声望 镜花水月(***)`。
- 建议：解析时识别 `***` 等非数值占位；值不可用时**只显示声望名**（或显示「未公开」），等级标签一并省略，避免 `镜花水月(***)` 这类占位外泄；版面未配置声望名（`reputationName` 为空）时维持现有兜底「声望」。

**卡点与边界**：

- PC 直连 `bbs.nga.cn` TLS 握手被重置（行为管理设备），其余边缘 IP 握手也被 RST；仅 `124.225.186.221` 握手成功并返回 read.php 内容。
- guest 视角被 403 拦截，脱敏分支未复现；`***` 为服务端脱敏的判断缺少脱敏态响应快照佐证。
- 另一主题 `tid=48109189`（《画家李晨切土豆插画被质疑用 AI 创作》，作者 uid `67355180`）在该边缘节点返回被截断（JSON 未闭合），未采用其正文；其作者 `reputation` 串为 `-7_-300,16_15`。

### 19. 楼中楼 / 热评（`comment`、`hotreply`）（`[实测]` 2026-12-14，样本 `tid=35183539` p1）

1. **两处都是数字键对象，不是数组**：`"comment":{"0":{…},"1":{…},"2":{…}}`；`hotreply` 同构。类型上要当列表用，解析器必须兼容「对象 / 数组 / null」三形态（数组形态是历史写法，别写死成一种）。
2. **子项与楼层同构**，键集合：`pid/fid/tid/authorid/type(=1)/score/score_2/recommend/postdate/subject/alterinfo/content/lou/content_length/comment_to_id/from_client/postdatetimestamp`。
3. **`lou` 恒为 0**：楼中楼没有主题内楼层号，UI 不能拿它当「第几楼」显示，也不要拿它排序；排序用对象**键的数值**（字典序会把 `"10"` 排到 `"2"` 前面）。
4. **`comment_to_id`**：被回复的目标 `pid`，`-1` 表示直接回主楼/主题。楼中楼子项**不再嵌套**（子项自身没有 `comment`）。
5. **同层还有 `comment_id`**：`{"0":pid,"1":pid,…}` 是楼中楼 pid 列表，可当「有没有评论」的快速判据，但正文内容只在上面的 `comment` 里。
6. **正文照旧是 BBCode 原文**（`<br/>` 换行），常以 `[b]Reply to [tid=…]Topic[/tid] Post by [uid=…]…[/b]` 开头——渲染时按行内样式处理即可，不必当引用块。
7. **客户端实现**（`NGA-ANDROID-JPC`）：`TopicPost.comments` / `hotReplies` 用 `TopicPostListSerializer`（对象按键数值排序、单条解析失败只丢那一条），`commentToId` 单列；楼层底部默认折叠成「热评 N · 展开」「楼中楼 N · 展开」，展开后每行「用户名 + 时间 + 正文（`BbCodeLite`）」。
8. **缓存**：`TopicPage` 直接序列化，楼中楼跟着 `topic_read_cache` 一起进出（`TopicReadRealResponseTest` 有往返用例），老缓存缺字段走默认空列表，不会解析失败。
9. **HTML 降级形态**（`[实测]` 2026-12-21，`tid=37938704` p1、`tid=35183539` p1，GBK 无 `__output`）：热评在楼层表格内 `#hightlight_for_<lou>`（主楼 `hightlight_for_0`），楼中楼在 `#comment_for_<lou>`（主楼 `comment_for_0`），每个 `.comment_c` 内 `commonui.postArg.proc(...)` 按官方原始下标解析（字段位置见 §6）；实测 `tid=37938704` 3 条热评 `pid=748823801 / 719892281 / 759997606`、`score=102 / 114 / 76`、`type=262144 / 0 / 8192`，`tid=35183539` 主楼 3 条楼中楼 `pid=669208374 / 669208485 / 669329252`、`type=1`，正文与 JSON `hotreply` / `comment` 一致；HTML 评论 proc 不提供 `from_client` / `comment_to_id` / `reply_to`（`comment_to_id` 在客户端按 0 兜底，不显示“回复某楼”）。Kotlin `TopicHtmlParser` 已解析写入 `TopicPost.hotReplies` / `TopicPost.comments`。

## 20. 楼层操作记录与最后编辑（`alterinfo`）

`__R[n].alterinfo`（楼中楼子项同构，见 §19）是**用制表符/换行分隔的若干段**，每段形如 `[<类型><空格分隔的数据>]`；不带方括号的 `edit …` 是旧编辑记录，官方单独拼在前面、**不计入操作记录**（`[权威]` `read.js:1372-1384`）。分段格式与字段语义见 `00-conventions.md` §9.35（含实测样本 `[L6 0 0 300 20 不合适的内容]`、`[A-300 0 0 45684785 要点脸吧]`、`[U0 0 0 UB105]`）。

| 类型 | 格式 | 语义 | 来源 |
|---|---|---|---|
| `E` 编辑 | `[E<时间戳> <uid> <用户名>]` | 最后编辑；**不计入操作记录**，单独展示「修改于 …」；多次出现取最后一条 | `[次要]` Kotlin `EditRecord`；`[次要]` web-vite `parseAlterInfo` |
| `L` 处罚 | `[L<禁言天数> <版面fid> <金钱G> <扣除声望> <扣除威望×10> <理由>]` | fid=0 表示不限版面；金钱服务端单位 G（×10000 换算铜币）；声望/威望取负 | 同上 |
| `A` 评分 | `[A<声望±> <威望> <金钱G> <操作人uid> <理由>]` | 声望正负决定加分/扣分；**威望按原值**（不 ×10 换算，与 `L` 段不同）；`data[3]` 是操作人 uid | 同上 |
| `U` 取消处罚 | `[U<声望> <威望×10> <金钱> <备注>]` | 数值段口径各实现不一致，只展示备注；备注 `UM` 官方判「解除禁言」 | `[权威]` `read.js:1415-1416` |
| 其他 | `[X…]` | 未识别类型，保留原文 | — |

**撤销配对（LIFO）**：`U` 段不携带被撤销记录的标识（实测 `[U0 0 0 UB105]` 三个数值位都是 0），只能按出现顺序配对——每条 `U` 撤销它之前**最近一条尚未撤销**的处罚/负向扣分记录，一次只抵消一条。撤销后记录**仍展示**（官方记录只增不改），但不再参与楼层高亮。

**官方渲染的两处坑**（详见 `00-conventions.md` §9.35）：① 官方 `A` 段渲染的字段与服务端**错位**，不要照搬；② 官方 `L` 段把第 3 个数值位当「范围标志」拼前缀，与「金钱G」口径冲突，实测该位恒 0，暂按 Kotlin 语义记为金钱。

**客户端实现**（`NGA-ANDROID-JPC`）：契约层 `com.nga.webapi.model.AlterInfoParser`（纯函数；`AlterInfo` = `lastEdit` + `logs`；`penaltyLevelOf()` 给楼层高亮等级），UI 层 `ui/floor/AlterLogBlock.kt` 渲染在**楼中楼上方**（与官方/web-vite 同位），文案分段以「·」分隔。

**7.13 楼层高亮**（Android 端 `ui/floor/PenaltyHighlight.kt`）：等级 **2 = 本楼被处罚**（`L` 段，红色 `#D32F2F`）、**1 = 本楼被扣分**（`A` 段为负，橙色 `#D9822B`）、0 = 无；表现 = 整层淡色底（主色 7% 透明度）+ 左侧 **4dp 实心竖条** + 楼层头部徽标「本楼被处罚 / 本楼被扣分」（白字实心底色），与 web-vite 的 `.reply-item.penalty-2 / .penalty-1` 同构。**被 `U` 段撤销的记录不参与判定**，所以「处罚后撤销」的楼层自动取消高亮。主题级的「主题内被处罚」弱提示需要 `post_misc_var["16"]`（两种形态：数字 uid / 逗号分隔串），**本次未接入**。

---

## 21. 作者列的注册时间与签名

`__U[uid].regdate`（unix 秒）与 `__U[uid].signature`（BBCode 原文）都在 §18 的 `__U` 键全集里；**展示口径**（官方 `basic()` 的 admincheck 二选一、官方签名的折叠/高度上限、web-vite 的「不足 3 个月才显示」与「设置开关」）见 `00-conventions.md` §9.59。

**客户端实现**（`NGA-ANDROID-JPC`）：7.8 注册时长 = `ui/floor/RegisterDuration.kt` 的 `registerDurationText(regdate, now)`（纯函数，90 天阈值 / 「今天 · N 天 · N 个月」），渲染在作者列 IP 属地旁；7.9 签名 = `ui/floor/FloorSignature.kt`（虚线分隔 + `BbCodeLite` 渲染），显示与否由 `SettingsStore.showSignature`（MMKV，默认关）与设置页「显示作者签名」开关控制，改动**下次进入正文页生效**（页内不热切）。

---

## 22. 不可见楼层的槽位与占位（5.20）

审核中 / 审核不通过 / 隐藏 / 已删的楼层**整行不返回**，但 `lou` 槽位保留——实测与口径见 `00-conventions.md` §9.60（样本 `tid=48045991` 第 3 页：19 行、`lou` 40..59 缺 55、`__R__ROWS_PAGE=20`、`__ROWS=1706`）。客户端要按本页槽位区间 `[(page-1)*rowsPage, min(page*rowsPage-1, rows-1)]` 补占位，避免楼层号「跳号」。

**回归样本**：`nga/read-48045991-p3.json`（2026-12-15 登录态直连抓，GB18030 整包解码后存 UTF-8）。

**客户端实现**（`NGA-ANDROID-JPC`）：
- 契约层 `com.nga.webapi.model.floorSlots(posts, slotRange)` / `floorSlotRange(page, rowsPage, totalRows)`，`TopicPage.floorSlots()` 是便捷方法；
- App 层 `ui/floor/FloorSlots.kt` 的 `uiFloorSlots(posts, slotRange)`：**所有视角（含筛选视角）统一按绝对 `lou` 槽位补占位**（2026-12-17 更正）；`ui/floor/HiddenFloor.kt` 是占位块（左侧 3dp 竖条 + 45° 斜纹 + 「该楼层当前不可见，可能状态为： 审核中、审核不通过、隐藏」，对齐 web-vite `.floor-hidden`）；
- 楼层跳转改按**槽位下标**滚动（并补上投票块占的那个 item 偏移），所以跳到不可见楼层会停在占位块上。

---

## 23. 楼层礼物 `14` / `atItem` `[实测 + 权威]`（Kotlin：`TopicPost.gifts`）

`[权威]` 官方 JS + `[实测]` 2026-12-15（`__output=11` 直连）：

| 名称 | 类型 | 位置 | 说明 |
|---|---|---|---|
| `14` | object | `__R[n]`；主楼另见 `__T.post_misc_var["14"]` | `道具 sub_type（字符串整数） → 数量`，如 `{"0":"1","6":"2"}`；无礼物时 `{}` 或缺失 |
| `post_misc_var["14"]` | object | `__T` | page 级下发，与 `__R[0]["14"]` 同值 |

- **图标基址**：`/static/res/ngabbs/nga_classic/items/5_<sub_type>.png`；`sub_type` 为 `1`、`2` 时是 `.gif`。
- **名称表**：官方 `atItems._INFO` 共 19 条，按 `sub_type → 名称` 直查（App 侧 `GiftCatalog`）。
- **HTML 降级形态**（§6）：礼物串在 `commonui.postArg.proc(<参数串>)` 的**去 `$()` 实参后 0-based 下标 15**（原始下标 22），形态 `sub_type,count` 逗号成对、`;` 分隔，如 `0,1;6,2`。
- **渲染口径**（App `ui/floor/FloorGifts.kt`）：一行最多前 5 个图标；数量为 `1` 时**只显示图标、不显示「×1」**（对齐 web-vite `TopicReplyItem.vue` 的 `g.count > 1`），`≥2` 显示 `×count`。
- **赠送**（写操作，App 本轮未接）：走「更多 → 道具」的 `buy_and_use`，见 `ItemApi.md`。

---

## 24. 反查「这楼为什么不可见」（5.21）`[权威 + 实测]`（Kotlin：`ReplyDiagnosisApi`）

读不到某层楼（`read.php?pid=` 取不到该楼 / `[pid]` 速览空白）时，客户端只知道「看不到」。想知道原因，
对目标楼发一次 **`action=reply` 的只读 prepare**（`post.php`，只预填正文、不提交），失败信封里就带服务端原文。

| 步骤 | 请求 | 取什么 |
|---|---|---|
| ① 定位 | `read.php?pid=<PID>&__output=11&__inchst=UTF8` | `__T.tid` / `__T.fid`（**该楼不可见时 `__T` 仍返回**，`__R` 为空）；`tid=0` 表示整帖已删 |
| ② 诊断 | `POST post.php?__output=8&__inchst=UTF8`，body `action=reply&fid=&tid=&pid=&__output=8` | 失败时 `error[0]` / `__MESSAGE[0]` 形如 `58:此回复被锁定` |

口径（对齐 `NGA-WEB-VITE/src/api/replyDiagnosis.ts`）：

1. **不能用 `action=modify` 诊断**：它先校验归属，非作者一律回 `23:只有作者或版主可以修改内容`，真实原因被盖住。`quote` 与 `reply` 等价。
2. **过滤「我方状态」**：`39`（`你在N秒后方可发言`，发言冷却）、`2048`（参数/未登录）、`1`（未登录）都不是「这楼为什么看不见」→ 结论作废，UI 回退通用提示。
3. **prepare 成功 = 该楼可回复**，说明它本身可见（只是没渲染/翻页没到位）→ 同样不产出结论。
4. 403 信封里可能带 `view_privilege…?id=<fid>` 链接，客户端可据此提示「查看所需权限」。⚠️ `Envelope` 剥 HTML 后该链接**可能已不在文本里**，所以这条只作兜底，不作主路径。
5. **每次只在失败路径问一次并按 `pid` 记住**，不要每次渲染都请求（prepare 会计入发言冷却的检查）。

App 侧：`viewmodel/TopicReadViewModel`（`peekReply` 失败/取不到楼时调 `explain`，结果缓存在 `invisibleReasons`）→ `ui/floor/FloorPeekDialog`（有原因时显示「这楼为什么看不到 / 服务端：58:此回复被锁定 / 该楼已被锁定…」）；占位块（5.20）没有 pid，不做诊断。

---

## 25. 只看作者 / 只看匿名视图的 `__ROWS`、`lou` 与 HTML 降级总页数（2026-12-30 更正）

> §17 第 3、6 条关于「筛选视图 `lou` 保留全帖绝对楼层号」「单页主题 `__ROWS`=全帖楼层数」的结论已被下列实测推翻（当时用的小主题 `tid=47523310` 恰好作者=主题作者，造成误判）。本节为更正，旧文不改写。

1. **只看作者的 `lou` 是过滤后 0 起连续序列号，不是全帖绝对楼层号**（2026-12-30，`__output=8` 登录态）：
   - `tid=37938704&authorid=60871278`：`__ROWS=7`、`__R` 7 条 `lou=0..6`；同参数 HTML 无 `__PAGE`、`postcontent0..6`。全帖 `__T.replies=227110`。
   - `tid=37938704&authorid=42140880`：`__ROWS=43`、3 页；页1 `lou=0..19`（全同作者）、页2 `lou=20..39`、页3 `lou=40..42`。
   - `tid=37938704&authorid=61489912`：`__ROWS=1090`、55 页；页1 `lou=0..18`、页54 `lou=1061..1079`、页55 `lou=1080..1089`。
   - `tid=47523310&authorid=39841854`（个人版面，作者=主题作者）：`__ROWS=12`、`lou=0,1,2,4..11`（缺楼 3）。旧记录「三视图 `__ROWS` 均为 4」不成立。
2. **只看匿名（`pid`+`opt=512`）**：`tid=37938704&pid=890503131`：`__ROWS=179`、9 页、页1 `lou=0..17,19`（18 为不可见槽位）、页2 `lou=20..39`、页9 `lou=160..178`；`__T.replies` 始终 227110（全帖）。⚠️ 例外：`tid=47523310&pid=890632744&opt=512` 单行 `lou=3` 但 `__ROWS=12`（该视图自身口径异常，客户端无法从 HTML 还原 12，HTML 按筛选后 `lou` 得 4；总页数均为 1，不影响分页）。
3. **HTML 降级（无 `__ROWS`）总页数字段 `rows` 的还原**：
   - 单页筛选视图（HTML 无 `__PAGE`）：`rows = max(末槽 lou + 1, 本页行数)`，即筛选后总楼层数（`37938704&authorid=60871278` → 7，与 JSON `__ROWS=7` 一致）。**禁止用 `setDefault[11]+1`**：`setDefault[11]` 是全帖楼层数（该样本 227111），旧代码 / web-vite 旧逻辑会把它当 `rows`，分页器显示全帖 11356 页（本次修复的 bug）。
   - 多页筛选视图（HTML 有 `__PAGE`）：`rows = max((总页数-1)×每页行数 + 1, 末槽 lou + 1)`（末页公式需抓完末页后按 `(总页数-1)×rowsPage + 末页行数` 还原；首页只能得下限，如 `42140880` 第 1 页 HTML → 41，JSON 43，但向上取整页数同为 3）。
   - **筛选标记只能由调用方传入**：HTML 里 `postArg.setDefault` 第 4 项（下标 3）是**主题作者** `__T.authorid`（样本 `37938704` 为 61051965，与筛选作者 60871278 无关），不是筛选条件，不能据此判断是否筛选视图。
   - 落点：Kotlin `TopicHtmlParser.parse(html, tid, pageHint, filterAuthorId, filterAnonym)`（`TopicReadApi.readTopicHtml` 传 `authorId` 与 `anonymPid != null && anonymPid > 0`）；web-vite `parseTopicHtml(html, tid, page, authorid, anonymPid)`（`fetchTopicFromHtml` 传入），单页筛选视图 `rows = max(maxLou+1, items.length, 1)`。
   - 回归样本：`NGA-WEB-API/kotlin/src/test/resources/html/`（上述三个真实 HTML），用例 `TopicHtmlParserTest`。
4. **个人版面声望（§18.5 补充）**：`tid=47523310`（`fid=-993945` 个人版面）JSON `__REPUTATIONS={"-993945":{"0":"用户hjg719(993945)的声望","39841854":1749}}`，而作者 `reputation` 串 `"61_284,102_240,191_45"` **不含** kind `-993945`，值只在 `__REPUTATIONS[kind][uid]` 表里；HTML 形态键序与类型都可能不同：`{"-993945":{"39841854":"1749","0":"用户hjg719(993945)的声望"}}`（值是**字符串**、`"0"` 排在最后）。两端统一口径：用户串有该 kind 用串，否则查 `__REPUTATIONS[kind][uid]`，再否则 0；解析值表时必须 `toIntOrNull` / `Number(v)` 兼容字符串，且不能按位置取键。Kotlin `TopicUserMeta.reputationOf` 原本已兜底（`TopicUserTables.reputation` 兼容字符串）；web-vite 本轮补解析 `reputationValues` 并在 `TopicReplyItem.vue` 回退。

---

## 26. 楼层声望取值对齐官方 `read.js#level` / `#r`（2026-12-30 更正 §25 第 4 条）

> 官方行为以 `NGA-OFFICIAL-JS/data/read.js`、`common.js` 为准：`level()` 的 `if(k==fid)` 被注释，
> 永远取 `__U.__REPUTATIONS` 的首个枚举键，不按当前版面 fid 选种类；本节的「只取首键表」取代 §18.5 / §25.4 的「用户串优先」。

1. **取值来源**：`commonui.userInfo.setAll` 原样保存 `__REPUTATIONS`；`level(lite, level, rvrc, fid, uid, …)` 遍历 `for (var k in r)` 取第一个键后 `cRv = r[k][uid]`，`if (!cRv) cRv = 0`，再截断到 `[-21000, 21000]` 并 `break`。**不读 `__U[uid].reputation` 串，也不使用 `fid`**。因此多声望/联动版面（如 `fid=428` 主题）会显示首个枚举键对应的声望（如「手游瓜事件」），这是官方当前显示逻辑，客户端对齐而非按 fid 另选。
2. **首个枚举键的顺序**：JS `for...in` 先按数值升序枚举规范数组索引键（`0..4294967294`），再按插入顺序枚举负 fid 等字符串键；Web `Object.keys` 与该顺序一致，Kotlin 需按此规则显式选键（见 `TopicUserTables.firstJsEnumerationEntry`）。
3. **显示条件**：`cRv == 0` / 缺失时 `if(cRv)` 不成立，官方不显示声望项（走 `级别` / `威望` 分支）；自定义等级 `customLevel` 按截断后的 `cRv` 从升序等级表取最高满足档。`#r` 的声望条则遍历全部非 0 种类并同样截断 ±21000。
4. **两端实现**：Web `parseReputationKind` 取 `Object.keys(__REPUTATIONS)[0]`，`TopicReplyItem.vue` 只用 `reputationValues[uid]`、截断 ±21000、0 不显示；Android `TopicUserTables.reputation` 按 JS 枚举顺序取首键并只解析正整数 uid，`TopicUserMeta.reputationOf` 只用 `reputationValues[uid]`、截断 ±21000、0/缺失返回 null，`FloorReputation.kt` 同步 0 不显示。保留现有紧凑文案（`等级名 数值` / `声望：数值`），不新增官方 `r()` 多声望条。回归：`TopicReputationTest`、`TopicUserMetaTest`、`FloorReputationTest`。

---

## 27. 用户声望明细：`__U[uid].reputation` 逗号串 + `__REPUTATIONS` 全键名称缓存（2026-12-30）

> 补充 §26：§26 决定楼层上显示的官方单值声望；本节记录点击用户声望后展示该用户**全部声望明细**的数据源与缓存口径。

1. **`__U[uid].reputation` 是全种类扁平串**：格式 `种类id_值,种类id_值,...`（如 `61_284,102_240,191_45`），不是当前版面值；含负 kind / 负值 / 0 均合法，`***` 表示未公开。解析按 `,` 拆项、按第一个 `_` 拆 kind/value，保留原顺序、同 kind 重复取最后一项、跳过非法片段。
2. **种类名缓存**：遍历主题详情 `__U.__REPUTATIONS` 的**全部外层键**，取每项 `"0"` 为名称（trim、忽略空名），存 `kindId -> name` 的本地 JSON 映射；写入前先读旧缓存合并、新值覆盖旧值。Web 落 `localStorage['nga-next:reputation-kind-names']`，JSON 与 HTML 降级的 `normalizeUserContext` 都写入；Android 由索引/HTML 解析产出 `TopicUserMeta.reputationNames`（`TopicUserTables.reputationNames`），`TopicReadViewModel` 在加载页与速评页时 merge 到 `ReputationKindStore`（独立 MMKV `reputation_kinds`）。
3. **入口/弹窗**：楼层官方声望数值（§26）有值时点击该文案；官方 0/缺失但原始 `reputation` 串非空时显示轻量「声望」入口，原始串为空不显示。弹窗标题「用户名 的声望」，行文案「种类名（ID）」+ 数值；无缓存回退「声望种类 #ID」；`***` 显示「未公开」；无有效条目显示空态。
4. **实现与回归**：Web `NGA-WEB-VITE/src/utils/reputation.ts`、`api/topicRead.ts`、`components/ReputationDetailDialog.vue`、`TopicReplyItem.vue`；Android `NGA-WEB-API/kotlin` 的 `ReputationEntry` / `parseReputationEntries` / `TopicUserTables.reputationNames`，App 层 `ReputationKindStore`、`ReputationDetailDialog`、`TopicReadScreen`。测试：`TopicReputationTest`、`TopicUserMetaTest`、`TopicReadApiTest`、`TopicHtmlParserTest`、`ReputationDetailTest`、`ReputationKindStoreTest`。
