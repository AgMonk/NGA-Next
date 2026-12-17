# ResourceApi（静态资源/表情/BBCode 资源）

> 对应 Kotlin 文件：`D:/work/source/kotlin/nga-web-api/src/main/kotlin/com/gin/nga/api/ResourceApi.kt`（`ResourceApi.kt:16-37`）
> 主要官方 JS 来源：`NGA-OFFICIAL-JS/scripts.json:2-31`、`NGA-OFFICIAL-JS/README.md:24-39`、`data/bbscode.js:1-59,3860-3876,4852-4854`、`data/bbscodeSpec.js:341-345,547`、`data/common.js:3905-3953`、`data/commonSpec.js:356-359,1886-1907`、`data/imgEdit.js:1378-1400,1435-1464,1472-1593`、`data/service.js:1-38`。
> 来源标记：`[权威]` 官方 JS；`[次要]` Kotlin；`[实测]` 本地只读请求；`[待确认]` 证据不足。**2026-12-07 已实测（#1/#2/#3/#8/#10/#11，UA=`NGA_WP_JW`）**；**bot 账号（uid 63137267）实测 #12 userImage 头像 `upload` 分支 + uget 列表闭环成功**（9.12 新增头像 upload 闭环：uploadbase func=upload → set_avatar __act=set 持久化 → 验证 → avatar="" 清空恢复）；delete 仍静态推导（opt=16 cs 报 error_code=6）。静态 JS 资源不使用 `__output`，示例不含真实 Cookie。

## 接口清单

| # | 接口 | 方法 | 路径 | 来源 | 契约状态 |
|---:|---|---|---|---|---|
| 1 | 首页版面入口 `indexForums` | GET | `/proxy/cache_attach/bbs_index_data.js` | `[权威]` + `[次要]` | JS 带缓存戳，Kotlin 无 query |
| 2 | BBCode 核心资源 `bbsCode` | GET | `/common_res/js_bbscode_core.js` | `[权威]` + `[次要]` | 静态 JS 变量 |
| 3 | UI 资源 `ui` | GET | `/common_res/js_commonui.js` | `[权威]` + `[次要]` | 含 `__AVATAR_LIST` |
| 4 | 表情包脚本 `bbscodeSpec` | GET | `/ngabbs/nga_classic/js_bbscode_smiles.js` | `[权威]`（Kotlin 未覆盖） | 静态脚本 |
| 5 | BBCode Markdown 脚本 `bbscodeMd` | GET | `/common_res/js_bbscode_md.js` | `[权威]`（Kotlin 未覆盖） | 静态脚本 |
| 6 | 合并数据脚本 `combine` | GET | `/proxy/cache_attach/js_combine_data.js` | `[权威]`（Android 已覆盖） | 静态脚本 |
| 7 | Service Worker 脚本 `service` | GET | `/js_service.js` | `[权威]`（Kotlin 未覆盖） | 非数据 API |
| 7.1 | 官方主题色板 `js_color` | GET | `/ngabbs/nga_classic/js_color*.js` | `[权威]`（Kotlin 未覆盖） | **已实测**（4 套官方配色） |
| 8 | B 站视频转换 `urlConvBili` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | `__output=3` |
| 9 | 游戏信息 `authYs4funGameInfo` | POST | `/nuke.php` | `[权威]`（Kotlin 已覆盖） | `__output=3`；回包字段未实测 |
| 10 | 头像编辑信息 `setAvatarGet` | GET | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | `raw=3`；**已实测** |
| 11 | 签名图片编辑信息 `setSignGetEdit` | GET | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | `__output=3` |
| 12 | 用户图片上传/列表/删除 `userImage` | POST | `<uploadbase>` | `[权威]`（Kotlin 未覆盖） | 头像 `upload` 分支 + `uupload`/`uget` + delete **全部已实测** |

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

### 1.1 合集条目的字段形态（`[实测]` 2026-12-09，客户端踩坑记录）

