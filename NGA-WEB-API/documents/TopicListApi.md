# TopicListApi（主题列表）
9. ~~本文未做网络请求~~。**`[实测]` 2026-12-07 已覆盖 #1/#2/#3/#4/#5/#7/#8/#9/#10/#11 的只读请求（含 `__output=11` 与官方形态对照）；#6 通用聚合方法未单独实测（无新增服务端契约）**。

`[实测]` 2026-12-08 补充（vite 客户端，编码与行字段，详见 `00-conventions.md` 9.18）：
- **`__output=8` 形态**：`__T` 为**对象键**（`{"0":{row},...}`，非数组）；响应**无 Content-Type 声明**，内容为 **GBK 字节直出**——按 GB18030 解码可修复 11 形态下的旧数据 mojibake（服务端在 11 路径把 GBK 字节错转为 `\uXXXX` 转义）。11 与 8 对比实测见 `00-conventions.md` 9.18.1。
- **行字段补充**（11/8 均实测）：合集子主题行额外携带 `parent`（`{"0":fid,"1":colTid,"2":合集名}`，与 Kotlin `TopicParent` 吻合，`parent[2]` 为服务端直出的合集名）与 `topic_misc_var`（对象 `{"1":bit,"2":stid,"3":entranceId}`，与 Kotlin `TopicMiscVar` 吻合）；部分合集子主题行 **`subject` 为布尔 `false`**（服务端行为，客户端需以 `parent[2]` 回退）；**同一 tid 可能重复出现**（置顶区+列表区各返回一次）。
- `topic_misc` 解包（vite 客户端 utils 复刻 Kotlin）：base64 变体（5 字节组 = 1 字节字段 id + 4 字节大端值）；字段 1=_BIT1（标题字体位：1红 2蓝 4绿 8橙 16银 32粗 64斜 128下划线）、2=stid、3=sfid；thread.php 的 bit 位语义为 Kotlin `ForumStatus`（1 联合版面、2 用户可选择、4/128/512 合并显示中、256/1024 已屏蔽、16 合集、32 版面镜像）。
- **`[实测]` 2026-12-09 文本字段的 HTML 实体转义**：服务端对行内文本字段（`subject` 标题、`parent[2]` 合集名）做 HTML 实体转义后下发，客户端须**反转义**再展示，否则出现 `&amp;` `&#39;` 字面量。广扫 153 个版面实测：`subject` 命中 59 处、`parent[2]` 命中 9 处；实体形态含 `&amp;` `&#39;` `&lt;` `&gt;` `&quot;` `&nbsp;` 及二次转义的 `&amp;#8203;`。反转义须**两遍**（命名+数字实体 → 数字实体），语义对齐 Kotlin `StrUtils.decode` 与前端 ts-nga-local `decode`；详见 `00-conventions.md` 9.27 节。
- **`[实测]` 2026-12-16 文本字段偶发为数字**：`thread.php?__output=8&__inchst=UTF8&fid=-195362&page=1` 中 tid=48112659 行的 `author` 为数字 `2318020`（非字符串，`authorid` 仍为正常数值）。客户端对行内文本字段（`subject`/`author`/`lastposter`）做字符串使用（如归一化 `.normalize`）前须先转字符串，否则整张列表渲染中断。
# TopicListApi（主题列表）

> **对应 Kotlin 文件**：`<本地源码>/kotlin/nga-web-api/src/main/kotlin/com/gin/nga/api/TopicListApi.kt`
> **主要官方 JS 来源**：`NGA-OFFICIAL-JS/data/forum.js`、`common.js`、`commonSpec.js`、`loaderRead.js`、`bbscode.js`、`dsList.js`、`iframeRead2.js`、`read.js`、`scripts.json`
> 来源标记沿用 `00-conventions.md`：`[权威]` 官方 JS；`[次要]` Kotlin 实现；`[实测]` 本地只读请求；`[待确认]` 证据不足。**2026-12-07 已完成只读实测**（见 `00-conventions.md` 9.1 节），下文标注 `[实测]` 的均为线上确认结果；写操作无（本文全部只读）。
> Cookie 示例只使用占位符：`<UID>`、`<URLENCODED_NAME>`、`<CID>`。

## 0. 公共说明

| 项 | 约定 | 来源 |
|---|---|---|
| Host | `https://bbs.nga.cn` | `[权威]` `scripts.json:30` |
| PHP 路径常量 | `thread.php`、`nuke.php` | `[次要]` `NgaPhpApi.kt:13,23`；官方 JS 使用同名相对路径 |
| 列表加载 | 官方 `loaderRead` 对 `go.url` 直接 `HTTP.open('GET', ugo)` 并解析完整 HTML | `[权威]` `loaderRead.js:697-747` |
| `__output` | Kotlin 未显式指定时自动补 `11`；官方列表链接/表单未显式传 `__output` | `[次要]` `QueryParameterInterceptor.kt:20-23`；`[权威]` `commonSpec.js:1210-1249` |
| `__inchst` | Kotlin 补 `UTF8`；官方 UTF-8 页面补 `UTF-8` | `[次要]` `QueryParameterInterceptor.kt:17-18`；`[权威]` `lib.js:1195-1200` |
| `fid` 多值 | 官方以逗号连接，最多取前 5 个；Kotlin 用 `List<Long>` + `@Join` | `[权威]` `commonSpec.js:1215,1349`；`[次要]` `TopicListApi.kt:62` |
| `order_by` | 官方观察值 `postdatedesc`、`lastpostdesc` | `[权威]` `forum.js:166-185`；`[次要]` `OrderByParam.kt:13-18` |
| `content` | Kotlin 枚举 `1`（主楼正文）、`8`（回复正文）；官方是 bit 累加 `sop`，完整位义未确认 | `[次要]` `SearchContent.kt:14-19`；`[权威]` `commonSpec.js:1228-1249` |

### 0.1 官方错误形态

- `thread.php` 列表页由 `loaderRead` 加载；HTTP 非 200 或 `X-NGA-CONTENT-TYPE: short-message` 时进入错误处理；`[权威]` `loaderRead.js:705-706`。
- `<!--msgcodestart-->15<!--msgcodeend-->` 会写 `guestJs` 并重试一次；`[权威]` `loaderRead.js:706-715`。
- `<!--msginfostart-->...<!--msginfoend-->` 内容会作为错误消息展示；`[权威]` `loaderRead.js:716-731`。
- 未发现统一数字错误码表；`15` 仅是加载器观察到的重试条件，不外推为全局错误码。
- JSON 风格响应仍按 `error[0]` / `error[1]` 与 `no data` 处理；`[权威]` `lib.js:367-391`。

### 0.2 接口总览

| # | 接口 | 方法 | 路径 | 状态 | 主要来源 |
|---:|---|---|---|---|---|
| 1 | `forumList` | GET | `/thread.php` | `[权威]` 路径/参数 + `[次要]` 输出 | `TopicListApi.kt:30-35`；`bbscode.js:3176` |
| 2 | `forumRecommend` | GET | `/thread.php` | `[权威]` 组合（官方另有 `admin`/`order_by`） | `TopicListApi.kt:43-48`；`common.js:166-169` |
| 3 | `forumSearch` | GET | `/thread.php` | `[权威]` 参数 + 方法细节有差异 | `TopicListApi.kt:59-66`；`commonSpec.js:1213-1249` |
| 4 | `colList` | GET | `/thread.php` | `[权威]` 路径/参数 + `[次要]` 输出 | `TopicListApi.kt:75-80`；`common.js:4756` |
| 5 | `colSearch` | GET | `/thread.php` | `[权威]` 参数 + `[次要]` 枚举 | `TopicListApi.kt:92-99`；`common.js:166-168` |
| 6 | `thread`（通用） | GET | `/thread.php` | `[次要]` 聚合方法 + `[权威]` 参数名 | `TopicListApi.kt:112-121`；`commonSpec.js:1213-1249` |
| 7 | `privilege` | GET | `/nuke.php` | `[权威]` | `TopicListApi.kt:128-137`；`common.js:171-172` |
| 8 | 搜索用户发布的主题 | GET | `/thread.php` | `[权威]`，Kotlin 无对应方法 | `commonSpec.js:1205-1213` |
| 9 | 搜索用户回复 | GET | `/thread.php` | `[权威]`，Kotlin 无对应方法 | `commonSpec.js:1665`、`read.js:3092` |
| 10 | 我的主题 | GET | `/thread.php` | `[权威]`，Kotlin 无对应方法 | `commonSpec.js:1613` |
| 11 | 合集精华区 | GET | `/thread.php` | `[权威]`，Kotlin 枚举未覆盖 `content=36` | `common.js:166-168` |

