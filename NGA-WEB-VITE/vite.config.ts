import { fileURLToPath, URL } from 'node:url'
import { defineConfig, type ProxyOptions } from 'vite'
import vue from '@vitejs/plugin-vue'
import AutoImport from 'unplugin-auto-import/vite'
import Components from 'unplugin-vue-components/vite'
import { ElementPlusResolver } from 'unplugin-vue-components/resolvers'

/**
 * dev server 只做一件事：把与 NGA 相关的四条前缀**原样**转发给本机 nginx。
 * 读写接口共用 `/api`（写请求同样由 nginx 注入 Cookie，不再单列 `/nga-write`）。
 *
 * 转发细节全部在 nginx（与生产同一条链路，见 nginx/nginx.conf.example）：
 * - `X-Nga-Account`（JSON）→ `ngaPassport*` Cookie 三元组：http 块 map 正则组装
 * - `Host` / 大写 `SNI`（BBS.NGA.CN 等）/ `UA=NGA_WP_JW` / `Referer` 注入
 * - `/upload` 的 multipart 原样转 `img8.nga.cn/attach.php`
 * - `/static/res/` → `img4.nga.cn`，`/static/attach/` → `img.nga.cn`
 * - 上游 302 → 前端可解析的错误体、`Set-Cookie` 剥离
 *
 * 因此 dev 前需先起 nginx（默认 `http://127.0.0.1:20635`，即 nginx.conf.example 的
 * listen，可用 `VITE_NGA_NGINX` 覆盖）。
 */
const nginx = process.env.VITE_NGA_NGINX ?? 'http://127.0.0.1:20635'

function toNginx(): ProxyOptions {
  return { target: nginx, changeOrigin: true }
}

// https://vite.dev/config/
export default defineConfig({
  plugins: [
    vue(),
    AutoImport({ resolvers: [ElementPlusResolver()] }),
    Components({ resolvers: [ElementPlusResolver()] }),
  ],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  build:{
    emptyOutDir:true,
  },
  server: {
    // 允许 dev server 读取仓库内共享数据（`../NGA-WEB-API/data/forum-privilege.json`）
    fs: {
      allow: [fileURLToPath(new URL('..', import.meta.url))],
    },
    proxy: {
      // 四条前缀全部交给 nginx：dev 与生产走同一条上游链路（读、写都在 /api）
      '/api': toNginx(),
      '/upload': toNginx(),
      '/static/res/': toNginx(),
      '/static/attach/': toNginx(),
      // 第三方表情数据（/gitee/ 由 nginx 单跳直连 raw.giteeusercontent.com，
      // 无 302，见 nginx.conf.example）
      '/gitee': toNginx(),
    },
  },
})
