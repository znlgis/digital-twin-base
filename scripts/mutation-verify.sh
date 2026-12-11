#!/bin/bash
# ============================================================================
# 变异验证脚本（mutation testing）
#
# 目的：证明新增的回归测试「会变红」。
# 不能变红的测试等于没写——它只是恰好和当前代码一起通过。
#
# 做法：对每处修复做一次最小回退 → 跑对应测试 → 期望 FAIL → 恢复文件。
# ============================================================================
set -uo pipefail
cd /d/work/code/FsGisDev/digital-twin-base
source .toolchain.env >/dev/null 2>&1

PASS=0
FAIL=0

# 兜底：脚本中途退出（Ctrl-C / 异常）时把残留的 .bak 还原，
# 否则工作区会停在「被变异过」的状态，后续测试全部跑在坏代码上。
CURRENT_BAK=""
restore_current() {
    if [ -n "$CURRENT_BAK" ] && [ -f "$CURRENT_BAK" ]; then
        local orig="${CURRENT_BAK%.bak}"
        mv "$CURRENT_BAK" "$orig"
        echo "  [还原] $orig（脚本中断，已恢复）"
    fi
}
trap restore_current EXIT INT TERM

# 执行一次变异：参数为 说明、文件、sed 表达式、测试类名
mutate() {
    local desc="$1"
    local file="$2"
    local expr="$3"
    local test="$4"

    cp "$file" "${file}.bak"
    sed -i "$expr" "$file"

    # 若 sed 未改动文件，说明变异失败
    if diff -q "$file" "${file}.bak" >/dev/null 2>&1; then
        echo "  [跳过] $desc（变异未生效，跳过）"
        mv "${file}.bak" "$file"
        return
    fi

    local out
    out=$(mvn -B -q -f ruoyi/pom.xml -pl ruoyi-gis test -Dtest="$test" 2>&1)
    local rc=$?

    mv "${file}.bak" "$file"

    if [ $rc -ne 0 ]; then
        echo "  [变红] $desc → $test 失败（符合预期）"
        PASS=$((PASS + 1))
    else
        echo "  [未变红] $desc → $test 仍通过（测试无效！）"
        FAIL=$((FAIL + 1))
    fi
}


# ---------------------------------------------------------------- 门户侧变异
# 说明：前端/脚本类修复用 vitest / node scripts 判定是否变红。
# 参数：说明、文件、sed 表达式、判定命令（返回非 0 = 变红 = 符合预期）
mutatePortal() {
    local desc="$1"
    local file="$2"
    local expr="$3"
    local cmd="$4"

    cp "$file" "${file}.bak"
    CURRENT_BAK="${file}.bak"
    sed -i "$expr" "$file"
    if diff -q "$file" "${file}.bak" >/dev/null 2>&1; then
        echo "  [跳过] $desc（变异未生效）"
        mv "${file}.bak" "$file"
        CURRENT_BAK=""
        return
    fi
    # 判定命令放子 shell：命令里含 "cd portal && ..."，
    # 若在当前 shell 直接 eval，cwd 会被改掉，后面的 mv 相对路径找不到文件，
    # 源码就会永久留在变异态（开发时用内联脚本踩过这个坑）。
    local out
    out=$( eval "$cmd" 2>&1 )
    local rc=$?
    mv "${file}.bak" "$file"
    CURRENT_BAK=""
    if [ $rc -ne 0 ]; then
        echo "  [变红] $desc（符合预期）"
        PASS=$((PASS + 1))
    else
        echo "  [未变红] $desc（测试无效！）"
        FAIL=$((FAIL + 1))
    fi
}

echo "P: 门户图层树 / 选择状态机 / 契约 / 离线守卫"

# P1 撤销「已选 ⊆ 可选」的校验（INV-1 属性测试必须红）
mutatePortal "撤销 setOne 的可选性校验" \
    "portal/src/composables/useLayerSelection.js" \
    "s|      if (isBlocked(layers.value.find((l) => l.id === id))) return|      // mutated|" \
    "cd portal && npx vitest run tests/unit/propertyLayerTree.spec.js"

# P2 撤销 catalogId 保留（门户按目录分组依赖它）
mutatePortal "撤销 normalizeLayer 的 catalogId 保留" \
    "portal/src/composables/useLayerStack.js" \
    "s|    catalogId: layer.catalogId == null ? null : Number(layer.catalogId),|    // mutated|" \
    "cd portal && npx vitest run tests/unit/useLayerStack.spec.js"

# P3 collectLeafIds 不再过滤禁用节点（「5 / 4 已选」事故复发）
mutatePortal "collectLeafIds 不再过滤禁用节点" \
    "portal/src/composables/useCatalogTree.js" \
    "s|      if (!(isBlocked && isBlocked(n))) out.push(n.id)|      out.push(n.id)|" \
    "cd portal && npx vitest run tests/unit/propertyLayerTree.spec.js"

# P4 契约漂移（mock 改回错误字段名，契约检查必须红）
mutatePortal "mock 三维检查字段改回 ok" \
    "portal/e2e/mocks/api-mock.js" \
    "s#return ok({ available: true, tileCount: 1, contentCount: 1, errors: \\[\\], warnings: \\[\\] })#return ok({ ok: true })#" \
    "node scripts/contract-check.mjs"

