<script setup lang="ts">
/**
 * Windows 客户端安装页
 *
 * 安装包固定发布在 GitHub Release 的 `NGA-Next-Installer.zip` 资产上，
 * 页面不打包二进制，只提供加速地址和 GitHub 原地址。
 *
 * 安装包内只有 `install.bat` / `install.ps1` 两个脚本；nginx 和前端
 * Release 由安装脚本在用户机器上按需下载。
 */
const RELEASE_ASSET = 'https://github.com/AgMonk/NGA-Next/releases/latest/download/NGA-Next-Installer.zip'
const PROXY_PREFIX = 'https://v4.gh-proxy.org/'

const proxyUrl = `${PROXY_PREFIX}${RELEASE_ASSET}`
const directUrl = RELEASE_ASSET
</script>

<template>
  <div class="install-page">
    <div class="toolbar">
      <span class="page-title">安装 Windows 客户端</span>
      <span class="hint">下载安装脚本，双击后自动部署本机实例</span>
    </div>

    <section class="hero">
      <div class="hero-main">
        <div class="hero-kicker">NGA-Next Desktop</div>
        <h1>把网页端装到自己的 Windows 上</h1>
        <p class="hero-desc">
          安装包只包含安装脚本，不携带 nginx 和前端文件。运行后会下载官方 nginx、
          最新 Web Release，并生成可直接启动的本地实例。
        </p>
        <div class="actions">
          <a class="download-btn primary" :href="proxyUrl" target="_blank" rel="noopener noreferrer">
            加速下载安装包
          </a>
          <a class="download-btn" :href="directUrl" target="_blank" rel="noopener noreferrer">
            GitHub 原地址
          </a>
        </div>
        <p class="download-meta">
          文件名：<code>NGA-Next-Installer.zip</code> · 仅脚本 · 约几十 KB
        </p>
      </div>
      <div class="hero-side">
        <div class="side-row">
          <span class="side-label">系统</span>
          <span>Windows 10 / 11</span>
        </div>
        <div class="side-row">
          <span class="side-label">默认端口</span>
          <span><code>20635</code></span>
        </div>
        <div class="side-row">
          <span class="side-label">默认目录</span>
          <span><code>%LOCALAPPDATA%\NGA-Next</code></span>
        </div>
        <div class="side-row">
          <span class="side-label">权限</span>
          <span>当前用户，无需管理员</span>
        </div>
      </div>
    </section>

    <section class="card">
      <div class="card-head">
        <span class="card-title">安装步骤</span>
        <span class="muted">首次安装需要联网下载 nginx 和前端</span>
      </div>
      <ol class="steps">
        <li>
          <span class="step-no">1</span>
          <div>
            <strong>下载并解压</strong>
            <p>把 zip 解压到任意目录，得到 <code>install.bat</code> 和 <code>install.ps1</code>。</p>
          </div>
        </li>
        <li>
          <span class="step-no">2</span>
          <div>
            <strong>双击 install.bat</strong>
            <p>按提示确认安装目录、端口和上游模式；直接回车使用默认值。</p>
          </div>
        </li>
        <li>
          <span class="step-no">3</span>
          <div>
            <strong>等待自动完成</strong>
            <p>脚本会下载 nginx 与最新 Release、生成配置、启动实例并打开浏览器。</p>
          </div>
        </li>
      </ol>
    </section>

    <section class="card">
      <div class="card-head">
        <span class="card-title">安装器会做什么</span>
      </div>
      <ul class="facts">
        <li>从 nginx.org 下载固定版本 nginx，并校验压缩包结构。</li>
        <li>通过 GitHub Release 获取最新 <code>web-*</code> 前端包，默认走加速代理，失败自动回退。</li>
        <li>写入 nginx 配置，执行 <code>nginx -t</code> 后启动，并轮询健康检查。</li>
        <li>在安装目录生成启动、停止、卸载脚本，不注册系统服务。</li>
      </ul>
    </section>

    <el-alert
      title="如果 Windows 提示“已保护你的电脑”，点“更多信息 → 仍要运行”。安装脚本内容可以直接用记事本查看。"
      type="info"
      :closable="false"
      show-icon
    />
  </div>
