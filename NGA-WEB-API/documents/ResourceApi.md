# ResourceApi（静态资源/表情/BBCode 资源）

> 对应 Kotlin 文件：`D:/work/source/kotlin/nga-web-api/src/main/kotlin/com/gin/nga/api/ResourceApi.kt`（`ResourceApi.kt:16-37`）
> 主要官方 JS 来源：`NGA-OFFICIAL-JS/scripts.json:2-31`、`NGA-OFFICIAL-JS/README.md:24-39`、`data/bbscode.js:1-59,3860-3876,4852-4854`、`data/bbscodeSpec.js:341-345,547`、`data/common.js:3905-3953`、`data/commonSpec.js:356-359,1886-1907`、`data/imgEdit.js:1378-1400,1435-1464,1472-1593`、`data/service.js:1-38`。
> 来源标记：`[权威]` 官方 JS；`[次要]` Kotlin；`[实测]` 本地只读请求；`[待确认]` 证据不足。**2026-12-07 已实测（#1/#2/#3/#8/#10/#11，UA=`NGA_WP_JW`）**；#12 userImage 与其余写操作**未执行实测**。静态 JS 资源不使用 `__output`，示例不含真实 Cookie。

## 接口清单

| # | 接口 | 方法 | 路径 | 来源 | 契约状态 |
|---:|---|---|---|---|---|
| 1 | 首页版面入口 `indexForums` | GET | `/proxy/cache_attach/bbs_index_data.js` | `[权威]` + `[次要]` | JS 带缓存戳，Kotlin 无 query |
| 2 | BBCode 核心资源 `bbsCode` | GET | `/common_res/js_bbscode_core.js` | `[权威]` + `[次要]` | 静态 JS 变量 |
| 3 | UI 资源 `ui` | GET | `/common_res/js_commonui.js` | `[权威]` + `[次要]` | 含 `__AVATAR_LIST` |
| 4 | 表情包脚本 `bbscodeSpec` | GET | `/ngabbs/nga_classic/js_bbscode_smiles.js` | `[权威]`（Kotlin 未覆盖） | 静态脚本 |
| 5 | BBCode Markdown 脚本 `bbscodeMd` | GET | `/common_res/js_bbscode_md.js` | `[权威]`（Kotlin 未覆盖） | 静态脚本 |
| 6 | 合并数据脚本 `combine` | GET | `/proxy/cache_attach/js_combine_data.js` | `[权威]`（Kotlin 未覆盖） | 静态脚本 |
| 7 | Service Worker 脚本 `service` | GET | `/js_service.js` | `[权威]`（Kotlin 未覆盖） | 非数据 API |
| 8 | B 站视频转换 `urlConvBili` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | `__output=3` |
| 9 | 游戏信息 `authYs4funGameInfo` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | `__output=3` |
| 10 | 头像编辑信息 `setAvatarGet` | GET | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | `raw=3` |
| 11 | 签名图片编辑信息 `setSignGetEdit` | GET | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | `__output=3` |
| 12 | 用户图片上传/列表/删除 `userImage` | POST | `<uploadbase>` | `[权威]`（Kotlin 未覆盖） | `__output=1`；未执行实测 |

公共鉴权：静态 JS 资源由浏览器直接加载，Cookie 由浏览器按同域策略携带；PHP 接口示例统一使用占位符 `ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>`（`00-conventions.md:31-44,173-176`）。

错误形态：PHP 接口按公共 `error` / 空 `data` 规则处理（`[权威]` `lib.js:367-399,1121-1153`）。附件上传类接口另有 `error_code` / `msg` 分支（`imgEdit.js:1400,1491-1494`）。静态资源无 `error` 信封，以 JS 加载失败或变量缺失表现。

---

## 1. 首页版面入口 `indexForums` `[权威]` `[次要]`

