# 实现差异与待确认清单

> 状态：初版汇总完成（全局差异 + 4 组接口差异 + 待确认项）
> 证据标记：`[权威]` 官方 JS；`[次要]` Kotlin 参考实现；`[实测]` 本地只读请求；`[待确认]` 需开发或线上进一步确认。

## 1. 全局差异（已确认）

| 编号 | 主题 | 官方 JS 观察 | Kotlin 参考实现 | 处理结论 | 来源 |
|---|---|---|---|---|---|
| D1 | `__output` 默认值 | 大量请求显式使用 `3`；`1`、`2` 也有使用 | 未指定输出模式时自动补 `11` | 不设全局默认值；每个接口分篇记录自身支持值 | `[权威]` `common.js:357,1210`；`[次要]` `QueryParameterInterceptor.kt:20-23`；`[实测]` |
| D2 | `__output=1/3` 解析 | `window.script_muti_get_var_store` 变量包裹；`3` 多一层 HTML | `JsResponseInterceptor` 仅用于资源 JS，不用于 PHP API | 文档要求解包后再解析；制表符需转义 | `[权威]` `lib.js:1106,1123-1124`；`[次要]` `JsResponseInterceptor.kt:20-29` |
| D3 | `__output=1/3/8` 制表符 | `read.php` 响应含未转义制表符 | Kotlin 侧已有 `\t` → `\\t` 处理 | 记录为解析注意项，不改变参考项目代码 | `[实测]`（2026-12-07：`read.php` `__output=8` 的 `alterinfo` 字段实测含未转义 TAB）；`[次要]` `ResponseInterceptor.kt:40`、`ReadResponseInterceptor.kt:25` |
| D4 | `__inchst` 取值 | 自动补 `UTF-8` | 固定 `UTF8` | 两种写法均未观察到解析失败；示例用 `UTF8`，是否完全等价 `[待确认]` | `[权威]` `lib.js:1195-1200`；`[次要]` `QueryParameterInterceptor.kt:18` |
| D5 | `User-Agent` | 浏览器默认 UA | 固定 `NGA_WP_JW` | **`[实测]`（2026-12-07 修正）UA 有实质影响**：`__lib=ucp&__act=get` 浏览器 UA 下 `username` 匿名化为 `UID<uid>` 且响应缺字段，无 UA/curl 503；`NGA_WP_JW` 返回完整信息——**Kotlin 的 UA 选择是必要的**；thread/read 未观察到 UA 依赖。详见 `00-conventions.md` 3.2 |
| D6 | 重定向 | 官方 JS 行为 `[待确认]` | `followRedirects(false)`，保留 302 | 文档中单独标注，不推断服务端意图 | `[次要]` `NgaApi.kt:47` |
| D7 | Cookie 字段 | 浏览器自动携带，未见显式拼接 | 解析 `ngaPassportUid` / `ngaPassportUrlencodedUname` / `ngaPassportCid`，用户名按 GB18030 URL 编码 | Cookie 字段名记为 `[次要]`；文档中只写占位符 | `[次要]` `NgaCookie.kt:30-41,130-132` |
| D8 | 错误信息提升 | 官方 JS 读 `data.__MESSAGE[1]` | Kotlin 提升到顶层 `message` 并清空 `data` | 明确区分"服务端原始字段"和"客户端归一化字段" | `[权威]` `common.js:6713-6714`；`[次要]` `ResponseInterceptor.kt:68-91` |
| D9 | 响应信封 | `3` 脚本包裹、`11` `data`/`time` | Kotlin 模型按 `NgaResponse` 解析 | `12/14` 的 `code`/`result` 信封只按实测记录，不套用 `NgaResponse` | `[实测]`；`[次要]` `NgaResponse.kt:13-20` |
| D10 | 分页 | 观察到 `page`，`__ROWS_PAGE` 等返回字段 | Kotlin 分页模型按接口定义 | 未发现统一 `pageSize`，禁止补默认值 | `[权威]` `common.js:5956` |

## 2. 分组差异

