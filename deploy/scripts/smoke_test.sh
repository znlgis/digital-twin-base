#!/bin/bash
# ============================================================================
# 冒烟验证（WBS-P408 / §11.6 第 4 步）：五项业务 + 门户三项
#
# §11.6：「冒烟验证的五项是登录、底图加载、SHP 上图、三维加载、标准出图，
# 任一项失败停止上线。」
#
# 【关键设计】不只判断 HTTP 状态码，还要验证响应内容。
# 原因：RuoYi 的 Spring Boot 对未知路径也返回 200（前端路由兜底），
# 只判状态码会把"打到了错误的服务"误判为通过——这在实测中踩到过。
#
# 用法：./smoke_test.sh
# 门户三项（管理端与用户门户拆分后新增）：门户首页、门户接口匿名拦截、管理端接口不回归。
# 门户首页同样只能判内容：/portal 未部署时会被 location / 的 SPA 兜底成 200 + 管理端 HTML。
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
echo "冒烟验证（五项业务 + 门户三项）  目标：$BASE_URL"
echo "============================================================"

# ------------------------------------------------------------------ 1 登录
echo ""
echo "1/8 登录"
# 应用在 Nginx 下挂在 /api/（proxy_pass 带尾斜杠会剥掉 /api 前缀），
# 所以后端 /login 的对外路径是 /api/login；直连 /login 会被管理端静态站兜底成 index.html。
# /login 保留为兜底：个别绕过 Nginx 直连应用的评估环境仍走根路径。
TOKEN=""
LOGIN_ERR=""
login_post() {
    curl -s --max-time 15 -X POST "$1" \
        -H "Content-Type: application/json" \
        -d "{\"username\":\"$ADMIN_USER\",\"password\":\"$ADMIN_PASS\"}" 2>/dev/null || true
}
for login_url in "$BASE_URL/api/login" "$BASE_URL/login"; do
    LOGIN=$(login_post "$login_url")
    if echo "$LOGIN" | grep -q '"token"'; then
        TOKEN=$(echo "$LOGIN" | sed -n 's/.*"token"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p')
        ok "登录成功（$login_url），已获取 token"
        break
    fi
    if echo "$LOGIN" | grep -q "验证码"; then
        LOGIN_ERR="登录需要验证码，无法自动验证（请手工登录确认）"
        break
    fi
    LOGIN_ERR="登录失败（$login_url）：$(echo "$LOGIN" | head -c 120)"
done
[ -n "$TOKEN" ] || bad "${LOGIN_ERR:-登录响应里没有 token}"

# ------------------------------------------------------------------ 2 底图加载
echo ""
echo "2/8 底图加载（地图应用）"
expect_contains "地图应用 /geo/ 返回真实页面" "html" "$BASE_URL/geo/"

# ------------------------------------------------------------------ 3 SHP 上图（应用健康）
echo ""
echo "3/8 SHP 上图（应用与 GIS 模块健康）"
expect_contains "GIS 健康检查返回正常" "slave_ok" "$BASE_URL/api/gis/health"

# ------------------------------------------------------------------ 4 三维加载
echo ""
echo "4/8 三维加载（瓦片与 3D Tiles）"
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
echo "5/8 标准出图（管理端宿主页与入口）"
expect_contains "宿主页返回前端 index.html" "<html" "$BASE_URL/"
expect_contains "Nginx 入口健康" "ok" "$BASE_URL/health"

# ------------------------------------------------------------------ 6 门户首页
echo ""
echo "6/8 门户首页（/portal/）"
# 门户壳的特征标记是 id="app" 挂载点。这里必须判内容：
# /portal 未部署时会被 location / 的 SPA 兜底成 200 + 管理端 index.html，
# 只看状态码会把「门户没上线」误判为通过。
CODE=$(http_code "$BASE_URL/portal/")
BODY=$(http_body "$BASE_URL/portal/")
if [ "$CODE" != "200" ]; then
    bad "门户首页返回 HTTP $CODE"
elif echo "$BODY" | grep -q 'id="app"'; then
    ok "门户首页返回 200 且含 id=\"app\" 挂载点"
elif echo "$BODY" | grep -qi "<html"; then
    bad "门户首页是 HTML 但不是门户壳（疑似被管理端兜底页接管）"
else
    bad "门户首页响应未含 id=\"app\""
fi

# ------------------------------------------------------------------ 7 门户接口匿名拦截
echo ""
echo "7/8 门户接口匿名拦截（未登录不得读图层）"
# 门户只做展示与检索，不能为了省事放开匿名读接口。
CODE=$(http_code "$BASE_URL/api/gis/layer/page")
if [ "$CODE" = "401" ]; then
    ok "未登录访问 /api/gis/layer/page 返回 401（门户未开匿名口子）"
else
    bad "未登录访问 /api/gis/layer/page 返回 $CODE，期望 401"
fi

# ------------------------------------------------------------------ 8 管理端接口不回归
echo ""
echo "8/8 管理端接口不回归（登录后仍可读目录树）"
if [ -z "$TOKEN" ]; then
    bad "缺少登录 token，无法验证 /api/gis/catalog/tree"
else
    expect_contains "登录后 /api/gis/catalog/tree 返回 code:200" '"code":200' \
        "$BASE_URL/api/gis/catalog/tree" -H "Authorization: Bearer $TOKEN"
fi

# ------------------------------------------------------------------ 汇总
echo ""
echo "============================================================"
echo "结果：通过 $PASS 项，失败 $FAIL 项（业务五项 + 门户三项）"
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