`get_all_forums`（`nuke.php?__lib=nga_index&__act=get_all_forums`）实测 678 条中 **284 条是合集**，形态与普通版面**不同**：

| 条目类型 | 实测字段 | 说明 |
|---|---|---|
| 普通版面 | `{fid, name, info, nameS, bit}` | `bit` 取值实测为 1/8/9 |
| **合集** | `{fid, name, stid}` | ⚠️ **`fid` 是父版面 id**（如 414=游戏专版）、**`stid` 才是合集 id**；**条目不带 `bit` 字段** |

**两个坑**：

1. **不能用 `bit & 16` 判定合集**。官方 JS `common.js:5835` 用 `f[4]&16`（`f[4]` 是 `__ALL_FORUM_DATA` 内部数组形态的下标 4，与本接口的 `bit` 对象字段**不是同一形态**）。本接口的合集条目根本没有 `bit`，实测 284 条合集的 `bit&16` **全为 0**——按 `bit&16` 判定的客户端永远显示不出「合集」标记。
   **正确判据：`stid` 字段存在即表示合集。**
2. **部分合集条目只有 `stid` 没有 `fid`**（实测存在 `{stid, name}` 形态，如 `{stid:29182350, name:"评测/安利"}`）。客户端若以 `fid` 缺失即丢弃该条目，会**静默丢失合集**。

> **客户端实现要点**：合集 id 必须单独走 `stid` 通道（见 `TopicListApi.md` §4.1「合集定位参数」）；
> 把合集 id 当 `fid` 传，服务端返回「56:版面ID<stid>不存在」，用户感知为「点了版面卡片没反应」。

### 1.2 `nuke.php` 版本的编码、包裹与层级容器（`[实测]` 2026-12-14，Android 客户端直连）

`src/api/resource.ts` 走的是 `nuke.php?__lib=nga_index&__act=get_all_forums&__output=1`（不是 §1 的静态 JS）。三条额外事实：

| 项 | 实测 | 客户端处理 |
|---|---|---|
| 响应编码 | **GBK**（43308 B 按 UTF-8 解出 5058 个替换字符，GB18030 解全部正常） | 两段式解码：UTF-8 严格解失败再退 GB18030（`DecodeMode.UTF8_STRICT_THEN_GB18030`） |
| 外层包裹 | `window.script_muti_get_var_store=` + JSON | `LooseJson.normalize` 剥壳（同 `00-conventions.md` §9.54，不要另写正则） |
| 容器形态 | `data["0"].all` 可能是对象（键=分组 id）或数组；子组 `content`、版面项列表同样两形态；版面项字段也可能落在数字键（`0`=fid、`1`=name） | 解析时对象/数组都吃，具名键优先、数字键兜底 |

**合集判定的补充实测**（对 §1.1 的修正）：2026-12-14 的响应里，合集条目**既有「只有 `stid`」的，也有「`fid` + `stid` 同时存在」的**。所以：

- ✅ 判据只能是 **`stid` 是否存在**；
- ❌ 不能拿「有没有 `fid`」判（会漏掉带 `fid` 的那批）；
- ❌ 不能拿 `bit & 16` 判（§1.1 已说明）；
- 跳转时 `fid` 有就带上（合集列表页某些分支要用父版面），没有就传 0。

回归样本 `NGA-WEB-API/kotlin/src/test/resources/nga/forum_index.txt`（原始 GBK 显式转 UTF-8 存盘），用例 `ForumIndexApiTest`；通用约定见 `00-conventions.md` §9.56。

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

## 6. 合并数据脚本 `combine` `[权威]`（Android 已覆盖）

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