**来源**：`[权威]` `commonSpec.js:356-359`（`__API.indexForumList`）、`commonSpec.js:1893-1904`（`doRequest` 取 `d.data[0]`）；`[次要]` `ResourceApi.kt:21-22`、`IndexForumsBody.kt:12-53`。`scripts.json:13` 列出同目录的 `js_combine_data.js`，可佐证 `/proxy/cache_attach/` 路径。
**请求**：`GET https://img4.nga.cn/proxy/cache_attach/bbs_index_data.js?7<time>`；Kotlin 为 `@GET("proxy/cache_attach/bbs_index_data.js")`，无 query。
**`__output`**：不适用（静态 JS 资源）。Kotlin 的 `JsResponseInterceptor` 会剥离 `window.script_muti_get_var_store=` 前缀（`[次要]` `JsResponseInterceptor.kt:20-29`），属客户端处理。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `?7<time>` | string | 否 | path/query | `Math.floor(__NOW/7200)` 拼接在 `7` 后 | 2 小时桶 | JS 缓存戳 | `[权威]` `commonSpec.js:358` | 静态推导 |
| `__output` | — | 否 | — | 不适用 | — | 静态 JS 无此参数 | — | 不适用 |

**请求示例（静态推导）**：
```bash
curl -sS 'https://img4.nga.cn/proxy/cache_attach/bbs_index_data.js?7<TIME_BUCKET>'
```
**响应结构示意（`[实测]` 2026-12-07：成功，约 47KB）**：`data["0"].all` 下按分类分组（`wow/...`），每组含 `id/name/content`，版面项实测字段 `fid/name/info/nameS/bit`——`commonSpec.js:1903` 取 `d.data[0]` 的静态推导吻合。Kotlin 以 `NgaResponse<SingleData<IndexForumsBody>>` 解析，`IndexForumsBody` 别名 `all`、`__IMG_BASE`、`__COMMONRES_PATH` 等（`[次要]` `IndexForumsBody.kt:12-42`）。
**错误**：`doRequestIfErr` 检查 `error` / 空 `data`，超时分支使用 `tt` 重试一次（`commonSpec.js:1896-1902`）。

---

## 2. BBCode 核心资源 `bbsCode` `[权威]` `[次要]`

**来源**：`[权威]` `scripts.json:6`（`https://img4.nga.cn/common_res/js_bbscode_core.js?1342409`）、`bbscode.js:1-59`（`ubbcode.fonts` / `fontSize` / `fontColor` / `smiles`）、`post.js:1829-1831,640`；`[次要]` `ResourceApi.kt:28-29`、`BbsCodeBody.kt:8-12`、`BbsCodeConverter.kt:52-118`。
**请求**：`GET https://img4.nga.cn/common_res/js_bbscode_core.js`。
**`__output`**：不适用（静态 JS 资源）；版本 query `?1342409` 为缓存戳，非输出模式。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| 版本 query | int | 否 | query | `1342409`（快照值） | — | `scripts.json` 中的缓存版本 | `[权威]` `scripts.json:6` | 静态推导 |
| `__output` | — | 否 | — | 不适用 | — | 静态 JS 无此参数 | — | 不适用 |

**请求示例（静态推导）**：
```bash
curl -sS 'https://img4.nga.cn/common_res/js_bbscode_core.js?1342409'
```
**响应结构示意（静态推导，未实测）**：JS 变量 `ubbcode.fonts`（字体别名→名称）、`ubbcode.fontSize`（字号键）、`ubbcode.fontColor`（颜色键）、`ubbcode.smiles`（分组→表情映射，含 `_______name`）（`bbscode.js:4,24,32,59`）。Kotlin 将其转成 `BbsCodeBody.fonts/fontSize/fontColor/emoteGroup`（`BbsCodeConverter.kt:38-47`、`EmoteGroup.kt:10-23`）。
**错误**：JS 通过 `if (!window.ubbcode) var ubbcode={}` 兜底（`bbscode.js:1`）；无标准错误信封。

