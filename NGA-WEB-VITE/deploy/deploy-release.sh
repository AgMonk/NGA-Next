#!/usr/bin/env bash
#
# NGA-Next Web 静态站点：Linux 一键更新到最新 Release
#
# 用法（脚本放在站点根目录，即与 index.html 同级）：
#   ./deploy-release.sh                 # 清空当前目录，解压最新 Release
#   ./deploy-release.sh --backup        # 更新前把旧文件备份到 /tmp
#   ./deploy-release.sh --dry-run       # 只解析下载地址，不改动任何文件
#   ./deploy-release.sh --tag web-1.2.3 # 指定 Release（默认取最新含 Web 包的）
#   sudo ./deploy-release.sh            # 目录属主是 www-data 等时用
#
# 依赖：curl、unzip（Debian/Ubuntu: apt-get install -y curl unzip）
# 可选环境变量：
#   GITHUB_TOKEN   私有仓库必须填；匿名调用 GitHub API 仅 60 次/小时，批量重装易触发 403
#   TARGET_DIR     覆盖目标目录（默认脚本所在目录）
#
# 行为说明：
#   1. 从 GitHub Releases 里找最新的 `NGA-Next-Web-*.zip`（Release 资产是 dist 根层，
#      解压后 index.html 直接落在站点根目录）；
#   2. 先把 zip 下载并解压到临时目录，校验 index.html，再清空站点目录；
#      —— 先解压后清空，下载失败时站点不会被清成空白；
#   3. 清空时保留脚本自身和 .deploy-backup（其余全部删除，含隐藏文件）；
#   4. 目录权限统一 755、文件 644，避免 nginx 403。

set -Eeuo pipefail

REPO="${REPO:-AgMonk/NGA-Next}"
ASSET_GLOB='NGA-Next-Web-'
SELF_NAME="$(basename "$0")"
TARGET_DIR="${TARGET_DIR:-$(cd -- "$(dirname -- "$0")" && pwd)}"

BACKUP=0
DRY_RUN=0
FORCE=0
TAG=""
ASSET_URL=""

log() { printf '\033[1;34m[deploy]\033[0m %s\n' "$*"; }
warn() { printf '\033[1;33m[warn]\033[0m %s\n' "$*" >&2; }
die() { printf '\033[1;31m[error]\033[0m %s\n' "$*" >&2; exit 1; }

usage() {
  sed -n '2,26p' "$0" | sed 's/^# \{0,1\}//'
  exit 0
}

while [ $# -gt 0 ]; do
  case "$1" in
    --backup) BACKUP=1 ;;
    --dry-run) DRY_RUN=1 ;;
    --force) FORCE=1 ;;
    --tag) shift; TAG="${1:-}"; [ -n "$TAG" ] || die "--tag 需要一个值" ;;
    --url) shift; ASSET_URL="${1:-}"; [ -n "$ASSET_URL" ] || die "--url 需要一个值" ;;
    --repo) shift; REPO="${1:-}"; [ -n "$REPO" ] || die "--repo 需要一个值" ;;
    -h|--help) usage ;;
    *) die "未知参数：$1（--help 查看用法）" ;;
  esac
  shift
done

command -v curl >/dev/null || die "缺少 curl"
command -v unzip >/dev/null || die "缺少 unzip"

[ -d "$TARGET_DIR" ] || die "目标目录不存在：$TARGET_DIR"
if [ ! -f "$TARGET_DIR/index.html" ] && [ "$FORCE" -ne 1 ]; then
  die "$TARGET_DIR 下没有 index.html，不像是站点根目录（确认无误可加 --force）"
fi

API_HEADERS=(-H 'Accept: application/vnd.github+json' -H 'X-GitHub-Api-Version: 2022-11-28')
if [ -n "${GITHUB_TOKEN:-}" ]; then
  API_HEADERS+=(-H "Authorization: Bearer $GITHUB_TOKEN")
fi
# GitHub API 包装：成功输出 body；失败给出可操作的原因（限流 / 404 / 网络）
api() {
  local url="$1" tmp code
  tmp="$(mktemp)"
  code="$(curl -sSL --retry 3 --retry-delay 2 "${API_HEADERS[@]}" -o "$tmp" -w '%{http_code}' "$url" || echo 000)"
  if [ "$code" != "200" ]; then
    rm -f -- "$tmp"
    case "$code" in
      403) warn "GitHub API 403：多半是未认证限流（60 次/小时）。设置 token 后重试：GITHUB_TOKEN=<token> $SELF_NAME" ;;
      404) warn "GitHub API 404：$REPO 或 tag 不存在；私有仓库需要 GITHUB_TOKEN" ;;
      000) warn "连不上 api.github.com：检查网络或代理（HTTPS_PROXY）" ;;
      *) warn "GitHub API 返回 HTTP $code" ;;
    esac
    return 1
  fi
  cat -- "$tmp"
  rm -f -- "$tmp"
}

# API 限流/不可用时的兜底：直接读 GitHub 的 HTML
# `releases/latest` 会 302 到 `releases/tag/<tag>`；资产列表在 `releases/expanded_assets/<tag>`
resolve_by_html() {
  local tag_page tag html url
  if [ -n "$TAG" ]; then
    tag="$TAG"
  else
    tag_page="$(curl -sSL -o /dev/null -w '%{url_effective}' "https://github.com/$REPO/releases/latest")" || return 1
    tag="${tag_page##*/}"
    case "$tag" in ""|latest|releases) return 1 ;; esac
  fi
  html="$(curl -sSL "https://github.com/$REPO/releases/expanded_assets/$tag")" || return 1
  url="$(printf '%s' "$html" | grep -o 'href="[^"]*'"$ASSET_GLOB"'[^"]*\.zip"' | head -n1 | sed 's/^href="//; s/"$//')"
  [ -n "$url" ] || return 1
  case "$url" in http*) ;; *) url="https://github.com$url" ;; esac
  printf '%s' "$url"
}

