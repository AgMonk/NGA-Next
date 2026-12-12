# =============================================================================
# img.nga.cn 内容边沿（附件 / 头像）
#
# 被 upstreams.bypass.conf 的 nga_attach include。
#
# 选用依据（2026-12-11 实测）：
#   - Host=img.nga.cn + 大写 SNI（IMG.NGA.CN）请求真实附件路径，老文件
#     （mon_202608/17/…jpg）与新文件（mon_202612/11/…jpeg）都返回 200；
#   - 逐节点重复请求稳定 200，不是偶发缓存命中。
#
# 本清单是 edge-ip-res.inc 的**子集**：171.108.209.45 / .80、171.108.214.15 / .24
# 这四个节点只服务 img4（表情/静态），对 img.nga.cn 的任意路径（含存在的老文件）
# 一律返回 NGA 的 404 页（1698B），**不可**放进本池——放进来就会随机 404。
# =============================================================================

# 171.108.209.0/24
server 171.108.209.18:443  max_fails=2 fail_timeout=20s;
server 171.108.209.133:443 max_fails=2 fail_timeout=20s;

# 171.108.213.0/24
server 171.108.213.42:443  max_fails=2 fail_timeout=20s;
server 171.108.213.92:443  max_fails=2 fail_timeout=20s;

# 171.108.214.0/24
server 171.108.214.56:443  max_fails=2 fail_timeout=20s;
server 171.108.214.190:443 max_fails=2 fail_timeout=20s;
server 171.108.214.225:443 max_fails=2 fail_timeout=20s;
