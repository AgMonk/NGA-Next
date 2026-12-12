# syntax=docker/dockerfile:1.7
# =============================================================================
# NGA-WEB-VITE 生产镜像
#
# 构建上下文必须是仓库根目录（docker-compose 已配置为 ../..）：
#   docker build -f deploy/docker/Dockerfile -t nga-next-web .
#
# 构建参数：
#   UPSTREAM_MODE=bypass|direct   默认 bypass（阻塞环境 IP 池）
# =============================================================================

ARG NODE_VERSION=22
ARG NGINX_VERSION=1.28-alpine

FROM node:${NODE_VERSION}-alpine AS build
WORKDIR /app

# 先单独复制依赖清单，最大化利用 Docker 层缓存
COPY NGA-WEB-VITE/package.json NGA-WEB-VITE/package-lock.json ./
RUN npm ci --no-audit --no-fund

COPY NGA-WEB-VITE/ ./
RUN npm run build


FROM nginx:${NGINX_VERSION}

ARG UPSTREAM_MODE=bypass

COPY deploy/nginx/nginx.docker.conf.template /etc/nginx/nginx.conf.template
COPY deploy/nginx/server.conf.template          /etc/nginx/server.conf.template
COPY deploy/nginx/upstreams.bypass.conf         /etc/nginx/upstreams.bypass.conf
COPY deploy/nginx/upstreams.direct.conf         /etc/nginx/upstreams.direct.conf
COPY deploy/nginx/edge-ip-web.inc               /etc/nginx/edge-ip-web.inc
COPY deploy/nginx/edge-ip-img.inc               /etc/nginx/edge-ip-img.inc
COPY deploy/nginx/edge-ip-res.inc               /etc/nginx/edge-ip-res.inc

RUN set -eux; \
    test -f "/etc/nginx/upstreams.${UPSTREAM_MODE}.conf"; \
    sed -e "s#__UPSTREAM_INCLUDE__#/etc/nginx/upstreams.${UPSTREAM_MODE}.conf#g" \
        /etc/nginx/nginx.conf.template > /etc/nginx/nginx.conf; \
    sed -e "s#__LISTEN_PORT__#80#g" \
        -e "s#__WEB_ROOT__#/usr/share/nginx/html#g" \
        /etc/nginx/server.conf.template > /etc/nginx/server.conf.inc; \
    rm -f /etc/nginx/nginx.conf.template /etc/nginx/server.conf.template; \
    rm -f /etc/nginx/conf.d/default.conf; \
    nginx -t

COPY --from=build /app/dist/ /usr/share/nginx/html/

EXPOSE 80
