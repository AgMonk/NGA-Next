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
      if (node.classList && node.classList.contains('bb-pid-plus')) {
        ev.preventDefault();
        var pid = node.getAttribute('data-pid');
        if (window.android && android.onPidPlus) android.onPidPlus(pid);
        return;
      }
      if (node.tagName === 'A') {
        ev.preventDefault();
        if (isInternal(node)) {
          var tag = node.getAttribute('data-tag');
          var id = node.getAttribute('data-id');
          var tid = node.getAttribute('data-tid') || '';
          if (window.android && android.onInternalLink) android.onInternalLink(tag, id, tid);
        } else {
          var href = node.getAttribute('href');
          if (window.android && android.onExternalLink) android.onExternalLink(href);
        }
        return;
      }
      if (node.tagName === 'IMG' && node.classList.contains('bb-img')) {
        ev.preventDefault();
        // 有 data-fallback 时优先传给查看器原图地址（与原生图集/collectImageUrls 口径一致）
        var src = node.getAttribute('data-fallback') || node.getAttribute('src');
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
      imgs[i].addEventListener('error', function () {
        // 缩略图地址加载失败（302 失败/404）时切到 data-fallback 指定的原图
        var fallback = this.getAttribute('data-fallback');
        if (fallback && this.getAttribute('src') !== fallback) {
          this.removeAttribute('data-fallback');
          this.src = fallback;
          return;
        }
        // 最终失败：隐藏破图 img，在原位置插入裂开的图片 icon 占位
        var holder = document.createElement('span');
        holder.className = 'bb-img-broken';
        holder.setAttribute('role', 'img');
        holder.setAttribute('aria-label', '图片加载失败');
        holder.title = '图片加载失败';
        holder.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M21 5v6.59l-3-3.01-4 4.01-4-4-4 4-3-3.01V5c0-1.1.9-2 2-2h14c1.1 0 2 .9 2 2zm-3 6.42l3 3.01V19c0 1.1-.9 2-2 2H5c-1.1 0-2-.9-2-2v-6.58l3 2.99 4-4 4 4 4-3.99z"/></svg>';
        this.classList.remove('bb-img');
        this.style.display = 'none';
        if (this.parentNode) this.parentNode.insertBefore(holder, this.nextSibling);
        post();
      });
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

  // `[randomblock]` 轮播：自动 3 秒切换 + 指示点/左右按钮手动切换
  function initCarousels() {
    var list = document.querySelectorAll('.bb-carousel');
    for (var i = 0; i < list.length; i++) {
      (function (box) {
        if (box.dataset.ready) return;
        box.dataset.ready = '1';
        var slides = box.querySelectorAll('.bb-carousel-slide');
        var dots = box.querySelectorAll('.bb-carousel-dot');
        var badge = box.querySelector('.bb-carousel-badge');
        var count = slides.length;
        if (count <= 1) return;
        var idx = 0;
        function show(next) {
          idx = (next % count + count) % count;
          for (var j = 0; j < count; j++) {
            slides[j].classList.toggle('is-active', j === idx);
            if (dots[j]) dots[j].classList.toggle('is-active', j === idx);
          }
          if (badge) badge.textContent = (idx + 1) + '/' + count;
        }
        box.addEventListener('click', function (ev) {
          var t = ev.target;
          if (t.classList && t.classList.contains('bb-carousel-prev')) { show(idx - 1); }
          else if (t.classList && t.classList.contains('bb-carousel-next')) { show(idx + 1); }
          else if (t.classList && t.classList.contains('bb-carousel-dot')) {
            show(parseInt(t.getAttribute('data-index') || '0', 10));
          }
        });
        var timer = setInterval(function () { show(idx + 1); }, 3000);
        box.addEventListener('remove', function () { clearInterval(timer); });
      })(list[i]);
    }
  }

  initCarousels();
})();