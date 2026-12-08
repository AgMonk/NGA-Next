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
      // 版面/表情等静态图片代理：img4 域有 Referer/UA 校验且部分网络不可直连
      '/nga-img/': {
        target: process.env.VITE_NGA_IMG_TARGET ?? 'https://img4.nga.cn',
        changeOrigin: true,
        rewrite: (p) => p.replace(/^\/nga-img\//, '/'),
        headers: {
          'User-Agent': 'NGA_WP_JW',
          Referer: 'https://bbs.nga.cn',
        },
      },
      // 本地开发代理：与 nginx 反代行为对齐（见 nginx/nginx.conf.example）
      // 可用环境变量覆盖上游：VITE_NGA_PROXY_TARGET（地址）、VITE_NGA_PROXY_PREFIX（路径前缀，
      // 如转发服务 /api-1/ 场景设为 '/api-1/'）
      '/nga/': {
        target: process.env.VITE_NGA_PROXY_TARGET ?? 'https://bbs.nga.cn',
        changeOrigin: true,
        rewrite: (p) =>
          p.replace(/^\/nga\//, process.env.VITE_NGA_PROXY_PREFIX ?? '/'),
        headers: {
          'User-Agent': 'NGA_WP_JW',
          Referer: 'https://bbs.nga.cn',
        },
        // 与 nginx njs 等价：X-Nga-Account（JSON）→ 上游 Cookie，且不透传该 header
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
    },
  },
})