> **`[实测]` 2026-12-11（web-vite 客户端闭环）**：`thread.php?__output=8&__inchst=UTF8&stid=35925536&content=36&page=1&order_by=lastpostdesc` 200 且返回精华行（页面「返回全部」态、行内不再标记「精」）。合集精华与版面精华是**两套入口**：版面 `recommend=1`、合集 `content=36`（`common.js:166 digest(fid,stid)` 的 stid 分支），客户端不要互相替代。
>
> ⚠️ 账号门槛：bot 账号 10000002（学徒、威望不足）请求该接口返回 `2048:注册用户/威望大于0方可使用搜索` —— 合集精华在服务端按**搜索**鉴权。

---

## 1. `forumList` — 查询版面主题列表

- Kotlin：`@GET(thread.php)` + `fid` 必填、`page`/`order_by` 可选；`TopicListApi.kt:30-35`。
- 官方 JS：`/thread.php?fid=<FID>` 链接；`bbscode.js:3176`、`dsList.js:590`、`commonSpec.js:2313`。分页 `&page=<PAGE>`；`common.js:4758`。排序 `&order_by=`；`forum.js:166-185`。
- 结论：路径和参数名 `[权威]`；Kotlin 的默认 `__output=11` 为 `[次要]`，官方未显式传。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `fid` | integer / long | 是 | query | 版面 ID | — | 官方链接常见形式 | `[权威]` `bbscode.js:3176` | 静态推导 |
| `page` | integer | 否 | query | 页码 | 页 | 官方分页链接 | `[权威]` `common.js:4758` | 已确认 |
| `order_by` | string | 否 | query | `postdatedesc`、`lastpostdesc` | — | 按发布时间/最后回复降序 | `[权威]` `forum.js:169-185`；`[次要]` `OrderByParam.kt:13-18` | 已确认 |
| `__output` | string | 否 | query | Kotlin 自动补 `11` | — | 官方链接未显式传；**`[实测]` 传 `11` 有效**，返回 JSON；不传则返回完整 HTML 页面 | `[次要]` `QueryParameterInterceptor.kt:20-23`；`[实测]` | **已实测**（两种形态均 200） |

请求示例（静态推导）：

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/thread.php?fid=<FID>&page=<PAGE>&order_by=<ORDER_BY>&__output=11&__inchst=UTF8'
```

响应示例（**`[实测]` 2026-12-07，`__output=11` 形态**；Content-Type `text/json;charset=UTF-8`）：

```text
{
  "data": {
    "__CU": { "uid": <UID>, "group_bit": <BITS>, "admincheck": "", "rvrc": <N> },
    "__GLOBAL": { "_ATTACH_BASE_VIEW": "img.nga.cn/attachments" },
    "__ROWS": <总主题数>,
    "__T": [ { "tid", "fid", "quote_from", "topic_misc", "author", "authorid", "subject",
               "type", "postdate", "lastpost", "lastposter", "replies", "lastmodify",
               "recommend", "jdata", "tpcurl" } ],
    "__T__ROWS": <本页条数>,
    "__T__ROWS_PAGE": 35,
    "__R__ROWS_PAGE": 20,
    "__F": { "...": "版面信息，含 name 等" }
  },
  "time": <unix_seconds>
}
```

`[实测]` 说明：`__T` 为数组；每页声明 35 条但可见条数可能少于 35（版面屏蔽）；`order_by=lastpostdesc&page=2` 官方形态返回 HTML 页面（200）。与静态推导的差异：data 实际含 `__GLOBAL`、`__T__ROWS`、`__R__ROWS_PAGE`，静态推导未列出。

错误：按 0.1 节；本接口官方加载器错误形态见 `loaderRead.js:705-732`。

---

## 2. `forumRecommend` — 查询版面精华主题

- Kotlin：`@GET(thread.php)` + 固定 `recommend=1`，`fid`、`page`；`TopicListApi.kt:43-48`。
- 官方 JS：`__API.digest(fid, stid)` 对版面返回 `/thread.php?&recommend=1&order_by=postdatedesc&admin=1&fid=<FID>`；`common.js:166-169`。菜单链接亦见 `/thread.php?recommend=1`；`commonSpec.js:1611`。
- **差异**：官方还带 `order_by=postdatedesc` 与 `admin=1`，Kotlin 未覆盖。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `fid` | integer / long | 是 | query | 版面 ID | — | — | `[权威]` `common.js:169` | 静态推导 |
| `page` | integer | 否 | query | 页码 | 页 | Kotlin 声明；官方通用分页见 `common.js:4758` | `[次要]` `TopicListApi.kt:47` + `[权威]` 分页参数 | 待确认该接口分页 |
| `recommend` | integer | 是 | query | `1` | — | 只看精华 | `[权威]` `common.js:169`、`commonSpec.js:1245` | 已确认 |
| `order_by` | string | 否 | query | 官方 `postdatedesc` | — | Kotlin 未声明 | `[权威]` `common.js:169` | 已确认官方值 |
| `admin` | integer | 否 | query | 官方 `1` | — | Kotlin 未声明 | `[权威]` `common.js:169` | 含义待确认 |

请求示例（按官方 JS 形态，静态推导）：

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  'https://bbs.nga.cn/thread.php?recommend=1&order_by=postdatedesc&admin=1&fid=<FID>&__inchst=UTF8'
```

响应示例（**`[实测]` 2026-12-07**）：同 #1 的 JSON 结构（`__CU/__GLOBAL/__ROWS/__T/__T__ROWS/__T__ROWS_PAGE/__R__ROWS_PAGE/__F`），`__T` 为精华主题数组。Kotlin 形态（`recommend=1&fid=<FID>&__output=11`，不带 `admin`/`order_by`）同样返回 200 正常列表，`admin=1` 可省略；官方完整形态（含 `admin=1`）返回 HTML 页面（200）。

---

## 3. `forumSearch` — 搜索版面主题

- Kotlin：`@GET(thread.php)` + `key` 必填，`fid: List<Long>?`、`page`、`content`、`recommend` 可选；`TopicListApi.kt:59-66`。
- 官方 JS：搜索表单把参数拼入 `/thread.php?key=...&fid=...&content=...&recommend=1`；`commonSpec.js:1213-1249`。分类链接也见 `/thread.php?key=<ENC>&fid=<FID>`；`forum.js:234`。
- **方法差异**：官方 `st/stc/au/sr` 分支设置 `fo.method='post'`，但可见参数位于 `fo.action` 查询串；`commonSpec.js:1201-1213`。Kotlin 为 GET。服务端是否接受两种位置 `[待确认]`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `key` | string | 是 | query（官方 action） | URL 编码关键词；`all` 分支另有 `:select:` 语法 | — | 主题标题/内容检索 | `[权威]` `commonSpec.js:1213`、`forum.js:234` | 已确认 |
| `fid` | list / string | 否 | query（官方 action） | 多个版面 ID 逗号连接，最多 5 个 | — | 勾选版面时 | `[权威]` `commonSpec.js:1215`；`[次要]` `TopicListApi.kt:62` | 已确认拼接方式 |
| `page` | integer | 否 | query | 页码 | 页 | 通用分页参数 | `[权威]` `common.js:4758` | 已确认通用形式 |
| `content` | integer / string | 否 | query（官方 action） | Kotlin: `1`/`8`；官方 bit 累加 `sop` | — | 搜索范围位标志 | `[次要]` `SearchContent.kt:14-19`；`[权威]` `commonSpec.js:1228-1249` | 完整位义待确认 |
| `recommend` | integer | 否 | query（官方 action） | `1` | — | 仅精华主题 | `[权威]` `commonSpec.js:1244-1246` | 已确认 |