---

## 3. UI 资源 `ui` `[权威]` `[次要]`

**来源**：`[权威]` `scripts.json:3`（`https://img4.nga.cn/common_res/js_commonui.js?5871374`）、`common.js:3905-3953`（`__AVATAR_LIST`）、`common.js:3839-3962`（头像 buff 使用）；`[次要]` `ResourceApi.kt:35-36`、`UiResource.kt:8-9`、`UiResourceConverter.kt:30-58`。
**请求**：`GET https://img4.nga.cn/common_res/js_commonui.js`。
**`__output`**：不适用（静态 JS 资源）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| 版本 query | int | 否 | query | `5871374`（快照值） | — | `scripts.json` 中的缓存版本 | `[权威]` `scripts.json:3` | 静态推导 |
| `__output` | — | 否 | — | 不适用 | — | 静态 JS 无此参数 | — | 不适用 |

**请求示例（静态推导）**：
```bash
curl -sS 'https://img4.nga.cn/common_res/js_commonui.js?5871374'
```
**响应结构示意（静态推导，未实测）**：JS 变量 `__AVATAR_LIST` 的键为 buff id，值为图片文件名字符串或 `{url, append, func}` 对象（`common.js:3905-3953`）。Kotlin 正则提取该变量并组装 `UiResource.avatarBuffs`，URL 规则为 `<baseUrl>/ngabbs/face/<filename>`（`[次要]` `UiResourceConverter.kt:30-58`、`AvatarBuff.kt:16-21`）。
**错误**：JS 加载器失败回调由 `__SCRIPTS` 处理；无标准错误信封，待确认。

---

## 4. 表情包脚本 `bbscodeSpec` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `scripts.json:7`（`https://img4.nga.cn/ngabbs/nga_classic/js_bbscode_smiles.js?2966394`）、`bbscodeSpec.js:547`（`var bbscodesmiles = ubbcode.smiles`）。
**请求**：`GET https://img4.nga.cn/ngabbs/nga_classic/js_bbscode_smiles.js`。
**`__output`**：不适用（静态 JS 资源）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| 版本 query | int | 否 | query | `2966394`（快照值） | — | 缓存版本 | `[权威]` `scripts.json:7` | 静态推导 |
| `__output` | — | 否 | — | 不适用 | — | 静态 JS 无此参数 | — | 不适用 |

**请求示例（静态推导）**：
```bash
curl -sS 'https://img4.nga.cn/ngabbs/nga_classic/js_bbscode_smiles.js?2966394'
```
**响应结构示意（静态推导，未实测）**：脚本把 `ubbcode.smiles` 赋给 `bbscodesmiles`，与 `bbsCode` 中的 `ubbcode.smiles` 形态一致；是否覆盖核心资源中的表情表待确认（`bbscodeSpec.js:547`）。
**错误**：无标准错误信封。

---

## 5. BBCode Markdown 脚本 `bbscodeMd` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `scripts.json:29`（`https://img4.nga.cn/common_res/js_bbscode_md.js?120439`）、`README.md:33-36`（资源分类说明）。
**请求**：`GET https://img4.nga.cn/common_res/js_bbscode_md.js`。
**`__output`**：不适用（静态 JS 资源）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| 版本 query | int | 否 | query | `120439`（快照值） | — | 缓存版本 | `[权威]` `scripts.json:29` | 静态推导 |
| `__output` | — | 否 | — | 不适用 | — | 静态 JS 无此参数 | — | 不适用 |

**请求示例（静态推导）**：
```bash
curl -sS 'https://img4.nga.cn/common_res/js_bbscode_md.js?120439'
```
**响应结构示意（静态推导，未实测）**：脚本内容未在本次阅读的调用点中消费，变量/导出形态待确认；仅确认 URL 与快照版本。
**错误**：无标准错误信封。

---

