# 远端静态资源契约（15.3 / 15.7）

> 口径收紧：本文件只登记**在仓库里核到确切出处**的只读 GET 资源；凡是自己拼出来、
> 没核到出处的 URL（自研壳页目录、`/static/` 推测路径等）一律不上线，见「未核实 / 暂不接入」。
> 所有请求均为静态资源 GET（清单 / 图片 / css / js），不带登录态 Cookie，不调任何写接口。

## 一、已核实 URL（本轮接入）

### 15.7 第三方表情资源（gitee `AgMonk/nga-common-asset`）

| 项 | 值 | 出处 |
|---|---|---|
| 索引 JSON | `https://raw.giteeusercontent.com/AgMonk/nga-common-asset/raw/master/emotes/url.json` | `NGA-WEB-VITE/src/api/thirdPartyEmote.ts:35`（站内代理形 `/gitee/...`）；`NGA-WEB-API/documents/00-conventions.md` §9.47 第 4 点；`NGA-WEB-VITE/nginx/nginx.conf.example:264-265` |
| 分类 JSON 形态 | `{name, groups:[{author, name, data:[{img, name?}]}]}` | `thirdPartyEmote.ts:17-33`；`00-conventions.md` §9.47 第 1 点 |
| 表情图片路径 | `img` 为 NGA 附件相对路径（`./mon_xxx`，基于 `img.nga.cn/attachments/`） | `thirdPartyEmote.ts:7-9`；`NgaImageUrl.direct` 归一直连 |

**URL 归一规则**（`ThirdPartyEmoteRepository.normalizeEmoteUrl`）：

- `https://gitee.com/<owner>/<repo>/raw/<branch>/<path>` → `https://raw.giteeusercontent.com/<owner>/<repo>/raw/<branch>/<path>`
- `https://raw.giteeusercontent.com/...` 原样保留；`http://` 升 `https://`；协议相对 `//host/...` 补 `https:`
- 空白 / 非 http(s) 方案 / 缺段 → null（丢弃该条，不拼半截地址）

**清单结构**（两步拉取）：

1. `url.json`：JSON 字符串数组，元素是各分类 JSON 的绝对地址；
2. 各分类 JSON：`name` 分类名；`groups` 分组列表；每组 `author` 作者、`name` 组名、`data` 条目列表；
   每条目 `img` 附件相对路径、`name?` 表情名（可缺省）。未知字段忽略，缺失值给默认。

### 15.3 官方 `bbsCode` / `ui` 静态脚本

| 项 | 值 | 出处 |
|---|---|---|
| BBCode 核心脚本 `bbsCode` | `https://img4.nga.cn/common_res/js_bbscode_core.js` | `NGA-OFFICIAL-JS/scripts.json:6`；`NGA-WEB-API/documents/ResourceApi.md` §2 |
| UI 资源脚本 `ui` | `https://img4.nga.cn/common_res/js_commonui.js` | `NGA-OFFICIAL-JS/scripts.json:3`；`ResourceApi.md` §3 |

- 形态：静态 JS 脚本（`ubbcode.fonts/fontSize/fontColor/smiles`、`__AVATAR_LIST` 等变量声明）。
- APK **未打包**这两个官方脚本的内置副本；远端失败回 `MISSING`（空内容）。WebView 壳自带的内置
  css/js 由池独立加载，不依赖这两条远端脚本，因此脚本拉取失败不会白屏。

## 二、未核实 / 暂不接入（禁止猜 URL）

