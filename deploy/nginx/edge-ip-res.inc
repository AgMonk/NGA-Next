# =============================================================================
# img4.nga.cn 静态边沿（表情 / 勋章 / 版面静态）
#
# 被 upstreams.bypass.conf 的 nga_res include。
#
# 选用依据（2026-12-11 实测）：11 个节点对 Host=img4.nga.cn + 大写 SNI（IMG4.NGA.CN）
# 的 /ngabbs/post/smile/pt42.png 全部返回 200 image/png。
# 本清单是 edge-ip-img.inc 的**超集**（多 4 个只服务 img4 的节点），两池不可互换。
# =============================================================================

# 171.108.209.0/24
server 171.108.209.18:443  max_fails=2 fail_timeout=20s;
server 171.108.209.45:443  max_fails=2 fail_timeout=20s;
server 171.108.209.80:443  max_fails=2 fail_timeout=20s;
server 171.108.209.133:443 max_fails=2 fail_timeout=20s;

# 171.108.213.0/24
server 171.108.213.42:443  max_fails=2 fail_timeout=20s;
server 171.108.213.92:443  max_fails=2 fail_timeout=20s;

# 171.108.214.0/24
server 171.108.214.15:443  max_fails=2 fail_timeout=20s;
server 171.108.214.24:443  max_fails=2 fail_timeout=20s;
server 171.108.214.56:443  max_fails=2 fail_timeout=20s;
server 171.108.214.190:443 max_fails=2 fail_timeout=20s;
server 171.108.214.225:443 max_fails=2 fail_timeout=20s;
