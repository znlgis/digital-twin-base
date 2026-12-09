#!/usr/bin/env bash
# ============================================================================
# GeoLibre 派生镜像构建脚本（L2）
#
#   ./build.sh            完整构建：下载 → 校验 → 解包 → 构建插件 → 构建镜像
#   ./build.sh --inject-only   仅重建插件并重打镜像（改插件后使用）
#   ./build.sh --download-only  仅下载并校验源码包
#
# 依赖：curl、tar、sha256sum、docker、node 22、pnpm
# ============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
CACHE_DIR="$SCRIPT_DIR/build-cache"
OUTPUT_DIR="$SCRIPT_DIR/output"
SRC_DIR="$CACHE_DIR/geolibre-src"
PLUGIN_CACHE="$CACHE_DIR/plugins"

MODE="${1:-all}"

# ---------------------------------------------------------------- 读取版本锁定
read_version() {
    local key="$1"
    grep -E "^${key}=" "$SCRIPT_DIR/VERSION" | head -1 | cut -d= -f2-
}
TAG="$(read_version TAG)"
SOURCE_URL="$(read_version SOURCE_URL)"
SOURCE_SHA256="$(read_version SOURCE_SHA256)"
IMAGE_TAG="$(read_version IMAGE_TAG)"

log() { printf '\n[%s] %s\n' "$(date '+%H:%M:%S')" "$*"; }

# ---------------------------------------------------------------- 1) 下载与校验
download_source() {
    mkdir -p "$CACHE_DIR"
    local tarball="$CACHE_DIR/geolibre-${TAG}.tar.gz"
    if [[ -f "$tarball" ]]; then
        log "源码包已存在，跳过下载：$tarball"
    else
        log "下载 GeoLibre 源码包：$TAG"
        curl -fsSL --retry 3 -o "$tarball" "$SOURCE_URL"
    fi

    local actual
    actual="$(sha256sum "$tarball" | cut -d' ' -f1)"
    if [[ "$SOURCE_SHA256" == "待首次下载后回填" ]]; then
        echo ""
        echo "!! 首次构建：请把下面这行回填到 VERSION 的 SOURCE_SHA256 字段，然后重跑本脚本"
        echo "   SOURCE_SHA256=$actual"
        echo ""
        exit 2
    fi
    if [[ "$actual" != "$SOURCE_SHA256" ]]; then
        echo "!! sha256 校验失败：期望 $SOURCE_SHA256，实际 $actual" >&2
        exit 1
    fi
    log "sha256 校验通过"

    if [[ ! -d "$SRC_DIR" ]]; then
        log "解包到 $SRC_DIR"
        rm -rf "$SRC_DIR.partial"
        mkdir -p "$SRC_DIR.partial"
        tar -xzf "$tarball" -C "$SRC_DIR.partial" --strip-components=1
        mv "$SRC_DIR.partial" "$SRC_DIR"
    else
        log "源码目录已存在，跳过解包"
    fi
}

# ---------------------------------------------------------------- 2) 构建插件
build_plugins() {
    log "构建外部插件（geolibre-plugins）"
    pushd "$ROOT_DIR/geolibre-plugins" >/dev/null
    pnpm install --frozen-lockfile
    pnpm build:all
    popd >/dev/null

    rm -rf "$PLUGIN_CACHE"
    mkdir -p "$PLUGIN_CACHE"
    # 每个插件一个目录：plugin.json + dist/index.js + dist/style.css
    find "$ROOT_DIR/geolibre-plugins/packages" -maxdepth 2 -name 'plugin.json' -print0 \
        | while IFS= read -r -d '' manifest; do
            local pkg_dir
            pkg_dir="$(dirname "$manifest")"
            local plugin_id
            plugin_id="$(basename "$pkg_dir")"
            mkdir -p "$PLUGIN_CACHE/$plugin_id"
            cp "$manifest" "$PLUGIN_CACHE/$plugin_id/"
            cp -r "$pkg_dir/dist" "$PLUGIN_CACHE/$plugin_id/"
            log "  收集插件：$plugin_id"
        done
}

# ---------------------------------------------------------------- 3) 构建镜像
build_image() {
    log "构建派生镜像：$IMAGE_TAG"
    cd "$SCRIPT_DIR"
    docker build \
        --build-arg "GEOLIBRE_APP_BASE=/" \
        -t "$IMAGE_TAG" \
        -f Dockerfile .
    mkdir -p "$OUTPUT_DIR"
    docker save "$IMAGE_TAG" -o "$OUTPUT_DIR/${IMAGE_TAG//:/-}.tar"
    log "已导出：$OUTPUT_DIR/${IMAGE_TAG//:/-}.tar"
}

# ---------------------------------------------------------------- 主流程
case "$MODE" in
    --download-only)
        download_source
        ;;
    --inject-only)
        [[ -d "$SRC_DIR" ]] || { echo "!! 先执行一次完整构建" >&2; exit 1; }
        build_plugins
        build_image
        ;;
    *)
        download_source
        build_plugins
        build_image
        ;;
esac

log "完成"
