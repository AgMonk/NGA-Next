# PostApi（发帖/回复/附件）

> 对应 Kotlin 文件：`<本地源码>/kotlin/nga-web-api/src/main/kotlin/com/gin/nga/api/PostApi.kt`（`PostApi.kt:30-198`）
> 主要官方 JS 来源：`NGA-OFFICIAL-JS/data/common.js:157-160,336-349,415-460,462-465,526-528`、`post.js:63-69,819-1000,2261-2263,2794-2870,2980-3041,3134-3190,3224-3309,3366-3441,3527-3542,3631-3766`、`bbscode.js:4852-4854`；`scripts.json:8` 给出 `post` 脚本入口。
> 来源标记：`[权威]` 官方 JS；`[次要]` Kotlin；`[实测]` 本地只读请求；`[待确认]` 证据不足。**2026-12-07 已实测 `prepare`（reply/modify 双动作、`__output=3/8` 双形态）、`sendPost`（reply/modify 均成功）、`attachUpload`（上传成功）与 `attachDel`（时限/清理两种错误形态）**，在用户授权的主题 `tid=【已抹除】` 中执行；**2026-12-08（9.14/9.15 节）已实测 `prepare` 的 `action=new`/`action=quote` 双动作、`sendPost action=new` 成功形态（error.__MESSAGE + tid[2]）与 `topicKey`（`__output=8` 有效）**；`getRecentAttach` 等辅助接口未实测。

## 接口清单

| # | 接口 | 方法 | 路径 | 来源 | 契约状态 |
|---:|---|---|---|---|---|
| 1 | 发帖准备 `prepare` | POST | `/post.php` | `[权威]` + `[次要]` | JS `__output=3`、Kotlin `__output=8`；冲突已记录 |
| 2 | 正式发帖 `sendPost` | POST | `/post.php` | `[权威]` + `[次要]` | reply/modify 已实测成功（9.2 节）；JS 未传 `__output` |
| 3 | 附件上传 `attachUpload` | POST | `<attach_url>`（`attach.php` 或准备响应 `attach_url`） | `[权威]` + `[次要]` | 已实测（9.5/9.6 节）；`__output=1` |
| 4 | 附件删除 `attachDel` | POST | `/nuke.php` | `[权威]` + `[次要]` | JS 形态已实测（9.5/9.6 节）；Kotlin `func=delattach` 形态未测 |
| 5 | 主题分类 `topicKey` | GET | `/nuke.php` 或缓存 JS | `[权威]` + `[次要]` | JS 用 `raw=1`，Kotlin 用 `__output=8` |
| 6 | 最近附件 `getRecentAttach` | POST | `/nuke.php` | `[权威]` + `[次要]` | `__output=3` |
| 7 | PHP rawurlencode `phpRawurlencode` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | `raw=3` |
| 8 | 发帖提示 `getPostHint` | GET | `/nuke.php` | `[权威]` + `[次要]` Kotlin 已覆盖 | JS `raw=1`；Kotlin `__output=8` |
| 9 | 发帖验证码 `perCheck` | POST | `/nuke.php` | `[待确认]`（JS 代码被注释，不实现） | 不作官方契约 |

公共鉴权：浏览器由 Cookie 自动携带；示例统一使用占位符 `ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>`（`00-conventions.md:31-44,173-176`）。`__inchst` 在 UTF-8 页面由 JS 自动补 `UTF-8`（`[权威]` `lib.js:1195-1200`），Kotlin 固定 `UTF8`（`[次要]` `QueryParameterInterceptor.kt:18`）。

错误形态：官方 JS 先检查 `error[1]`，再回退 `error[0]`；无 `data` 显示 `no data` / `ERROR NO DATA`；加载失败显示 `ERROR REQUEST` / `SERVER_RETURN_<status>`（`[权威]` `lib.js:367-399,1121-1153`）。发帖准备另有 `data.__MESSAGE[1]` 分支（`post.js:2800-2804`）；正式发帖用 `data.__MESSAGE` 承载成功提示与跳转地址（`post.js:3690-3725`）。Kotlin 的顶层 `message` 是客户端归一化字段，不是服务端原始契约（`[次要]` `ResponseInterceptor.kt:68-91`）。

---

## 1. 发帖准备 `prepare` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:336-349`（`__API.postGet`）、`post.js:2794-2870,3003-3041,3463-3482`；`[次要]` `PostApi.kt:41-50,77-128`。
**请求**：`POST /post.php`；Kotlin 为 `@POST(post.php)`，参数走 `@Query`。JS 通过 `doRequest` 的 `{u,a}` 形式提交表单（`lib.js:1093-1109,1192-1231`）。
**`__output`**：`[权威]` `common.js:341` 明确 `__output:3`；`[次要]` Kotlin 用 `__output=8`（`PostApi.kt:42,61,80,100,120,146`）。官方契约值记为 `3`；`8` 为 Kotlin 侧行为，不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `action` | string | 是 | query | `new` / `reply` / `quote` / `modify`；JS 另把 `replyblank` 归一为 `reply` | — | 发帖动作 | `[权威]` `post.js:63-67,2794-2795,3281-3282`；`[次要]` `PostApi.kt:44`、`PostAction.kt:12-35` | 静态推导 |
| `fid` | long | 条件必填 | query | 版面 ID；发布新主题时必填 | — | JS `postGet` 总是传（空则空串） | `[权威]` `common.js:343`、`post.js:3306-3307`；`[次要]` `PostApi.kt:45,66` | 静态推导 |
| `stid` | long | 否 | query | 合集 ID | — | JS `postGet` 支持 | `[权威]` `common.js:346`、`post.js:3027-3028`；`[次要]` `PostApi.kt:46,67` | 静态推导 |
| `tid` | long | 条件必填 | query | 主题 ID；非新主题时必填 | — | JS `postGet` 支持 | `[权威]` `common.js:344`、`post.js:3309-3310`；`[次要]` `PostApi.kt:47,85,105,125` | 静态推导 |
| `pid` | long | 否 | query | 回复 ID；主楼填 `0` 或留空 | — | JS `postGet` 支持 | `[权威]` `common.js:345`；`[次要]` `PostApi.kt:48,86,106,126` | 静态推导 |
| `comment` | int | 否 | query | `1`=贴条/评论 | — | JS `postGet` 第 6 参 | `[权威]` `common.js:347`；`[次要]` `PostApi.kt:49,107,127` | 静态推导 |
| `__output` | int | 否 | query | `3`（JS）/ `8`（Kotlin） | — | 见上 | `[权威]` `common.js:341`；`[次要]` `PostApi.kt:42` | 静态推导 |

**请求示例（静态推导）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/post.php' \
  --data-urlencode '__output=3' \
  --data-urlencode 'action=reply' \
  --data-urlencode 'fid=<FID>' \
  --data-urlencode 'tid=<TID>' \
  --data-urlencode 'pid=0'
```
**响应结构示意（`[实测]` 2026-12-07，reply 与 modify 双动作实测；`__output=3` 与 `__output=8` 均有效，响应结构相同，均为 script 包裹 JSON。`action=new` 成功响应形态**不同**：走 `error` 信封 `{"__MESSAGE":{"0":":发贴完毕 ...","1":"","2":<新tid>}}`——新 tid 在 `__MESSAGE[2]`（9.14 节）。发新主题频率限制：`{"__MESSAGE":{"0":39,"1":"你在214秒后方可发布主题","3":200}}`（39: 前缀冷却，间隔实测 ≥214 秒）。`newvote_type=1` 投注帖需更高权限：Old God 组返回 `{"__MESSAGE":{"0":2048,"1":"你没有权限发布投注"}}`。**9.15 节补全**：`action=new`（K1）与 `action=quote`（K2）的 **prepare** 也已实测——`new`/`quote` 的 prepare 响应结构与 reply/modify 一致（quote 的 `content` 为空串，引用渲染由前端完成），#1 的 action 枚举 4 值 prepare 全部实测覆盖）**：

```text
{
  "data": {
    "action": "reply" | "modify",
    "__T": { "topic_misc_var": "", "authorid": "" },
    "pid": "" | <目标回复ID>,
    "fid": <FID>,
    "auth": "<上传校验码>",
    "if_moderator": 0,
    "cost_info": "匿名主题50银币 匿名回复1银币 贴条回复1银币 投票10银币 版主免费 付费会员免费(每月限量)",
    "tid": <TID>,
    "__CU": { "uid", "group_bit", "admincheck", "rvrc" },
    "__GLOBAL": { "_ATTACH_BASE_VIEW": "..." },
    "__F": { "bit_data": "", "fid": <FID>, "name": "<版面名>" },
    "attach_url": "https://img8.nga.cn/attach.php",
    // modify 动作额外返回：
    "content": "<原文（含尾部空格）>",
    "subject": "",
    "attachs": "",
    "type": 0, "post_type": 0, "address": ""
  },
  "encode": "gbk",
  "time": <unix_seconds>
}
```

`[实测]` 要点：①P1 冲突解决——**`__output=3`（JS）与 `__output=8`（Kotlin）都被服务端支持且响应结构一致**；②`auth` 与 `attach_url` 用于附件上传（#3），实测 `attach_url=https://img8.nga.cn/attach.php`（静态推导示例写 img4，以准备响应为准）；③`content` 保留原文尾部空格；④顶层 `encode` 为小写 `"gbk"`（`read.php` 为 `"GBK"` 大写）。
**错误**：`error` 按公共规则；`data.__MESSAGE` 出现时 JS 直接弹 `data.__MESSAGE[1]`（`post.js:2800-2804`）。

---

## 2. 正式发帖 `sendPost` `[权威]` `[次要]`（写操作，已实测 9.2 节）

