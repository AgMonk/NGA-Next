import { createRouter, createWebHistory } from 'vue-router'
import { useAccountsStore } from '@/stores/accounts'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/favor-forums' },
    {
      path: '/favor-forums',
      name: 'favor-forums',
      component: () => import('@/views/FavorForumsView.vue'),
      meta: { title: '收藏版面' },
    },
    {
      /**
       * 收藏夹（主题收藏）管理：夹列表 + 夹内主题 + 夹改名/公开/默认/删除。
       *
       * query：`folder`（收藏夹 ID，缺省落到默认夹）、`page`（夹内页码）。
       * 契约见 api/favor.ts 与 NGA-WEB-API/documents/FavorApi.md。
       */
      path: '/favor-topics',
      name: 'favor-topics',
      component: () => import('@/views/FavorTopicsView.vue'),
      meta: { title: '收藏夹' },
    },
    {
      /**
       * 关注页：动态（`follow_v2 get_push_list`）+ 关注列表（`get_follow`，可取消关注）。
       *
       * query：`tab`（`feeds` 动态 / `list` 关注列表）、`page`（动态页码；关注列表接口
       * 不返回总数，页码只存组件内）。契约见 api/follow.ts 与 FollowApi.md。
       */
      path: '/follows',
      name: 'follows',
      component: () => import('@/views/FollowView.vue'),
      meta: { title: '关注' },
    },
    {
      path: '/forums-index',
      name: 'forums-index',
      component: () => import('@/views/ForumsIndexView.vue'),
      meta: { title: '全部版面' },
    },
    {
      path: '/forum-search',
      name: 'forum-search',
      component: () => import('@/views/ForumSearchView.vue'),
      meta: { title: '版面搜索' },
    },
    {
/**
       * 搜索页（主题/回复搜索 + 找人）：顶部导航进入只带范围不请求，列表页跳转带完整条件自动请求。
       * 地址 `/search`（原 `/topic-search`）；路由 name 仍沿用 `topic-search`，
       * 站内跳转与高亮都按 name/`/search` 判定，无需同步改名。
       */
      path: '/search',
      name: 'topic-search',
      component: () => import('@/views/TopicSearchView.vue'),
      meta: { title: '搜索' },
    },
    {
      /**
       * 主题详情页（阅读 + 页面级写操作：回复 / 收藏 / 举报 / 投票 / 道具）。
       *
       * query：`page`（数字或 `e`=末页）、`authorid`（只看作者）、`pid`（官方
       * `to=1` 定位——视图先调 fetchReplyLocation 换算页码再落锚点；302→JSON
       * 转换由中转链路承担，见 api/topicRead.ts）。
       * hash：`#P<pid>` 定位楼层、`#F<lou>` 定位楼层号。
       */
      path: '/topic/:tid',
      name: 'topic-read',
      component: () => import('@/views/TopicReadView.vue'),
      meta: { title: '主题详情' },
    },
    {
      /**
       * 第三方表情包上传：图片先作为主题回复的附件上传，正文写入 `[code]` 包裹的
       * 第三方表情分类 JSON（结构见 api/thirdPartyEmote.ts）。
       *
       * query：`tid`（必填，目标主题）、`fid`、`subject`（仅展示，省一次请求）。
       */
      path: '/emote-upload',
      name: 'third-party-emote-upload',
      component: () => import('@/views/ThirdPartyEmoteUploadView.vue'),
      meta: { title: '第三方表情包上传' },
    },
    {
      /**
       * 发帖页（完整模式）：新主题 / 回复 / 引用 / 编辑。
       *
       * query：`action`（`new|reply|quote|modify`）、`fid`、`tid`、`pid`、
       * `lou`（目标楼层号，仅展示用）、`subject`（主题标题，省一次请求）。
       * 回复/引用时页面用 `read.php?pid=`（**非 to=1**）取回被回复楼层展示在正文上方。
       * 契约见 api/post.ts 与 NGA-WEB-API/documents/PostApi.md。
       */
      path: '/post',
      name: 'post',
      component: () => import('@/views/PostView.vue'),
      meta: { title: '发帖' },
    },
    {
      path: '/user/:uid',
      name: 'user-center',
      component: () => import('@/views/UserCenterView.vue'),
      meta: { title: '用户中心' },
    },
    {
      /**
       * 用户发言列表（楼层「用户」下拉的 用户主题 / 本版主题 / 本版精华）：
       * `thread.php?authorid=<uid>[&fid=][&recommend=1]`，见 api/topicList.ts fetchAuthorTopics。
       * query：`fid`（限定版面）、`recommend=1`（仅精华）、`page`、`order_by`。
       */
      path: '/user/:uid/topics',
      name: 'user-topics',
      component: () => import('@/views/TopicListView.vue'),
      meta: { title: '用户主题' },
    },
    {
      /**
       * 用户回复过的话题（楼层「用户」下拉的 用户回复 / 本版回复）：
       * `thread.php?authorid=<uid>&searchpost=1[&fid=]`，每行附 `__P` 命中回复。
       */
      path: '/user/:uid/replies',
      name: 'user-replies',
      component: () => import('@/views/TopicListView.vue'),
      meta: { title: '用户回复' },
    },
    {
      /**
       * 用户画像分析：指定用户 + 时间范围 → 主题/回复按版面分布、标签分布，
       * 导出 BBCode / 单文件 HTML / 单张图片。
       * query：`uid`（可选；用户中心「画像分析」入口带入，页面预填并回查用户名）。
       * 查询由**后台任务**推进（检索接口有限流），见 `stores/profileAnalysis.ts`；
       * 本路由只承载参数、进度与结果渲染，离开页面任务不中断。
       */
      path: '/profile-analysis',
      name: 'profile-analysis',
      component: () => import('@/views/ProfileAnalysisView.vue'),
      meta: { title: '用户画像分析' },
    },
    {
      /**
       * 私信中心：会话列表 + 阅读 + 回复 + 参与者管理 + 删除。
       * query：`mid`（会话 ID，提醒消息里的私信项可直达）。
       * 契约见 api/message.ts 与 NGA-WEB-API/documents/MessageApi.md。
       */
      path: '/messages',
      name: 'messages',
      component: () => import('@/views/MessagesView.vue'),
      meta: { title: '私信' },
    },
    {
      /**
       * 道具商店 / 我的道具：`func=item&act=store|list`，使用 `act=use`。
       * 「使用」的目标（用户 uid / 主题+回复）在页内手动填写，
       * 契约见 api/item.ts 与 NGA-WEB-API/documents/ItemApi.md。
       */
      path: '/items',
      name: 'item-store',
      component: () => import('@/views/ItemStoreView.vue'),
      meta: { title: '道具商店' },
    },
    {
      /**
       * 签到 / 任务页：签到状态 + 立即签到（`check_in get_stat|check_in`）、
       * 当前可做的签到任务（`mission get|checkin_count_add`）。
       * 契约见 `api/checkin.ts` 与 `NGA-WEB-API/documents/MissionApi.md` §5、`AccountApi.md` §1–2。
       */
      path: '/checkin',
      name: 'checkin',
      component: () => import('@/views/CheckInView.vue'),
      meta: { title: '签到 / 任务' },
    },
    {
      /**
       * Base64 转换器：独立路由页，左右分布多行输入框。
       * 编码/解码与「编码并复制为BBCode」均以左栏为输入、右栏为结果。
       */
      path: '/base64',
      name: 'base64',
      component: () => import('@/views/Base64ConverterView.vue'),
      meta: { title: 'Base64 转换器' },
    },
    {
      path: '/settings',
      name: 'settings',
      component: () => import('@/views/SettingsView.vue'),
      meta: { title: '设置' },
    },
    {
      /**
       * Windows 安装入口：只提供安装脚本下载和步骤说明。
       * 安装包作为 GitHub Release 资产发布，页面不打包二进制。
       */
      path: '/install',
      name: 'install',
      component: () => import('@/views/InstallView.vue'),
      meta: { title: '安装 Windows 客户端' },
    },
    {
      path: '/forum/:fid',
      name: 'topic-list',
      component: () => import('@/views/TopicListView.vue'),
      meta: { title: '主题列表' },
    },
    {
      /**
       * 合集主题列表：走独立的 `stid` 路由。
       *
       * 契约（实测 2026-12-09）：`thread.php` 只接受独立的 `stid=` 参数，
       * 合集 id 塞进 `fid=` 会报「56:版面ID<stid>不存在」，`fid=t<stid>` 报
       * 「2048:参数错误 (fid)」。官方 JS 同款：`common.js:5835`。
       * 故合集必须单独一路，不能复用 `/forum/:fid`。
       */
      path: '/set/:stid',
      name: 'topic-list-set',
      component: () => import('@/views/TopicListView.vue'),
      meta: { title: '主题列表' },
    },
  ],
})

