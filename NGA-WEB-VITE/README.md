# NGA-WEB-VITE

NGA Web 第三方客户端（Vite + Vue3 + Element Plus），依据 `NGA-WEB-API` 接口文档实现，覆盖其全部接口（版务除外）。

## 技术栈

- Vite 7 + Vue 3.5 + TypeScript
- Element Plus（按需自动导入）
- Pinia（多账号状态）
- Vue Router（history 模式）

## 部署形态（方案 A）

- 前端构建产物由 Nginx 托管（SPA history fallback）
- API 走同源反代前缀 `/api/`，Nginx 完成：
  - `X-Nga-Account` header（JSON：uid/uname/cid）→ 上游 Cookie 组装
  - 注入 `UA=NGA_WP_JW`、`Referer`、`Host`
  - 剥离上游 `Set-Cookie`（凭据不落浏览器）
- 多账号 Cookie 三元组存浏览器 localStorage，请求经 `X-Nga-Account` header 传递
- 直连 NGA（不使用远程中转端点），由本机 nginx 用大写 SNI 绕过域名级拦截
- 详见 `nginx/README.md` 与 `nginx/nginx.conf.example`：
  - 上游池 `nginx/upstreams.bypass.conf`（阻塞环境，13 主站 IP + 11 图床 IP）/
    `nginx/upstreams.direct.conf`（非阻塞环境，纯域名解析）
  - 多账号 `X-Nga-Account` → Cookie 由 nginx `map` 正则组装（不依赖 njs）
  - dev 与生产同一链路：`vite.config.ts` 只把 `/api`、`/upload`、`/static/*`
    转发给本机 nginx（默认 `http://127.0.0.1:20635`，即示例配置的 `listen`；
    `VITE_NGA_NGINX` 可改地址），dev 前先起 nginx
  - 读写接口共用 `/api`（Cookie 一律由 nginx 注入），不再有 `/nga-write` 前缀

## 多账号：按标签页隔离

账号状态按**作用域**分三层，故同一浏览器可让不同标签页使用不同账号：

| 数据 | 存储 | 作用域 | 键名 |
|---|---|---|---|
| 账号凭据列表 | `localStorage` | 跨标签页共享 | `nga-web-vite:accounts` |
| 默认账号 | `localStorage` | 跨标签页共享 | `nga-web-vite:default-uid` |
| 本标签页选择的账号 | `sessionStorage` | **按标签页隔离** | `nga-web-vite:active-uid` |

- **生效账号**解析顺序：本标签页显式选择 → 默认账号 → 账号列表首个；
- 右上角账号下拉里切换账号**只影响当前标签页**；⭐ 按钮设置**默认账号**
  （新开标签页时生效，跨标签页共享）；
- **路由跳转不造成账号切换**：账号与路由解耦——`/user/:uid` 的 `uid` 是「正在查看的
  用户」，请求用的 Cookie 来自生效账号；路由守卫会在跳转期间拒绝程序化的账号切换。
- 详见 `NGA-WEB-API/documents/00-conventions.md` §9.26。

## 目录

```
src/
├── api/            # 请求层（逐篇对应 NGA-WEB-API/documents）
│   ├── http.ts     # 内核：/nga/ 前缀、X-Nga-Account、__output、错误形态、503 限流
│   ├── forum.ts    # ForumApi（本期：收藏版面列表 favorList）
│   ├── favor.ts    # FavorApi（收藏夹：list_folder / 夹内主题 / add / del / modify_folder / del_folder）
│   ├── follow.ts   # FollowApi（关注：get_push_list 动态 / get_follow 关注列表 / follow 关注与取关）
│   ├── post.ts     # PostApi（发帖：prepare / sendPost / topic_key 分类；两种成功形态的 __MESSAGE 解析）
│   └── topicList.ts# TopicListApi（本期：版面主题列表 forumList）
├── stores/accounts.ts   # 多账号 store（导入/切换/删除/设默认；标签页隔离 + 默认账号）
├── components/AccountSwitcher.vue  # 账号切换器（右上角，含默认账号标记）
├── views/
│   ├── FavorForumsView.vue  # 收藏版面页（分组卡片）
│   ├── FavorTopicsView.vue  # 收藏夹页（夹管理 + 夹内主题 + 批量移出）
│   ├── FollowView.vue       # 关注页（动态 / 关注列表 + 取关）
│   ├── PostView.vue         # 发帖页（完整模式：新主题/回复/引用/编辑，含被回复楼层）
│   └── TopicListView.vue    # 主题列表页（排序/分页）
├── router/          # 路由 + 账号守卫（跳转不造成账号切换）
└── styles/theme.css # 官方配色还原（token 说明见文件头注释）
```

## 官方配色还原

`src/styles/theme.css` 以 CSS 变量还原官方暗色主题，并映射 Element Plus 变量：

| token | 值 | 来源 |
|---|---|---|
| 主蓝 `border0` | `#3cb5e2` | logo 填充/强调（commonSpec.js） |
| 链接青 | `#80c0c0` | block_txt 链接色 |
| 金色高亮 | `#efb973` | 重要/置顶背景 |
| 主文本 | `#f0edf2` | 官方 UI 文本 |
| 页面底 | `#0f1a26` 系 | 官方暗色底 |

## 接口契约依据