**来源**：`[权威]` `common.js:415-460`（`__API.post` 字段顺序）、`post.js:3224-3309,3631-3688`；`[次要]` `PostApi.kt:142-158`、`PostParamBuilder.kt:38-78`。
**请求**：`POST /post.php`；JS 在 `argmap` 中丢弃空串/`0`/`undefined`/`null`，始终带 `nojump=1`、`lite=htmljs`、`step=2`（`post.js:3666-3676`）。Kotlin 用 `@FormUrlEncoded` 传 `postParam`，并用 `@StaticQuery` 固定 `step=2`、`__output=8`（`PostApi.kt:144-149`）。
**`__output`**：`[权威]` JS 未传；`[次要]` Kotlin `8`。`[实测]` 官方无参形态发帖/编辑成功（9.2 节）；Kotlin 补 `8` 形态未单独实测。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `action` | string | 是 | query（Kotlin）/body（JS） | `new` / `reply` / `quote` / `modify` | — | 发帖动作 | `[权威]` `post.js:3631`；`[次要]` `PostApi.kt:151` | 静态推导 |
| `fid` | long | 是 | query（Kotlin）/body（JS） | 版面 ID | — | JS 前端强校验 `!fid` | `[权威]` `post.js:3306-3307,3632`；`[次要]` `PostApi.kt:152` | 静态推导 |
| `stid` | long | 否 | query（Kotlin）/body（JS） | 合集 ID | — | — | `[权威]` `common.js:420`、`post.js:3635`；`[次要]` `PostApi.kt:153` | 静态推导 |
| `tid` | long | 条件必填 | query（Kotlin）/body（JS） | 主题 ID | — | 回复/引用/编辑时与 `pid` 至少其一 | `[权威]` `post.js:3309-3310,3633`；`[次要]` `PostApi.kt:154` | 静态推导 |
| `pid` | long | 否 | query（Kotlin）/body（JS） | 回复 ID；主楼为 `0` | — | — | `[权威]` `common.js:419`、`post.js:3634`；`[次要]` `PostApi.kt:155` | 静态推导 |
| `comment` | int | 否 | query（Kotlin）/body（JS） | `1`=贴条 | — | JS 将真值归一为 `1` | `[权威]` `post.js:3295,3659`；`[次要]` `PostApi.kt:156` | 静态推导 |
| `step` | int | 是 | body（JS）/query（Kotlin） | `2` | — | 正式提交步骤 | `[权威]` `post.js:3670`；`[次要]` `PostApi.kt:147` | 静态推导 |
| `nojump` | int | 是 | body | `1` | — | JS 固定；Kotlin 未传 | `[权威]` `post.js:3666`；`[次要]` `PostParamBuilder.kt` 未含 | 静态推导 |
| `lite` | string | 是 | body | `htmljs` | — | JS 固定；Kotlin 未传 | `[权威]` `post.js:3668` | 静态推导 |
| `post_subject` | string | 条件必填 | body | 新主题至少 1 字符 | 字符 | JS 前端校验 | `[权威]` `common.js:421`、`post.js:3347-3348,3636`；`[次要]` `PostParamBuilder.kt:41-43` | 静态推导 |
| `post_content` | string | 是 | body | 服务端按 **GBK 字节**校验 `6~65530 byte`（文案 `2048:内容过短或过长(6~65530 byte)`）；web-vite 新主题/编辑至少 3 字符，回复/引用不拦最短长度、少于 6 字自动补 `[b][/b]`，贴条上限 420 字符 | 字符 | JS 前端校验；Kotlin 会补 `[b][/b]` 并对非 GBK 字符转 `&#码点;` 实体（`encodeNotGbk`）；web-vite 也对非 GBK 字符转实体（`utils/gbkSafe.ts`）。**含 GBK 外字符（emoji 等）服务端 GBK 转码失败会误报 2048**，见下方实测补充（2026-12-12） | `[权威]` `post.js:3340-3344,3637`；`[次要]` `PostParamBuilder.kt:45-51`；`[实测]` 2026-12-12 | GBK 外字符触发 2048 已实测 |
| `attachments` / `attachments_check` | string | 否 | body | `tab` 分隔的附件串 | — | 来自上传响应 | `[权威]` `common.js:426-427`、`post.js:3641-3642`；`[次要]` `PostParamBuilder.kt:70-73` | 静态推导 |
| `mention` | string | 否 | body | `tab` 分隔用户名 | — | JS/Kotlin 从 `[@xxx]` 提取（官方 `post.js:3564-3579`：`[@` + 2~30 字符 + `]` → trim → 去重保序 → 最多 5 个 → `\t` 拼接），无匹配不下发；对 new/reply/quote/modify/贴条均生效。客户端正则用 `[^\]\r\n]{2,30}?` 替代官方 `.{2,30}?`：官方 `.` 会跨过 `]` 把多个提及并成一段，单条结果不变。**正文渲染**：`[@xxx]` 渲染为用户中心入口（官方 `bbscode.js:840`），点击解析规则为「纯数字优先按用户名反查，查不到再按 uid」（`SearchApi.resolveUserByNameOrUid` / web `resolveUserByNameOrUid`，2026-12-21） | `[权威]` `post.js:3564-3579,3638`、`bbscode.js:840`；`[次要]` `PostApi.mentionOf`、`SearchApi.resolveUserByNameOrUid`；web-vite `extractMention` / `resolveUserByNameOrUid`；Android `BbCodeMentions` | 静态推导 + 单测 |
| `hidden` | int | 否 | body | 三态：`0`=不改变（不下发）/ `1`=隐藏（仅版主可见）/ `2`=取消隐藏；new/reply/quote/modify 均适用，贴条（`comment=1`）不透传。`[实测]` 2026-12-31 `pid=892203652`：`hidden=1` 置 `post_type & 2` 且 prepare 回 `if_hidden="1"`；不传保持原态；`hidden=2` 清隐藏位 | — | 隐藏帖子；编辑回显见下方「发帖选项核准」 | `[权威]` `common.js:424`、`post.js:1693,1909,3639`；`[实测]` 2026-12-31 | 编辑三态已实测，回复已按用户口径放开 |
| `self_reply` | int | 否 | body | 仅作者/版主可回复 | — | — | `[权威]` `common.js:425`、`post.js:3640` | 静态推导 |
| `modify_append` | int | 否 | body | `1` | — | 编辑超时时追加到末尾 | `[权威]` `post.js:3294,3658`；`[次要]` `PostParamBuilder.kt:53` | 静态推导 |
| `content_not_modify` / `subject_not_modify` | int | 否 | body | `1` | — | 编辑时未修改标记 | `[权威]` `post.js:3610-3614,3647-3648` | 静态推导 |
| `from_device` / `from_client` | string | 否 | body | 由 `deviceDetect()` 产生 | — | JS 依据用户设置补 | `[权威]` `post.js:3622-3629,3649-3650` | 静态推导 |
| `newvote` / `newvote_type` / `newvote_max` / `newvote_end` / `newvote_betmax` / `newvote_betmin` / `newvote_limit` | string/int | 否 | body | `newvote_type`：`0`投票、`1`投注铜币、`2`评分；`4` 见 `post.js:84-86`；**`newvote` 为多行文本（每行一个选项，textarea 直传）**；`newvote_type=1` 投注帖创建需更高权限（Old God 组被拒 `"你没有权限发布投注"`） | 小时（`newvote_end`） | 投票参数；发帖后选项 id 由服务端分配，见主题 `vote` 字段流（9.14 节） | `[权威]` `common.js:436-442`、`post.js:3651-3657`；`[实测]` 9.14 | 投票帖创建已实测 |
| `anony` / `live` / `reply_anony` | int | 否 | body | 真值归一为 `1` | — | 匿名/直播/回复匿名 | `[权威]` `post.js:3296-3298,3660-3662` | 静态推导 |
| `topic_vote` / `tpic_misc_bit1` | string/int | 否 | body | 评分值 / 主题 bit | — | 注意 JS 字段名为 `tpic_misc_bit1`（非 `topic_`） | `[权威]` `post.js:3663-3664`；`[次要]` `PostParamBuilder.kt:56` | 静态推导 |
| `per_check_code` | string | 否 | body | 验证码或 `1` | — | 新用户验证码分支当前在 JS 中被注释 | `[权威]` `post.js:3665`；`[待确认]` `post.js:3366-3441` | 待确认 |
| `post_opt` | int | 否 | body | 选项 bit 或 | — | Kotlin 用 `PostOption` 列表按位或 | `[权威]` `post.js:3667`；`[次要]` `PostParamBuilder.kt:57` | 静态推导 |
| `__inchst` | string | 否 | body | `UTF-8`（JS 在 UTF-8 页面补） | — | Kotlin 侧为 `UTF8` | `[权威]` `post.js:3678-3683`；`[次要]` `QueryParameterInterceptor.kt:18` | 静态推导 |

**请求示例（官方 JS 形态；`[实测]` 2026-12-07 reply/modify 均成功）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/post.php' \
  --data-urlencode 'action=new' \
  --data-urlencode 'fid=<FID>' \
  --data-urlencode 'step=2' \
  --data-urlencode 'nojump=1' \
  --data-urlencode 'lite=htmljs' \
  --data-urlencode 'post_subject=<SUBJECT>' \
  --data-urlencode 'post_content=<CONTENT>'
```
**响应结构示意（`[实测]` 2026-12-07：reply 发帖与 modify 编辑均成功）**：响应为 script 包裹 JSON，**成功提示出现在 `error[0]`**（值为 `:发贴完毕 ...`），同时 `data.__MESSAGE` 结构如下：

```text
{
  "error": { "0": ":发贴完毕 ...", "1": "", "2": 0 },
  "data": {
    "__MESSAGE": {
      "0": "", "1": "发贴完毕 ...", "2": "", "3": 200, "4": "", "5": 0,
      "6": "/read.php?tid=<TID>&_ff=<FID>&page=e#pid<新PID>Anchor"   // reply 场景
           "/read.php?tid=<TID>&_ff=<FID>&pid=<PID>&to=1"           // modify 场景
    }
  },
  "encode": "gbk",
  "time": <unix_seconds>
}
```

`[实测]` 要点：①`__MESSAGE[1]` 提示文案与静态推导吻合；`__MESSAGE[3]`=200 为倒计时秒数；`__MESSAGE[6]` 为跳转链接，**从中可直接解析新回复 `pid`**（`#pid<PID>Anchor`）；②reply 与 modify 的跳转链接形态不同（`page=e#pid...Anchor` vs `pid=...&to=1`）；③成功时 `error` 与 `__MESSAGE` 同时存在——`error[0]` 并非总是错误，解析时须结合内容判断；④官方 JS 形态（全部参数在 body、不传 `__output`）实测可用。
**错误**：`error` 按公共规则；网络失败时 JS 构造 `{data:{__MESSAGE:['POST ERROR 网络错误 可尝试再次提交']}}`（`post.js:3692-3693`）；`data.__MESSAGE[0]` 非空时进入其他分支（`post.js:3694`）。

---

## 3. 附件上传 `attachUpload` `[权威]` `[次要]`（写操作，已实测 9.5/9.6 节）

