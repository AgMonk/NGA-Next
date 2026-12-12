# =============================================================================
# wswebcdn 边沿 IP 清单（web 家族共用：站点内容 bbs 与上传接口 img8）
#
# 被 upstreams.bypass.conf 的 nga_web / nga_upload 同时 include，避免两处漂移。
#
# 选用依据（2026-12-11 实测，判据见 README「IP 池维护」与「域名等效性」）：
#   - 每个 IP 都以大写 SNI 握手成功，且 Host=bbs.nga.cn 时 /index.php 返回 200；
#   - 同一批 IP 对 Host=img8.nga.cn 的 /attach.php 同样返回 200；
#   - 同一 Host+path 在各 IP 上返回的正文一致（除广告/随机位导致的等长差异）。
# 每行都是 server 指令，可直接在 upstream 块内 include。
# =============================================================================

# 122.228.26.0/24（华东）
server 122.228.26.16:443   max_fails=2 fail_timeout=20s;
server 122.228.26.45:443   max_fails=2 fail_timeout=20s;
server 122.228.26.54:443   max_fails=2 fail_timeout=20s;
server 122.228.26.85:443   max_fails=2 fail_timeout=20s;
server 122.228.26.104:443  max_fails=2 fail_timeout=20s;
server 122.228.26.131:443  max_fails=2 fail_timeout=20s;
server 122.228.26.173:443  max_fails=2 fail_timeout=20s;
server 122.228.26.202:443  max_fails=2 fail_timeout=20s;

# 49.79.232.0/24
server 49.79.232.3:443     max_fails=2 fail_timeout=20s;
server 49.79.232.87:443    max_fails=2 fail_timeout=20s;
server 49.79.232.197:443   max_fails=2 fail_timeout=20s;
server 49.79.232.249:443   max_fails=2 fail_timeout=20s;

# 124.225.186.221（www.ngabbs.com 节点；实测承载 bbs.nga.cn 与 img8.nga.cn 均正常，
#   但 app.nga.cn 在该节点超时——它本来也不接入本池）
server 124.225.186.221:443 max_fails=2 fail_timeout=20s;