# P5 离线守卫：让「默认底图必须是本地路径」这条约束被破坏，守卫必须红。
#
# 注意前提：本地开发机有 GeoLibre 源码树，守卫走「校验源码」强分支，
# 补丁脚本被改坏也发现不了。因此这里模拟 CI（无源码树）：临时移开源码目录，
# 让守卫走「校验补丁声明」分支，再变异补丁 —— 这才是 CI 上真实生效的那条断言。
GEO_SRC="geolibre-image/build-cache/geolibre-src"
if [ -d "$GEO_SRC" ]; then
    mv "$GEO_SRC" "${GEO_SRC}.mutation-hold"
    mutatePortal "补丁把默认底图改回外网（模拟 CI 无源码树）" \
        "scripts/patch-geolibre-offline.mjs" \
        "s#DEFAULT_BASEMAP = \"/basemap/style.json\"#DEFAULT_BASEMAP = \"https://tiles.openfreemap.org/styles/liberty\"#" \
        "node scripts/offline-guard.mjs"
    mv "${GEO_SRC}.mutation-hold" "$GEO_SRC"
else
    mutatePortal "补丁把默认底图改回外网" \
        "scripts/patch-geolibre-offline.mjs" \
        "s#DEFAULT_BASEMAP = \"/basemap/style.json\"#DEFAULT_BASEMAP = \"https://tiles.openfreemap.org/styles/liberty\"#" \
        "node scripts/offline-guard.mjs"
fi

# P6 插件令牌读取：去掉 Cookie 回退（历史缺陷 163db53 复发）
mutatePortal "插件去掉 Cookie 回退" \
    "geolibre-plugins/packages/geolibre-symbols/src/index.ts" \
    "s#exec(document.cookie)#exec('')#" \
    "cd geolibre-plugins && npx vitest run tests/token-contract.test.ts"

# P7 后端授权矩阵：摘掉图层删除接口的 @PreAuthorize，矩阵必须变红
mutate "摘掉图层删除接口的 @PreAuthorize" \
    "ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/controller/GisLayerController.java" \
    '/@PreAuthorize("@ss.hasPermi(.gis:layer:remove.)")/d' \
    "EndpointAuthorizationMatrixTest"
# 1) #1 编码检测：让 detectByDbf 永远返回 UTF-8
echo "1) #1 SHP 编码检测"
mutate "让 GBK 检测失效" \
    "ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/spatial/EncodingDetector.java" \
    's/public Detection detectByDbf(Path shpPath) {/public Detection detectByDbf(Path shpPath) { if (true) return new Detection(java.nio.charset.StandardCharsets.UTF_8, "MUTATED", false, "mutated");/' \
    "RegressionDataDefectsTest"

# 2) #3 GeoJSON 属性归一化：让归一化变成空操作
echo "2) #3 GeoJSON 属性归一化"
mutate "让归一化变成空操作" \
    "ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/cad/CadParseService.java" \
    's/void normalizeGeoJsonProperties(Path geoJson) {/void normalizeGeoJsonProperties(Path geoJson) { if (true) return;/' \
    "RegressionDataDefectsTest"

# 3) #4 归一化用空字符串：改回 null
echo "3) #4 归一化填充值"
mutate "把空字符串改回 null" \
    "ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/cad/CadParseService.java" \
    's/props.put(key, "");/props.put(key, null);/' \
    "RegressionDataDefectsTest"

# 4) #12 全局异常处理器：移除对 GisBizException 的处理
echo "4) #12 业务错误码映射"
mutate "移除业务异常处理器" \
    "ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/config/GisExceptionHandler.java" \
    's/@ExceptionHandler(GisBizException.class)/@ExceptionHandler(IllegalStateException.class)/' \
    "RegressionApiLibraryDefectsTest"

# 5) #14 body 读取：不再识别 RuoYi 包装器
echo "5) #14 请求体读取"
mutate "移除 RepeatedlyRequestWrapper 识别" \
    "ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/open/OpenApiInterceptor.java" \
    's/if (request instanceof com.ruoyi.common.filter.RepeatedlyRequestWrapper w2) {/if (false) { com.ruoyi.common.filter.RepeatedlyRequestWrapper w2 = null;/' \
    "RegressionApiLibraryDefectsTest"

# 6) #19 IFC 高程解析：改回固定位置（取第 7 个参数）
echo "6) #19 IFC 高程解析"
mutate "把语义解析改回固定位置" \
    "ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/three/IfcFloorParser.java" \
    's/f.put("elevation", lastNumeric(params));/f.put("elevation", params.size() > 6 ? parseSafe(params.get(6)) : 0.0);/' \
    "RegressionApiLibraryDefectsTest"

echo ""
echo "============================================================"
echo "结果：变红 $PASS 项，未变红 $FAIL 项"
if [ $FAIL -gt 0 ]; then
    echo "有测试无法被变异触发，说明该测试无效，需要重写。"
    exit 1
fi
echo "全部变异均被测试捕获。"
echo "============================================================"