**来源**：`[权威]` `post.js:69,688,819-835,856-1000,2316-2325,2839-2840`；`[次要]` `PostApi.kt:166-167`、`UploadBodyBuilder.kt:43-63`、`UploadBody.kt:11-42`。
**请求**：`POST <attach_url>`（通常是 `//<__ATTACH_BASE_UPLOAD_SEC>/attach.php`，准备响应可返回 `attach_url` 覆盖），`multipart/form-data`。
**`__output`**：`[权威]` `post.js:934` 明确 `__output=1`；`[实测]` `1` 形态有效（9.5 节）；Kotlin 未显式传，待确认。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | body | `upload` | — | 上传动作 | `[权威]` `post.js:826,931`；`[次要]` `UploadBodyBuilder.kt:46` | 静态推导 |
| `v2` | int | 是 | body | `1` | — | JS/Kotlin 均传 | `[权威]` `post.js:827,932`；`[次要]` `UploadBodyBuilder.kt:45` | 静态推导 |
| `origin_domain` | string | 否 | body | JS 用 `location.hostname`；Kotlin 固定 `bbs.nga.cn` | — | 域名来源 | `[权威]` `post.js:933`；`[次要]` `UploadBodyBuilder.kt:47` | 静态推导 |
| `auth` | string | 是 | body | 来自准备响应 `auth` | — | 上传校验码 | `[权威]` `post.js:828,937`；`[次要]` `PostApi.kt:167`、`UploadBodyBuilder.kt:48` | 静态推导 |
| `fid` | long | 是 | body | 版面 ID | — | — | `[权威]` `post.js:829,938`；`[次要]` `UploadBodyBuilder.kt:49` | 静态推导 |
| `attachment_file1` / `attachment_file0` | file | 是 | body | 文件二进制 | — | JS 老式传 `attachment_file1`、XHR 传重命名的 `attachment_file1`；Kotlin 用 `attachment_file0` | `[权威]` `post.js:887-889,948`；`[次要]` `UploadBodyBuilder.kt:52,67` | 静态推导 |
| `attachment_file1_url_utf8_name` | string | 是 | body | `rawUrlEncode` 后文件名 | — | 文件名编码 | `[权威]` `post.js:825,944,947`；`[次要]` `UploadBodyBuilder.kt:51` | 静态推导 |
| `attachment_base64_file1` | string | 否 | body | `data:image/(png\|jpeg);base64,...` | — | data URL 上传分支 | `[权威]` `post.js:940-944` | 静态推导 |
| `attachment_file1_dscp` / `attachment_file1_dscp_phprawurlencode` | string | 否 | body | 文件说明；非 UTF-8 页面经 rawurlencode 后改名 | — | — | `[权威]` `post.js:906-923`；`[次要]` `UploadBodyBuilder.kt:55-57` | 静态推导 |
| `attachment_file1_img` / `attachment_file1_auto_size` / `attachment_file1_watermark` | int/string | 否 | body | `auto_size`：`0`/`1`/`5`/`8`；水印位置见 `WatermarkPosition` | — | 图片处理参数 | `[权威]` `post.js:1118,1182-1198,1244`；`[次要]` `UploadBodyBuilder.kt:50,53,59-61` | 静态推导 |
| `debug` | int | 否 | body | `1` | — | JS 仅 `window.__DEBUG` 时传 | `[权威]` `post.js:935-936` | 静态推导 |
| `__output` | int | 否 | body | `1` | — | JS 固定 | `[权威]` `post.js:934` | 静态推导 |

**请求示例（JS 形态；`[实测]` 2026-12-07 上传成功）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  -F 'func=upload' -F 'v2=1' -F 'origin_domain=bbs.nga.cn' \
  -F 'auth=<AUTH>' -F 'fid=<FID>' -F '__output=1' \
  -F 'attachment_file1=@/path/to/file' \
  -F 'attachment_file1_url_utf8_name=<URLENCODED_NAME>' \
  'https://img4.nga.cn/attach.php'
```
`<attach_url>` 以准备响应为准；示例中的域名为 `postfunc._ATTACH_UPLOAD` 常见形态的静态推导（`post.js:69`），`[实测]` `attach_url` 为 `https://img8.nga.cn/attach.php`（9.5 节）。
**响应结构示意（`[实测]` 2026-12-07：上传成功，419KB PNG → 32KB JPG）**：
- `<attach_url>` 实测为 `https://img8.nga.cn/attach.php`（来自 prepare 响应，非静态推导的 img4）。
- `__output=1` 响应为**单引号 JS 对象字面量**（如 `{data:{attachments:'...',attachments_check:'...'}}`）——**必须 eval/JS 方式解析，不是 JSON**（D2 的 `1` 形态实测确认）。
- `data.attachments` 为 `~` 分隔键值串，实测字段：`fid / watermark / aid / ext / url_utf8_org_name / path / url_dscp / size / name / tmp_file / w / h / tmp_shoot_size / isimg / thumb`（如 `fid~-【已抹除】~aid~-laxlQ59-8rif~ext~jpg~...~size~32688~name~-laxlQ59-8rifKwT1kShi-b9.jpg~tmp_file~/data/www/img.nga.cn/temp_attachments/-laxlQ59-8rif.jpg.tmp~w~630~h~405~isimg~1~thumb~56`）。
- **服务端自动转换**：419KB PNG 被转为 32KB JPG（`ext=jpg`、`name` 以 `.jpg` 结尾、尺寸重算 w/h）——客户端不能假设上传格式与原文件一致。
- `tmp_file` 指向 `temp_attachments/*.tmp`——**未随帖发布的附件为临时文件，会被系统清理**（实测约数分钟后 `attach_del` 返回"无附件"）。
- `attachments_check`、`url`、`isImg`、`thumb` 字段与静态推导吻合。`attachment_file1` 字段名实测有效（JS 形态）。
**错误**：`error_code` 映射表见上；本轮未触发错误分支。

---

## 4. 附件删除 `attachDel` `[权威]` `[次要]`（写操作，已实测 9.5/9.6 节）

**来源**：`[权威]` `bbscode.js:4852-4854`（删除/移到首位两个入口）；`[次要]` `PostApi.kt:176-182`（`func=delattach`）。
**请求**：官方 JS 为 `POST /nuke.php?__lib=del_attach&__act=del_attach&__output=3`，`doRequest2` 把后续成对参数放入 POST body；`opt=1` 表示“移到首位”，不带 `opt` 为删除。Kotlin 为 `POST /nuke.php?func=delattach&aid=&tid=&pid=`，与 JS 不一致，**不得写成已确认的官方契约**。
**`__output`**：`[权威]` `3`；Kotlin 未指定，待确认。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `del_attach`（JS）/ `func=delattach`（Kotlin） | — | 模块分发冲突 | `[权威]` `bbscode.js:4853-4854`；`[次要]` `PostApi.kt:177` | 静态推导 |
| `__act` | string | 是 | query | `del_attach`（JS） | — | JS 动作；Kotlin 未传 | `[权威]` `bbscode.js:4853-4854` | 静态推导 |
| `opt` | int | 否 | query | `1`=移到首位；省略=删除 | — | JS 两个入口差异 | `[权威]` `bbscode.js:4853-4854` | 静态推导 |
| `aid` | string | 是 | body（JS）/query（Kotlin） | 附件 `name` 或 `aid` | — | 附件标识 | `[权威]` `bbscode.js:4853-4854`；`[次要]` `PostApi.kt:179` | 静态推导 |
| `tid` | long | 是 | body（JS）/query（Kotlin） | 主题 ID | — | — | `[权威]` `bbscode.js:4853-4854`；`[次要]` `PostApi.kt:180` | 静态推导 |
| `pid` | long | 是 | body（JS）/query（Kotlin） | 回复 ID；主楼为 `0` | — | JS 用 `(pid\|0)` 保证有值 | `[权威]` `bbscode.js:4853-4854`；`[次要]` `PostApi.kt:181` | 静态推导 |
| `__output` | int | 否 | query | `3` | — | JS 固定 | `[权威]` `bbscode.js:4853-4854` | 静态推导 |

**请求示例（JS 形态；`[实测]` 2026-12-07 删除成功，须登记后执行）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=del_attach&__act=del_attach&__output=3' \
  --data-urlencode 'aid=<ATTACH_AID>' \
  --data-urlencode 'tid=<TID>' \
  --data-urlencode 'pid=0'
```
**响应结构示意（`[实测]` 2026-12-07：完整闭环——上传 → modify 登记 → 删除）**：
- **游离附件（未随帖发布）无法由普通账号删除**：`error[0]="超过修改时限，如需删除请联系版主"`；数分钟后临时文件被系统清理（再删报"无附件"）。
- **登记后可删（用户确认的情形，已实测）**：上传 → `sendPost modify` 带 `attachments`/`attachments_check` 参数登记到回复 → `attach_del` 用 **`aid`=<上传响应的 `name` 字段全名>（如 `-laxlQ60-bffsKwT1kShi-b9.jpg`）** 删除 → `{ "data": { "0": "操作成功 图片缓存将在数分钟内删除" }, "time": <ts> }`。
- **参数陷阱（实测）**：`aid` 传上传响应的短 `aid`（如 `-laxlQ60-bffs`）报 `"无指定附件"`——**必须用 `name` 全名**；登记后附件在 `read.php` 中出现于 `__R[0].attachs`（对象，字段 `attachurl/size/type/subid/url_utf8_org_name/dscp/path/name/ext/thumb/hash`），删除后 `attachurl` 变 `.jp_` 缓存后缀。
- **modify 不带 `attachments` 参数时不会自动移除已登记附件**（attachs 保留）。
**错误**：`error[0]` 承载"超过修改时限"/"无指定附件"/"无附件"提示；JS 形态（`__lib=del_attach&__act=del_attach`）实测可达分发。

---

## 5. 主题分类 `topicKey` `[权威]` `[次要]`

**来源**：`[权威]` `common.js:157-160`（`__API.topic_key`）、`post.js:3151-3177,3443-3482`；`[次要]` `PostApi.kt:189-197`、`TopicKey.kt:11-31`。
**请求**：JS 返回两个候选地址：缓存脚本 `/data/bbscache/bbs_topic_key/<fid>.js?<time>` 与 `/nuke.php?__lib=topic_key&__act=get&raw=1&fid=<fid>&time=<time>`；`doRequest` 使用后者。Kotlin 固定 `GET /nuke.php?__lib=topic_key&__act=get&__output=8&fid=`。
**`__output`**：`[权威]` JS 使用 `raw=1`，未传 `__output`；`[次要]` Kotlin `8`。官方 `__output` 契约值待确认；不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `topic_key` | — | 模块分发 | `[权威]` `common.js:159`；`[次要]` `PostApi.kt:193` | 静态推导 |
| `__act` | string | 是 | query | `get` | — | 动作 | `[权威]` `common.js:159`；`[次要]` `PostApi.kt:194` | 静态推导 |
| `fid` | long | 是 | query | 版面 ID | — | — | `[权威]` `common.js:159`、`post.js:3152,3466`；`[次要]` `PostApi.kt:197` | 静态推导 |
| `raw` | int | 否 | query | `1`（JS） | — | JS 旧式输出参数；与 `__output` 的关系待确认 | `[权威]` `common.js:159` | 待确认 |
| `time` | int | 否 | query | `Math.floor(__NOW/3600)` | 小时桶 | 防缓存 | `[权威]` `common.js:159` | 静态推导 |
| `__output` | int | 否 | query | `8`（仅 Kotlin） | — | 官方 JS 未传 | `[次要]` `PostApi.kt:192` | 待确认 |

**请求示例（静态推导）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=topic_key&__act=get&raw=1&fid=<FID>&time=<TIME_BUCKET>'
```
**响应结构示意（**`[实测]` 2026-12-08，9.15 节：成功**）**：`__output=8&fid=650` 返回版面主题分类数组——`data["0"]` 为数字键对象，每项 `{0:"[同人创作]",1:1,2:4097,3:…,4:…}`（`0`=分类名、`1`=灰底标记、`2`=bit、`3`/`4`=附加 id），与 JS 遍历 `r[k][0]` 分类名、`r[k][1]` 灰底（`post.js:3156-3168`）及 Kotlin `TopicKey.kt:11-31` 别名吻合。Kotlin 形态（`__lib=topic_key&__act=get&__output=8&fid=`）**有效契约**。
**错误**：`doRequestIfErr(d,3600)` 检查 `error`、空 `data` 与超时（`post.js:3154-3157`）。

