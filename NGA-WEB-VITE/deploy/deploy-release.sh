#!/usr/bin/env bash
#
# NGA-Next Web 静态站点：Linux 一键更新到最新 web-* Release
#
# 用法（脚本放在站点根目录，即与 index.html 同级）：
#   ./deploy-release.sh                 # 清空当前目录，解压最新 web-* Release
#   ./deploy-release.sh --backup        # 更新前把旧文件备份到 /tmp
#   ./deploy-release.sh --dry-run       # 只解析版本与下载地址，不改动任何文件
#   ./deploy-release.sh --tag 0.1.2     # 指定版本（也接受完整 tag：web-0.1.2）
#   ./deploy-release.sh --no-proxy      # 不走 gh-proxy，直连 GitHub
#   sudo ./deploy-release.sh            # 目录属主是 www-data 等时用
#
# 依赖：curl、unzip（Debian/Ubuntu: apt-get install -y curl unzip）
# 可选环境变量：
#   GITHUB_PROXY   加速前缀，默认 https://v4.gh-proxy.org/（置空 = 直连）
#   GITHUB_TOKEN   私有仓库必须填；匿名 API 仅 60 次/小时
#   TARGET_DIR     覆盖目标目录（默认脚本所在目录）
#
# 行为（与 deploy-auto.ps1 一致）：
#   1. 只认 tag 形如 `web-*` 的 Release，取其 `NGA-Next-Web-*.zip`（dist 根层，
#      解压后 index.html 直接落在站点根目录）；
#   2. 查询与下载都先走代理前缀，失败自动回退直连；API 不可用时退回
#      releases.atom + expanded_assets 的 HTML 解析；
#   3. 先把 zip 下载并解压到临时目录、校验 index.html，再清空站点目录——
#      下载失败时站点不会被清成空白；
#   4. 清空时保留脚本自身，其余（含隐藏文件）全部删除；
#   5. 目录权限统一 755、文件 644，避免 nginx 403。

set -Eeuo pipefail

REPO="${REPO:-AgMonk/NGA-Next}"
ASSET_GLOB='NGA-Next-Web-'
TAG_PREFIX='web-'
DEFAULT_PROXY='https://v4.gh-proxy.org/'
SELF_NAME="$(basename "$0")"
TARGET_DIR="${TARGET_DIR:-$(cd -- "$(dirname -- "$0")" && pwd)}"

BACKUP=0
DRY_RUN=0
FORCE=0
TAG=""
ASSET_URL=""
GH_PROXY="${GITHUB_PROXY-$DEFAULT_PROXY}"

log() { printf '\033[1;34m[deploy]\033[0m %s\n' "$*"; }
warn() { printf '\033[1;33m[warn]\033[0m %s\n' "$*" >&2; }
die() { printf '\033[1;31m[error]\033[0m %s\n' "$*" >&2; exit 1; }

usage() {
  sed -n '2,27p' "$0" | sed 's/^# \{0,1\}//'
  exit 0
}

while [ $# -gt 0 ]; do
  case "$1" in
    --backup) BACKUP=1 ;;
    --dry-run) DRY_RUN=1 ;;
    --force) FORCE=1 ;;
    --no-proxy) GH_PROXY='' ;;
    --proxy) shift; GH_PROXY="${1:-}"; [ -n "$GH_PROXY" ] || die "--proxy 需要一个值（要直连请用 --no-proxy）" ;;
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
command -v awk >/dev/null || die "缺少 awk"

[ -d "$TARGET_DIR" ] || die "目标目录不存在：$TARGET_DIR"
if [ ! -f "$TARGET_DIR/index.html" ] && [ "$FORCE" -ne 1 ]; then
  die "$TARGET_DIR 下没有 index.html，不像是站点根目录（确认无误可加 --force）"
fi

# 统一成 web-1.2.3 形式：--tag 允许只写版本号
case "$TAG" in
  ''|"$TAG_PREFIX"*) ;;
  *) TAG="${TAG_PREFIX}${TAG}" ;;