**Android 实现（15.8）**：
- 仓库：`data/remote/CombineDataRepository.kt`（缓存优先、TTL 6h、远端失败回退过期快照、冷启动返回 null 不抛；缓存键 `combine_data`）；门面 `RemoteAssets.combineData(force = false)`。
- 解析：`data/remote/CombineData.kt` 只提取 `var __X = '...'` 字符串常量（`__UICON_BASE` / `__UFIMG_BASE` 等）；`__UFICON`/`__USICON`/`__UFIMGS`/`__USIMGS` 资产表与 `__UFIMG` 函数体未做语义解析（字段全集待确认，避免过度实现）。
- 测试：`data/remote/CombineDataTest.kt` 12 条——样例常量提取、双引号 / 多余空白 / 缺常量 / 坏脚本 / 空串、`resolveBaseUrl` 相对 / 绝对 / 协议相对、仓库命中 / 过期快照回退 / 冷启动 null / force 直拉 / 坏脚本不缓存。
- 未实测风险：远端脚本实际变量全集、5 分钟缓存戳是否生效；本地解析口径基于归档 `data/combine.js`。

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

## 7.1 官方主题色板 `js_color` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` 官方页面（`read.php` 等）注入的 `__STYLE` 表（实测取自 `read.php?tid=37938704` 的 `<script>` 段）与 `__IMG_STYLE` 常量；`[权威]` `common.js` 的设置面板「界面色调」单选项（`common.js` 内 `[ '界面色调', $(style), '默认 ', $(style0), '黄 ', $(style1), '青 ', $(style2), '紫 ', $(style3), '黑 ' ]`）与 `__SETTING.useStyle`（按 `bits.style0..style3` 位选档，`common.js:26069-26300`）。

**主题表（`[实测]` 2026-12-09，取自官方页面注入的 `__STYLE`）**：

| 档位 | 官方标签 | 样式 CSS | 色板 JS | 主色 `border0` | 底色 `bg0` |
|---|---|---|---|---|---|
| 0 | 默认 | `css_default.css` | `js_color.js` | `#591804` | `#fffcee`（米黄） |
| 1 | 青 | `css_default1.css` | `js_color1.js` | `#274349` | `#f5faf9`（**淡绿**） |
| 2 | 紫 | `css_default2.css` | `js_color2.js` | `#4a2731` | `#f9f3f4`（淡紫） |
| 3 | 黑 | `css_default3.css` | `js_color3.js` | `#ba9d95` | `#1a1a1a`（暗底） |

**⚠️ 「绿色款」= 官方第 1 档「青」**：`js_color1.js` 的 `bg0:#f5faf9` 为淡绿基调，是 **nga.178.com 域名下的默认配色**（社区俗称「绿色版」；`bbs.nga.cn` 默认仍是第 0 档黄色）。社区背景亦印证：178 域名发布时「把基础颜色变成绿色」，而 nga 域名因备案不同保持黄色。

**色板 JS 路径**（`__IMG_STYLE` 实测值 `http://img4.nga.cn/ngabbs/nga_classic`）：

| 名称 | 类型 | 必填 | 位置 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|
| `__IMG_STYLE` | string | — | 页面注入 | 主题资源基址，实测 `http://img4.nga.cn/ngabbs/nga_classic` | `[权威]` 官方页面 `<script>` | `[实测]` 2026-12-09 |
| `js_color*.js` | 静态 JS | — | GET | 色板脚本，内容为 `var __COLOR={ bg0:'#…', border0:'#…', … }`（每套 60–63 个 token） | `[权威]` `__STYLE` 表 | `[实测]` 2026-12-09 |

**请求示例（`[实测]`）**：
```bash
curl -sS 'https://img4.nga.cn/ngabbs/nga_classic/js_color1.js'
```

**响应结构示意（`[实测]` 2026-12-09）**：`js_color.js` 62 个 token、`js_color1.js` 60 个、`js_color2.js` 60 个、`js_color3.js` 63 个。核心 token 分组：

