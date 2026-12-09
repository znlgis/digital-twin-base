#!/bin/bash
# ============================================================================
# 五项冒烟验证（WBS-P408 / §11.6 第 4 步）
#
# §11.6：「冒烟验证的五项是登录、底图加载、SHP 上图、三维加载、标准出图，
# 任一项失败停止上线。」
#
# 【关键设计】不只判断 HTTP 状态码，还要验证响应内容。
# 原因：RuoYi 的 Spring Boot 对未知路径也返回 200（前端路由兜底），
# 只判状态码会把"打到了错误的服务"误判为通过——这在实测中踩到过。
#
# 用法：./smoke_test.sh
# 环境变量：BASE_URL（默认 http://127.0.0.1）、ADMIN_USER、ADMIN_PASS
# ============================================================================
set -uo pipefail

BASE_URL="${BASE_URL:-http://127.0.0.1}"
ADMIN_USER="${ADMIN_USER:-admin}"
ADMIN_PASS="${ADMIN_PASS:-admin123}"

PASS=0
FAIL=0
FAILED_ITEMS=()

ok()  { echo "  [通过] $*"; PASS=$((PASS + 1)); }
bad() { echo "  [失败] $*"; FAIL=$((FAIL + 1)); FAILED_ITEMS+=("$*"); }

# HTTP 状态码
http_code() {
    curl -s -o /dev/null -w "%{http_code}" --max-time 15 "$@" 2>/dev/null || echo "000"
}

# 响应体（截断到 2KB）
http_body() {
    curl -s --max-time 15 "$@" 2>/dev/null | head -c 2048 || true
}

# 验证响应包含期望子串（而非只看状态码）
#
# 用法：expect_contains "描述" "期望子串" <curl 参数...>
expect_contains() {
    local desc="$1"; shift
    local needle="$1"; shift
    local body
    body=$(http_body "$@")
    local flat
    flat=$(echo "$body" | tr -d "\n" | head -c 80)
    if echo "$body" | grep -qi -- "$needle"; then
        ok "$desc"
    else
        bad "$desc（响应未含 $needle，实际：$flat）"
    fi
}

echo "============================================================"
echo "五项冒烟验证  目标：$BASE_URL"
echo "============================================================"

# ------------------------------------------------------------------ 1 登录
echo ""
echo "1/5 登录"
LOGIN=$(curl -s --max-time 15 -X POST "$BASE_URL/login" \
    -H "Content-Type: application/json" \
    -d "{\"username\":\"$ADMIN_USER\",\"password\":\"$ADMIN_PASS\"}" 2>/dev/null || true)
if echo "$LOGIN" | grep -q "token"; then
    ok "登录成功，已获取 token"
elif echo "$LOGIN" | grep -q "验证码"; then
    bad "登录需要验证码，无法自动验证（请手工登录确认）"
else
    bad "登录失败：$(echo "$LOGIN" | head -c 120)"
fi

# ------------------------------------------------------------------ 2 底图加载
echo ""
echo "2/5 底图加载（地图应用）"
expect_contains "地图应用 /geo/ 返回真实页面" "html" "$BASE_URL/geo/"

# ------------------------------------------------------------------ 3 SHP 上图（应用健康）
echo ""
echo "3/5 SHP 上图（应用与 GIS 模块健康）"
expect_contains "GIS 健康检查返回正常" "slave_ok" "$BASE_URL/api/gis/health"

# ------------------------------------------------------------------ 4 三维加载
echo ""
echo "4/5 三维加载（瓦片与 3D Tiles）"
expect_contains "瓦片服务返回 JSON" "{" "$BASE_URL/tilejson/"

# 3D Tiles 目录：Nginx alias 对目录列表可能 403/404（正常），
# 但绝不能返回 HTML——那说明路由被应用兜底页接管了。
CODE=$(http_code "$BASE_URL/3dtiles/")
BODY=$(http_body "$BASE_URL/3dtiles/")
if echo "$BODY" | grep -qi "html"; then
    bad "3D Tiles 目录被应用兜底页接管（路由未指向 Nginx）"
elif [ "$CODE" = "200" ] || [ "$CODE" = "403" ] || [ "$CODE" = "404" ]; then
    ok "3D Tiles 目录可达（HTTP $CODE）"
else
    bad "3D Tiles 目录返回 $CODE"
fi

# ------------------------------------------------------------------ 5 标准出图
echo ""
echo "5/5 标准出图（宿主页与入口）"
expect_contains "宿主页返回前端 index.html" "<html" "$BASE_URL/"
expect_contains "Nginx 入口健康" "ok" "$BASE_URL/health"

# ------------------------------------------------------------------ 汇总
echo ""
echo "============================================================"
echo "结果：通过 $PASS 项，失败 $FAIL 项"
if [ "$FAIL" -gt 0 ]; then
    echo "------------------------------------------------------------"
    echo "失败项："
    for item in "${FAILED_ITEMS[@]}"; do echo "  - $item"; done
    echo ""
    echo "按 §11.6 要求：任一项失败停止上线。"
    echo "============================================================"
    exit 1
fi
echo "全部通过，可以上线。"
echo "============================================================"
exit 0