请求示例（静态推导）：

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  'https://bbs.nga.cn/thread.php?key=<URLENCODED_KEYWORD>&fid=<FID_1>,<FID_2>&page=<PAGE>&content=<CONTENT_BITS>&recommend=1&__inchst=UTF8'
```

响应示例（**`[实测]` 2026-12-07**，`key=NGA&fid=<FID>&__output=11`）：同 #1 结构，`__ROWS=188`。`__T` 项在搜索场景比 #1 多出 `content`、`content_length` 字段（正文命中摘要）；未观察到静态推导所述的 `__P` 形态——`__P` 仅在 `searchpost=1`（见 #9）出现。

### 3.1 `content` 位义与搜索范围（`[实测]` 2026-12-09，NGA-WEB-VITE 主题/回复搜索）

**content 位标志**（`[权威]` `commonSpec.js:1204-1249` + `[实测]` 复核）：

| 位 | 含义 | 官方来源 |
|---:|---|---|
| `1` | 检索主楼正文 | `stc` 分支 `sop \|= 1`；Kotlin `SearchContent.TOPIC_CONTENT(1)` |
| `4` | 检索主题标题（v2 分支） | `st` / `stc` 分支 `sop \|= 4` |
| `8` | 检索回复正文 | `sr` 分支 `sop \|= 8`；Kotlin `SearchContent.REPLY_CONTENT(8)` |
| `32` | 仅精华（同时必须传 `recommend=1`） | `re` 复选框 `sop \|= 32` |

官方三个搜索按钮的实际取值：**搜索主题标题=`4`**、**搜索主题标题和主题内容=`1|4=5`**、**搜索回复=`8`**；合集精华区 `content=36`（`32|4`，见 #11）与之一致。实测 `content=1` 与 `content=5` 在同一关键词下返回 tid 完全一致（正文命中集覆盖标题命中集）；`content=4` 返回更少结果（仅标题命中）。

**搜索范围参数**：

| 形态 | 契约 | 实测结果 |
|---|---|---|
| 多选版面 | `fid=<FID1>,<FID2>,...` | 有效；官方 JS 截取前 5 个（`commonSpec.js:1215`），服务端硬上限 `[待确认]` |
| 单选合集 | 独立 `stid=<STID>` | **有效**（`__F.name` = 合集名，行 `fid` = 父版面 id、`parent[2]` = 合集名） |
| 合集塞 `fid`（带 `key` 的搜索上下文） | `fid=<STID>` | **可用**，返回与 `stid=<STID>` 完全一致的 tid 列表；但**不带 `key` 的纯列表仍报「56:版面ID<STID>不存在」**——与 §4.1 的列表结论并不矛盾，见 `implementation-differences.md` T7 |
| `stid` 与 `fid` 同时出现 | `stid=<STID>&fid=<FID>` | **`stid` 被静默忽略**：结果与仅传 `fid` 完全一致；`fid=<FID>,<STID>` 同理 |
| 合集 id 放进 `fid` 列表 | `fid=<STID>,<FID>` | 排首位报「56:版面ID<STID>不存在」；排非首位被静默忽略（结果与不含它时一致） |
| 无范围 | 仅 `key` | 全站搜索有效，行无 `parent`，跨多版面 |

**合集作为搜索范围的限制**（账号 uid=10000001，`stid=35925536`，关键词「独立游」）

- 合集内搜索是**该合集主题的子集**：`stid=<STID>&key=&content=5` → `__ROWS=716`；父版面 `fid=<FID>&key=&content=5` → `__ROWS=772`，后者 `parent[2]` 含多个合集名。
- **只支持单个合集且必须独占**：不能与版面混选，`stid` 与 `fid` 同时出现时 `stid` 静默失效。
- 回复搜索在合集下可用：`content=8` → `__ROWS=26`，每行带 `__P`（`{tid, pid, authorid, subject, content, postdate, content_length}`，`content` 为 BBCode 文本）；精华限定 `content=36` → `__ROWS=9`。
- `[实测]` 2026-12-10（`fid=7&key=反和谐&content=8`）：`__ROWS=931`（**回复搜索也可能返回总数**，`__ROWS=null` 不是必然）、33 行、每行 `__P.pid` 均为命中回复的 pid。`__P.content` 是**完整 BBCode 原文**（含 `<br>`、`[quote]` 等），客户端应按 BBCode 渲染而非纯文本截断；行内「跳转到该回复」用 `__P.pid` 走 `read.php?pid=<PID>&to=1` 换算页码（见 `TopicReadApi.md` §7）。
- 合集搜索行 `subject` 未出现 `false`（与列表 #1 中部分合集子主题行 `subject:false` 不同），`parent[2]` 正常下发；`page=2` 正常返回 35 行。
- 无匹配时返回服务端错误 `2048:没有符合条件的结果`（非 200 空列表）。

> **客户端实现要点**：搜索范围要么是多选 `fid`（≤5），要么是单选 `stid`，二者互斥且不可同时下发；合集 id 不得塞进 `fid` 列表。详见 `NGA-WEB-VITE/src/api/search.ts`。

**无搜索结果不是空列表，而是 HTTP 410 错误**（`[实测]` 2026-12-09，六种范围形态均一致：普通版面 `content=4/5/8`、合集 `content=4/8`、无范围）：

```json
// HTTP 410，__output=8
{"error":{"0":"2048:没有符合条件的结果","1":"","2":""},"data":{"__MESSAGE":{"0":2048,"1":"没有符合条件的结果","2":"","3":410}},...}
```

`__output=8` 的 `error` 是**对象形态且不带 `__MESSAGE` 字段**，官方文案在 `error.0`（带错误码的完整文本）；`data.__MESSAGE.1` 是不带错误码的同一文案。客户端必须：① 不按状态码提前丢弃响应体；② 从 `error.0` 或 `data.__MESSAGE.1` 取文案展示，不能显示「HTTP 410」或把 error 对象 JSON 序列化后展示。NGA-WEB-VITE 已在 `src/api/http.ts` 的 `rawRequest`/`parseEnvelope` 统一处理。

---

## 4. `colList` — 查询合集内主题列表

- Kotlin：`@GET(thread.php)` + `stid` 必填、`page`/`order_by` 可选；`TopicListApi.kt:75-80`。
- 官方 JS：`/thread.php?stid=<STID>`；`bbscode.js:3176`、`commonSpec.js:2313`。分页 `&page=`；`common.js:4756`。
- 结论：路径和参数 `[权威]`；排序参数在同页面通用逻辑中出现 `forum.js:166-185`，合集下是否同样生效 `[待确认]`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `stid` | integer / long | 是 | query | 合集 ID | — | 合集/特殊版面入口；**定位合集只能用本参数**（见下方「合集定位参数」实测） | `[权威]` `bbscode.js:3176`、`commonSpec.js:2313` | **已确认（2026-12-09）** |
| `page` | integer | 否 | query | 页码 | 页 | 官方合集分页 | `[权威]` `common.js:4756` | 已确认 |
| `order_by` | string | 否 | query | `postdatedesc`、`lastpostdesc` | — | 官方同页面通用排序；合集适用性待确认 | `[权威]` `forum.js:166-185`；`[次要]` `TopicListApi.kt:79` | 待确认 |

请求示例（静态推导）：

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  'https://bbs.nga.cn/thread.php?stid=<STID>&page=<PAGE>&order_by=<ORDER_BY>&__inchst=UTF8'
```

响应示例（**`[实测]` 2026-12-07**）：`stid=<STID>&page=1` 与追加 `order_by=postdatedesc` 均返回 200 正常合集页面（官方 HTML 形态）；`content=36` 组合（见 #5/#11）同样 200 被接受。`order_by` 在合集下的实际排序效果未做逐条比对。