| 组 | token |
|---|---|
| 底色阶 | `bg0`（页面底）、`bg1`（面板）、`bg2`（表头/悬浮）、`bg3`、`bg4`、`bg5`、`bg6` |
| 边框阶 | `border0`（主色/强调）、`border0_h`、`border1`–`border7`、`border5`（橙）、`border6`（红） |
| 文本 | `txt`、`txt2`、`txt3`、`txt4` |
| 链接 | `link`、`link_h`、`link2`、`link2_h` |
| 灰阶 | `gbg0`–`gbg8` |
| 反色 | `inverttxt1`–`inverttxt5` |
| 引用/其他 | `quote0bg`–`quote4border`、`uitxt1`–`uitxt6`、`shaw1`、`shaw2` |

**⚠️ 黑色档（`js_color3.js`）语义反转**：前三套是**浅底深字**，黑色档是**暗底浅字**——`gbg*` 在前三套是深色渐变（`#27231c`→`#dfd6cb`），在黑色档变为浅色渐变（`#bfbfbf`→`#404040`）；`inverttxt*` 亦然。**客户端换肤时必须按「主底色 + 主文本」成对映射，不能直接复用一套 token 到所有档位**。

**错误**：无标准错误信封（静态 JS 资源）。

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

## 9. 游戏信息 `authYs4funGameInfo` `[权威]`（Kotlin 已覆盖）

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

**Kotlin 实现（15.6）**：`UserApi.authYs4funGameInfo(uid, key, gameId = 128)`，模型 `model/GameInfo.kt`；测试 `api/GameInfoApiTest.kt`（请求字段、两种角色列表形态、错误信封、缺 `data[0]`、缺字段容错，共 5 条）。详细口径见 `UserApi.md` §13；成功回包字段全集与 `key` 来源未实测。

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
**响应结构示意（`[实测]` 2026-12-07：成功）**：`data[0]` = 头像列表（`|` 分隔多头像 URL 串，无头像时为空串）、`data[1]` = checksum（32 位 hex，供后续 uploadbase 用）、`data[2]` = uploadbase URL（`https://img8.nga.cn/attach.php?checksum=<cs>&opt=`）——**`edit=1` 模式下 `data[2]` 必返回**，JS 会 `.replace(/checksum=[a-z0-9]+&/,'')` 移除 checksum 段后作为 upload 地址（`imgEdit.js:1443-1447` 静态推导吻合）。bot 实测：空头像 `data[0]=""` 也返回完整 `data[1]` + `data[2]`。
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

## 12. 用户图片上传/列表/删除 `userImage` `[权威]`（Kotlin 未覆盖；头像 `upload` / `uupload` / `uget` / delete 全分支已实测）

**来源**：`[权威]` `imgEdit.js:1388-1400,1488-1502,1560-1592`；`uploadbase` 来自接口 10/11 的 `data[2]`。
**请求**：`POST <uploadbase>`，`uploadbase` 是动态地址，JS 会先移除其中的 `checksum=...&` 段再自行补 `checksum`。按 `func` 区分：`upload`（头像上传）、`uupload`（签名/用户图片上传）、`uget`（列表）、`uupload&del`（删除，配合 `opt=16`）。
**`__output`**：`[权威]` `uupload` / `uget` / 删除分支为 `1`（`imgEdit.js:1501,1575,1590`）；`upload` 分支未传 `__output`，实测确认省略即可。