---

## 6. 最近附件 `getRecentAttach` `[权威]` `[次要]`

**来源**：`[权威]` `post.js:2261-2263`；`[次要]` `PostApi.kt#recentAttach`。
**请求**：`POST /nuke.php?__lib=attachment&__act=get_recent_attach&__output=3`，`tid` 由 `doRequest2` 放入 POST body（`common.js:55-68`）。
**`__output`**：`[权威]` `3`。

**Kotlin**：`suspend fun recentAttach(tid: Long): List<AttachItem>`（`PostApi.kt`；`tid` 放 body）。响应为**两层数字键对象**：外层信封 `data["0"]` 才是附件表；无附件时该表为 `{}` → 归一为空列表；缺 `url` 的坏行跳过、不抛异常。失败（未登录 / 版面无权 / 接口变更）**静默返回空列表**——辅助信息，不阻塞发帖表单（与 web-vite 同口径）。单项字段复用 `AttachItem`（与楼层 `attachs` 同族，不另造一套模型）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `attachment` | — | 模块分发 | `[权威]` `post.js:2261` | 静态推导 |
| `__act` | string | 是 | query | `get_recent_attach` | — | 动作 | `[权威]` `post.js:2261` | 静态推导 |
| `__output` | int | 是 | query | `3` | — | JS 固定 | `[权威]` `post.js:2261` | 静态推导 |
| `tid` | long | 是 | body | 主题 ID | — | `doRequest2` 成对参数 | `[权威]` `post.js:2262` | 静态推导 |

**请求示例（静态推导）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=attachment&__act=get_recent_attach&__output=3' \
  --data-urlencode 'tid=<TID>'
```
**响应结构示意（静态推导，未实测）**：JS 将每项交给 `ubbcode.attach.check(i, attachurl)`，并取 `type == 'img'` 的项展示（`post.js:2245-2257`）；具体字段集合待确认。Kotlin 复用 `AttachListSerializer` / `AttachItem`（与楼层 `attachs` 同族，归一规则见 `TopicReadApi.md` §5 附件要点）。

**`[实测]` 2026-12-12（只读，`tid=48092128`，走本机 `/api` 反代）**：

- 响应是 HTML 包裹的旧式变量，`http` 层已解包：
  `<html><head><meta http-equiv='Content-Type' content='text/html; charset=GBK'></head><body><script>window.script_muti_get_var_store={"data":{"0":{...}},"time":…}</script></body></html>`
- **两层「数字键对象」**：外层信封 `data` 的 `"0"` 才是附件表，附件表再以 `"0"/"1"…` 为键
  （不是数组）。`parseEnvelope` 只剥外层 `data`，调用方还要再取一次 `["0"]`。
- 无附件时该表为 `{}`（`{"data":{"0":{}}}`），**不会**变成空数组或 `null`。
- 单项字段与 `prepare.data.attachs` 同形，实测样例：

```json
{"attachurl":"mon_202612/12/-laxlQ70-jcohZ14T3cSyu-yu.jpg","size":402,"type":"img","subid":0,
 "url_utf8_org_name":"148349094_p0.jpg","dscp":"","path":"mon_202612/12",
 "name":"-laxlQ70-jcohZ14T3cSyu-yu.jpg","ext":"jpg","thumb":120,"hash":""}
```

- `thumb=120` = `8|16|32|64`，即 `.thumb_ss.jpg` / `.thumb_s.jpg` / `.thumb.jpg` / `.medium.jpg`
  四种后缀都可用（`[实测]` 取 `.thumb_s.jpg` 返回 130x130 图片，浏览器可正常加载）。
- 结论：可直接复用 `api/post.ts` 的 `parseExistingAttachments`（同形 + 已过滤删除墓碑行）。

**插入正文的纯函数（`model/Attachment.kt` `AttachSnippet`，web-vite `PostForm.vue` 的
`existingAttachTarget` / `attachSizeOptions` / `insertAttachment` 同口径）**：

| 成员 | 签名 | 说明 |
|---|---|---|
| `relativeUrl` | `fun relativeUrl(item: AttachItem): String` | 落盘路径归一为 `./mon_x/…`；缺 `url`/`attachurl` 时退回 `path/name` 拼接。**不做基址拼接**——`attachments/` 前缀由展示层按 `__GLOBAL._ATTACH_BASE_VIEW` 补（`TopicReadApi.md` §5 附件基址要点） |
| `thumbSuffixes` | `fun thumbSuffixes(thumb: String?): List<AttachSuffix>` | bitmask → 可用缩略图后缀，大图在前：64 `.medium.jpg`、32（旧值 `1`）`.thumb.jpg`、16（旧值 `2`）`.thumb_s.jpg`、8（旧值 `3`）`.thumb_ss.jpg`；`0`/空/非法 → 空列表（只有原图） |
| `bbCode` | `fun bbCode(item: AttachItem, suffix: String = ""): String` | 生成可直接插入正文的 BBCode：图片 `[img]…[/img]`，非图片 `[attach]…[/attach]`；`suffix` 为空取原图；尺寸后缀只对图片追加，非图片忽略 `suffix` |

**错误**：按公共 `error` / 空 `data` 规则处理；Kotlin 侧失败静默返回空列表（见上方「Kotlin」段）。

---

## 7. PHP rawurlencode `phpRawurlencode` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `common.js:462-465`、`post.js:906-923`。
**请求**：`POST /nuke.php?__lib=misc&__act=php_rawurlencode&raw=3`，`text` 放 POST body。
**`__output`**：`[权威]` JS 使用 `raw=3`，未传 `__output`；官方契约值待确认。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `misc` | — | 模块分发 | `[权威]` `common.js:463-464` | 静态推导 |
| `__act` | string | 是 | query | `php_rawurlencode` | — | 动作 | `[权威]` `common.js:464` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `common.js:464` | 静态推导 |
| `text` | string | 是 | body | 待编码文本 | — | 用于非 UTF-8 页面的附件说明 | `[权威]` `common.js:464`、`post.js:915` | 静态推导 |

**请求示例（静态推导）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=misc&__act=php_rawurlencode&raw=3' \
  --data-urlencode 'text=<TEXT>'
```
**响应结构示意（静态推导，未实测）**：JS 取 `d.data[0]` 覆盖附件说明值（`post.js:916-919`）。
**错误**：按公共 `error` / 空 `data` 规则处理。

---

## 8. 发帖提示 `getPostHint` `[权威]` `[次要]`（Kotlin 已覆盖，12.7）

**来源**：`[权威]` `post.js:3487-3542`；`[次要]` `PostApi.kt#getPostHint`。
**触发条件**（官方 `post.js:3488`）：`fid && (fbit & P._bit.if_hint) && (opt&8)==0`；`P._bit.if_hint = 65536`（`post.js:17`）。客户端在发布前先拉一次，命中则弹窗二次确认。
**请求**：官方 JS 为 `GET /nuke.php?__lib=log_post&__act=get_post_hint&raw=1&fid=<fid>`；Kotlin 归一为 `GET /nuke.php?__lib=log_post&__act=get_post_hint&__output=8&__inchst=UTF8&fid=<fid>`。
**`__output`**：`[权威]` JS 使用 `raw=1`；`[次要]` Kotlin `8`（与 `topicKey` 同口径，未单独实测）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `log_post` | — | 模块分发（注意：不是 `post`；以官方 `post.js:3530` 为准） | `[权威]` `post.js:3530` | 静态推导 |
| `__act` | string | 是 | query | `get_post_hint` | — | 动作 | `[权威]` `post.js:3530` | 静态推导 |
| `raw` / `__output` | int | 否 | query | JS `raw=1`；Kotlin `__output=8` | — | 旧式输出参数 / Kotlin 归一输出 | `[权威]` `post.js:3530`；`[次要]` `PostApi.kt` | 静态推导 |
| `fid` | long | 是 | query | 版面 ID | — | 版面 bit 含 `if_hint` 时才请求 | `[权威]` `post.js:3488,3530` | 静态推导 |