esac

# ---- 代理与请求 ----
proxy_url() {
  local url="$1" prefix="$GH_PROXY"
  [ -n "$prefix" ] || { printf '%s' "$url"; return; }
  case "$prefix" in */) ;; *) prefix="$prefix/" ;; esac
  case "$url" in
    "$prefix"*) printf '%s' "$url" ;;
    https://*) printf '%s%s' "$prefix" "$url" ;;
    *) printf '%s' "$url" ;;   # 只代理 https
  esac
}

# 按「代理 → 直连」顺序尝试，成功输出正文
gh_get() {
  local url="$1" cand tmp code err=""
  for cand in "$(proxy_url "$url")" "$url"; do
    tmp="$(mktemp)"
    code="$(curl -sSL --retry 2 --retry-delay 1 --connect-timeout 15 \
      -H 'Accept: application/vnd.github+json' \
      -H 'X-GitHub-Api-Version: 2022-11-28' \
      ${GITHUB_TOKEN:+-H "Authorization: Bearer $GITHUB_TOKEN"} \
      -o "$tmp" -w '%{http_code}' "$cand" 2>/dev/null || echo 000)"
    if [ "$code" = "200" ]; then
      cat -- "$tmp"; rm -f -- "$tmp"; return 0
    fi
    rm -f -- "$tmp"
    err="$err $code"
  done
  warn "请求失败：$url（各地址返回：${err# }）"
  return 1
}

# 下载到指定文件，同样代理优先、直连兜底
gh_download() {
  local url="$1" out="$2" cand
  for cand in "$(proxy_url "$url")" "$url"; do
    : > "$out"
    if curl -fL --retry 2 --retry-delay 1 --connect-timeout 15 -o "$out" "$cand" 2>/dev/null && [ -s "$out" ]; then
      return 0
    fi
  done
  return 1
}

# API 不可用时的兜底：releases.atom 找 web-* tag，再读 expanded_assets 页面
resolve_by_html() {
  local tag="$1" atom html url
  if [ -z "$tag" ]; then
    atom="$(gh_get "https://github.com/$REPO/releases.atom")" || return 1
    tag="$(printf '%s' "$atom" | grep -o "/releases/tag/${TAG_PREFIX}[^\"<]*" | head -n1 | sed 's|.*/||')"
    [ -n "$tag" ] || return 1
  fi
  html="$(gh_get "https://github.com/$REPO/releases/expanded_assets/$tag")" || return 1
  url="$(printf '%s' "$html" | grep -o "href=\"[^\"]*${ASSET_GLOB}[^\"]*\.zip\"" | head -n1 | sed 's/^href="//; s/"$//')"
  [ -n "$url" ] || return 1
  case "$url" in http*) ;; *) url="https://github.com$url" ;; esac
  printf '%s\t%s' "$tag" "$url"
}

# 从 Release JSON（或单个 Release 对象）里取「第一个 web-* tag + 其 Web 包地址」
pick_from_json() {
  awk -v glob="$ASSET_GLOB" '
    match($0, /"tag_name": *"[^"]*"/) {
      t = substr($0, RSTART, RLENGTH); sub(/.*"tag_name": *"/, "", t); sub(/"$/, "", t); tag = t
    }
    tag ~ /^web-/ && /"browser_download_url"/ && index($0, glob) && index($0, ".zip") {
      u = $0; sub(/.*"browser_download_url": *"/, "", u); sub(/".*/, "", u);
      print tag "\t" u; exit
    }
  '
}

# ---- 1. 解析 Release ----
RESOLVED_TAG=""
if [ -n "$ASSET_URL" ]; then
  log "使用指定下载地址"
  RESOLVED_TAG="$TAG"
