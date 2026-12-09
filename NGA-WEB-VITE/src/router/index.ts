import { createRouter, createWebHistory } from 'vue-router'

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
      path: '/user/:uid',
      name: 'user-center',
      component: () => import('@/views/UserCenterView.vue'),
      meta: { title: '用户中心' },
    },
    {
      path: '/settings',
      name: 'settings',
      component: () => import('@/views/SettingsView.vue'),
      meta: { title: '设置' },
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
  document.title = `${to.meta.title ?? ''} · NGA-Next Web`
})

export default router