### 2.1 消息 / 通知 / 关注 / 收藏（已汇总）

| 编号 | 文档 | 差异 | 处理结论 |
|---|---|---|---|
| S1 | `MessageApi.md` | 官方 JS 有 `del_topic`，Kotlin 未覆盖 | 写入 `MessageApi.md` 第 10 节，标记 `[权威]`（Kotlin 未覆盖） |
| S2 | `NoticeApi.md` | Kotlin 有 `__act=if`，官方 JS 未见明确证据 | 写入第 2 节，标记 `[次要]`/`[待确认]`，不作为已确认官方契约 |
| S3 | `FollowApi.md` | 官方 JS 有旧版 `get_push`，Kotlin 未覆盖 | 写入第 6 节，标记 `[权威]`（Kotlin 未覆盖），有效性待确认 |
| S4 | `FavorApi.md` | 官方 JS 有旧版 `favorTopic`、`del_folder`，Kotlin 未覆盖 | 分别写入第 2、8 节，标记 `[权威]`（Kotlin 未覆盖） |
| S5 | `FavorApi.md` | 收藏 `opt` 位掩码：官方 JS 用 `1|2`，Kotlin 用 `0/1` | 保留双方取值，标记为差异项；不擅自统一 |
| S6 | `FavorApi.md` | `topic_favor_v2` 的 `action`、`page` 参数在 JS 与 Kotlin 间存在差异 | 在接口分篇中并列记录，标 `[待确认]` |

### 2.2 发帖 / 版面 / 资源（已汇总）

| 编号 | 文档 | 差异 | 处理结论 |
|---|---|---|---|
| P1 | `PostApi.md` | `prepare` 官方 JS 用 `__output=3`，Kotlin 用 `8` | **`[实测]`（2026-12-07）`3` 与 `8` 均被服务端支持且响应结构一致，冲突解除；分篇按两种形态并列记录** |
| P2 | `PostApi.md` | `sendPost` 官方 JS 未传 `__output` | 按 `[权威]` 记录，不补默认值 |
| P3 | `PostApi.md` | `attachDel` 官方 JS 用 `__lib=del_attach&__act=del_attach`，Kotlin 用 `func=delattach` | 两种形态并列，Kotlin 形态标 `[次要]`/`[待确认]` |
| P4 | `ForumApi.md` | 合集参数官方 JS 同时出现 `fid=t<stid>` 与 `stid=<stid>`，Kotlin 独立 `stid` 未被 JS 确认 | 在 `favorAdd`/`favorDel` 中并列记录 |
| P5 | `ForumApi.md` | `blockSubForumList`、`favorList` 仅 Kotlin 有 | 标 `[次要]`/`[待确认]`，不作为已确认官方契约 |
| P6 | `ResourceApi.md` | 静态资源版本 query 为 `scripts.json` 快照；`userImage` 的 `<uploadbase>` 需动态取得 | 记为动态项，`upload` 分支 `__output` 待确认 |
| P7 | `PostApi.md` | `perCheck` 官方 JS 代码被注释 | 仅记 `[待确认]`，不上升为有效接口 |

### 2.3 阅读 / 主题列表（已汇总）