### 4.1 合集定位参数（`[实测]` 2026-12-09，客户端踩坑记录）

**合集必须用独立的 `stid=` 参数定位，不能塞进 `fid=`。** 实测矩阵（`__output=8`，账号 uid=10000001）：

| 请求形态 | 结果 | 说明 |
|---|---|---|
| `thread.php?fid=<fid>` | ✅ 200，`__F.name` = 版面名 | 普通版面正确形态 |
| `thread.php?stid=<stid>` | ✅ 200，`__F.name` = 「游戏专版/合集」 | **合集正确形态** |
| `thread.php?fid=t<stid>` | ❌ `{"0":"2048:参数错误 (fid)"}` | `t` 前缀不是服务端契约 |
| `thread.php?fid=<stid>` | ❌ `{"0":"56:版面ID<stid>不存在"}` | 合集 id 当 fid 用 → 版面不存在 |

官方 JS 同款约定（`common.js:5835`）：
```js
f.herf = (f[4]&16) ? "/thread.php?stid="+f[0] : commonui.domainSelect(f[0])+"/thread.php?fid="+f[0]+"&ff="+ff
```

> **客户端实现要点**：把合集 id 塞进 `fid=` 参数时，服务端返回的是「版面ID不存在」错误而非跳转失败，
> 用户感知为「点了版面卡片没反应」。合集入口（收藏/全部版面/搜索/子版面弹窗）都必须单独走 `stid` 通道。

### 4.2 `colList` 的 `__F` 字段语义：父版面 + 合集名（`[实测]` 2026-12-09）

`thread.php?stid=<STID>&__output=8` 的 `__F` 与「普通版面列表」含义不同：
**`__F.fid` / `__F.name` 描述的是合集所在的父版面，合集名在 `__F.set_topic_subject`**。

| 字段 | stid=35925536 | stid=39827852 | 语义 |
|---|---|---|---|
| `__F.fid` | `541` | `781` | 父版面 id（官方导航上一级的 `thread.php?fid=` 目标） |
| `__F.name` | `游戏专版/合集` | `合集事务` | 父版面名（不是合集名） |
| `__F.set_topic_subject` | `独立游戏` | `考研讨论` | 合集名 |
| `__F.set_topic_tid` | `35925536` | `39827852` | 合集 id（与请求 stid 一致） |
| `__T[].fid` | `541` | `781` | 行所属父版面 id，与 `__F.fid` 一致 |

官方 HTML 导航（`thread.php?stid=35925536`）实测为
`首页 » 游戏综合讨论(fid=414) » 游戏专版/合集(fid=541) » 独立游戏(stid=35925536)`，
与 `__F.fid=541` / `__F.name=游戏专版/合集` / `__F.set_topic_subject=独立游戏` 一一对应。

> **客户端要点**：合集页做「版面 → 合集」面包屑时，父级取 `__F.fid`/`__F.name`，
> 当前级取 `__F.set_topic_subject`（不可直接用 `__F.name` 当合集名）。
> 实现见 `NGA-WEB-VITE/src/views/TopicListView.vue`。注意 indexForums 合集条目的 `fid`
> 可能不同（如 stid=39827852 的条目 `fid=-7`），面包屑父级应以本接口的 `__F.fid` 为准。

### 4.3 列表行里的「合集入口行」：`tid` 就是合集号（`[实测]` 2026-12-15）

版面列表（`thread.php?fid=&__output=11`）里会混进**合集入口行**，其 `tid` 不是主题 id 而是**合集号**：

| 字段 | 实测值（`[股市]技术分析`，出现在 `fid=-7` 列表） | 语义 |
|---|---|---|
| `tid` | `47206901` | **合集号**（`thread.php?stid=47206901` 可打开） |
| `type` | `33792` | 位 15（`0x8000`）+ 位 13（`0x2000`）都置位，与普通主题行不同 |
| `topic_misc` | 空 | 无主题状态位 |
| `parent` | `{"0":510567,"2":"杂谈"}` | 所属版面 fid / 名称 |

验证：`thread.php?stid=47206901&__output=11` → `__F.name=杂谈`、`__F.fid=510567`、`__F.set_topic_subject=[股市]技术分析`（即 §4.2 的合集形态）。

> **客户端要点**（App `routes/TopicListScreen.kt#topicEntryTargetOf`）：行内出现 `stid` 时进合集（`stid` 优先，缺 `stid` 时用 `tid`）；
> 只有 `parent[0]`/`parent[2]`、没有 `stid` 的跨版引用行退回进「所属版面」，不要假装能进合集。
> 合集视图（`stid != null`）下「版面权限」入口暂不开放：此时 `__F.fid` 是父版面、语义不唯一。

### 4.4 版头主题：`__F.topped_topic`（`[次要]` Kotlin 接入，web-vite `TopicListView.vue:218-295`）

版面列表（`thread.php?fid=&__output=11`）的 `__F.topped_topic` 是**版头主题**（置顶横幅帖）的 tid：

| 字段 | 类型 | 语义 | 归一规则 |
|---|---|---|---|
| `__F.topped_topic` | integer / long（字符串或数字都可能给） | 版头主题 tid；列表接口**只给 tid、不给标题正文** | `0` / 缺失 / 非数字 → `null`；Kotlin `TopicListPage.forumHeaderTid: Long?`（默认 `null`） |

> **客户端要点**：
> - 标题 / 主楼内容调用方要再发一次 `read.php?tid=<forumHeaderTid>` 取主楼，列表行数据里没有它的标题正文。
> - 属**版面级配置**：翻页、切排序都不变；web-vite 对其做了内存缓存，只有工具条「刷新」才重新拉取。
> - Kotlin：`TopicListApi` 解析 `__F.topped_topic` 填入 `TopicListPage.forumHeaderTid`；非法 / 缺失一律 `null`，不抛异常。

---

## 5. `colSearch` — 搜索合集主题

- Kotlin：`@GET(thread.php)` + `key`、`stid` 必填，`page`/`content`/`recommend` 可选；`TopicListApi.kt:92-99`。
- 官方 JS：`__API.digest` 在 `stid` 非空时返回 `/thread.php?key=&content=36&stid=<STID>`；`common.js:166-168`。搜索表单合集分支为 `&stid=<STID>`；`commonSpec.js:1218-1219`。
- 结论：`key`/`stid`/`content`/`recommend` 参数名 `[权威]`；Kotlin 的 `SearchContent` 枚举未覆盖官方 `36`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `key` | string | 是 | query | URL 编码关键词；官方精华区传空串 | — | 搜索关键词 | `[权威]` `common.js:168`、`commonSpec.js:1213` | 已确认 |
| `stid` | integer / long | 是 | query | 合集 ID | — | 限定合集 | `[权威]` `common.js:168`、`commonSpec.js:1219` | 静态推导 |
| `page` | integer | 否 | query | 页码 | 页 | 通用分页参数 | `[权威]` `common.js:4756` | 已确认通用形式 |
| `content` | integer / string | 否 | query | 官方 `36`；Kotlin 枚举仅 `1`/`8` | — | 合集精华区官方值 `36` | `[权威]` `common.js:168`；`[次要]` `SearchContent.kt:14-19` | `36` 位义待确认 |
| `recommend` | integer | 否 | query | `1` | — | 仅精华主题 | `[权威]` `commonSpec.js:1244-1246` | 已确认 |