elif [ -n "$TAG" ]; then
  log "查询 Release：$TAG"
  if body="$(gh_get "https://api.github.com/repos/$REPO/releases/tags/$TAG")" \
     && pick="$(printf '%s' "$body" | pick_from_json)" && [ -n "$pick" ]; then
    ASSET_URL="$(printf '%s' "$pick" | cut -f2)"
  else
    log "改用 HTML 页面解析"
    pick="$(resolve_by_html "$TAG" || true)"
    ASSET_URL="$(printf '%s' "$pick" | cut -f2)"
  fi
  RESOLVED_TAG="$TAG"
  [ -n "$ASSET_URL" ] || die "Release $TAG 里没有 ${ASSET_GLOB}*.zip 资产"
else
  log "查询最新 ${TAG_PREFIX}* Release（$REPO）"
  if body="$(gh_get "https://api.github.com/repos/$REPO/releases?per_page=30")" \
     && pick="$(printf '%s' "$body" | pick_from_json)" && [ -n "$pick" ]; then
    RESOLVED_TAG="$(printf '%s' "$pick" | cut -f1)"
    ASSET_URL="$(printf '%s' "$pick" | cut -f2)"
  else
    log "改用 HTML 页面解析"
    pick="$(resolve_by_html "" || true)"
    RESOLVED_TAG="$(printf '%s' "$pick" | cut -f1)"
    ASSET_URL="$(printf '%s' "$pick" | cut -f2)"
  fi
  [ -n "$ASSET_URL" ] || die "没有找到含 ${ASSET_GLOB}*.zip 的 ${TAG_PREFIX}* Release（可能需要 GITHUB_TOKEN）"
fi

# 从文件名解析版本与打包时间：NGA-Next-Web-<version>-<yyyyMMddHHmm>.zip
ASSET_NAME="$(basename "$ASSET_URL")"
VERSION="${RESOLVED_TAG#"$TAG_PREFIX"}"
[ -n "$VERSION" ] || VERSION="$(printf '%s' "$ASSET_NAME" | sed -n "s/^${ASSET_GLOB}\(.*\)-[0-9]\{12\}\.zip$/\1/p")"
[ -n "$VERSION" ] || VERSION="unknown"
BUILD_TS="$(printf '%s' "$ASSET_NAME" | sed -n 's/.*-\([0-9]\{12\}\)\.zip$/\1/p')"

log "版本：$VERSION${RESOLVED_TAG:+（tag $RESOLVED_TAG）}${BUILD_TS:+（打包于 $BUILD_TS）}"
log "资产：$ASSET_NAME"
log "代理：${GH_PROXY:-直连}"
log "目标：$TARGET_DIR"

if [ "$DRY_RUN" -eq 1 ]; then
  log "dry-run：下载地址 $(proxy_url "$ASSET_URL")"
  exit 0
fi

# ---- 2. 下载并解压到临时目录 ----
WORK="$(mktemp -d "${TMPDIR:-/tmp}/nga-next-deploy.XXXXXX")"
cleanup() { rm -rf -- "$WORK"; }
trap cleanup EXIT

log "下载中…"
gh_download "$ASSET_URL" "$WORK/site.zip" || die "下载失败：$ASSET_URL（可尝试 --no-proxy 或换 --proxy）"

unzip -tqq "$WORK/site.zip" >/dev/null || die "压缩包损坏（unzip -t 未通过）"

mkdir -p "$WORK/site"
unzip -qq -o "$WORK/site.zip" -d "$WORK/site" || die "解压失败"
# 兼容外面多包一层目录的情况
if [ ! -f "$WORK/site/index.html" ]; then
  inner="$(find "$WORK/site" -mindepth 1 -maxdepth 1 -type d | head -n1)"
  if [ -n "$inner" ] && [ -f "$inner/index.html" ]; then
    mv -- "$inner"/* "$WORK/site"/ 2>/dev/null || true
  fi
fi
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
  [ "$(basename -- "$p")" = "$SELF_NAME" ] && continue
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
chmod 755 "$TARGET_DIR/$SELF_NAME" 2>/dev/null || true

[ -f "$TARGET_DIR/index.html" ] || die "落地后 index.html 缺失，请检查目录权限"

log "完成：$VERSION（$NEW_COUNT 个文件）→ $TARGET_DIR"