</template>

<style scoped>
.install-page {
  max-width: 980px;
  margin: 0 auto;
  padding-bottom: 32px;
}
.toolbar {
  display: flex;
  align-items: baseline;
  gap: 12px;
  margin-bottom: 12px;
}
.page-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--nga-txt0);
}
.hint,
.muted {
  font-size: 12px;
  color: var(--nga-txt2);
}
.hero {
  display: grid;
  grid-template-columns: minmax(0, 1.6fr) minmax(220px, 0.8fr);
  gap: 24px;
  padding: 24px;
  background: var(--nga-bg1);
  border: 1px solid var(--nga-border1);
  border-radius: 8px;
}
.hero-kicker {
  font-size: 12px;
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: var(--nga-color-primary);
}
.hero h1 {
  margin: 8px 0 10px;
  font-size: 26px;
  line-height: 1.35;
  color: var(--nga-txt0);
}
.hero-desc {
  margin: 0;
  max-width: 620px;
  font-size: 14px;
  line-height: 1.8;
  color: var(--nga-txt1);
}
.actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 18px;
}
.download-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-height: 36px;
  padding: 0 16px;
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  color: var(--nga-txt0);
  text-decoration: none;
  font-size: 14px;
  background: var(--nga-bg0);
}
.download-btn:hover {
  border-color: var(--nga-color-primary);
  color: var(--nga-color-primary);
}
.download-btn.primary {
  border-color: var(--nga-color-primary);
  background: var(--nga-color-primary);
  color: var(--nga-invert1);
}
.download-btn.primary:hover {
  opacity: 0.9;
  color: var(--nga-invert1);
}
.download-meta {
  margin: 12px 0 0;
  font-size: 12px;
  color: var(--nga-txt2);
}
code {
  font-size: 12px;
}
.hero-side {
  padding-left: 20px;
  border-left: 1px solid var(--nga-border1);
}
.side-row {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 9px 0;
  border-bottom: 1px dashed var(--nga-border1);
  font-size: 13px;
  color: var(--nga-txt0);
}
.side-row:last-child {
  border-bottom: none;
}
.side-label {
  font-size: 12px;
  color: var(--nga-txt2);
}
.card {
  margin-top: 14px;
  padding: 16px 18px;
  background: var(--nga-bg1);
  border: 1px solid var(--nga-border1);
  border-radius: 8px;
}
.card-head {
  display: flex;
  align-items: baseline;
  gap: 10px;
  flex-wrap: wrap;
}
.card-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--nga-txt0);
}
.steps {
  display: grid;
  gap: 14px;
  margin: 16px 0 0;
  padding: 0;
  list-style: none;
}
.steps li {
  display: flex;
  gap: 12px;
}
.step-no {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 24px;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: var(--nga-bg0);
  border: 1px solid var(--nga-border1);
  color: var(--nga-color-primary);
  font-size: 12px;
  font-weight: 600;
}
.steps strong {
  font-size: 13px;
  color: var(--nga-txt0);
}
.steps p {
  margin: 4px 0 0;
  font-size: 13px;
  line-height: 1.7;
  color: var(--nga-txt2);
}
.facts {
  margin: 12px 0 0;
  padding-left: 20px;
  font-size: 13px;
  line-height: 1.9;
  color: var(--nga-txt1);
}
@media (max-width: 760px) {
  .hero {
    grid-template-columns: 1fr;
    padding: 18px;
  }
  .hero-side {
    padding-left: 0;
    padding-top: 6px;
    border-left: none;
    border-top: 1px solid var(--nga-border1);
  }
  .hero h1 {
    font-size: 22px;
  }
}
</style>
