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

## 目录

```
src/
├── api/            # 请求层（逐篇对应 NGA-WEB-API/documents）
│   ├── http.ts     # 内核：/nga/ 前缀、X-Nga-Account、__output、错误形态、503 限流
│   ├── forum.ts    # ForumApi（本期：收藏版面列表 favorList）
│   └── topicList.ts# TopicListApi（本期：版面主题列表 forumList）
├── stores/accounts.ts   # 多账号 store（导入/切换/删除，localStorage 持久化）
├── components/AccountSwitcher.vue  # 账号切换器（右上角）
├── views/
│   ├── FavorForumsView.vue  # 收藏版面页（分组卡片）
│   └── TopicListView.vue    # 主题列表页（排序/分页）
├── router/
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
- [x] 收藏版面展示（分组卡片，点击进主题列表）
- [x] 版面主题列表（发帖时间/最后回复排序，分页）
- [ ] BBCode 渲染、阅读页、发帖回复（P1）

## 本地开发

```bash
npm install
npm run dev      # vite dev proxy 已对齐 nginx 反代行为（/nga/ → bbs.nga.cn）
npm run build
```
