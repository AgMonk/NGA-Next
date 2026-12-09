/**
 * 正文图片点击查看大图（纯 DOM 单例预览层）
 *
 * 不依赖 ElImage：渲染函数中组件化预览链路不可控（点击无响应实测），
 * 直接在 body 挂一个 fixed 遮罩层展示大图——点击遮罩或 ESC 关闭。
 * 重复调用先移除旧层（单例），样式注入一次。
 */
let overlayEl: HTMLDivElement | null = null
let styleInjected = false

function injectStyle() {
  if (styleInjected) return
  styleInjected = true
  const style = document.createElement('style')
  style.textContent = `
.nga-img-preview-overlay {
  position: fixed; inset: 0; z-index: 3000;
  background: rgba(0, 0, 0, 0.82);
  display: flex; align-items: center; justify-content: center;
  cursor: zoom-out;
}
.nga-img-preview-overlay img {
  max-width: 92vw; max-height: 92vh;
  object-fit: contain;
  border-radius: 4px;
  box-shadow: 0 4px 24px rgba(0, 0, 0, 0.6);
}
`
  document.head.appendChild(style)
}

function close() {
  overlayEl?.remove()
  overlayEl = null
}

/** 打开大图预览；重复调用替换当前图 */
export function showImagePreview(src: string) {
  if (!src) return
  close()
  injectStyle()
  const overlay = document.createElement('div')
  overlay.className = 'nga-img-preview-overlay'
  const img = document.createElement('img')
  img.src = src
  img.alt = ''
  overlay.appendChild(img)
  overlay.addEventListener('click', close)
  document.body.appendChild(overlay)
  overlayEl = overlay
}
