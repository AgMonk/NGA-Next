import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import AutoImport from 'unplugin-auto-import/vite'
import Components from 'unplugin-vue-components/vite'
import { ElementPlusResolver } from 'unplugin-vue-components/resolvers'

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
  server: {
    proxy: {
      // 部署形态对齐（nginx nga-web.conf）：
      // /api-1/ → 远程转发端点（上游 bbs.nga.cn）；/static/res/ → img4.nga.cn；
      // /static/attach/ → img.nga.cn（头像/附件）
      '/api-1/': {
        target: process.env.VITE_NGA_PROXY_TARGET ?? 'http://47.120.45.174:9081',
        changeOrigin: true,
        rewrite: (p) => p.replace(/^\/api-1\//, '/api-1/'),
        headers: {
          'User-Agent': 'NGA_WP_JW',
          Referer: 'https://bbs.nga.cn',
        },
        configure: (proxy) => {
          proxy.on('proxyReq', (proxyReq, req) => {
            const raw = req.headers['x-nga-account']
            if (typeof raw === 'string' && raw) {
              try {
                const a = JSON.parse(raw) as { uid: string; uname?: string; cid: string }
                const parts = [`ngaPassportUid=${a.uid}`]
                if (a.uname) parts.push(`ngaPassportUrlencodedUname=${a.uname}`)
                parts.push(`ngaPassportCid=${a.cid}`)
                proxyReq.setHeader('Cookie', parts.join('; '))
              } catch {
                // 非法 JSON：以未登录态转发
              }
            }
            proxyReq.removeHeader('x-nga-account')
          })
        },
      },
      '/static/res/': {
        target: process.env.VITE_NGA_IMG_TARGET ?? 'https://img4.nga.cn',
        changeOrigin: true,
        rewrite: (p) => p.replace(/^\/static\/res\//, '/'),
        headers: {
          'User-Agent': 'NGA_WP_JW',
          Referer: 'https://img4.nga.cn',
        },
      },
      '/static/attach/': {
        target: process.env.VITE_NGA_ATTACH_TARGET ?? 'https://img.nga.cn',
        changeOrigin: true,
        rewrite: (p) => p.replace(/^\/static\/attach\//, '/'),
        headers: {
          'User-Agent': 'NGA_WP_JW',
          Referer: 'https://img.nga.cn',
        },
      },
    },
  },
})