请求示例（官方合集精华区形态，静态推导）：

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  'https://bbs.nga.cn/thread.php?key=&content=36&stid=<STID>&__inchst=UTF8'
```

响应示例（**`[实测]` 2026-12-07**）：同 #4——`content=36` + `stid` 组合返回 200 正常页面（见 #11 实测记录）；`__T` 为该合集内命中的主题。

---

## 6. `thread` — 通用主题列表参数聚合

- Kotlin：`@GET(thread.php)`，`fid`、`stid`、`key`、`page`、`order_by`、`content`、`recommend` 全部可选；`TopicListApi.kt:112-121`。Kotlin 注释说明“能自己正确填写参数时可用”。
- 官方 JS：所有同名参数均已在前述搜索/分页/排序路径中观察到，但没有一个官方调用点同时传全部参数。
- 状态：方法本身 `[次要]`；单个参数名 `[权威]`；组合语义 `[待确认]`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `fid` | list / string | 否 | query | 多值逗号连接 | — | 版面范围 | `[权威]` `commonSpec.js:1215` | 已确认拼接 |
| `stid` | integer / long | 否 | query | 合集 ID | — | 合集范围 | `[权威]` `commonSpec.js:1219` | 已确认 |
| `key` | string | 否 | query | URL 编码关键词 | — | 检索词 | `[权威]` `commonSpec.js:1213` | 已确认 |
| `page` | integer | 否 | query | 页码 | 页 | — | `[权威]` `common.js:4756,4758` | 已确认 |
| `order_by` | string | 否 | query | `postdatedesc`、`lastpostdesc` | — | — | `[权威]` `forum.js:169-185` | 已确认 |
| `content` | integer / string | 否 | query | 官方 bit 累加；Kotlin `1`/`8` | — | 搜索范围 | `[权威]` `commonSpec.js:1228-1249`；`[次要]` `SearchContent.kt:14-19` | 完整位义待确认 |
| `recommend` | integer | 否 | query | `1` | — | 仅精华 | `[权威]` `commonSpec.js:1245` | 已确认 |

请求示例（静态推导，仅为 Kotlin 聚合能力示意）：

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  'https://bbs.nga.cn/thread.php?fid=<FID>&stid=<STID>&key=<URLENCODED_KEYWORD>&page=<PAGE>&order_by=<ORDER_BY>&content=<CONTENT_BITS>&recommend=1&__inchst=UTF8'
```

响应示例（**静态推导，非实测**）：同 #1；`__CU`/`__F`/`__ROWS`/`__T` 是否在所有组合下都存在 `[待确认]`。

---

## 7. `privilege` — 查询版面权限信息

- Kotlin：`@GET(nuke.php)` + 静态 query `__lib=view_privilege`、`__act=view`、`fid`；`TopicListApi.kt:128-137`。
- 官方 JS：`__API.viewFPg(fid)` 返回 `this._base + '__lib=view_privilege&__act=view&fid=' + fid`，`this._base='/nuke.php?'`；`common.js:171-172,527`。版面功能按钮引用该方法；`forum.js:951`。
- 结论：路径和参数 `[权威]`。Kotlin 注释称响应含 HTML 标签代码；官方 JS 以链接形式使用。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `view_privilege` | — | 模块 | `[权威]` `common.js:172`；`[次要]` `QS.kt:12` | 已确认 |
| `__act` | string | 是 | query | `view` | — | 动作 | `[权威]` `common.js:172`；`[次要]` `QS.kt:13` | 已确认 |
| `fid` | integer / long | 是 | query | 版面 ID | — | — | `[权威]` `common.js:172` | 静态推导 |