> 9.11 探索结论：upload 参数形态（base64 data URL `data:image/png;base64,<...>` + `upload_file_base64_1` + `checksum` + `opt`）已确认正确（与 `imgEdit.js:1545-1573` 完全吻合），但主账号槽位满（error_code=17 "用户文件过多"）无法继续——upload 写闭环（upload→list→delete）需要槽位空的 bot 账号实测。uget 空列表返回 `{data:{base:'https://user-file.nga.cn',thumbs:'',nouse:''}}`（thumbs 为空串）；`set_sign get_edit` 必须 **GET + `uid=<UID>` + `opt=<槽位>` + `__output=3`**（9.11 同步修正到 §11）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | body | `upload` / `uupload` / `uget` | — | 操作类型 | `[权威]` `imgEdit.js:1388,1498,1571,1590` | `upload`/`uupload`/`uget` 已实测 |
| `uid` | uid | 是 | body/query | 用户 ID | — | — | `[权威]` `imgEdit.js:1390,1498,1571,1590` | 已实测 |
| `checksum` | string | 是 | body | 来自编辑信息接口 `data[1]` | — | 上传校验 | `[权威]` `imgEdit.js:1392,1500,1574,1591` | 已实测 |
| `avatar` | int | 否 | body | `1` | — | 仅头像上传分支 | `[权威]` `imgEdit.js:1389` | 已实测 |
| `lite` | string | 否 | body | `js` | — | 仅头像上传分支 | `[权威]` `imgEdit.js:1391` | 已实测 |
| `n<uid>_<title>` | string | 否 | body | **小写 `keep`**（保留已有，大写 `KEEP` 报 ec=6）或图片 data URL（新增） | — | 头像保留/新增项 | `[权威]` `imgEdit.js:1378-1383,1299` | 已实测 |
| `upload_file_base64_1` | string | 否 | body | `data:image/(jpg\|gif\|jpeg\|png\|webp);base64,...`；**须 x-www-form-urlencoded，multipart 报 ec=6** | — | 图片上传内容；JS 限制 15360 KB | `[权威]` `imgEdit.js:1541-1547,1572` | 已实测 |
| `opt` | int | 否 | body | 位掩码：`1`=uupload 上传；`16`=delete 删除；须同时在 URL 与 body | — | 图片槽位/用途 | `[权威]` `imgEdit.js:1498,1573` | uupload/delete 已实测 |
| `del` | string | 否 | body | `.u/<文件名>`；**完整相对路径或无前缀纯文件名都报 ec=6** | — | 删除分支（multipart/form-data；opt=16；checksum 必须来自 opt=16 fresh base） | `[权威]` `imgEdit.js:1499` | **已实测** |
| `__output` | int | 否 | body | `1`（`uupload`/`uget`/删除） | — | `upload` 分支未传 | `[权威]` `imgEdit.js:1501,1575,1590` | 静态推导 |

### 头像 `func=upload` 分支（**已实测 9.12，bot uid 63137267**）

**关键实测发现**：
- **HTTP 方法**：**必须用 `x-www-form-urlencoded`**（`curl --data-urlencode`）。`multipart/form-data`（`curl -F`、`requests files=`）对头像 upload 全返回 `error_code=6 "文件类型错误"`——与 JS 中 `xr:1`（`FormData`）的实现看似矛盾，但实测确认 curl 的 `-F` 产生的 multipart 不可用；浏览器原生 `XMLHttpRequest.send(FormData())` 是否可用待确认。
- **图片大小阈值**：小图（32×32 PNG，131 bytes）报 `error_code=11 "生成缩略图错误 file_not_load_or_not_found"`；大图（200×200 PNG，83 KB）成功返回 URL。推测服务端校验图片内容完整性，极小/纯纯色图片通不过。
- **uploadbase URL 形态**：`setAvatarGet edit=1` 返回 `data[2]="https://img8.nga.cn/attach.php?checksum=<cs>&opt="`，JS 移除 checksum 段后变成 `https://img8.nga.cn/attach.php?opt=` 用于上传。**不能保留 URL 中的 checksum**（checksum 只放 body 里）。

