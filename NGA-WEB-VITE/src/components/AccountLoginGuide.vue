<script setup lang="ts">
/**
 * 登录引导：怎么拿到登录用的 Cookie
 *
 * 用于「未登录访问需要账号的页面」（收藏版面等）——给出三种可选获取方式，
 * 并直接提供导入入口（`AccountImportDialog` 由使用方挂载）。
 *
 * 只认三个字段（`stores/accounts.ts` 的 `parseCookieText`）：
 * `ngaPassportUid` / `ngaPassportUrlencodedUname` / `ngaPassportCid`。
 * 前两个用于显示名，`ngaPassportCid` 是登录令牌（缺它无法导入）。
 */
defineEmits<{ 'import-cookie': [] }>()

const LOGIN_URL = 'https://bbs.nga.cn/'
</script>

<template>
  <div class="cookie-guide">
    <div class="cg-head">
      <div class="cg-title">需要登录才能查看</div>
      <div class="cg-sub">
        本站不使用账号密码登录，而是复用 NGA 网页版的登录 Cookie。先
        <a :href="LOGIN_URL" target="_blank" rel="noopener noreferrer">在 NGA 网页版登录</a>
        并确认已登录，再按下面任一方式取出 Cookie 导入即可。
      </div>
    </div>

    <el-tabs class="cg-tabs">
      <el-tab-pane label="方式一：请求头复制（推荐）">
        <ol class="cg-steps">
          <li>
            浏览器打开
            <a :href="LOGIN_URL" target="_blank" rel="noopener noreferrer">bbs.nga.cn</a>
            并确认已登录（页面右上角能看到自己的 ID）。
          </li>
          <li>按 <kbd>F12</kbd> 打开开发者工具，切到 <b>Network / 网络</b> 面板，刷新页面。</li>
          <li>在请求列表里点任意一条 <code>read.php</code> 请求，打开 <b>Headers / 标头</b>。</li>
          <li>
            在 <b>Request Headers</b> 里找到 <code>Cookie</code> 一行，复制整行的值（很长的一串
            <code>key=value; key=value…</code>）。
          </li>
        </ol>
        <p class="cg-note">最省事：整串原样粘贴即可，多出来的字段会被自动忽略。</p>
      </el-tab-pane>

      <el-tab-pane label="方式二：Cookies 列表逐项复制">
        <ol class="cg-steps">
          <li>
            登录
            <a :href="LOGIN_URL" target="_blank" rel="noopener noreferrer">bbs.nga.cn</a>
            后按 <kbd>F12</kbd>，切到 <b>Application / 应用</b> → <b>Storage / 存储</b> →
            <b>Cookies</b> → <code>https://bbs.nga.cn</code>。
          </li>
          <li>
            找到 <code>ngaPassportUid</code>、<code>ngaPassportUrlencodedUname</code>、
            <code>ngaPassportCid</code> 三项，双击 <b>Value</b> 逐个复制。
          </li>
          <li>
            按 <code>ngaPassportUid=…; ngaPassportUrlencodedUname=…; ngaPassportCid=…</code>
            拼成一行粘贴。
          </li>
        </ol>
        <p class="cg-note">
          <code>ngaPassportUrlencodedUname</code> 是 URL 编码形态，原样复制即可（能自动解码）；缺它也能导入，只是先用 UID 显示名字。
        </p>
      </el-tab-pane>

      <el-tab-pane label="方式三：控制台一行指令">
        <ol class="cg-steps">
          <li>
            登录
            <a :href="LOGIN_URL" target="_blank" rel="noopener noreferrer">bbs.nga.cn</a>
            后按 <kbd>F12</kbd>，切到 <b>Console / 控制台</b>。
          </li>
          <li>粘贴下面这一行并回车：它会挑出三个 <code>ngaPassport*</code> 字段，自动复制到剪贴板并打印出来。</li>
        </ol>
        <pre class="cg-code">copy((document.cookie.match(/ngaPassport(Uid|UrlencodedUname|Cid)=[^;]*/g) || []).join('; '))</pre>
        <ol class="cg-steps" start="3">
          <li>回本站点「导入 Cookie」，<kbd>Ctrl</kbd>+<kbd>V</kbd> 粘贴即可。</li>
        </ol>
        <p class="cg-note">
          打印结果里若缺 <code>ngaPassportCid</code>，说明该字段被标为 HttpOnly（页面脚本读不到），请改用方式一。
        </p>
      </el-tab-pane>
    </el-tabs>

    <div class="cg-actions">
      <el-button type="primary" @click="$emit('import-cookie')">导入 Cookie</el-button>
      <span class="cg-warn">
        Cookie 等同于账号：不要发给他人。导入后可在右上角账号菜单里删除；只保存在本机浏览器。
      </span>
    </div>
  </div>
</template>

<style scoped>
.cookie-guide {
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  background: var(--nga-bg1);
  padding: 16px 18px 14px;
}
.cg-head {
  margin-bottom: 6px;
}
.cg-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--nga-txt0);
}
.cg-sub {
  margin-top: 6px;
  font-size: 13px;
  line-height: 1.7;
  color: var(--nga-txt1);
}
.cg-sub a,
.cg-steps a {
  color: var(--nga-color-link);
}
.cg-tabs {
  margin-top: 4px;
}
.cg-steps {
  margin: 0;
  padding-left: 20px;
  font-size: 13px;
  line-height: 1.9;
  color: var(--nga-txt1);
}
.cg-note {
  margin: 8px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--nga-txt2);
}
/* 控制台指令：单击即可整段选中，方便 Ctrl+C */
.cg-code {
  margin: 6px 0 10px;
  padding: 8px 10px;
  border: 1px solid var(--nga-border1);
  border-radius: 4px;
  background: var(--nga-bg2);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  line-height: 1.6;
  color: var(--nga-txt0);
  white-space: pre-wrap;
  word-break: break-all;
  user-select: all;
  cursor: text;
}
.cg-steps code,
.cg-note code {
  padding: 0 3px;
  border-radius: 2px;
  background: var(--nga-bg2);
  font-size: 12px;
  word-break: break-all;
}
.cg-steps kbd {
  padding: 0 4px;
  border: 1px solid var(--nga-border1);
  border-radius: 3px;
  background: var(--nga-bg2);
  font-size: 11px;
}
.cg-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px dashed var(--nga-border1);
}
.cg-warn {
  font-size: 12px;
  line-height: 1.6;
  color: var(--nga-txt2);
}
</style>
