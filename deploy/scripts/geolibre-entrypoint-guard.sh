#!/bin/sh
# ============================================================================
# GeoLibre 启动前置校验（WBS-P408 / 地图应用嵌入白名单）
#
# 为什么需要这个脚本：
#   宿主页 iframe 嵌入 GeoLibre 时，origin 必须在 GeoLibre 的
#   sharing.embedOrigins 白名单里，否则握手被拒 —— 表现为
#   "Timed out waiting for GeoLibre"，地图区域空白且没有明确报错。
#
#   官方 entrypoint 对"格式非法"的 origin 会拒绝启动，
#   但对"格式合法但填错"的值（例如忘了改占位域名）无能为力。
#   这里补上后一类校验，把静默故障变成启动失败。
#
# 校验通过后 exec 官方 entrypoint，不改变原有启动行为。
# ============================================================================
set -e

ORIGINS="${GEOLIBRE_EMBED_ORIGINS:-}"

if [ -z "$ORIGINS" ]; then
    echo "ERROR: 未设置 GEOLIBRE_EMBED_ORIGINS。" >&2
    echo "       这是宿主页的访问源，缺失时地图 iframe 会静默失败。" >&2
    echo "       示例：GEOLIBRE_EMBED_ORIGINS=https://gis.example.gov.cn" >&2
    exit 1
fi

# 占位值检测：模板里的 CHANGE_ME 没替换就启动，说明部署步骤漏了
case "$ORIGINS" in
  *CHANGE_ME*|*change_me*|*example.com*)
    echo "ERROR: GEOLIBRE_EMBED_ORIGINS 仍是占位值：$ORIGINS" >&2
    echo "       请改成宿主页真实访问地址后再启动。" >&2
    exit 1
    ;;
esac

# 逐项校验格式：必须是 http(s)://host[:port]，不能带路径
OLD_IFS="$IFS"
IFS=','
for origin in $ORIGINS; do
    # 去掉可能的前后空格
    origin=$(echo "$origin" | sed 's/^[[:space:]]*//; s/[[:space:]]*$//')
    [ -z "$origin" ] && continue
    case "$origin" in
      http://*|https://*) ;;
      *)
        echo "ERROR: GEOLIBRE_EMBED_ORIGINS 中的 '$origin' 缺少 http:// 或 https:// 前缀。" >&2
        exit 1
        ;;
    esac
    # 不允许带路径（postMessage 的 origin 不含路径）
    case "$origin" in
      */[! ]*|*/*)
        # 协议后的第一个 / 之后还有内容，说明带了路径
        rest=${origin#*://}
        case "$rest" in
          */*)
            echo "ERROR: GEOLIBRE_EMBED_ORIGINS 中的 '$origin' 带了路径。" >&2
            echo "       只写 origin（协议+域名+端口），例如 https://gis.example.gov.cn" >&2
            exit 1
            ;;
        esac
        ;;
    esac
done
IFS="$OLD_IFS"

echo "Embed origins 校验通过：$ORIGINS"

# 转交官方 entrypoint，保持原有启动逻辑（策略注入、sidecar、nginx）
exec /usr/local/bin/entrypoint.sh
