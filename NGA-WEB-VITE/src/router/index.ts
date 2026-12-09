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
      path: '/notices',
      name: 'notices',
      component: () => import('@/views/NoticesView.vue'),
      meta: { title: '提醒消息' },
    },
    {
      path: '/forum/:fid',
      name: 'topic-list',
      component: () => import('@/views/TopicListView.vue'),
      meta: { title: '主题列表' },
    },
  ],
})

router.afterEach((to) => {
  document.title = `${to.meta.title ?? ''} · NGA-Next Web`
})

export default router