| 编号 | 文档 | 差异 | 处理结论 |
|---|---|---|---|
| T1 | `TopicReadApi.md` | 官方 JS 有 `read.php?lite=js`、`get_report_predef`、`log_post/recommend`、`vote/settle`，Kotlin 未覆盖 | 写入分篇，标记 `[权威]`（Kotlin 未覆盖） |
| T2 | `TopicListApi.md` | 官方 JS 有 `author=`、`searchpost=1&authorid=`、`authorid=`、`content=36` 四类查询，Kotlin 未覆盖 | 写入分篇，标记 `[权威]`（Kotlin 未覆盖） |
| T3 | `TopicReadApi.md` | Kotlin `@Query` 参数位置与官方 POST body 不同；`editHistory` Kotlin 用 GET、官方 JS 用 POST | 并列记录，标 `[待确认]` |
| T4 | `TopicReadApi.md` | `raw=3` 与 `__output=3/11` 是否等价未确认 | 标 `[待确认]`，不合并参数 |
| T5 | `TopicListApi.md` | `content` bit 位完整语义未确认（含 `36`） | 只记录观察到的 `36`，不推导其他位 |
| T6 | `TopicListApi.md` | `view_privilege` 错误状态码：既有文档记「fid 不存在 → HTTP 200」，本轮实测为 **HTTP 404**；且「缺 `fid` 参数 → HTTP 200 +『参数错误』」 | **`[实测]`（2026-12-09）修正**：版面不存在 = 404 +「56:版面ID\<fid\>不存在」；缺参数 = 200 +「参数错误」。**客户端不可依赖状态码区分两类错误**，须读响应体 `error[0]`/`error.0`。详见 `00-conventions.md` 9.25.3 |
| T7 | `TopicListApi.md` | 既有结论「合集 id 塞 `fid` 必报 56」来自**纯列表**场景（`thread.php?fid=<stid>`，无 `key`）；本轮实测在**带 `key` 的搜索上下文**中 `fid=<stid>` 可用，且返回与 `stid=<stid>` 完全一致的 tid 列表 | **`[实测]`（2026-12-09）按场景拆分**：纯列表仍报 56（§4.1 不变）；搜索场景 `fid=<stid>` 可用但**不推荐**——合集 id 放进 `fid` 列表首位仍报错、非首位静默忽略；`stid` 与 `fid` 同时出现时 `stid` 被忽略。客户端统一用独立 `stid=` 且独占，不与 `fid` 混传。详见 `TopicListApi.md` §3.1、`00-conventions.md` 9.28 |
| T8 | `TopicListApi.md` | 服务端文本字段（`subject`/`parent[2]`）带 HTML 实体转义；Kotlin `StrUtils.decode` 用 HTML4 实体集（`unescapeHtml4`）且 `decodeUnicode` 仅识别**十进制**数字实体，ts-nga-local `unEscape` 走 DOM `innerHTML`（HTML5 实体集、识别十六进制） | **`[实测]`（2026-12-09）**：两参考实现语义等价（两遍解码：命名+数字 → 数字），客户端照此实现；实体集取**并集**（额外支持 `&apos;` 与 `&#x27;` 十六进制），解码结果与两者一致。详见 `00-conventions.md` 9.27 |
| T9 | `TopicReadApi.md` §7 | `read.php?pid=<PID>&to=1` 直连官方返回 **HTTP 302** + `Location`；经部署中转链路（nginx `error_page 302 =200 /handle_302`，dev 直连 9081 同样转换）返回 **HTTP 200 JSON** `{"redirect":true,"location":"/read.php?tid=<TID>&page=<N>#pid<PID>Anchor"}`，带/不带 `__output` 与是否带 `tid` 均同形态 | **`[实测]`（2026-12-09）**：Kotlin/ts-nga-local 消费的正是 JSON 形态；web-vite 按 JSON `location` 解析实现站内跳转，**无需 nginx 改动**。详见 `TopicReadApi.md` §7 2026-12-09 补测 |
| T10 | `TopicReadApi.md` §5/§6 | `read.php` 响应的字段结构补充：`__F` **无 `fid`**（版面 id 从 `__T.fid` 取）、`__T` **无 `__ST`**（合集 id 从 `topic_misc` 解包）；无 `__output` HTML 页面内含可解析 JS 埋点（`postArg.setDefault` 参数序 / `__PAGE{0,1,2,3}` / `postArg.proc` 逐楼参数 / `userInfo.setAll` 用户上下文 / `#postcontent<lou>` DOM 正文），正文为渲染后 HTML 非 BBCode | **`[实测]`（2026-12-09）**：web-vite 主题详情页依此实现 JSON 归一与「`__output=8` 截断 → 降级 HTML 解析」双路径。字段结构与埋点明细见 `TopicReadApi.md` §5/§6 2026-12-09 补测 |
| T11 | `TopicListApi.md` §8-§10 | 作者维度检索（`authorid` / `searchpost=1` / `+fid` / `+recommend=1`）在 Kotlin 与官方 JS 中只有零散链接，无参数矩阵 | **`[实测]`（2026-12-10）**：`authorid+fid+recommend=1` 等价「本版精华」；`authorid+searchpost=1[+fid]` 返回「该用户回复过的主题」且每行带 `__P`（命中回复的 BBCode 原文）；作者检索响应的 `__F` 恒为空对象；回复检索 `__ROWS` 缺失。web-vite 以 `/user/:uid/topics|replies` 两条路由承载，明细见 `TopicListApi.md` §8/§9 |
| T12 | NGA-WEB-VITE 渲染层 | 楼层正文 `[img]` 可指向站外图床（如 `i0.hdslb.com`），B 站图床对**任意站外 Referer 返回 403**（无 Referer 才 200） | **`[实测]`（2026-12-10）**：`tid=48071896` 主楼 4 张 B 站 GIF 全部空白；`HEAD` 实测 `Referer=localhost / bbs.nga.cn` → 403、无 Referer → 200 `image/gif`。客户端整站 `<meta name="referrer" content="no-referrer">`（缩略图与预览层同时生效），另把 https 页面上的 `http://` 站外图升级为 https 以避开混合内容拦截 |
| T13 | `TopicReadApi.md` §5 | 既有文档把 `__ROWS` 记为「总回复数」、`__R` 记为本页行，未说明二者在有不可见楼层时如何对齐 | **`[实测]`（2026-12-10）**：`tid=48045991` 第 3 页 `__R` 19 行、`lou` 40..54 后跳到 56；`__ROWS=1399` = 最大 `lou` 1398 + 1（含不可见楼层槽位），分页仍按每页 20 槽位。即 `lou` 是主题内绝对槽位，审核中/不通过/隐藏的楼层不返行但占槽位。web-vite 据此按 `[(page-1)*rowsPage, min(page*rowsPage-1, rows-1)]` 补「该楼层当前不可见」占位；筛选视角（`authorid`/`opt=512`）偏移不同，不套用。**2026-12-17 更正**：筛选视角实测仍按绝对 `lou` 槽位分页（`tid=37938704&authorid=64830256` page1 lou 0,2..19、page2 lou 20,21、`__ROWS=22`；`tid=47523310&authorid=39841854` page1 槽位 0..5 缺 3），应同样按槽位补占位；web-vite 旧逻辑待同步，Android 已改 |
| T14 | NGA-WEB-VITE 渲染层 | 站内图床（`img.nga.cn` 附件/头像、`img4.nga.cn` 静态）是否与 B 站图床一样按 Referer 防盗链、能否站外直接引用，此前未实测 | **`[实测]`（2026-12-10，经可直连网络的云主机 curl）**：`img.nga.cn/attachments/...` 在**无 Referer / `bbs.nga.cn` / `localhost:5173` / `example.com`** 四种情形下**一律 200**（`image/jpeg`，`server: tencent-cos`），也无 `Vary`/`Access-Control-Allow-Origin`（带 `Origin` 请求同样不回 ACAO）；`https` 与 `http` 均 200，`Range` 请求返回 206。结论：站内图床**不做 Referer 防盗链**，整站 `no-referrer` 不会让附件失效，`<img>` 直连可用；但**无 CORS**，`fetch()`/canvas 读像素必须走同源代理（`/static/attach/`、`/static/res/`）。对照 T12：B 站图床恰恰相反（任何站外 Referer 403、只有无 Referer 才 200） |