**请求示例（头像 upload，bot 实测成功）**：
```bash
# Step A: Fresh checksum + uploadbase
curl -sS 'https://bbs.nga.cn/nuke.php?__lib=set_avatar&__act=get&uid=<UID>&edit=1&raw=3' \
  -H 'User-Agent: NGA_WP_JW' -H 'Referer: https://bbs.nga.cn' -H 'Cookie: ngaPassportUid=<UID>; ...'
# → data[1]=checksum, data[2]="https://img8.nga.cn/attach.php?checksum=<cs>&opt="
# → clean uploadbase = "https://img8.nga.cn/attach.php?opt="

# Step B: uploadbase 上传（必须 x-www-form-urlencoded）
curl -sS -X POST 'https://img8.nga.cn/attach.php?opt=' \
  -H 'User-Agent: NGA_WP_JW' -H 'Referer: https://bbs.nga.cn' -H 'Cookie: ngaPassportUid=<UID>; ...' \
  --data-urlencode 'func=upload' \
  --data-urlencode 'avatar=1' \
  --data-urlencode 'uid=<UID>' \
  --data-urlencode 'lite=js' \
  --data-urlencode 'checksum=<CHECKSUM>' \
  --data-urlencode '__inchst=UTF-8' \
  --data-urlencode 'n<UID>_0=data:image/png;base64,<BASE64>'
# → window.script_muti_get_var_store={data:{url:'|.a/<UID>_0.jpg?n', isImg:'jpg', ...}}
```
`<UPLOADBASE>` 必须由接口 10/11 动态取得，不可写死；示例中的 `&` 查询串直接来自 JS 拼接（`imgEdit.js:1571`）。

**注意**：uploadbase 返回的 JS 对象是**裸单引号 JS 字面量**（无 `<script>` 标签包裹、属性名无引号），与 bbs.nga.cn/nuke.php 返回的 HTML 包裹双引号 JSON 形态不同，解析时需区分（可通过 `window.script_muti_get_var_store=` 前缀匹配后用自定义 JS→JSON 转换器处理）。

**错误码映射（`[实测]`）**：

| error_code | 原文解码 | 触发场景 |
|---|---|---|
| `6` | 文件类型错误 | `multipart/form-data` 提交头像 upload；`opt≥1` 与 checksum 不匹配；**KEEP 值误用大写 `KEEP`（须小写 `keep`）** |
| `11` | 生成缩略图错误 `file_not_load_or_not_found` | `x-www-form-urlencoded` 提交过小/无效图片 |
| `12` | 操作超时 | checksum 与 URL 中 opt 不匹配（如 fresh checksum + `opt=1`/`16`/空 opt 之外的值） |
| (无 error_code，data.url="") | — | KEEP-only 提交（无新图、仅保留现有头像） |

### 完整两步闭环（**已实测 9.12**）

头像设置分两步，**只做第一步 uploadbase 上传不会持久化**：

1. **uploadbase func=upload**（本接口）→ 拿到相对路径 `data.url`（多头像时是 `|` 分隔列表，如 `|.a/63137267_0.jpg?n|.a/63137267_1.jpg?n`）
2. **`set_avatar __act=set`**（`UserApi.md#8 setAvatar`）→ `POST /nuke.php` body：`__lib=set_avatar&__act=set&uid=<UID>&avatar=<步骤1返回的url>&disable=&raw=3`，返回 `{"data":{"0":"操作成功 需等待缓存更新"}}`

**bot 多头像实测轨迹**（9.12，uid 63137267）：

| 步骤 | 动作 | 结果 |
|---|---|---|
| 初始 | 空头像 `data[0]=""` | — |
| Step A | uploadbase 一次上传 3 张 200×200 PNG（每张 590B，不同颜色） | ✅ upload_url = `\|.a/63137267_0.jpg?n\|.a/63137267_1.jpg?n\|.a/63137267_2.jpg?n` |
| Step B | set_avatar set 持久化 + 等 3 秒 | ✅ setAvatarGet 验证 3 张；**第一张 CDN 完整 URL `https://img.nga.cn/avatars/...`，后两张短格式 `.a/...`**——第一张被激活为默认头像 |
| Step C | KEEP 保留 3 张 + 新增 1 张（**值必须小写 `keep`**） | ✅ upload_url = `\|.a/63137267_0.jpg\|.a/63137267_1.jpg\|.a/63137267_2.jpg\|.a/63137267_3.jpg?n`；持久化后 4 张验证通过（保留项 URL 无 `?n`，新增项带 `?n`） |
| Step C' | 同上但用大写 `KEEP` | ❌ ec=6 文件类型错误——服务端把大写 `KEEP` 当作非法图片 data URL 解析 |
| Step D | `avatar=""` 清空 | ✅ 恢复初始空头像 |

