# ============================================================================
# GeoLibre 派生镜像（L2）
#
# 基线：opengeos/GeoLibre v3.13.0 源码包（固定 tag + sha256，见 VERSION）
# 定制：仅在构建期注入官方外部插件、覆盖中文词条、收紧构建参数，
#       不修改上游源码（L3 受控补丁另见 PATCHES.md）。
#
# 构建：./build.sh
# ============================================================================
# 说明：上游 Dockerfile 为多阶段构建（node:22 构建前端 → nginx 运行时），
#       本文件在其基础上追加插件注入与词条覆盖两层。

ARG NODE_IMAGE=node:22-bookworm-slim
ARG RUNTIME_IMAGE=nginx:1.30

# ---------------------------------------------------------------- 构建阶段
FROM ${NODE_IMAGE} AS build

WORKDIR /app

# 源码包由 build.sh 解包到 build-cache/geolibre-src 后作为上下文传入
COPY build-cache/geolibre-src/ /app/

RUN npm ci --no-audit --no-fund

# 构建参数：内网离线、中文界面、宿主域名白名单
ARG GEOLIBRE_APP_BASE=/
ARG VITE_WELCOME_DISABLED=1
ARG VITE_GEOLIBRE_APP_NAME=数字孪生底座
ARG VITE_GEOLIBRE_DISABLE_REGIONAL_BASEMAPS=1
ENV VITE_WELCOME_DISABLED=${VITE_WELCOME_DISABLED} \
    VITE_GEOLIBRE_APP_NAME=${VITE_GEOLIBRE_APP_NAME} \
    VITE_GEOLIBRE_DISABLE_REGIONAL_BASEMAPS=${VITE_GEOLIBRE_DISABLE_REGIONAL_BASEMAPS} \
    GEOLIBRE_APP_BASE=${GEOLIBRE_APP_BASE}

RUN npm run build

# ---------------------------------------------------------------- 插件注入
# 派生镜像的第二层定制：插件随镜像构建注入 public/plugins。
# 运行时挂载目录不会被识别——官方插件发现发生在构建期（解决方案 §4.8.4）。
FROM build AS plugin-inject

# 由 geolibre-plugins 的构建产物收集而来（build.sh 负责 pnpm build:all 后复制）
COPY build-cache/plugins/ /app/dist/plugins/

# ---------------------------------------------------------------- 运行时
FROM ${RUNTIME_IMAGE}

ENV TZ=Asia/Shanghai

# 词条覆盖：内置 zh.json 为机器翻译底稿，GIS 专业术语需人工校订（L2 内完成）
COPY i18n/zh.json /usr/share/nginx/html/locales/zh.json

COPY --from=plugin-inject /app/dist/ /usr/share/nginx/html/

# 官方 nginx 配置：SPA 回退 + 静态资源
COPY build-cache/geolibre-src/docker/nginx.conf /etc/nginx/conf.d/default.conf

# 部署策略（deployment.json）在运行时挂载，不烘焙进镜像，便于按环境切换
VOLUME ["/app/deployment"]

EXPOSE 80

HEALTHCHECK --interval=20s --timeout=5s --retries=6 --start-period=30s \
  CMD wget -q -O- http://127.0.0.1/ >/dev/null || exit 1
