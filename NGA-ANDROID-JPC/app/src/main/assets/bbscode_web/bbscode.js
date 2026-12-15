/*
 * BBCode WebView 引擎壳页脚本（非官方 bbscode.js）。
 * 渲染本体在 Kotlin 侧（renderBbsCodeHtml），这里只做事件桥与高度通知：
 *  - 图片点击 → android.onImageClick(src)（全屏查看器 / 保存入口，A15 预留）
 *  - 站内链接 → android.onInternalLink(tag, id)（tid/pid/fid/stid/uid）
 *  - 外链    → android.onExternalLink(href)（宿主决定浏览器/内置页）
 *  - 图片 onload / onerror → android.onHeightChanged()（外层 requestLayout 修正 WRAP_CONTENT 高度）
 */
(function () {
  'use strict';

  function post() {
    if (window.android && android.onHeightChanged) android.onHeightChanged();
    requestLayoutSoon();
  }

  // 兜底：有些 WebView 实现图片加载完成不会自动触发外层重排
  var timer = null;
  function requestLayoutSoon() {
    if (timer) return;
    timer = setTimeout(function () {
      timer = null;
      document.body.style.height = 'auto'; // 触发一次布局失效
    }, 60);
  }

  function isInternal(a) {
    return a.classList.contains('nga-int');
  }

  document.addEventListener('click', function (ev) {
    var node = ev.target;
    // 逐层找 <a> / <img>
    while (node && node !== document.body) {
      if (node.tagName === 'A') {
        ev.preventDefault();
        if (isInternal(node)) {
          var tag = node.getAttribute('data-tag');
          var id = node.getAttribute('data-id');
          if (window.android && android.onInternalLink) android.onInternalLink(tag, id);
        } else {
          var href = node.getAttribute('href');
          if (window.android && android.onExternalLink) android.onExternalLink(href);
        }
        return;
      }
      if (node.tagName === 'IMG' && node.classList.contains('bb-img')) {
        ev.preventDefault();
        var src = node.getAttribute('src');
        if (window.android && android.onImageClick) android.onImageClick(src);
        return;
      }
      node = node.parentNode;
    }
  }, true);

  function bindImages(root) {
    var imgs = (root || document).querySelectorAll('img');
    for (var i = 0; i < imgs.length; i++) {
      if (imgs[i].dataset.hooked) continue;
      imgs[i].dataset.hooked = '1';
      imgs[i].addEventListener('load', post);
      imgs[i].addEventListener('error', post);
    }
  }

  bindImages(document);
  window.addEventListener('load', post);
  window.addEventListener('resize', requestLayoutSoon);

  // 主题切换：BbsCodeWebView.setDark(dark) 调用
  window.setTheme = function (dark) {
    var root = document.getElementById('content');
    if (root) root.classList.toggle('dark', !!dark);
    document.documentElement.classList.toggle('dark', !!dark);
  };
})();