**多头像字段名规则**：`n<uid>_<title>` 其中 `<title>` 是数字索引，从 0 开始。已有头像的 title 可从 setAvatarGet 返回的完整 URL 中提取（`\.a/\d+_(\d+)\.` 匹配）。

**KEEP 关键字大小写敏感（9.13 实测根因）**：官方 JS 定义 `KEEP='keep'`（小写，`imgEdit.js:1299`），保留已有头像时字段值必须是**小写 `'keep'`**；传大写 `'KEEP'` 会被服务端当作图片 data URL 解析而报 `error_code=6 "文件类型错误"`。这是之前"KEEP 混合上传失败"的根因。

### `uupload` / `uget` 分支签名图上传（**已实测 9.11，9.14 修正编码与 opt 语义**）

uploadbase 来源不同：`set_sign&__act=get_edit&uid=<uid>&opt=<1或16>&__output=3`（非 `set_avatar get`），且需在 uploadbase 后拼 `&func=uupload&uid=<uid>`（不是 body 里的 func），图片字段名 `upload_file_base64_1=<data_url>`（不是 `n<uid>_<title>`）。成功返回 `data.thumbs`（tab 分隔相对路径）+ `data.base`（前缀，`https://user-file.nga.cn`），列表用 `func=uget`。

**编码要求（9.14 实测修正）**：`uupload` 上传**必须 x-www-form-urlencoded**（`--data-urlencode`），**multipart/form-data 报 `error_code=6`**——与头像 `upload` 分支一致。注意：官方 JS 走 `xr:1` 的 `FormData`（`lib.js:1202-1232`），但当前服务端只认 urlencoded（`FormData` 的 multipart 被拒）。`__inchst=UTF-8` 非必需（加了也报 ec=6，因为根因是编码而非字符集）。

**opt 语义（9.14 实测，`opt` 为位掩码）**：

| opt | 用途 | 实测结果 |
|---|---|---|
| `1` | **uupload 上传**（签名图/用户图片槽位） | ✅ 成功；`get_edit opt=1` 返回的 uploadbase 为 `?opt=`（空） |
| `16` | **delete 删除专用** | 上传报 ec=6；`get_edit opt=16` 返回 uploadbase 为 `?opt=16` |
| 任意 | `uget` 列表 | 与 opt 无关，`opt=1`/`opt=16` 的 checksum 都列出**同一文件池** |

- `opt` 必须同时出现在 **URL（uploadbase 自带）和 body**；把 opt 从 URL 移除（仅 body 带）报 `error_code=3 校验码超时`。
- 删除走 `opt=16` 的 fresh checksum + URL `opt=16`（见下节）。

### 删除分支（**已实测 9.12，bot uid 63137267**）

`uupload&del` 配合 `opt=16`，**multipart/form-data**（curl `-F`）成功，x-www-form-urlencoded 同样报 error_code=6，与头像 upload 分支相反。`del` 参数值必须是 **`.u/<文件名>` 短格式**（`commonui.userfile2Short(fullPath)` 处理后的结果：取完整路径最后一段文件名），**完整相对路径（如 `1z/10/l9/<文件名>.png`）和纯文件名（无前缀）都报 error_code=6 "文件类型错误"**。这是之前 delete 探索一直失败的根因。