## 6. 合并数据脚本 `combine` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `scripts.json:13`（`https://img4.nga.cn/proxy/cache_attach/js_combine_data.js`）、`README.md:36`（动态合并脚本）、`combine.js:4,7`（同目录下的图标/头衔基础路径）。
**请求**：`GET https://img4.nga.cn/proxy/cache_attach/js_combine_data.js`。
**`__output`**：不适用（静态 JS 资源）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| 缓存参数 | string | 否 | query | `README.md:36` 观察到 `Math.floor(__NOW/300)` 缓存戳 | 5 分钟桶 | `scripts.json` 快照未保留具体 query | `[权威]` `README.md:36`、`scripts.json:13` | 待确认 |
| `__output` | — | 否 | — | 不适用 | — | 静态 JS 无此参数 | — | 不适用 |

**请求示例（静态推导）**：
```bash
curl -sS 'https://img4.nga.cn/proxy/cache_attach/js_combine_data.js'
```
**响应结构示意（静态推导，未实测）**：`combine.js` 定义 `__UICON_BASE`、`__UFIMG_BASE` 等路径常量（`combine.js:4,7`）；完整数据变量待确认。
**错误**：无标准错误信封。

---

## 7. Service Worker 脚本 `service` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `scripts.json:30`（`https://bbs.nga.cn/js_service.js?778549`）、`service.js:1-38`。
**请求**：`GET https://bbs.nga.cn/js_service.js`；这是 Service Worker 注册脚本，不是数据接口。
**`__output`**：不适用（静态 JS 资源）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| 版本 query | int | 否 | query | `778549`（快照值） | — | 缓存版本 | `[权威]` `scripts.json:30` | 静态推导 |
| `__output` | — | 否 | — | 不适用 | — | 静态 JS 无此参数 | — | 不适用 |

**请求示例（静态推导）**：
```bash
curl -sS 'https://bbs.nga.cn/js_service.js?778549'
```
**响应结构示意（静态推导，未实测）**：`__VERSION`、`__ACTION_HANDLER`，监听 `install` / `activate` / `message`；`message` 支持 `eval`、`ping` 和自定义 handler（`service.js:1-38`）。
**错误**：无标准错误信封。

---

## 8. B 站视频转换 `urlConvBili` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `bbscode.js:3860-3876`。
**请求**：`POST /nuke.php?__lib=url_conv&__act=bili_from_btv&__output=3`，`id` 由 `doRequest2` 放入 body，URL 与 body 均出现 `__output=3`。
**`__output`**：`[权威]` `3`（URL 与 body 各一次）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `url_conv` | — | 模块分发 | `[权威]` `bbscode.js:3873` | 静态推导 |
| `__act` | string | 是 | query | `bili_from_btv` | — | 动作 | `[权威]` `bbscode.js:3873` | 静态推导 |
| `__output` | int | 是 | query/body | `3` | — | JS 两处均传 | `[权威]` `bbscode.js:3873,3875` | 静态推导 |
| `id` | string | 是 | body | B 站旧链接中解析出的 ID | — | 来自 `x[1]` | `[权威]` `bbscode.js:3874` | 静态推导 |

**请求示例（静态推导）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=url_conv&__act=bili_from_btv&__output=3' \
  --data-urlencode 'id=<VIDEO_ID>' \
  --data-urlencode '__output=3'
