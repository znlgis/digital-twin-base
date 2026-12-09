# ============================================================================
# 应用镜像（WBS-P408 / §11.3）
#
# 同一镜像启动两种角色（§11.1）：
#   GIS_ROLE=api    → gis-app     （对外 API）
#   GIS_ROLE=worker → gis-worker  （只跑任务调度，不接 HTTP 业务流量）
# 用同一镜像避免两套代码分叉（§11.1 明确要求）。
#
# 【构建方式】使用预构建 jar 而非容器内 Maven 构建。
# 原因：容器内跑 Maven 需要下载全部依赖，在受限网络下耗时不可控且失败率高；
# 实际 CI 流程也是"构建产物 → 打镜像"两阶段。这样镜像构建只需几十秒。
#
# 前置：先在本机执行
#   mvn -f ruoyi/pom.xml clean package -DskipTests
# ============================================================================

FROM eclipse-temurin:17-jre-jammy

# GDAL 运行时：worker 的 SHP/CAD/影像转换依赖 ogr2ogr/gdalwarp/gdal_translate
# （§4.10 外部工具清单）。装在运行镜像里，worker 才能跑转换任务。
RUN apt-get update && apt-get install -y --no-install-recommends \
        gdal-bin \
        curl \
        ca-certificates \
        tzdata \
        fonts-noto-cjk \
    && ln -fs /usr/share/zoneinfo/Asia/Shanghai /etc/localtime \
    && echo "Asia/Shanghai" > /etc/timezone \
    && rm -rf /var/lib/apt/lists/*

# 非 root 运行（安全基线）
RUN groupadd -r gis && useradd -r -g gis -d /app -s /sbin/nologin gis \
    && mkdir -p /app /data && chown -R gis:gis /app /data

WORKDIR /app
COPY ruoyi/ruoyi-admin/target/ruoyi-admin.jar /app/ruoyi-admin.jar
RUN chown gis:gis /app/ruoyi-admin.jar

USER gis

ENV JAVA_OPTS="-Xms512m -Xmx3g -XX:+UseG1GC -Dfile.encoding=UTF-8" \
    GIS_DATA_ROOT=/data \
    GIS_ROLE=api \
    TZ=Asia/Shanghai

EXPOSE 8080

# 健康检查（表 11-1：GET /actuator/health）
HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=10 \
    CMD curl -fsS http://127.0.0.1:8080/actuator/health || exit 1

# GIS_ROLE 决定启动参数：api 走默认，worker 走 --gis.role=worker
ENTRYPOINT ["/bin/sh", "-c", "exec java $JAVA_OPTS -jar /app/ruoyi-admin.jar --gis.role=$GIS_ROLE"]