| 项 | 状态 | 查过的位置 |
|---|---|---|
| 自研壳页 `bbscode.css` / `bbscode.js` 的远端镜像地址 | **未核实，不接远端**；代码里 `remoteUrl = null`，本轮纯内置 assets | `NGA-WEB-VITE/src`（grep `bbscode.css` / `bbscode.js` / `shell.html`）、`NGA-WEB-VITE/dist`、`NGA-WEB-VITE/nginx`、`NGA-WEB-VITE/deploy/config`、`NGA-OFFICIAL-JS/scripts.json`。web-vite 在 Vue 内渲染，不对外挂载独立壳页文件 |
| `/static/res/...`、`/static/attach/...` 推测路径 | **不作为远端清单 / 脚本地址接入**。该前缀是 web-vite nginx 站内代理；Android 客户端没有 nginx 层，直连图床走 `NgaImageUrl.direct` | `NGA-WEB-VITE/src/utils/imageUrl.ts`；`nginx/nginx.conf.example:229-253` |
| 其余官方脚本（`bbscodeSpec` / `bbscodeMd` / `combine` 等） | 本轮不接 | `ResourceApi.md` §4–6 |

## 三、缓存与降级策略

### 落盘位置

- 文件侧车：`<cacheDir>/remote_assets/<safe-key>.json`（条目本身是 JSON，正文已转义）；
  内存 `Map` 作进程内兜底。不读登录态、不写业务库。
- TTL：表情索引 **12h**；官方壳脚本 **6h**。过期条目仍允许作为「回退快照」读出。

### 协商缓存

- 远端请求带 `If-None-Match`（取本地缓存 ETag）；`304 NotModified` 继续用本地缓存。
- 响应 `ETag` / `Last-Modified`（原始串）随条目落盘。

### 降级链（表情，15.7）

1. 未过期缓存命中 → 直接用缓存，不回源；
2. 远端拉取索引 + 各分类 JSON 并解析；
3. 远端 / 解析失败 → 过期快照兜底；冷启动无缓存 → **空表**；
4. 官方表情表（`Smiles`）与本仓库互不依赖：第三方只是少一组候选，正文主链路照常渲染。

### 降级链（壳脚本，15.3）

1. 未过期缓存 → `CACHE`；
2. 远端 GET（带 ETag）→ `REMOTE`，写缓存；
3. `304` / 远端失败 → 过期快照 → `CACHE`；
4. 无缓存 → 内置 assets → `BUILTIN`；
5. 都没有 → `MISSING`（空串，调用方不得白屏）。

### 开关（独立 MMKV，不动 `SettingsStore`）

- `RemoteAssetsPrefs.remoteAssetsEnabled`：总开关；关闭后不发远端请求，纯内置 / 空态。
- `RemoteAssetsPrefs.thirdPartyEmoteEnabled`：第三方表情分组是否进发帖面板。

## 四、本轮未接线（主控 patch 点）

1. **表情面板第三方程组**：`PostEditor.EmojiToolPage` 目前只列官方 `Smiles.entries`；
   接入时调 `RemoteAssets.thirdPartyEmoteCategories()` 追加分组，图片按需 Coil 加载。
2. **官方 core/ui 脚本注入 WebView 壳**：`WebAssetRepository` 已能取快照；`shell.html` 当前只内联
   内置 css/js，尚未把 core/ui 脚本 `<script>` 注入壳页（Kotlin 解析侧已有字体 / 配色快照）。

## 五、单测覆盖（JVM，只增不减）

| 测试文件 | 覆盖点 |
|---|---|
| `test/.../data/remote/RemoteJsonCacheTest.kt` | TTL 命中 / 过期兜底 / 临界 / 覆写刷新时刻 / 失效 / 清空 / 未知键 |
| `test/.../data/remote/ThirdPartyEmoteRepositoryTest.kt` | 索引与分类解析、坏 JSON 不抛、冷启动失败空表、过期快照兜底、缓存不回源、单条失败保留其余、非字符串元素过滤、URL 归一各分支、坏缓存回空 |
| `test/.../data/remote/WebAssetRepositoryTest.kt` | 远端 OK 写缓存、缓存命中不回源、失败回过期缓存、失败回内置、无内置 MISSING、未知键 MISSING、304 兜底、ETag 透传 |
| `test/.../ui/webview/WebShellFactoryTest.kt` | css/js 内联、无匹配原样保留、占位符保留、空 css/js 不报错 |