```
**响应结构示意（`[实测]` 2026-12-07）**：`id=BV1GJ411x7h7` 返回 `{ "data": { "0": 404, "1": <ts>, "2": 404 }, "time": <ts> }`——`data[0]=404` 触发"未找到视频"分支（`bbscode.js:3865-3871` 静态推导吻合）；有效 BV 号的成功形态（拼播放器地址）未验证。
**错误**：`doRequestIfErr` 返回错误时 `alert`（`bbscode.js:3862-3864`）。

---

## 9. 游戏信息 `authYs4funGameInfo` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `bbscodeSpec.js:341-345`。
**请求**：`POST /nuke.php?__lib=auth_ys4fun&__act=get_game_info&__output=3`；`uid`、`key`、`game_id` 由 `doRequest2` 放入 body。
**`__output`**：`[权威]` `3`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `auth_ys4fun` | — | 模块分发 | `[权威]` `bbscodeSpec.js:341` | 静态推导 |
| `__act` | string | 是 | query | `get_game_info` | — | 动作 | `[权威]` `bbscodeSpec.js:341` | 静态推导 |
| `__output` | int | 是 | query | `3` | — | JS 固定 | `[权威]` `bbscodeSpec.js:341` | 静态推导 |
| `uid` | uid | 是 | body | 用户 ID | — | — | `[权威]` `bbscodeSpec.js:342` | 静态推导 |
| `key` | string | 是 | body | 游戏标识 | — | 来源待确认 | `[权威]` `bbscodeSpec.js:343` | 静态推导 |
| `game_id` | int | 是 | body | `128`（快照值） | — | 其他取值待确认 | `[权威]` `bbscodeSpec.js:344` | 静态推导 |

**请求示例（静态推导）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=auth_ys4fun&__act=get_game_info&__output=3' \
  --data-urlencode 'uid=<UID>' \
  --data-urlencode 'key=<KEY>' \
  --data-urlencode 'game_id=128'
```
**响应结构示意（静态推导，未实测）**：JS 回调 `d.data` 用于渲染游戏信息（`bbscodeSpec.js:337-340`）；字段全集待确认。
**错误**：按公共规则；未实测。

---

## 10. 头像编辑信息 `setAvatarGet` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `imgEdit.js:1435-1464`。
**请求**：`GET /nuke.php?__lib=set_avatar&__act=get&uid=<uid>&edit=1&raw=3`。
**`__output`**：`[权威]` JS 使用 `raw=3`，未传 `__output`；待确认。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `set_avatar` | — | 模块分发 | `[权威]` `imgEdit.js:1437` | 静态推导 |
| `__act` | string | 是 | query | `get` | — | 动作 | `[权威]` `imgEdit.js:1437` | 静态推导 |
| `uid` | uid | 是 | query | 用户 ID | — | — | `[权威]` `imgEdit.js:1437` | 静态推导 |
| `edit` | int | 是 | query | `1` | — | 编辑模式 | `[权威]` `imgEdit.js:1437` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `imgEdit.js:1437` | 静态推导 |

**请求示例（静态推导）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=set_avatar&__act=get&uid=<UID>&edit=1&raw=3'
```
**响应结构示意（`[实测]` 2026-12-07：成功）**：`data[0]` = 头像列表（`|` 分隔多头像 URL 串）、`data[1]` = checksum、`data[2]` 未观察到（`uploadbase` 可能在无编辑操作时省略，JS 会移除其中的 `checksum=...&` 段）（`imgEdit.js:1443-1447` 静态推导吻合）。
**错误**：`doRequestIfErr` 返回错误时 `alert`（`imgEdit.js:1440-1442`）。

---

## 11. 签名图片编辑信息 `setSignGetEdit` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `imgEdit.js:1509-1523`（`getck`）。
**请求**：`GET /nuke.php?__lib=set_sign&__act=get_edit&uid=<uid>&opt=<opt>&__output=3`。
**`__output`**：`[权威]` `3`。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `set_sign` | — | 模块分发 | `[权威]` `imgEdit.js:1521` | 静态推导 |
| `__act` | string | 是 | query | `get_edit` | — | 动作 | `[权威]` `imgEdit.js:1521` | 静态推导 |
| `uid` | uid | 是 | query | 用户 ID | — | — | `[权威]` `imgEdit.js:1521` | 静态推导 |
| `opt` | int | 是 | query | 图片类型/槽位；`16` 用于删除分支 | — | JS 用 `(opt\|0)` 兜底 | `[权威]` `imgEdit.js:1521,1503` | 静态推导 |
| `__output` | int | 是 | query | `3` | — | JS 固定 | `[权威]` `imgEdit.js:1522` | 静态推导 |

**请求示例（静态推导）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=set_sign&__act=get_edit&uid=<UID>&opt=<OPT>&__output=3'
```
**响应结构示意（`[实测]` 2026-12-07：成功）**：`opt=1` 返回 `{ "data": { "0": "", "1": "<checksum>", "2": "https://img8.nga.cn/attach.php?checksum=<...>&opt=" }, "time": <ts> }`——`data[1]` checksum、`data[2]` 动态上传地址（`imgEdit.js:1515-1518` 静态推导吻合），`data[0]` 为签名图（当前为空）。**动态 `<uploadbase>` 需从此响应取得**（静态推导验证）。该 `uploadbase` 请求 `func=uupload` / `uget`。
**错误**：`doRequestIfErr` 返回错误时 `alert`（`imgEdit.js:1512-1514`）。

