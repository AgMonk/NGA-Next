import { fileURLToPath, URL } from 'node:url'
import { defineConfig, type ViteDevServer } from 'vite'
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
    {
      name: 'nga-api-proxy',
      configureServer(server: ViteDevServer) {
        // /api-1/ 手写转发中间件：http-proxy 的 proxyReq.setHeader('Cookie') 对带 body 的 POST
        // 存在时序缺陷（实测 mock 回显 cookie=null，GET 正常），故 API 转发自行组装 headers。
        // 生产行为由 nginx（njs 组装 Cookie）承担，与此处等价。
        const target = process.env.VITE_NGA_PROXY_TARGET ?? 'http://47.120.45.174:9081'
        server.middlewares.use('/api-1', (req, res) => {
          const raw = req.headers['x-nga-account']
          let cookie = ''
          if (typeof raw === 'string' && raw) {
            try {
              const a = JSON.parse(raw) as { uid: string; uname?: string; cid: string }
              const parts = [`ngaPassportUid=${a.uid}`]
              if (a.uname) parts.push(`ngaPassportUrlencodedUname=${a.uname}`)
              parts.push(`ngaPassportCid=${a.cid}`)
              cookie = parts.join('; ')
            } catch {
              // 非法 JSON：以未登录态转发
            }
          }
          const chunks: Buffer[] = []
          req.on('data', (c: Buffer) => chunks.push(c))
          req.on('end', async () => {
            try {
              const upstream = `${target}/api-1${req.url ?? ''}`
              const body = chunks.length ? Buffer.concat(chunks).toString() : undefined
              const r = await fetch(upstream, {
                method: req.method,
                headers: {
                  'User-Agent': 'NGA_WP_JW',
                  Referer: 'https://bbs.nga.cn',
                  ...(cookie ? { Cookie: cookie } : {}),
                  ...(body ? { 'Content-Type': 'application/x-www-form-urlencoded' } : {}),
                },
                ...(body ? { body } : {}),
              })
              const buf = Buffer.from(await r.arrayBuffer())
              res.writeHead(r.status, {
                'Content-Type': r.headers.get('content-type') ?? 'application/json',
              })
              res.end(buf)
            } catch (e) {
              res.writeHead(502, { 'Content-Type': 'application/json' })
              res.end(JSON.stringify({ error: `代理转发失败：${(e as Error).message}` }))
            }
          })
        })

        /**
         * `/upload` → attach.php（头像 / 附件上传）。
         *
         * 与 `/api-1` 的区别：body 是 **multipart/form-data**，必须原样转发 Buffer 与
         * Content-Type，不能像上面那样改写成 urlencoded。
         *
         * 默认走同一个中转端点（它把 `/upload` 原样转给 attach.php，实测可用）；
         * 若部署机可直连 NGA，可用 `VITE_NGA_UPLOAD_TARGET` 指到 `https://img8.nga.cn/attach.php`。
         */
        const uploadTarget =
          process.env.VITE_NGA_UPLOAD_TARGET ?? `${target}/upload`
        server.middlewares.use('/upload', (req, res) => {
          const raw = req.headers['x-nga-account']
          let cookie = ''
          if (typeof raw === 'string' && raw) {
            try {
              const a = JSON.parse(raw) as { uid: string; uname?: string; cid: string }
              const parts = [`ngaPassportUid=${a.uid}`]
              if (a.uname) parts.push(`ngaPassportUrlencodedUname=${a.uname}`)
              parts.push(`ngaPassportCid=${a.cid}`)
              cookie = parts.join('; ')
            } catch {
              /* 以未登录态转发 */
            }
          }
          const chunks: Buffer[] = []
          req.on('data', (c: Buffer) => chunks.push(c))
          req.on('end', async () => {
            try {
              // connect 的挂载会剥掉 `/upload` 前缀（req.url 变成 `/?opt=…`），
              // 这里只取查询串拼到上传端点上，避免出现 `/upload/` 这种 404 路径。
              const qs = req.url?.includes('?') ? req.url.slice(req.url.indexOf('?')) : ''
              const upstream = `${uploadTarget}${qs}`
              const body = Buffer.concat(chunks)
              const r = await fetch(upstream, {
                method: req.method,
                headers: {
                  'User-Agent': 'NGA_WP_JW',
                  Referer: 'https://bbs.nga.cn',
                  origin: 'https://bbs.nga.cn',
                  ...(req.headers['content-type']
                    ? { 'Content-Type': String(req.headers['content-type']) }
                    : {}),
                  ...(cookie ? { Cookie: cookie } : {}),
                },
                ...(req.method === 'GET' || req.method === 'HEAD' ? {} : { body }),
              })
              const buf = Buffer.from(await r.arrayBuffer())
              res.writeHead(r.status, {
                'Content-Type': r.headers.get('content-type') ?? 'application/json',
              })
              res.end(buf)
} catch (e) {
              res.writeHead(502, { 'Content-Type': 'application/json' })
              res.end(JSON.stringify({ error: `附件转发失败：${(e as Error).message}` }))
            }
          })
        })

        /**
         * `/nga-write` → 写操作（`post.php` 提交/准备）。
         *
         * 与 `/api-1` 的差异：**直接附带 Cookie 头**。实测（2026-12-11）中转端点对
         * `post.php` 的 POST 不组装登录态（只剩 `2048:你没有登录`），带 `Cookie` 头
         * 才返回真实业务结果；读接口仍走 `/api-1`（可按路径缓存，写不能）。
         *
         * 目标默认与 `/api-1` 同源中转端点；部署机若能直连 NGA，可用
         * `VITE_NGA_WRITE_TARGET=https://bbs.nga.cn` 指到官方站点。
         */
        const writeTarget = process.env.VITE_NGA_WRITE_TARGET ?? target
        server.middlewares.use('/nga-write', (req, res) => {
          const raw = req.headers['x-nga-account']
          let cookie = ''
          if (typeof raw === 'string' && raw) {
            try {
              const a = JSON.parse(raw) as { uid: string; uname?: string; cid: string }
              const parts = [`ngaPassportUid=${a.uid}`]
              if (a.uname) parts.push(`ngaPassportUrlencodedUname=${a.uname}`)
              parts.push(`ngaPassportCid=${a.cid}`)
              cookie = parts.join('; ')
            } catch {
              /* 以未登录态转发 */
            }
          }
          const chunks: Buffer[] = []
          req.on('data', (c: Buffer) => chunks.push(c))
          req.on('end', async () => {
            try {
              const qs = req.url?.includes('?') ? req.url.slice(req.url.indexOf('?')) : ''
              const path = (req.url ?? '/').split('?')[0] ?? '/'
              const upstream = `${writeTarget}/api-1${path === '/' ? '/post.php' : path}${qs}`
              const body = chunks.length ? Buffer.concat(chunks).toString() : undefined
              const r = await fetch(upstream, {
                method: req.method,
                headers: {
                  'User-Agent': 'NGA_WP_JW',
                  Referer: 'https://bbs.nga.cn',
                  origin: 'https://bbs.nga.cn',
                  ...(cookie ? { Cookie: cookie } : {}),
                  ...(body ? { 'Content-Type': 'application/x-www-form-urlencoded' } : {}),
                },
                ...(body ? { body } : {}),
              })
              const buf = Buffer.from(await r.arrayBuffer())
              res.writeHead(r.status, {
                'Content-Type': r.headers.get('content-type') ?? 'application/json',
              })
              res.end(buf)
            } catch (e) {
              res.writeHead(502, { 'Content-Type': 'application/json' })
              res.end(JSON.stringify({ error: `写请求转发失败：${(e as Error).message}` }))
            }
          })
        })
      },
    },
  ],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    proxy: {
      // 部署形态对齐（nginx nga-web.conf）：
      // /static/res/ → img4.nga.cn（版面 icon/静态资源，Referer=img4 由 nginx 注入）；
      // /static/attach/ → img.nga.cn（头像/附件）
      // dev 经本地 nginx（11451）；无 nginx 环境用 VITE_NGA_IMG_TARGET / VITE_NGA_ATTACH_TARGET 覆盖
      '/static/res/': {
        target: process.env.VITE_NGA_IMG_TARGET ?? 'http://localhost:11451',
        changeOrigin: true,
        // 保留 /static/res/ 前缀原样转发（nginx 侧按同前缀代理 img4）
        rewrite: (p) => p,
      },
      '/static/attach/': {
        target: process.env.VITE_NGA_ATTACH_TARGET ?? 'http://localhost:11451',
        changeOrigin: true,
        rewrite: (p) => p,
      },
    },
  },
})
