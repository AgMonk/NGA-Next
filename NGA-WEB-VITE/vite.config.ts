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
      // 本地开发代理：与 nginx 反代行为对齐（见 nginx/nginx.conf.example）
      '/nga/': {
        target: 'https://bbs.nga.cn',
        changeOrigin: true,
        rewrite: (p) => p.replace(/^\/nga\//, '/'),
        headers: {
          'User-Agent': 'NGA_WP_JW',
          Referer: 'https://bbs.nga.cn',
        },
      },
    },
  },
})