请求示例（静态推导）：

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  'https://bbs.nga.cn/nuke.php?__lib=view_privilege&__act=view&fid=<FID>&__inchst=UTF8'
```

响应示例（**`[实测]` 2026-12-07，双形态**）：
- 不带 `__output`：返回完整 HTML 权限页（200，约 3.5KB，页面标题「版面权限 <版面名>」），Kotlin 注释"含 HTML 标签"指的即此页面。
- 带 `__output=11`：Content-Type `application/json;charset=UTF-8`，`data` 为**数组**包裹 HTML 文本：`{ "data": [ "<含 HTML 标签的权限说明>" ], "time": <unix_seconds> }`。静态推导的结构基本正确。

错误：按 0.1 节及 `lib.js:367-391`；未发现接口专用错误码。

---


`[实测]` 2026-12-08（vite 客户端）：`__output=11` 返回 `{"data":["<h4 class=til>版面层级</h4>...", ...]}`——**data 为 HTML 字符串数组**（UTF-8 转义正确），拼接后即为完整权限页；分段结构：`h4.til`（版面层级 / 满足以下条件可以访问 / 可以发布主题 / 可以发布回复 / 可以无限制发布评论），面包屑含各上级 FID。`__output=1/8` 为 GBK 字节直出（见 `00-conventions.md` 9.18）。客户端按 fid 懒加载缓存即可。

**用户中心链接形态（`[实测]` 2026-12-09）**：权限页 HTML 中的版主/副版主名单是**用户中心链接**，href 为 **`/nuke.php?func=ucp&uid=<UID>`**（**不是** `__lib=ucp`、**不是** `__act=get`）。实测 fid=7（艾泽拉斯议事厅）返回 13 条链接：`月弧`→`/nuke.php?func=ucp&uid=553117`、`完美梦想家`→`uid=1043276`、…（版主 13 人）。该形态与官方 JS `notification.js:79` 的 `_U` 模板（`<a class="b" target="_blank" href="/nuke.php?func=ucp&uid={_FROM_UID}">`）**一致**，也与 `UserApi.md` §4 的 `infoHtml` 链接 `/nuke.php?func=ucp&uid=...` 同源。客户端在 SPA 内渲染这段 HTML 时，应拦截此类链接并改为路由到本站用户中心页（`/user/:uid`），避免整页跳转到 NGA 站点。

**用户中心链接形态复测（`[实测]` 2026-12-09，10 个版面扫描）**：上条结论经复测确认，并补充以下三点：

1. **形态唯一**：扫描 fid = `7`/`463`/`321`/`-61285727`/`2`/`-10000004`/`857`/`5` 等 10 个版面，权限页 HTML 中出现的 href **只有 `/nuke.php?func=ucp&uid=<UID>` 一种**（`fid=7` 13 条、`fid=463` 7 条、`fid=321` 6 条、`fid=-61285727` 2 条；无版主的版面 0 条）。**未出现** `func=ucp&username=<NAME>` 形态——版主/副版主一律下发 uid。官方 JS `bbscode.js:842` 的 `username` 形态只用于帖子正文 `[@名字]`，权限页不用。
2. **href 用单引号**：`href='/nuke.php?func=ucp&uid=553117'`（非双引号），且**不带** `target="_blank"`（与 `notification.js` 的 `_U` 模板不同）。客户端做字符串/DOM 改写时须兼容单引号。
3. **`ucp get` 支持按 username 反查 uid**（`[实测]` 2026-12-09）：`__lib=ucp&__act=get&username=<URL编码用户名>` 返回该用户对象且 `uid` 正确（实测 `username=月弧` → `uid=553117`），`__output=11`/`8` 均有效。**注意**：返回的 `username` 字段被服务端匿名化为 `UID<uid>`（`"UID553117"`），故 username 反查只能用于取 uid，不能用于回显用户名。若未来遇到 `username` 形态链接，可据此解析出 uid 再站内化。

**客户端实现要点（NGA-WEB-VITE）**：权限页 HTML 需在渲染前把用户中心链接的 href **改写为站内路由** `/user/:uid`（而非仅在点击时拦截），这样「复制链接地址 / 在新标签页打开 / 右键→在新标签页打开」拿到的也是站内地址。实现见 `NGA-WEB-VITE/src/utils/userLinks.ts`（`rewriteUserCenterLinks`）与 `src/components/PrivilegeDialog.vue`。

**错误**：错误形态实测：**fid 不存在时返回 HTTP 404**（非 200），响应体为 `{"error":["56:版面ID<fid>不存在",null,null],"data":{"__MESSAGE":[56,"56:版面ID<fid>不存在",null,404]},"time":<ts>}`；`__output=8` 同为 404（响应为 GBK 字节直出，`error` 为对象形态 `{"0":"56:版面ID<fid>不存在",...}`）。**缺 `fid` 参数时为 HTTP 200**，响应体 `{"error":["参数错误"],"time":<ts>}`（`__output=8` 同为 200，`error` 为对象形态 `{"0":"参数错误"}`）。⚠️ 见 `00-conventions.md` 9.25.3 与 `implementation-differences.md` 的 T6：既有文档曾记「HTTP 200」，实测为 404，客户端不可依赖状态码区分「参数错误」与「版面不存在」——两种情形的错误文案都在响应体的 `error[0]` / `error.0` 里。

**Kotlin 实现（2026-12-15）**：`TopicListApi.viewPrivilege(fid)` → `DecodeMode.UTF8` + `Envelope.parse(raw).requireOk(raw)`，返回 `PrivilegePage`：

- `data` 三种形态都吃：`JsonArray<JsonString>`（拼接所有片段）、单个 `JsonPrimitive` 字符串、**缺失**（→ 空页，不抛）。
- 分段：`h4.til` 切节；无 `h4` 时整段作一节，标题固定「版面权限」；只含空标题 + 空正文的占位节丢弃。
- 文本归一：去标签、`<br>` 换行、HTML 实体**两遍**解码（先解成数字实体再解成字符）。
- **`fid` 可以是负数**（游戏版：`少前2：追放` `-195362`、`汽车俱乐部` `-343809`），判「无效 fid」只能写 `fid == 0`；`56:` 这类 2 位业务码在 App 侧 `ErrorText.stripServerCode()` 也要能剥掉（正则 `\d{1,4}`）。

### 7.1 发布主题声望条件、uid 派生名与基线数据（`[实测 + 设计]` 2026-12-31）

1. **条件语法（`[实测]` 全量 376 个有效版面）**：`view_privilege` 权限页「满足以下条件可以发布主题」段（标题含「可以发布主题」即可）里的声望要求形如 ``声望`名称(kind)`不少于门槛``；同一段可有多条（AND 关系，实测 5 个版面存在多个声望条件或组合门槛，如 `fid=-61285727` 为 `[[91,-500],[-61285727,0]]`）；门槛可为负数（实测分布以 `-500`、`0`、`1` 为主，最低 `-2000`）。操作符「大于 / 超过 N」按 `门槛 = N + 1` 归一到「不少于」。不同版面可共用同一声望种类 ID。
2. **uid 派生个人声望名**：`kind < 0` 且名称匹配 `^用户.*\((\d+)\)的声望$`、数字部分等于 `-kind`（如 `用户笨猫汤(61285727)的声望(-61285727)`）属于按 uid 派生的个人版面声望名：**不写入种类名缓存、不持久化**，展示时按 `uid = -kind` 查用户名并拼回 `用户{username}({uid})的声望（{kind}）`；`__U.__REPUTATIONS` 同步过滤此类名称。人工确认内置 `61 = N币`。
3. **扫描脚本与仓库兜底数据**：`NGA-WEB-API/scripts/fetch_forum_privilege.py` 先 `get_all_forums`（`__output=11&__inchst=UTF8`）取版面索引（剔除合集去重后 376 个），再逐个请求 `thread.php?fid=<fid>&__output=11&__inchst=UTF8` 取 `__F.sub_forums` 并 BFS 展开补齐索引（排除合集：key 以 `t` 开头或 `bit & 16`；实测 `get_all_forums` 漏掉 298 个子版面，4 层收敛共 684 个目标；匿名 14 个版面 403「未登录」时用环境变量 `NGA_COOKIE` 的 Cookie 重试一次、仍失败放弃，见 `00-conventions.md` §9.72），最后带 1.5s + jitter 单线程限流遍历全部目标的 `view_privilege`；首轮 376 版实测 376/376 HTTP 200、410=0、重试=0、总耗时约 709s（单请求 avg 215ms / p95 541ms / max 3.4s），全部版面都有「可以发布主题」段，335 版有要求（340 条，其中 5 版为多条件）、仓库保存 242 个非派生种类 ID（要求中出现 265 个种类 ID，含 24 个 uid 派生个人声望种类，派生名不入库）。GitHub Actions `.github/workflows/forum-privilege-sync.yml` 每周同步（`timeout-minutes: 90`，Cookie 取 `secrets.NGA_COOKIE`）：
   - `NGA-WEB-API/data/forum-privilege.json`：`{version:1, generatedAt, counts:{forums,withRequirement,kinds,subForums}, kinds:{kind:name}, forums:{fid:[[kind,threshold],...]}}`（`forums` 无要求版面不入、`forumNames` 仅收录 `forums` 中出现的版面且以 `get_all_forums` 名优先、子版面名补缺；`subForums` 为子版面补充的版面数）；内容不变时保留旧 `generatedAt`；
   - `NGA-WEB-API/data/forum-privilege-raw.csv`：`fid,forum_name,topic_section`（原始文本仅保留用于解析的「满足以下条件可以发布主题」段，留档备查）。
4. **客户端契约**：两端解析口径一致（Kotlin `PrivilegePage.forumReputationInfo()` / TS `parseForumReputationFromHtml`）：只把标题含「可以发布主题」段的条件作为发布主题门槛，种类名从整页条件收集并跳过 uid 派生名。读取采用「基线 + 本地观察覆盖」：覆盖层同 fid 新观察值覆盖旧值（空列表也覆盖，表示门槛取消），读取时覆盖层优先、基线兜底；权限弹窗加载成功即顺手写入。Web 基线在构建时导入 JSON，覆盖层写 localStorage `nga-next:forum-reputation-cache`（JSON 经 gzip + base64 压缩，不支持 `CompressionStream` 时退化 `raw:` 原文）；Android 基线经 Gradle `syncForumPrivilegeAsset` 复制进 assets（`forum-privilege.json`），覆盖层写独立 MMKV `forum_reputation`，并在 `NgaApp` 启动时注入种类名基线（`ReputationKindStore.setBaseline` + 内置 61）。

## 8. 搜索用户发布的主题 `[权威]`（Kotlin 无对应方法）

- 官方 JS：搜索分支 `au` 生成 `/thread.php?__inchst=UTF8&author=<encodeURIComponent(k.value)>`；`commonSpec.js:1205-1211`。
- 注意参数名是 **`author`**，不是 `authorid`；数字用户名需前置 `\`；`commonSpec.js:1321`。
- Kotlin `TopicListApi.kt` 无 `author` 参数。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `author` | string | 是 | query（官方 action） | URL 编码的用户名或 UID；数字用户名前缀 `\` | — | 用户发布的主题 | `[权威]` `commonSpec.js:1210,1321` | 已确认 |
| `__inchst` | string | 否 | query | `UTF8` | — | 官方该分支显式写入 | `[权威]` `commonSpec.js:1210` | 已确认 |
| `fid` / `stid` / `content` / `recommend` | 见 #3 | 否 | query | 同搜索表单拼接规则 | — | 可继续追加 | `[权威]` `commonSpec.js:1214-1249` | 同 #3 |

请求示例（静态推导）：

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  'https://bbs.nga.cn/thread.php?__inchst=UTF8&author=<URLENCODED_NAME_OR_UID>&__output=11'
```

响应示例（**`[实测]` 2026-12-07**，`author=<数字UID>&__output=11`）：同 #1 结构，33 条、`__ROWS=257`，`__T` 项多出 `parent` 字段。

`[实测] 2026-12-10` 补充（`__output=8`，`authorid=` 形态，客户端「楼层用户下拉 → 用户主题/本版主题/本版精华」）：

- **匿名作者的 `author`/`authorid` 都是 `#anony_<hex>` 字符串**（实测 `fid=-7` 首页 `tid=48071901`：`"author":"#anony_d336230eb421f412160655e58c448a62"`、`"authorid":"#anony_d336230eb421f412160655e58c448a62"`）——`authorid` 并非恒为数字，解析时不能 `Number()` 强转（会得到 `NaN`）；匿名名需按 `read.php` 同一套 `#anony_<hex>` → 中文匿名名算法换算，列表与详情才会显示同一个名字。