router.afterEach((to) => {
  // topic-read 的标题由 TopicReadView.load() 按加载到的主题设置：详情页内翻页、
  // 锚点跳转等 query 变化也会触发 afterEach，若在此重置会闪回「主题详情」兜底文案；
  // 页内 pid 定位走「同页短路」分支不再 load()，标题会永远停住（用户实测问题）。
  if (to.name !== 'topic-read') document.title = `${to.meta.title ?? ''} · NGA-Next Web`
})

/**
 * 账号守卫：保证**路由跳转不造成账号切换**。
 *
 * 背景：账号现按**标签页**隔离（`stores/accounts.ts`），生效账号由
 * 「本标签页显式选择 → 默认账号 → 列表首个」派生，**路由不参与解析**。
 * 但路由层仍可能间接触发账号变化（如组件在跳转回调里误调 `switchTo`，
 * 或未来有人把 `route.params.uid` 当作账号写入），那会造成「点个链接就换号」。
 *
 * 做法分两层：
 *
 * 1. **预防**（主）：`beforeEach` 调 `beginNavigation()` 标记跳转进行中，
 *    此期间 store 拒绝**程序化**账号切换（`switchTo` 且 source 为 `auto`），
 *    从源头杜绝用错账号发请求；`afterEach` 调 `endNavigation()` 关闭窗口。
 *    用户手势（source 为 `user`）不受影响，照常生效。
 *
 * 2. **兜底**（次）：`endNavigation` 再比对跳转前的绑定快照，若跳转期间绑定
 *    仍被改动（绕过 store API 的直接写入等），回滚到跳转前的绑定。
 *
 * 注：vue-router 的 `afterEach` 对**中止/重复**的导航也会触发，故用
 * **布尔**窗口标记（而非深度计数）——重定向时 `beforeEach` 可能触发多次而
 * `afterEach` 只触发一次，计数会错位。
 *
 * ⚠️ 导航**抛错**时 `afterEach` 不会触发（vue-router 走 `triggerError`），
 * 故额外用 `onError` 关闭窗口，否则窗口会永久打开、导致程序化切换一直被拒。
 */
let guardSnapshot: string | undefined

/** 关闭跳转窗口并做兜底回滚（幂等，可被 afterEach / onError 重复调用） */
function closeNavigationWindow() {
  const store = useAccountsStore()
  store.endNavigation(guardSnapshot)
  guardSnapshot = undefined
}

router.beforeEach(() => {
  const store = useAccountsStore()
  store.beginNavigation()
  guardSnapshot = store.tabUid
  return true
})

router.afterEach(() => {
  closeNavigationWindow()
})

router.onError(() => {
  // 导航抛错：afterEach 不触发，需在此关闭窗口
  closeNavigationWindow()
})

export default router