**请求示例（Kotlin 形态，静态推导）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=log_post&__act=get_post_hint&__output=8&fid=<FID>'
```
**响应结构示意（静态推导，未实测）**：JS 取 `d.data[0]` 作为缓存文本；无 `data` 时置空字符串（`post.js:3531-3535`）。
**缓存文本格式**（`post.js:3491-3503`）：按换行切分，首行 `x[0]` 是过期时间戳（unix 秒，`(x[0]|0) > __NOW` 判活）；其后按成对下标取规则——`x[i]` 匹配模式、`x[i+1]` 提示文案。模式以 `/` 开头时去掉首尾 `/` 作为正则体；否则把 ASCII 字符转义为 `\xHH`（制表符 9 → `\t`），非 ASCII 保留，再编译正则。匹配顺序：先主题标题，再正文（正文先剥掉 `[url]/[img]/[flash]` 标签内的 URL）；命中弹窗「提示信息：… 是否继续？」。
**Kotlin 口径**：`suspend fun getPostHint(fid: Long): String` 返回 `data[0]` 原文；缺 `data` / 空 `data` / 请求失败**静默返回空串**（辅助提示，不阻塞发帖）。解析与逐条匹配在 Android 层 `PostHint.kt` 完成。
**错误**：该调用未显式调用 `doRequestIfErr`，无 `data` 时按空提示处理。

---

## 9. 发帖验证码 `perCheck` `[待确认]`（注释死代码，不实现）

**来源**：`[待确认]` `post.js:3366-3441`（整段被 `/* ... */` 注释，非当前生效调用）；Kotlin 无对应接口。**裁决（2026-12-17，12.7）**：`per_check` 验证码获取 / 发送短信分支与 `per_check_code` 输入链路在官方 JS 中均为注释死代码，web-vite 与旧 App（nga-kot）也无对应实现；本仓库不造验证码接口与 UI，仅落地 §8 发帖提示。`per_check_code` 发帖字段（`post.js:3665`）随表单保留，但客户端不会设置该字段。
**请求**：注释代码中为 `POST /nuke.php?__lib=post&__act=per_check&raw=3`，发送验证码时 body 带 `opt=1`。
**`__output`**：注释代码用 `raw=3`，未传 `__output`；待确认。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `post` | — | 注释代码 | `[待确认]` `post.js:3375` | 待确认 |
| `__act` | string | 是 | query | `per_check` | — | 注释代码 | `[待确认]` `post.js:3375` | 待确认 |
| `raw` | int | 否 | query | `3` | — | 注释代码 | `[待确认]` `post.js:3375` | 待确认 |
| `opt` | int | 否 | body | `1`=发送短信验证码 | — | 仅在第二次请求出现 | `[待确认]` `post.js:3395` | 待确认 |
| `per_check_code` | string | 否 | body | 用户输入的验证码 | — | 正式发帖字段仍在生效（`post.js:3665`）；获取流程待确认 | `[权威]` `post.js:3665` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=post&__act=per_check&raw=3'
```
**响应结构示意（静态推导，未实测）**：注释代码读取 `d.data[0]`（验证码图片 base64 或 `'NEED SEND SMS CODE'`）与 `d.data[1]`（手机号尾号）；`[待确认]` `post.js:3377-3427`。
**错误**：注释代码按 `d.error ? d.error[0] : 'no data'` 处理；不作官方契约。

---

## 待确认项

> 2026-12-07 实测后更新：`prepare` 输出冲突（P1）已解决；`sendPost` 的 reply/modify 已实测成功。

- ~~`prepare`：JS `__output=3` 与 Kotlin `8` 冲突；`8` 是否服务端支持未确认。~~ **已实测解决**：`3` 与 `8` 均有效且响应结构一致（P1 可结项）。
- ~~`sendPost`：JS 未传 `__output`；Kotlin `8` 是否影响响应未确认~~。**已实测（部分解决）**：官方形态（不传 `__output`）发帖/编辑均成功；Kotlin `8` 形态未单独实测。
- ~~`attachUpload`：~~ **`[实测]` 上传成功**：`attach_url` 来自 prepare 响应（`img8.nga.cn/attach.php`）、`attachment_file1`（JS 形态）有效；PNG 自动转 JPG。`attachment_file0`（Kotlin）未单独实测。
- `attachDel`：JS `__lib=del_attach&__act=del_attach` 与 Kotlin `func=delattach` 冲突。`[实测]` JS 形态完整闭环可用；**`aid` 必须为上传响应 `name` 全名（短 `aid` 无效）**；游离附件受修改时限约束；Kotlin `func=delattach` 形态未测。
- ~~`topicKey`：`raw=1` 与 `__output=8` 的响应形态差异待确认；缓存脚本路径是否可直接消费待确认。~~ **`[实测]`（9.15 节，2026-12-08）**：Kotlin 形态 `__lib=topic_key&__act=get&__output=8&fid=650` 有效，返回版面主题分类数组（结构见 #5）；`raw=1` 形态与缓存脚本路径仍未实测。
- `getRecentAttach`、`phpRawurlencode`：响应字段仅从 JS 使用方式反推，字段全集待确认。`getPostHint` 已由 Kotlin 覆盖（§8，返回 `data[0]` 原文，未实测回包样本）；`perCheck` 为注释死代码，不作为已确认官方接口、不实现。
- ~~所有写操作（`sendPost`、`attachUpload`、`attachDel`、`perCheck`）未执行实测~~。`[实测]` **`sendPost` 的 reply 与 modify 已在授权主题中实测成功**；`attachUpload`/`attachDel`/`perCheck` 仍未实测。
- `[实测]` 编辑备份产生条件（2026-12-07 两轮验证）：**发布后约 5 分钟内编辑不产生备份**（43 秒后编辑，0/45 秒复查均无备份）；**距发布/上次编辑超过约 5 分钟后编辑立即产生备份**（10 分钟后编辑，`edit_history` 即时返回新备份）。备份内容为**编辑前版本**，正文前缀 `[beforeeditby]<uid>` 标记编辑者（如 v1→v2 无备份、v2→v3 备份了 v2）。精确阈值未测。

---

## 实测补充（2026-12-10，web-vite 发帖功能落地）

> 账号：uid=10000004（demo_mod，Old God）；写操作全部在**个人版面 `fid=-10000004`（示例版面）** 与本人历史测试主题 `tid=48062810` 内完成（AGENTS.md 写操作实测约束）。

1. **prepare 的 `step` 陷阱**：`prepare` 只看 `action`，但 `step=2` 若出现在 **query** 里会被服务端当成「提交」（返回 `2048:内容过短或过长(6~65530 byte)`，`error.__MESSAGE[0]=2048`）。客户端 prepare 只带 `action/fid/tid/pid/comment`（放 body）+ `__output=8&__inchst=UTF8`（query），**不带 step**；提交才带 `step=2&nojump=1&lite=htmljs`。
2. **prepare 响应**：`Content-Type: text/javascript; charset=GBK`，**纯 JSON**（`{"data":{…},"encode":"gbk","time":…}`），无 HTML/JS 变量包裹；GB18030 解码后可直接 `JSON.parse`。字段同 §1，另实测 `__CU{uid,group_bit,admincheck,rvrc}`、`__GLOBAL._ATTACH_BASE_VIEW`、`__F{bit_data|bit_data,fid,name}`。
3. **`content` 预填（服务端行为，随动作而异）**：
   - `action=reply` + 具体 `pid`：返回回复脚手架 `[b]Reply to [pid=<pid>,<tid>,1]Reply[/pid] Post by [uid=<uid>]<名字>[/uid] (<yyyy-MM-dd HH:mm>)[/b]\n\n`；`pid=0`（回复主题）时为**空串**。
   - `action=quote` + 具体 `pid`：实测返回**完整引用块** `[quote][pid=<pid>,<tid>,1]Reply[/pid] [b]Post by [uid=<uid>]<名字>[/uid] (<时间>):[/b]\n\n<原文>[/quote]\n\n`；另有一次同参数返回空串（同账号、同主题不同楼层），说明服务端是否给引用块并非稳定契约 → 客户端策略：**`content` 有就用，没有就不自行拼**（与官方 `genForm` 只回填 `d.content` 一致）。
   - `comment=1`：实测 `content` 为空串，但**提交后服务端会自动补** `[b]Reply to [pid=…]Reply[/pid] Post by [uid=…]名字[/uid] (时间)[/b]<br/><br/>` 前缀（提交内容里没有也会补；官方 `comment_sub` 的 `c+x.value` 与此不冲突，`c` 非空时服务端识别已有前缀不重复补）。
4. **`cost_info`**：prepare 恒返回固定串 `匿名主题50银币 匿名回复1银币 贴条回复1银币 投票10银币 版主免费 付费会员免费(每月限量)`。官方 web 表单**不渲染**它（`genFormFromApiData` 只取 `warning`，`post.js` 全文无 `cost_info` 引用），仅「匿名(100铜币)」这类勾选文案写死；SPA 重建表单后由前端自行展示（web-vite 在表单与评论弹窗各显示一行「消耗提示：…」）。
5. **`warning`**：本账号（版主/免费额度）在 reply/quote/comment 三种 prepare 下均为 `undefined`；官方评论弹窗只是「有 warning 才显示红字 + 银色说明」，前端按此实现即可。
6. **sendPost 成功形态（两种，必须都兼容）**：
   - 回复/引用/评论（实测）：`data.__MESSAGE = ["", "发贴完毕 ...", "", 200, "", 0, "/read.php?tid=<tid>&_ff=<fid>&page=e#pid<新pid>Anchor"]`——注意 **`[5]` 为 0**，tid 只能从 `[6]` 解析；同时 `error.0=":发贴完毕 ..."`，所以**不能用 `parseEnvelope`（遇 error 即抛）**。
   - 新主题（实测 tid=48077781）：`error.__MESSAGE={"0":":发贴完毕 ...","1":"","2":<新tid>}` **与** `data.__MESSAGE` 同时存在（`data.__MESSAGE[5]` 也是新 tid）。`0` 以 `:` 开头即成功，冒号后是文案。
   - 失败形态：`data.__MESSAGE[0]` 非空（如 `39` 冷却、`2048` 内容长度）+ `__MESSAGE[1]` 为官方文案。
7. **发言间隔**：`39:你在N秒后方可发言` 对 **prepare 同样生效**（回复后立刻 prepare quote/comment 会被拦，实测约 30~45s 冷却）。批量联调必须串行等待，不要重试硬闯。
8. **版面 fid 可为负数**：个人版面 `-10000004`，prepare `action=new&fid=-10000004` 正常；该版面 `__F.bit_data` 为**空串**（`Number('')===0`，解析时按 0 处理），`tid` 也可为空串。
9. **编辑主楼**：`action=modify&pid=0` prepare 回填 `subject` 与 `content`（尾部空格保留）；提交成功后跳转地址为 `pid=<pid>&to=1` 形态（与 §2 静态推导一致）；编辑表单**没有**匿名勾选（`post.js` 的 `mode!=__MODIFY` 分支）。实测编辑成功，列表页显示「编辑于 …」。
10. **贴条（评论）落库形态**：`__R` 里评论行 `type=1`、`reply_to`/`comment_to_id` 指向目标 pid，并**额外生成一条占位行**（`subject="对回复(<pid>)发表了一条评论"`、无 `type`/`content`），`__ROWS` 也随之 +1；读端渲染占位行会显示「（无正文）」，属 `read.php` 原始数据形态。


---

## 实测补充（2026-12-10 晚，web-vite 附件上传/删除）