- `NGA-WEB-API/documents/00-conventions.md`（全局约定、`__output` 矩阵、Cookie、UA、503 限流）
- `TopicListApi.md` §1 forumList（`__output=11` 实测有效）
- `ForumApi.md` §5 favorList（`action=get` 必须带 `__output=11`）
- `FollowApi.md` 实测补充 + `00-conventions.md` §9.41（关注三接口统一 `__output=8`；`get_follow` 的 `11` 无效、无总数/页数）
- `ItemApi.md` §2/§3/§5/§15 + `00-conventions.md` §9.40（道具商店 51 条/页、库存 14 条/页、`arg` 与失败文案）
- `PostApi.md` §1/§2 + 实测补充（2026-12-10）+ `00-conventions.md` §9.43（prepare 纯 JSON 且不能带 `step`；`content` 预填由服务端给；sendPost 两种 `__MESSAGE` 成功形态；`cost_info` 官方不渲染、SPA 自行展示）

## 本期范围（P0）

- [x] 多账号：Cookie 导入 / 切换 / 删除
- [x] 多标签页多账号（标签页隔离）+ 默认账号设置
- [x] 收藏版面展示（分组卡片，点击进主题列表）
- [x] 版面主题列表（发帖时间/最后回复排序，分页）
- [x] 收藏夹管理（顶部导航星形入口）：夹列表/夹内主题/改名·公开·默认/删除夹/批量取消收藏；主题页「收藏」可建夹
- [x] 关注（顶部导航纸飞机入口，`/follows`）：**动态**列出关注用户的发帖/回复/收藏（35 条/页，服务端给总页数，标题可跳主题、楼层带 `pid` 定位）；**关注列表**可查看并取消关注（接口无总数，翻页为「请求下一页，空则提示没有更多」）。见 `00-conventions` §9.41
- [x] 楼层收藏：任意楼层「更多 → 收藏」收藏该条回复（弹窗标题「收藏回复到」，带楼层号与 pid）；收藏夹页对楼层收藏显示「楼层」徽章 + **渲染后的回复正文**（含引用块/表情，默认折叠 4 行可展开，完整正文按 pid 补取，`__P.content` 会剥掉开头引用块）、点击跳到该楼并定位到该楼层、移出按 `{tid}_{pid}`（服务端不按 tid 去重，主楼与楼层可并存，见 `00-conventions` 9.38）
- [x] 按 BUFF 修改头像：`131` 换脸（变羊/变POI 等 47 种，`__AVATAR_LIST`）、`111` 隐藏头像（120 头像动效未还原）；换脸后正文末尾追加官方「小尾巴」（`append`：`咩` / `咕` / `poi` / `待机中`，银灰色「……咩~」）
- [x] 楼层操作记录：`alterinfo` 的处罚 / 取消处罚 / 评分，显示在楼中楼评论上方（编辑时间仍按「编辑于 …」展示）；被处罚/扣分的楼层整层高亮（左侧竖条 + 底色 + 实心徽章，强于主题级「主题内被处罚」弱提示）；处罚被 `U` 段撤销后取消高亮（多次处罚多次撤销按出现顺序逐条配对）
- [x] 道具商店（顶部导航购物袋入口，`/items`）：商店按大类筛选（51 条/页，铜币或 N 币单价）+ 自己的道具仓库（14 条/页，带状态标记）；**使用**时可手动填写目标 —— 对人/激活码填 uid（一键填自己）、对贴填主题 ID + 回复 ID（只填回复 ID 可反查主题）并选支持/中立/反对、徽章固定对自己；对人/对贴只能「购买并使用」，服务端限制原样提示（`版主才能购买`/`暂停销售 等待补货`/`你的资金不足`/`三个月内必须有1威望或以上的加分`）。见 `00-conventions` 9.40
- [x] 道具入口（目标已知、从仓库或商店挑道具）：主题楼层「更多 → 道具」——弹窗两个来源页「我的道具 / 商店（购买并使用）」，前者列可用库存项（`act=use`，按 `bit` 过滤：1 对人 / 16 对主题 / 32 对回复，锁定与使用中不可选），后者按目标拉可当场购买的商品（`act=store&actDscp=buyanduse`，显示单价与 N 币余额，确认后走 `buy_and_use`，不入库存）；每条注明落点（对楼作者 / 对本楼层），对贴道具选中后才出现支持/中立/反对。用户中心「道具」按钮同理对当前被查看用户使用。共用 `components/ItemUseDialog.vue`
- [x] 发帖 / 回复 / 引用 / 评论（`/post` + 弹窗）：**完整模式**（路由页，新主题带标题与分类、编辑回填原文）与**快捷弹窗**两套入口；主题页「回复」、楼层 💬「回复 / 引用 / 评论」、楼中楼与热评的「回复 / 引用」、楼层「更多 → 编辑」全部接通；回复/引用在完整模式下用 `read.php?pid=`（**非 to=1**）把被回复楼层渲染在正文框上方；评论弹窗复刻官方 `comment_sub`（红字 warning、银色说明、`匿名(100铜币)`、300 字文案）并显示 `cost_info` 消耗提示。见 `PostApi.md` 实测补充与 `00-conventions` §9.43
- [ ] BBCode 渲染、阅读页、发帖回复（P1）

## 本地开发

```bash
npm install
npm run dev      # vite dev proxy 已对齐 nginx 反代行为（/nga/ → bbs.nga.cn）
npm run build
```