- `thread.php?authorid=10000004` → 200、`__ROWS=386`、33 行、`__F` 为**空对象**（作者检索不带版面信息）；
- `thread.php?authorid=666120&fid=7` → 200、`__ROWS=147`、35 行（版内主题）；
- `thread.php?authorid=666120&fid=7&recommend=1` → 200、`__ROWS=8`（版内精华，`recommend=1` 生效）；
- `thread.php?authorid=666120&fid=7&order_by=postdatedesc` → 200，`order_by` 在作者检索下同样可用；
- 检索类请求有频率限制：短时间连发返回 `error.0 = "2048:服务器忙,请稍后重试"`，需间隔重试（与关键字搜索同源限流）。
- **作者检索行的 `fid` 不保证在 `nga_index` 里**（`[实测]` 2026-12-27，uid=43156936 / 67176872）：合集内子版面 `fid=510495`（`thread.php?fid=510495` 的 `__F.name="国服"`）、`510552`（"提问求助"）缺失于索引；专区类负 fid `-195362`（`__F.name="少前2：追放"`）也不在索引。此时行内 `parent[2]` 是合集名（如 510495 的 `parent={"0":510495,"1":44042169,"2":"国服讨论合集"}`）或直接缺失（-195362 的回复行），**不能当版面名**；版面名一律按 `thread.php?fid=<fid>` 的 `__F.name` 解析（正负 fid 均可用，不要先把负 fid 当 `stid=-fid` 查）。详见 `00-conventions.md` §9.65。

---

## 9. 搜索用户回复 `[权威]`（Kotlin 无对应方法）

- 官方 JS：菜单“我的回复”链接 `/thread.php?searchpost=1&authorid=<UID>`；`commonSpec.js:1665`。只读主题页菜单也见 `/thread.php?searchpost=1&authorid={pAid}&fid={fid}`；`read.js:3092`。
- Kotlin `TopicListApi.kt` 无 `searchpost` 参数。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `searchpost` | integer | 是 | query | `1` | — | 搜索回复而非主题 | `[权威]` `commonSpec.js:1665` | 已确认 |
| `authorid` | integer / long | 是 | query | 用户 ID | — | 目标用户 | `[权威]` `commonSpec.js:1665` | 已确认 |
| `fid` | integer / long | 否 | query | 版面 ID | — | 版内回复过滤；只读页菜单带该值 | `[权威]` `read.js:3092` | 是否必需待确认 |
| `page` | integer | 否 | query | 页码 | 页 | 通用分页参数 | `[权威]` `common.js:4758` | 已确认通用形式 |

请求示例（静态推导）：

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  'https://bbs.nga.cn/thread.php?searchpost=1&authorid=<UID>&fid=<FID>&page=<PAGE>&__inchst=UTF8'
```

响应示例（**`[实测]` 2026-12-07**，`searchpost=1&authorid=<UID>&fid=<FID>&__output=11`）：`__T` 项实测字段含 `__P` 与 `modstat`（静态推导的 `__P` 得到确认）；另注意 `__ROWS` 实测为 `null`（回复搜索不提供总数）。请求中省略 `fid` 未单独复测。

`[实测] 2026-12-10` 补充（`__output=8`，客户端「用户回复 / 本版回复」）：

- `thread.php?authorid=666120&searchpost=1` 与 `&fid=7` 均 200；`fid` 省略时返回全站、带上后**确实收敛到该版面**（行内 `fid` 全为 7）；
- `__ROWS` 缺失、`__T__ROWS` 只是本页条数（实测 19），分页总数需客户端按「已知页 + 是否满页」推下界；
- `__P` 结构：`{tid, pid, authorid, type, postdate, subject, content}`，`content` 为**命中那条回复的 BBCode 原文**（含 `<br/>` 换行、`[quote]` 等），可直接渲染并把 `pid` 交给 `read.php?pid=&to=1` 定位；
- 同一主题多条回复会各出一行（`tid` 重复），列表需按 `tid` 去重；
- 限流同上：连发返回 `2048:服务器忙,请稍后重试`。

`[实测] 2026-12-17` 口径修正（本版筛选）：**`fid` 必须接受负数**（如大漩涡 `-7`、个人版面 `-10000004`），只有 `fid == 0` 才视为未限定；客户端此前按 `fid > 0` 判断会把绝大多数正式版面的「本版主题 / 本版精华 / 本版回复」入口与 `fid` 参数一并吞掉。`thread.php?authorid=…&searchpost=1&fid=-7` 与 `recommend=1` 均有效。

---

## 10. 我的主题 `[权威]`（Kotlin 无对应方法）

- 官方 JS：菜单链接 `/thread.php?authorid=<UID>`；`commonSpec.js:1613`。
- Kotlin `TopicListApi.kt` 无 `authorid` 参数。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `authorid` | integer / long | 是 | query | 用户 ID | — | 只看该用户主题 | `[权威]` `commonSpec.js:1613` | 已确认 |
| `page` | integer | 否 | query | 页码 | 页 | 通用分页参数 | `[权威]` `common.js:4758` | 已确认通用形式 |

请求示例（静态推导）：

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  'https://bbs.nga.cn/thread.php?authorid=<UID>&page=<PAGE>&__inchst=UTF8'
```

响应示例（**`[实测]` 2026-12-07**，`authorid=<数字UID>&__output=11`）：与 #8 `author=<同UID>` 返回完全一致（33 条、`__ROWS=257`、字段含 `parent`）。

---

## 11. 合集精华区 `[权威]`（Kotlin 枚举未覆盖 `content=36`）

- 官方 JS：`__API.digest(fid, stid)` 在 `stid` 非空时返回 `/thread.php?key=&content=36&stid=<STID>`；`common.js:166-168`。
- Kotlin 的 `colSearch` 可表达 `key`/`stid`/`content`，但 `SearchContent` 枚举仅 `1`/`8`，不能直接表达 `36`；`SearchContent.kt:14-19`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `key` | string | 是（官方传空串） | query | 空串 | — | 合集精华区固定写法 | `[权威]` `common.js:168` | 已确认 |
| `content` | integer | 是 | query | `36` | — | 合集精华区 bit 组合 | `[权威]` `common.js:168` | 位义待确认 |
| `stid` | integer / long | 是 | query | 合集 ID | — | — | `[权威]` `common.js:168` | 静态推导 |
| `page` | integer | 否 | query | 页码 | 页 | 通用分页参数 | `[权威]` `common.js:4756` | 已确认通用形式 |

请求示例（静态推导）：

```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  'https://bbs.nga.cn/thread.php?key=&content=36&stid=<STID>&page=<PAGE>&__inchst=UTF8'
```

响应示例（**`[实测]` 2026-12-07**）：`key=&content=36&stid=<STID>` 返回 200 正常合集页面（官方 HTML 形态）；`content=36` 被服务端接受，未返回错误。

---

## 待确认项

> 2026-12-07 只读实测后更新：原 9 条中第 1、9 条已解决；其余维持，另新增实测观察项。