> 账号：主 `10000001`；版面 `fid=-10000004`、主题 `tid=47928797`。上传经中转端点的 `/upload`（等价 attach.php），带 `Referer: https://bbs.nga.cn` 与账号 Cookie。

1. **上传响应包裹与键名**：`POST /upload?func=upload&v2=1&origin_domain=bbs.nga.cn&auth=<prepare.auth>&fid=-10000004&__output=1`（multipart：`attachment_file1` + `attachment_file1_url_utf8_name`）返回
   `window.script_muti_get_var_store={data:{attachments:'…',attachments_check:'…',url:'mon_202612/10/-laxlQ71-…jpg',isImg:'1',thumb:'24',isVideo:'0'}}`
   —— **不是 JSON**：带 `window.script_muti_get_var_store=` 前缀，键无引号、值单引号。客户端需用「剥前缀 → 单引号换双引号 → 无引号键补引号 → JSON.parse」的宽松解析（web-vite：`src/api/jsLiteral.ts`）。
2. **`attachments` 实测键序**（`~` 分隔的键值对）：
   `fid~-10000004~watermark~~aid~-laxlQ71-kv7a~ext~jpg~url_utf8_org_name~attach-test.png~path~mon_202612/10~url_dscp~~size~3386~name~-laxlQ71-kv7aK3ToS6o-4g.jpg~tmp_file~/data/www/img.nga.cn/temp_attachments/-laxlQ71-kv7a.jpg.tmp~w~240~h~160~tmp_shoot_size~3386~isimg~1~thumb~24`
   - `watermark`、`url_dscp` 可能为空值（出现 `~~`），解析要按**成对下标**取值，不能按非空切分；
   - `url_utf8_org_name` 实测为**未编码的原文件名**（`attach-test.png`），客户端不要强制 `decodeURIComponent`（含 `%` 会抛错）。
3. **服务端转码**：240×160 PNG（1640B）上传后变 `ext=jpg`、`size=3386`（`w/h` 保留）——扩展名与体积都会变，UI 不能假设原格式。
4. **登记到回复**：`sendPost` body 带 `attachments`+`attachments_check`（多文件时官方按 `\t` 拼接），实测回复成功后 `read.php&pid=<新pid>&__output=8` 的 `__R[0].attachs` 出现该附件（`attachurl=mon_202612/10/…jpg`），正文不需要写 `[attach]`。
5. **删除（关键修正）**：`del_attach` 的 **`aid` 必须传落盘文件名**（`attachments`/`attachs` 里的 `name`，如 `-laxlQ71-dpqgK3ToS6o-4g.jpg`），并带 `tid`/`pid`/`raw=3`：
   - 传落盘文件名 → `data[0]="操作成功 图片附件将从服务器删除"`，回读 `attachs` 消失；
   - 传上传串里的 `aid`（`-laxlQ71-dpqg`）或带路径的 `attachurl` → `error[0]="无指定附件"`；
   - `pid=0`（临时附件/未挂帖）→ 「无附件」。
6. **`sendPost` 成功形态复验**：本次回复（`nojump=1&lite=htmljs`）返回 `data.__MESSAGE=["","发贴完毕 ...","",200,"",0,"/read.php?tid=47928797&_ff=-10000004&page=e#pid890499975Anchor"]`，同时 `error.0=":发贴完毕 ..."`；`[5]=0`，tid/pid 只能从 `[6]` 解析（`#pid<N>Anchor` 与 `?tid=`）。

---

## 实测补充（2026-12-10 夜，编辑界面附件：已有列表 / 追加 / 单条删除）

> 账号：主 `10000001`；楼层 `pid=890499861`（`tid=47928797`、`fid=-10000004`，原带 1 张附件）。走中转端点 `http://47.120.45.174:9081/api-1/`。

1. **`prepare` 的 `modify` 动作会下发已有附件** `data.attachs`（此前误记为「不下发」，已纠正）：
   `{"0":{attachurl,size,type,subid,url_utf8_org_name,dscp,path,name,ext,thumb,hash},"1":{…}}`
   —— 是**以数字字符串为键的对象**，不是数组；`type=="img"` 表示图片，`name` 是删除时用的落盘文件名。官方 modify 页正是把它逐条渲染成带「删除附件」按钮的列表（`post.js:2440-2445` → `add1Attach(0,0,null,null,…)`，此分支传 `attach`/`checkSum` 为 `null`，**不会**进入 `attachments` 隐藏域）。
2. **`attachments` 在 `modify` 里是追加语义，不会覆盖已有附件**：原 1 张 → `sendPost modify` 带新附件 → 回读 `attachs` 变 **2 项**（原 `-laxlQ71-1bh4…jpg` 仍在）；再经 web-vite 表单上传 1 张并保存 → **3 项**。
   佐证：不带 `attachments` 的 modify 也不会移除已有附件（§4 已记）。因此编辑页可以安全地只提交"新增"的两串。
3. **删除后是「墓碑」而不是消失（关键）**：`del_attach` 成功后该条**仍留在 `attachs` 里**，但 `attachurl` 的**扩展名末字符被替换成 `_`**：`.jpg`→`.jp_`、`.png`→`.pn_`（`name`/`size`/`thumb` 保持不变）。
   客户端必须过滤 `attachurl` 以 `_` 结尾的行，否则编辑界面会列出点不开的"幽灵附件"（web-vite：`parseExistingAttachments`）。
4. **web-vite 落地形态**：`PostForm.vue` 编辑模式显示「已随帖发布」列表（逐条「删除」→ `deleteAttachment`，走 `del_attach`，确认框提示不可恢复），上传新附件与回复/新主题同一套 `/upload` 流程；提交只回传本次新增的 `attachments`/`attachments_check`。实测：列表 2 项 → 删 1 → 服务端 `attachs` 变墓碑、UI 仅剩 1 项。

---

## 实测补充（2026-12-10 夜，编辑超过时限：`modify_append` 只能续写）

> 账号：主 `10000001`；样本楼层 `pid=869127456`（`tid=37938704`、`fid=-547859`，2026-05-23 发布，早已超时限），仅做只读 `prepare`。

1. **超时判定不在客户端**：官方 `read.js` 的「编辑」菜单项 `ck` 只看归属（`a.pAid==a.__CURRENT_UID || admincheck`），**不判断时限**；时限完全由服务端 `prepare` 表达。
2. **`prepare(action=modify)` 的超时形态**（实测）：返回多出两个键、且正文为空：
   - `modify_append=1`（`post.js:1950-1953` 的 1=末尾 / 2=开头）；
   - `content=""`（**注意**：不是原文，正文框因此是空的，只填"要追加的内容"）；
   - `content_org="<原文 BBCode>"`（官方 JS 未使用，客户端可拿来做只读预览）；
   - 其余字段（`attachs`、`auth`、`subject`、`cost_info` 等）照常。
3. **官方 UI 对应**（`post.js:1949-1954`，GB18030 解码原文）：
   `帖子超过修改时限，在此提交的内容将被增加至原帖` + `<select>[末尾|开头]</select>` + `，如需修改原帖请联系版主`；
   提交时把该 select 的值作为 `modify_append` 回传（`post.js:1704`），`post_content` **只带追加部分**。
4. **附件在超时楼「可增不可删」**（2026-12-11 更正）：`del_attach` 对超时楼层回 `"超过修改时限，如需删除请联系版主"`（§4 已记），**但新增附件是允许的**——实测 `pid=719421529` 在超时楼登记新附件成功（见下一节）。故续写时**不应整体禁用/隐藏附件区**：上传照常，只把「删除已发布附件」交给服务端裁决并把原话透给用户。
5. **web-vite 落地形态**：`PrepareInfo.modifyAppend` / `contentOrg`；`PostForm.vue` 在 `appendMode` 下显示黄色提示条 + 末尾/开头单选 + 「查看原文（只读）」（`BbsCodeRender` 渲染 `content_org`），附件区保留（不隐藏、不禁用：超时楼可加附件，删除被拒时透出服务端原话），提交按钮文案改为「追加」，`sendPost` 传 `modify_append=1|2`。实测拦截到的提交体：
   `action=modify&fid=-547859&step=2&nojump=1&lite=htmljs&tid=37938704&pid=869127456&post_content=<仅追加文本>&hidden=2&self_reply=0&modify_append=2&__inchst=UTF-8`


---

## 实测补充（2026-12-11，超时楼的附件：可增不可删）

> 账号：主 `10000001`（`group_bit=98528`、`admincheck=0`）；楼层 `pid=719421529`（`tid=37938704`、`fid=-547859`，`postdate=2023-10-06 13:18`，早已超时限）。走中转端点 `http://47.120.45.174:9081/api-1/`。

1. **中转端点只透传 `Cookie` 头（实测脚本必读）**：`x-nga-account` 不会在远端被组装成 Cookie（那是生产 nginx 的 njs 做的事情）。只带 `x-nga-account` 时 `prepare` 回 `2048:你没有登录`、`del_attach` 回 `权限不够`——**这不是会话过期**。补上 `Cookie` 头 + `User-Agent: NGA_WP_JW` + `Referer: https://bbs.nga.cn/` 后 `prepare` 立即返回 `__CU:{uid:10000001,group_bit:98528,admincheck:0}`。

2. **新增附件可行**：超时楼随 `sendPost modify`（带 `modify_append`）提交新附件后，回读该 pid 的 `attachs` 出现新文件（`mon_202612/11/-bqqbQ0-8y38KbT1kS8z-5q.jpg`）——是登记到回复的正式附件，不是游离附件。

3. **删除附件被拒**：`del_attach`（`aid` = 落盘文件名 `name`，带 `tid`/`pid`/`raw=3`）返回 `error[0]="超过修改时限，如需删除请联系版主"`；回读 `attachs` 无变化，`attachurl` 未变墓碑（`.jpg` 未变 `.jp_`）。

4. **时限检查先于附件查找**：把 `aid` 换成不存在的 `-bqqbQ0-NOTEXIST0K3ToS6o-4g.jpg`，返回**完全相同**的字符串。说明这是 pid 级前置拦截，与 `aid` 内容无关，换参无法绕过。

5. **追加位置：`1=末尾`、`2=开头` 都生效**（2026-12-11 00:33 受控实测）。`pid=719421529` 那次 `content` = 原正文 + `<br/>===2026-12-11 00:13===` + `<br/>[img]…[/img]`，是**末尾追加**（`modify_append=1`）——那句 `===时间===` 是服务端生成的，不是用户输入，所以"开头不生效"是误判。上一节的 `pid=869127456` 复查为 `alterinfo` 空、无 `attachs`、正文未变，**当时只拦截到提交体、并未真正写入**。

