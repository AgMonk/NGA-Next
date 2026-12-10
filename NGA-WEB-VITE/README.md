# NGA-WEB-VITE

NGA Web 第三方客户端（Vite + Vue3 + Element Plus），依据 `NGA-WEB-API` 接口文档实现，覆盖其全部接口（版务除外）。

## 技术栈

- Vite 7 + Vue 3.5 + TypeScript
- Element Plus（按需自动导入）
- Pinia（多账号状态）
- Vue Router（history 模式）

## 部署形态（方案 A）

- 前端构建产物由 Nginx 托管（SPA history fallback）
- API 走同源反代前缀 `/nga/`，Nginx 完成：
  - `X-Nga-Account` header（JSON：uid/uname/cid）→ 上游 Cookie 组装
  - 注入 `UA=NGA_WP_JW`、`Referer`、`Host`
  - 剥离上游 `Set-Cookie`（凭据不落浏览器）
- 多账号 Cookie 三元组存浏览器 localStorage，请求经 `X-Nga-Account` header 传递
- 详见 `nginx/nginx.conf.example`（含 njs 脚本与无 njs 降级说明）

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
│   └── topicList.ts# TopicListApi（本期：版面主题列表 forumList）
├── stores/accounts.ts   # 多账号 store（导入/切换/删除/设默认；标签页隔离 + 默认账号）
├── components/AccountSwitcher.vue  # 账号切换器（右上角，含默认账号标记）
├── views/
│   ├── FavorForumsView.vue  # 收藏版面页（分组卡片）
│   ├── FavorTopicsView.vue  # 收藏夹页（夹管理 + 夹内主题 + 批量移出）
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

## 本期范围（P0）

- [x] 多账号：Cookie 导入 / 切换 / 删除
- [x] 多标签页多账号（标签页隔离）+ 默认账号设置
- [x] 收藏版面展示（分组卡片，点击进主题列表）
- [x] 版面主题列表（发帖时间/最后回复排序，分页）
- [x] 收藏夹管理（顶部导航星形入口）：夹列表/夹内主题/改名·公开·默认/删除夹/批量取消收藏；主题页「收藏」可建夹
- [x] 按 BUFF 修改头像：`131` 换脸（变羊/变POI 等 47 种，`__AVATAR_LIST`）、`111` 隐藏头像（120 头像动效未还原）；换脸后正文末尾追加官方「小尾巴」（`append`：`咩` / `咕` / `poi` / `待机中`，银灰色「……咩~」）
- [x] 楼层操作记录：`alterinfo` 的处罚 / 取消处罚 / 评分，显示在楼中楼评论上方（编辑时间仍按「编辑于 …」展示）；被处罚/扣分的楼层整层高亮（左侧竖条 + 底色 + 实心徽章，强于主题级「主题内被处罚」弱提示）；处罚被 `U` 段撤销后取消高亮（多次处罚多次撤销按出现顺序逐条配对）
- [ ] BBCode 渲染、阅读页、发帖回复（P1）

## 本地开发

```bash
npm install
npm run dev      # vite dev proxy 已对齐 nginx 反代行为（/nga/ → bbs.nga.cn）
npm run build
```