**请求示例（bot 实测成功）**：
```bash
# Step A: fresh opt=16 checksum（delete 专用）
curl -sS 'https://bbs.nga.cn/nuke.php?__lib=set_sign&__act=get_edit&uid=<UID>&opt=16&__output=3' \
  -H 'User-Agent: NGA_WP_JW' -H 'Referer: https://bbs.nga.cn' -H 'Cookie: ...'
# → data[1]=checksum16, data[2]="https://img8.nga.cn/attach.php?checksum=<cs>&opt=16"
# → clean uploadbase = "https://img8.nga.cn/attach.php?opt=16"

# Step B: delete URL 拼 opt=16 + func=uupload
curl -sS -X POST 'https://img8.nga.cn/attach.php?opt=16&func=uupload&opt=16&uid=<UID>' \
  -H 'User-Agent: NGA_WP_JW' -H 'Referer: https://bbs.nga.cn' -H 'Cookie: ...' \
  -F 'del=.u/63137267Q16p83712fsK0S1-1.png' \
  -F 'checksum=<FRESH_CS16>' \
  -F '__output=1'
# → ec=100 "操作成功"  ✓ 已实测 bot 清理 3 张残留 PNG 全部成功
```

**delete 参数格式规则（实测）**：
| 输入格式 | 示例 | 结果 |
|---|---|---|
| ✅ `.u/<短名>` | `.u/63137267Q...png` | **ec=100 成功** |
| ❌ 完整相对路径 | `1z/10/l9/...png` | ec=6 文件类型错误 |
| ❌ 纯文件名 | `63137267Q...png` | ec=6 文件类型错误 |

**错误码映射**：

| error_code | 触发场景 |
|---|---|
| `6` | del 参数格式不对（非 `.u/` 前缀）；uploadbase URL 缺 opt |
| `100` | 成功（非 0，注意！） |
| `3` | checksum 与 opt 不匹配（如 opt=1 的 cs 调 opt=16 delete） |

**待确认**：`opt` 取值语义（`1` vs `16` 分别对应什么类型的用户图片）、不同图片类型的扩展名约束。

**响应字段与 JS 取值位置**：上传/列表分支读取 `d.data.thumbs`（`tab` 分隔）与 `d.data.base`（`imgEdit.js:1565-1567,1583-1586`）；头像 `upload` 分支读取 `d.data[0]`（`imgEdit.js:1402-1403`）；删除分支读取 `d.msg` / `d.error`（`imgEdit.js:1491-1495`）。

**错误处理（JS 行为）**：头像分支 `alert(d.error_code + ' ' + (d.error || 'unknow error'))`（`imgEdit.js:1400`）；删除分支检查 `d.error` / `d.msg`（`imgEdit.js:1491-1494`）。

---

## 待确认项

- 静态资源的版本 query（如 `?1342409`）是 `scripts.json` 快照值，是否随线上变化待确认；缓存桶规则仅 `bbs_index_data.js`（2 小时）和 `combine`（5 分钟，来自 `README.md`）有证据。
- `bbscodeSpec` / `bbscodeMd` / `combine` / `service` 仅确认 URL 与脚本内容片段，完整导出变量和数据形态待确认。
- `indexForums`、`bbsCode`、`ui` 的 Kotlin 解析模型是客户端转换结果；JS 侧原始信封与字段全集待确认。
- `urlConvBili`、`authYs4funGameInfo`、`setSignGetEdit` 的响应字段仅从 JS 使用点反推，字段全集与 `opt` 枚举待确认。
- `userImage` 全分支已实测：头像 upload（KEEP 值必须小写 `keep`）；`uupload` 上传必须 x-www-form-urlencoded（multipart 报 ec=6）、`opt=1`；delete `opt=16` + `del` 必须 `.u/` 短名；`uget` 列表不区分 opt 共用同一文件池。针对**版主权限接口**（`user_remark` add/del/get）做实测时返回"权限不够"，bot 普通账号无版主权限，无法覆盖；不同图片类型的扩展名约束仍待确认。
- 多头像场景下，setAvatarGet 只对第一张返回完整 CDN URL、其余返回 `.a/` 短格式——是否为"激活/默认头像"的服务端规则待确认。
- 资源请求在 `img4.nga.cn` 与 `bbs.nga.cn` 之间的 Cookie/同源行为仅由浏览器策略推断，未实测。