### 2.4 账号 / 用户 / 道具 / 任务（已汇总）

| 编号 | 文档 | 差异 | 处理结论 |
|---|---|---|---|
| A1 | `ItemApi.md` | 官方 JS 独有 `new`、`code`、`store_sell`、`list_type`、`set_count`、`stack`、`sell`、`give`、`buy_and_use`、`unlock` 等 10 个道具操作 | 写入分篇，标记 `[权威]`（Kotlin 未覆盖） |
| A2 | `UserApi.md` | `info` 官方 JS 有 `lite=js`，Kotlin 用 `__output=8` | 并列记录，标 `[待确认]` |
| A3 | `AccountApi.md` | 屏蔽配置查询/修改官方 JS 用 `__output=3`，Kotlin 用 `8` | 并列记录，标 `[待确认]` |
| A4 | `AccountApi.md` / `UserApi.md` / `ItemApi.md` | 多处 Kotlin 用 GET/query，官方 JS 走 POST 表单 | 按实现分别记录请求方法，标 `[待确认]` |
| A5 | `UserApi.md` | `recentTopic` 仅有注释块证据 | **已解决（`[实测]` 2026-12-11）**：`__output` 必传（`11`=UTF-8 JSON / `8`=GBK JSON，不传回 HTML），`data[0]` 为条目集合、无分页、匿名回空数组；契约见 `UserApi.md` §6 |
| A6 | `MissionApi.md` | 任务用户侧接口与 `check_in` 均无官方 JS 确认 | 标 `[次要]`/`[待确认]` |
| A7 | `AccountApi.md` / `UserApi.md` | `__U[uid].bit` / `bit_data` 的账号状态判定顺序：ts-nga-local `buildAccountStatus` 用 `find((it & bitData) === it)` 按枚举顺序取首个命中，`NUKE(1<<22)` 排在 `LOCK((1<<22)\|(1<<23))` 之前，会把「锁定(注)」误判成 NUKED | **`[实测]`（2026-12-09）**：位语义本身无误（`ucp get` 的 `bit` 与同页 `__U.bit_data` 完全一致，如 uid 64830256 → 38806016、62576158 → 173289989），只需改判定顺序。web-vite `utils/accountStatus.ts` 与 `api/user.ts: accountStatusOf` 统一为「位 24 已注销优先 → `0xE00000` 锁定字段精确组合匹配：仅 22=NUKED、(22\|23)=锁定(注)、(21\|23)=锁定(广)、仅 23=锁定(安)、(21\|22)=锁定(安)」，两处结果一致；参考实现的 `find` 顺序差异登记于此，不回改参考项目 |
| A7 | `ItemApi.md` | Kotlin `@Join` 分隔符与 `ItemUseArg` 格式未独立验证 | 标 `[次要]`/`[待确认]` |
| A8 | `UserApi.md` / NGA-WEB-VITE | `NGA-WEB-VITE/src/views/UserCenterView.vue:64` 把 `newpm` 显示为「未读私信」 | **`[实测]`（2026-12-09）证伪**：`newpm` 仅为「是否有新私信」0/1 标志，非未读数、非发起配额（见 `00-conventions.md` 9.19、UserApi.md #3）。客户端已移除该展示项 |