---

## 12. 用户图片上传/列表/删除 `userImage` `[权威]`（Kotlin 未覆盖；`uupload` 已实测，删除未闭环）

**来源**：`[权威]` `imgEdit.js:1388-1400,1488-1502,1560-1592`；`uploadbase` 来自接口 10/11 的 `data[2]`。
**请求**：`POST <uploadbase>`，`uploadbase` 是动态地址，JS 会先移除其中的 `checksum=...&` 段再自行补 `checksum`。按 `func` 区分：`upload`（头像上传）、`uupload`（签名/用户图片上传）、`uget`（列表）、`uupload&del`（删除，配合 `opt=16`）。
**`__output`**：`[权威]` `uupload` / `uget` / 删除分支为 `1`（`imgEdit.js:1501,1575,1590`）；`upload` 分支未传 `__output`，待确认。

> 9.11 探索结论：upload 参数形态（base64 data URL `data:image/png;base64,<...>` + `upload_file_base64_1` + `checksum` + `opt`）已确认正确（与 `imgEdit.js:1545-1573` 完全吻合），但主账号槽位满（error_code=17 "用户文件过多"）无法继续——upload 写闭环（upload→list→delete）需要槽位空的 bot 账号实测。uget 空列表返回 `{data:{base:'https://user-file.nga.cn',thumbs:'',nouse:''}}`（thumbs 为空串）；`set_sign get_edit` 必须 **GET + `uid=<UID>` + `opt=<槽位>` + `__output=3`**（9.11 同步修正到 §11）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | body | `upload` / `uupload` / `uget` | — | 操作类型 | `[权威]` `imgEdit.js:1388,1498,1571,1590` | 静态推导 |
| `uid` | uid | 是 | body/query | 用户 ID | — | — | `[权威]` `imgEdit.js:1390,1498,1571,1590` | 静态推导 |
| `checksum` | string | 是 | body | 来自编辑信息接口 `data[1]` | — | 上传校验 | `[权威]` `imgEdit.js:1392,1500,1574,1591` | 静态推导 |
| `avatar` | int | 否 | body | `1` | — | 仅头像上传分支 | `[权威]` `imgEdit.js:1389` | 静态推导 |
| `lite` | string | 否 | body | `js` | — | 仅头像上传分支 | `[权威]` `imgEdit.js:1391` | 静态推导 |
| `n<uid>_<title>` | string | 否 | body | `KEEP` 或图片 data URL | — | 头像保留/新增项 | `[权威]` `imgEdit.js:1378-1383` | 静态推导 |
| `upload_file_base64_1` | string | 否 | body | `data:image/(jpg\|gif\|jpeg\|png\|webp);base64,...` | — | 图片上传内容；JS 限制 15360 KB | `[权威]` `imgEdit.js:1541-1547,1572` | 静态推导 |
| `opt` | int | 否 | body | 来自 `setSignGetEdit` 的 `opt`；`16` 用于删除 | — | 图片槽位/类型 | `[权威]` `imgEdit.js:1498,1573` | 静态推导 |
| `del` | string | 否 | body | 去掉 `[img]` 与 `.t.jpg` 后的文件名 | — | 删除分支 | `[权威]` `imgEdit.js:1499` | 静态推导 |
| `__output` | int | 否 | body | `1`（`uupload`/`uget`/删除） | — | `upload` 分支未传 | `[权威]` `imgEdit.js:1501,1575,1590` | 静态推导 |