# ---- 1. 解析 Release 资产 ----
if [ -n "$ASSET_URL" ]; then
  log "使用指定下载地址"
elif [ -n "$TAG" ]; then
  log "查询 Release：$TAG"
  if body="$(api "https://api.github.com/repos/$REPO/releases/tags/$TAG")"; then
    ASSET_URL="$(printf '%s' "$body" | grep -o "\"browser_download_url\": *\"[^\"]*${ASSET_GLOB}[^\"]*\.zip\"" | head -n1 | sed 's/.*"\(http[^"]*\)"/\1/')"
  else
    log "改走 HTML 页面解析"
    ASSET_URL="$(resolve_by_html || true)"
  fi
  [ -n "$ASSET_URL" ] || die "Release $TAG 里没有 ${ASSET_GLOB}*.zip 资产"
else
  log "查询最新 Release（$REPO）"
  # 最近的 Release 可能是 Windows 安装包那条，这里按时间倒序找第一个带 Web 包的
  if body="$(api "https://api.github.com/repos/$REPO/releases?per_page=20")"; then
    ASSET_URL="$(printf '%s' "$body" | grep -o "\"browser_download_url\": *\"[^\"]*${ASSET_GLOB}[^\"]*\.zip\"" | head -n1 | sed 's/.*"\(http[^"]*\)"/\1/')"
  else
    log "改走 HTML 页面解析"
    ASSET_URL="$(resolve_by_html || true)"
  fi
  [ -n "$ASSET_URL" ] || die "找不到 ${ASSET_GLOB}*.zip：最近没有发布过 Web 包，或需要 GITHUB_TOKEN"
fi

# 从文件名解析版本与打包时间：NGA-Next-Web-<version>-<yyyyMMddHHmm>.zip
ASSET_NAME="$(basename "$ASSET_URL")"
VERSION="$(printf '%s' "$ASSET_NAME" | sed -n "s/^${ASSET_GLOB}\(.*\)-[0-9]\{12\}\.zip$/\1/p")"
[ -n "$VERSION" ] || VERSION="unknown"
BUILD_TS="$(printf '%s' "$ASSET_NAME" | sed -n 's/.*-\([0-9]\{12\}\)\.zip$/\1/p')"

log "版本：$VERSION${BUILD_TS:+（打包于 $BUILD_TS）}"
log "资产：$ASSET_NAME"
log "目标：$TARGET_DIR"

if [ "$DRY_RUN" -eq 1 ]; then
  log "dry-run：下载地址 $ASSET_URL"
  exit 0
fi

# ---- 2. 下载并解压到临时目录 ----
WORK="$(mktemp -d "${TMPDIR:-/tmp}/nga-next-deploy.XXXXXX")"
KEEP_WORK=0
cleanup() { [ "$KEEP_WORK" -eq 1 ] || rm -rf -- "$WORK"; }
trap cleanup EXIT

log "下载中…"
curl -fL --retry 3 --retry-delay 2 --connect-timeout 15 -o "$WORK/site.zip" "$ASSET_URL" \
  || die "下载失败：$ASSET_URL"

[ -s "$WORK/site.zip" ] || die "下载到的文件为空"
unzip -tqq "$WORK/site.zip" >/dev/null || die "压缩包损坏（unzip -t 未通过）"

mkdir -p "$WORK/site"
unzip -qq -o "$WORK/site.zip" -d "$WORK/site" || die "解压失败"
[ -f "$WORK/site/index.html" ] || die "压缩包里没有 index.html，不是预期的 Web 包"

NEW_COUNT="$(find "$WORK/site" -type f | wc -l | tr -d ' ')"
log "解压完成：$NEW_COUNT 个文件"

# ---- 3. 备份（可选）----
if [ "$BACKUP" -eq 1 ]; then
  BK="${TMPDIR:-/tmp}/nga-next-deploy-backup-$(date +%Y%m%d%H%M%S)"
  mkdir -p "$BK"
  shopt -s dotglob nullglob
  for p in "$TARGET_DIR"/*; do
    [ "$(basename -- "$p")" = "$SELF_NAME" ] && continue
    [ "$(basename -- "$p")" = ".deploy-backup" ] && continue
    cp -a -- "$p" "$BK"/
  done
  shopt -u dotglob nullglob
  log "旧文件已备份：$BK"
fi

# ---- 4. 清空站点目录（保留脚本自身）----
log "清空已部署文件…"
shopt -s dotglob nullglob
removed=0
for p in "$TARGET_DIR"/*; do
  base="$(basename -- "$p")"
  case "$base" in
    "$SELF_NAME"|.deploy-backup) continue ;;
  esac
  rm -rf -- "$p"
  removed=$((removed + 1))
done
shopt -u dotglob nullglob
log "已删除 $removed 项"

# ---- 5. 落地新文件并修正权限 ----
shopt -s dotglob nullglob
mv -- "$WORK/site"/* "$TARGET_DIR"/
shopt -u dotglob nullglob

find "$TARGET_DIR" -type d -exec chmod 755 {} + 2>/dev/null || true
find "$TARGET_DIR" -type f -exec chmod 644 {} + 2>/dev/null || true
# 脚本自身保持可执行
chmod 755 "$TARGET_DIR/$SELF_NAME" 2>/dev/null || true

[ -f "$TARGET_DIR/index.html" ] || die "落地后 index.html 缺失，请检查目录权限"

log "完成：$VERSION（$NEW_COUNT 个文件）→ $TARGET_DIR"