## 3. 待确认项汇总

### 3.1 消息 / 通知 / 关注 / 收藏

- `raw=1/3` 与 `__output` 的等价关系。
- Kotlin 默认补 `__output=11` 与官方 JS 显式 `3/8` 的差异。
- `noti` 的 `__act=if` 缺少官方 JS 证据。
- `time_limit` 单位与 `lastgettime` 语义。
- 关注旧版 `get_push` 是否仍有效。
- 收藏 `opt` 位掩码（JS `1|2` vs Kotlin `0/1`）。
- `topic_favor_v2` 的 `action`、`page` 差异。

### 3.2 发帖 / 版面 / 资源

- `prepare` 的 `__output=3`（JS）与 `8`（Kotlin）何者为准。
- `sendPost` 是否需要显式 `__output`。
- `attachDel` 的 `func=delattach` 是否仍有效。
- 合集参数 `fid=t<stid>` 与独立 `stid` 的等价关系。
- `blockSubForumList`、`favorList` 的官方 JS 调用入口。
- 静态资源版本 query 的时效性；`userImage` 的 `<uploadbase>` 获取方式与 `upload` 分支 `__output`。
- `perCheck` 是否为当前有效接口。

### 3.3 阅读 / 主题列表

- `raw=3` 与 `__output=3/11` 是否等价。
- `HTML_MODE` 是否为服务端参数。
- Kotlin `@Query` 与官方 POST body 参数位置差异；`editHistory` 的 GET/POST 差异。
- `read.php` 上 `__output=8` 是否为官方契约。
- `page='e'` 的语义。
- `view_edit_bakup` 在主楼时 `tid/pid` 的必填组合。
- `content` 完整 bit 位语义（含 `36`）。
- `author=` 与 `authorid=` 是否可互换。
- `searchpost=1` 是否必须带 `fid`。