6. **服务端会自动插入时间分隔线，客户端不要自己加**：`pid=835170143`（`fid=-10000004`、`tid=44276715`、2025-08-07 发布、无附件）以 `modify_append=2` 提交 `post_content="===TEST-KAITOU-20261211-0055==="`，回读为
   `===2026-12-11 00:33===<br/>===TEST-KAITOU-20261211-0055===<br/>===2025-08-07 21:29===<br/>[pid=835169517]…[/pid]<br/><br/>疑似解析错误`
   —— 新内容被夹在「本次编辑时间」与「原发帖时间」两行 `===yyyy-MM-dd HH:mm===` 之间插到开头；末尾追加则只在原文后补一行「本次编辑时间」。故 `post_content` **只带追加正文**，自带时间戳会重复一行。

7. **客户端结论**：超时续写态**保留附件区**——允许上传（服务端接受）；允许点「删除」（服务端会拒绝并给出原话，这个反馈对用户有价值，不做前端预判拦截）；删除失败时以服务端 `attachs` 为准，不擅自改本地列表。「末尾/开头」单选**两项都有效**，保留。


---

## 实测补充（2026-12-11，用 `prepare` 反查「回复为什么不可见」）

> 场景：`read.php?pid=<pid>` 返回了页面骨架，但该楼不在 `__R` 里（「不可见楼层是空槽位」，见 `TopicReadApi.md`）。客户端只知道"看不到"，不知道"为什么"——**`post.php` 的 prepare 会让服务端把原因说出来**。全程只读，不产生任何写操作。

1. **先取定位信息**：即使该楼不可见，`read.php?pid=<pid>&__output=11` 的 `__T` 仍返回 `tid`/`fid`/`subject`，`__ROWS` 也有值，只是 `__R` 无行。实测 `pid=890371143` → `__T{tid:37938704,fid:-547859}`、`__ROWS=1`、`__PAGE={1,1,20}`、**本页 0 行**。

2. **用 `action=reply`（或 `quote`）发 prepare**，body 带 `fid`/`tid`/`pid`（不带 `step`）：

| `action` | 实测返回（`pid=890371143`） | 说明 |
|---|---|---|
| `reply` | `58:此回复被锁定` | **这就是该楼不可见的原因** |
| `quote` | `58:此回复被锁定` | 同上 |
| `modify` | `23:只有作者或版主可以修改内容` | ⚠️ **不能用 modify 探测**：它先校验归属，非作者时「归属错误」会把真实原因盖住 |

3. **对照（证明 `58` 不是账号或链路问题）**：`pid=835170143`（正常可见楼）同样发 `action=reply&fid=-10000004&tid=44276715&pid=835170143`，返回无 `error`，`data.content` 是回复脚手架 `[b]Reply to [pid=835170143,44276715,1]Reply[/pid] Post by [uid=10000001]…`。

4. **403 类错误信封形态**：`error={"0":"58:此回复被锁定","1":"<br/><a href='/nuke.php?__lib=view_privilege&__act=view&id=-547859'>[查看所需的权限/条件]</a>","2":""}`，`data.__MESSAGE={"0":58,"1":"此回复被锁定","2":"<同一段链接>","3":403}`。`error[1]` / `__MESSAGE[2]` 里的 `view_privilege&id=<fid>` 就是官方「为什么看不到」的入口（本仓库已有 `PrivilegeDialog` 对接 `view_privilege`）。

5. **错误码补充**：`58` = 此回复被锁定（此前未记录）。与已知的 `23`（非作者/版主）、`39`（发言冷却）、`56`（版面 ID 不存在）、`2048`（参数/长度/未登录）并列。注意 **fid 缺失会被前置拦成 `56:版面ID0不存在`**，所以必须先拿到 `fid`。
   **`59` = 此回复正等待审核**（`[实测]` 2026-12-26，`pid=888079094`、`tid=47928797`、`fid=-10000004`）：该楼作者本人请求 `read.php?tid=47928797&page=1` 时 `__R` 仍返回该行但 `type=512`（位 9 审核中）；换其他账号读同一页，`__R` 为 19 行、该楼整行缺失，`read.php?pid=888079094&__output=11` 仍返回 `__T{tid:47928797,fid:-10000004}`；对该楼发 `action=reply&fid=-10000004&tid=47928797&pid=888079094` 的 prepare 返回数字键对象形态：`error={"0":"59:此回复正等待审核","1":"<view_privilege…>","2":""}`、`data.__MESSAGE={"0":59,"1":"此回复正等待审核","3":403}`。客户端不能只按「不存在」处理：`to=1` 定位回来找不到目标楼时也要先 prepare，把 `59:此回复正等待审核` 等服务端报错透出，问不出原因才回退「找不到对应楼层」。

6. **客户端可行做法（已落地，见 `NGA-WEB-VITE/src/api/replyDiagnosis.ts`）**：用该楼 `tid/fid/pid` 发一次只读 `action=reply` prepare → 显示 `__MESSAGE[1]`，有 `view_privilege` 链接时带上 `id=<fid>`。落地位置只有两处，都是**手上确实有 pid** 的场景：

   - 主题页 hash 锚点定位失败时（`TopicReadView.scrollAndReport`）：`#P<pid>` / `#pid<pid>Anchor` 解析出 pid，`tid/fid` 已在 `detail` 里，只需一次 prepare；
   - 点 `[pid]` 旁 `+` 打开的「回复内容」弹窗取不到回复时（`PidPeekDialog` / `store/pidPeek`）：弹窗只有 pid，需先用 `read.php?pid=&__output=11` 的 `__T` 补 `tid/fid`（该楼不可见时 `__T` 照常返回），再发 prepare；
   - Android 正文页 `pid + to=1` 定位后目标楼不在返回页（`TopicReadViewModel` / `TopicReadScreen`）、以及 `read.php?pid=` 反查 tid 失败（`HomeScreen` / `UserScreen` / `TopicReadScreen` 的 `[pid]` 链接）：都先走 `ReplyDiagnosisApi.explain` 发一次 `action=reply` 只读 prepare，有结论展示服务端报错，无结论回退「找不到对应楼层」。Android 共享 `Envelope.of` 也兼容 `data.__MESSAGE` 数字键对象/数组的「`[0]`=纯数字码、`[1]`=文案」形态（不依赖顶层 `error.0` 是否带 `code:` 前缀），`ReplyDiagnosisApiTest` 覆盖真实 HTTP 403、纯 `__MESSAGE` 形态与数字键错误形态。

   ⚠️ **不能在「该楼层当前不可见」的占位块上加按钮**：占位槽只有 `lou`，`item` 是 `undefined`，**拿不到 pid**，无法发起诊断（用户指正，2026-12-11）。

   ⚠️ 两类错误要过滤掉，否则会把"我方状态"误报成"这楼看不见的原因"：`39`（发言冷却）、`2048`（未登录/参数）。另外结果要缓存（每块只诊断一次），不要随渲染重复请求。

---

## 投票创建（`newvote*` + `post_opt`，`[权威]` 官方 JS，2026-12-11）

来源：`post.js:2124-2225`（表单行）、`post.js:1665-1700`（提交拼装）、`post.js:53-58`（`postOptBit` 位值）、`common.js:436-442`（`genForm` 字段顺序）。

**请求**：与发帖同一入口 `POST post.php`（`action=new`；`modify` 主楼且无既有投票时也可带），字段为：

| 字段 | 取值 | 说明 |
|---|---|---|
| `newvote` | 多行文本 | 每行一个选项；多组在分组标题前加 `===`（结算按组） |
| `newvote_type` | `0`/`1`/`2` | `0` 投票、`1` 投注铜币（需更高权限）、`2` 评分（版主） |
| `newvote_max` | 整数 | 每人每组最多可选；`0`=不限 |
| `newvote_end` | 整数 | 多少小时后结束 |
| `newvote_betmax` / `newvote_betmin` | 整数 | 投注/评分区间（**max 在 min 之前**，与表单顺序一致） |
| `newvote_limit` | 整数 | 参与投票的声望限制 |
| `post_opt` | 位掩码 | 可见性：`0` 即时、`2048`=提交后可见（`_OPT_VOTE_REPLY_VIEW`）、`4096`=结束后可见（`_OPT_VOTE_END_VIEW`） |

**前置校验（`post.js:3326-3329`）**：`vote_type=1`（投注）必须带 `newvote_end`；`post_opt` 带 2048/4096 时同样必须带 `newvote_end`，否则官方直接拦「投票后可见/结束后可见 必须有结束时间」。

**已知服务端限制**：投注帖需更高权限（`你没有权限发布投注`，见 `00-conventions.md` §9.14）；bot 账号 10000002 在 `fid=-10000004` 发主题返回 `16:帐号权限不足`（2026-12-11 复核，非客户端问题）。

**客户端落地**：`NGA-WEB-VITE/src/api/post.ts` 的 `VoteCreateParams` + `voteBodyOf()`；UI 在 `components/PostForm.vue`（仅新主题显示，编辑主楼不改既有投票）。

---

## 实测补充（2026-12-12，`post_content` 含非 GBK 字符触发 2048 误报：内容过短或过长）

**现象**：导出的画像分析 BBCode（2316 字符 / UTF-8 2956 字节 / GBK 2639 字节，远在 6~65530 内）发回复，报 `2048:内容过短或过长(6~65530 byte)`。内容中唯一的 GBK 外字符是引用主题标题里的 😨（U+1F628；NGA 客户端可发 emoji，标题里出现）。

**机制**：
1. 服务端按 GBK 存储；`__inchst=UTF-8` 提交的 UTF-8 内容需服务端转成 GBK。
2. UTF-8 页面（web-vite `URLSearchParams`/fetch）全 UTF-8 直发，emoji 原样到达；**服务端 GBK 转码失败后按转码结果判长** → 报 6~65530 文案，与真实长度无关。`2048` 的语义面在「参数/长度/未登录」之外再 +1：**GBK 转码失败**。
3. 官方 GBK 页面无此问题：HTML 表单提交规范会把页面编码表示不了的字符自动转成 `&#码点;` 数字字符引用，服务端收到纯 GBK 字节。