**请求示例（`uupload` 分支已实测成功；`upload`/删除分支未实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  '<UPLOADBASE>&func=uupload&uid=<UID>&__output=1' \
  --data-urlencode 'checksum=<CHECKSUM>' \
  --data-urlencode 'upload_file_base64_1=<DATA_URL>' \
  --data-urlencode 'opt=<OPT>'
```
`<UPLOADBASE>` 必须由接口 10/11 动态取得，不可写死；示例中的 `&` 查询串直接来自 JS 拼接（`imgEdit.js:1571`）。

**编码要求（`[实测]` 2026-12-08，重要修正）**：`uupload` 上传**必须**使用 `application/x-www-form-urlencoded`（即 `--data-urlencode`）；改用 `multipart/form-data`（`-F`）返回 `ec=6`。官方 JS 上传走 `FormData`（`imgEdit.js:1541-1547`），但当前服务端仅接受 urlencoded，与头像 `upload` 分支一致。`opt` 还须同时出现在 URL 与 body 中，仅放 body 返回 `ec=3`（校验码超时）。
**`opt` 语义（`[实测]` 2026-12-08）**：

| `opt` | 用途 | 实测结果 |
|---|---|---|
| `1` | `uupload` 上传（签名图/用户图片） | 成功 |
| `16` | `delete` 删除专用 | 走上传报 `ec=6`；走删除进入删除分支 |
| 任意 | `uget` 列表 | 不区分 `opt`，共用同一文件池 |

**响应结构示意（静态推导，未实测；不代表成功）**：上传/列表分支读取 `d.data.thumbs`（`tab` 分隔）与 `d.data.base`（`imgEdit.js:1565-1567,1583-1586`）；头像 `upload` 分支读取 `d.data[0]`（`imgEdit.js:1402-1403`）；删除分支读取 `d.msg` / `d.error`（`imgEdit.js:1491-1495`）。
**错误**：头像分支 `alert(d.error_code + ' ' + (d.error || 'unknow error'))`（`imgEdit.js:1400`）；删除分支检查 `d.error` / `d.msg`（`imgEdit.js:1491-1494`）。`uupload` 已实测成功；`upload`（头像）与删除分支仍未闭环。

---

## 待确认项

- 静态资源的版本 query（如 `?1342409`）是 `scripts.json` 快照值，是否随线上变化待确认；缓存桶规则仅 `bbs_index_data.js`（2 小时）和 `combine`（5 分钟，来自 `README.md`）有证据。
- `bbscodeSpec` / `bbscodeMd` / `combine` / `service` 仅确认 URL 与脚本内容片段，完整导出变量和数据形态待确认。
- `indexForums`、`bbsCode`、`ui` 的 Kotlin 解析模型是客户端转换结果；JS 侧原始信封与字段全集待确认。
- `urlConvBili`、`authYs4funGameInfo`、`setAvatarGet`、`setSignGetEdit`、`userImage` 的响应字段仅从 JS 使用点反推，字段全集与 `opt` 枚举待确认。
- `userImage` 的 `<uploadbase>` 为动态地址，`upload` 分支的 `__output` 未确认；`uupload` 已实测成功（须 urlencoded + 双处 `opt`），`upload`/删除分支仍未实测。
- 资源请求在 `img4.nga.cn` 与 `bbs.nga.cn` 之间的 Cookie/同源行为仅由浏览器策略推断，未实测。