### 3.4 账号 / 用户 / 道具 / 任务

- `raw=1/3` 与 `__output` 的关系。
- 多处 Kotlin GET/query 与官方 JS POST 表单的差异。
- `info` 的 `lite=js` 与 Kotlin `__output=8`；屏蔽配置查询 `__output=3`（JS，`[实测]` 可用）与 `8`（Kotlin）的形态对照仍未实测。
- `[实测]` 2026-12-11 已解决：`recentTopic`（`__lib=load_topic&__act=load_topic_by_uid`）`__output` 必传，`11`/`8` 分别给 UTF-8/GBK JSON，不传回整页 HTML；`data[0]` 即条目集合、`page` 无效（全量返回）、匿名回空 `[[ ]]`（`UserApi.md` §6）。
- 任务用户侧接口与 `check_in` 缺少官方 JS 确认（`check_in` Kotlin 形态已实测可达，见 9.7/9.8）。
- Kotlin `@Join` 分隔符仍未从依赖库确认；`ItemUseArg` 对人道具 `arg`=uid 已实测（9.9/9.12）。
- `[实测]` 新增差异：`stack` 为全库同类合并且原 id 不可复原（9.11.1/9.12）；`set_count` 普通账号报"权限不够"（9.12）；`set_sign` 读原文正确形态为 GET + `uid` + `opt` 槽位 + `__output=3`（9.11.2 修正，POST `raw=3` 疑似走缓存）。
- `[实测]` 2026-12-11：`set_sign get_edit`（签名图片）对普通账号返回 `权限不够` —— 该功能比签名文本更受限，客户端按不可用降级。
- `[实测]` 2026-12-11（客户端部署差异）：部署用中转端点（`47.120.45.174:9081/api-1`）对 **GET 读接口**按 `X-Nga-Account` 组装 Cookie，但对 `post.php` 的 **POST 写请求不注入登录态**（`2048:你没有登录`）；同一请求带 `Cookie` 头才返回真实业务结果。故 web-vite 新增 `/nga-write` 转发（`vite.config.ts` 中间件 + `api/http.ts` 的 `WRITE_BASE`），写请求与读请求分离。
- `[差异]` `[iframe]` B 站：官方 `checkIframeTable`（`commonSpec.js:1000`）只白名单 `wow.178.com` / `challonge.com` / `music.163.com`，**不含 bilibili**；web-vite 按用户要求扩展为 B 站链接（`www.bilibili.com/video/BV|av`、`player.bilibili.com/player.html?bvid=|aid=`、`b23.tv`）改走 `BiliEmbed` 播放器，并支持 `[iframe=W,H]` 尺寸（官方钳制：宽>1000→100%，高>2000→500px）。

## 4. 汇总统计

| 分组 | 文档 | 接口数 |
|---|---|---:|
| 阅读 / 主题列表 | `TopicReadApi.md`、`TopicListApi.md` | 27 |
| 发帖 / 版面 / 资源 | `PostApi.md`、`ForumApi.md`、`ResourceApi.md` | 30 |
| 消息 / 通知 / 关注 / 收藏 | `MessageApi.md`、`NoticeApi.md`、`FollowApi.md`、`FavorApi.md` | 28 |
| 账号 / 用户 / 道具 / 任务 | `AccountApi.md`、`UserApi.md`、`ItemApi.md`、`MissionApi.md` | 45 |
| **合计** | 13 份接口文档 | **130** |

> 统计来自各子代理回报；所有接口均为静态源码证据，不代表线上实测结果。