**客户端修复（已落地）**：提交前逐 code point 判定能否无损编码为 GBK，不能则替换为 `&#<十进制码点>;` 实体（服务端渲染时还原）：
- Kotlin：`GbkSafe.encodeNotGbk`（`NGA-WEB-API/kotlin/.../core/GbkSafe.kt`，已接入 `PostApi.sendNew/sendModify/sendReply` 与 `TopicReplyApi.send` 的 `post_content`；2026-12-19 安卓端补齐对齐 web-vite）。
- web-vite：`utils/gbkSafe.ts` 的 `encodeNotGbk`（应用在 `sendPost` 的 `post_content`）。区间表由 .NET GB2312(936) 编码器**往返验证**生成（24070 可编码码点 → 142 区间，规避 best-fit 误判；U+9FA6 后基本区不含、PUA E000-E864 含、增补平面全不含），生成脚本 `NGA-WEB-API/.tmp/gen-gbk-ranges.ps1`（临时脚本，用完即删，生成方式见 `gbkSafe.ts` 头注释）。
- 验证：对含 😨 的 2316 字符内容，转义后 `😨 → &#128552;`，其余原样，GBK 编码往返完全无损（2646 字节）；「蓝❄️球」转义为 `蓝&#10052;&#65039;球`（U+2744 与 U+FE0F 均不在 GBK，2026-12-19 实测复现于回复正文）。

**未覆盖 / 待验证**：
- `post_subject`（标题）被粘贴 emoji 同样可能触发（服务端处理链路相同），Kotlin 未转义；web-vite 暂不处理（保持与已验证参考一致），实测复现后再加。
- 私信 `mgmt send_new_pm` 的 content、投票 `newvote` 选项等其它写入口是否同机制，未实测。

---

## 附加实测（2026-12-14，Android 客户端 prepare 链路）

**合集（collection）主题不可回复**：`POST /post.php`（query `__output=8&__inchst=UTF8`，body `action=reply&fid=<FID>&tid=<TID>&pid=<PID>`）在**合集内主题**上返回

```json
{"error":{"0":"2048:你不能回复一个集合"},"time":…}
```

HTTP 200 + 纯 `error.0`（无 `data`）。客户端要求：

| 项 | 结论 |
| --- | --- |
| 触发条件 | 主题属于合集（`stid != 0` / 楼层 `pid` 为 0 的合集入口主题） |
| 客户端处理 | 弹窗打开即 `prepare`，失败文案**剥掉 `2048:` 前缀**后展示（App 走 `userMessage()` 的 `stripServerCode`） |
| 不要做的事 | 不要把它当网络错误重试；也不要据此禁用整个楼层菜单——普通主题同样走这条接口 |

**附带**：`error.0` 的业务码前缀（`2048:`、`39:` 等）属日志信息，界面展示统一剥离（`00-conventions.md` §9.28 的同口径）。

---

## 发帖选项核准（2026-12-15，Android 客户端接线）

四路来源交叉核准（`[权威]` 官方 `post.js`、`[次要]` web-vite `src/api/post.ts`、旧 App `PostParamBuilder.kt`/`PostActivity.kt`、本层 `PostApi.kt`）。字段名与取值：

| 选项（语义） | body 字段 | 取值 | 作用域 | 来源 |
| --- | --- | --- | --- | --- |
| 隐藏 | `hidden` | 纯整数三态：`0`=不改变 / `1`=隐藏（仅版主可见）/ `2`=取消隐藏；**未改动不下发**（等同 `0`）。客户端按「初始隐藏态 + 当前勾选」折算：未变→不发、未隐藏→勾选=`1`、原隐藏→取消=`2`（2026-12-31 更正旧口径「开→`1`、关→不带；回复不发」） | 新主题 / 回复 / 引用 / 编辑（官方 `post.js` 表单行 `o_hidden` 对四种动作都渲染，普通账号可见可勾选）；贴条 `comment=1` 不透传 | `[权威]` `post.js:1693,1909,3639`；`[实测]` 2026-12-31 `pid=892203652` |
| 匿名 | `anony` | 真值归一 `1`；关→不发 | 新主题 / 回复 / 引用；**编辑（modify）禁用且丢弃** | `[权威]` `post.js:1706,1923,3296,3660`；`[次要]` `post.ts:442`、`PostActivity.kt:243` |
| 回复仅一次 | `tpic_misc_bit1` 位 `1073741824`（官方 JS + 旧 App + web-vite 口径） | 把 `2^30` 位或进 `tpic_misc_bit1`；`reply_once` 旧字段已废弃不发送 | **仅新主题**；回复 / 引用 / 编辑丢弃 | `[权威]` `post.js:50,1666,1927,3664`、`TopicStatus.kt:38`；`[次要]` `post.ts` |
| 同步动态 | `post_opt` 位 `8192`（`_OPT_REPLY_FOLLOW_PUSH`） | 无位时**整个字段不发** | **仅回复 / 引用**；新主题丢弃；官方还需 `userBit & 512` 权限位才显示勾选 | `[权威]` `post.js:56,1677,1936,3667`；`[次要]` `PostOption.kt:23`、`PostParamBuilder.kt:57` |

**口径裁决（2026-12-16）**：`reply_once` 只是 web-vite 的旧字段，已移除并与官方对齐为 `tpic_misc_bit1=1073741824`（仅新主题发送）；web-vite 表单暂未接线该开关。

**范围外未纳入选项模型**：`self_reply`（仅自己/版主可回复，位 `256`，官方仅 NEW 建勾选）、`reply_anony`（回复匿名，仅 NEW + 版主权限）、投票可见性位 `2048/4096`（属投票创建，见「投票创建」节）。

**客户端实现**：接口层 `PostApi.PostOptions(hidden, anonymous, replyOnce, followPush)` + 纯函数 `postOptValue(options, isNewTopic): Int?`（折算 `post_opt`，无位返回 `null` 表示不发该字段）；`sendNew` / `sendReply` / `sendModify` 均加尾随 `options: PostOptions? = null`，编辑态强制丢弃匿名 / 单贴回复 / 同步动态。`hidden` 自 2026-12-31 起为三态枚举 `PostApi.PostHidden`（`NOT_CHANGE(0)/HIDDEN(1)/CANCEL(2)`）；`PreparedModify.hidden` 回显当前隐藏态；Web `post.ts` 用 `hiddenParamOf(initiallyHidden, checked)`，Android 用同名纯函数折算后传给 `PostOptions`。

### 实测补充（2026-12-31，编辑 `hidden` 三态与回显字段，`pid=892203652`）

测试对象：`tid=48157607`、`fid=-993945` 下回复 `pid=892203652`（uid 39841854，本地 nginx 反代 `/api/post.php?__output=8&__inchst=UTF8`）。

| 步骤 | 提交 | prepare 回读 |
| --- | --- | --- |
| 初始 | — | `post_type=0`、`type=0`、`if_hidden` 字段**缺失** |
| 隐藏 | `action=modify&fid=-993945&tid=48157607&pid=892203652&post_subject=&post_content=<prepare 原文>&nojump=1&lite=htmljs&step=2&hidden=1` | 成功；`post_type=514`（512+2）、**`if_hidden="1"`**，`content` 与原文逐字节一致 |
| 不传 `hidden` | 同上但去掉 `hidden` | 成功；`post_type=514`、`if_hidden="1"`——**不传保持原隐藏态** |
| 取消隐藏 | 同上，`hidden=2` | 成功；`post_type=512`、`if_hidden` 缺失——隐藏位清除 |

1. **回显口径**：`if_hidden == "1"` 或 `(post_type & 2) != 0` 即隐藏；未隐藏时 `if_hidden` 缺失。编辑隐藏态建议以 `if_hidden` 为主、`post_type & 2` 兜底。
2. **`post_type` 含其它状态位**：本次编辑后 `post_type`/阅读页 `type` 停在 `512`（bit9 审核标记），与隐藏无关；**不能按 `post_type == 0` 判断「未隐藏」**。
3. **回复 / 引用**：官方 `genForm` 对 reply/quote 同样渲染隐藏勾选；2026-12-31 用户确认「允许回复勾选隐藏」，契约层对 reply/quote 透传 `hidden`（贴条 `comment=1` 仍不透传）。新主题与新建回复带 `hidden=1` 的服务端回读待补实测。
4. **限流**：`prepare` 与提交共用发言间隔（`39:你在N秒后方可发言`），逐次请求间隔需大于限流窗口。
5. **客户端落点**：Kotlin `PostApi.PostHidden` / `PostOptions.hidden` / `PreparedModify.hidden` / `putOptions`；Web `api/post.ts` `hiddenParamOf` + `PrepareInfo.hidden` + `sendPost` 透传 `hidden`（不再固定发 `2`），`PostForm.vue` 四种表单均显示「隐藏内容，仅版主可见」并回显；Android `ui/post/PostOptionsDialog.kt` `hiddenParamOf`、`EditViewModel.initiallyHidden` / 选项默认勾选、`PostViewModel` / `QuickReplyViewModel` 提交折算、贴条不展示选项。

## 最近附件（`get_recent_attach`）客户端差异（2026-12-15，Android 接线）

`[权威]` 官方 `post.js:2221-2269` 只在 **回复 / 引用 / 编辑** 表单的附件区下方渲染「最近附件」行，**新主题表单不出现**（新主题尚无历史附件，服务端按 `tid` 取，而新主题还没有 `tid`）。Android 侧据此收窄：

- 入口：仅 `EditScreen`（编辑楼层）与 `ReplyScreen`（回复/引用）显示；`PostScreen`（新主题）**不显示**，`AttachmentSection(recentEnabled = false)` 默认关，即使复用同一组件也不会误显示。
- 位置差异：回复页放在**编辑器上方**而不是官方「附件区下方」。原因：`ReplyScreen` 走 `PostEditor` 独立链路，本身没有附件上传区；放到编辑器下方时会被软键盘/输入区挤到屏幕外（实测看不到入口）。语义不变，均为「打开附近附件列表 → 选尺寸 → 插到正文光标处」。
- 数据口径：`POST /nuke.php?__lib=attachment&__act=get_recent_attach&__output=3`，`tid` 在 body；响应是两层数字键对象 `data["0"]["0"]`，无附件为 `{}`（映射为空列表），请求失败**静默**不打扰发帖表单（客户端仅在用户显式点「最近附件」/「重试」时发请求，不随页面进入自动拉取）。
- 插入：图片按 12.13 五档尺寸（完整大小 / `.medium` 640 / `.thumb` 320×240 / `.thumb_s` 130×97 / `.thumb_ss` 60×45）拼 BBCode，非图片直插 `[attach]…[/attach]`；BBCode 由本层 `AttachSnippet.bbCode(item, suffix)` 生成，app 侧不自拼字符串。
- 实测：`tid=48092128` 双层结构解析正常（2026-12-12）；`tid` 无附件时返回 `{}`（2026-12-15 真机）。