1. ~~官方列表链接/表单未显式传 `__output`；Kotlin 默认补 `11` 是否与服务端缺省输出一致未验证。~~ **已实测**：`__output=11` 有效（JSON），缺省返回完整 HTML 页面，两种形态均可正常获取数据；"一致"应理解为"两种输出模式"，而非语义等价。
2. 官方搜索表单部分分支设置 `fo.method='post'`，但参数位于 `fo.action` 查询串；Kotlin 一律 GET，服务端是否两种位置都接受未验证。（`[实测]` GET query 形式可用）
3. `content` 的完整 bit 定义。官方 `sop` 可见 `1/2/4/8/32/16384/32768` 及合集 `36` 写法；Kotlin 仅定义 `1`/`8`。`[实测]` `36` 在合集场景被服务端接受。
4. `order_by` 在 `stid` 合集列表/搜索场景下是否生效；`[实测]` 请求被接受（200），但排序效果未逐条比对。
5. `forumRecommend` 官方额外携带 `admin=1`，其权限含义和是否必需未确认。`[实测]` 省略 `admin=1` 与 `order_by` 均可正常返回（Kotlin 形态有效）；`admin=1` 含义仍未确认。
6. `author=` 与 `authorid=` 两个用户过滤参数能否互换；`[实测]` 数字 UID 下两者返回完全一致；用户名场景（含数字用户名 `\` 前缀）仍未复测。
7. `searchpost=1` 是否需要 `fid`，以及返回 `data.__T[].__P` 的稳定字段集合。`[实测]` `__P` 与 `modstat` 确认存在；`fid` 必需性与 `__P` 完整字段集未确认；另观察到 `__ROWS=null`。
8. `fid` 多值上限：官方勾选版面分支截取前 5 个，但服务端硬上限未确认。
9. ~~本文未做网络请求~~。**`[实测]` 2026-12-07 已覆盖 #1/#2/#3/#4/#5/#7/#8/#9/#10/#11 的只读请求（含 `__output=11` 与官方形态对照）；#6 通用聚合方法未单独实测（无新增服务端契约）**。
10. **`[实测]` 2026-12-09 合集定位参数已确认**：`thread.php` 定位合集只能用独立的 `stid=` 参数；
    `fid=t<stid>` 报「2048:参数错误 (fid)」、`fid=<stid>` 报「56:版面ID<stid>不存在」。
    完整实测矩阵与官方 JS 依据见 §4.1 与 `00-conventions.md` §9.23.1。

---

## 12. 2026-12-14 实测补充（Android 客户端直连，游客 + 两个登录账号）

本节结果与 `00-conventions.md` §9.51 对应，都是**解码与行解析**层面的硬约束：

1. **可见性三档**：`fid=7` 游客 200（响应无 `__CU`）；`fid=-7` 游客 **403**，body 仍是 JSON `{"error":["1:未登录","<br/><a …>[登录]</a>"]}`，`Content-Type: text/json; charset=UTF-8`；带 Cookie 的两个账号（10000001 / 10000003）均 200。客户端应把「403 + `error[0]` 前导码 1」归为**未登录**，引导登录而不是抛通用错误。
2. **响应是真 UTF-8**：按 GB18030 解会得到 `娴嬭瘯鐗堥潰`。`__output=11` 端点不能用默认 GB18030 解码。
3. **`__T` 条数 > `__T__ROWS_PAGE`**：实测 39 vs 35（置顶 + 合集镜像），不能拿容量反推条数。
4. **`topic_misc` 可能整页是 `null`**：新响应 34/39 行为 `null`，`topic_misc_var` 也可能完全不出现。声明成非空字段时必须开 `coerceInputValues`，否则该行 decode 失败被 `mapNotNull` 静默丢弃（实测只剩 5 行）。
5. **合集行靠 `parent` 识别**：`parent` 只有 `{"0":fid,"2":名}`（**无 `[1]` colTid**），且行自身 `fid` 是子版面 fid（`-343809` 汽车俱乐部），不是当前版面。
6. **`topic_misc` 编码**：base64（无 padding，需补齐），每 5 字节一组 `[字段号, 4 字节大端值]`；字段 1 字体位、2 合集 id、3 其它（实测 255 / 310 / 510539）。`AgLQUfU` → 2 = 47206901。

---

## 13. 2026-12-14 实测补充：分页深度与「末页」判定

Android 客户端做无限滚动时踩到的四条，**直接影响是否还能继续翻页，不能靠直觉**（样本 `fid=7`，游客 UA `NGA_WP_JW`）：

1. **`__ROWS` 是版面主题总数，不是本页/可翻页条数**：`fid=7` 实测 `__ROWS=3770576`，而每页只回 35 条左右。拿 `已加载条数 < __ROWS` 当「还有下一页」永远成立，等于放弃末页判定。
2. **本页行数少于 `__T__ROWS_PAGE` 不代表末页**：连续抓 `page=1..8` 得到 `48 / 40 / 35 / 35 / 35 / 34 / 35 / 34` 行，第 6 页只有 34 行、第 7 页又回到 35 行（条数随置顶、合集镜像、被过滤行浮动）。按「< 35 就停」会在第 6 页误判结束。
3. **page 超出可翻页深度时 `__T` 为 JSON `null`**：`page=300` 返回 `{"data":{...,"__T":null}}`，`__ROWS` 仍是 3770576。这是**正常空页**，要返回空列表让调用方收尾，不能抛解析失败（`jsonArray` 直接取会抛异常）。
4. **跨页会重复带同一主题**：第 7 页有 1 条 `tid` 与前面页重复（置顶/镜像行为）。客户端合并分页结果时必须按 `tid` 去重，否则列表 key 冲突。

**结论**：唯一可靠的末页信号是「服务端返回 0 行」（即 `__T` 为 `[]` 或 `null`）。实现落点：`TopicListPage.rawRowCount`（`__T` 原始行数，含被模型丢弃的行）+ `TopicListApi` 对 `__T: null` 的容错。

---

## 14. 2026-12-14 实测补充：精华两套入口的游客态与 `__T` 双形态

Android 客户端实现 4.3（版面精华）/ 4.7（合集精华）时补测（游客，无 Cookie，UA 为桌面 Chrome）：

1. **版面精华游客不可用**：`thread.php?fid=7&recommend=1&__output=11&__inchst=UTF8` → HTTP 200 + `{"error":["15:访客不能直接访问","<br/><script>…"]}`。与普通列表 `fid=7` 游客 200（§12 第 1 条）不同——**`recommend=1` 是鉴权后的入口**，客户端遇到「15:」要按未登录引导而不是普通错误。
2. **合集精华走搜索语义**：`thread.php?stid=35925536&key=&content=36&__output=11&__inchst=UTF8` → HTTP 200 + `{"error":["2048:注册用户/威望大于0方可使用搜索",null,null],"data":{"__MESSAGE":{…}}}`。即 `key`/`content` 一旦出现就进入搜索分支，**游客不可用**；`2048` 文案由服务端原样下发（与 §3 的搜索鉴权同源）。
3. **`__T` 有两种形态**：`__output=11` 为数组；`__output=8` 为数字键对象（与 web-vite `normalizeTopicRows` 一致）。`__output=11` 路径本轮**未**验证 `content=36` 的返回（需登录态），实现上沿用 `11` 以对齐其余 thread.php 请求；若真机上合集精华空列表，优先按 §9.18.1 改用 `__output=8 + GB18030` 复核。

---

## 15. 2026-12-24 实测补充：镜像主题行的识别（`quote_from`，非 `type` 位）

实测：`thread.php?fid=-61285727&page=1&order_by=lastpostdesc&__output=8`（经本机 nginx 代理，登录态不改变行形态）。

1. **镜像行样本**：`__T` 第 1 页存在 `{"tid":48127248,"fid":-61285727,"quote_from":48081424,"subject":"[银色黎明裁判所 - Judicatory of Argent Dawn][公告]  手游瓜事件版面改版公告暨声望放回","type":134221824,...,"tpcurl":"/read.php?tid=48081424"}`。
2. **镜像没有专属 `type` 状态位**：`type=134221824` = 位 27（`134217728`，官方 `TMB` 第 8 项「内容 / 主题列表中显示最近回复」）+ 位 12（`4096`），与镜像无关；同页其他非镜像行也带位 27（如 `type=134217824`），**不能拿 `type` 判断镜像**。
3. **识别依据是 `quote_from > 0`**：行自身 `tid`（48127248）是镜像主题 id，`quote_from`（48081424）是原帖 tid；点击/跳转应使用 `quote_from`。官方 `forum.js:402/446-449` 同样以 `quote_from` 决定链接与「镜像」标签（灰色 `#909090`）。
4. **原帖侧的反向字段是 `quote_to`**：`read.php?tid=48081424&__output=8` 的 `__T` 为 `fid=10, quote_from=0, quote_to=48127248`；镜像行 `read.php?tid=48127248` 的 `__T` 为 `fid=-61285727, quote_from=48081424, quote_to=""`。主题列表行（`thread.php` `__T`）只带 `quote_from`，不带 `quote_to`。
5. **标题前缀**：服务端会给镜像行的 `subject` 前缀源版面名 `[<源版面名>]`（上例 `[银色黎明裁判所 - Judicatory of Argent Dawn]`），客户端原样展示即可。

