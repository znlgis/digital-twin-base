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

echo "============================================================"
echo "变异验证：回退修复，期望对应测试变红"
echo "============================================================"
echo ""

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